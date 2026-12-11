import SwiftUI

/// The first turn's sheet (TT-265, D135; Route and stations canvas, boards 21 to 26): "Nearest station first", the three
/// steps on the rider's two stations (played once, resting on the last), Got it and the next train's line. 488 pt over
/// the scrim Schedule draws, which keeps the route card and its AUTO bright above it. Got it, a swipe down or a tap on
/// the scrim close it, and "Now from …" with Undo rises as it goes.
struct DirectionIntroSheet: View {
    let look: DirectionLook
    let intro: DirectionIntro
    /// Schedule's clock, which the cards count down by: the line's "in 11 min" is the next card's, minute for minute, while
    /// the sheet is open (TT-267).
    let now: Date
    @Environment(\.timeFormatter) private var formatter
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.playsFeatureIntros) private var playsIntros

    static let height: CGFloat = 488
    private static let cornerRadius: CGFloat = 38

    var body: some View {
        @Bindable var session = intro.session
        VStack(alignment: .leading, spacing: 0) {
            Text(IntroFeature.nearestStation.nameKey)
                .font(TTFont.introSheetTitle)
                .tracking(-0.5)
                .foregroundStyle(TTColor.ink)
                .frame(height: 28)
                .accessibilityAddTraits(.isHeader)
                .padding(.top, 27)
            IntroPlayer(form: .sheet, captions: captions, steps: $session.steps, onStepByHand: { look.introStepped() }) { step, progress in
                NearestStationScene(step: step, progress: progress, stations: intro.stations)
            }
            .padding(.top, TTSpace.s3)
            // `closeIntro` taps (`HapticMoment.introDone`).
            Button(feel: nil) { look.closeIntro(gotIt: true) } label: { Text("direction.intro.got_it") }
                .buttonStyle(IntroButtonStyle(isFilled: true))
                .padding(.top, 14)
                .accessibilityIdentifier("direction.intro.gotIt")
            if let next = intro.next {
                Text(verbatim: line(next))
                    .font(TTFont.footnote)
                    .monospacedDigit()
                    .foregroundStyle(TTColor.inkSecondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                    .frame(maxWidth: .infinity)
                    .padding(.top, TTSpace.s3)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, TTSpace.s5)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .onAppear { intro.session.landed(plays: playsIntros && !reduceMotion) }
        .presentationDetents([.height(Self.height)])
        .presentationDragIndicator(.visible)
        .presentationCornerRadius(Self.cornerRadius)
        .presentationBackground(TTColor.canvas)
        // Schedule's own scrim takes the taps around the sheet, so the route card stays bright (iOS's dim would cover it).
        .presentationBackgroundInteraction(.enabled(upThrough: .height(Self.height)))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("direction.intro")
    }

    private var captions: [IntroCaption] {
        let near = intro.stations.near
        return [
            IntroCaption(
                formattedTitle: String(format: String(localized: "direction.intro.1.title"), near),
                detail: String(localized: "direction.intro.1.detail")
            ),
            IntroCaption(
                formattedTitle: String(format: String(localized: "direction.intro.2.title"), near),
                detail: String(localized: "direction.intro.2.detail")
            ),
            IntroCaption(title: "direction.intro.3.title", detail: "direction.intro.3.detail"),
        ]
    }

    /// "Next train from Union 5:02 PM · in 11 min", the minutes counted as the card counts them.
    private func line(_ next: DirectionIntro.NextTrain) -> String {
        String(
            format: String(localized: "direction.intro.next"), next.station, formatter.time(next.departs),
            TimeFormatter.duration(minutes: max(1, TimeFormatter.minutes(until: next.departs, now: now)))
        )
    }
}
