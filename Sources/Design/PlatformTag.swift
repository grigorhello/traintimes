import SwiftUI

/// "Platform" and the platform pill (TT-199, D82, Grigor's design): the number in accent on an accent-tinted pill, or a
/// grey dash on a grey pill until it is posted. Every screen that shows a platform uses this; only the size changes. While
/// the platform is worth waiting for (D55) the dash pill pulses; still with Reduce Motion and in snapshots.
struct PlatformTag: View {
    /// "7"; nil shows the dash.
    let number: String?
    /// The label's point size.
    var size: CGFloat = 17
    /// The number's point size, which sizes the pill; the label's when nil.
    var pillSize: CGFloat?
    /// The dash pill pulses (a platform feed is live and the platform may be posted any minute, D55).
    var pulses = false
    /// The label over the pill, right-aligned (Trip details' hero card, TT-205); beside it otherwise.
    var isStacked = false
    /// The Express bolt in the accent before the label (Trip details' hero card, TT-207).
    var showsExpress = false
    /// The "Platform" word; Schedule's card leaves it out when Union's pair leaves no room for it (TT-245, D122). The pill
    /// still reads "Platform 7/8" in VoiceOver.
    var showsLabel = true
    /// The number's pill filled: the number in on-accent on an accent ground, while the train is Boarding at that platform
    /// (TT-233, D114). The dash pill is never filled.
    var isFilled = false
    /// The pill's own measures (Trip details' top card, TT-274: 40 pt tall); scaled from `pillSize` when nil.
    var metrics: PlatformBadge.Metrics? = nil

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Off in snapshot tests (Schedule's and Trip details' flags), so the image is stable.
    @Environment(\.skeletonPulses) private var skeletonPulses
    @Environment(\.playsRideMotion) private var playsRideMotion
    @State private var dimmed = false

    var body: some View {
        let layout = isStacked
            ? AnyLayout(VStackLayout(alignment: .trailing, spacing: 6))
            : AnyLayout(HStackLayout(spacing: size * 0.55))
        layout {
            if showsExpress || showsLabel {
                HStack(spacing: size * 0.3) {
                    if showsExpress {
                        Image(systemName: "bolt.fill")
                            .font(.system(size: size * 0.82, weight: .semibold))
                            .foregroundStyle(TTColor.accent)
                    }
                    if showsLabel {
                        Text("schedule.platform_label")
                            .font(.system(size: size))
                            .foregroundStyle(TTColor.inkSecondary)
                            .lineLimit(1)
                            .fixedSize()
                    }
                }
            }
            PlatformBadge(number: number, size: pillSize ?? size, palette: palette, metrics: metrics)
                .opacity(dimmed ? 0.4 : 1)
        }
        .onAppear { pulse() }
        .onChange(of: isPulsing) { pulse() }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityText)
    }

    private var palette: PlatformBadge.Palette {
        let dark = colorScheme == .dark
        return PlatformBadge.Palette(
            numberInk: isFilled ? TTColor.onAccent : TTColor.accent,
            numberFill: isFilled ? TTColor.accent : TTColor.accent.opacity(dark ? 0.18 : 0.12),
            dashInk: dark ? TTColor.inkSecondary : TTColor.inkTertiary,
            dashFill: TTColor.inkTertiary.opacity(dark ? 0.25 : 0.14)
        )
    }

    private var isPulsing: Bool {
        number == nil && pulses && skeletonPulses && playsRideMotion && !reduceMotion
    }

    private func pulse() {
        guard isPulsing else {
            dimmed = false
            return
        }
        // One fade out and back takes 1.6 s (D55).
        withAnimation(.easeInOut(duration: 0.8).repeatForever(autoreverses: true)) { dimmed = true }
    }

    /// "Platform 7", "Platform pending" while it may be posted any minute, else "Platform —".
    private var accessibilityText: String {
        if let number { return String(format: String(localized: "schedule.platform"), number) }
        if pulses { return String(localized: "schedule.platform_pending") }
        return String(format: String(localized: "schedule.platform"), String(localized: "schedule.platform_placeholder"))
    }
}
