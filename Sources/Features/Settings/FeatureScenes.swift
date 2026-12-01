import SwiftUI

// The scenes of the features' pages and of Settings' film (TT-262, D134; boards 34 to 37), drawn from the app's own pieces
// (the route card, the bell and its capsule, the rail, the Lock Screen card) on Oakville to Union and the 5:13 PM train. One
// thing moves at a time; `progress` runs 0 to 1 over a step's 3 s, and 1 is the step's last frame, where a scene rests.

/// The names and times every scene uses: Oakville to Union, the 5:13 PM train arriving 5:43 PM.
enum IntroSceneData {
    static var from: String { shortName(of: "OA", on: "LW") ?? "Oakville" }
    static var to: String { StationNames.short(GONetwork.union.name) }
    static var line: Line { GONetwork.line("LW")?.line ?? Line(id: "LW", name: "Lakeshore West", colorHex: nil) }

    /// A clock time on an ordinary Thursday in Toronto.
    static func time(_ hour: Int, _ minute: Int) -> Date {
        ServiceDay(year: 2026, month: 11, day: 5).date(hour: hour, minute: minute)
    }

    private static func shortName(of id: String, on line: String) -> String? {
        GONetwork.line(line)?.stations.first { $0.id == id }.map { StationNames.short($0.name) }
    }
}

/// A card standing on the stage: the surface with the card shadow in light, raised in dark.
private struct SceneCard: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    var radius: CGFloat = TTRadius.lg

    func body(content: Content) -> some View {
        content
            .background(colorScheme == .dark ? TTColor.surfaceRaised : TTColor.surface, in: RoundedRectangle(cornerRadius: radius))
            .shadow(color: TTColor.ink.opacity(colorScheme == .dark ? 0 : 0.10), radius: 14, y: 6)
    }
}

/// The capsule Schedule shows under the route card or a bell, dark in both appearances as on the boards: the words, then
/// the action in the accent.
private struct SceneCapsule: View {
    let words: String
    let action: LocalizedStringKey
    var fingerShown = 0.0
    var press = 0.0

    var body: some View {
        HStack(spacing: TTSpace.s3) {
            Text(verbatim: words).foregroundStyle(TTColor.ink)
            Text(action)
                .foregroundStyle(TTColor.accent)
                .overlay { IntroFinger(shown: fingerShown, press: press) }
        }
        .font(TTFont.badgeLarge)
        .lineLimit(1)
        .padding(.horizontal, 18)
        .frame(height: 40)
        .background(TTColor.capsuleGlass, in: Capsule())
        .environment(\.colorScheme, .dark)
    }
}

/// A station's ring on a rail: the accent where the ride starts, grey at the other end.
private struct SceneRing: View {
    var isStart = false

    var body: some View {
        Circle()
            .strokeBorder(isStart ? TTColor.accent : TTColor.inkSecondary, lineWidth: 3)
            .background(Circle().fill(TTColor.surface))
            .frame(width: 18, height: 18)
    }
}

/// The phone's place, iOS's blue dot with its white rim.
private struct SceneLocationDot: View {
    var body: some View {
        Circle()
            // The system's location blue: the dot every map draws for the phone, not a colour of the app's own.
            .fill(Color.blue)
            .frame(width: 13, height: 13)
            .overlay(Circle().strokeBorder(.white, lineWidth: 2.5))
            .shadow(color: Color.blue.opacity(0.35), radius: 6)
    }
}

// MARK: Nearest station first

/// The route card, its names trading rows as the route turns (`turn` 0 to 1) and the arrow arriving on From (`arrow`).
struct SceneRouteCard: View {
    var turn = 1.0
    var arrow = 1.0
    private let rowHeight: CGFloat = 52

    var body: some View {
        ZStack(alignment: .topLeading) {
            // The markers: From's ring giving way to the arrow, the dots, To's ring.
            VStack(spacing: 0) {
                ZStack {
                    Circle().strokeBorder(TTColor.inkTertiary, lineWidth: 2).frame(width: 12, height: 12).opacity(1 - arrow)
                    Image(systemName: "location.fill")
                        .font(TTFont.badge)
                        .foregroundStyle(TTColor.accent)
                        .scaleEffect(0.6 + 0.4 * arrow)
                        .opacity(arrow)
                }
                .frame(height: rowHeight)
                VStack(spacing: 4) {
                    ForEach(0 ..< 4, id: \.self) { _ in Circle().fill(TTColor.inkTertiary).frame(width: 2, height: 2) }
                }
                .frame(height: 0)
                Circle().strokeBorder(TTColor.inkTertiary, lineWidth: 2).frame(width: 12, height: 12).frame(height: rowHeight)
            }
            .frame(width: 20)
            .padding(.leading, TTSpace.s4)

            Rectangle().fill(TTColor.hairline).frame(height: 1).padding(.leading, 48).offset(y: rowHeight)

            // Union stood on top before the turn, Oakville under it; they trade rows on the turn.
            name(IntroSceneData.to).offset(y: rowHeight * turn)
            name(IntroSceneData.from).offset(y: rowHeight * (1 - turn))
        }
        .frame(width: 262, height: rowHeight * 2, alignment: .topLeading)
        .clipped()
        .modifier(SceneCard())
    }

    private func name(_ text: String) -> some View {
        Text(verbatim: text)
            .font(TTFont.headline)
            .foregroundStyle(TTColor.ink)
            .frame(height: rowHeight)
            .padding(.leading, 48)
    }
}

/// Nearest station first's three steps (board 37): where you are, the route turning, Undo.
struct NearestStationScene: View {
    let step: Int
    let progress: Double

    var body: some View {
        switch step {
        case 0: whereYouAre
        case 1: SceneRouteCard(turn: IntroBeat.at(progress, from: 0.22, to: 0.52), arrow: IntroBeat.at(progress, from: 0.52, to: 0.70))
        default: undo
        }
    }

    /// The phone's dot moves towards Oakville, then "Oakville is closer".
    private var whereYouAre: some View {
        let near = IntroBeat.at(progress, from: 0.08, to: 0.5)
        let closer = IntroBeat.at(progress, from: 0.56, to: 0.72)
        return GeometryReader { proxy in
            let left: CGFloat = 52, right = proxy.size.width - 52, lineY: CGFloat = 140
            ZStack(alignment: .topLeading) {
                Text(verbatim: String(format: String(localized: "intro.nearest.closer"), IntroSceneData.from))
                    .font(TTFont.badgeLarge)
                    .foregroundStyle(TTColor.accent)
                    .padding(.horizontal, 14)
                    .frame(height: 32)
                    .background(TTColor.accentSoft, in: Capsule())
                    .scaleEffect(0.8 + 0.2 * closer)
                    .opacity(closer)
                    .frame(width: proxy.size.width)
                    .offset(y: 26)
                Capsule().fill(TTColor.hairline).frame(width: right - left, height: 4).offset(x: left, y: lineY - 2)
                SceneRing(isStart: true).position(x: left, y: lineY)
                SceneRing().position(x: right, y: lineY)
                label(IntroSceneData.from).position(x: left, y: lineY + 26)
                label(IntroSceneData.to).position(x: right, y: lineY + 26)
                SceneLocationDot()
                    .position(x: left + (right - left) * (0.62 - 0.52 * near), y: 104)
            }
        }
    }

    private func label(_ text: String) -> some View {
        Text(verbatim: text).font(TTFont.badge).foregroundStyle(TTColor.ink).fixedSize()
    }

    /// The route as it turned, then "Now from Oakville" with Undo, and the finger tapping it.
    private var undo: some View {
        let capsule = IntroBeat.at(progress, from: 0.08, to: 0.3)
        return VStack(spacing: 30) {
            SceneRouteCard()
            SceneCapsule(
                words: String(format: String(localized: "direction.capsule.turned"), IntroSceneData.from),
                action: "button.undo",
                fingerShown: IntroBeat.at(progress, from: 0.5, to: 0.62),
                press: IntroBeat.press(progress, from: 0.68, to: 0.86)
            )
            .offset(y: 12 * (1 - capsule))
            .opacity(capsule)
        }
    }
}

// MARK: Ride starts by itself

/// Ride starts by itself's three steps (board 35): the bell, the ride starting, the Lock Screen.
struct RideStartsScene: View {
    let step: Int
    let progress: Double
    @Environment(\.timeFormatter) private var formatter

    var body: some View {
        switch step {
        case 0: saveYourTrain
        case 1: SceneRide(progress: progress)
        default: lockScreen
        }
    }

    /// The train's card, the finger on its bell, the bell turning on and "Alert on" with Repeat.
    private var saveYourTrain: some View {
        let finger = IntroBeat.at(progress, from: 0.18, to: 0.3)
        let press = IntroBeat.press(progress, from: 0.34, to: 0.5)
        let on = progress >= 0.42
        let capsule = IntroBeat.at(progress, from: 0.54, to: 0.72)
        let departs = IntroSceneData.time(17, 13)
        return VStack(spacing: 28) {
            HStack(spacing: TTSpace.s3) {
                VStack(alignment: .leading, spacing: 4) {
                    timeText(departs)
                    Text(verbatim: [
                        String(format: String(localized: "schedule.route_title"), IntroSceneData.from, IntroSceneData.to),
                        String(localized: "status.on_time"),
                    ].joined(separator: " · "))
                        .font(TTFont.footnote)
                        .foregroundStyle(TTColor.inkSecondary)
                        .lineLimit(1)
                }
                Spacer(minLength: 0)
                Image(systemName: on ? "bell.fill" : "bell")
                    .font(TTFont.headline)
                    .foregroundStyle(on ? TTColor.onAccent : TTColor.inkSecondary)
                    .frame(width: 44, height: 44)
                    .background(on ? TTColor.accent : TTColor.surfaceRaised, in: Circle())
                    .settingsPop(trigger: on, from: 0.8)
                    .overlay { IntroFinger(shown: finger, press: press) }
            }
            .padding(.leading, 18)
            .padding(.trailing, 14)
            .frame(width: 290, height: 84)
            .modifier(SceneCard())
            SceneCapsule(words: String(localized: "button.alert_on"), action: "button.repeat")
                .offset(y: 12 * (1 - capsule))
                .opacity(capsule)
        }
    }

    /// "5:13" with a small "PM" where the format has one.
    private func timeText(_ date: Date) -> some View {
        let full = formatter.time(date)
        let clock = formatter.railTime(date)
        let period = full.dropFirst(clock.count).trimmingCharacters(in: .whitespaces)
        return HStack(alignment: .firstTextBaseline, spacing: 3) {
            Text(verbatim: clock).font(TTFont.stripMinutes).monospacedDigit()
            if !period.isEmpty { Text(verbatim: period).font(TTFont.badge) }
        }
        .foregroundStyle(TTColor.ink)
    }

    /// The Lock Screen: the clock over the ride's card, the minutes going down one and the card buzzing before your stop.
    private var lockScreen: some View {
        let later = progress >= 0.5
        let now = IntroSceneData.time(17, later ? 20 : 19)
        let arrives = IntroSceneData.time(17, 43)
        let minutes = Int(arrives.timeIntervalSince(now) / 60)
        let travelled = 0.42 + 0.08 * IntroBeat.at(progress, from: 0.3, to: 0.7)
        let buzz = IntroBeat.press(progress, from: 0.74, to: 0.9)
        return VStack(spacing: TTSpace.s4) {
            Text(verbatim: formatter.railTime(now))
                .font(TTFont.introClock)
                .monospacedDigit()
                .foregroundStyle(TTColor.ink)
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
                        Text(verbatim: formatter.time(arrives)).font(TTFont.badgeLarge).monospacedDigit()
                    }
                }
                SceneProgressRail(travelled: travelled)
            }
            .foregroundStyle(TTColor.ink)
            .padding(TTSpace.s4)
            .frame(width: 300)
            .background(TTColor.canvas, in: RoundedRectangle(cornerRadius: 22))
            .environment(\.colorScheme, .dark)
            .rotationEffect(.degrees(2.5 * sin(buzz * .pi * 4)))
        }
    }
}

/// The Lock Screen card's line: the stops as small rings, the part travelled in the accent. Also the Lock Screen card's
/// page (`LockCardScene`, TT-264).
struct SceneProgressRail: View {
    let travelled: Double

    var body: some View {
        GeometryReader { proxy in
            let width = proxy.size.width
            ZStack(alignment: .leading) {
                Capsule().fill(TTColor.inkTertiary.opacity(0.6)).frame(height: 3)
                Capsule().fill(TTColor.accent).frame(width: width * travelled, height: 3)
                ForEach(0 ..< 4, id: \.self) { index in
                    Circle()
                        .strokeBorder(TTColor.ink.opacity(0.8), lineWidth: 1.5)
                        .background(Circle().fill(TTColor.canvas))
                        .frame(width: 8, height: 8)
                        .position(x: 4 + (width - 8) * Double(index) / 3, y: 4)
                }
            }
            .frame(height: 8)
        }
        .frame(height: 8)
    }
}

/// "You’re on board" over the rail, the train and the phone's dot leaving Oakville together. Also the film's slide.
struct SceneRide: View {
    let progress: Double

    var body: some View {
        let mark = IntroBeat.at(progress, from: 0.06, to: 0.22)
        let moved = 0.08 + 0.7 * IntroBeat.at(progress, from: 0.18, to: 0.96)
        return GeometryReader { proxy in
            let left: CGFloat = 52, right = proxy.size.width - 52, lineY: CGFloat = 150
            let trainX = left + (right - left) * moved
            ZStack(alignment: .topLeading) {
                OnBoardMark()
                    .padding(.horizontal, 12)
                    .frame(height: 30)
                    .background(TTColor.accentSoft, in: Capsule())
                    .scaleEffect(0.8 + 0.2 * mark)
                    .opacity(mark)
                    .frame(width: proxy.size.width)
                    .offset(y: 22)
                Capsule().fill(TTColor.hairline).frame(width: right - left, height: 4).offset(x: left, y: lineY - 2)
                Capsule().fill(TTColor.accent).frame(width: trainX - left, height: 4).offset(x: left, y: lineY - 2)
                SceneRing(isStart: true).position(x: left, y: lineY)
                SceneRing().position(x: right, y: lineY)
                Text(verbatim: IntroSceneData.from).font(TTFont.badge).foregroundStyle(TTColor.inkSecondary).fixedSize()
                    .position(x: left, y: lineY + 24)
                Text(verbatim: IntroSceneData.to).font(TTFont.badge).foregroundStyle(TTColor.inkSecondary).fixedSize()
                    .position(x: right, y: lineY + 24)
                TrainGlyph()
                    .fill(TTColor.onAccent, style: FillStyle(eoFill: true))
                    .frame(width: 20, height: 20)
                    .frame(width: 40, height: 40)
                    .background(TTColor.accent, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                    .position(x: trainX, y: lineY - 38)
                SceneLocationDot().position(x: trainX, y: lineY - 76)
            }
        }
    }
}

// MARK: Widgets

/// Widgets' three steps (board 34, TT-263) on a small Home Screen: a finger holds until the apps wiggle; Edit is tapped,
/// its menu drops and Add Widget is tapped; Next train lands in the grid with a check. The last step is also the film's
/// slide. Drawn in a 350 × 230 pt frame: the apps 44 pt on a 86 × 70 pt grid.
struct WidgetsScene: View {
    let step: Int
    let progress: Double

    /// A stand-in app on the Home Screen: plain, three soft colours, and Train Times itself.
    enum App {
        case plain, blue, peach, pink, trainTimes
    }

    struct Placed {
        let app: App
        let x: CGFloat
        let y: CGFloat
    }

    static let size = CGSize(width: 350, height: 230)
    /// The three rows of apps, as the first two steps show them.
    static let homeScreen: [Placed] = [
        Placed(app: .blue, x: 24, y: 44), Placed(app: .plain, x: 110, y: 44), Placed(app: .peach, x: 196, y: 44),
        Placed(app: .plain, x: 282, y: 44), Placed(app: .plain, x: 24, y: 114), Placed(app: .pink, x: 110, y: 114),
        Placed(app: .trainTimes, x: 196, y: 114), Placed(app: .plain, x: 282, y: 114), Placed(app: .peach, x: 24, y: 184),
        Placed(app: .blue, x: 110, y: 184),
    ]
    /// The last step: the widget takes the first two columns of the top two rows, the apps move over.
    static let withWidget: [Placed] = [
        Placed(app: .peach, x: 196, y: 44), Placed(app: .plain, x: 282, y: 44), Placed(app: .trainTimes, x: 196, y: 114),
        Placed(app: .plain, x: 282, y: 114), Placed(app: .peach, x: 24, y: 184), Placed(app: .blue, x: 110, y: 184),
        Placed(app: .plain, x: 196, y: 184), Placed(app: .plain, x: 282, y: 184),
    ]

    var body: some View {
        ZStack(alignment: .topLeading) {
            switch step {
            case 0: hold
            case 1: addWidget
            default: dropIn
            }
        }
        .frame(width: Self.size.width, height: Self.size.height, alignment: .topLeading)
    }

    /// A finger touches an empty spot and holds; the apps wiggle until it lets go.
    @ViewBuilder
    private var hold: some View {
        let wiggle = 2.5 * cos((progress - 0.42) * 2 * .pi * 5) * IntroBeat.at(progress, from: 0.38, to: 0.46)
        ForEach(Array(Self.homeScreen.enumerated()), id: \.offset) { index, placed in
            SceneApp(app: placed.app)
                .rotationEffect(.degrees(index.isMultiple(of: 2) ? wiggle : -wiggle))
                .offset(x: placed.x, y: placed.y)
        }
        IntroFinger(shown: IntroBeat.at(progress, from: 0.12, to: 0.24), press: IntroBeat.at(progress, from: 0.26, to: 0.36))
            .position(x: 240, y: 206)
    }

    /// The apps step back, Edit is tapped and its menu drops, then Add Widget is tapped.
    @ViewBuilder
    private var addWidget: some View {
        let editPress = IntroBeat.press(progress, from: 0.11, to: 0.29)
        let editOn = progress >= 0.2
        let menu = IntroBeat.at(progress, from: 0.26, to: 0.38)
        let picked = progress >= 0.66
        ForEach(Array(Self.homeScreen.enumerated()), id: \.offset) { _, placed in
            SceneApp(app: placed.app).opacity(0.45).offset(x: placed.x, y: placed.y)
        }
        Text("intro.widgets.edit")
            .font(TTFont.badge)
            .foregroundStyle(TTColor.ink)
            .padding(.horizontal, 13)
            .frame(height: 28)
            .background(editOn ? TTColor.accentSoft : TTColor.surfaceRaised, in: Capsule())
            .scaleEffect(1 - 0.1 * editPress)
            .offset(x: 24, y: 0)
        VStack(alignment: .leading, spacing: 0) {
            menuItem("intro.widgets.add_widget", picked: picked)
            menuItem("intro.widgets.customize")
            menuItem("intro.widgets.edit_pages")
        }
        .padding(5)
        .frame(width: 186, alignment: .leading)
        .background(TTColor.canvas, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .shadow(color: TTColor.ink.opacity(0.2), radius: 15, y: 6)
        .scaleEffect(0.8 + 0.2 * menu, anchor: UnitPoint(x: 0.2, y: 0))
        .opacity(menu)
        .offset(x: 24, y: 36)
        IntroFinger(
            shown: IntroBeat.at(progress, from: 0.02, to: 0.1) * (1 - IntroBeat.at(progress, from: 0.24, to: 0.32)),
            press: IntroBeat.press(progress, from: 0.1, to: 0.26)
        )
        .position(x: 50, y: 14)
        IntroFinger(shown: IntroBeat.at(progress, from: 0.5, to: 0.58), press: IntroBeat.press(progress, from: 0.58, to: 0.74))
            .position(x: 150, y: 60)
    }

    private func menuItem(_ title: LocalizedStringKey, picked: Bool = false) -> some View {
        Text(title)
            .font(picked ? TTFont.badgeLarge : TTFont.subhead)
            .foregroundStyle(picked ? TTColor.accent : TTColor.ink)
            .lineLimit(1)
            .padding(.horizontal, 11)
            .frame(maxWidth: .infinity, minHeight: 38, alignment: .leading)
            .background(picked ? TTColor.accentSoft : .clear, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
    }

    /// Next train drops into its place with a little bounce, then the check pops on its corner.
    @ViewBuilder
    private var dropIn: some View {
        let seconds = IntroSteps.stepLength
        let drop = progress < 0.04 ? 0 : TTMotion.turnCurve.progress(at: (progress - 0.04) * seconds)
        let check = progress < 0.4 ? 0 : TTMotion.popCurve.progress(at: (progress - 0.4) * seconds)
        ForEach(Array(Self.withWidget.enumerated()), id: \.offset) { _, placed in
            SceneApp(app: placed.app).offset(x: placed.x, y: placed.y)
        }
        SceneWidget()
            .scaleEffect(1.25 - 0.25 * drop)
            .offset(x: 30, y: 42 - 22 * (1 - drop))
            .opacity(IntroBeat.at(progress, from: 0.04, to: 0.14))
        Image(systemName: "checkmark")
            .font(TTFont.badge)
            .foregroundStyle(TTColor.onAccent)
            .frame(width: 30, height: 30)
            .background(TTColor.accent, in: Circle())
            .scaleEffect(0.3 + 0.7 * check)
            .opacity(IntroBeat.at(progress, from: 0.4, to: 0.48))
            .position(x: 147, y: 43)
    }
}

/// An app on the scene's Home Screen: a 44 pt rounded square, Train Times with its own mark.
private struct SceneApp: View {
    let app: WidgetsScene.App

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 12, style: .continuous)
        Group {
            if app == .trainTimes {
                // The app icon keeps its light green in dark, as on the Home Screen.
                Image("TrainTimesSymbol")
                    .resizable()
                    .renderingMode(.template)
                    .foregroundStyle(TTColor.onAccent)
                    .background(TTColor.accent)
                    .environment(\.colorScheme, .light)
            } else {
                shape.fill(fill)
            }
        }
        .frame(width: 44, height: 44)
        .clipShape(shape)
    }

    /// Soft stand-ins for other apps, from the tokens: sun, snow and cancel tinted down.
    private var fill: Color {
        switch app {
        case .plain, .trainTimes: TTColor.surfaceRaised
        case .blue: TTColor.weatherSnow.opacity(0.35)
        case .peach: TTColor.weatherSun.opacity(0.35)
        case .pink: TTColor.cancelInk.opacity(0.22)
        }
    }
}

/// The small Next train widget as it lands: the line and the station, the 5:13 PM train and "in 12 min".
private struct SceneWidget: View {
    @Environment(\.timeFormatter) private var formatter
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let departs = IntroSceneData.time(17, 13)
        let full = formatter.time(departs)
        let clock = formatter.railTime(departs)
        let period = full.dropFirst(clock.count).trimmingCharacters(in: .whitespaces)
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 4) {
                LineTile(line: IntroSceneData.line, kind: .widgetSmall)
                    .scaleEffect(0.7)
                    .frame(width: 14, height: 14)
                Text(verbatim: IntroSceneData.from)
                    .font(TTFont.introMini)
                    .foregroundStyle(TTColor.inkSecondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 0)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(verbatim: clock).font(TTFont.stripMinutes).monospacedDigit()
                if !period.isEmpty { Text(verbatim: period).font(TTFont.introMini) }
            }
            .foregroundStyle(TTColor.ink)
            HStack(spacing: 3) {
                Text("widget.in")
                Text(verbatim: TimeFormatter.duration(minutes: 12)).monospacedDigit()
            }
            .font(TTFont.introMini)
            .foregroundStyle(TTColor.accent)
        }
        .padding(11)
        .frame(width: 118, height: 118, alignment: .leading)
        .background(TTColor.canvas, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .shadow(color: TTColor.ink.opacity(colorScheme == .dark ? 0 : 0.18), radius: 13, y: 5)
    }
}

// MARK: The film

/// A feature's slide in Settings' film: its scene, scaled to the film's 136 pt.
struct FilmSlide: View {
    let feature: IntroFeature
    let progress: Double

    var body: some View {
        Group {
            switch feature {
            case .nearestStation:
                SceneRouteCard(turn: IntroBeat.at(progress, from: 0.2, to: 0.45), arrow: IntroBeat.at(progress, from: 0.45, to: 0.6))
                    .scaleEffect(0.95)
            case .autoRide:
                SceneRide(progress: progress)
                    .frame(height: IntroMetrics.sceneHeight)
                    .scaleEffect(0.72)
                    .offset(y: 6)
            case .lockCard:
                // Board 51's third slide: the countdown card, its platform popping in.
                SceneDepartureCard(platform: IntroBeat.at(progress, from: 0.3, to: 0.45))
                    .scaleEffect(0.86)
            case .widgets:
                // The top two rows, the widget and its check.
                WidgetsScene(step: 2, progress: progress)
                    .scaleEffect(0.92)
                    .offset(y: 20)
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: SettingsFilm.height)
        .clipped()
    }
}
