import Foundation
import Observation

/// What the Trip details sheet shows (TT-118, TT-163; the stops card and the fact lines since TT-274, D142), every time
/// already formatted by the one formatter (D17).
struct TripDetails: Hashable {
    /// One time. A time that runs a minute or more late is the expected one in delay-ink with `scheduled` struck under it.
    struct Time: Hashable {
        let value: String
        var scheduled: String?
        var isLate = false
    }

    struct Stop: Hashable, Identifiable {
        let id: String
        let name: String
        let time: Time
        /// Origin and destination: semibold name and time, the ring and the pin.
        let isEnd: Bool
        /// The live feed says the train does not stop here: a cross on the rail and a struck time.
        let isSkipped: Bool
        /// GO says the station has no step-free access (TT-275, D143): "No step-free access" under the name, the row 56 pt.
        /// Never on a stop the train skips or on a cancelled train.
        var lacksStepFree = false
    }

    /// A stretch the train runs through without stopping (D35's express, TT-274): one 36 pt row with the bolt on the rail
    /// after the stop at `after` (an index into `stops`), "Skips 4 stations".
    struct Skip: Hashable {
        let after: Int
        let words: String
    }

    /// One row of the stops card, top to bottom.
    enum Row: Hashable, Identifiable {
        case stop(Stop, index: Int)
        case skip(Skip)
        /// "3 more stops" (folded) or "Hide stops" (open); `hasSkip`: a skipped stretch lies inside the fold, so its bolt
        /// sits on this row.
        case fold(words: String, isOpen: Bool, hasSkip: Bool)

        var id: String {
            switch self {
            case .stop(let stop, _): "stop.\(stop.id)"
            case .skip(let skip): "skip.\(skip.after)"
            case .fold: "fold"
            }
        }
    }

    /// From this many stations the stops card folds (D142): the first, the next, "N more stops", the one before the last,
    /// the last. Five or fewer show whole.
    static let foldFrom = 6

    /// "7:32 AM train": the scheduled departure, which stays the train's name (D9). The sheet's accessibility label.
    let title: String
    /// The first and last stop, else the route's.
    let origin: String
    let destination: String
    let departure: Time
    let arrival: Time
    /// From the stopping-pattern rule (D35): the accent "Express" fact line. Never on a cancelled train.
    let isExpress: Bool
    /// GO's timetable (TT-275, D143): "Bikes allowed" or "No bikes" after "Express" on the first fact line; nil when the
    /// feed says nothing, and on a cancelled train.
    let bikes: Trip.Bikes?
    /// "26 min ride": arrival minus departure of the two times shown.
    let rideLine: String
    /// Cancelled or stop skipped: no fact lines.
    let isCancelled: Bool
    /// Cancelled itself (not only a skipped stop): every time is struck.
    let isTrainCancelled: Bool
    /// The train has left (`BoardingRule`): the rows in grey.
    let hasDeparted: Bool
    /// Every stop, the two ends included (the route's two stations when the stops are not loaded).
    let stops: [Stop]
    /// The stretches the train runs through, where the line's order is known (`GONetwork.stationsBetween`).
    let skips: [Skip]
    /// The Directions button after the origin's name (TT-188, D64; a round icon button since TT-274).
    let showsDirections: Bool

    /// The list folds from six stations, unless the live feed skips a stop (that row stays in view).
    var folds: Bool { stops.count >= Self.foldFrom && !stops.contains(where: \.isSkipped) }

    /// The stops hidden while folded: all but the first two and the last two.
    var hidden: ClosedRange<Int>? { folds ? 2...(stops.count - 3) : nil }

    /// The rows of the stops card: folded, the fold row after the second stop stands for the stops in `hidden` and any
    /// skipped stretch among them (its bolt then sits on the fold row); open, the fold row ("Hide stops") stays in its
    /// place and every stop and stretch shows.
    func rows(open: Bool) -> [Row] {
        var rows: [Row] = []
        // The stretches that start inside the fold: from the second stop to the last hidden one.
        let folded = hidden.map { ($0.lowerBound - 1)...$0.upperBound }
        for (index, stop) in stops.enumerated() {
            let skip = skips.first { $0.after == index }
            guard let hidden, let folded else {
                rows.append(.stop(stop, index: index))
                if let skip { rows.append(.skip(skip)) }
                continue
            }
            if open || !hidden.contains(index) { rows.append(.stop(stop, index: index)) }
            if index == folded.lowerBound {
                let words = open
                    ? String(localized: "trip.hide_stops")
                    : String(format: String(localized: "trip.more_stops"), hidden.count)
                let inside = skips.contains { folded.contains($0.after) }
                rows.append(.fold(words: words, isOpen: open, hasSkip: !open && inside))
            }
            if let skip, open || !folded.contains(index) { rows.append(.skip(skip)) }
        }
        return rows
    }

    /// The bikes words on the first fact line (TT-275, D143): "Bikes allowed" or "No bikes"; nil when GO says nothing.
    var bikesWords: String? {
        switch bikes {
        case .allowed: String(localized: "trip.bikes_allowed")
        case .notAllowed: String(localized: "trip.no_bikes")
        case nil: nil
        }
    }

    /// "Skips 4 stations", "Skips 1 station".
    static func skipWords(_ count: Int) -> String {
        count == 1 ? String(localized: "trip.skips_one") : String(format: String(localized: "trip.skips"), count)
    }
}

/// The Time changed card (TT-254, D129; TT-274 keeps it as built): an alert whose usual train left the timetable.
struct TripAlertCard: Hashable {
    let ruleID: AlertRule.ID
    /// "7:32 AM is no longer in the timetable."
    let changedLine: String
}

/// My trains at the foot of Trip details (TT-274, D142; the Trip details canvas's boards 1 to 3): the 56 pt bell beside
/// "I’m on board", or the one wide button the rest of the time. Every word already formatted.
struct MyTrainControl: Hashable {
    enum State: Hashable {
        /// Not in My trains: the outline bell, "Add to My trains".
        case add
        /// In My trains: the accent `bell.fill`, "In My trains" with the repeat days or the day word.
        case saved
        /// In My trains but switched off on the My trains tab: the outline bell, "In My trains" and a grey "Off".
        case off
    }

    let state: State
    /// The bell's face as the bell model draws it (the hold while iOS asks, the wait while saving).
    let face: BellFace
    /// Monday first: a repeating train's days; empty for a one-day train.
    let days: [MyTrainDay]
    /// A one-day train's day in the circles' place: "Today", "Tomorrow", "Friday".
    let dayWord: String?

    /// The tap's feel (TT-279, D147): Add plays the bell's feels as it saves; In My trains only opens the sheet, so it taps.
    var tapFeel: HapticMoment? { state == .add ? nil : .press }

    /// `trip.myTrains`' value: `saved`, `add` or `off`.
    var value: String {
        switch state {
        case .add: "add"
        case .saved: "saved"
        case .off: "off"
        }
    }
}

/// One of the seven day circles, on the wide button (19 pt) and in the sheet (42 pt).
struct MyTrainDay: Hashable, Identifiable {
    /// The ISO weekday, 1 is Monday.
    let id: Int
    /// "M".
    let letter: String
    /// "Monday".
    let name: String
    let isOn: Bool
}

/// The My train sheet (TT-274, D142, board 5): the train and its route, the seven day circles, what the rider gets, Done
/// (or Turn on while switched off) and Remove from My trains.
struct MyTrainSheet: Hashable {
    enum Line: Hashable, CaseIterable {
        /// "Lock Screen countdown from 30 min before" (the Live Activity, TT-178).
        case lockScreen
        /// "A heads-up if it is late or cancelled".
        case headsUp
        /// "A buzz when it is time to board" (the card's update, TT-247).
        case buzz
    }

    /// "8:21 AM · Clarkson GO to Union".
    let subtitle: String
    let days: [MyTrainDay]
    /// Switched off on the My trains tab: the circles grey and still, the button "Turn on".
    let isOff: Bool
    /// The lines with the Lock Screen card on; the heads-up alone while it is off (`LockCardStore`).
    let lines: [Line]
    /// iOS notifications are off: `NotificationsOffCard` in the lines' place.
    let notificationsOff: Bool
}

/// The Trip details sheet for one trip and service date (TT-118). It loads the trip, its live status and its stops from
/// the repository, resolves the status with the timeline's rules (D12, D13) and never fills a missing value with a guess.
@Observable @MainActor
final class TripDetailsViewModel {
    let route: Route
    let key: TripKey
    /// The train has an alert that is switched on (TT-189): it counts for the departure card (TT-177). Read from the alert
    /// rules' one lookup once the trip is loaded, so a repeating alert counts on each of its days and a change shows at
    /// once; without them (previews, tests) the value passed in.
    var hasAlert: Bool {
        // The demo departure plays an alerted train (TT-177).
        if demoDeparture != nil { return true }
        guard let alerts, let trip = departure?.trip else { return fixedHasAlert }
        return alerts.isAlerted(trip, on: route)
    }
    /// On board (TT-172): "I'm on board" and ride mode. Nil where the sheet needs no ride (previews, most tests).
    let onBoard: OnBoard?
    private let fixedHasAlert: Bool
    /// The alert rules (TT-189): `hasAlert`, and the alerted train that leaves first shows the departure card from 30 min
    /// before it leaves (TT-177). Nil keeps `hasAlert` at the value passed in and shows no departure card.
    private let alerts: (any WatchedTripsProviding)?
    /// The sheet's own bell model on the app's alert rules (TT-192, D77): "Alert me" and the Live bar's bell turn the alert
    /// on and off through it, and its capsule (a refusal, a failed save, the day panel) shows inside the sheet. Nil keeps the
    /// bar at `hasAlert` and its taps do nothing (previews, most tests).
    let bells: AlertBellModel?
    /// Settings › Lock Screen card (TT-264, D136): with it off the My train sheet leaves out the countdown and the buzz,
    /// which both come from the card. Nil reads on (previews, most tests).
    private let lockCard: LockCardStore?
    /// Remove from My trains (TT-254, D129; TT-274): RootView removes it where the sheet was opened (the My trains tab, or
    /// Schedule with "Removed from My trains · Undo") and closes the sheet. Nil in previews and most tests.
    @ObservationIgnored var onRemoveAlert: (@MainActor (AlertRule) -> Void)?
    /// Pick a new train on a Time changed card: RootView closes the sheet and starts Schedule's pick (TT-193).
    @ObservationIgnored var onPickNewTrain: (@MainActor (AlertRule) -> Void)?
    /// The alert the card shows, held once found (or passed by the Alerts tab, whose changed card has no train to look
    /// up): a day cleared that leaves this train's weekday out keeps the card in its place.
    private var heldAlertID: AlertRule.ID?

    /// Nil until loaded, or when the trip is not on the route that day.
    private(set) var departure: Departure?
    private(set) var stops: [TripStop] = []
    private(set) var freshness: Freshness?
    /// Today's live feed posts platforms for the route's origin (D55): a pending platform may still be posted.
    private(set) var hasPlatformSource = false
    /// The clock at the last load or tick.
    private(set) var now: Date

    private let repository: any ScheduleRepository
    private let clock: any AppClock
    private let maps: any MapsOpening
    /// The maps apps on the iPhone (TT-276, D144), read on each Directions tap.
    private let installedMaps: any InstalledMapsReading
    /// Keeps the maps app chosen in the dialog (`AppSettings.mapsApp`); nil keeps nothing (previews, most tests).
    private let settings: AppSettings?
    /// The maps apps "Open directions in" asks between, while it shows (TT-276, D144); nil when nothing asks.
    private(set) var mapsQuestion: [MapsApp]?
    /// The next usable train today, which alone shows the countdown (as its card does).
    private(set) var nextDepartureId: TripKey?
    /// The route's trips from the last load, resolved again at the current clock before each reload.
    @ObservationIgnored private var trips: [Trip] = []
    @ObservationIgnored private var live = LiveSnapshot.empty
    /// The route's trains resolved at the last load or tick: the departure card shows only on the alerted one that leaves
    /// first (TT-177).
    @ObservationIgnored private var departures: [Departure] = []
    /// The sheet follows a ride: it opened on this trip's running ride, or "I'm on board" started one here. Only then
    /// does a ride that ended at your stop stay on screen as Ride complete.
    private var followsRide: Bool
    /// "I'm on board"'s Rail joint, End ride's Tap, and this train turning late (Warning) or boarding (Rail joint) while
    /// the sheet is open (TT-215, D100): an open sheet watches its train.
    private let haptics: any HapticPlaying
    @ObservationIgnored private var watchedFeels = WatchedTrainFeels()
    /// Counts `boarding_shown` once per train per day, with Schedule (TT-233, D114). Previews and most tests count nothing.
    private let boardingShown: BoardingShown

    init(
        route: Route, key: TripKey, repository: any ScheduleRepository, clock: any AppClock, hasAlert: Bool = false,
        onBoard: OnBoard? = nil, alerts: (any WatchedTripsProviding)? = nil, bells: AlertBellModel? = nil,
        boardingShown: BoardingShown = BoardingShown(defaults: nil),
        maps: any MapsOpening = SystemMapsOpener(), installedMaps: any InstalledMapsReading = SystemInstalledMaps(),
        settings: AppSettings? = nil, haptics: any HapticPlaying = TTHaptics.shared,
        ridesInPlace: Bool = false, alertID: AlertRule.ID? = nil, lockCard: LockCardStore? = nil
    ) {
        self.haptics = haptics
        self.route = route
        self.key = key
        self.repository = repository
        self.clock = clock
        fixedHasAlert = hasAlert
        self.onBoard = onBoard
        self.alerts = alerts
        self.bells = bells
        self.boardingShown = boardingShown
        followsRide = onBoard?.isRunning(key) ?? false
        self.ridesInPlace = ridesInPlace
        self.maps = maps
        self.installedMaps = installedMaps
        self.settings = settings
        heldAlertID = alertID
        self.lockCard = lockCard
        now = clock.now
    }

    var isToday: Bool { key.serviceDay == ServiceDay(containing: now) }

    /// The train has left its station as far as live data says: the sheet says "Departed". It moved off or the feed dropped
    /// the station (TT-233, D114, `BoardingRule`), or its live departure time has passed with no position to go by; a train
    /// standing at its platform past its time has not left. Without live data the clock alone never claims it.
    var hasDeparted: Bool {
        guard let departure, let source = BoardingRule.phase(of: departure, now: now).source else { return false }
        return source != .clock || departure.expectedDeparture != nil
    }

    /// The stop list shows live times only while the trip's status rests on fresh live data and every stop the train
    /// calls at has an estimate; otherwise every stop shows its scheduled time.
    var hasLiveStops: Bool {
        guard departure?.expectedDeparture != nil, !stops.isEmpty else { return false }
        return stops.allSatisfy { $0.isSkipped || $0.expected != nil }
    }

    /// "Add to My trains" is offered while the train runs and has not left (`BoardingRule`, TT-233: one still standing at
    /// its platform past its time has not; a past day's train has left).
    var offersMyTrains: Bool {
        guard let departure, departure.isUsable else { return false }
        return !departure.hasLeft(at: now)
    }

    /// The departure station while directions to it help (TT-188, D64): the train has not left it yet (`BoardingRule`,
    /// TT-233: where it stands when the train feed places it, else its live time, else the scheduled one; a past day's train
    /// has left), it calls there (not cancelled, no skipped stop), and the feed gives the station a place. Riding (TT-172)
    /// replaces the journey card with the ride card, which takes the link with it.
    var directionsStation: Station? {
        guard let departure, departure.isUsable, !departure.hasLeft(at: now),
              let station = stops.first?.station, station.place != nil
        else { return nil }
        return station
    }

    // MARK: Share my train (TT-291, D160)

    /// The train the header's share button sends, nil where there is no button. On the ride screen, until the train reaches
    /// your stop (not while the wrong train warning stands): "I’m on the 5:13 PM train." with your stop's expected time. On
    /// the page, a train today or later that runs and has not left (`BoardingRule`; a past day's train has left): "I’m
    /// taking the 5:13 PM from Clarkson." with the expected arrival.
    func sharedTrain() -> SharedTrain? {
        if isRiding {
            guard let onBoard, let engine = onBoard.engine, let ride = engine.ride, ride.tripKey == key,
                  let plan = engine.plan, let state = engine.state, state.phase != .atYourStop, state.phase != .ended,
                  onBoard.wrongTrainWarning?.ride != ride,
                  let times = RideTimes(plan: plan, state: state), let first = plan.stops.first, let last = plan.stops.last
            else { return nil }
            return SharedTrain(
                key: key, from: first.station, to: last.station, departure: first.departure, arrival: times.time(at: times.last),
                isRiding: true
            )
        }
        guard let departure, departure.isUsable, !departure.hasLeft(at: now) else { return nil }
        return SharedTrain(
            key: key, from: route.from, to: route.to, departure: departure.trip.scheduledDeparture,
            arrival: departure.expectedArrival ?? departure.trip.scheduledArrival, isRiding: false
        )
    }

    /// The share button's tap, as iOS's share sheet opens (the button plays its Tap).
    func shareOpened(_ train: SharedTrain) {
        Analytics.track(.trainShareOpened(surface: train.isRiding ? .ride : .trip, riding: onBoard?.activeRide != nil))
    }

    /// The share sheet closed: `train_shared` when it says the train was sent.
    func shareFinished(_ train: SharedTrain, completed: Bool) {
        guard completed else { return }
        Analytics.track(.trainShared(surface: train.isRiding ? .ride : .trip))
    }

    /// The Directions button (TT-276, D144): directions to the departure station in the only maps app on the iPhone, or in
    /// the one the rider chose while it is still there; otherwise "Open directions in" asks (`mapsQuestion`).
    func openDirections() {
        guard directionsStation != nil else { return }
        let apps = installedMaps.apps
        if let app = MapsApp.opening(installed: apps, kept: settings?.mapsApp) {
            openDirections(in: app, asked: false)
        } else {
            mapsQuestion = apps
        }
    }

    /// An app picked in "Open directions in": kept for next time, a Tick, then its directions.
    func chooseMaps(_ app: MapsApp) {
        mapsQuestion = nil
        settings?.mapsApp = app
        haptics.play(.mapsChosen)
        Analytics.track(.mapsAppChosen(app, source: .directions))
        openDirections(in: app, asked: true)
    }

    /// Cancel, or the dialog dismissed: nothing kept, nothing opened.
    func dismissMapsQuestion() {
        mapsQuestion = nil
    }

    private func openDirections(in app: MapsApp, asked: Bool) {
        guard let station = directionsStation, let place = station.place else { return }
        Analytics.track(.directionsOpened(app: app, asked: asked))
        maps.openDirections(to: station.name, at: place, in: app)
    }

    func details(_ formatter: some TimeFormatting) -> TripDetails? {
        guard let departure else { return nil }
        let trip = departure.trip
        let isLive = hasLiveStops
        let isTrainCancelled: Bool = if case .cancelled = departure.status { true } else { false }
        // A late departure carries both times: each shows its expected value in delay-ink, the scheduled one struck.
        let isDelayed = departure.expectedDeparture.map { $0.timeIntervalSince(trip.scheduledDeparture) >= 60 } ?? false
        let departureTime = Self.time(departure.expectedDeparture, scheduled: trip.scheduledDeparture, formatter)
        let arrivalTime = Self.time(departure.expectedArrival, scheduled: trip.scheduledArrival, formatter)
        let arrival = departure.expectedArrival ?? trip.scheduledArrival
        let last = stops.count - 1
        var rows: [TripDetails.Stop] = stops.enumerated().map { index, stop in
            let time: TripDetails.Time = if index == 0 {
                departureTime
            } else if index == last {
                arrivalTime
            } else {
                Self.time(isLive ? stop.expected : nil, scheduled: stop.scheduled, formatter)
            }
            return TripDetails.Stop(
                id: stop.id, name: stop.station.name, time: time, isEnd: index == 0 || index == last, isSkipped: stop.isSkipped,
                lacksStepFree: stop.station.isStepFree == false && !stop.isSkipped && !isTrainCancelled
            )
        }
        if rows.count < 2 {
            // The stops did not load: the route's two stations, as the journey card showed them.
            rows = [
                TripDetails.Stop(id: route.from.id, name: route.from.name, time: departureTime, isEnd: true, isSkipped: false),
                TripDetails.Stop(id: route.to.id, name: route.to.name, time: arrivalTime, isEnd: true, isSkipped: false)
            ]
        }
        let isExpress = trip.tags.contains(.express)
        return TripDetails(
            title: String(format: String(localized: "trip.title"), formatter.time(trip.scheduledDeparture)),
            origin: rows.first?.name ?? route.from.name,
            destination: rows.last?.name ?? route.to.name,
            departure: isDelayed ? departureTime : TripDetails.Time(value: departureTime.value),
            arrival: arrivalTime,
            isExpress: isExpress && !isTrainCancelled,
            bikes: isTrainCancelled ? nil : trip.bikes,
            rideLine: formatter.tripLength(from: departure.departureTime, to: arrival),
            isCancelled: !departure.isUsable,
            isTrainCancelled: isTrainCancelled,
            hasDeparted: departure.isUsable && departure.hasLeft(at: now),
            stops: rows,
            skips: isTrainCancelled ? [] : skips(of: rows),
            showsDirections: directionsStation != nil
        )
    }

    /// The stretches between two stops where the train passes stations of its line (`GONetwork.stationsBetween`, as the
    /// ride's `RidePlan.skipped` reads them before its track sorts out another branch's stations).
    private func skips(of stops: [TripDetails.Stop]) -> [TripDetails.Skip] {
        guard let line = route.line?.id,
              let between = GONetwork.stationsBetween(stops.map(\.id), onLine: line) else { return [] }
        return between.enumerated().compactMap { index, stations in
            // Lakeshore West forks past Aldershot: no train passes Hamilton GO Centre without ending there, and its own
            // trains never pass West Harbour (the ride sorts these out by its track; this page has none).
            let ends = [stops[index].id, stops[index + 1].id]
            let passed = stations.filter { $0.id != Self.hamiltonCentre && !($0.id == "WR" && ends.contains(Self.hamiltonCentre)) }
            return passed.isEmpty ? nil : TripDetails.Skip(after: index, words: TripDetails.skipWords(passed.count))
        }
    }

    private static let hamiltonCentre = "HA"

    // MARK: My trains (TT-274, D142)

    /// The bell's face: the bell model's, which reads the train's one alert (D70) and knows the hold while iOS asks and the
    /// wait while saving (D72). The demo departure's train is in My trains.
    var bell: BellFace {
        if demoDeparture != nil { return .on }
        guard let bells, let trip = departure?.trip else { return fixedHasAlert ? .on : .off }
        return bells.bell(for: trip, on: route)
    }

    /// Each refusal shakes the bell (D72).
    var bellShakes: Int {
        guard let bells, let trip = departure?.trip else { return 0 }
        return bells.shakes(for: trip)
    }

    /// The control at the foot of the sheet: Add while the train is not in My trains and can still be caught, "In My
    /// trains" (with its days, or Off) once it is. Nil once a train that is not in My trains has left or is cancelled, for
    /// a Time changed alert (its card has the rest), and before the trip is in.
    func myTrainControl(_ formatter: some TimeFormatting) -> MyTrainControl? {
        guard departure != nil, !alertChanged else { return nil }
        if demoDeparture != nil {
            return MyTrainControl(
                state: .saved, face: .on, days: [], dayWord: String(localized: "alerts.when.today")
            )
        }
        guard let rule = alertRule, !savesFirstAlert else {
            if bells == nil, fixedHasAlert {
                return MyTrainControl(state: .saved, face: .on, days: [], dayWord: String(localized: "alerts.when.today"))
            }
            return offersMyTrains ? MyTrainControl(state: .add, face: bell, days: [], dayWord: nil) : nil
        }
        let isOn = bells?.isSwitchedOn(rule) ?? true
        let days = shownDays(of: rule)
        return MyTrainControl(
            state: isOn ? .saved : .off,
            face: isOn ? bell : .off,
            days: days.isEmpty ? [] : Self.week(lit: days),
            dayWord: days.isEmpty ? AlertsViewModel.dayWord(ownDay(of: rule), today: today, isOneDay: true) : nil
        )
    }

    /// The sheet's days: a repeating alert's (the change on its way first), none for a one-day alert.
    private func shownDays(of rule: AlertRule) -> [Int] {
        bells?.pendingDays(for: rule.id) ?? (rule.kind == .repeating ? rule.weekdays : [])
    }

    /// The day a one-day alert is for.
    private func ownDay(of rule: AlertRule) -> ServiceDay { (rule.trip ?? key).serviceDay }

    private var today: ServiceDay { ServiceDay(containing: now) }

    private static func week(lit: [Int]) -> [MyTrainDay] {
        AlertDays.week.map { day in
            MyTrainDay(id: day, letter: AlertDays.letter(day), name: AlertDays.fullName(day), isOn: lit.contains(day))
        }
    }

    /// The My train sheet is up (board 4 after Add, board 5 from "In My trains").
    var isMyTrainSheetOpen = false

    /// The empty bell or "Add to My trains": the train is saved for its day at once through the sheet's own bell model, with
    /// its permission rule (`mayAlert`: iOS asks on the first ever; a refusal shows the capsule and saves nothing), and
    /// once the save is kept the My train sheet opens, every time (Grigor, 2026-12-10), so the rider picks the days there.
    /// The demo departure's train is made up: its control sets nothing.
    func addToMyTrains(form: MyTrainForm) async {
        guard demoDeparture == nil, let bells, let trip = departure?.trip, alertRule == nil, offersMyTrains else { return }
        await bells.tap(trip, on: route)
        guard let rule = bells.rules.alert(for: trip, on: route), !rule.paused else { return }
        heldAlertID = rule.id
        openMyTrain(source: .add, form: form)
    }

    /// The green bell or "In My trains": the My train sheet.
    func openMyTrain(form: MyTrainForm) {
        guard demoDeparture == nil, alertRule != nil else { return }
        openMyTrain(source: .saved, form: form)
    }

    private func openMyTrain(source: MyTrainSheetSource, form: MyTrainForm) {
        guard !isMyTrainSheetOpen else { return }
        isMyTrainSheetOpen = true
        let repeats = alertRule.map { !shownDays(of: $0).isEmpty } ?? false
        Analytics.track(.myTrainSheetOpened(source: source, form: form, repeats: repeats))
    }

    /// The sheet's content; nil when the train has no alert (the sheet then closes).
    func myTrainSheet(_ formatter: some TimeFormatting) -> MyTrainSheet? {
        guard let rule = alertRule, !alertChanged else { return nil }
        let isOn = bells?.isSwitchedOn(rule) ?? true
        let days = shownDays(of: rule)
        let lit = days.isEmpty ? [ownDay(of: rule).isoWeekday] : days
        let time = departure.map { formatter.time($0.trip.scheduledDeparture) } ?? formatter.time(rule.scheduledDeparture)
        let lockCardOff = lockCard?.isOff ?? false
        return MyTrainSheet(
            subtitle: String(
                format: String(localized: "trip.my_train.subtitle"), time, route.from.name, StationNames.short(route.to.name)
            ),
            days: Self.week(lit: lit),
            isOff: !isOn,
            lines: lockCardOff ? [.headsUp] : MyTrainSheet.Line.allCases,
            notificationsOff: bells?.rules.permission == .off
        )
    }

    /// A day circle in the sheet (Tick, `alert_saved`): lit or cleared at once and saved, the last lit day staying lit; on a
    /// one-day train any other day makes it repeat and keeps its own day (`AlertDays.toggled`), its own day alone changes
    /// nothing. The circles take no tap while the train is switched off.
    func tapMyTrainDay(_ day: Int) {
        guard let bells, let rule = alertRule, !alertChanged, bells.isSwitchedOn(rule), let trip = alertTrip else { return }
        if shownDays(of: rule).isEmpty, day == ownDay(of: rule).isoWeekday { return }
        heldAlertID = rule.id
        bells.tapDay(day, for: rule.id, trip: trip, route: route)
    }

    /// "Turn on" in the sheet of a train switched off on the My trains tab (Rail joint once it lands). With notifications off
    /// it nudges, as the crossed bell does (D72).
    func turnMyTrainOn() async {
        guard let bells, let rule = alertRule, let trip = alertTrip else { return }
        heldAlertID = rule.id
        await bells.setSwitch(true, for: rule.id, trip: trip, route: route, feel: .railJoint)
    }

    /// The stops card's fold row (Tick, `trip_stops_toggled`); the view keeps whether it is open.
    func stopsToggled(open: Bool, stops: Int) {
        haptics.play(.day)
        Analytics.track(.tripStopsToggled(open: open, stops: stops))
    }

    /// Done, or the sheet swiped down: the days are already saved.
    func closeMyTrain() {
        isMyTrainSheetOpen = false
    }

    /// The first save of an alert from Add is on its way (iOS asking, or the bell waiting): the control stays Add, so a
    /// save the server cannot take never shows "In My trains" that goes again.
    private var savesFirstAlert: Bool {
        guard heldAlertID == nil, let bells, let trip = departure?.trip else { return false }
        let face = bells.bell(for: trip, on: route)
        return face == .waiting || face == .asking
    }

    // MARK: Time changed (TT-254, D129)

    /// The train's alert: the one held, else the alert that covers this train on its day (D70), switched on or off. Nil
    /// without the alert rules (previews, most tests) and for the demo departure's made-up train.
    var alertRule: AlertRule? {
        guard demoDeparture == nil, let rules = bells?.rules else { return nil }
        if let heldAlertID, let held = rules.rules.first(where: { $0.id == heldAlertID }) { return held }
        guard let trip = departure?.trip else { return nil }
        return rules.alert(for: trip, on: route)
    }

    /// The usual train of the alert changed (the server's Time changed): the card alone, with Pick a new train.
    var alertChanged: Bool {
        guard let rule = alertRule, let rules = bells?.rules else { return false }
        return rules.state(of: rule) == .reviewNeeded
    }

    /// The Time changed card, the sheet's only content; nil for any other train.
    func changedCard(_ formatter: some TimeFormatting) -> TripAlertCard? {
        guard let rule = alertRule, alertChanged else { return nil }
        return TripAlertCard(
            ruleID: rule.id,
            changedLine: String(format: String(localized: "trip.alert.changed"), formatter.time(rule.scheduledDeparture))
        )
    }

    /// Remove from My trains (the sheet's, and the Time changed card's): the sheets close and the alert goes where Trip
    /// details was opened from, with Undo there (`onRemoveAlert`).
    func removeAlert() {
        guard let rule = alertRule else { return }
        isMyTrainSheetOpen = false
        onRemoveAlert?(rule)
    }

    /// Pick a new train on a Time changed card: the sheet closes and Schedule asks for the new train's bell (TT-193).
    func pickNewTrain() {
        guard let rule = alertRule, alertChanged else { return }
        onPickNewTrain?(rule)
    }

    /// The train the card's changes are saved for: the sheet's train, else (no train in the timetable that day) the
    /// alert's own as it was saved.
    private var alertTrip: Trip? {
        if let trip = departure?.trip { return trip }
        guard let rule = alertRule, rule.trip != nil else { return nil }
        return AlertsViewModel.departure(of: rule).trip
    }

    /// The hero counts the minutes whenever the train's Alerts card does (TT-254): an alert on it and 60 min or less to go
    /// today (`AlertsViewModel.countdownLead`).
    private var alertCounts: Bool {
        guard isToday, alertRule != nil, !alertChanged, let departure else { return false }
        return departure.departureTime.timeIntervalSince(now) <= AlertsViewModel.countdownLead
    }

    /// The capsule the sheet shows: a refusal or a failed save (TT-254: the alert card says the rest).
    var capsule: AlertBellModel.Capsule? {
        guard let capsule = bells?.capsule, capsule.showsInTripDetails else { return nil }
        return capsule
    }

    /// The expected time when the feed has one, in delay-ink with the scheduled time struck under it while it runs a minute
    /// or more late (the strike is left out when both read the same minute); the scheduled time alone otherwise. Never a
    /// guess.
    private static func time(_ expected: Date?, scheduled: Date, _ formatter: some TimeFormatting) -> TripDetails.Time {
        guard let expected else { return TripDetails.Time(value: formatter.time(scheduled)) }
        let value = formatter.time(expected)
        let struck = formatter.time(scheduled)
        let isLate = expected.timeIntervalSince(scheduled) >= 60 && struck != value
        return TripDetails.Time(value: value, scheduled: isLate ? struck : nil, isLate: isLate)
    }

    // MARK: On board (TT-172)

    /// "I'm on board" shows from this long before the train leaves your station.
    static let boardingLead: TimeInterval = 20 * 60

    /// The button's window: from 20 min before the train leaves your station until it reaches your stop.
    static func isInBoardingWindow(departure: Date, arrival: Date, now: Date) -> Bool {
        now >= departure.addingTimeInterval(-boardingLead) && now < arrival
    }

    /// The sheet shows the ride: this trip's ride runs, or the ride it followed ended at your stop (Ride complete until
    /// the sheet closes). Opened again later, the sheet shows the trip.
    var isRiding: Bool {
        guard let onBoard else { return false }
        return onBoard.isRunning(key) || (followsRide && onBoard.endedAtYourStop(key))
    }

    /// The sheet followed this trip's ride, which Not on it on the card or the undo by itself ended (TT-243, D120): `RootView`
    /// closes it.
    var rideWasUndone: Bool {
        followsRide && onBoard?.endedUndone(key) == true
    }

    /// "I'm on board": a ride can start, and this train runs today, is not cancelled and is in its window. In the demo
    /// departure, while its window lasts (it hands over into the demo ride).
    var showsOnBoardButton: Bool {
        guard let onBoard, !isRiding else { return false }
        if demoDeparture != nil { return liveDeparture != nil }
        guard onBoard.canStart, isToday, let departure, departure.isUsable else { return false }
        return Self.isInBoardingWindow(
            departure: departure.departureTime, arrival: departure.expectedArrival ?? departure.trip.scheduledArrival, now: now
        )
    }

    /// The first "I'm on board" shows the app's sheet, then the iOS prompt. The demo asks for nothing.
    var needsLocationIntro: Bool { demoDeparture == nil && (onBoard?.asksForLocation ?? false) }

    func rideDetails(_ formatter: some TimeFormatting) -> RideDetails? {
        guard isRiding else { return nil }
        return onBoard?.details(for: key, formatter: formatter)
    }

    /// "I'm on board" (or Continue on the permission sheet): the ride starts, and location is asked here. `source`:
    /// `departure` for Yes on the departure question (TT-231), which opens this sheet and starts the ride.
    @discardableResult
    func startRide(source: RideStartSource = .onBoard) async -> Bool {
        guard let onBoard else { return false }
        // Rail joint at the tap; when iOS will ask for location first, once the ride has started.
        let asks = needsLocationIntro
        if !asks { haptics.play(.onBoard) }
        // Set before the ride starts: the sheet shows the ride as soon as it runs, which can be before the start returns.
        ridesInPlace = liveDeparture != nil
        isStartingRide = true
        defer { isStartingRide = false }
        let started: Bool
        if demoDeparture != nil {
            started = await onBoard.handOffDemo(source: source)
        } else {
            started = await onBoard.start(Ride(trip: key, from: route.from.id, to: route.to.id), on: route, source: source)
        }
        if started { followsRide = true } else { ridesInPlace = false }
        if started, asks { haptics.play(.onBoard) }
        return started
    }

    /// "I'm on board" was tapped on the departure card (TT-177, D69), the ride started by itself (TT-242, D120: the sheet
    /// opened on it, or adopted it): the ride takes the card's place in the same update, drawn at rest. Its rows rise only
    /// when the sheet opens on a ride or starts one from the journey card.
    private(set) var ridesInPlace = false
    @ObservationIgnored private var isStartingRide = false

    /// This train's ride started by itself while the sheet is open (TT-242, D120; the view calls it when `isRiding` turns
    /// true): the sheet follows it as if "I’m on board" had been tapped here, drawn at rest, with no haptic. A ride this
    /// sheet starts itself is left to `startRide(source:)`.
    func adoptRide() {
        guard isRiding, !isStartingRide, !followsRide else { return }
        followsRide = true
        ridesInPlace = true
    }

    // MARK: Before departure (TT-177)

    /// Demo trains › Departure plays this trip: the sheet reads the demo's train, stops and clock.
    var demoDeparture: DemoDeparture.Session? {
        guard let session = onBoard?.departureDemo, session.key == key else { return nil }
        return session
    }

    /// This train's window before departure: it is the alerted train in its window that leaves first (the demo's train
    /// while it plays). Nil otherwise, and while riding.
    var liveDeparture: LiveDeparture? {
        if demoDeparture != nil { return departure.flatMap { LiveDeparture($0, now: now) } }
        guard let alerts else { return nil }
        let route = route
        let live = LiveDeparture.earliest(in: departures, now: now) { alerts.isAlerted($0.trip, on: route) }
        return live?.key == key ? live : nil
    }

    /// The top card (TT-205, D93) for every train since TT-274 (D142), while no ride shows. It counts down on the next
    /// train, the alerted one in its window (TT-177) and while "I’m on board" shows; any other train says "Departs at" and
    /// its expected time. Boarding while the train stands at its platform, also past its time (TT-233, D114); "Departed"
    /// once it has left (`BoardingRule`); "Cancelled" with the next train today that still runs.
    func departureHero(_ formatter: some TimeFormatting) -> DepartureHero? {
        guard !isRiding, let departure else { return nil }
        let next = departure.isUsable || !isToday ? nil : departures.first {
            $0.isUsable && $0.departureTime > departure.departureTime && !$0.hasLeft(at: now)
        }
        return DepartureHero(
            departure, now: now, showsCountdown: showsCountdown,
            pillPulses: hasPlatformSource && (freshness?.isLive ?? false), isToday: isToday,
            atLine: Self.atLine(key.serviceDay, today: ServiceDay(containing: now)),
            nextTrain: next.map { formatter.time($0.departureTime) }, formatter: formatter
        )
    }

    /// The hero's line over a clock time on another day (TT-254): "Departs tomorrow at", "Departs Monday at", or beyond a
    /// week "Departs Fri 13 at"; nil today ("Departs at").
    static func atLine(_ day: ServiceDay, today: ServiceDay) -> String? {
        guard day > today else { return nil }
        if day == today.adding(days: 1) { return String(localized: "depart.atLine.tomorrow") }
        let name = today.days(to: day) > AlertsViewModel.weekdayReach
            ? String(format: String(localized: "alerts.when.date"), day.weekdayShort, day.day)
            : day.weekdayName
        return String(format: String(localized: "depart.atLine.day"), name)
    }

    /// The hero counts down: the next usable train today, the alerted train in its window, or "I’m on board" shows.
    var showsCountdown: Bool {
        departure?.id == nextDepartureId || liveDeparture != nil || showsOnBoardButton || alertCounts
    }

    /// The sheet follows the clock each second: riding, or before departure (the hero's countdown, also while the next
    /// train stands at its platform past its time, TT-233).
    var followsClock: Bool {
        isRiding || liveDeparture != nil || demoDeparture != nil || showsOnBoardButton
            || (departure.map { ($0.id == nextDepartureId || alertCounts) && !$0.hasLeft(at: now) } ?? false)
    }

    /// Each second while `followsClock`: the countdown, Boarding now and Departed follow the clock between loads (a
    /// position that grows older than 2 min says nothing more, `BoardingRule`).
    func tick() {
        resolve()
    }

    /// End ride, or Done at your stop: Tap either way, also Done after the ride ended by itself (TT-279, D147).
    func endRide() {
        haptics.play(onBoard?.isRunning(key) == true ? .undo : .press)
        onBoard?.end()
    }

    /// Not on it (TT-243, D120): Tap at once, then the ride that started by itself ends and its train is left alone today.
    func notOnIt() {
        guard onBoard?.isRunning(key) == true else { return }
        haptics.play(.undo)
        onBoard?.notOnIt()
    }

    /// "I’m fine" on the wrong train warning (TT-250, D127): Tap, the warning goes and the ride carries on.
    func wrongTrainFine() {
        guard onBoard?.wrongTrainWarning != nil else { return }
        haptics.play(.undo)
        onBoard?.wrongTrain?.fine(surface: .ride)
    }

    /// "Trains from …" on the wrong train warning: Tap, the ride ends, the sheet closes and Schedule shows the way back.
    func wrongTrainTrains() {
        guard onBoard?.wrongTrainWarning != nil else { return }
        haptics.play(.undo)
        onBoard?.wrongTrain?.trains(surface: .ride)
    }

    /// Loads, then reloads on the timetable's foreground refresh interval while the sheet is open, so the sheet moves
    /// with the schedule and never holds it up.
    func run() async {
        while !Task.isCancelled {
            // Live data left on screen ages first, so it never shows as live while the next fetch runs (D13).
            if freshness != nil { resolve() }
            await load()
            try? await Task.sleep(for: .seconds(TTTimeline.foregroundRefreshSeconds))
        }
    }

    func load() async {
        // The demo departure's train is not in the timetable: the demo gives it all.
        guard demoDeparture == nil else {
            resolve()
            return
        }
        let day = key.serviceDay
        let isToday = day == ServiceDay(containing: clock.now)
        let trips = (try? await repository.trips(for: route, on: day)) ?? []
        let live = isToday ? (try? await repository.liveStatus(for: route, on: day)) ?? .empty : .empty
        stops = (try? await repository.stops(for: key, on: route)) ?? []
        self.trips = trips
        self.live = live
        resolve()
    }

    /// The trip's status from the last load at the current clock, and which train is next (the rule of the timeline's cards).
    private func resolve() {
        if let demo = demoDeparture {
            let current = demo.now
            let live = demo.live(at: current)
            now = current
            departure = demo.departure(at: current)
            departures = departure.map { [$0] } ?? []
            stops = demo.stops(at: current)
            freshness = Freshness(live, now: current)
            hasPlatformSource = live.hasPlatformSource
            nextDepartureId = key
            playWatchedFeels()
            return
        }
        let current = clock.now
        let isToday = key.serviceDay == ServiceDay(containing: current)
        let freshness = isToday ? Freshness(live, now: current) : .scheduledOnly
        now = current
        let departures = Departure.resolve(trips, live: isToday ? live : .empty, freshness: freshness, isToday: isToday)
        departure = departures.first { $0.id == key }
        // The next train is the first that has not left (`BoardingRule`, TT-233): one standing at its platform past its
        // time is still the next one.
        nextDepartureId = isToday ? departures.first { $0.isUsable && !$0.hasLeft(at: current) }?.id : nil
        self.freshness = freshness
        self.departures = departures
        hasPlatformSource = isToday && live.hasPlatformSource
        holdAlert()
        playWatchedFeels()
        countBoardingShown()
    }

    /// Holds the alert the card shows once the trip is in, so editing its days never takes the card away. Not during the
    /// first save from Add (`addToMyTrains(form:)` holds it once that lands).
    private func holdAlert() {
        guard heldAlertID == nil, !savesFirstAlert, let bells, let trip = departure?.trip,
              let rule = bells.rules.alert(for: trip, on: route) else { return }
        heldAlertID = rule.id
    }

    /// This train turning late or cancelled plays Warning, reaching Boarding now Rail joint, once each, not while riding.
    private func playWatchedFeels() {
        guard !isRiding, let departure else { return }
        if let moment = watchedFeels.moment(for: [departure], now: now, isWatched: { _ in true }) { haptics.play(moment) }
    }

    /// The hero shows this train Boarding at its platform (the rule's, never the clock's last 2 min): `boarding_shown`,
    /// which `BoardingShown` sends once per train per day (TT-233, D114). Not while the ride shows in the hero's place;
    /// the demo departure's train is made up and has no position.
    private func countBoardingShown() {
        guard !isRiding, let departure, departure.isBoarding(at: now) else { return }
        boardingShown.shown(departure, surface: .trip, now: now)
    }
}
