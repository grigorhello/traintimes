import SwiftUI

/// The to-scale timeline (TT-113): rail, gridlines, Now line, markers and cards, placed by the TT-111 layout. The left column
/// holds the gridline times only, never a train's own time, which its card shows (D49). Across, it follows the canvas `.tl`
/// geometry: labels end at 52 pt, the rail is centred on 62 pt and cards start at 82 pt. Everything but the cards is
/// decoration and hidden from assistive tech. A new set of trains cascades in, each card with its rail marks, and the Now line
/// plays when the timeline shows (TT-164, D61; TT-197, D80). The train marks are neutral, so the Now line is the only green
/// line on the rail (D80).
struct ScheduleTimeline: View {
    let viewModel: ScheduleViewModel
    let formatter: any TimeFormatting
    let onOpen: (TripKey) -> Void
    /// Each card's bell (TT-141).
    var bell: (TripKey) -> AlertBellModel.Bell = { _ in .off }
    /// How many times each card's bell has shaken on a refusal (TT-190).
    var shakes: (TripKey) -> Int = { _ in 0 }
    var onBell: (TripKey) -> Void = { _ in }
    /// The cards' cascade, at rest unless a new set of trains has just been shown.
    var cascade: CascadeCue = .rest
    /// A train leaving at the minute tick (TT-203, D86), at rest unless one has just left.
    var departure: DepartureCue = .rest
    /// When the Now line's play started, read by the Now line, dot and label alone; nil draws them at rest.
    var motion: ScheduleMotionClock?
    /// The trains a turn has just replaced (TT-235, D116): drawn once more over the new ones, fading as those cascade.
    var outgoing: ScheduleViewModel.OutgoingTrains?
    /// Each fading card's bell, as it stood.
    var outgoingBell: (TripKey) -> AlertBellModel.Bell = { _ in .off }
    /// The train a ride runs on (TT-256, D130): its card says "You’re on board" where Schedule shows the ride's two stations.
    var riding: RiddenTrain?
    /// The swell of the card See trains landed on (TT-255, D129), and that card: lifted over its neighbours.
    var landing: LandingCue = .rest
    var landingCard: TripKey?
    /// How many times each card's bell has been pointed at (TT-288, D159): the first train strip's "Pick my train".
    var bellHint: (TripKey) -> Int = { _ in 0 }

    @Environment(\.playsScheduleMotion) private var playsMotion

    /// The right edge of the label column.
    private static let labelColumn = TTTimeline.leftInset + TTTimeline.labelWidth
    private static let railX = labelColumn + 10
    private static let railWidth: CGFloat = 2
    private static let markerSize: CGFloat = 12
    private static let leadMarkerSize: CGFloat = 16
    /// The amber bar from a delayed train's scheduled marker down to its expected one (TT-114).
    private static let delayBarWidth: CGFloat = 4
    private static let nowDot: CGFloat = 10
    /// The card column starts where the 14 pt connector from the 12 pt marker ends.
    private static let cardX = railX + markerSize / 2 + TTTimeline.connectorLength
    /// A departed train's small solid dot (TT-203, D86).
    private static let departedDot: CGFloat = 6
    /// A departed train's line starts under its dot and runs on under the pressed-back card, which is opaque.
    private static let departedConnector = markerSize / 2 + TTTimeline.connectorLength + TTSpace.s2

    var body: some View {
        let layout = viewModel.layout
        let cards = viewModel.cards(formatter, riding: riding)
        let places = Dictionary(layout.cards.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        // The cascade starts with the first card where the timeline opens (Now on today, the first train on another day, the
        // train before the card a landing shows). Only the cards near there play it (TT-293, D156).
        let opening = viewModel.scrollOffset
        let orders = layout.cascadeOrder(scrolledTo: opening)
        let cues = Dictionary(
            places.values.map { ($0.id, Self.plays(at: $0, opening: opening) ? cascade : CascadeCue.rest) },
            uniquingKeysWith: { first, _ in first }
        )
        ZStack(alignment: .topLeading) {
            Group {
                gridlines(layout)
                rail(layout)
                delayBars(cards, places, orders, cues)
                connectors(cards, places, orders, cues)
                // The Now line runs behind the cards; its dot and label stay on the rail, above the markers.
                if let nowY = layout.nowY { nowRule(at: nowY) }
            }
            .accessibilityHidden(true)
            .allowsHitTesting(false)
            cardViews(cards, places, orders, cues)
            Group {
                markers(cards, places, orders, cues)
                if let nowY = layout.nowY { nowMarker(at: nowY) }
            }
            .accessibilityHidden(true)
            .allowsHitTesting(false)
            if let outgoing {
                outgoingTrains(outgoing, opensAt: viewModel.isToday ? layout.initialScrollOffset : 0)
            }
        }
        .frame(maxWidth: .infinity, alignment: .topLeading)
        .frame(height: layout.height, alignment: .top)
    }

    /// How far above and below where the timeline opens a card still plays the cascade; past that it is off screen when the
    /// cascade plays, so it is drawn at rest and its rail marks with it: a day's other cards then work out no pose each frame
    /// (TT-293, D156).
    private static let cascadeAbove: CGFloat = 400
    private static let cascadeBelow: CGFloat = 1400

    private static func plays(at place: TimelineLayout.Card, opening: CGFloat) -> Bool {
        place.bottom >= opening - cascadeAbove && place.top <= opening + cascadeBelow
    }

    // MARK: Outgoing trains (TT-235, D116)

    /// The cards a turn replaced, with their rail marks, over the new ones: as far from where the timeline opens now as
    /// they stood from where it opened before (the turn jumps the timeline to the new Now), whole until the new cascade
    /// starts and gone 200 ms into it (`OutgoingFade`). They take no touches, report no sizes and are hidden from
    /// assistive tech; the next train's glint is left out.
    private func outgoingTrains(_ outgoing: ScheduleViewModel.OutgoingTrains, opensAt: CGFloat) -> some View {
        let places = Dictionary(outgoing.layout.cards.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let shift = opensAt - outgoing.opensAt
        return ZStack(alignment: .topLeading) {
            ForEach(viewModel.cards(of: outgoing, formatter)) { card in
                if let place = places[card.id] {
                    Rectangle()
                        .fill(card.isCancelled ? TTColor.cancelInk : TTColor.inkTertiary)
                        .frame(width: card.isDeparted ? Self.departedConnector : TTTimeline.connectorLength, height: Self.railWidth)
                        .offset(
                            x: card.isDeparted ? Self.railX : Self.railX + Self.markerSize / 2,
                            y: place.railY - Self.railWidth / 2 + shift
                        )
                    DepartureCardView(card: card, bell: outgoingBell(card.id), onOpen: {}, onSize: { _ in })
                        // The timeline scales a departed card (0.96): as it stood.
                        .scaleEffect(DeparturePlay.Card.rest(departed: card.looksDeparted).scale)
                        .padding(.leading, Self.cardX)
                        .padding(.trailing, TTSpace.s5)
                        .offset(y: place.top + shift)
                    marker(for: card, fill: 1)
                        .centred(x: Self.railX, y: place.railY + shift)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .topLeading)
        .outgoingFade(cascade)
        .accessibilityHidden(true)
        .allowsHitTesting(false)
    }

    // MARK: Cards

    private func cardViews(
        _ cards: [DepartureCard], _ places: [TripKey: TimelineLayout.Card], _ orders: [TripKey: Int],
        _ cues: [TripKey: CascadeCue]
    ) -> some View {
        ForEach(cards) { card in
            if let place = places[card.id] {
                DeparturePlaying(
                    cue: departure, involved: departure.moves(card.id), landing: card.id == landingCard ? landing : .rest
                ) { elapsed, swell, reduceMotion in
                    let pose = cardPose(card, at: elapsed, reduceMotion: reduceMotion)
                    let lift = swell.map(LandingSwell.pose(at:)) ?? LandingSwell.rest
                    DepartureCardView(
                        card: card, bell: bell(card.id), shakes: shakes(card.id), pose: pose, onOpen: { onOpen(card.id) },
                        onBell: { onBell(card.id) },
                        onSize: { size in viewModel.setCardSize(size, for: card.id) },
                        bellPop: lift.bellScale, bellHint: bellHint(card.id)
                    )
                    .landingLift(lift)
                    .scaleEffect(pose.scale)
                    .offset(y: pose.offsetY)
                    .opacity(pose.opacity)
                    // A ride that starts or ends on this train cross-fades its card, like Boarding (TT-256, D130).
                    .animation(onBoardFade(reduceMotion: reduceMotion), value: card.isOnBoard)
                }
                .cascadeEntrance(cues[card.id] ?? .rest, order: orders[card.id] ?? 0, moves: !viewModel.isPastDay)
                .padding(.leading, Self.cardX)
                .padding(.trailing, TTSpace.s5)
                .offset(y: place.top)
                // The landed card's swell and shadow go over the cards next to it.
                .zIndex(card.id == landingCard ? 1 : 0)
            }
        }
    }

    /// A card's pose in a departure's play, or at rest. The train you ride steps up with the others but keeps its colour and
    /// size (TT-256, D130).
    private func cardPose(_ card: DepartureCard, at elapsed: Double?, reduceMotion: Bool) -> DeparturePlay.Card {
        let pose = playPose(card, at: elapsed, reduceMotion: reduceMotion)
        return card.isOnBoard ? pose.onBoard : pose
    }

    private func playPose(_ card: DepartureCard, at elapsed: Double?, reduceMotion: Bool) -> DeparturePlay.Card {
        guard let elapsed else { return .rest(departed: card.isDeparted) }
        if departure.departing.contains(card.id) {
            return DeparturePlay.departing(at: elapsed, wasLead: departure.lead == card.id, reduceMotion: reduceMotion)
        }
        if departure.next == card.id { return DeparturePlay.next(at: elapsed, reduceMotion: reduceMotion) }
        return .rest(departed: card.isDeparted)
    }

    /// The on-board cross-fade: `TTMotion.cross`, `TTMotion.fade` under Reduce Motion, none when Schedule's motion is off.
    private func onBoardFade(reduceMotion: Bool) -> Animation? {
        guard playsMotion else { return nil }
        return reduceMotion ? TTMotion.fade : TTMotion.cross
    }

    /// A departing train's ring in the play, or at rest.
    private func railPose(_ card: DepartureCard, at elapsed: Double?, reduceMotion: Bool) -> DeparturePlay.Rail {
        guard let elapsed, departure.departing.contains(card.id) else { return DeparturePlay.Rail() }
        return DeparturePlay.rail(at: elapsed, reduceMotion: reduceMotion)
    }

    // MARK: Rail

    /// A hairline every 15 min, under the cards, with its time in the label column unless Now sits close.
    @ViewBuilder private func gridlines(_ layout: TimelineLayout) -> some View {
        ForEach(layout.gridlines, id: \.time) { gridline in
            Rectangle()
                .fill(TTColor.hairline)
                .frame(height: 1)
                .padding(.leading, Self.railX)
                .padding(.trailing, TTSpace.s5)
                .centred(y: gridline.y)
            if viewModel.showsLabel(gridline) {
                label(Text(formatter.railTime(gridline.time)), at: gridline.y)
                    .foregroundStyle(TTColor.inkSecondary)
            }
        }
    }

    /// Solid to the end of the content, dashed where a long gap folds, with the fold's pill in the card column.
    @ViewBuilder private func rail(_ layout: TimelineLayout) -> some View {
        ForEach(Self.solidSegments(height: layout.height, folds: layout.folds), id: \.lowerBound) { segment in
            Rectangle()
                .fill(TTColor.hairline)
                .frame(width: Self.railWidth, height: segment.upperBound - segment.lowerBound)
                .offset(x: Self.railX - Self.railWidth / 2, y: segment.lowerBound)
        }
        ForEach(layout.folds, id: \.pillY) { fold in
            VerticalLine()
                .stroke(TTColor.controlBorder, style: StrokeStyle(lineWidth: Self.railWidth, dash: [TTSpace.s1, TTSpace.s1]))
                .frame(width: Self.railWidth, height: fold.dashed.upperBound - fold.dashed.lowerBound)
                .offset(x: Self.railX - Self.railWidth / 2, y: fold.dashed.lowerBound)
            if let label = fold.label(formatter) {
                Text(label)
                    .font(TTFont.footnote)
                    .monospacedDigit()
                    .foregroundStyle(TTColor.inkSecondary)
                    .padding(.horizontal, TTSpace.s3)
                    .padding(.vertical, TTSpace.s1 - 1)
                    .background(TTColor.surfaceRaised, in: Capsule())
                    .frame(maxWidth: .infinity)
                    .padding(.leading, Self.cardX)
                    .padding(.trailing, TTSpace.s5)
                    .centred(y: fold.pillY)
            }
        }
    }

    private static func solidSegments(height: CGFloat, folds: [TimelineLayout.Fold]) -> [ClosedRange<CGFloat>] {
        var segments: [ClosedRange<CGFloat>] = []
        var start: CGFloat = 0
        for fold in folds.sorted(by: { $0.dashed.lowerBound < $1.dashed.lowerBound }) {
            if fold.dashed.lowerBound > start { segments.append(start...fold.dashed.lowerBound) }
            start = max(start, fold.dashed.upperBound)
        }
        if height > start { segments.append(start...height) }
        return segments
    }

    // MARK: Markers

    /// 4 pt amber bar down the rail from a delayed train's scheduled marker to its expected one: its length is the delay.
    private func delayBars(
        _ cards: [DepartureCard], _ places: [TripKey: TimelineLayout.Card], _ orders: [TripKey: Int],
        _ cues: [TripKey: CascadeCue]
    ) -> some View {
        ForEach(cards) { card in
            if let bar = places[card.id]?.delayBar {
                Capsule()
                    .fill(TTColor.delayInk)
                    .frame(width: Self.delayBarWidth, height: bar.upperBound - bar.lowerBound)
                    .cascadeEntrance(cues[card.id] ?? .rest, order: orders[card.id] ?? 0, moves: false)
                    .offset(x: Self.railX - Self.delayBarWidth / 2, y: bar.lowerBound)
            }
        }
    }

    /// 2 pt line from each marker to its card, in the marker's colour: ink-tertiary, cancel-ink for a cancelled train. The next
    /// train's line carries a glint that runs from the rail into its card, over and over (D80).
    private func connectors(
        _ cards: [DepartureCard], _ places: [TripKey: TimelineLayout.Card], _ orders: [TripKey: Int],
        _ cues: [TripKey: CascadeCue]
    ) -> some View {
        ForEach(cards) { card in
            if let place = places[card.id] {
                DeparturePlaying(cue: departure, involved: departure.moves(card.id)) { elapsed, _, reduceMotion in
                    let rail = railPose(card, at: elapsed, reduceMotion: reduceMotion)
                    // The glint leaves the departing train at the tick and starts on the next one a moment later (D86).
                    let holdsGlint = elapsed.map { departure.next == card.id && $0 < DeparturePlay.glintDelay } ?? false
                    // The departing lead keeps its glint until its card starts to move.
                    let keepsGlint = elapsed.map { departure.lead == card.id && $0 <= DeparturePlay.delay } ?? false
                    NextGlintLine(
                        colour: card.isCancelled ? TTColor.cancelInk : TTColor.inkTertiary,
                        glints: (card.isNext || keepsGlint) && !card.isCancelled && !holdsGlint
                    )
                    .frame(width: card.isDeparted ? Self.departedConnector : TTTimeline.connectorLength, height: Self.railWidth)
                    .offset(y: rail.offsetY)
                    .opacity(rail.opacity)
                }
                .cascadeEntrance(cues[card.id] ?? .rest, order: orders[card.id] ?? 0, moves: false)
                .offset(x: card.isDeparted ? Self.railX : Self.railX + Self.markerSize / 2, y: place.railY - Self.railWidth / 2)
            }
        }
    }

    /// Each train's marker on the rail; a delayed train also keeps a hollow amber marker at its scheduled time. They fade in
    /// with their card's cascade.
    private func markers(
        _ cards: [DepartureCard], _ places: [TripKey: TimelineLayout.Card], _ orders: [TripKey: Int],
        _ cues: [TripKey: CascadeCue]
    ) -> some View {
        ForEach(cards) { card in
            if let place = places[card.id] {
                if let scheduledY = place.scheduledMarkerY {
                    ring(TTColor.delayInk)
                        .cascadeEntrance(cues[card.id] ?? .rest, order: orders[card.id] ?? 0, moves: false)
                        .centred(x: Self.railX, y: scheduledY)
                }
                DeparturePlaying(cue: departure, involved: departure.departing.contains(card.id)) { elapsed, _, reduceMotion in
                    let rail = railPose(card, at: elapsed, reduceMotion: reduceMotion)
                    marker(for: card, fill: rail.fill)
                        .offset(y: rail.offsetY)
                        .opacity(rail.opacity)
                }
                .cascadeEntrance(cues[card.id] ?? .rest, order: orders[card.id] ?? 0, moves: false)
                .centred(x: Self.railX, y: place.railY)
            }
        }
    }

    /// A 16 pt red x for a cancelled train or skipped stop; a 12 pt ink-tertiary ring for every other train, the next one too
    /// (its line's glint marks it). None is green, so nothing on the rail reads as the Now line (D80). A departed train's
    /// ring is a 6 pt solid dot; `fill` runs from the ring (0) to the dot (1) as it leaves (D86).
    @ViewBuilder private func marker(for card: DepartureCard, fill: CGFloat) -> some View {
        if card.isCancelled {
            Image(systemName: card.status.symbol)
                .resizable()
                .scaledToFit()
                .foregroundStyle(TTColor.cancelInk)
                .frame(width: Self.leadMarkerSize, height: Self.leadMarkerSize)
                .background(TTColor.canvas, in: Circle())
        } else if card.isDeparted {
            let size = Self.departedDot + (Self.markerSize - Self.departedDot) * (1 - fill)
            Circle()
                .fill(TTColor.surface)
                .overlay(Circle().fill(TTColor.inkTertiary).opacity(fill))
                .overlay(Circle().strokeBorder(TTColor.inkTertiary, lineWidth: Self.railWidth))
                .frame(width: size, height: size)
        } else {
            ring(TTColor.inkTertiary)
        }
    }

    /// A 12 pt hollow marker: ink-tertiary for a train, amber at a delayed train's scheduled time.
    private func ring(_ colour: Color) -> some View {
        Circle()
            .fill(TTColor.surface)
            .overlay(Circle().strokeBorder(colour, lineWidth: Self.railWidth))
            .frame(width: Self.markerSize, height: Self.markerSize)
    }

    /// The 2 pt accent line across the timeline, under the cards (a dot on the rail and "Now" in the label column mark it).
    /// When Now plays it draws across from the rail.
    private func nowRule(at y: CGFloat) -> some View {
        NowPulsing(motion: motion, departure: departure) { pose in
            Rectangle()
                .fill(TTColor.accent)
                .frame(height: Self.railWidth)
                .scaleEffect(x: pose.ruleReveal, y: 1, anchor: .leading)
                .opacity(pose.opacity)
                .offset(y: pose.offsetY)
        }
        .padding(.leading, Self.railX)
        .padding(.trailing, TTSpace.s5)
        .centred(y: y)
    }

    /// The Now dot on the rail and the "Now" label. When Now plays (`NowPulse`) the dot swells, two 2 pt rings spread from
    /// it and fade, and the label pops. At rest there is no ring.
    @ViewBuilder private func nowMarker(at y: CGFloat) -> some View {
        NowDot(motion: motion, departure: departure, size: Self.nowDot, ring: Self.railWidth)
            .centred(x: Self.railX, y: y)
        NowPulsing(motion: motion, departure: departure) { pose in
            Text("button.now")
                .font(TTFont.footnote.weight(.semibold))
                .lineLimit(1)
                .foregroundStyle(TTColor.accent)
                .scaleEffect(pose.labelScale, anchor: .trailing)
                .opacity(pose.opacity)
                .offset(y: pose.offsetY)
        }
        .frame(width: Self.labelColumn, alignment: .trailing)
        .centred(y: y)
    }

    /// Footnote text, right-aligned in the label column and centred on `y`.
    private func label(_ text: Text, at y: CGFloat, weight: Font.Weight = .regular) -> some View {
        text
            .font(TTFont.footnote.weight(weight))
            .monospacedDigit()
            .lineLimit(1)
            .frame(width: Self.labelColumn, alignment: .trailing)
            .centred(y: y)
    }
}

/// One departure (TT-113, TT-157): three fixed rows, 118 pt in every state, so nothing moves between states (D50).
/// Row 1: departure time, the Express bolt, the bell. Row 2: countdown and platform, trip length. Row 3: status line,
/// "Arrival" and the arrival time. Delayed: amber times. Cancelled or stop skipped: struck grey times, no bolt, no bell.
/// Boarding (TT-233, D114): the platform pill filled and "Boarding" with its pinging dot, on the ordinary card (no outline
/// or tint since TT-248, D125); those two cross-fade in and out, and nothing else on the card animates with them.
/// Reports its measured height and anchor so the layout can centre its time line on the marker and keep cards apart.
struct DepartureCardView: View {
    let card: DepartureCard
    var bell: AlertBellModel.Bell = .off
    /// Each increase shakes the bell (TT-190).
    var shakes = 0
    /// The card's look in a departure's play (TT-203, D86); nil draws it at rest. Scale and offset are the timeline's.
    var pose: DeparturePlay.Card?
    let onOpen: () -> Void
    var onBell: () -> Void = {}
    let onSize: (TimelineCardSize) -> Void
    /// The Alerts tab's fourth row under a hairline (TT-253, D129): the days at the left, part of the card's button, and
    /// `footerAccessory` (the "See trains" pill) at the right, a button of its own over the card. None on Schedule.
    var footer: AnyView?
    var footerAccessory: AnyView?
    /// The card's and the bell's UI test ids; Schedule's by default. The Alerts tab gives its own, so the same train's
    /// card on both tabs never shares an id.
    var cardID: String?
    var bellID: String?
    /// Interest taps on the time, status and platform (TT-209): Schedule's card only.
    var tracksInterest = true
    /// The bell stays on a cancelled train's card: the Alerts tab's bell is the alert's only switch (TT-253, D129).
    var keepsBell = false
    /// The bell's scale in the landed card's swell (TT-255, D129), its pop; 1 at rest.
    var bellPop: CGFloat = 1
    /// Each increase points at the bell (TT-288, D159).
    var bellHint = 0

    @State private var height: CGFloat = 0
    @State private var anchor: CGFloat = 0
    /// The time's laid-out width, for the bolt's place while the time scales.
    @State private var timeWidth: CGFloat = 0
    /// The card is held (TT-214).
    @State private var isPressed = false
    /// Where the time, status and platform sit on the card, for their interest taps (TT-209).
    @State private var interestFrames: [String: CGRect] = [:]
    /// The card has shown Boarding and has not gone back to waiting since (TT-233): kept once the train has left, so the
    /// departure's status cross-fade starts from "Boarding", which the card itself no longer says.
    @State private var wasBoarding = false
    @Environment(\.displayScale) private var displayScale
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.playsScheduleMotion) private var playsMotion

    /// Top, trailing (the bell side), bottom and leading padding from the canvas.
    private static let padding = EdgeInsets(top: 14, leading: 16, bottom: 14, trailing: 10)
    private static let rowGap: CGFloat = 4
    private static let timeRowHeight: CGFloat = 38
    private static let detailRowHeight: CGFloat = 20
    private static let statusRowHeight: CGFloat = 24
    /// The bell's 48 pt target is flush with the card's trailing edge and centred on the time row.
    private static let bellTarget: CGFloat = 48
    private static let bellGlyph: CGFloat = 26
    private static let bellTop = padding.top + timeRowHeight / 2 - bellTarget / 2
    /// The time row keeps the bell's width (less the trailing padding it bleeds into) plus the 8 pt gap free.
    private static let bellRoom = bellTarget - padding.trailing + TTSpace.s2
    private static let timeMinimumScale: CGFloat = 0.85
    /// Beside a struck time (TT-273, D141): a four-digit time with "AM" or "PM" on the next train fits at about 0.8.
    private static let lateTimeMinimumScale: CGFloat = 0.75
    /// The fourth row (TT-253, D129): 10 pt down from the status row (its 4 pt gap and 6 more), a hairline, 8 pt, the 32 pt
    /// row; the card's bottom padding is 4 pt less with it, so the card is 165 pt.
    private static let footerTop: CGFloat = 6
    private static let footerGap: CGFloat = 8
    private static let footerRowHeight: CGFloat = 32
    private static let footerBottomPadding: CGFloat = 10
    private static let footerHeight = rowGap + footerTop + 1 + footerGap + footerRowHeight - (padding.bottom - footerBottomPadding)

    private var look: DeparturePlay.Card { pose ?? .rest(departed: card.looksDeparted) }

    var body: some View {
        // A button, so the card sinks while held and a scroll that starts on it does not press it (TT-214). It taps as it
        // opens Trip details (TT-279, D147: every button answers the finger).
        Button(feel: .press, action: onOpen) { cardFace }
            .buttonStyle(CardPressStyle(isPressed: $isPressed))
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isButton)
            .accessibilityIdentifier(cardID ?? "schedule.card.\(card.id.tripId)")
            // Interest taps (TT-209) on the button itself: a gesture on the time, status or platform inside it would take the
            // tap from the button, so the card would neither open nor press.
            .simultaneousGesture(SpatialTapGesture().onEnded { tap in
                guard tracksInterest else { return }
                if let element = interestFrames.first(where: { $0.value.contains(tap.location) })?.key {
                    InterestTracker.tap(element)
                }
            })
            .onChange(of: card.shownStatus, initial: true) { _, shown in noteStatus(shown) }
            // The bell sits over the time row, outside the card's one element, so it is a separate button.
            .overlay(alignment: .topTrailing) {
                if !card.isCancelled || keepsBell {
                    bellButton
                        .departedLook(look.look)
                        .scaleEffect(bellPop)
                        .padding(.top, Self.bellTop)
                }
            }
            // The fourth row's pill is a button of its own, so it sits over the card like the bell.
            .overlay(alignment: .bottomTrailing) {
                if let footerAccessory {
                    footerAccessory
                        .padding(.trailing, Self.padding.trailing)
                        .padding(.bottom, Self.footerBottomPadding)
                }
            }
            .cardPress(isPressed, reduceMotion: reduceMotion)
    }

    private var cardFace: some View {
        // A Boarding card keeps the ordinary surface and border; the status row and the filled pill say Boarding
        // (TT-248, D125).
        Card(padding: 0, flatness: look.look) {
            VStack(alignment: .leading, spacing: Self.rowGap) {
                timeRow
                    .departedLook(look.look)
                // Union's pair ("12/13") on the next train leaves no room for the "Platform" word beside the trip length:
                // then the pill stands alone (TT-245, D122). A long wait ("in 5 h 23 min") beside a long ride ("1 h 45 min
                // ride") can leave no room even then: the ride's length gives way next, since the other cards and Trip
                // details show it (TT-246, D123).
                ViewThatFits(in: .horizontal) {
                    detailRow(showsLabel: true)
                    detailRow(showsLabel: false)
                    detailRow(showsLabel: true, showsLength: false)
                    detailRow(showsLabel: false, showsLength: false)
                }
                .frame(height: Self.detailRowHeight)
                .departedLook(look.look)
                HStack(spacing: TTSpace.s2) {
                    status
                        .animation(boardingFade, value: card.isBoarding)
                        .animation(crossFade, value: card.isOnBoard)
                        .cardInterest("schedule.card.status") { interestFrames[$0] = $1 }
                    Spacer(minLength: 0)
                    arrival
                        .departedLook(look.look)
                }
                .frame(height: Self.statusRowHeight)
                if let footer {
                    VStack(alignment: .leading, spacing: Self.footerGap) {
                        Rectangle().fill(TTColor.hairline).frame(height: 1)
                        footer.frame(height: Self.footerRowHeight)
                    }
                    .padding(.top, Self.footerTop)
                }
            }
            .padding(footer == nil ? Self.padding : EdgeInsets(
                top: Self.padding.top, leading: Self.padding.leading, bottom: Self.footerBottomPadding,
                trailing: Self.padding.trailing
            ))
            .frame(height: TimelineCardSize.standard.height + (footer == nil ? 0 : Self.footerHeight), alignment: .top)
        }
        .coordinateSpace(.named(cardSpace))
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: {
            height = $0
            report()
        }
        .contentShape(RoundedRectangle(cornerRadius: TTRadius.lg))
    }

    /// The status line, or on the train you ride "You’re on board" with the train glyph (TT-256, D130), cross-faded on
    /// `TTMotion.cross` as the ride starts or ends, like Boarding.
    private var status: some View {
        ZStack(alignment: .leading) {
            if card.isOnBoard {
                OnBoardMark().transition(.opacity)
            } else {
                trainStatus.transition(.opacity)
            }
        }
    }

    /// The train's status line; a departed train's cross-fades to the grey dot and "Departed", kept at full ink-secondary so
    /// it reads (D86). A cancelled train keeps "Cancelled". "Boarding" lies over the train's own status and cross-fades
    /// with it (TT-233, D114); a train that leaves from Boarding fades from "Boarding" to "Departed" in the departure's play.
    private var trainStatus: some View {
        let departed = card.shownStatus == .departed
        let boarding = card.isBoarding || (departed && wasBoarding)
        // What the row said before the train left, fading out in the departure's play; at full strength until then.
        let before = departed ? look.statusOut : 1
        return ZStack(alignment: .leading) {
            StatusLine(status: card.status).opacity(boarding ? 0 : before).accessibilityHidden(boarding)
            if boarding, before > 0 {
                StatusLine(status: .boarding).opacity(before).transition(.opacity)
            }
            // The play's own fade brings "Departed" in, so it takes no transition from the Boarding cross-fade.
            if departed {
                StatusLine(status: .departed).opacity(look.statusIn).transition(.identity)
            }
        }
    }

    /// Keeps `wasBoarding`. "Departed" leaves it as it was, so the card remembers what it said before the train left; it is
    /// written only when it changes, so a day of cards is not redrawn for it.
    private func noteStatus(_ shown: TripStatus) {
        guard shown != .departed else { return }
        let boards = shown == .boarding
        if boards != wasBoarding { wasBoarding = boards }
    }

    /// The cross-fade into and out of Boarding (TT-233, D114): `TTMotion.cross`, `TTMotion.fade` under Reduce Motion. None
    /// when Schedule's motion is off (snapshots), nor when the train is drawn departed at once, with no play.
    private var boardingFade: Animation? {
        guard playsMotion else { return nil }
        if card.isDeparted, look.statusOut == 0 { return nil }
        return reduceMotion ? TTMotion.fade : TTMotion.cross
    }

    /// The cross-fade into and out of "You’re on board" (TT-256, D130) and of a late train's struck time (TT-273, D141), on
    /// the same springs; none when Schedule's motion is off.
    private var crossFade: Animation? {
        guard playsMotion else { return nil }
        return reduceMotion ? TTMotion.fade : TTMotion.cross
    }

    /// The departure time (34 pt on the next train, 32 pt otherwise), a late train's scheduled time struck 8 pt after it on
    /// its baseline (TT-273, D141), and the Express bolt 8 pt after them.
    private var timeRow: some View {
        // What follows the time keeps its place beside it while the time changes size in a departure's play (D86); a
        // padding, so at rest the layout is exactly as before.
        let follows = timeWidth * (look.timeScale - 1)
        return HStack(spacing: TTSpace.s2) {
            HStack(alignment: .firstTextBaseline, spacing: TTSpace.s2) {
                Text(card.time)
                    .font(card.isNext ? TTFont.timeLead : TTFont.timeRow)
                    .monospacedDigit()
                    .strikethrough(card.isCancelled)
                    .foregroundStyle(card.isQuiet ? TTColor.inkTertiary : timeInk)
                    .animation(TTMotion.fade, value: card.isQuiet)
                    .lineLimit(1)
                    // "12:47 PM" may shrink a little across, never to fit the 38 pt row: a 34 pt line is taller than the
                    // row. Beside a struck "12:32 PM" it gives way first and further, so the struck time and the bell keep
                    // their room (TT-273: "12:41 PM" on the next train needs about 0.8 there and was cut at 0.85).
                    .minimumScaleFactor(card.scheduledTime == nil ? Self.timeMinimumScale : Self.lateTimeMinimumScale)
                    .fixedSize(horizontal: false, vertical: true)
                    .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { timeWidth = $0 }
                    .scaleEffect(look.timeScale, anchor: .leading)
                    .cardInterest("schedule.card.time") { interestFrames[$0] = $1 }
                if let scheduled = card.scheduledTime {
                    Text(scheduled)
                        .font(TTFont.footnote.weight(.medium))
                        .monospacedDigit()
                        .strikethrough(true, color: TTColor.inkTertiary)
                        .foregroundStyle(TTColor.inkTertiary)
                        .lineLimit(1)
                        .fixedSize()
                        .cardInterest("schedule.card.scheduled") { interestFrames[$0] = $1 }
                        .padding(.leading, follows)
                        .transition(.opacity)
                }
            }
            if !card.isCancelled {
                ExpressBolt(isExpress: card.isExpress)
                    .padding(.leading, card.scheduledTime == nil ? follows : 0)
            }
            Spacer(minLength: card.isCancelled && !keepsBell ? 0 : Self.bellRoom)
        }
        // The struck time comes and goes with the status row's cross-fade as a poll makes the train late or brings it back.
        .animation(crossFade, value: card.scheduledTime)
        .frame(height: Self.timeRowHeight)
        .onGeometryChange(for: CGFloat.self) { $0.frame(in: .named(cardSpace)).midY } action: {
            anchor = $0
            report()
        }
    }

    /// The detail and the trip length at the right; `showsLength` false leaves the length out (TT-246, D123).
    private func detailRow(showsLabel: Bool, showsLength: Bool = true) -> some View {
        HStack(spacing: TTSpace.s2) {
            detail(showsLabel: showsLabel)
            Spacer(minLength: 0)
            if showsLength {
                Text(card.tripLength)
                    .font(TTFont.footnote)
                    .monospacedDigit()
                    .foregroundStyle(TTColor.inkSecondary)
                    .lineLimit(1)
                    .fixedSize()
            }
        }
    }

    /// "Platform [2] · in 11 min" on the next train once its number is posted; beside the dash pill (pulsing within 15 min
    /// of leaving when the feed posts platforms, TT-162) no countdown (TT-248, D125). "Platform [2]" or the dash on the
    /// others, "Next usable below" when cancelled. `showsLabel` false leaves out the word "Platform" (TT-245, D122).
    @ViewBuilder private func detail(showsLabel: Bool) -> some View {
        if card.isCancelled {
            if let note = card.note ?? card.dayWord {
                Text(note)
                    .font(TTFont.subhead)
                    .foregroundStyle(TTColor.inkSecondary)
                    .lineLimit(1)
            }
        } else {
            HStack(spacing: TTSpace.s1 + 2) {
                // "Platform" and the pill first (TT-199, Grigor: "Platform 2 · in 11 min"): the number, or the dash, which
                // pulses within 15 min of leaving when the feed posts platforms (TT-162). The 22 pt pill overhangs the
                // 20 pt row into the gaps. Filled while the train is Boarding (TT-233, D114). The countdown follows only
                // a posted number, never the dash (TT-248, D125).
                PlatformTag(
                    number: card.hasPlatform ? card.platformValue : nil, size: 15, pillSize: 14, pulses: card.awaitsPlatform,
                    showsLabel: showsLabel, isFilled: card.isBoarding
                )
                .animation(.easeInOut(duration: 0.2), value: card.platformValue)
                .animation(boardingFade, value: card.isBoarding)
                .cardInterest("schedule.card.platform") { interestFrames[$0] = $1 }
                // A departing lead keeps its "Departing" until the play fades it (D86), if it showed one.
                if let relative = card.relativeTime
                    ?? (look.leadOut > 0 && card.hasPlatform ? String(localized: "schedule.departing") : nil) {
                    let opacity = card.relativeTime == nil ? look.leadOut : look.countdown
                    // A separator glyph, not copy.
                    Text(verbatim: "·")
                        .font(TTFont.subhead)
                        .foregroundStyle(TTColor.inkTertiary)
                        .opacity(opacity)
                    Text(relative)
                        .font(TTFont.subhead.weight(.semibold))
                        .monospacedDigit()
                        .foregroundStyle(TTColor.ink)
                        .opacity(opacity)
                } else if let day = card.dayWord {
                    // The Alerts tab's card: when its train runs, in grey (TT-253, D129).
                    Text(verbatim: "·")
                        .font(TTFont.subhead)
                        .foregroundStyle(TTColor.inkTertiary)
                    Text(day)
                        .font(TTFont.subhead)
                        .foregroundStyle(TTColor.inkSecondary)
                }
            }
            .lineLimit(1)
            .fixedSize()
        }
    }

    /// "Arrival" in 13 pt, then the arrival time in 17 pt semibold, on one line level with the status.
    private var arrival: some View {
        HStack(alignment: .firstTextBaseline, spacing: TTSpace.s1) {
            Text("schedule.arrival")
                .font(TTFont.footnote)
                .foregroundStyle(TTColor.inkSecondary)
            Text(card.arrivalTime)
                .font(TTFont.timeArrival)
                .monospacedDigit()
                .strikethrough(card.isCancelled)
                .foregroundStyle(arrivalInk)
        }
        .lineLimit(1)
        .fixedSize()
    }

    private var timeInk: Color {
        if card.isCancelled { return TTColor.inkTertiary }
        return card.isDelayed ? TTColor.delayInk : TTColor.ink
    }

    /// The arrival's ink: as the time, except that on the train you ride it follows the ride's own lateness (TT-256, D130).
    private var arrivalInk: Color {
        if card.isCancelled { return TTColor.inkTertiary }
        return card.arrivesLate ? TTColor.delayInk : TTColor.ink
    }

    /// One tap arms a This-trip alert and fills the bell; another turns it off (TT-141), with the pop (TT-166). The bell's
    /// faces and its shake on a refusal (TT-190); taps while it waits do nothing (`AlertBellModel`).
    private var bellButton: some View {
        let label = bell == .on ? String(localized: "alert.bell.label_on") : String(localized: "alert.bell.label")
        return AlertBellButton(
            face: bell,
            shakes: shakes,
            label: Text(verbatim: String(format: label, card.trainName)),
            glyph: Self.bellGlyph,
            target: Self.bellTarget,
            hint: bellHint,
            action: onBell
        )
        .accessibilityIdentifier(bellID ?? "schedule.bell.\(card.id.tripId)")
    }

    private func report() {
        guard height > 0, anchor > 0 else { return }
        onSize(TimelineCardSize(height: wholePixels(height), anchor: wholePixels(anchor)))
    }

    /// A 32 pt time's centre falls on a half pixel, so a card can land on that half pixel too, and floating-point noise in
    /// the measurement then picks the pixel it draws on: one snapshot run drew a card 1 px off another. Snapped to whole
    /// pixels (a half pixel rounds down), every measurement of the same card is the same number.
    private func wholePixels(_ value: CGFloat) -> CGFloat {
        let scale = max(displayScale, 1)
        let halfPixels = (value * scale * 2).rounded()
        return (halfPixels / 2).rounded(.down) / scale
    }
}

/// The card's own coordinate space, where its time line's centre is the layout anchor.
private let cardSpace = "departureCard"


private extension View {
    /// Reports this element's frame on the card, where the card's tap counts it as interest (TT-209).
    func cardInterest(_ element: String, _ report: @escaping (String, CGRect) -> Void) -> some View {
        onGeometryChange(for: CGRect.self) { $0.frame(in: .named(cardSpace)) } action: { report(element, $0) }
    }
}

/// The rail's dashed part across a fold.
private struct VerticalLine: Shape {
    func path(in rect: CGRect) -> Path {
        Path { path in
            path.move(to: CGPoint(x: rect.midX, y: rect.minY))
            path.addLine(to: CGPoint(x: rect.midX, y: rect.maxY))
        }
    }
}

private extension View {
    /// A departed card's content (D86): half opacity and no colour at `look` 1.
    func departedLook(_ look: CGFloat) -> some View {
        opacity(1 - 0.5 * look).saturation(1 - look)
    }

    /// Centres the view on a point of the timeline whatever its size: on `y`, and on `x` when given.
    func centred(x: CGFloat? = nil, y: CGFloat) -> some View {
        frame(width: x == nil ? nil : 0, height: 0)
            .offset(x: x ?? 0, y: y)
    }
}

/// Draws `content` in the Now line's pose, from the clock's `pulseStart`: a view of its own, so a play redraws the Now
/// line, dot and label alone, and paused (no frames) at rest.
private struct NowPulsing<Content: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let motion: ScheduleMotionClock?
    /// A departure's play glides the line onto the departing ring and draws the rule out (TT-203); it wins over the pulse.
    var departure: DepartureCue = .rest
    @ViewBuilder let content: (NowPulse.Pose) -> Content

    var body: some View {
        let start = motion?.pulseStart
        let run = departure.run
        TimelineView(.animation(paused: start == nil && run.start == nil)) { context in
            if let elapsed = run.elapsed(at: context.date), elapsed < DeparturePlay.duration {
                content(DeparturePlay.now(at: elapsed, glide: departure.glide, reduceMotion: reduceMotion))
            } else {
                let elapsed = start.map { context.date.timeIntervalSince($0) }
                content(elapsed.map { NowPulse.pose(at: $0, reduceMotion: reduceMotion) } ?? NowPulse.rest)
            }
        }
    }
}

/// Draws `content` from a departure's play (TT-203, D86): the seconds since it started, or nil at rest. Only a view the play
/// moves (`involved`) reads the clock, so its start and end redraw those views alone.
private struct DeparturePlaying<Content: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let cue: DepartureCue
    let involved: Bool
    /// The landed card's swell (TT-255): `rest` on every other card.
    var landing: LandingCue = .rest
    /// The departure play's seconds, the swell's seconds (nil at rest) and Reduce Motion.
    @ViewBuilder let content: (Double?, Double?, Bool) -> Content

    var body: some View {
        let run = involved ? cue.run : .rest
        let swell = landing.run
        TimelineView(.animation(paused: run.start == nil && swell.start == nil)) { context in
            content(run.elapsed(at: context.date), landing.elapsed(at: context.date), reduceMotion)
        }
    }
}

/// A train's 2 pt line to its card. On the next train a short ink glint runs along it from the rail into the card every
/// 1.6 s, for as long as it is the next train (D80); without Schedule motion (snapshots) or under Reduce Motion the line is
/// plain ink instead, so the next train still stands out.
private struct NextGlintLine: View {
    @Environment(\.playsScheduleMotion) private var playsMotion
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let colour: Color
    let glints: Bool

    static let period = 1.6
    /// The glint crosses the line in the first part of each period, then the line rests.
    static let travel = 0.9
    static let glintLength: CGFloat = 8

    var body: some View {
        if glints, playsMotion, !reduceMotion {
            TimelineView(.animation) { context in
                let phase = context.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: Self.period) / Self.travel
                GeometryReader { proxy in
                    let width = proxy.size.width
                    Rectangle().fill(colour)
                        .overlay(alignment: .leading) {
                            if phase < 1 {
                                LinearGradient(colors: [TTColor.ink.opacity(0), TTColor.ink, TTColor.ink.opacity(0)], startPoint: .leading, endPoint: .trailing)
                                    .frame(width: Self.glintLength)
                                    .offset(x: -Self.glintLength + (width + Self.glintLength) * UnitCurve.easeInOut.value(at: phase))
                            }
                        }
                        .clipped()
                }
            }
        } else {
            Rectangle().fill(glints ? TTColor.ink : colour)
        }
    }
}

/// The Now dot and its two rings.
private struct NowDot: View {
    let motion: ScheduleMotionClock?
    var departure: DepartureCue = .rest
    let size: CGFloat
    let ring: CGFloat

    var body: some View {
        NowPulsing(motion: motion, departure: departure) { pose in
            ZStack {
                ringView(scale: pose.ringScale, opacity: pose.ringOpacity)
                ringView(scale: pose.echoScale, opacity: pose.echoOpacity)
                Circle()
                    .fill(TTColor.accent)
                    .frame(width: size, height: size)
                    .scaleEffect(pose.dotScale)
            }
            .opacity(pose.opacity)
            .offset(y: pose.offsetY)
        }
    }

    @ViewBuilder private func ringView(scale: CGFloat, opacity: Double) -> some View {
        if opacity > 0 {
            Circle()
                .strokeBorder(TTColor.accent, lineWidth: ring)
                .frame(width: size + 2 * ring, height: size + 2 * ring)
                .scaleEffect(scale)
                .opacity(opacity)
        }
    }
}
