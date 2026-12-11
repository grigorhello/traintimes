import SwiftUI

/// The top card of Trip details (TT-205, D93; every train since TT-274, D142, the Trip details canvas's boards 1 to 10):
/// the kicker at 17 pt ("8:21 AM departs in": the time in ink, the words in ink-secondary; a minute or more late, the
/// scheduled time struck in ink-tertiary before it and the expected time in delay-ink), the big slot at 56 pt (the minutes,
/// the expected clock time, "Departing", or a grey "Departed" / red "Cancelled") with the express bolt 8 pt after it,
/// "Platform" over the pill at the right while the train runs today, and one status line 8 pt under the big slot ("On
/// time", "9 min late", "Boarding now" with its ping, the grey "Scheduled"; "Next train 8:51 AM" under a cancelled train).
/// Boarding (TT-233, D114): the pill fills and the status line reads "Boarding now", cross-fading on `TTMotion.cross`; the
/// accent outline and line left the card with TT-274, as they left Schedule's with TT-248.
struct DepartureHeroCard: View {
    let hero: DepartureHero

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// False in the unit test host, so a snapshot draws the card at rest.
    @Environment(\.playsEntranceMotion) private var playsMotion

    private static let bolt: CGFloat = 30
    private static let statusDot: CGFloat = 9

    var body: some View {
        HStack(alignment: .top, spacing: TTSpace.s3) {
            VStack(alignment: .leading, spacing: 0) {
                Text(kicker)
                    .font(TTFont.headline)
                    .monospacedDigit()
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .tracksInterest(hero.struck == nil ? "trip.time" : "trip.scheduled")
                HStack(alignment: .center, spacing: TTSpace.s2) {
                    Text(hero.number)
                        .font(TTFont.tripDisplay)
                        .tracking(-1.8)
                        .monospacedDigit()
                        .foregroundStyle(numberColor)
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                        .contentTransition(.numericText(countsDown: true))
                        .animation(.easeOut(duration: 0.15), value: hero.number)
                    if hero.showsBolt {
                        Image(systemName: "bolt.fill")
                            .font(.system(size: Self.bolt, weight: .semibold))
                            .foregroundStyle(TTColor.accent)
                            .accessibilityLabel(Text("tag.express"))
                    }
                }
                .frame(height: 60)
                .padding(.leading, -2)
                if let status = hero.status {
                    StatusLine(status: status.look, text: status.text, font: TTFont.headline, dot: Self.statusDot)
                        .padding(.top, TTSpace.s2)
                } else if let next = hero.nextTrain {
                    Text(nextTrainLine(next))
                        .font(TTFont.headline)
                        .monospacedDigit()
                        .lineLimit(1)
                        .padding(.top, TTSpace.s2)
                }
            }
            Spacer(minLength: 0)
            if hero.showsPlatform {
                platform
                    .padding(.top, 2)
            }
        }
        .padding(.vertical, 18)
        .padding(.horizontal, TTSpace.s5)
        .frame(maxWidth: .infinity, alignment: .leading)
        .ttSheetCard()
        .animation(boardingAnimation, value: hero.isBoarding)
        // One light tap as the platform is posted while the sheet is open (Live-Spec).
        .sensoryFeedback(.impact(weight: .light), trigger: hero.platform) { old, new in old == nil && new != nil }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("trip.departure")
    }

    /// The card cross-fades into Boarding and out of it (TT-233): a plain fade with Reduce Motion, and no animation in the
    /// unit test host.
    private var boardingAnimation: Animation? {
        guard playsMotion else { return nil }
        return reduceMotion ? TTMotion.fade : TTMotion.cross
    }

    /// Ink while it counts; the late clock time in delay-ink; grey "Departed"; red "Cancelled" and "Stop skipped".
    private var numberColor: Color {
        switch hero.state {
        case .departed: TTColor.inkSecondary
        case .cancelled: TTColor.cancelInk
        case .running: !hero.showsCountdown && hero.runsLate ? TTColor.delayInk : TTColor.ink
        }
    }

    /// The struck scheduled time (ink-tertiary, regular) and 6 pt, then the line: its clock time in ink (delay-ink while
    /// late), the words in ink-secondary.
    private var kicker: AttributedString {
        var text = AttributedString()
        if let struck = hero.struck {
            var was = AttributedString(struck)
            was.foregroundColor = TTColor.inkTertiary
            was.strikethroughStyle = Text.LineStyle.single
            was.font = Font.system(size: 17, weight: .regular)
            text += was
            if !hero.line.isEmpty { text += AttributedString(" ") }
        }
        var line = AttributedString(hero.line)
        line.foregroundColor = TTColor.inkSecondary
        if let range = line.range(of: hero.time) {
            line[range].foregroundColor = hero.runsLate ? TTColor.delayInk : TTColor.ink
        }
        text += line
        return text
    }

    /// "Next train 8:51 AM": the words in ink-secondary, the time in ink.
    private func nextTrainLine(_ time: String) -> AttributedString {
        var text = AttributedString(String(format: String(localized: "trip.next_train"), time))
        text.foregroundColor = TTColor.inkSecondary
        if let range = text.range(of: time) { text[range].foregroundColor = TTColor.ink }
        return text
    }

    /// "Platform" over the pill (TT-199): the dash, then the number, which presses in from 0.94 as it replaces it. The
    /// pill is filled while the train is boarding at that platform (TT-233).
    private var platform: some View {
        PlatformTag(
            number: hero.platform, size: 13, pillSize: 22, pulses: hero.pillPulses, isStacked: true, isFilled: hero.isBoarding,
            metrics: Self.pill
        )
            .animation(.easeOut(duration: 0.2), value: hero.platform)
            .keyframeAnimator(initialValue: 1.0, trigger: pressTrigger) { content, scale in
                content.scaleEffect(scale, anchor: .bottomTrailing)
            } keyframes: { _ in
                KeyframeTrack(\.self) {
                    LinearKeyframe(DepartureMotion.platformFrom, duration: 0.01)
                    SpringKeyframe(
                        1.0, duration: 0.64,
                        spring: Spring(response: DepartureMotion.platformCurve.response, dampingRatio: DepartureMotion.platformCurve.damping)
                    )
                }
            }
    }

    /// The canvas's pill: 40 pt tall, at least 56 pt wide, 12 pt corners.
    private static let pill = PlatformBadge.Metrics(
        height: 40, minWidth: 56, padding: 12, radius: 12, tracking: 0, dash: CGSize(width: 18, height: 3)
    )

    /// The platform presses in once as it is posted; not with Reduce Motion.
    private var pressTrigger: String? { reduceMotion ? nil : hero.platform }
}
