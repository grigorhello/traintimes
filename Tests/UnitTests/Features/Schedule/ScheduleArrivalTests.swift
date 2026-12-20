import XCTest
@testable import TrainTimes

/// Schedule at open is one arrival (TT-293, D156): a return asks for one scroll, which glides, and its repeats are no new
/// request; a turn at open is one jump, one cascade and one Now play, with no scroll on the old route; live status that
/// lands during the arrival goes in once, after it; a choice of the rider's ends it. The route is the fixture's, Oakville
/// to Union on Thu Nov 5 at 7:21 AM, with three trains the other way.
@MainActor
final class ScheduleArrivalTests: XCTestCase {
    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    private struct Rig {
        let timetable: TurnFixtures.Timetable
        let repository: TurnScheduleRepository
        let model: ScheduleViewModel
        let clock: TestClock
        let meter: ScheduleOpenMeter
    }

    /// Schedule with motion playing, so an open is an arrival; loaded first with it off (the launch's own arrival is
    /// `testTheColdStartsArrivalPlaysFromTheLift`), unless `loads` is false.
    private func rig(rest: Duration = .milliseconds(300), loads: Bool = true) async throws -> Rig {
        let timetable = try await TurnFixtures.timetable()
        let repository = timetable.repository()
        let clock = TestClock(now: timetable.now)
        let meter = ScheduleOpenMeter()
        let model = ScheduleViewModel(
            route: timetable.route, repository: repository, clock: clock, openMeter: meter, arrivalRest: rest
        )
        if loads {
            await model.loadIfNeeded()
            // The launch's 150 and 600 ms corrections have gone.
            try await Task.sleep(for: .milliseconds(700))
        }
        model.playsArrival = true
        return Rig(timetable: timetable, repository: repository, model: model, clock: clock, meter: meter)
    }

    private func eventually(
        _ condition: () async -> Bool, file: StaticString = #filePath, line: UInt = #line
    ) async {
        for _ in 0..<500 {
            if await condition() { return }
            try? await Task.sleep(for: .milliseconds(10))
        }
        XCTFail("Timed out", file: file, line: line)
    }

    /// The first train the other way 9 min late, reported at `at`.
    private func lateFirstTrain(_ rig: Rig, at: Date) throws -> LiveSnapshot {
        let first = try XCTUnwrap(rig.timetable.reverseTrips.first)
        let late = LiveTripUpdate(
            expectedDeparture: first.scheduledDeparture.addingTimeInterval(9 * 60), delayMinutes: 9, reportedAt: at
        )
        return LiveSnapshot(updatedAt: at, updates: [first.key.tripId: late])
    }

    // MARK: A return

    /// Back after more than 10 min with the route as it was: one scroll request, a glide, and the 150 and 600 ms repeats
    /// that follow it are corrections, never a second request.
    func testAReturnWithNoTurnAsksForOneGlide() async throws {
        let rig = try await rig()
        let model = rig.model
        let scrolls = model.scrollRequest
        let pulses = model.nowPulse
        let rescrolls = model.rescrollRequest

        model.wentToBackground()
        rig.clock.advance(minutes: 11)
        await model.cameToForeground(looking: { false })
        XCTAssertTrue(model.isArriving)
        XCTAssertEqual(model.scrollRequest, scrolls + 1, "One scroll")
        XCTAssertFalse(model.scrollJumps, "It glides")
        XCTAssertEqual(model.nowPulse, pulses + 1, "Now plays once")
        XCTAssertEqual(model.now, rig.clock.now, "The trains are put at the present before the scroll")

        await eventually { model.rescrollRequest == rescrolls + 2 }
        XCTAssertEqual(model.scrollRequest, scrolls + 1, "The repeats only correct")
        await eventually { !model.isArriving }
        XCTAssertEqual(rig.meter.last?.turned, false)
    }

    /// The route turns as the app comes back: the turn's jump, cascade and Now play are the arrival's, and the old route
    /// gets no scroll first.
    func testAReturnThatTurnsIsOneJumpOneCascadeOneNowPlay() async throws {
        let rig = try await rig()
        let model = rig.model
        let scrolls = model.scrollRequest
        let entrances = model.entranceRequest
        let pulses = model.nowPulse

        model.wentToBackground()
        rig.clock.advance(minutes: 11)
        await model.cameToForeground(looking: { await model.turn(.byItself) })
        XCTAssertEqual(model.route, rig.timetable.reversed)
        XCTAssertEqual(model.scrollRequest, scrolls + 1, "One scroll, the turn's: none on the old route")
        XCTAssertTrue(model.scrollJumps, "A jump to Now")
        XCTAssertEqual(model.entranceRequest, entrances + 1, "One cascade")
        XCTAssertEqual(model.nowPulse, pulses + 1, "One Now play")
        XCTAssertTrue(model.isArriving)

        await eventually { !model.isArriving }
        XCTAssertEqual(model.scrollRequest, scrolls + 1)
        XCTAssertEqual(model.entranceRequest, entrances + 1)
        XCTAssertEqual(model.nowPulse, pulses + 1)
        XCTAssertEqual(rig.meter.last?.turned, true, "Last open says the route turned")
    }

    // MARK: Live status during the arrival

    /// A turn's live status that lands while the arrival plays waits: the cards and the layout stay as they came in, and
    /// the status goes in once the arrival has played, in one pass.
    func testATurnsLiveStatusGoesInOnceAfterTheArrival() async throws {
        let rig = try await rig(rest: .seconds(1))
        let model = rig.model
        await rig.repository.holdLive()

        let turn = Task { await model.turn() }
        await eventually { await rig.repository.liveWaiting == 1 }
        let shown = model.layout
        let departures = model.departures
        await rig.repository.releaseLive(try lateFirstTrain(rig, at: rig.timetable.now))
        _ = await turn.value
        XCTAssertTrue(model.isArriving)
        XCTAssertEqual(model.departures, departures, "Held while the arrival plays")
        XCTAssertEqual(model.layout, shown, "Nothing in the timeline moves")

        await eventually { !model.isArriving }
        XCTAssertEqual(
            model.departures.first?.status, .delayed(minutes: 9, reportedAt: rig.timetable.now), "In once it has played"
        )
    }

    /// The first poll after coming back lands during the arrival: it waits for the arrival's end too.
    func testAPollDuringTheArrivalWaitsForItsEnd() async throws {
        let rig = try await rig(rest: .seconds(1))
        let model = rig.model
        // On the other way, whose first train the late report is about.
        await model.turn()
        await eventually { !model.isArriving }
        await rig.repository.holdLive()

        model.wentToBackground()
        rig.clock.advance(minutes: 11)
        await model.cameToForeground(looking: { false })
        let poll = Task { await model.pollOnce(playsDepartures: false) }
        await eventually { await rig.repository.liveWaiting == 1 }
        let departures = model.departures
        let reported = rig.clock.now
        await rig.repository.releaseLive(try lateFirstTrain(rig, at: reported))
        await poll.value
        XCTAssertTrue(model.isArriving)
        XCTAssertEqual(model.departures, departures, "Held while the arrival plays")

        await eventually { !model.isArriving }
        XCTAssertEqual(model.departures.first?.status, .delayed(minutes: 9, reportedAt: reported))
    }

    /// The rider picks a day during the arrival: their choice goes at once, and the arrival is over.
    func testARiderChoiceEndsTheArrival() async throws {
        let rig = try await rig(rest: .seconds(5))
        let model = rig.model
        model.wentToBackground()
        rig.clock.advance(minutes: 11)
        await model.cameToForeground(looking: { false })
        XCTAssertTrue(model.isArriving)

        await model.select(model.days[1])
        XCTAssertFalse(model.isArriving)
        XCTAssertNotNil(rig.meter.last)
    }

    // MARK: A cold start

    /// Under the launch splash nothing shows: the arrival's motion, and so its end, wait for the lift.
    func testTheColdStartsArrivalPlaysFromTheLift() async throws {
        let rig = try await rig(loads: false)
        let model = rig.model
        model.setSplashCovers(true)
        await model.loadIfNeeded()
        XCTAssertEqual(model.scrollRequest, 1, "The launch's jump")
        XCTAssertTrue(model.isArriving)
        try await Task.sleep(for: .milliseconds(500))
        XCTAssertTrue(model.isArriving, "Its motion has not started")

        model.setSplashCovers(false)
        XCTAssertTrue(model.isArriving)
        await eventually { !model.isArriving }
        XCTAssertEqual(model.scrollRequest, 1)
        XCTAssertEqual(rig.meter.last?.turned, false)
    }

    /// Without motion (snapshots, the unit test host by default) an open holds nothing.
    func testWithoutMotionAnOpenHoldsNothing() async throws {
        let rig = try await rig(loads: false)
        let model = rig.model
        model.playsArrival = false
        await model.loadIfNeeded()
        XCTAssertFalse(model.isArriving)
        model.wentToBackground()
        rig.clock.advance(minutes: 11)
        await model.cameToForeground(looking: { false })
        XCTAssertFalse(model.isArriving)
        XCTAssertNil(rig.meter.last)
    }
}
