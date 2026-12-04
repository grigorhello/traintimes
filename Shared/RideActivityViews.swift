import AppIntents
import SwiftUI

// The On board Live Activity's views (TT-174, D67; one card for every moment since TT-205, D93, after the Live view canvas's
// boards 3, 12, 13 and 15). The widget extension draws them on the Lock Screen and in the Dynamic Island; they live here,
// beside the attributes, so the app's snapshot tests can draw them too. The activity is dark in both appearances (the
// island is always black), so these views keep their own palette rather than the app's tokens, which the extension does
// not have.

/// The activity's colours: white for the number, mint for boarding (the platform's number too, TT-233) and from "is next"
/// on, white on the green card; amber for a late train's clock time; grey once stale.
struct RideActivityStyle {
    static let mint = Color(red: 110 / 255, green: 231 / 255, blue: 183 / 255)
    /// The dark delay ink, #FDE68A: a late train's clock time and its delay.
    static let amber = Color(red: 253 / 255, green: 230 / 255, blue: 138 / 255)
    /// Yes's ink on the mint pill, #06281C (TT-231).
    static let askYesInk = Color(red: 6 / 255, green: 40 / 255, blue: 28 / 255)
    /// Brand green, #0C7B53: the card arriving and at your stop.
    static let alertGreen = Color(red: 12 / 255, green: 123 / 255, blue: 83 / 255)
    /// The Lock Screen card, #1C202A, at 78 % over the wallpaper.
    static let lockGround = Color(red: 28 / 255, green: 32 / 255, blue: 42 / 255).opacity(0.78)
    /// The train's disc on the Lock Screen card, which hides the stop line under it.
    static let lockDisc = Color(red: 30 / 255, green: 35 / 255, blue: 46 / 255)
    /// The wrong train warning's ground on the Lock Screen, #92400E, the app's Delay ink, all text white on it (TT-250,
    /// D127): it wins over the arriving green and over Not on it.
    static let wrongGround = Color(red: 146 / 255, green: 64 / 255, blue: 14 / 255)

    /// The platform pill (TT-199): the number in white on a white tint; until it is posted the dash in white at 50 % in an
    /// outline, white at 22 %, with no fill (TT-272, D140, the Live view canvas's boards 61 and 62).
    static let platform = PlatformBadge.Palette(
        numberInk: .white, numberFill: .white.opacity(0.16), dashInk: .white.opacity(0.5), dashFill: .clear,
        dashEdge: .white.opacity(0.22)
    )
    /// The pill while the train is boarding (TT-233, D114; TT-272, D140): filled mint with the dark number, under "Boarding"
    /// in mint; the dash as before boarding.
    static let boardingPlatform = PlatformBadge.Palette(
        numberInk: RideActivityStyle.askYesInk, numberFill: RideActivityStyle.mint, dashInk: .white.opacity(0.5),
        dashFill: .clear, dashEdge: .white.opacity(0.22)
    )
    /// The departure card's pill grown to the number's row (TT-272, D140): 44 pt tall, at least 56 pt wide, 14 pt at the
    /// sides, 13 pt corners, the number at 30 pt bold; Union's pair "12/13" in the same pill, wider.
    static let pillSize: CGFloat = 30
    static let pillMetrics = PlatformBadge.Metrics(
        height: 44, minWidth: 56, padding: 14, radius: 13, tracking: -0.8, dash: CGSize(width: 16, height: 3)
    )

    /// The card is brand green (on the Lock Screen, arriving and at your stop); the island stays black and its text goes
    /// mint instead.
    let isGreen: Bool
    let isStale: Bool
    /// The number turns mint: boarding, and from "is next" on.
    let isClose: Bool
    /// A late train: the clock time and the arrival in amber.
    let isLate: Bool
    /// What the train's disc is filled with: the card's colour, the island's black or the green.
    let surface: Color
    /// The Dynamic Island: the wrong train question in amber on its black (TT-250).
    var isIsland = false

    /// The Lock Screen card.
    static func lock(_ state: RideActivityAttributes.ContentState, isStale: Bool) -> RideActivityStyle {
        RideActivityStyle(
            isGreen: state.isGreen, isStale: isStale, isClose: state.isClose, isLate: state.late,
            surface: state.isGreen ? alertGreen : lockDisc
        )
    }

    /// The Dynamic Island, black in every moment (iOS draws it so).
    static func island(_ state: RideActivityAttributes.ContentState, isStale: Bool) -> RideActivityStyle {
        RideActivityStyle(
            isGreen: false, isStale: isStale, isClose: state.isClose, isLate: state.late, surface: .black, isIsland: true
        )
    }

    private var grey: Color { .white.opacity(0.45) }

    /// The big number: white, mint when close (white on the green card).
    var number: Color { isStale ? grey : isGreen ? .white : isClose ? Self.mint : .white }
    /// The one line's words: grey on the dark card, mint in the island once close, light on green.
    var line: Color { isGreen ? .white.opacity(0.86) : isClose && !isStale ? Self.mint : .white.opacity(0.72) }
    /// The clock time in the line before departure: white semibold, amber when late.
    var time: Color { isStale ? grey : isLate ? Self.amber : .white }
    /// The label at the right, "Platform", "Arrives".
    var label: Color { .white.opacity(isGreen ? 0.82 : 0.72) }
    /// The value under it, "5:43 PM": white, amber when late.
    var value: Color { isStale ? grey : isLate ? Self.amber : .white }
    /// The platform pill before departure: filled mint while the train is boarding, on the Lock Screen and in the island
    /// alike (TT-233, TT-272); white before that and once stale, as the line's words are.
    var pill: PlatformBadge.Palette { isClose && !isStale ? Self.boardingPlatform : Self.platform }
    /// The stop line's done part, the train and the pin.
    var tint: Color { isStale ? grey : isGreen ? .white : Self.mint }
    var track: Color { .white.opacity(isGreen ? 0.35 : 0.22) }
    var stopDot: Color { .white.opacity(isGreen ? 0.4 : 0.45) }
    /// The ring of a station the train does not stop at, before it is passed.
    var skippedDot: Color { .white.opacity(0.4) }
    var tileEdge: Color { .white.opacity(isGreen ? 0.4 : 0.16) }
}

extension EnvironmentValues {
    /// Snapshot tests stop the countdown at this time, so it draws the same on every run; nil lets it run on the device.
    @Entry var rideActivityPausedAt: Date? = nil
}

// MARK: Pieces

/// The line's code on a tile in its colour (D49): 26 pt on the card and in the minimal island, 22 pt in the compact one.
struct RideActivityTile: View {
    enum Size {
        case card, compact, minimal
    }

    let attributes: RideActivityAttributes
    let size: Size
    var edge: Color = .clear

    var body: some View {
        let metrics = metrics
        Text(verbatim: attributes.lineCode)
            .font(.system(size: metrics.font, weight: .bold))
            .tracking(metrics.tracking)
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            .foregroundStyle(.white)
            .frame(width: metrics.side, height: metrics.side)
            .background(Self.color(hex: attributes.lineColorHex), in: RoundedRectangle(cornerRadius: metrics.radius))
            .overlay(RoundedRectangle(cornerRadius: metrics.radius).strokeBorder(edge, lineWidth: 1))
    }

    private var metrics: (side: CGFloat, radius: CGFloat, font: CGFloat, tracking: CGFloat) {
        switch size {
        case .card: (26, 7, 11, 0.3)
        case .compact: (22, 6, 9, 0.3)
        case .minimal: (26, 7, 10, 0.3)
        }
    }

    /// "#8B1A31"; grey without one.
    static func color(hex: String?) -> Color {
        let digits = hex.map { $0.hasPrefix("#") ? String($0.dropFirst()) : $0 } ?? ""
        guard digits.count == 6, let value = UInt32(digits, radix: 16) else { return .white.opacity(0.3) }
        return Color(
            red: Double((value >> 16) & 0xFF) / 255,
            green: Double((value >> 8) & 0xFF) / 255,
            blue: Double(value & 0xFF) / 255
        )
    }
}

/// The big number: whole minutes, "15 min" (TT-219, D97: no seconds), text the app and the alert server update when the
/// minute changes, since iOS has no live "15 min" format; "Now" at your stop. "Departing", while a train stands at its
/// platform past its time (TT-233, D114), is the same text: sized to its words on the card, beside the delay and the pill,
/// and scaled down into the compact island's 48 pt by the minutes' own scale factor (it needs about 0.7; 0.6 is allowed).
/// A push from an older alert server, with no minutes, still shows timer text running to `countdownEnd` ("11:59"), in a
/// fixed width so what stands beside it does not shift as the digits change.
struct RideActivityCountdown: View {
    let state: RideActivityAttributes.ContentState
    let color: Color
    let fontSize: CGFloat
    /// The timer's width, wide enough for "29:59": a narrower frame cuts "12:00" to "12:…".
    let width: CGFloat
    /// The minutes' width: nil sizes them to their words (the card), a number fits them in it (the compact island).
    var minutesWidth: CGFloat? = nil
    var alignment: Alignment = .leading
    @Environment(\.rideActivityPausedAt) private var pausedAt

    var body: some View {
        if let minutes = state.minutes {
            Text(minutes)
                .modifier(Styled(countdown: self))
                .minimumScaleFactor(0.6)
                .frame(width: minutesWidth, alignment: alignment)
        } else {
            Group {
                if let end = state.countdownEnd {
                    let start = min(end, pausedAt ?? Date())
                    Text(timerInterval: start...end, pauseTime: pausedAt, countsDown: true, showsHours: false)
                } else {
                    Text(state.now)
                }
            }
            .modifier(Styled(countdown: self))
            .frame(width: width, alignment: alignment)
        }
    }

    private struct Styled: ViewModifier {
        let countdown: RideActivityCountdown

        func body(content: Content) -> some View {
            content
                .font(.system(size: countdown.fontSize, weight: countdown.fontSize > 20 ? .bold : .semibold))
                .tracking(countdown.fontSize > 20 ? -1 : -0.2)
                .monospacedDigit()
                .lineLimit(1)
                .multilineTextAlignment(countdown.alignment == .leading ? .leading : .trailing)
                .foregroundStyle(countdown.color)
        }
    }
}

/// The stop line, no words (kept on the ride cards: Grigor asked for it back, TT-205): a dot for each stop (the origin's
/// larger), your stop's pin at the end, mint behind the train; the train glyph alone on a disc of the background's colour,
/// moving with a 0.6 s ease on each update. A station the train does not stop at is a hollow dot, mint once passed (TT-232,
/// D111, board 40). On an express the bolt rides beside the train, left of it, on one capsule of the background's colour
/// under both, still (an activity does not loop), and the train's centre stays 10 pt inside the line's ends (22 pt from the
/// left one while the bolt shows), clear of the open island's corner cut (TT-244, D121, boards 49 and 50).
struct RideActivityBar: View {
    let stopCount: Int
    let position: Double
    /// The dots the train does not stop at.
    var skipped: [Int] = []
    var showsBolt = false
    let style: RideActivityStyle

    static let height: CGFloat = 20
    /// The bolt's box (the compact island's), its left edge this far left of the train's 24 pt box, and the capsule under
    /// the bolt and the train, from 22 pt left of the train's centre to the disc's right edge.
    private static let bolt: CGFloat = 14
    private static let boltLead: CGFloat = 10
    private static let plate: CGFloat = 33

    var body: some View {
        GeometryReader { geometry in
            let layout = Layout(width: geometry.size.width, stops: max(2, stopCount))
            let at = min(max(position, 0), Double(layout.stops - 1))
            let passed = Int(at.rounded(.down))
            let mid = Self.height / 2
            ZStack(alignment: .topLeading) {
                ForEach(0..<(layout.stops - 1), id: \.self) { index in
                    let fill: Double = index < passed ? 1 : index == passed ? at - Double(passed) : 0
                    ZStack(alignment: .leading) {
                        Capsule().fill(style.track)
                        Capsule().fill(style.tint).frame(width: layout.segment * CGFloat(fill))
                    }
                    .frame(width: layout.segment, height: 3)
                    .position(x: layout.segmentStart(index) + layout.segment / 2, y: mid)
                }
                ForEach(0..<(layout.stops - 1), id: \.self) { stop in
                    if skipped.contains(stop) {
                        Circle()
                            .strokeBorder(stop <= passed ? style.tint : style.skippedDot, lineWidth: 1.5)
                            .frame(width: 7, height: 7)
                            .position(x: layout.center(of: stop), y: mid)
                    } else {
                        Circle()
                            .fill(stop <= passed ? style.tint : style.stopDot)
                            .frame(width: stop == 0 ? 9 : 7, height: stop == 0 ? 9 : 7)
                            .position(x: layout.center(of: stop), y: mid)
                    }
                }
                RideActivityPin()
                    .fill(style.tint, style: FillStyle(eoFill: true))
                    .frame(width: 16, height: 16)
                    .position(x: layout.center(of: layout.stops - 1), y: mid)
                ZStack {
                    Circle().fill(style.surface).frame(width: 22, height: 22)
                    TrainGlyph()
                        .fill(style.tint, style: FillStyle(eoFill: true))
                        .frame(width: 24, height: 24)
                }
                // The plate and the bolt hang outside the 24 pt box, so `.position` still places the train's centre.
                .background(alignment: .trailing) {
                    if showsBolt {
                        Capsule().fill(style.surface).frame(width: Self.plate, height: 22).offset(x: -1)
                    }
                }
                .overlay(alignment: .leading) {
                    if showsBolt {
                        RideActivityBolt(size: Self.bolt, color: style.tint).offset(x: -Self.boltLead)
                    }
                }
                .position(x: layout.trainX(at, showsBolt: showsBolt), y: mid)
                .animation(.easeInOut(duration: 0.6), value: position)
            }
        }
        .frame(height: Self.height)
    }

    /// The board's flex row: the origin's 9 pt dot and 1 pt margins, 7 pt dots with 1 pt margins, the 16 pt pin after a
    /// 2 pt margin, and equal segments between.
    struct Layout {
        let width: CGFloat
        let stops: Int

        /// The nearest the train's centre comes to either end of the line, and to the left end while the bolt shows
        /// (TT-244, D121). Here, not on `RideActivityBar`, whose statics are main-actor isolated.
        static let end: CGFloat = 10
        static let boltEnd: CGFloat = 22

        var segment: CGFloat {
            max(0, (width - 11 - 9 * CGFloat(stops - 2) - 18) / CGFloat(stops - 1))
        }

        /// Where the segment from stop `index` to the next one starts.
        func segmentStart(_ index: Int) -> CGFloat {
            11 + CGFloat(index) * (segment + 9)
        }

        func center(of stop: Int) -> CGFloat {
            if stop <= 0 { return 5.5 }
            if stop >= stops - 1 { return width - 8 }
            return segmentStart(stop) - 4.5
        }

        /// The train at `position` stops from the origin: on a stop's dot, else along the segment after it.
        func x(_ position: Double) -> CGFloat {
            let index = Int(position.rounded(.down))
            let fraction = position - Double(index)
            guard index < stops - 1, fraction > 0.001 else { return center(of: min(index, stops - 1)) }
            return segmentStart(index) + segment * fraction
        }

        /// Where the train is drawn: `x(position)`, kept on the line, clear of the open island's corner cut (TT-244).
        func trainX(_ position: Double, showsBolt: Bool) -> CGFloat {
            min(max(x(position), showsBolt ? Self.boltEnd : Self.end), width - Self.end)
        }
    }
}

/// The express bolt on the activity (TT-232): the Schedule card's glyph, no background, in a `size` box.
struct RideActivityBolt: View {
    let size: CGFloat
    let color: Color

    var body: some View {
        Image(systemName: "bolt.fill")
            .font(.system(size: size - 2, weight: .semibold))
            .foregroundStyle(color)
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
}

/// Your stop's pin at the end of the bar, with its hole, in a 24 unit box.
struct RideActivityPin: Shape {
    func path(in rect: CGRect) -> Path {
        let scale = min(rect.width, rect.height) / 24
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
            CGPoint(x: rect.minX + x * scale, y: rect.minY + y * scale)
        }
        var path = Path()
        path.move(to: point(12, 22.5))
        path.addCurve(to: point(19.5, 9.8), control1: point(12, 22.5), control2: point(19.5, 15.9))
        // Over the top: clockwise in the y-up sense SwiftUI's flag uses.
        path.addArc(
            center: point(12, 9.8), radius: 7.5 * scale, startAngle: .degrees(0), endAngle: .degrees(180), clockwise: true
        )
        path.addCurve(to: point(12, 22.5), control1: point(4.5, 15.9), control2: point(12, 22.5))
        path.closeSubpath()
        path.addEllipse(in: CGRect(origin: point(9.2, 7), size: CGSize(width: 5.6 * scale, height: 5.6 * scale)))
        return path
    }
}

// MARK: The card

extension RideActivityAttributes.ContentState {
    /// "5:13 PM" at the start of "5:13 PM departs in", "7:13" or "07:13" in 24-hour format: set in semibold.
    static func leadingTime(_ text: String) -> String? {
        let words = text.split(separator: " ")
        guard let first = words.first, first.contains(":") else { return nil }
        if words.count > 1, words[1] == "AM" || words[1] == "PM" { return "\(first) \(words[1])" }
        return String(first)
    }
}

/// The one card (TT-205, D93) on the Lock Screen and in the expanded island: the line's tile and the one line with the
/// label at the right; the number at 40 pt with the value under the label ("Platform" over the pill before departure,
/// "Arrives" over "5:43 PM" during the ride); during the ride the stop line under both. Arriving and at your stop the right
/// side is empty, and 5 s after your stop the ride's wish takes "Now"'s place (TT-229, D108). Before departure (TT-272,
/// D140; the Live view canvas's boards 61 and 62) the line is "**8:22 AM** from **Clarkson**" and the pill grows to the
/// number's row, its number at 30 pt; while the train boards "Boarding" in mint over the filled pill. Sizes 40, 32, 30, 26
/// and 15 pt; under 160 pt tall with the Lock Screen's padding.
struct RideActivityCard: View {
    let attributes: RideActivityAttributes
    let state: RideActivityAttributes.ContentState
    let style: RideActivityStyle

    var body: some View {
        // A stale question or warning (nobody ended it) has no buttons: "Updated 5:26 PM" on the plain card.
        if let wrong = state.wrong, !style.isStale {
            warning(wrong)
        } else if state.isAsking, !style.isStale {
            asking
        } else {
            card
        }
    }

    /// The wrong train warning (TT-250, D127; the Live view canvas's boards 51 to 53): the tile and why ("Doesn’t stop at
    /// **Clarkson**"), then "Wrong train?" at 26 pt with one 44 pt pill, "I’m fine" (white on white at 24 %, at least 104 pt),
    /// then X's next stop and its time ("Next stop **Oakville** · 5:38 PM"), every line white at 15 pt. The same on a ride card
    /// and a departure card; on the Lock Screen on the amber ground, in the island on black with the question in amber.
    /// "I’m fine" takes the warning away in the background (`WrongTrainFineIntent`) and keeps the ride's card.
    private func warning(_ wrong: RideActivityAttributes.ContentState.Wrong) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                RideActivityTile(attributes: attributes, size: .card, edge: style.tileEdge)
                Text(Self.strong(wrong.reason, wrong.stop))
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                Spacer(minLength: 0)
            }
            HStack(spacing: 10) {
                Text("wrong.title")
                    .font(.system(size: 26, weight: .bold))
                    .tracking(-0.6)
                    .foregroundStyle(style.isIsland ? RideActivityStyle.amber : .white)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                Spacer(minLength: 0)
                Button(intent: WrongTrainFineIntent(attributes)) {
                    RideActivityAnswer(title: "wrong.fine", ink: .white, fill: .white.opacity(0.24), minWidth: 104)
                }
                .buttonStyle(.plain)
            }
            .frame(height: 44)
            Text(Self.strong(wrong.next, wrong.nextStop))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
    }

    /// A warning's line at 15 pt, white and medium, with the station's name in it bold.
    private static func strong(_ words: String, _ name: String) -> AttributedString {
        var text = AttributedString(words)
        text.font = .system(size: 15, weight: .medium)
        text.foregroundColor = .white
        text.tracking = -0.2
        if !name.isEmpty, let range = text.range(of: name) {
            text[range].font = .system(size: 15, weight: .bold)
        }
        return text
    }

    /// The departure question (TT-231, D110; the Live view canvas's boards 31 and 32): "**4:29 PM** departed" in the line,
    /// nothing at the right, then "On board?" at 26 pt with Yes (mint) and No (glass), 44 pt pills at 17 pt. Yes opens the app
    /// into the ride (`traintimes://departure/board`); No ends the card in the background (`DeclineDepartureIntent`).
    private var asking: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                RideActivityTile(attributes: attributes, size: .card, edge: style.tileEdge)
                Text(line)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                Spacer(minLength: 0)
            }
            HStack(spacing: 10) {
                Text("depart.ask.question")
                    .font(.system(size: 26, weight: .bold))
                    .tracking(-0.6)
                    .foregroundStyle(.white)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                Spacer(minLength: 0)
                Link(destination: RideActivityLink.board.url) {
                    RideActivityAnswer(title: "detect.yes", ink: RideActivityStyle.askYesInk, fill: RideActivityStyle.mint)
                }
                Button(intent: DeclineDepartureIntent(attributes)) {
                    RideActivityAnswer(title: "detect.no", ink: .white, fill: .white.opacity(0.16))
                }
                .buttonStyle(.plain)
            }
            .frame(height: 44)
        }
    }

    private var card: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 8) {
                RideActivityTile(attributes: attributes, size: .card, edge: style.tileEdge)
                Text(line)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                Spacer(minLength: 8)
                if !state.label.isEmpty, !showsNotOnIt {
                    // A long station name in the line shrinks, then is cut, and never pushes the label (TT-272).
                    Text(state.label)
                        .font(.system(size: 15, weight: labelBoards ? .semibold : .regular))
                        .foregroundStyle(labelBoards ? RideActivityStyle.mint : style.label)
                        .lineLimit(1)
                        .fixedSize()
                }
            }
            HStack(alignment: .center, spacing: 8) {
                if let wish = state.wish {
                    // The arrival wish in "Now"'s place (TT-229, D108): it pushes in from below as "Now" leaves upward.
                    Text(wish)
                        .font(.system(size: 32, weight: .bold))
                        .tracking(-0.6)
                        .foregroundStyle(style.number)
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .transition(.push(from: .bottom))
                } else if state.phase != .departed {
                    RideActivityCountdown(state: state, color: style.number, fontSize: 40, width: 118)
                        .transition(.push(from: .bottom))
                    if let delay = state.delay, !style.isStale {
                        // Never cut (TT-272): beside the grown pill, "Departing" shrinks rather than "3 min late".
                        Text(delay)
                            .font(.system(size: 15, weight: .semibold))
                            .monospacedDigit()
                            .foregroundStyle(RideActivityStyle.amber)
                            .lineLimit(1)
                            .fixedSize()
                    }
                }
                Spacer(minLength: 0)
                trailing
            }
            .frame(height: 44)
            if !state.isDeparture {
                RideActivityBar(
                    stopCount: state.stations ?? attributes.stopCount, position: state.position, skipped: state.skipped,
                    showsBolt: state.express && state.phase != .atYourStop, style: style
                )
                // 4 pt for every ride: the bolt rides beside the train, nothing stands above it (TT-244, D121).
                .padding(.top, 4)
            }
        }
    }

    /// "Boarding" over the pill while the train boards (TT-272, D140): mint and semibold; grey once stale.
    private var labelBoards: Bool { state.isDeparture && state.isClose && !style.isStale }

    /// "Not on it" in the right fact's place for a ride's first 10 min after it started by itself (TT-243, D120; board 41's
    /// `.undo`); not on a stale card, as the question's buttons, and not at your stop, where the ride screen shows Done and
    /// the wish needs the whole row (TT-249, D126).
    private var showsNotOnIt: Bool { state.undoable && !state.isDeparture && !style.isStale && state.phase != .atYourStop }

    /// The pill before departure, as tall as the minutes (TT-272, D140: the number, filled mint while the train is boarding,
    /// TT-233, or the outlined dash while it is not posted: still, since an activity does not animate); the arrival during
    /// the ride, or Not on it, a glass pill like No, which ends the ride in the background (`NotOnTrainIntent`).
    @ViewBuilder private var trailing: some View {
        if showsNotOnIt {
            Button(intent: NotOnTrainIntent(attributes)) {
                RideActivityAnswer(title: "onboard.notOnIt", ink: .white, fill: .white.opacity(0.16), minWidth: 108)
            }
            .buttonStyle(.plain)
        } else if state.isDeparture, state.phase != .departed {
            // Not once the train has left: a stale question, or the last look as it ends, has nothing at the right.
            PlatformBadge(
                number: state.platformNumber, size: RideActivityStyle.pillSize, palette: style.pill,
                metrics: RideActivityStyle.pillMetrics
            )
        } else if let value = state.value {
            Text(value)
                .font(.system(size: 26, weight: .bold))
                .tracking(-0.6)
                .monospacedDigit()
                .foregroundStyle(style.value)
                .lineLimit(1)
                .fixedSize()
        }
    }

    /// The line at 15 pt; before departure its clock time white and semibold (amber when late) and the station white and
    /// semibold, the rest in the label's grey, boarding or not (TT-272, D140); "Updated 5:31 PM" once stale.
    private var line: AttributedString {
        var text = AttributedString(style.isStale ? state.updated : state.title)
        text.font = .system(size: 15, weight: .medium)
        text.foregroundColor = state.isDeparture ? style.label : style.line
        text.tracking = -0.2
        guard !style.isStale, state.isDeparture else { return text }
        if let time = RideActivityAttributes.ContentState.leadingTime(state.title), let range = text.range(of: time) {
            text[range].font = .system(size: 15, weight: .semibold)
            text[range].foregroundColor = style.time
        }
        if let station = state.station, !station.isEmpty, let range = text.range(of: station, options: .backwards) {
            text[range].font = .system(size: 15, weight: .semibold)
            text[range].foregroundColor = Color.white
        }
        return text
    }
}

/// A departure question's answer (TT-231): a 44 pt pill, at least 76 pt wide, 17 pt semibold; Not on it's is at least 108
/// pt wide (TT-243).
struct RideActivityAnswer: View {
    let title: LocalizedStringKey
    let ink: Color
    let fill: Color
    var minWidth: CGFloat = 76

    var body: some View {
        Text(title)
            .font(.system(size: 17, weight: .semibold))
            .tracking(-0.4)
            .foregroundStyle(ink)
            .lineLimit(1)
            .padding(.horizontal, 16)
            .frame(minWidth: minWidth, minHeight: 44)
            .background(fill, in: Capsule())
            .contentShape(Capsule())
    }
}

/// The Lock Screen presentation, with the card's padding; its background is the card colour, or brand green arriving and
/// at your stop.
struct RideActivityLockView: View {
    let attributes: RideActivityAttributes
    let state: RideActivityAttributes.ContentState
    let isStale: Bool

    var body: some View {
        RideActivityCard(attributes: attributes, state: state, style: .lock(state, isStale: isStale))
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
    }

    /// The card's colour behind it: the activity's background tint. The wrong train warning's amber wins over green, but not
    /// on a stale card, which is the plain card on the plain ground (TT-250).
    static func background(_ state: RideActivityAttributes.ContentState, isStale: Bool = false) -> Color {
        if state.wrong != nil, !isStale { return RideActivityStyle.wrongGround }
        return state.isGreen ? RideActivityStyle.alertGreen : RideActivityStyle.lockGround
    }
}

/// The expanded island: the same card under the camera, black in every moment (the text goes mint once close). Kept short:
/// the expanded island is at most 160 pt tall, the camera's row included. iOS cuts what it shows with a rounded corner
/// about 13 pt inside the island's edge (TT-244, D121), so a ride card has 8 pt under it, which lifts the stop line out of
/// the corner: every ride island is 160 pt; before departure and the question keep 4 pt.
struct RideActivityExpanded: View {
    let attributes: RideActivityAttributes
    let state: RideActivityAttributes.ContentState
    let style: RideActivityStyle

    var body: some View {
        RideActivityCard(attributes: attributes, state: state, style: style)
            .padding(.horizontal, 6)
            .padding(.bottom, state.isDeparture ? 4 : 8)
    }
}

/// The compact island's leading side: the line's tile, and on an express ride the bolt right after it, 14 pt in mint
/// (TT-232, board 40).
struct RideActivityCompactLeading: View {
    let attributes: RideActivityAttributes
    let state: RideActivityAttributes.ContentState
    let style: RideActivityStyle

    var body: some View {
        HStack(spacing: 5) {
            RideActivityTile(attributes: attributes, size: .compact)
            if state.express, !state.isDeparture {
                RideActivityBolt(size: 14, color: style.tint)
            }
        }
    }
}

/// The compact island's trailing side, about 52 pt wide on the iPhone 17 Pro: the minutes to the train, then to your stop,
/// white, mint once close; the mint train glyph while the departure question waits for an answer (TT-231).
struct RideActivityCompactTrailing: View {
    let state: RideActivityAttributes.ContentState
    let style: RideActivityStyle

    var body: some View {
        if state.wrong != nil, !style.isStale {
            // The wrong train warning (TT-250, board 53): the amber mark.
            RideActivityWarningMark(size: 20)
        } else if state.isAsking {
            // Until the question is answered: the mint train glyph (TT-231, board 32).
            TrainGlyph()
                .fill(RideActivityStyle.mint, style: FillStyle(eoFill: true))
                .frame(width: 20, height: 20)
                .accessibilityLabel(Text("depart.ask.question"))
        } else if state.phase != .departed {
            RideActivityCountdown(state: state, color: style.number, fontSize: 15, width: 48, minutesWidth: 48, alignment: .trailing)
        }
    }
}

/// The wrong train warning's mark in the small island (TT-250, D127; board 53): an amber warning triangle.
struct RideActivityWarningMark: View {
    let size: CGFloat

    var body: some View {
        Image(systemName: "exclamationmark.triangle.fill")
            .font(.system(size: size * 0.8, weight: .semibold))
            .foregroundStyle(RideActivityStyle.amber)
            .frame(width: size, height: size)
            .accessibilityLabel(Text("wrong.title"))
    }
}

/// The minimal island: the line's tile, or the wrong train warning's mark while it shows (TT-250).
struct RideActivityMinimal: View {
    let attributes: RideActivityAttributes
    let state: RideActivityAttributes.ContentState
    var isStale = false

    var body: some View {
        if state.wrong != nil, !isStale {
            RideActivityWarningMark(size: 22)
        } else {
            RideActivityTile(attributes: attributes, size: .minimal)
        }
    }
}
