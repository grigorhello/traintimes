import SwiftUI

// The page that introduces a feature (TT-262, D134; boards 34 to 38 of the Settings canvas), one component for every
// feature: the name with its state badge, a stage that plays three scenes drawn from the app's own pieces, three bars, one
// caption at a time and one button with a quiet line under it. 3 s a step, a 200 ms cross-fade, looping from 300 ms after
// the page lands; the right half of the stage moves to the next step, the left half to the one before, a hold pauses.

/// The stage and the scenes in it (boards 34 to 37): a 310 pt stage, each scene drawn in its middle 230 pt.
enum IntroMetrics {
    static let stageHeight: CGFloat = 310
    static let sceneHeight: CGFloat = 230
}

/// How the player lays out its stage, bars and caption: on a feature's page (boards 34 to 37), or in the first turn's
/// sheet (TT-265, D135; Route and stations canvas, boards 21 to 26), whose stage is 196 pt, whose bars are 4 pt on the
/// raised grey and whose caption is a 72 pt box with no "Step 2 of 3".
struct IntroForm: Equatable {
    let stageHeight: CGFloat
    let sceneHeight: CGFloat
    let stageRadius: CGFloat
    let barHeight: CGFloat
    /// Stage to bars, and bars to caption.
    let barsGap: CGFloat
    let captionGap: CGFloat
    /// A fixed box for the caption, so the button under it never moves; nil lets it take its height.
    let captionHeight: CGFloat?
    let showsStepLine: Bool
    /// The page's beats as it lands (`stagedEntrance`); the sheet rises as a whole.
    let staged: Bool
    let barTrackIsRaised: Bool
    /// The steps share the touch with what holds them: in the sheet a swipe down that starts on the stage still closes it.
    let sharesTouch: Bool

    static let page = IntroForm(
        stageHeight: IntroMetrics.stageHeight, sceneHeight: IntroMetrics.sceneHeight, stageRadius: TTRadius.xl, barHeight: 3,
        barsGap: TTSpace.s4, captionGap: TTSpace.s4, captionHeight: nil, showsStepLine: true, staged: true,
        barTrackIsRaised: false, sharesTouch: false
    )
    static let sheet = IntroForm(
        stageHeight: 196, sceneHeight: 196, stageRadius: TTRadius.sheet, barHeight: 4, barsGap: 14, captionGap: TTSpace.s3,
        captionHeight: 72, showsStepLine: false, staged: false, barTrackIsRaised: true, sharesTouch: true
    )
}

/// One step's words: "Step 2 of 3" is added by the page. The first turn's sheet formats its own with the station's name.
struct IntroCaption {
    let title: Text
    let detail: Text

    init(title: LocalizedStringKey, detail: LocalizedStringKey) {
        self.title = Text(title)
        self.detail = Text(detail)
    }

    init(formattedTitle title: String, detail: String) {
        self.title = Text(verbatim: title)
        self.detail = Text(verbatim: detail)
    }
}

/// The page. `scene` draws a step at a point of its 3 s (0 to 1; the last frame is 1); `controls` are the button, its quiet
/// line and anything over them; `trailing` sits at the right of the back button (the feedback button).
struct FeatureIntroPage<Scene: View, Trailing: View, Controls: View>: View {
    let name: LocalizedStringKey
    /// "On" or "Off".
    let badge: LocalizedStringKey
    let isOn: Bool
    let captions: [IntroCaption]
    @Binding var steps: IntroSteps
    /// The rider moved a step: Tick.
    let onStepByHand: () -> Void
    let onBack: () -> Void
    @ViewBuilder let scene: (_ step: Int, _ progress: Double) -> Scene
    @ViewBuilder let trailing: Trailing
    @ViewBuilder let controls: Controls

    @State private var pops = 0

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                GlassIconButton(systemName: "chevron.left", label: "button.back", tint: TTColor.ink, action: onBack)
                    .accessibilityIdentifier("settings.back")
                Spacer(minLength: 0)
                trailing
            }
            .padding(.horizontal, TTSpace.s4)
            .frame(height: TTSize.targetMin)

            VStack(alignment: .leading, spacing: 0) {
                title
                    .padding(.top, TTSpace.s3)
                    .stagedEntrance(rise: 8, on: SettingsMotion.rise, delay: 0)
                IntroPlayer(form: .page, captions: captions, steps: $steps, onStepByHand: onStepByHand, scene: scene)
                    .padding(.top, TTSpace.s4)
                Spacer(minLength: TTSpace.s3)
                controls
                    .stagedEntrance(rise: 10, on: SettingsMotion.rise, delay: 0.18)
            }
            .padding(.horizontal, TTSpace.s5)
            .padding(.bottom, TTSpace.s4)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(TTColor.canvas)
        .toolbar(.hidden, for: .navigationBar)
        // Hiding the bar also switches off the system's edge swipe, so the page answers it, as Settings' other pages do.
        .simultaneousGesture(
            DragGesture(minimumDistance: 30).onEnded { drag in
                if drag.startLocation.x < 24, drag.translation.width > 80, abs(drag.translation.height) < 60 { onBack() }
            }
        )
        .onChange(of: isOn) { _, on in if on { pops += 1 } }
    }

    private var title: some View {
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            Text(name)
                .font(TTFont.introTitle)
                .tracking(-0.5)
                .foregroundStyle(TTColor.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .accessibilityAddTraits(.isHeader)
            IntroBadge(text: badge, isOn: isOn)
                .settingsPop(trigger: pops, from: 0.72)
                .alignmentGuide(.firstTextBaseline) { $0[.bottom] - 4 }
        }
    }
}

/// The three steps on their own (TT-262; the first turn's sheet shares them, TT-265): the stage playing `scene`, the bars
/// and one caption at a time, drawn from `steps` and the clock. The right half of the stage moves to the next step, the
/// left half to the one before, a hold pauses.
struct IntroPlayer<Scene: View>: View {
    let form: IntroForm
    let captions: [IntroCaption]
    @Binding var steps: IntroSteps
    /// The rider moved a step: Tick.
    let onStepByHand: () -> Void
    @ViewBuilder let scene: (_ step: Int, _ progress: Double) -> Scene

    @State private var stageWidth: CGFloat = 0
    @State private var touchedAt: Date?

    var body: some View {
        // The page keeps the touch (taps and holds); the sheet takes taps only, so a swipe down that starts on the stage
        // still closes it. The sheet's tap is simultaneous, so it never holds back the sheet's own pan (since iOS 18
        // SwiftUI's gestures are UIKit recognizers, and an exclusive one has been seen to hold back a UIKit pan).
        Group {
            if form.sharesTouch {
                player.simultaneousGesture(stepTap)
            } else {
                player.gesture(stepGesture)
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { stageWidth = $0 }
    }

    private var player: some View {
        TimelineView(.animation(paused: !steps.plays || steps.isPaused)) { context in
            let position = steps.position(at: context.date)
            VStack(alignment: .leading, spacing: 0) {
                stage(position)
                    .stagedEntrance(rise: form.staged ? 14 : 0, scale: form.staged ? 0.97 : 1, on: SettingsMotion.rise, delay: 0.06)
                bars(position)
                    .padding(.top, form.barsGap)
                caption(position)
                    .padding(.top, form.captionGap)
                    .stagedEntrance(rise: form.staged ? 10 : 0, on: SettingsMotion.rise, delay: 0.12)
            }
        }
        .contentShape(Rectangle())
    }

    private func stage(_ position: IntroSteps.Position) -> some View {
        ZStack {
            if let previous = position.previous {
                scene(previous, 1).opacity(1 - position.fadeIn)
            }
            scene(position.step, position.progress).opacity(position.previous == nil ? 1 : position.fadeIn)
        }
        .frame(height: form.sceneHeight)
        .frame(maxWidth: .infinity)
        .frame(height: form.stageHeight)
        .background(TTColor.surface)
        .clipShape(RoundedRectangle(cornerRadius: form.stageRadius, style: .continuous))
        .ttSheetCard()
        // One element with the stage's frame: on a plain container SwiftUI gives the id to each element inside it, so
        // `intro.stage` named a small label of the scene, a different one at each step.
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("intro.stage")
    }

    /// The current step's bar fills while its scene plays; the steps before it are full.
    private func bars(_ position: IntroSteps.Position) -> some View {
        HStack(spacing: 6) {
            ForEach(0 ..< captions.count, id: \.self) { index in
                let fill: Double = index < position.step ? 1.0 : index == position.step ? position.progress : 0.0
                Capsule()
                    .fill(form.barTrackIsRaised ? TTColor.surfaceRaised : TTColor.hairline)
                    .overlay(alignment: .leading) {
                        GeometryReader { proxy in
                            Capsule().fill(TTColor.accent).frame(width: proxy.size.width * fill)
                        }
                    }
                    .frame(height: form.barHeight)
            }
        }
        .accessibilityHidden(true)
    }

    private func caption(_ position: IntroSteps.Position) -> some View {
        ZStack(alignment: .topLeading) {
            if let previous = position.previous {
                captionText(previous).opacity(1 - position.fadeIn)
            }
            captionText(position.step).opacity(position.previous == nil ? 1 : position.fadeIn)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .frame(height: form.captionHeight, alignment: .topLeading)
    }

    private func captionText(_ step: Int) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            if form.showsStepLine {
                Text(verbatim: String(format: String(localized: "intro.step"), step + 1, captions.count))
                    .font(TTFont.badge)
                    .foregroundStyle(TTColor.accent)
                    .padding(.bottom, 2)
            }
            captions[step].title
                .font(TTFont.introHeadline)
                .tracking(form.showsStepLine ? -0.3 : -0.5)
                .foregroundStyle(TTColor.ink)
                // In the sheet's fixed caption box a long station name shrinks the line a little; on a page, whose VStack
                // would squeeze a shrinkable line, it keeps its size.
                .lineLimit(form.captionHeight == nil ? nil : 1)
                .minimumScaleFactor(form.captionHeight == nil ? 1 : 0.85)
            captions[step].detail
                .font(TTFont.introDetail)
                .foregroundStyle(TTColor.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("intro.caption.\(step + 1)")
    }

    /// Touch down pauses; a short touch that hardly moved is a tap, the right half the next step and the left half the one
    /// before; a longer one only paused, and the scene goes on at release.
    private var stepGesture: some Gesture {
        DragGesture(minimumDistance: 0)
            .onChanged { _ in
                guard touchedAt == nil else { return }
                let now = Date()
                touchedAt = now
                steps.pause(at: now)
            }
            .onEnded { drag in
                let now = Date()
                let held = now.timeIntervalSince(touchedAt ?? now)
                touchedAt = nil
                steps.resume(at: now)
                guard held < 0.35, abs(drag.translation.width) < 16, abs(drag.translation.height) < 16 else { return }
                step(atX: drag.location.x, now: now)
            }
    }

    /// The sheet's: a tap moves a step, a drag is the sheet's.
    private var stepTap: some Gesture {
        SpatialTapGesture().onEnded { tap in step(atX: tap.location.x, now: Date()) }
    }

    /// The right half the next step, the left half the one before.
    private func step(atX x: CGFloat, now: Date) {
        if x >= stageWidth / 2 { steps.next(at: now) } else { steps.previous(at: now) }
        onStepByHand()
    }
}

/// "On" in the accent on its soft fill, "Off" in grey.
struct IntroBadge: View {
    let text: LocalizedStringKey
    let isOn: Bool

    var body: some View {
        Text(text)
            .font(TTFont.introBadge)
            .foregroundStyle(isOn ? TTColor.accent : TTColor.inkSecondary)
            .contentTransition(.opacity)
            .padding(.horizontal, 7)
            .frame(height: 20)
            .background(isOn ? TTColor.accentSoft : TTColor.surfaceRaised, in: Capsule())
            .animation(TTMotion.cross, value: isOn)
            .accessibilityIdentifier("intro.badge")
    }
}

/// The page's one button: "Turn on" (and "Got it" on a page with nothing to turn, board 34) filled in the accent, "Turn off"
/// a quiet grey pill. 56 pt, the screen less the margins.
struct IntroButtonStyle: ButtonStyle {
    let isFilled: Bool

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(TTFont.headline)
            .foregroundStyle(isFilled ? TTColor.onAccent : TTColor.ink)
            .frame(maxWidth: .infinity, minHeight: 56)
            .background(
                isFilled ? (configuration.isPressed ? TTColor.accentPressed : TTColor.accent) : TTColor.surfaceRaised,
                in: Capsule()
            )
            .contentShape(Capsule())
            .pressScale(configuration.isPressed)
    }
}

/// The line under the button, 13 pt in grey, centred: what stays private, or what iOS keeps the feature from. It shakes once
/// each time `shakes` grows (iOS said no).
struct IntroQuietLine: View {
    let text: LocalizedStringKey
    var shakes = 0

    var body: some View {
        Text(text)
            .font(TTFont.footnote)
            .foregroundStyle(TTColor.inkSecondary)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .fixedSize(horizontal: false, vertical: true)
            .keyframeAnimator(initialValue: 0.0, trigger: shakes) { content, offset in
                content.offset(x: offset)
            } keyframes: { _ in
                LinearKeyframe(-8, duration: 0.06)
                LinearKeyframe(7, duration: 0.08)
                LinearKeyframe(-5, duration: 0.08)
                LinearKeyframe(3, duration: 0.08)
                LinearKeyframe(0, duration: 0.07)
            }
            .accessibilityIdentifier("intro.line")
    }
}

/// The finger in a scene: a soft grey dot that lands where the rider would tap and presses in.
struct IntroFinger: View {
    /// 0 hidden, 1 resting on the spot.
    let shown: Double
    /// 0 to 1: the press, deepest at 1.
    var press: Double = 0

    var body: some View {
        Circle()
            .fill(TTColor.ink.opacity(0.16))
            .overlay(Circle().strokeBorder(TTColor.surface.opacity(0.85), lineWidth: 2))
            .frame(width: 30, height: 30)
            .shadow(color: TTColor.ink.opacity(0.18), radius: 6, y: 2)
            .scaleEffect((0.6 + 0.4 * shown) * (1 - 0.14 * press))
            .opacity(shown)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/// The parts of a scene's 3 s: how far `progress` is between `start` and `end`, eased, 0 before and 1 after.
enum IntroBeat {
    static func at(_ progress: Double, from start: Double, to end: Double) -> Double {
        guard end > start else { return progress >= end ? 1 : 0 }
        let t = min(1, max(0, (progress - start) / (end - start)))
        return t * t * (3 - 2 * t)
    }

    /// A press that goes in and comes back between `start` and `end`.
    static func press(_ progress: Double, from start: Double, to end: Double) -> Double {
        let t = at(progress, from: start, to: end)
        return sin(t * .pi)
    }

    /// A pop between `start` and `end`: 0 to 1, going a little past 1 on the way (an ease out with overshoot, as
    /// `TTMotion.pop` lands a mark).
    static func pop(_ progress: Double, from start: Double, to end: Double) -> Double {
        guard end > start else { return progress >= end ? 1 : 0 }
        let t = min(1, max(0, (progress - start) / (end - start))) - 1
        let overshoot = 1.70158
        return 1 + (overshoot + 1) * t * t * t + overshoot * t * t
    }
}
