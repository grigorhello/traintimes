import XCTest
@testable import TrainTimes

/// The money back reminder (TT-289, D155): which rides are late rides, when the strip shows and for how long, kept across a
/// relaunch, and its words.
@MainActor
final class LateRideTests: XCTestCase {
    private var recorder: RecordingAnalytics!

    /// Tue, Dec 15, 2026: the 5:13 PM from Union, due at Clarkson 5:39 PM.
    private let day = ServiceDay(year: 2026, month: 12, day: 15)
    private var departs: Date { day.date(hour: 17, minute: 13) }
    private var due: Date { day.date(hour: 17, minute: 39) }
    private var ride: Ride { Ride(trip: TripKey(serviceDay: day, tripId: "T1713"), from: "UN", to: "CL") }
    private var plan: RidePlan {
        RidePlan(
            stops: [
                RidePlan.Stop(station: Station(id: "UN", name: "Union Station GO"), arrival: departs, departure: departs),
                RidePlan.Stop(station: Station(id: "CL", name: "Clarkson GO"), arrival: due, departure: due),
            ],
            track: nil
        )
    }

    override func setUp() async throws {
        try await super.setUp()
        recorder = RecordingAnalytics.install()
    }

    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    private func noted(
        lateBy seconds: TimeInterval, reason: RideEndReason? = .arrived, reached: Bool = true, isDemo: Bool = false,
        demoCounts: Bool = false
    ) -> LateRide? {
        LateRideRule.noted(
            ride: ride, plan: plan, arrivedAt: reached ? due.addingTimeInterval(seconds) : nil, reason: reason,
            isDemo: isDemo, demoCounts: demoCounts, now: due.addingTimeInterval(seconds + 120)
        )
    }

    private func lateRide(minutes: Int = 18, line: String? = "Lakeshore West") -> LateRide {
        LateRide(
            tripId: "T1713", serviceDate: day.dateKey, originId: "UN", originName: "Union Station GO",
            destinationId: "CL", destinationName: "Clarkson GO", lineId: line == nil ? nil : "LW", lineName: line,
            departs: departs, due: due, arrived: due.addingTimeInterval(TimeInterval(minutes * 60)),
            notedAt: due.addingTimeInterval(TimeInterval(minutes * 60 + 120)), isDemo: false
        )
    }

    // MARK: The rule

    func testFourteenMinutesIsNotLateFifteenIs() {
        XCTAssertNil(noted(lateBy: 14 * 60 + 59), "14 min 59 s rounds down to 14")
        XCTAssertEqual(noted(lateBy: 15 * 60)?.minutesLate, 15)
        XCTAssertEqual(noted(lateBy: 18 * 60 + 40)?.minutesLate, 18)
    }

    func testOnlyARideThatEndedAtYourStop() {
        XCTAssertNotNil(noted(lateBy: 18 * 60, reason: .arrived))
        XCTAssertNotNil(noted(lateBy: 18 * 60, reason: .byRider), "Done or End ride at your stop")
        XCTAssertNil(noted(lateBy: 18 * 60, reason: .byRider, reached: false), "End ride before your stop")
        for reason in [RideEndReason.notOnIt, .autoUndone, .wrongTrain, .leftTheLine, .cancelled] {
            XCTAssertNil(noted(lateBy: 18 * 60, reason: reason), "\(reason)")
        }
        XCTAssertNil(noted(lateBy: 18 * 60, reason: nil))
    }

    func testADemoRideCountsOnlyWithArrivesLate() {
        XCTAssertNil(noted(lateBy: 18 * 60, isDemo: true, demoCounts: false))
        XCTAssertEqual(noted(lateBy: 18 * 60, isDemo: true, demoCounts: true)?.isDemo, true)
    }

    func testClaimByIsTheThirtiethDay() {
        XCTAssertEqual(lateRide().claimBy, ServiceDay(year: 2027, month: 1, day: 14))
    }

    // MARK: The strip

    func testTheStripShowsFromTheNextArrival() {
        let clock = TestClock(now: due.addingTimeInterval(20 * 60))
        let rides = LateRides(defaults: .ephemeral(), clock: clock)

        rides.rideEnded(ride, plan: plan, arrivedAt: due.addingTimeInterval(18 * 60), reason: .arrived, isDemo: false)
        XCTAssertNil(rides.shown, "Nothing changes at your stop")
        XCTAssertEqual(recorder.events, [AnalyticsEvent("late_ride_noted", ["minutes_late": .int(18), "demo": .bool(false)])])

        clock.advance(minutes: 30)
        rides.arrived()
        XCTAssertEqual(rides.shown?.minutesLate, 18)
        rides.stripAppeared()
        rides.stripAppeared()
        XCTAssertEqual(recorder.names.filter { $0 == "refund_strip_shown" }.count, 1, "Once per arrival")
    }

    func testARideThatIsNotLateLeavesNothing() {
        let clock = TestClock(now: due.addingTimeInterval(20 * 60))
        let rides = LateRides(defaults: .ephemeral(), clock: clock)

        rides.rideEnded(ride, plan: plan, arrivedAt: due.addingTimeInterval(9 * 60), reason: .arrived, isDemo: false)
        rides.arrived()

        XCTAssertNil(rides.shown)
        XCTAssertTrue(recorder.events.isEmpty)
    }

    func testNotNowPausesThreeDaysThenShowsOnceMoreAcrossRelaunches() {
        let defaults = UserDefaults.ephemeral()
        let clock = TestClock(now: due.addingTimeInterval(20 * 60))
        var rides = LateRides(defaults: defaults, clock: clock)
        rides.rideEnded(ride, plan: plan, arrivedAt: due.addingTimeInterval(18 * 60), reason: .arrived, isDemo: false)
        clock.advance(minutes: 60)
        rides.arrived()

        rides.notNow()
        XCTAssertNil(rides.shown)
        XCTAssertEqual(recorder.events.last, AnalyticsEvent("refund_strip_answered", ["answer": .string("not_now"), "demo": .bool(false)]))

        clock.advance(seconds: 2 * 24 * 3600)
        rides = LateRides(defaults: defaults, clock: clock)
        rides.arrived()
        XCTAssertNil(rides.shown, "Still paused after 2 days")

        clock.advance(seconds: 24 * 3600 + 60)
        rides = LateRides(defaults: defaults, clock: clock)
        rides.arrived()
        XCTAssertNotNil(rides.shown, "Once more after 3 days")

        rides.notNow()
        clock.advance(seconds: 4 * 24 * 3600)
        rides = LateRides(defaults: defaults, clock: clock)
        rides.arrived()
        XCTAssertNil(rides.shown, "The second Not now ends it")
    }

    func testClaimEndsItAndSeeHowOpensTheSheet() {
        let defaults = UserDefaults.ephemeral()
        let clock = TestClock(now: due.addingTimeInterval(20 * 60))
        let rides = LateRides(defaults: defaults, clock: clock)
        rides.rideEnded(ride, plan: plan, arrivedAt: due.addingTimeInterval(18 * 60), reason: .arrived, isDemo: false)
        rides.arrived()

        rides.seeHow()
        XCTAssertTrue(rides.showsSheet)
        rides.copied()
        rides.claimed()

        XCTAssertFalse(rides.showsSheet)
        XCTAssertNil(rides.shown)
        XCTAssertEqual(
            recorder.names,
            ["late_ride_noted", "refund_strip_answered", "refund_details_copied", "refund_claim_opened"]
        )
        let relaunched = LateRides(defaults: defaults, clock: clock)
        relaunched.arrived()
        XCTAssertNil(relaunched.shown)
    }

    func testGoneAfterGOsThirtyDays() {
        let defaults = UserDefaults.ephemeral()
        let clock = TestClock(now: due.addingTimeInterval(20 * 60))
        let rides = LateRides(defaults: defaults, clock: clock)
        rides.rideEnded(ride, plan: plan, arrivedAt: due.addingTimeInterval(18 * 60), reason: .arrived, isDemo: false)
        rides.arrived()

        clock.set(ServiceDay(year: 2027, month: 1, day: 14).date(hour: 20, minute: 0))
        XCTAssertNotNil(LateRides(defaults: defaults, clock: clock).shown, "Still on GO's last day")

        clock.set(ServiceDay(year: 2027, month: 1, day: 15).date(hour: 8, minute: 0))
        let after = LateRides(defaults: defaults, clock: clock)
        after.arrived()
        XCTAssertNil(after.shown)
        XCTAssertNil(defaults.data(forKey: LateRides.storageKey), "Nothing of the ride stays on the phone")
    }

    func testTheDemosLateRideStaysInMemory() {
        let defaults = UserDefaults.ephemeral()
        let clock = TestClock(now: due.addingTimeInterval(20 * 60))
        let rides = LateRides(defaults: defaults, clock: clock, demoCounts: { true })

        rides.rideEnded(ride, plan: plan, arrivedAt: due.addingTimeInterval(18 * 60), reason: .arrived, isDemo: true)
        rides.arrived()

        XCTAssertEqual(rides.shown?.isDemo, true)
        XCTAssertNil(defaults.data(forKey: LateRides.storageKey))
    }

    func testTheStripWaitsForTheStripsBeforeIt() {
        XCTAssertEqual(RideStripContent(isRiding: false, showsRefundStrip: true), .refund)
        XCTAssertEqual(RideStripContent(isRiding: false, showsAutoRideStrip: true, showsRefundStrip: true), .autoRide)
        XCTAssertEqual(RideStripContent(isRiding: false, asksDeparture: true, showsRefundStrip: true), .asking)
        XCTAssertEqual(RideStripContent(isRiding: true, showsRefundStrip: true), .riding)
        XCTAssertEqual(RideStripContent(warnsWrongTrain: true, isRiding: false, showsRefundStrip: true), .wrongTrain)
    }

    // MARK: The words

    func testTheStripsWords() {
        let formatter = TimeFormatter(format: .twelveHour)
        let next = ServiceDay(year: 2026, month: 12, day: 16).date(hour: 8, minute: 0)
        let strip = RefundStrip(lateRide(), now: next, formatter: formatter)
        XCTAssertEqual(strip.title, "Arrived 18 min late")
        XCTAssertEqual(strip.line, "GO may refund your 5:13 PM trip yesterday.")
        XCTAssertEqual(RefundStrip.dayWord(day, now: departs), "today")
        XCTAssertEqual(RefundStrip.dayWord(day, now: next.addingTimeInterval(2 * 24 * 3600)), "on Tue, Dec 15")
    }

    func testTheSheetAndTheTripDetails() {
        let sheet = RefundSheet(lateRide(), formatter: TimeFormatter(format: .twelveHour))
        XCTAssertEqual(sheet.day, "Tue, Dec 15")
        XCTAssertEqual(sheet.route, "Union to Clarkson")
        XCTAssertEqual(sheet.late, "18 min late")
        XCTAssertEqual([sheet.leftAt, sheet.dueAt, sheet.arrived], ["5:13 PM", "5:39 PM", "5:57 PM"])
        XCTAssertEqual(sheet.lead, "GO may refund a trip that arrives 15 min or more late. You have to ask for it.")
        XCTAssertEqual(
            sheet.smallPrint,
            "GO decides each claim. Weather delays and some passes don’t count. GO can take 3 days to list a trip. Claim by Jan\u{00A0}14."
        )
        XCTAssertEqual(
            sheet.copyText,
            """
            GO train, Lakeshore West
            Tue, Dec 15, 2026
            Union Station to Clarkson
            Scheduled 5:13 PM to 5:39 PM
            Arrived 5:57 PM, 18 min late
            """
        )
        XCTAssertTrue(
            RefundSheet(lateRide(line: nil), formatter: TimeFormatter(format: .twelveHour)).copyText.hasPrefix("GO train\n")
        )
    }
}
