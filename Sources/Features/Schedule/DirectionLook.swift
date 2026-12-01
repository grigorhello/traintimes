import Observation
import SwiftUI

/// Who chose a route that Schedule shows (TT-234, D116).
enum RouteChoice: Sendable {
    /// The rider, by hand: the station picker, a Recent row, the welcome's route, the swap button. Kept until the app has
    /// been out of view for more than 10 min, and it sets the widgets' morning way.
    case byHand
    /// One train's link: a notification, the Live Activity, a widget's train row, Alerts' "Pick a new train". Kept as a
    /// choice by hand is and it ends this visit's look, but it leaves the morning way.
    case trainLink
    /// A widget's route link: neither. The look may still turn it.
    case widgetRoute
}

/// Told each time the rider's choice puts a route on Schedule (`ScheduleViewModel.choices`): Automatic direction's look.
@MainActor
protocol RouteChoiceFollowing: AnyObject {
    /// `route` shows on Schedule now, chosen by `choice`.
    func chose(_ route: Route, by choice: RouteChoice)
    /// What Nearest station first stands at as the rider swaps by hand, for `route_swapped` (TT-265, D135).
    var swapAuto: SwapAuto? { get }
}

extension RouteChoiceFollowing {
    var swapAuto: SwapAuto? { nil }
}

/// Who turns the route without the swap button (TT-235, D116).
enum RouteTurnKind: Sendable {
    /// The look, from the rider's place: at an open, on coming back, after a ride that ended at the stop.
    case byItself
    /// The asking capsule's Switch.
    case switched
    /// The Turned capsule's Undo: the route goes back, and the arrow on From goes.
    case undone
}

/// What the look needs from Schedule: its route, whether Today shows, and the silent turn.
@MainActor
protocol RouteTurning: AnyObject {
    var route: Route? { get }
    var isToday: Bool { get }
    /// Today's next usable train on the route that shows (TT-265, D135): the first turn's sheet names it, and stays away
    /// when it leaves within 3 min.
    var nextTrain: Departure? { get }
    /// Turns the route round with no haptic and no event (`ScheduleViewModel.turn(_:while:)`). The other direction's
    /// trains are read first, while the old ones show; `stillMay` is asked once they are in, right before the route turns
    /// in that same step, and false leaves everything as it is. False when nothing turned.
    func turn(_ kind: RouteTurnKind, while stillMay: @MainActor () -> Bool) async -> Bool
}

/// Automatic direction's capsule on Schedule (TT-234, D116), in the bell capsule's place when no bell capsule is up.
struct DirectionCapsule: Equatable, Identifiable {
    enum Kind: Equatable {
        /// "Now from Union" with Undo, 5 s.
        case turned(station: String)
        /// "Trains from Union?" with Switch, 5 s.
        case asks(station: String)
        /// "Won’t switch by itself for an hour", 2.5 s, no action.
        case kept
    }

    let id: Int
    let kind: Kind

    var hasAction: Bool { kind != .kept }

    /// The capsule's line in three parts: the words before the station's short name, the name, which alone may be cut
    /// short, and what follows it.
    var line: (before: String, name: String, after: String) {
        switch kind {
        case .turned(let station): Self.split(String(localized: "direction.capsule.turned"), around: station)
        case .asks(let station): Self.split(String(localized: "direction.capsule.ask"), around: station)
        case .kept: (before: String(localized: "direction.capsule.kept"), name: "", after: "")
        }
    }

    /// The whole line, as VoiceOver reads it.
    var words: String {
        let line = line
        return line.before + line.name + line.after
    }

    /// Undo on a turn, Switch on the question, none on the line after Undo.
    var actionKey: String? {
        switch kind {
        case .turned: "button.undo"
        case .asks: "direction.capsule.switch"
        case .kept: nil
        }
    }

    private static func split(_ format: String, around name: String) -> (before: String, name: String, after: String) {
        guard let range = format.range(of: "%@") else { return (format, "", "") }
        return (String(format[..<range.lowerBound]), name, String(format[range.upperBound...]))
    }
}

/// The direction capsule's own small model: what shows, its timer and the finger's hold. The durations are the bell
/// capsule's (`AlertDependencies.capsuleActionDuration`, `capsulePlainDuration`, which `TT_TOAST_SECONDS` sets).
@Observable
@MainActor
final class DirectionCapsuleModel {
    private(set) var shown: DirectionCapsule?

    private let actionDuration: Duration
    private let plainDuration: Duration
    @ObservationIgnored private var hideTask: Task<Void, Never>?
    @ObservationIgnored private var nextID = 0

    init(actionDuration: Duration = .seconds(5), plainDuration: Duration = .milliseconds(2500)) {
        self.actionDuration = actionDuration
        self.plainDuration = plainDuration
    }

    func show(_ kind: DirectionCapsule.Kind) {
        nextID += 1
        let capsule = DirectionCapsule(id: nextID, kind: kind)
        shown = capsule
        scheduleHide(capsule)
    }

    /// A finger on the capsule keeps it up; lifting it starts the time again.
    func hold(_ holding: Bool) {
        hideTask?.cancel()
        if !holding, let shown { scheduleHide(shown) }
    }

    func dismiss() {
        hideTask?.cancel()
        if shown != nil { shown = nil }
    }

    private func scheduleHide(_ capsule: DirectionCapsule) {
        hideTask?.cancel()
        let duration = capsule.hasAction ? actionDuration : plainDuration
        hideTask = Task { [weak self] in
            try? await Task.sleep(for: duration)
            guard !Task.isCancelled, let self, self.shown?.id == capsule.id else { return }
            self.shown = nil
        }
    }
}

/// Automatic direction's look (TT-234, D116): once per visit, when Schedule is in front on Today with nothing over it,
/// one look at the location decides whether the route should leave from its other station. The route turns by itself
/// only when the answer is in before the trains can be read (by the moment the splash lifts on a cold start, within 1 s
/// on coming back) and the other direction's trains are in by then too (TT-235: a turn never empties the timeline, so
/// they are read first and late trains count as a late answer); a later answer, one after a touch on Schedule, or one
/// that may be on the train asks instead; after 10 s the reader stops. A ride that ended at your stop turns the route
/// with no reading. The rider's own choice wins: a route chosen by hand is kept until the app has been out of view for
/// more than 10 min, and Undo holds for an hour.
///
/// "Now from …" shows on the app's first 8 turns only (`DirectionRule.capsuleTurns`, TT-236), and on every turn with Reduce
/// Motion on. The first turn (a look's, a ride's proof, or a first Switch) brings the first-turn sheet instead (TT-265, D135: `intro`,
/// which replaced TT-236's one-time strip): the switch button's AUTO lands 300 ms after the names, the sheet 250 ms later,
/// both counted from the lift under the splash; a touch before it, something over Schedule, Nearest station first off or a
/// next train leaving within 3 min keep it for the next turn and show "Now from …" instead, which otherwise rises as the
/// sheet goes. From the first turn on, the button carries AUTO while nothing the rider chose holds the route (`showsMark`).
///
/// A visit is a cold start or a return from the background, until the next background. `ScheduleView` passes its `Scene`
/// on every change (`update(_:)`), its touches (`touched()`) and the background (`wentToBackground()`), and awaits
/// `cameBack(_:)` before its own arrival. Made in `RootView`; it never runs from the background or `AppDelegate`, and it
/// never asks for location.
@Observable
@MainActor
final class DirectionLook: RouteChoiceFollowing {
    /// What Schedule tells the look.
    struct Scene: Equatable {
        /// The scene is active.
        var isActive = false
        /// Schedule's tab is in front and no sheet of the app's is over it.
        var isInFront = false
        /// Something of Schedule's own is up: the station picker, the weather sheet, the Feedback sheet, the train
        /// question or the ride strip.
        var isBusy = false
        /// A bell's capsule or its day panel is up.
        var hasBellCapsule = false
        /// The launch splash still covers Schedule.
        var launchCovers = false
        /// Reduce Motion is on: the names do not trade, so "Now from …" shows on every turn (TT-236).
        var reduceMotion = false

        /// Nothing is over Schedule.
        var isClear: Bool { isActive && isInFront && !isBusy && !hasBellCapsule }
    }

    /// The last look, for Settings › Testing: how long it waited and what it did. No place.
    struct LastLook: Equatable {
        let waited: TimeInterval
        let outcome: DirectionRule.Outcome
    }

    let capsule: DirectionCapsuleModel
    private(set) var lastLook: LastLook?
    /// A look is running: Schedule listens for a tap on itself meanwhile.
    private(set) var isLooking = false
    /// The first turn's sheet (TT-265, D135), up from `introDelay` after the first turn by itself until Got it, a swipe
    /// down or a tap outside it.
    private(set) var intro: DirectionIntro?
    /// The first turn is made and its sheet is on its way: Schedule listens for a tap on itself, which shows "Now from …"
    /// instead.
    private(set) var awaitsIntro = false
    /// The switch button carries AUTO (TT-265, D135): Nearest station first reads on, the app has turned the route by
    /// itself once, and neither the hand hold nor the Undo hour keeps the route.
    private(set) var showsMark = false
    /// Bumped when the first turn's mark lands, so the button pops it once.
    private(set) var markPops = 0

    private let schedule: any RouteTurning
    private let location: any DirectionLocating
    private let stations: any StationRepository
    private let store: DirectionStore
    private let clock: any AppClock
    private let ride: (any DirectionRideSource)?
    private let track: @Sendable (Route, ServiceDay) async -> DirectionRule.Track?
    private let haptics: any HapticPlaying
    private let quick: Duration
    private let limit: Duration
    private let capsuleDelay: Duration
    private let markDelay: Duration
    private let introDelay: Duration
    private let liftFade: Duration
    private let playsSplash: Bool

    @ObservationIgnored private var scene = Scene()
    /// The visit is the cold start, not a return from the background.
    @ObservationIgnored private var isCold = true
    /// A route was saved when the visit began: the launch where the welcome sets the first route has no look.
    @ObservationIgnored private var hadRoute: Bool
    /// The next active scene begins a new visit.
    @ObservationIgnored private var beginsVisit = false
    /// This visit's look has run, or cannot run.
    @ObservationIgnored private var visitDone = false
    @ObservationIgnored private var run: Run?
    @ObservationIgnored private var runs = 0
    @ObservationIgnored private var tasks: [Task<Void, Never>] = []
    /// The route the app turned to in this visit: the swap button back from it is the Undo.
    @ObservationIgnored private var turned: Route?
    @ObservationIgnored private var turnsMade = 0
    /// `turnsMade` when this visit began, until the visit's first `cameBack(_:)` has read it: a turn that Schedule's own
    /// `update(_:)` made before it (a ride's proof turns at once) is still that arrival's.
    @ObservationIgnored private var turnsBeforeVisit: Int?
    @ObservationIgnored private var usedArrival: RideArrival?
    /// A capsule that waits for the splash to lift.
    @ObservationIgnored private var pendingCapsule: DirectionCapsule.Kind?
    @ObservationIgnored private var capsuleTask: Task<Void, Never>?
    @ObservationIgnored private var waiters: [CheckedContinuation<Void, Never>] = []
    /// The answer said turn and the other direction's trains are being read (TT-235): the route turns when they are in,
    /// unless the turn has become late by then.
    @ObservationIgnored private var turning: Turning?
    @ObservationIgnored private var turnings = 0
    @ObservationIgnored private var turningTimer: Task<Void, Never>?
    /// The first turn's mark and sheet on their way (TT-265).
    @ObservationIgnored private var markTask: Task<Void, Never>?
    @ObservationIgnored private var riseTask: Task<Void, Never>?
    /// The first turn's mark waits to land 300 ms after the names.
    @ObservationIgnored private var markWaits = false
    /// The mark and the sheet wait for the splash to lift.
    @ObservationIgnored private var followsLift = false
    /// The route the first turn left on, while its sheet is on its way or up, and what the sheet shows of it.
    @ObservationIgnored private var introRoute: Route?
    @ObservationIgnored private var introKm: Int?
    /// The other station's distance read from the station list, for a turn with no reading (a ride's proof, Switch).
    @ObservationIgnored private var kmTask: Task<Void, Never>?
    /// "Now from …" rises as the sheet goes (the turn was among the first 8, or Reduce Motion is on).
    @ObservationIgnored private var introShowsCapsule = false
    /// The sheet comes with the next turn by itself even when seen (Settings › Testing).
    @ObservationIgnored private var introForced = false
    @ObservationIgnored private var intros = 0

    /// A turn that waits for its trains.
    private struct Turning {
        let id: Int
        let route: Route
        /// Decided under the splash: the trains have until it lifts. Otherwise the rest of the 1 s.
        let underSplash: Bool
        /// The two stations' places, for the sheet's distance; none with a ride's proof.
        let ends: DirectionRule.Ends?
        /// Device time, for `LastLook.waited`.
        let startedAt: Date
    }

    /// A look in progress.
    private struct Run {
        let id: Int
        let route: Route
        /// Device time, for `LastLook.waited` only.
        let startedAt: Date
        /// The answer may still turn the route by itself.
        var mayTurn = true
        /// A cold start under the splash: `mayTurn` lasts until it lifts.
        var underSplash: Bool
        var ends: DirectionRule.Ends?
        var track: DirectionRule.Track?
        var reading: DirectionReading?
    }

    /// `track`: the track between the route's two stations for the train check, nil where there is none (fixture runs).
    /// `quick`, `limit` and `capsuleDelay` are the rule's times; tests shorten them. `markDelay` and `introDelay` are when
    /// the first turn's AUTO and sheet come (TT-265, D135: 300 ms after the names land, then 250 ms more), from the turn or,
    /// under the splash, from the lift plus `liftFade` (when the names start to trade there). `playsSplash` is whether a cold
    /// start plays the launch splash: where it does not, a cold start follows the coming-back rule.
    init(
        schedule: any RouteTurning, location: any DirectionLocating, stations: any StationRepository, store: DirectionStore,
        clock: any AppClock, ride: (any DirectionRideSource)? = nil,
        track: @escaping @Sendable (Route, ServiceDay) async -> DirectionRule.Track? = { _, _ in nil },
        capsule: DirectionCapsuleModel = DirectionCapsuleModel(), haptics: any HapticPlaying = TTHaptics.shared,
        quick: Duration = DirectionRule.quick, limit: Duration = DirectionRule.limit,
        capsuleDelay: Duration = .milliseconds(1000), markDelay: Duration = .seconds(SwapMotion.restTime + 0.3),
        introDelay: Duration = .seconds(SwapMotion.restTime + 0.55),
        liftFade: Duration = .seconds(LaunchMotion.timing.markFadeDuration), playsSplash: Bool = LaunchMotion.plays
    ) {
        self.schedule = schedule
        self.location = location
        self.stations = stations
        self.store = store
        self.clock = clock
        self.ride = ride
        self.track = track
        self.capsule = capsule
        self.haptics = haptics
        self.quick = quick
        self.limit = limit
        self.capsuleDelay = capsuleDelay
        self.markDelay = markDelay
        self.introDelay = introDelay
        self.liftFade = liftFade
        self.playsSplash = playsSplash
        hadRoute = schedule.route != nil
        refreshMark()
    }

    /// Automatic direction reads on: location allowed with Precise Location, unless the rider turned it off.
    var isOn: Bool { location.readsOn(store) }

    /// Schedule listens for a tap on itself: a look runs, or the first turn's sheet is on its way.
    var listensForTouch: Bool { isLooking || awaitsIntro }

    /// `route_swapped`'s `auto` (TT-265, D135): off, held by the rider's own choice, or on.
    var swapAuto: SwapAuto? {
        guard isOn else { return .off }
        let now = clock.now
        let undone = schedule.route.map { store.holdsUndo(for: $0, at: now) } ?? false
        return store.holdsChoice(at: now) || undone ? .held : .on
    }

    // MARK: Schedule's side

    /// Schedule's scene changed. Starts the visit's look once nothing is over Schedule on Today, lets a ride's proof turn
    /// the route, stops a look when the scene leaves active, and ends the direction capsule when a bell's takes the stage.
    func update(_ scene: Scene) {
        let lifted = self.scene.launchCovers && !scene.launchCovers
        self.scene = scene
        if scene.hasBellCapsule {
            capsuleTask?.cancel()
            pendingCapsule = nil
            capsule.dismiss()
        }
        if lifted {
            // The splash lifted: the trains can be read from here, so a later answer asks.
            if var run, run.underSplash {
                run.underSplash = false
                run.mayTurn = false
                self.run = run
                resumeWaiters()
            }
            // The other direction's trains were not in by the lift: the launch plays as it is and the capsule asks.
            if let turning, turning.underSplash { turnIsLate(turning.id, afterLift: true) }
            if let kind = pendingCapsule {
                pendingCapsule = nil
                showSoon(kind)
            }
            if followsLift { startFollowing(lead: liftFade) }
        }
        // The sheet goes with the setting, and under anything the app puts over Schedule (a notification's Trip details).
        if !isOn || (intro != nil && !scene.isInFront) { dropIntro() }
        refreshMark()
        guard scene.isActive else {
            if run != nil { finish(.nothing(.left)) }
            dropTurning()
            return
        }
        if beginsVisit {
            beginsVisit = false
            hadRoute = schedule.route != nil
            turnsBeforeVisit = turnsMade
        }
        proveIfDue()
        startIfDue()
    }

    /// A drag or a tap on Schedule itself, or a day tapped: the rider is reading, so an answer from here on asks.
    func touched() {
        // The first turn's sheet was on its way: the rider is reading, so "Now from …" shows instead (TT-265).
        if awaitsIntro { skipIntro() }
        // The trains for a turn are still being read (a drag or a day tap; the read takes a moment only, so Schedule does
        // not listen for plain taps then): the rider is reading the old ones, so the capsule asks.
        if let turning { return turnIsLate(turning.id) }
        guard var run, run.mayTurn else { return }
        run.mayTurn = false
        run.underSplash = false
        self.run = run
        resumeWaiters()
    }

    /// The app went to the background: the visit is over. A running look is cancelled and the capsule goes.
    func wentToBackground() {
        store.leftView(at: clock.now)
        if run != nil { finish(.nothing(.left)) }
        dropTurning()
        dropIntro()
        capsuleTask?.cancel()
        pendingCapsule = nil
        capsule.dismiss()
        isCold = false
        beginsVisit = true
        visitDone = false
        turned = nil
    }

    /// Back in the app: `ScheduleViewModel.cameToForeground(looking:)` awaits this before its own arrival, 1 s at most, so
    /// there is one arrival and one Now play. True when the route turned, whose own load, jump and Now play are then the
    /// arrival's. The cold start does not wait: its look runs under the splash.
    func cameBack(_ scene: Scene) async -> Bool {
        let made = turnsMade
        update(scene)
        // Schedule's own `update(_:)` may have begun this visit first: a turn it made then is this arrival's too.
        let before = turnsBeforeVisit ?? made
        turnsBeforeVisit = nil
        if turnsMade != before { return true }
        // A look that may still turn, or a turn whose trains are being read.
        guard !isCold, run?.mayTurn == true || turning != nil else { return false }
        await withCheckedContinuation { waiters.append($0) }
        return turnsMade != before
    }

    /// The Turned capsule's Undo: the route turns back, and not again between these two stations for an hour.
    func undo() async {
        guard case .turned = capsule.shown?.kind, let route = schedule.route else { return }
        haptics.play(.undo)
        turned = nil
        store.startUndoHour(for: route, at: clock.now)
        capsule.show(.kept)
        _ = await schedule.turn(.undone) { true }
        refreshMark()
    }

    /// The asking capsule's Switch: the route turns, with no capsule after. A first one earns the button's AUTO, which
    /// lands with the names, and brings the first turn's sheet when it was never seen (TT-265, D135), with no capsule as it
    /// goes.
    func switchRoute() async {
        guard case .asks = capsule.shown?.kind else { return }
        haptics.play(.swap)
        capsule.dismiss()
        let earns = !store.hasMark
        guard await schedule.turn(.switched, while: { true }) else { return }
        if offersIntro, let route = schedule.route {
            follow(earnsMark: earns, intro: route)
        } else if earns {
            follow(earnsMark: true, intro: nil)
        }
    }

    // MARK: The first turn's sheet and the AUTO mark (TT-265, D135)

    /// The sheet's Got it (`gotIt`), or a swipe down or a tap outside it: seen for good, Tap, and "Now from …" with Undo
    /// rises at once.
    func closeIntro(gotIt: Bool) {
        guard let intro else { return }
        if gotIt { intro.session.gotIt() }
        haptics.play(.introDone)
        endIntro(intro, showsCapsule: true)
    }

    /// A tap on the sheet's stage moved a step: Tick.
    func introStepped() {
        haptics.play(.introStep)
    }

    /// Settings › Testing: the next turn by itself brings the sheet again, seen or not.
    func showIntroNext() {
        introForced = true
    }

    /// Snapshots: the sheet up at once over `route`, as a turn leaves it.
    func showIntro(_ intro: DirectionIntro, over route: Route) {
        introRoute = route
        self.intro = intro
    }

    /// The rider turned the switch off in Settings: a sheet on its way goes, and so does AUTO.
    func turnedOffInSettings() {
        dropIntro()
        refreshMark()
    }

    /// The sheet comes with this turn: Nearest station first reads on and it was never seen (riders who answered TT-236's
    /// strip met the feature already).
    private var offersIntro: Bool {
        isOn && (introForced || (!store.introSeen && !store.stripAnswered))
    }

    /// After a turn: the first one's AUTO and, with `intro`, the sheet, 300 and 550 ms after the names start to trade.
    private func follow(earnsMark: Bool, intro route: Route?, ends: DirectionRule.Ends? = nil, showsCapsule: Bool = false) {
        if earnsMark { markWaits = true }
        if let route {
            introRoute = route
            introKm = ends.map { Self.km($0.from, $0.to) }
            introShowsCapsule = showsCapsule
            awaitsIntro = true
            if ends == nil { measure(route) }
        }
        refreshMark()
        guard markWaits || awaitsIntro else { return }
        if scene.launchCovers { followsLift = true } else { startFollowing(lead: .zero) }
    }

    private static func km(_ from: GeoPoint, _ to: GeoPoint) -> Int {
        Int((TrackShape.distance(from, to) / 1000).rounded())
    }

    /// A turn with no reading: the two stations' places come from the station list by id, before the sheet rises.
    private func measure(_ route: Route) {
        kmTask?.cancel()
        let stations = stations
        kmTask = Task { [weak self] in
            let list = try? await stations.stations()
            guard !Task.isCancelled,
                let from = list?.first(where: { $0.id == route.from.id })?.place,
                let to = list?.first(where: { $0.id == route.to.id })?.place,
                let self, self.introRoute == route, self.intro == nil
            else { return }
            self.introKm = Self.km(from, to)
        }
    }

    private func startFollowing(lead: Duration) {
        followsLift = false
        if markWaits {
            let wait = lead + markDelay
            markTask?.cancel()
            markTask = Task { [weak self] in
                try? await Task.sleep(for: wait)
                guard !Task.isCancelled else { return }
                self?.landMark(pops: true)
            }
        }
        if awaitsIntro {
            let wait = lead + introDelay
            riseTask?.cancel()
            riseTask = Task { [weak self] in
                try? await Task.sleep(for: wait)
                guard !Task.isCancelled else { return }
                self?.riseIntro()
            }
        }
    }

    private func landMark(pops: Bool) {
        markTask?.cancel()
        markTask = nil
        guard markWaits else { return }
        markWaits = false
        store.earnMark()
        refreshMark()
        if pops, showsMark { markPops += 1 }
    }

    /// The sheet rises unless Schedule has changed, Nearest station first reads off or the next train leaves within 3 min
    /// (or is boarding): then "Now from …" shows instead and the sheet waits for the next turn.
    private func riseIntro() {
        riseTask = nil
        guard awaitsIntro, let route = introRoute else { return }
        awaitsIntro = false
        let now = clock.now
        let next = schedule.nextTrain
        let hurries = next.map { $0.isBoarding(at: now) || $0.departureTime.timeIntervalSince(now) <= Self.hurry } ?? false
        guard scene.isClear, schedule.isToday, schedule.route == route, isOn, !hurries else {
            introRoute = nil
            return showTurnedCapsule(route)
        }
        introForced = false
        intros += 1
        let near = StationNames.short(route.from.name)
        intro = DirectionIntro(
            id: intros,
            stations: IntroStations(near: near, far: StationNames.short(route.to.name), farKm: introKm),
            next: next.map {
                DirectionIntro.NextTrain(
                    station: near, departs: $0.departureTime,
                    minutes: max(1, Int(($0.departureTime.timeIntervalSince(now) / 60).rounded(.up)))
                )
            },
            session: FeatureIntroSession(feature: .nearestStation, source: .firstTurn, loops: false, outcome: .dismissed)
        )
    }

    /// The next train leaves within this: the rider has no time for the sheet.
    static let hurry: TimeInterval = 180

    /// A touch before the sheet rose: "Now from …" now, and the sheet waits for the next turn.
    private func skipIntro() {
        riseTask?.cancel()
        riseTask = nil
        awaitsIntro = false
        if followsLift, !markWaits { followsLift = false }
        guard let route = introRoute else { return }
        introRoute = nil
        showTurnedCapsule(route)
    }

    /// The sheet on its way or up goes with no capsule: the background, a route chosen by the rider or a link, the
    /// setting off. A sheet that showed counts as seen; the mark lands as it is.
    private func dropIntro() {
        riseTask?.cancel()
        riseTask = nil
        followsLift = false
        if awaitsIntro { awaitsIntro = false }
        if markWaits { landMark(pops: false) }
        if let intro {
            endIntro(intro, showsCapsule: false)
        } else {
            introRoute = nil
        }
    }

    private func endIntro(_ intro: DirectionIntro, showsCapsule: Bool) {
        intro.session.close()
        self.intro = nil
        store.introSeen = true
        let route = introRoute
        introRoute = nil
        if showsCapsule, let route { showTurnedCapsule(route) }
    }

    /// "Now from …" with Undo at once, where the turn asked for it and Schedule still shows that route.
    private func showTurnedCapsule(_ route: Route) {
        guard introShowsCapsule else { return }
        introShowsCapsule = false
        guard scene.isActive, !scene.hasBellCapsule, schedule.route == route else { return }
        capsuleTask?.cancel()
        pendingCapsule = nil
        capsule.show(.turned(station: StationNames.short(route.from.name)))
    }

    /// AUTO shows while Nearest station first reads on, the app has turned the route once and nothing the rider chose
    /// keeps the route (the hand hold, the Undo hour); a first turn's mark waits for its moment.
    private func refreshMark() {
        let now = clock.now
        let held = store.holdsChoice(at: now) || (schedule.route.map { store.holdsUndo(for: $0, at: now) } ?? false)
        let shows = isOn && store.hasMark && !markWaits && !held
        if showsMark != shows { showsMark = shows }
    }

    // MARK: The rider's choice

    func chose(_ route: Route, by choice: RouteChoice) {
        let now = clock.now
        dropIntro()
        defer { refreshMark() }
        switch choice {
        case .byHand:
            if run != nil { finish(.nothing(.chosenByHand)) }
            dropTurning()
            store.choseByHand(at: now)
            store.setMorningWay(from: route, at: now)
            capsuleTask?.cancel()
            pendingCapsule = nil
            if let turned, route.from.id == turned.to.id, route.to.id == turned.from.id {
                // The swap button back from a turn the app made is the Undo, once the capsule has gone and before.
                store.startUndoHour(for: route, at: now)
                capsule.show(.kept)
            } else {
                capsule.dismiss()
            }
            turned = nil
        case .trainLink:
            if run != nil { finish(.nothing(.chosenByLink)) }
            dropTurning()
            visitDone = true
            store.choseByHand(at: now)
            capsuleTask?.cancel()
            pendingCapsule = nil
            capsule.dismiss()
            turned = nil
        case .widgetRoute:
            // Applied before the look, which may turn it: a look that ran for the old route starts again, and Schedule's
            // arrival goes on waiting for the new one. What a finished look or a ride's proof said about the old route
            // goes with it (the capsule, and the turn the swap button would undo), and the new route gets its own look.
            let restarts = run != nil || turning != nil
            if run != nil { finish(.nothing(.restarted), keepsWaiters: true) }
            dropTurning(keepsWaiters: true)
            capsuleTask?.cancel()
            pendingCapsule = nil
            capsule.dismiss()
            turned = nil
            visitDone = false
            startIfDue()
            if restarts, run == nil { resumeWaiters() }
        }
    }

    // MARK: The look

    /// A ride that ended at your stop is proof with no reading: once the ride's sheet is gone and Schedule shows, the
    /// route turns to leave from that stop, when it is the route's To, within an hour of the ride's end. The Undo hour
    /// stops it; a route chosen by hand does not.
    private func proveIfDue() {
        guard let arrival = ride?.arrival, arrival != usedArrival else { return }
        let now = clock.now
        guard now.timeIntervalSince(arrival.at) <= DirectionRule.proofLasts else {
            usedArrival = arrival
            return
        }
        guard scene.isClear, schedule.isToday, ride?.holdsRide != true, let route = schedule.route else { return }
        usedArrival = arrival
        guard isOn, route.to.id == arrival.stopId, !store.holdsUndo(for: route, at: now) else { return }
        if run != nil { finish(.nothing(.rideProof)) }
        dropTurning(keepsWaiters: true)
        visitDone = true
        lastLook = LastLook(waited: 0, outcome: .turn)
        turn(route, underSplash: playsSplash && scene.launchCovers, within: quick, startedAt: Date(), ends: nil)
    }

    private func startIfDue() {
        guard run == nil, !visitDone, scene.isClear, schedule.isToday else { return }
        visitDone = true
        let now = clock.now
        guard hadRoute, let route = schedule.route else { return note(.noRoute) }
        // Read right before each start; the look never asks.
        guard isOn else { return note(.off) }
        guard ride?.holdsRide != true else { return note(.riding) }
        guard !store.holdsChoice(at: now) else { return note(.chosenByHand) }
        guard !store.holdsUndo(for: route, at: now) else { return note(.undone) }
        start(route)
    }

    private func start(_ route: Route) {
        runs += 1
        let id = runs
        // Where no splash plays, a cold start follows the coming-back rule.
        let underSplash = isCold && playsSplash && scene.launchCovers
        run = Run(id: id, route: route, startedAt: Date(), underSplash: underSplash)
        isLooking = true
        let stations = stations
        let track = track
        let day = ServiceDay(containing: clock.now)
        tasks.append(
            Task { [weak self] in
                // The places come from the station list by id: a saved route carries none.
                let list = try? await stations.stations()
                guard let from = list?.first(where: { $0.id == route.from.id })?.place,
                    let to = list?.first(where: { $0.id == route.to.id })?.place
                else {
                    self?.finish(.nothing(.noPlaces), run: id)
                    return
                }
                let rails = await track(route, day)
                let ends = DirectionRule.Ends(fromId: route.from.id, from: from, toId: route.to.id, to: to)
                self?.ready(ends, track: rails, run: id)
            }
        )
        if !underSplash {
            let quick = quick
            tasks.append(
                Task { [weak self] in
                    try? await Task.sleep(for: quick)
                    guard !Task.isCancelled else { return }
                    self?.quickPassed(run: id)
                }
            )
        }
        let limit = limit
        tasks.append(
            Task { [weak self] in
                try? await Task.sleep(for: limit)
                guard !Task.isCancelled else { return }
                self?.finish(.nothing(.noReading), run: id)
            }
        )
        location.start { [weak self] reading in self?.read(reading, run: id) }
    }

    private func read(_ reading: DirectionReading, run id: Int) {
        guard var run, run.id == id else { return }
        run.reading = reading
        self.run = run
        decide()
    }

    private func ready(_ ends: DirectionRule.Ends, track: DirectionRule.Track?, run id: Int) {
        guard var run, run.id == id else { return }
        run.ends = ends
        run.track = track
        self.run = run
        decide()
    }

    private func quickPassed(run id: Int) {
        guard var run, run.id == id else { return }
        run.mayTurn = false
        self.run = run
        resumeWaiters()
    }

    /// The first reading that gives an answer decides; one that says nothing waits for the next.
    private func decide() {
        guard let run, let ends = run.ends, let reading = run.reading else { return }
        let verdict = DirectionRule.verdict(ends: ends, reading: reading, track: run.track)
        guard let outcome = DirectionRule.outcome(of: verdict, mayTurn: run.mayTurn) else { return }
        finish(outcome)
    }

    /// `keepsWaiters`: the look starts again at once, so `cameBack(_:)` goes on waiting.
    private func finish(_ outcome: DirectionRule.Outcome, run id: Int? = nil, keepsWaiters: Bool = false) {
        guard let run, id == nil || run.id == id else { return }
        self.run = nil
        isLooking = false
        tasks.forEach { $0.cancel() }
        tasks = []
        location.stop()
        var outcome = outcome
        // An answer that arrives while something is over Schedule, a bell's capsule is up, or the route or the day has
        // changed is dropped.
        if outcome == .turn || outcome == .ask, !scene.isClear || !schedule.isToday || schedule.route != run.route {
            outcome = .nothing(.covered)
        }
        let waited = Date().timeIntervalSince(run.startedAt)
        lastLook = LastLook(waited: waited, outcome: outcome)
        switch outcome {
        case .turn:
            // The arrival goes on waiting until the trains are in and the route turns, or the turn is late.
            turn(
                run.route, underSplash: run.underSplash, within: quick - .seconds(waited), startedAt: run.startedAt,
                ends: run.ends
            )
            return
        case .ask:
            ask(run.route)
        case .nothing:
            break
        }
        if !keepsWaiters { resumeWaiters() }
    }

    /// "Trains from Union?" with Switch. Under the splash the question waits for the lift, as "Now from Union" does.
    private func ask(_ route: Route) {
        let question = DirectionCapsule.Kind.asks(station: StationNames.short(route.to.name))
        if scene.launchCovers { pendingCapsule = question } else { capsule.show(question) }
    }

    private func note(_ reason: DirectionRule.Reason) {
        lastLook = LastLook(waited: 0, outcome: .nothing(reason))
    }

    /// The route turns by itself (TT-235, D116). A turn never empties the timeline, so Schedule reads the other
    /// direction's trains first, while the old ones show, and the route turns in the step that puts them on screen:
    /// silent, then "Now from Union" 1000 ms later (after the splash has lifted). The trains have what is left of the
    /// time an answer has: until the splash lifts on a cold start (`underSplash`), `within` otherwise. Later than that,
    /// after a touch, or with no timetable to read, the answer counts as late: nothing moves and the capsule asks.
    private func turn(
        _ route: Route, underSplash: Bool, within: Duration, startedAt: Date, ends: DirectionRule.Ends?
    ) {
        turnings += 1
        let id = turnings
        turning = Turning(id: id, route: route, underSplash: underSplash, ends: ends, startedAt: startedAt)
        turningTimer?.cancel()
        turningTimer = nil
        if !underSplash {
            turningTimer = Task { [weak self] in
                try? await Task.sleep(for: within)
                guard !Task.isCancelled else { return }
                self?.turnIsLate(id)
            }
        }
        Task { [weak self] in
            guard let self else { return }
            let made = await self.schedule.turn(.byItself) { self.makesTurn(id) }
            // Not made with the turn still waiting: there was no timetable to read.
            if !made { self.turnIsLate(id) }
        }
    }

    /// Schedule has the other direction's trains and asks, right before it turns the route: yes while the turn still
    /// waits and Schedule is as the look found it. The turn is counted; "Now from …" follows on the first 8 (always with
    /// Reduce Motion), or the first turn's sheet comes first (TT-265, D135; a ride's proof too, with no distance).
    private func makesTurn(_ id: Int) -> Bool {
        guard let turning, turning.id == id else { return false }
        let route = turning.route
        guard scene.isClear, schedule.isToday, schedule.route == route else {
            lastLook = LastLook(waited: Date().timeIntervalSince(turning.startedAt), outcome: .nothing(.covered))
            dropTurning()
            return false
        }
        turnsMade += 1
        let turnedTo = Route(from: route.to, to: route.from, line: route.line)
        turned = turnedTo
        dropTurning()
        let counted = store.turnsCounted
        let earns = !store.hasMark
        store.countTurn()
        let shows = counted < DirectionRule.capsuleTurns || scene.reduceMotion
        if offersIntro {
            follow(earnsMark: earns, intro: turnedTo, ends: turning.ends, showsCapsule: shows)
        } else {
            if earns { follow(earnsMark: true, intro: nil) }
            if shows { showSoon(.turned(station: StationNames.short(route.to.name))) }
        }
        return true
    }

    /// The trains did not come in time: nothing moves, and the capsule asks (TT-234's ask) if Schedule is still as the
    /// look found it. `afterLift`: the splash has just lifted, and the question shows as one held under it does.
    private func turnIsLate(_ id: Int, afterLift: Bool = false) {
        guard let turning, turning.id == id else { return }
        let route = turning.route
        let stands = scene.isClear && schedule.isToday && schedule.route == route
        lastLook = LastLook(
            waited: Date().timeIntervalSince(turning.startedAt), outcome: stands ? .ask : .nothing(.covered)
        )
        dropTurning()
        guard stands else { return }
        if afterLift {
            showSoon(.asks(station: StationNames.short(route.to.name)))
        } else {
            ask(route)
        }
    }

    /// Ends a turn that waits for its trains: Schedule's question then gets a no. `keepsWaiters`: a look starts again
    /// at once, so `cameBack(_:)` goes on waiting.
    private func dropTurning(keepsWaiters: Bool = false) {
        guard turning != nil else { return }
        turning = nil
        turningTimer?.cancel()
        turningTimer = nil
        if !keepsWaiters { resumeWaiters() }
    }

    private func showSoon(_ kind: DirectionCapsule.Kind) {
        guard !scene.launchCovers else {
            pendingCapsule = kind
            return
        }
        capsuleTask?.cancel()
        let delay = capsuleDelay
        capsuleTask = Task { [weak self] in
            try? await Task.sleep(for: delay)
            guard !Task.isCancelled, let self, self.scene.isActive, !self.scene.hasBellCapsule else { return }
            self.capsule.show(kind)
        }
    }

    private func resumeWaiters() {
        let waiting = waiters
        waiters = []
        for waiter in waiting { waiter.resume() }
    }
}

/// The first turn's sheet (TT-265, D135; Route and stations canvas, boards 21 to 26): the stations its scenes play, the
/// next train's line under Got it and the visit's player, whose events say `first_turn`.
struct DirectionIntro: Identifiable {
    /// "Next train from Union 5:02 PM · in 11 min": the time is formatted by the view.
    struct NextTrain: Equatable {
        let station: String
        let departs: Date
        let minutes: Int
    }

    let id: Int
    let stations: IntroStations
    let next: NextTrain?
    let session: FeatureIntroSession
}

extension EnvironmentValues {
    /// Automatic direction's look (TT-234, D116), from `RootView`; nil in previews and snapshots that draw Schedule alone.
    @Entry var directionLook: DirectionLook? = nil
    /// False in snapshots of Schedule behind the first turn's sheet (TT-265): Schedule draws its scrim and bright route
    /// card, and the test draws the sheet itself, since a system sheet presented in the test host's window is not drawn
    /// in a fixed state.
    @Entry var presentsIntroSheet: Bool = true
}
