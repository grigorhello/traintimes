import Foundation

/// Settings › Testing › Demo trains (D49), in TestFlight builds: made-up live status on the real timetable, so delays,
/// cancellations and offline can be checked without waiting for a real disruption. It wraps the real repository and only
/// changes live status and line notices; with the setting off everything passes through.
struct DemoScheduleRepository: ScheduleRepository {
    let base: any ScheduleRepository
    let clock: any AppClock
    /// The setting, read on each call so a change applies at the next refresh.
    let mode: @Sendable () -> DemoTrains
    /// Mock time is on (TT-158): the real live status belongs to the real clock, so with Demo trains off there is none.
    var isMockTime: @Sendable () -> Bool = { false }
    /// Settings › Testing › Live data (TT-195): a made-up live feed, used while Demo trains leaves live status alone (Off,
    /// Ride, Departure). Read on each call, like the mode. Board (TT-233, D114) also places the next train at its platform
    /// (`LiveSnapshot.originFixes`), so `BoardingRule` reads Boarding where the fixtures and Mock time have no train feed.
    var mockLive: @Sendable () -> MockLive = { .off }

    /// The made-up feed that applies now, or nil for the real one.
    private var activeMockLive: MockLive? {
        switch mode() {
        case .off, .ride, .departure:
            let live = mockLive()
            return live == .off ? nil : live
        case .delays, .offline, .awaitingPlatform:
            return nil
        }
    }

    /// The next train is this late, in minutes; its estimated arrival moves with it.
    static let delayMinutes = 9
    /// Awaiting platform: the next train leaves this many minutes from now (inside the 15 min window, D55).
    static let awaitingPlatformMinutes = 8
    /// How long ago the pretend last update was, when offline.
    static let offlineLastUpdated: TimeInterval = 20 * 60

    func trips(for route: Route, on day: ServiceDay) async throws -> [Trip] {
        let trips = try await base.trips(for: route, on: day)
        // Live data › Mixed and Board post a platform on every train; Board's next train needs one to read Boarding
        // (TT-233, D114). Its position at the platform comes with the live status below.
        let feed = activeMockLive
        if FilmStaging.postsPlatforms {
            return FilmStaging.platforms(trips, from: route.from.id)
        }
        if feed == .mixed || feed == .boarding || (feed == .onTime && FilmStaging.postsPlatforms) {
            return MockLiveFeed.withPlatforms(trips)
        }
        guard mode() == .awaitingPlatform else { return trips }
        return awaitingPlatform(trips, on: day)
    }

    /// Awaiting platform (TT-162): no train has a platform, and the next one still to leave is moved to 8 min from now
    /// (arrival with it), when the timetable has it later; another day keeps its times. A train that is nearer than that
    /// stays where it is.
    private func awaitingPlatform(_ trips: [Trip], on day: ServiceDay) -> [Trip] {
        let now = clock.now
        var trips = trips.map { trip in
            var trip = trip
            trip.platform = .pending
            return trip
        }
        let leaving = now.addingTimeInterval(TimeInterval(Self.awaitingPlatformMinutes * 60))
        let next = trips.indices
            .filter { trips[$0].scheduledDeparture >= now }
            .min { trips[$0].scheduledDeparture < trips[$1].scheduledDeparture }
        if day == ServiceDay(calendarDayContaining: now), let next, trips[next].scheduledDeparture > leaving {
            let shift = leaving.timeIntervalSince(trips[next].scheduledDeparture)
            let trip = trips[next]
            trips[next] = Trip(
                key: trip.key, scheduledDeparture: leaving, scheduledArrival: trip.scheduledArrival.addingTimeInterval(shift),
                platform: .pending, tags: trip.tags, bikes: trip.bikes
            )
        }
        return trips
    }

    func liveStatus(for route: Route, on day: ServiceDay) async throws -> LiveSnapshot {
        let mode = mode()
        let now = clock.now
        if let mockLive = activeMockLive {
            return MockLiveFeed.snapshot(mockLive, trips: try await base.trips(for: route, on: day), now: now)
        }
        switch mode {
        case .off, .ride, .departure:
            return isMockTime() ? .empty : try await base.liveStatus(for: route, on: day)
        case .offline:
            return LiveSnapshot(updatedAt: now.addingTimeInterval(-Self.offlineLastUpdated), isOffline: true)
        case .awaitingPlatform:
            // Every train on time with fresh data, from a feed that posts platforms (none posted yet).
            let trips = try await base.trips(for: route, on: day)
            var updates: [String: LiveTripUpdate] = [:]
            for trip in trips { updates[trip.key.tripId] = LiveTripUpdate(reportedAt: now) }
            return LiveSnapshot(updatedAt: now, hasPlatformSource: true, updates: updates)
        case .delays:
            let trips = try await base.trips(for: route, on: day).sorted { $0.scheduledDeparture < $1.scheduledDeparture }
            // The next train still to leave is late and the one after it is cancelled; the rest run on time. A late train
            // has not left until its late time, so it stays the late one until then.
            let delay = TimeInterval(Self.delayMinutes * 60)
            let upcoming = trips.filter { $0.scheduledDeparture.addingTimeInterval(delay) >= now }
            var updates: [String: LiveTripUpdate] = [:]
            for trip in trips {
                updates[trip.key.tripId] = LiveTripUpdate(expectedDeparture: trip.scheduledDeparture, reportedAt: now)
            }
            if let next = upcoming.first {
                updates[next.key.tripId] = LiveTripUpdate(
                    expectedDeparture: next.scheduledDeparture.addingTimeInterval(delay),
                    expectedArrival: next.scheduledArrival.addingTimeInterval(delay),
                    delayMinutes: Self.delayMinutes,
                    reportedAt: now
                )
            }
            if upcoming.count > 1 {
                updates[upcoming[1].key.tripId] = LiveTripUpdate(isCancelled: true, reportedAt: now)
            }
            return LiveSnapshot(updatedAt: now, updates: updates)
        }
    }

    func lineNotices(for line: Line) async throws -> [LineNotice] {
        if FilmStaging.hidesNotices { return [] }
        guard mode() == .delays || activeMockLive == .mixed else { return try await base.lineNotices(for: line) }
        let now = clock.now
        // A new id each hour, so a dismissed demo notice comes back for the next test.
        let hour = Int(now.timeIntervalSince1970 / 3600)
        return [
            LineNotice(
                id: "demo-\(line.id)-\(hour)", lineName: line.name, text: "Delays of up to 15 min near Port Credit", reportedAt: now
            )
        ]
    }

    func stops(for trip: TripKey, on route: Route) async throws -> [TripStop] {
        let stops = try await base.stops(for: trip, on: route)
        guard activeMockLive != nil else { return stops }
        return MockLiveFeed.stops(stops, trip: trip, live: try await liveStatus(for: route, on: trip.serviceDay))
    }

    func lastServiceDay() async throws -> ServiceDay? {
        try await base.lastServiceDay()
    }
}
