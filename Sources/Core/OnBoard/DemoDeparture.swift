import Foundation

/// Settings › Testing › Demo trains › Departure (TT-177, D69): the before-departure window of the demo ride's train, the
/// 5:13 PM Lakeshore West train from Union to Clarkson, with an alert on it, played from 5:01 PM on a clock of its own, ten
/// times as fast and over again, so every moment can be checked on the simulator with no train and no alert: platform
/// pending (12 min to go), Platform 7 posted at 5:03, 3 min late from 5:04 (5:16 PM), Boarding now from 5:14, the departure
/// question ("On board?", TT-231) from 5:16, and the window ends at 5:26. Its strip and Trip details take the place of a real live departure; "I’m on board"
/// hands over into the demo ride from the demo's time. The timetable is left alone and nothing is kept on device.
enum DemoDeparture {
    /// Seconds into the service day, as GTFS counts them. The film's staging (`FilmStaging`) moves the train onto a real
    /// train's times; without it these are the demo's own: 5:01, 5:03, 5:04, 5:26, 5:13 and 5:43 PM, 3 min late, platform 7.
    static let departureSeconds = 17 * 3600 + DemoRide.departureMinute * 60
    static let arrivalSeconds = 17 * 3600 + DemoRide.arrivalMinute * 60
    static let startSeconds = departureSeconds - (FilmStaging.lead ?? 12 * 60)
    /// Posted 10 min before the train's time, or from the start when the demo starts later than that.
    static let platformSeconds = min(departureSeconds - 10 * 60, startSeconds)
    static let delaySeconds = departureSeconds - 9 * 60
    static let delayMinutes = FilmStaging.delay ?? 3
    /// Ten minutes after the late departure (the question's time, TT-231): the window ends and the demo starts again.
    static let endSeconds = departureSeconds + (delayMinutes + 10) * 60
    static let platform = FilmStaging.platform ?? "7"
    /// The demo clock runs this many times as fast as the real one: the 25 minutes take 2.5.
    static let speed = 10.0

    /// One play of the demo on `day`, read against `clock`.
    struct Session: Sendable {
        let day: ServiceDay
        let clock: any AppClock

        var key: TripKey { TripKey(serviceDay: day, tripId: DemoRide.tripId) }
        var route: Route { DemoRide.route }
        var now: Date { clock.now }

        /// The demo train at `now`: its platform once posted.
        func trip(at now: Date) -> Trip {
            Trip(
                key: key,
                scheduledDeparture: day.gtfsTime(DemoDeparture.departureSeconds),
                scheduledArrival: day.gtfsTime(DemoDeparture.arrivalSeconds),
                platform: now >= day.gtfsTime(DemoDeparture.platformSeconds) ? .published(DemoDeparture.platform) : .pending,
                tags: []
            )
        }

        /// Fresh live data from a feed that posts platforms: on time, then 3 min late. In the film (`FilmStaging`) the train
        /// also stands at its platform from 2 min before it leaves, so Trip details reads Boarding now (since TT-233 Boarding
        /// needs the train feed's position, which the demo's own play has none of).
        func live(at now: Date) -> LiveSnapshot {
            let delay = delay(at: now)
            let leaves = day.gtfsTime(DemoDeparture.departureSeconds).addingTimeInterval(delay)
            let update = LiveTripUpdate(
                expectedDeparture: leaves,
                expectedArrival: day.gtfsTime(DemoDeparture.arrivalSeconds).addingTimeInterval(delay),
                delayMinutes: Int(delay / 60),
                reportedAt: now
            )
            var fixes: [String: OriginFix] = [:]
            if FilmStaging.lead != nil, now >= leaves.addingTimeInterval(-2 * 60), now < leaves {
                fixes[DemoRide.tripId] = OriginFix(metres: 120, reportedAt: now)
            }
            return LiveSnapshot(updatedAt: now, hasPlatformSource: true, updates: [DemoRide.tripId: update], originFixes: fixes)
        }

        /// The demo ride's six stops; expected times once the train runs late.
        func stops(at now: Date) -> [TripStop] {
            let delay = delay(at: now)
            return DemoRide.plan(on: day).stops.enumerated().map { index, stop in
                let scheduled = index == 0 ? stop.departure : stop.arrival
                return TripStop(station: stop.station, scheduled: scheduled, expected: delay > 0 ? scheduled.addingTimeInterval(delay) : nil)
            }
        }

        /// The demo train resolved at `now`, as the timeline would resolve it.
        func departure(at now: Date) -> Departure? {
            let live = live(at: now)
            return Departure.resolve([trip(at: now)], live: live, freshness: Freshness(live, now: now), isToday: true).first
        }

        private func delay(at now: Date) -> TimeInterval {
            now >= day.gtfsTime(DemoDeparture.delaySeconds) ? TimeInterval(DemoDeparture.delayMinutes * 60) : 0
        }
    }

    /// The demo as Settings › Testing plays it: today, from 5:01 PM, ten times as fast, over again.
    static func session(startingAt realStart: Date = Date()) -> Session {
        let day = ServiceDay(calendarDayContaining: realStart)
        return Session(day: day, clock: DemoDepartureClock(day: day, realStart: realStart))
    }
}

/// The demo departure's clock: 5:01 PM when the demo starts, running ten times as fast, back to 5:01 PM after 5:26 PM.
struct DemoDepartureClock: AppClock {
    let day: ServiceDay
    let realStart: Date

    var now: Date {
        let loop = TimeInterval(DemoDeparture.endSeconds - DemoDeparture.startSeconds)
        let elapsed = max(0, Date().timeIntervalSince(realStart)) * DemoDeparture.speed
        return day.gtfsTime(DemoDeparture.startSeconds).addingTimeInterval(elapsed.truncatingRemainder(dividingBy: loop))
    }
}
