import SwiftUI

// The Lock Screen card's page (TT-264, D136; the Settings canvas, board 36) and its slide in the film (board 51): the
// Lock Screen's clock over the card as the Live Activity draws it, black in both appearances, on Oakville to Union and the
// 5:13 PM train. One thing moves at a time; `progress` runs 0 to 1 over a step's 3 s, and 1 is the step's last frame.

/// The Lock Screen card's three steps (board 36): the countdown and the platform appearing 30 minutes before the train,
/// the card following the ride, and the card turning green at your stop with its buzz.
struct LockCardScene: View {
    let step: Int
    let progress: Double
    @Environment(\.timeFormatter) private var formatter

    var body: some View {
        switch step {
        case 0: countdown
        case 1: riding
        default: atYourStop
        }
    }

    /// 5:01: the card rises in, then its platform pops in.
    private var countdown: some View {
        let card = IntroBeat.at(progress, from: 0.1, to: 0.34)
        return lockScreen(at: IntroSceneData.time(17, 1)) {
            SceneDepartureCard(platform: IntroBeat.at(progress, from: 0.5, to: 0.64))
                .offset(y: 18 * (1 - card))
                .opacity(card)
        }
    }

    /// 5:19 then 5:20: the minutes go down one and the train moves along the line.
    private var riding: some View {
        let later = progress >= 0.5
        return lockScreen(at: IntroSceneData.time(17, later ? 20 : 19)) {
            SceneRideCard(minutes: later ? 23 : 24, travelled: 0.36 + 0.14 * IntroBeat.at(progress, from: 0.2, to: 0.8))
        }
    }

    /// 5:42: a minute from Union the card turns green with "Your stop", then buzzes once.
    private var atYourStop: some View {
        let green = IntroBeat.at(progress, from: 0.22, to: 0.4)
        let buzz = IntroBeat.press(progress, from: 0.52, to: 0.7)
        return lockScreen(at: IntroSceneData.time(17, 42)) {
            ZStack {
                SceneRideCard(minutes: 1, travelled: 0.94).opacity(1 - green)
                SceneStopCard().opacity(green)
            }
            .rotationEffect(.degrees(2.5 * sin(buzz * .pi * 4)))
        }
    }

    /// The Lock Screen's clock over a card.
    private func lockScreen(at now: Date, @ViewBuilder card: () -> some View) -> some View {
        VStack(spacing: TTSpace.s4) {
            Text(verbatim: formatter.railTime(now))
                .font(TTFont.introClock)
                .monospacedDigit()
                .foregroundStyle(TTColor.ink)
                .contentTransition(.numericText())
            card()
        }
    }
}

/// The alerted train's countdown (board 36's first step, board 51's third slide): the line's tile and "Oakville to Union",
/// "12 min", the platform at the right and "5:13 PM · On time" under them.
struct SceneDepartureCard: View {
    /// 0 to 1: the platform pops in.
    var platform = 1.0
    @Environment(\.timeFormatter) private var formatter

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        LineTile(line: IntroSceneData.line, kind: .widgetSmall)
                        Text(verbatim: String(format: String(localized: "schedule.route_title"), IntroSceneData.from, IntroSceneData.to))
                            .font(TTFont.footnote)
                            .lineLimit(1)
                    }
                    Text(verbatim: TimeFormatter.duration(minutes: 12))
                        .font(TTFont.widgetTime)
                        .monospacedDigit()
                }
                Spacer(minLength: 0)
                VStack(alignment: .trailing, spacing: 6) {
                    Text("depart.platformLabel").font(TTFont.footnote).foregroundStyle(TTColor.inkSecondary)
                    PlatformBadge(number: "4", size: 15, palette: RideActivityStyle.platform)
                        .scaleEffect(0.6 + 0.4 * platform)
                        .opacity(platform)
                }
            }
            Text(verbatim: [formatter.time(IntroSceneData.time(17, 13)), String(localized: "status.on_time")].joined(separator: " · "))
                .font(TTFont.footnote)
                .foregroundStyle(TTColor.inkSecondary)
        }
        .modifier(SceneLockCard())
    }
}

/// The ride's card (board 36's second step): "To Union", the minutes to your stop, when it arrives, and the line with the
/// part travelled.
private struct SceneRideCard: View {
    let minutes: Int
    let travelled: Double
    @Environment(\.timeFormatter) private var formatter

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        LineTile(line: IntroSceneData.line, kind: .widgetSmall)
                        Text(verbatim: String(format: String(localized: "intro.lock.to"), IntroSceneData.to))
                            .font(TTFont.footnote)
                    }
                    Text(verbatim: TimeFormatter.duration(minutes: minutes))
                        .font(TTFont.widgetTime)
                        .monospacedDigit()
                        .contentTransition(.numericText())
                }
                Spacer(minLength: 0)
                VStack(alignment: .trailing, spacing: 2) {
                    Text("depart.arrivesLabel").font(TTFont.footnote).foregroundStyle(TTColor.inkSecondary)
                    Text(verbatim: formatter.time(IntroSceneData.time(17, 43))).font(TTFont.badgeLarge).monospacedDigit()
                }
            }
            SceneProgressRail(travelled: travelled)
        }
        .modifier(SceneLockCard())
    }
}

/// At your stop (board 36's third step): the card in the brand green, "Your stop" over "Union", "Arriving · Now" at the
/// right, and the line travelled to its end.
private struct SceneStopCard: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        LineTile(line: IntroSceneData.line, kind: .widgetSmall)
                        Text("intro.lock.your_stop").font(TTFont.footnote).opacity(0.85)
                    }
                    Text(verbatim: IntroSceneData.to).font(TTFont.widgetTime)
                }
                Spacer(minLength: 0)
                VStack(alignment: .trailing, spacing: 2) {
                    Text("intro.lock.arriving").font(TTFont.footnote).opacity(0.85)
                    Text("onboard.now").font(TTFont.badgeLarge)
                }
            }
            GeometryReader { proxy in
                let width = proxy.size.width
                ZStack(alignment: .leading) {
                    Capsule().fill(.white).frame(height: 3)
                    ForEach(0 ..< 4, id: \.self) { index in
                        Circle()
                            .strokeBorder(.white, lineWidth: 1.5)
                            .background(Circle().fill(index == 3 ? Color.white : RideActivityStyle.alertGreen))
                            .frame(width: 8, height: 8)
                            .position(x: 4 + (width - 8) * Double(index) / 3, y: 4)
                    }
                }
                .frame(height: 8)
            }
            .frame(height: 8)
        }
        .foregroundStyle(.white)
        .padding(TTSpace.s4)
        .frame(width: 300)
        .background(RideActivityStyle.alertGreen, in: RoundedRectangle(cornerRadius: 22))
    }
}

/// The Lock Screen card's ground: black in both appearances, the words in its own light ink.
private struct SceneLockCard: ViewModifier {
    func body(content: Content) -> some View {
        content
            .foregroundStyle(TTColor.ink)
            .padding(TTSpace.s4)
            .frame(width: 300)
            .background(TTColor.canvas, in: RoundedRectangle(cornerRadius: 22))
            .environment(\.colorScheme, .dark)
    }
}
