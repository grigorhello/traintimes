import Foundation

/// Settings › Testing › Demo trains › Ride (TT-172, D63): the 5:13 PM Lakeshore West train from Union to Clarkson, so the
/// ride's moments (riding, at a station, your stop next, arriving, at your stop) can be checked on the simulator with no
/// train. The ride starts at once (TT-243, D120: the question before it went with train detection) from 5:32 PM, six
/// times as fast, on a ride engine of its own with a clock of its own and a location track that keeps to the timetable; it
/// keeps nothing on device and leaves the app's engine alone.
enum DemoRide {
    static let tripId = "DEMO-LW-1713"
    static let line = Line(id: "LW", name: "Lakeshore West", colorHex: nil)
    /// The demo clock starts here, seconds into the service day as GTFS counts them (5:32 PM).
    static let startSeconds = 17 * 3600 + 32 * 60
    /// The demo clock runs this many times as fast as the real one: the 11 minutes take under 2.
    static let speed = 6.0
    /// How long the train stands at each station between the two ends.
    static let dwell: TimeInterval = 40
    /// Settings › Testing › Express (TT-232, D111): the demo ride is the same train as an express, Union to Clarkson without
    /// stopping, 5:13 to 5:39 PM. Stored on device like Demo trains.
    static let expressKey = "settings.demoExpress"
    static var playsExpress: Bool { UserDefaults.standard.bool(forKey: expressKey) }
    /// The express reaches Clarkson at 5:39 PM, in minutes after 5:00 PM.
    static let expressArrivalMinute = 39
    /// Settings › Testing › Demo trains › Ride › Arrives late (TT-289, D155): the demo train runs this far behind its
    /// timetable, so it reaches Clarkson 18 min late by the ride's own measure (the phone's fix places it at the stop a few
    /// seconds before it stops). Stored in Demo weather's string form, so `-settings.demoLate on` works as a launch argument.
    static let lateKey = "settings.demoLate"
    static var playsLate: Bool { UserDefaults.standard.string(forKey: lateKey) == "on" }
    static let lateBy: TimeInterval = 18 * 60 + 45

    // Settings › Testing › Wrong train (TT-250, D127): the demo ride from Union at 5:13 PM, and about 10 s in the warning
    // that the train does not stop at Clarkson, its next stop Oakville at 5:35 PM, running out at 5:37 PM, before the ride
    // reaches Clarkson at 5:43 PM. About 4 min of warning at 6x.

    /// The ride starts here with Wrong train on: Union, as the train leaves.
    static let wrongTrainStartSeconds = 17 * 3600 + 13 * 60
    /// How long into the ride, in real time, the warning comes.
    static let wrongTrainDelay: Duration = .seconds(10)
    static let wrongTrainNextStop = Station(id: "OA", name: "Oakville GO")
    static let wrongTrainNextSeconds = 17 * 3600 + 35 * 60
    static let wrongTrainExpirySeconds = 17 * 3600 + 37 * 60

    /// 5:13 PM today, where the demo ride starts with Wrong train on.
    static func wrongTrainStart(realStart: Date = Date()) -> Date {
        ServiceDay(calendarDayContaining: realStart).gtfsTime(wrongTrainStartSeconds)
    }

    /// The demo's warning for its ride: `skipsStop` on the feed's word, from "I’m on board".
    static func wrongTrainWarning(for ride: Ride) -> WrongTrainWarning {
        let day = ride.tripKey.serviceDay
        return WrongTrainWarning(
            ride: ride, reason: .skipsStop, evidence: .feed, source: .onBoard,
            stopName: RideDetails.shortName(route.to.name), originId: ride.originId,
            nextStopId: wrongTrainNextStop.id, nextStopName: RideDetails.shortName(wrongTrainNextStop.name),
            nextStopTime: day.gtfsTime(wrongTrainNextSeconds), expires: day.gtfsTime(wrongTrainExpirySeconds),
            secondsAfter: 0, isDemo: true
        )
    }

    private struct Call {
        let station: Station
        let place: GeoPoint
        /// Arrival, in minutes after 5:00 PM.
        let minute: Int
    }

    private static let calls = [
        Call(station: Station(id: "UN", name: "Union Station GO"), place: GeoPoint(latitude: 43.645195, longitude: -79.380600), minute: 13),
        Call(station: Station(id: "EX", name: "Exhibition GO"), place: GeoPoint(latitude: 43.635549, longitude: -79.418927), minute: 19),
        Call(station: Station(id: "MI", name: "Mimico GO"), place: GeoPoint(latitude: 43.616411, longitude: -79.497762), minute: 25),
        Call(station: Station(id: "LO", name: "Long Branch GO"), place: GeoPoint(latitude: 43.591317, longitude: -79.546149), minute: 30),
        Call(station: Station(id: "PO", name: "Port Credit GO"), place: GeoPoint(latitude: 43.555999, longitude: -79.586881), minute: 36),
        Call(station: Station(id: "CL", name: "Clarkson GO"), place: GeoPoint(latitude: 43.513127, longitude: -79.633206), minute: 43),
    ]

    /// A bend between each pair of stations, so the track is not a straight line.
    private static let bends = [
        GeoPoint(latitude: 43.641500, longitude: -79.399000),
        GeoPoint(latitude: 43.627500, longitude: -79.458000),
        GeoPoint(latitude: 43.604500, longitude: -79.522500),
        GeoPoint(latitude: 43.574000, longitude: -79.567000),
        GeoPoint(latitude: 43.535000, longitude: -79.611000),
    ]

    /// Union to Clarkson on Lakeshore West: the sheet's header and the ride's two ends.
    static var route: Route {
        Route(from: calls[0].station, to: calls[calls.count - 1].station, line: line)
    }

    static func ride(on day: ServiceDay) -> Ride {
        Ride(trip: TripKey(serviceDay: day, tripId: tripId), from: route.from.id, to: route.to.id)
    }

    /// The six stops with their times on `day`, and the track through them. `express`: the two ends only, on the same
    /// track, with the four stations between passed without stopping (TT-232).
    static func plan(on day: ServiceDay, express: Bool = false) -> RidePlan {
        let last = calls.count - 1
        if express {
            let ends = [calls[0], calls[last]]
            let minutes = [calls[0].minute, expressArrivalMinute]
            let stops = zip(ends, minutes).map { call, minute -> RidePlan.Stop in
                let time = day.gtfsTime(17 * 3600 + minute * 60)
                let station = Station(id: call.station.id, name: call.station.name, place: call.place)
                return RidePlan.Stop(station: station, arrival: time, departure: time)
            }
            let shape = demoShape
            let track = RidePlan.Track(shape: shape, stopDistances: shape.distances(of: ends.map(\.place)))
            var places: [String: GeoPoint] = [:]
            for call in calls { places[call.station.id] = call.place }
            let skipped = RidePlan.skipped(stops: stops, track: track, lineId: line.id, places: places)
            return RidePlan(stops: stops, track: track, skipped: skipped, isExpress: true)
        }
        let stops = calls.enumerated().map { index, call -> RidePlan.Stop in
            let arrival = day.gtfsTime(17 * 3600 + call.minute * 60)
            let stands = index == 0 || index == last ? 0 : dwell
            // The stops carry their places, so the demo departure's Trip details shows the Directions link (TT-188, TT-177).
            let station = Station(id: call.station.id, name: call.station.name, place: call.place)
            return RidePlan.Stop(station: station, arrival: arrival, departure: arrival.addingTimeInterval(stands))
        }
        let shape = demoShape
        return RidePlan(stops: stops, track: RidePlan.Track(shape: shape, stopDistances: shape.distances(of: calls.map(\.place))))
    }

    /// The demo track: through the six stations, with a bend between each pair.
    private static var demoShape: TrackShape {
        var points: [GeoPoint] = []
        for (index, call) in calls.enumerated() {
            points.append(call.place)
            if index < bends.count { points.append(bends[index]) }
        }
        return TrackShape(points: points)
    }

    /// Where the demo train is at `time`, in metres along its track: standing at each station from its arrival to its
    /// departure, and at an even speed between them.
    static func along(at time: Date, plan: RidePlan) -> Double {
        plan.scheduledAlong(at: time)
    }

    /// The demo's engine on `day`, read against `clock`. `tickInterval` nil runs no timer and sends one fix, at the start
    /// (tests and snapshots). `express` rides the express plan (TT-232). `lateBy`: the train runs that far behind its
    /// timetable (Arrives late, TT-289): the phone follows the late train, the ride measures it against the timetable.
    @MainActor
    static func engine(
        on day: ServiceDay, clock: any AppClock, tickInterval: Duration? = .seconds(1), express: Bool = false,
        lateBy: TimeInterval = 0
    ) -> RideEngine {
        let ridePlan = plan(on: day, express: express)
        return RideEngine(
            data: DemoRideData(plan: ridePlan),
            location: DemoLocation(plan: ridePlan.shifted(by: lateBy), clock: clock, interval: tickInterval),
            clock: clock,
            defaults: nil,
            tickInterval: tickInterval
        )
    }

    /// The demo ride as Settings › Testing plays it: today, six times as fast, from `moment`, else from 5:32 PM. `late`
    /// (Arrives late, TT-289): from 5:32 PM's place on the track, `lateBy` later, so the ride lasts as long and reaches
    /// Clarkson 18 min late; never with a `moment` (Wrong train's ride from 5:13 PM).
    @MainActor
    static func session(
        startingAt realStart: Date = Date(), from moment: Date? = nil, express: Bool = DemoRide.playsExpress,
        late: Bool = DemoRide.playsLate
    ) -> (engine: RideEngine, ride: Ride) {
        let day = moment.map { ServiceDay(calendarDayContaining: $0) } ?? ServiceDay(calendarDayContaining: realStart)
        let behind = late && moment == nil ? lateBy : 0
        let start = (moment ?? day.gtfsTime(startSeconds)).addingTimeInterval(behind)
        let clock = DemoRideClock(start: start, realStart: realStart, speed: speed)
        return (engine(on: day, clock: clock, express: express, lateBy: behind), ride(on: day))
    }

    /// The demo departure's "I’m on board" (TT-177): the same train, ridden from the departure demo's time on, six times as
    /// fast.
    @MainActor
    static func session(
        continuing departure: DemoDeparture.Session, realStart: Date = Date(), express: Bool = DemoRide.playsExpress
    ) -> (engine: RideEngine, ride: Ride) {
        let clock = DemoRideClock(start: departure.now, realStart: realStart, speed: speed)
        return (engine(on: departure.day, clock: clock, express: express), ride(on: departure.day))
    }
}

extension RidePlan {
    /// The same stops and track, every time `interval` later: where a train that far behind its timetable is.
    func shifted(by interval: TimeInterval) -> RidePlan {
        guard interval != 0 else { return self }
        let moved = stops.map { stop in
            Stop(
                station: stop.station, arrival: stop.arrival.addingTimeInterval(interval),
                departure: stop.departure.addingTimeInterval(interval)
            )
        }
        return RidePlan(stops: moved, track: track, skipped: skipped, isExpress: isExpress)
    }
}

/// The demo train where GO's train feed would place it: on its timetable, by the demo clock.
struct DemoTrainPositions: TrainPositionProviding {
    let plan: RidePlan
    let clock: any AppClock

    func position(of trip: TripKey) async -> TrainPosition? {
        guard trip.tripId == DemoRide.tripId, let shape = plan.track?.shape else { return nil }
        let now = clock.now
        return TrainPosition(coordinate: shape.point(at: plan.scheduledAlong(at: now)), reportedAt: now)
    }
}

/// The demo ride's clock: 5:32 PM when the demo starts, running `speed` times as fast as the real clock from then.
struct DemoRideClock: AppClock {
    let start: Date
    let realStart: Date
    let speed: Double

    var now: Date {
        start.addingTimeInterval(max(0, Date().timeIntervalSince(realStart)) * speed)
    }
}

/// The schedule side of the demo ride: its one plan, on time.
struct DemoRideData: RideDataProviding {
    let plan: RidePlan

    func ridePlan(for ride: Ride) async throws -> RidePlan? {
        ride.tripId == DemoRide.tripId ? plan : nil
    }

    func rideStatus(for ride: Ride) async -> RideStatus { .none }
}

/// The demo ride's location: a fix on the track where the demo train is by its clock, at once and then each `interval`.
/// Allowed from the start, so the demo never shows the iOS prompt.
@MainActor
final class DemoLocation: LocationProviding {
    private let plan: RidePlan
    private let clock: any AppClock
    private let interval: Duration?
    private var updates: Task<Void, Never>?

    init(plan: RidePlan, clock: any AppClock, interval: Duration?) {
        self.plan = plan
        self.clock = clock
        self.interval = interval
    }

    var isAuthorized: Bool { true }
    var canAsk: Bool { false }
    var isPrecise: Bool { true }

    func requestWhenInUse() async -> Bool { true }

    func startUpdates(_ onFix: @escaping @MainActor @Sendable (LocationFix) -> Void) {
        stopUpdates()
        onFix(fix())
        guard let interval else { return }
        updates = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: interval)
                guard !Task.isCancelled, let fix = self?.fix() else { return }
                onFix(fix)
            }
        }
    }

    func stopUpdates() {
        updates?.cancel()
        updates = nil
    }

    private func fix() -> LocationFix {
        let point = plan.track?.shape.point(at: DemoRide.along(at: clock.now, plan: plan)) ?? GeoPoint(latitude: 0, longitude: 0)
        return LocationFix(coordinate: point, horizontalAccuracy: 5)
    }
}
