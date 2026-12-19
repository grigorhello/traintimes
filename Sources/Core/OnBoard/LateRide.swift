import Foundation
import Observation

/// A ride that reached your stop 15 min or more late (TT-289, D155): what the money back reminder needs. Kept on the phone
/// only, for the 30 days GO takes a claim, and never uploaded: the day, the train, the two stations and the scheduled and
/// real arrival.
struct LateRide: Codable, Equatable, Sendable {
    let tripId: String
    /// The GTFS service date, 20261215.
    let serviceDate: Int
    let originId: String
    let originName: String
    let destinationId: String
    let destinationName: String
    /// The line, once read from the station list; nil until then, or when it could not be read.
    var lineId: String?
    var lineName: String?
    /// The scheduled departure from your station.
    let departs: Date
    /// The scheduled arrival at your stop.
    let due: Date
    /// When the ride placed the train at your stop: the phone's fix, the train feed or the timetable corrected by them.
    let arrived: Date
    /// When the ride ended there and the app noted it.
    let notedAt: Date
    /// A demo ride with Settings › Testing › Arrives late: kept in memory only.
    let isDemo: Bool

    /// Whole minutes late at your stop, rounded down, so 14 min 59 s is 14 (GO's rule is 15 min or more).
    var minutesLate: Int { max(0, Int(arrived.timeIntervalSince(due) / 60)) }
    /// The day of the trip in Toronto, from its scheduled departure.
    var day: ServiceDay { ServiceDay(calendarDayContaining: departs) }
    /// The last day GO takes a claim: the 30th day after the ride.
    var claimBy: ServiceDay { day.adding(days: LateRideRule.claimDays) }
    var line: Line? { lineId.map { Line(id: $0, name: lineName ?? $0, colorHex: nil) } }
    var ride: Ride {
        Ride(trip: TripKey(serviceDay: ServiceDay(dateKey: serviceDate), tripId: tripId), from: originId, to: destinationId)
    }
}

/// When a ride is a late ride (TT-289, D155): it ended at your stop, by itself 2 min after or by Done or End ride there,
/// 15 min or more after its scheduled arrival there, by the ride's own measure. Never a ride ended early, Not on it, the
/// undo by itself, the wrong train's ending, a cancelled or left-the-line ride, and never a demo ride outside Settings ›
/// Testing › Arrives late.
enum LateRideRule {
    /// GO's service guarantee: an arrival 15 min or more late.
    static let minutesLate = 15
    /// GO takes a claim within 30 days; the strip goes with them.
    static let claimDays = 30
    /// Not now hides the strip this long; it then shows once more.
    static let pause: TimeInterval = 3 * 24 * 3600
    /// The strip shows at most this many times: once, and once more after Not now.
    static let showings = 2

    static func noted(
        ride: Ride, plan: RidePlan?, arrivedAt: Date?, reason: RideEndReason?, isDemo: Bool, demoCounts: Bool, now: Date
    ) -> LateRide? {
        guard reason == .arrived || reason == .byRider, let arrivedAt, let plan, plan.stops.count >= 2,
              let origin = plan.stops.first, let stop = plan.stops.last else { return nil }
        guard !isDemo || demoCounts else { return nil }
        let late = LateRide(
            tripId: ride.tripId, serviceDate: ride.serviceDate,
            originId: origin.station.id, originName: origin.station.name,
            destinationId: stop.station.id, destinationName: stop.station.name,
            departs: origin.departure, due: stop.arrival, arrived: arrivedAt, notedAt: now, isDemo: isDemo
        )
        return late.minutesLate >= minutesLate ? late : nil
    }
}

/// The money back reminder (TT-289, D155): notes each late ride of the app's engine (and the demo's with Arrives late), and
/// shows the newest on Schedule from the next arrival on (a cold start or back from the background), in the strip's slot,
/// until the rider claims it, says Not now twice (3 days apart) or GO's 30 days are over. One per app, `AppDelegate`'s, so
/// a ride that ends with the phone locked is noted too.
@Observable @MainActor
final class LateRides {
    /// The reminder as kept on device (`lateRide`).
    struct Entry: Codable, Equatable {
        var ride: LateRide
        /// The first arrival after the ride was noted: the strip shows from then on.
        var dueAt: Date?
        var notNows = 0
        var pausedUntil: Date?
        /// Claimed, or Not now a second time.
        var isOver = false
    }

    static let storageKey = "lateRide"

    /// The newest late ride and its answers; the demo's lives in memory only.
    private(set) var entry: Entry?
    /// See how opened the sheet.
    var showsSheet = false
    /// Bumped on each arrival, so the strip is looked at again (a pause may have run out).
    private var arrivals = 0

    private let defaults: UserDefaults?
    private let clock: any AppClock
    private let line: @MainActor (Ride) async -> Line?
    private let demoCounts: @MainActor () -> Bool
    @ObservationIgnored private var following: Task<Void, Never>?
    @ObservationIgnored private var followingDemo: Task<Void, Never>?
    /// `refund_strip_shown` went for this arrival.
    @ObservationIgnored private var reportedShown = false

    /// `defaults` nil keeps nothing on device (fixture runs, previews, tests). `line`: the line of a ride's two stations.
    /// `demoCounts`: Settings › Testing › Arrives late is on in a build that shows Testing.
    init(
        defaults: UserDefaults?, clock: any AppClock = SystemClock(),
        line: @escaping @MainActor (Ride) async -> Line? = { _ in nil },
        demoCounts: @escaping @MainActor () -> Bool = { false }
    ) {
        self.defaults = defaults
        self.clock = clock
        self.line = line
        self.demoCounts = demoCounts
        entry = defaults?.data(forKey: Self.storageKey).flatMap { try? JSONDecoder().decode(Entry.self, from: $0) }
        dropIfOver()
    }

    /// The clock the strip's day word reads ("today", "yesterday").
    var now: Date { clock.now }

    /// The late ride the strip shows now: noted, due since an arrival, not claimed or answered Not now twice, not paused,
    /// within GO's 30 days.
    var shown: LateRide? {
        _ = arrivals
        guard let entry, !entry.isOver, entry.dueAt != nil, !isPastClaim(entry.ride) else { return nil }
        if let until = entry.pausedUntil, clock.now < until { return nil }
        return entry.ride
    }

    // MARK: Rides

    /// Follows the app's ride engine from launch.
    func follow(_ engine: RideEngine) {
        following?.cancel()
        following = listen(to: engine, isDemo: false)
    }

    /// Follows a demo ride's engine (Settings › Testing › Demo trains › Ride, or Depart's "I’m on board"), replacing the
    /// last demo's.
    func followDemo(_ engine: RideEngine) {
        followingDemo?.cancel()
        followingDemo = listen(to: engine, isDemo: true)
    }

    private func listen(to engine: RideEngine, isDemo: Bool) -> Task<Void, Never> {
        let events = engine.events()
        return Task { [weak self, weak engine] in
            for await event in events {
                guard let self, let engine else { return }
                guard case .update(let state) = event, state.phase == .ended, let ride = engine.ride else { continue }
                self.rideEnded(
                    ride, plan: engine.plan, arrivedAt: engine.arrivedAt, reason: state.endReason, isDemo: isDemo
                )
            }
        }
    }

    /// A ride ended: noted when it is a late ride, in the newest one's place.
    func rideEnded(_ ride: Ride, plan: RidePlan?, arrivedAt: Date?, reason: RideEndReason?, isDemo: Bool) {
        guard let late = LateRideRule.noted(
            ride: ride, plan: plan, arrivedAt: arrivedAt, reason: reason, isDemo: isDemo, demoCounts: demoCounts(),
            now: clock.now
        ) else { return }
        entry = Entry(ride: late)
        save()
        Analytics.track(.lateRideNoted(minutesLate: late.minutesLate, demo: isDemo))
        Task { [weak self] in
            guard let self, let line = await self.line(late.ride), self.entry?.ride == late else { return }
            self.entry?.ride.lineId = line.id
            self.entry?.ride.lineName = line.name
            self.save()
        }
    }

    // MARK: Schedule

    /// An arrival (a cold start, or back from the background; `RootView`): a late ride noted before it is due from now.
    func arrived() {
        dropIfOver()
        if var entry, entry.dueAt == nil, entry.ride.notedAt <= clock.now {
            entry.dueAt = clock.now
            self.entry = entry
            save()
        }
        reportedShown = false
        arrivals += 1
    }

    /// The strip is on screen: `refund_strip_shown`, once per arrival.
    func stripAppeared() {
        // A strip nobody saw is not counted, so it counts when seen (D154).
        guard let ride = shown, !reportedShown, Analytics.isOnScreen else { return }
        reportedShown = true
        Analytics.track(.refundStripShown(demo: ride.isDemo))
    }

    /// See how: the sheet.
    func seeHow() {
        guard let ride = shown else { return }
        Analytics.track(.refundStripAnswered("see_how", demo: ride.isDemo))
        showsSheet = true
    }

    /// Not now: hidden for 3 days, then shown once more; the second Not now ends it.
    func notNow() {
        guard var entry, shown != nil else { return }
        Analytics.track(.refundStripAnswered("not_now", demo: entry.ride.isDemo))
        entry.notNows += 1
        entry.pausedUntil = clock.now.addingTimeInterval(LateRideRule.pause)
        entry.isOver = entry.notNows >= LateRideRule.showings
        self.entry = entry
        save()
    }

    /// Claim on GO's site: the strip ends and the sheet closes; the view opens the link.
    func claimed() {
        guard var entry else { return }
        Analytics.track(.refundClaimOpened(demo: entry.ride.isDemo))
        entry.isOver = true
        self.entry = entry
        showsSheet = false
        save()
    }

    /// Copy trip details: the view has put them on the pasteboard.
    func copied() {
        guard let entry else { return }
        Analytics.track(.refundDetailsCopied(demo: entry.ride.isDemo))
    }

    func closeSheet() {
        showsSheet = false
    }

    // MARK: Keeping

    private func isPastClaim(_ ride: LateRide) -> Bool {
        ServiceDay(calendarDayContaining: clock.now) > ride.claimBy
    }

    /// GO's 30 days are over: nothing of the ride stays on the phone.
    private func dropIfOver() {
        guard let entry, isPastClaim(entry.ride) else { return }
        self.entry = nil
        if !entry.ride.isDemo { defaults?.removeObject(forKey: Self.storageKey) }
    }

    /// The demo's late ride is never written, and never takes a real one's place on device.
    private func save() {
        guard let defaults, let entry, !entry.ride.isDemo, let data = try? JSONEncoder().encode(entry) else { return }
        defaults.set(data, forKey: Self.storageKey)
    }
}
