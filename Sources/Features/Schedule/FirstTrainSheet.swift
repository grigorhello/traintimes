import SwiftUI

/// The first train strip's sheet (TT-288, D157; Schedule canvas, boards 31 to 33): "Your train on the Lock Screen", the
/// Lock Screen card's three steps as Settings shows them (`LockCardScene` and its captions, unchanged) in the first turn's
/// sheet form (488 pt, played once, a tap on the stage moves on), "Pick my train" and the quiet line that readies the rider
/// for iOS's question at the first bell tap (D72). A swipe down or a tap outside it closes it and leaves Schedule as it was.
struct FirstTrainSheet: View {
    let strip: FirstTrainStrip
    let intro: FirstTrainIntro
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.playsFeatureIntros) private var playsIntros

    static let height: CGFloat = 488
    private static let cornerRadius: CGFloat = 38
    /// The Lock Screen's clock and card are drawn for the page's 230 pt; in the sheet's 196 pt stage they show smaller.
    private static let sceneScale: CGFloat = 0.86

    var body: some View {
        @Bindable var session = intro.session
        VStack(alignment: .leading, spacing: 0) {
            Text("firsttrain.sheet.title")
                .font(TTFont.introSheetTitle)
                .tracking(-0.5)
                .foregroundStyle(TTColor.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.85)
                .frame(height: 28)
                .accessibilityAddTraits(.isHeader)
                .padding(.top, 27)
            IntroPlayer(
                form: .sheet, captions: IntroFeature.lockCard.captions, steps: $session.steps,
                onStepByHand: { strip.introStepped() }
            ) { step, progress in
                LockCardScene(step: step, progress: progress).scaleEffect(Self.sceneScale)
            }
            .padding(.top, TTSpace.s3)
            Button(feel: .press) { strip.pickMyTrain() } label: { Text("firsttrain.sheet.pick") }
                .buttonStyle(IntroButtonStyle(isFilled: true))
                .padding(.top, 14)
                .accessibilityIdentifier("firstTrain.pick")
            IntroQuietLine(text: "firsttrain.sheet.quiet")
                .padding(.top, TTSpace.s3)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, TTSpace.s5)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .onAppear { intro.session.landed(plays: playsIntros && !reduceMotion) }
        .presentationDetents([.height(Self.height)])
        .presentationDragIndicator(.visible)
        .presentationCornerRadius(Self.cornerRadius)
        .presentationBackground(TTColor.canvas)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("firstTrain.sheet")
    }
}

extension View {
    /// Presents the first train strip's sheet while "Show me" holds it open (TT-288, D157).
    func firstTrainSheet(_ strip: FirstTrainStrip?) -> some View {
        modifier(FirstTrainSheetPresenter(strip: strip))
    }
}

private struct FirstTrainSheetPresenter: ViewModifier {
    let strip: FirstTrainStrip?

    func body(content: Content) -> some View {
        content.sheet(item: Binding(
            get: { strip?.intro },
            set: { if $0 == nil { strip?.closeIntro() } }
        )) { intro in
            if let strip { FirstTrainSheet(strip: strip, intro: intro) }
        }
    }
}
