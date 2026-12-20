import SwiftUI

/// The bell's faces (TT-190, the spec board's four, and the hold while iOS asks).
enum BellFace: Equatable, Sendable {
    /// Outline in ink-secondary: no alert for this train on this day, or its alert is switched off.
    case off
    /// The outline in accent held at 1.12 while iOS asks for permission, after the first bell tap ever.
    case asking
    /// The filled bell in accent at half strength while the alert is saved. No words.
    case waiting
    /// The filled bell in accent: the alert is saved and can reach the rider.
    case on
    /// The bell with a slash in ink-secondary: an alert covers the train but iOS notifications are off.
    case crossed
}

/// The bell on a departure card (TT-141), with its pop (TT-166, D62): when the alert turns on or off the glyph swells to
/// 1.3 over 0.1 s (`TTMotion.swell`), swaps `bell` and `bell.fill` at the top, as Kavsoft does, and springs back on
/// `TTMotion.pop`. Reduce Motion cross-fades the glyph instead. Turned off it is quiet on purpose (TT-191, D71): the
/// outline swaps in at once and settles from 0.86 on `TTMotion.settle`.
///
/// Permission from the bell (TT-190, D72): the pop now comes on the tap, into the half-strength wait, and the wait goes
/// solid in 150 ms once the alert is saved. While iOS asks the bell holds at 1.12 in accent (120 ms ease-out) and finishes
/// into the pop. A refusal shakes it sideways, 7, 6, 4 and 2 pt over 420 ms, as `shakes` grows.
///
/// Pointing at the bell (TT-288, D157, Schedule canvas board 34): each increase of `hint` pops it once, 1 to 1.3 on
/// `TTMotion.swell` and back on the pop's spring, draws it in the accent for 1 s and sends one accent ring out from 18 to
/// 52 pt, fading over 500 ms. Silent: nothing was tapped. Under Reduce Motion only the accent shows.
struct AlertBellButton: View {
    let face: BellFace
    /// Each increase shakes the bell once (a refusal, the Motion board's Refused).
    var shakes = 0
    let label: Text
    let glyph: CGFloat
    let target: CGFloat
    /// The glyph's weight: regular on the cards, semibold on Trip details (TT-192).
    var weight: Font.Weight = .regular
    /// Draws every face in this colour, half strength while waiting: white inside Trip details' accent button (TT-192).
    var tint: Color?
    /// The tap's feel: nil, as the bell's model plays the bell's feels (D95); Trip details' saved bell, which only opens
    /// the My train sheet, taps (TT-279, D147).
    var feel: HapticMoment?
    /// Each increase points at the bell (TT-288): the first train strip's "Pick my train".
    var hint = 0
    let action: () -> Void

    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// The face drawn: it follows `face` at the top of the swell, or after the sheet holding it has gone.
    @State private var shown: BellFace
    /// The latest `face`, read when the swell ends (the view value the task captured may be older by then).
    @State private var wanted: BellFace
    @State private var scale: CGFloat
    /// Each turn off settles the outline again (TT-191).
    @State private var offs = 0
    /// The bell is drawn in the accent while it is pointed at (TT-288); the latest pointing's number, so an older one's
    /// second does not end a newer one's.
    @State private var pointedAt = 0
    @State private var isPointedAt = false

    init(
        face: BellFace, shakes: Int = 0, label: Text, glyph: CGFloat, target: CGFloat, weight: Font.Weight = .regular,
        tint: Color? = nil, feel: HapticMoment? = nil, hint: Int = 0, action: @escaping () -> Void
    ) {
        self.face = face
        self.shakes = shakes
        self.label = label
        self.glyph = glyph
        self.target = target
        self.weight = weight
        self.tint = tint
        self.feel = feel
        self.hint = hint
        self.action = action
        _shown = State(initialValue: face)
        _wanted = State(initialValue: face)
        _scale = State(initialValue: face == .asking ? Self.askingScale : 1)
    }

    var body: some View {
        Button(feel: feel, action: action) {
            Image(systemName: symbol)
                .font(.system(size: glyph, weight: weight))
                .foregroundStyle(faceTint)
                .opacity(shown == .waiting ? 0.5 : 1)
                .contentTransition(.opacity)
                .frame(width: target, height: target)
                .contentShape(Circle())
        }
        // Warms the haptic engine on touch-down, so Rail joint's first beat is not late (TT-214).
        .buttonStyle(WarmsHapticsPressStyle())
        .accessibilityLabel(label)
        .scaleEffect(scale)
        .keyframeAnimator(initialValue: 1.0, trigger: offs) { content, scale in
            content.scaleEffect(scale)
        } keyframes: { _ in
            MoveKeyframe(0.86)
            SpringKeyframe(1.0, duration: 0.6, spring: TTMotion.settleCurve.spring)
        }
        .keyframeAnimator(initialValue: CGFloat(0), trigger: reduceMotion ? 0 : shakes) { content, x in
            content.offset(x: x)
        } keyframes: { _ in
            // 0, -7, 6, -4, 2, 0 at 0, 16.7, 38.1, 59.5, 81 and 100 % of 420 ms.
            KeyframeTrack(\.self) {
                CubicKeyframe(-7, duration: 0.07)
                CubicKeyframe(6, duration: 0.09)
                CubicKeyframe(-4, duration: 0.09)
                CubicKeyframe(2, duration: 0.09)
                CubicKeyframe(0, duration: 0.08)
            }
        }
        .keyframeAnimator(initialValue: 1.0, trigger: reduceMotion ? 0 : hint) { content, scale in
            content.scaleEffect(scale)
        } keyframes: { _ in
            CubicKeyframe(Self.hintScale, duration: 0.1)
            SpringKeyframe(1.0, duration: 0.6, spring: TTMotion.popCurve.spring)
        }
        // The ring goes out behind the bell, unscaled by its pop.
        .background { BellHintRing(trigger: reduceMotion ? 0 : hint) }
        .onChange(of: face) { _, face in
            wanted = face
            change(to: face)
        }
        .onChange(of: hint) { pointAt() }
    }

    /// The accent for 1 s (TT-288).
    private func pointAt() {
        pointedAt += 1
        let pointing = pointedAt
        withAnimation(.easeOut(duration: 0.15)) { isPointedAt = true }
        Task {
            try? await Task.sleep(for: Self.hintAccent)
            guard pointing == pointedAt else { return }
            withAnimation(.easeInOut(duration: 0.25)) { isPointedAt = false }
        }
    }

    private var symbol: String {
        switch shown {
        case .off, .asking: "bell"
        case .waiting, .on: "bell.fill"
        case .crossed: "bell.slash.fill"
        }
    }

    private var faceTint: Color {
        if let tint { return tint }
        guard isEnabled else { return TTColor.inkTertiary }
        if isPointedAt { return TTColor.accent }
        return switch shown {
        case .asking, .waiting, .on: TTColor.accent
        case .off, .crossed: TTColor.inkSecondary
        }
    }

    /// Draws the new face: the hold while iOS asks, the pop when the alert turns on or off, otherwise a quiet change (the
    /// wait going solid in 150 ms; the outline under a refusal's shake).
    private func change(to face: BellFace) {
        guard shown != face else { return }
        let from = shown
        if face == .asking || (from == .asking && !Self.pops(from: from, to: face)) {
            withAnimation(.easeOut(duration: 0.12)) {
                shown = face
                scale = face == .asking && !reduceMotion ? Self.askingScale : 1
            }
            return
        }
        if from == .on, face == .off, !reduceMotion {
            // Off: the outline at once, then the quiet settle (TT-191).
            var swap = Transaction()
            swap.disablesAnimations = true
            withTransaction(swap) { shown = face }
            offs += 1
            return
        }
        guard Self.pops(from: from, to: face), !reduceMotion else {
            withAnimation(from == .waiting && face == .on ? .easeOut(duration: 0.15) : TTMotion.fade) { shown = face }
            return
        }
        withAnimation(TTMotion.swell) { scale = 1.3 }
        Task {
            try? await Task.sleep(for: Self.swellTime)
            // The new glyph at the top of the swell, with no fade, then the spring back.
            var swap = Transaction()
            swap.disablesAnimations = true
            withTransaction(swap) { shown = wanted }
            withAnimation(TTMotion.pop) { scale = 1 }
        }
    }

    /// The pop marks the alert turning on: into the wait (from the outline, the hold or the crossed bell), or straight on
    /// when no wait was drawn. Off settles instead (TT-191).
    private static func pops(from: BellFace, to: BellFace) -> Bool {
        switch to {
        case .waiting: true
        case .on: from != .waiting
        case .off, .asking, .crossed: false
        }
    }

    /// `TTMotion.swell`'s length.
    private static let swellTime: Duration = .milliseconds(100)
    /// The hold while iOS asks (the Motion board's First tap ever).
    private static let askingScale: CGFloat = 1.12
    /// Pointing at the bell (TT-288): its pop's peak, and how long it stays in the accent.
    private static let hintScale: CGFloat = 1.3
    private static let hintAccent: Duration = .seconds(1)
}

/// The accent ring that goes out from the bell when it is pointed at (TT-288, D157): from 18 to 52 pt, fading over 500 ms.
/// Unseen at rest, and once it has gone out.
private struct BellHintRing: View {
    let trigger: Int

    private struct Pose {
        var size: CGFloat = 18
        var opacity: Double = 0
    }

    var body: some View {
        Circle()
            .stroke(TTColor.accent, lineWidth: 2)
            .keyframeAnimator(initialValue: Pose(), trigger: trigger) { content, pose in
                content
                    .frame(width: pose.size, height: pose.size)
                    .opacity(pose.opacity)
            } keyframes: { _ in
                KeyframeTrack(\.size) {
                    MoveKeyframe(18)
                    CubicKeyframe(52, duration: 0.5)
                }
                KeyframeTrack(\.opacity) {
                    MoveKeyframe(0.6)
                    LinearKeyframe(0, duration: 0.5)
                }
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}
