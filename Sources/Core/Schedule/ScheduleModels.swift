import Foundation

struct Station: Hashable, Sendable, Identifiable {
    let id: String
    let name: String
    /// The lines that serve the station, for its line context in the station picker (TT-121). Empty where unknown, as for
    /// the saved route.
    var lines: [String] = []
    /// Where the station is (GTFS stop_lat/stop_lon), for the Directions link on Trip details (TT-188, D64). Nil where the
    /// feed gives none, and on stations that only name a route (the saved route, alert rules).
    var place: GeoPoint?
    /// Metres from Union along each of its lines, by line name (GTFS only, TT-200, D83): the station picker's line order.
    var distanceFromUnion: [String: Double] = [:]
    /// GTFS `wheelchair_boarding` on a trip's stops (TT-275, D143): false shows "No step-free access" under the name on
    /// Trip details. Nil where the feed says nothing, and on stations that only name a route.
    var isStepFree: Bool?

    /// One station is one id, whatever name or lines it was loaded with, so a station from the saved route equals the
    /// same station picked in search.
    static func == (lhs: Station, rhs: Station) -> Bool { lhs.id == rhs.id }
    func hash(into hasher: inout Hasher) { hasher.combine(id) }
}

struct Route: Hashable, Sendable {
    let from: Station
    let to: Station
    let line: Line?
}

enum Platform: Hashable, Sendable {
    case published(String)
    case pending
}

/// Express is the only tag in v1 (D21); it is shown only when the feed verifies it.
enum TrainTag: String, Hashable, Sendable {
    case express
}

/// The closed status set (D12).
enum TrainStatus: Hashable, Sendable {
    case onTime
    case delayed(minutes: Int, reportedAt: Date)
    case cancelled(reportedAt: Date)
    case stopSkipped
    case scheduled
    case stale(lastReported: Date)
    case offline
}

/// One direct train between the route's stations, as published in the schedule.
struct Trip: Hashable, Sendable, Identifiable {
    let key: TripKey
    let scheduledDeparture: Date
    let scheduledArrival: Date
    /// "Platform pending" while offline (`Departure.resolve`).
    var platform: Platform
    let tags: [TrainTag]
    /// GTFS `bikes_allowed` (TT-275, D143): GO says no bikes on its rush hour trains. Nil where the feed says nothing.
    var bikes: Bikes?

    var id: TripKey { key }

    enum Bikes: Hashable, Sendable {
        case allowed
        case notAllowed
    }
}

/// Live evidence for one trip, as reported by the feed.
struct LiveTripUpdate: Hashable, Sendable {
    var expectedDeparture: Date?
    var expectedArrival: Date?
    /// Reported departure delay; derived from `expectedDeparture` when the feed gives none.
    var delayMinutes: Int?
    var isCancelled = false
    var isStopSkipped = false
    var reportedAt: Date
}

/// Everything the live feed said for a route and service day.
struct LiveSnapshot: Hashable, Sendable {
    /// When the live data was produced: the feed's own timestamp, never later than the fetch (TT-131). Nil when there
    /// is no live data.
    var updatedAt: Date?
    var isOffline = false
    /// The feed publishes platforms for this route's origin, so a train with none yet is waiting for one (TT-162). For
    /// GO, true while its departures board for the origin posts platforms (TT-225): its timetable and live feeds carry none.
    var hasPlatformSource = false
    /// Keyed by feed trip id.
    var updates: [String: LiveTripUpdate] = [:]
    /// The platform GO posts at the route's origin, keyed by feed trip id (TT-225).
    var platforms: [String: String] = [:]
    /// How far each train stood from the route's origin when GO's train feed last placed it, keyed by feed trip id
    /// (TT-233, D114): only the trains near their time that the feed carries. Empty without the train feed.
    var originFixes: [String: OriginFix] = [:]
    /// The trips whose update no longer lists the route's origin, only stops after it: GO drops a stop once the train has
    /// left it (D89), so these trains have left the origin (TT-233, D114).
    var leftOrigin: Set<String> = []

    static let empty = LiveSnapshot(updatedAt: nil)
}

/// One stop of a trip between the route's stations (Trip details, TT-118).
struct TripStop: Hashable, Sendable, Identifiable {
    /// Full stop name from the schedule: "Oakville GO".
    let station: Station
    let scheduled: Date
    /// The live feed's estimate for this stop; nil when it gives none.
    var expected: Date?
    /// Reported by the live feed: the train does not stop here.
    var isSkipped = false

    var id: String { station.id }
}

/// A line-wide service notice (TT-132): shown as the Notice chip under the line name, never as a trip status.
struct LineNotice: Hashable, Sendable, Identifiable {
    /// The feed's notice id; dismissing hides this id until a notice with a new id arrives.
    let id: String
    let lineName: String
    /// One sentence: "Delays of up to 15 min near Port Credit".
    let text: String
    /// The full notice, when the feed gives more than the one sentence.
    var details: String?
    let reportedAt: Date
    /// The stations the notice names (TT-266): it shows only on a route from or to one of them. Empty: line-wide.
    var stations: Set<String> = []
    /// The feed ids of the same notice's other copies, merged into this one (TT-266); dismissing hides them all.
    var copyIds: [String] = []

    /// This notice's feed id and its copies'.
    var allIds: [String] { [id] + copyIds }
}

extension LineNotice {
    /// A notice reported longer ago than this is a standing advisory, not news, and rests (TT-266).
    static let maxAge: TimeInterval = 30 * 24 * 3600

    /// The notices a rider on `route` sees (TT-266): one per notice (a copy with the same id, or the same headline and
    /// text, merged into the first), only those that name no station or name the route's From or To (GO tags a station's
    /// own notices, elevators, parking, "no service at this station", with the line and that station, D138),
    /// and none reported more than `maxAge` before `now`. Order is kept.
    static func shown(_ notices: [LineNotice], on route: Route, now: Date) -> [LineNotice] {
        let ends: Set = [route.from.id, route.to.id]
        var merged: [LineNotice] = []
        for notice in notices {
            guard notice.stations.isEmpty || !notice.stations.isDisjoint(with: ends),
                  now.timeIntervalSince(notice.reportedAt) <= maxAge else { continue }
            if let index = merged.firstIndex(where: { $0.isCopy(of: notice) }) {
                let known = merged[index].allIds
                merged[index].copyIds += notice.allIds.filter { !known.contains($0) }
            } else {
                merged.append(notice)
            }
        }
        return merged
    }

    private func isCopy(of other: LineNotice) -> Bool {
        !Set(allIds).isDisjoint(with: other.allIds)
            || (Self.letters(text) == Self.letters(other.text) && Self.letters(details ?? "") == Self.letters(other.details ?? ""))
    }

    /// The text without case or spaces: GO posts copies that differ by one space ("GO. There" and "GO.There").
    private static func letters(_ text: String) -> String {
        String(text.lowercased().unicodeScalars.filter { !CharacterSet.whitespacesAndNewlines.contains($0) })
    }
}

/// Today's line notices for the saved route that the rider has not dismissed (TT-132, TT-266), whichever day Schedule
/// shows. Schedule's view model provides them; the Alerts tab lists them apart from trip updates (TT-143).
@MainActor
protocol LineNoticesProviding: AnyObject {
    var todayNotices: [LineNotice] { get }
}

/// The schedule as the timeline reads it: fixtures in previews and tests, the GO GTFS feed in the app (TT-130), and
/// GTFS-realtime (TT-131) later.
protocol ScheduleRepository: Sendable {
    /// Direct trains that stop at both stations in order, for one service day.
    func trips(for route: Route, on day: ServiceDay) async throws -> [Trip]
    /// Live status for the same route and day.
    func liveStatus(for route: Route, on day: ServiceDay) async throws -> LiveSnapshot
    /// The line-wide notices that apply to a line now; they never change a trip's status.
    func lineNotices(for line: Line) async throws -> [LineNotice]
    /// Every stop of one trip from the route's origin to its destination, in order, with the live feed's estimates and
    /// skipped stops where it reports them (Trip details, TT-118).
    func stops(for trip: TripKey, on route: Route) async throws -> [TripStop]
    /// The last service day the schedule covers; nil when it has no end. The day strip stops there (Q6, TT-130).
    func lastServiceDay() async throws -> ServiceDay?
}

extension ScheduleRepository {
    /// A source with no stop data lists no stops.
    func stops(for trip: TripKey, on route: Route) async throws -> [TripStop] { [] }

    /// A source with no validity window (the fixtures) never ends the day strip early.
    func lastServiceDay() async throws -> ServiceDay? { nil }
}
