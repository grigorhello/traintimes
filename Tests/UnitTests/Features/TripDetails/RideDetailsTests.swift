import XCTest
@testable import TrainTimes

/// TT-172, TT-204: the ride display model through the demo ride's moments (Live-Ride-Lean), the ride strip, the "I'm on board" window
/// and the first-ride permission sheet, and Demo trains › Ride.
@MainActor
final class RideDetailsTests: XCTestCase {
    private let formatter = TimeFormatter(format: .twelveHour)

    private func t(_ hours: Int, _ minutes: Int, _ seconds: Int = 0) -> Date {
        DemoRideRig.time(hours, minutes, seconds)
    }

    private func details(_ rig: DemoRideRig) throws -> RideDetails {
        try XCTUnwrap(rig.onBoard.details(for: rig.key, formatter: formatter))
    }

    // MARK: The demo ride's moments (TT-204, D87: Live-Ride-Lean)

    func testRidingShowsYourStopAndTheMinutesToIt() async throws {
        let rig = await DemoRideRig.started()
        let ride = try details(rig)
        XCTAssertEqual(ride.moment, .riding)
        XCTAssertEqual(ride.kicker, "Clarkson in")
        XCTAssertFalse(ride.isClose, "Ink until your stop is next")
        XCTAssertEqual(ride.countdown, "11 min")
        XCTAssertNil(ride.late, "Nothing says On time")
        // The list ends at your stop; passed stops have no time; no " GO" on the names.
        XCTAssertEqual(ride.stops.map(\.id), ["UN", "EX", "MI", "LO", "PO", "CL"])
        XCTAssertEqual(ride.stops.last?.name, "Clarkson")
        // Six stations fit: every one shows, nothing folds (TT-271, D139).
        XCTAssertEqual(ride.rows.map(\.id), ["UN", "EX", "MI", "LO", "PO", "CL"])
        XCTAssertFalse(ride.folds)
        XCTAssertEqual(ride.stops.map(\.time), [nil, nil, nil, nil, "5:36 PM", "5:43 PM"])
        XCTAssertEqual(ride.stops.map(\.isDone), [true, true, true, true, false, false])
        XCTAssertEqual(ride.stops.map(\.isNext), [false, false, false, false, true, false])
        XCTAssertEqual(ride.stops.map(\.isYours), [false, false, false, false, false, true])
        XCTAssertFalse(ride.stops.contains(where: \.isLate))
        // Moving from Long Branch to Port Credit: that far along by the clock (TT-224, D106).
        let times = try XCTUnwrap(RideTimes(plan: rig.plan, state: try XCTUnwrap(rig.engine?.state)))
        XCTAssertEqual(ride.passed, 3)
        XCTAssertEqual(try XCTUnwrap(ride.trainPosition), 3 + times.fraction(from: 3, at: t(17, 32)), accuracy: 0.0001)
        XCTAssertTrue(ride.isMoving)
        XCTAssertEqual(ride.loop, RideMotion.movingLoop)
        XCTAssertFalse(ride.softensLastStretch)
        XCTAssertFalse(ride.isTinted)
        XCTAssertFalse(ride.pingsYourStop)
        XCTAssertEqual(ride.title, "5:13 PM train")
        XCTAssertEqual(ride.button, .end)
        XCTAssertEqual(ride.button.title, "End ride")
    }

    func testAtTheStopBeforeYoursYourStopIsNext() async throws {
        let rig = await DemoRideRig.started(at: t(17, 36, 20))
        let ride = try details(rig)
        XCTAssertEqual(ride.moment, .atStation)
        XCTAssertEqual(ride.kicker, "Clarkson is next")
        XCTAssertTrue(ride.isClose)
        XCTAssertEqual(ride.countdown, "7 min")
        XCTAssertEqual(ride.trainPosition, 4, "Standing at a station: on its dot")
        XCTAssertNil(ride.loop, "Nothing loops at a station")
        XCTAssertTrue(ride.yoursIsNext)
        XCTAssertTrue(ride.softensLastStretch)
        XCTAssertEqual(ride.stops.map(\.isDone), [true, true, true, true, true, false])
        XCTAssertEqual(ride.stops.map(\.time), [nil, nil, nil, nil, nil, "5:43 PM"])
        XCTAssertEqual(ride.stops.last?.isNext, true)
    }

    func testYourStopNextRingsYourStop() async throws {
        let rig = await DemoRideRig.started(at: t(17, 38))
        let ride = try details(rig)
        XCTAssertEqual(ride.moment, .yourStopNext)
        XCTAssertEqual(ride.kicker, "Clarkson is next")
        XCTAssertTrue(ride.isClose)
        XCTAssertEqual(ride.countdown, "5 min")
        XCTAssertTrue(ride.pingsYourStop)
        XCTAssertFalse(ride.isTinted)
    }

    func testArrivingTintsTheHero() async throws {
        let rig = await DemoRideRig.started(at: t(17, 42, 20))
        let ride = try details(rig)
        XCTAssertEqual(ride.moment, .arriving)
        XCTAssertEqual(ride.kicker, "Arriving at Clarkson")
        XCTAssertEqual(ride.countdown, "1 min")
        XCTAssertTrue(ride.isTinted)
        XCTAssertTrue(ride.pingsYourStop)
        let position = try XCTUnwrap(ride.trainPosition)
        XCTAssertGreaterThan(position, 4.5, "Most of the way from Port Credit to Clarkson by the clock")
        XCTAssertLessThan(position, 5, "Never on your stop's pin before it gets there")
        XCTAssertEqual(ride.loop, RideMotion.arrivingLoop, "The loop quickens in the last minute")
        XCTAssertTrue(ride.softensLastStretch)
    }

    func testAtYourStopItSaysNowAndShowsYourStopsTime() async throws {
        let rig = await DemoRideRig.started(at: t(17, 43, 5))
        let ride = try details(rig)
        XCTAssertEqual(ride.moment, .atYourStop)
        XCTAssertEqual(ride.kicker, "This is Clarkson")
        XCTAssertEqual(ride.countdown, "Now")
        XCTAssertNil(ride.late)
        XCTAssertNil(ride.trainPosition, "The tick takes the train's place")
        XCTAssertEqual(ride.rows.map(\.id), ["UN", "EX", "MI", "LO", "PO", "CL"], "No row moves at arrival")
        XCTAssertNil(ride.loop)
        XCTAssertFalse(ride.softensLastStretch)
        XCTAssertEqual(ride.railFill, 5)
        XCTAssertTrue(ride.isComplete)
        XCTAssertTrue(ride.isTinted)
        XCTAssertFalse(ride.pingsYourStop)
        XCTAssertEqual(ride.button, .done)
        XCTAssertEqual(ride.button.title, "Done")
        XCTAssertTrue(ride.stops.allSatisfy(\.isDone))
        XCTAssertEqual(ride.stops.map(\.time), [nil, nil, nil, nil, nil, "5:43 PM"])

        // Standing at your stop is not running late.
        rig.drive(to: t(17, 44, 50))
        XCTAssertNil(try details(rig).late)
    }

    func testTheRideEndsTwoMinutesAfterYourStopAndStaysCompleteInTheOpenSheetOnly() async throws {
        let rig = await DemoRideRig.started(at: t(17, 43, 5))
        XCTAssertNotNil(rig.onBoard.activeRide)
        let open = rig.tripDetails()
        rig.drive(to: t(17, 44, 50))
        XCTAssertEqual(rig.engine?.state?.phase, .atYourStop, "Still at your stop under 2 min after it")
        rig.drive(to: t(17, 45, 10))
        XCTAssertEqual(rig.engine?.state?.phase, .ended)
        XCTAssertNil(rig.onBoard.activeRide, "The strip goes")
        XCTAssertTrue(open.isRiding, "The open sheet still says Ride complete")
        XCTAssertEqual(open.rideDetails(formatter)?.moment, .atYourStop)

        let later = rig.tripDetails()
        XCTAssertFalse(later.isRiding, "Opened again later, the sheet shows the trip")
        XCTAssertNil(later.rideDetails(formatter))
    }

    // MARK: The arrival wish (TT-223, D103)

    func testTheWishTakesNowsPlaceFiveSecondsAfterYourStop() async throws {
        // Reached at 5:43:05 on the demo's 6x clock: 5 s are 30 s on it.
        let rig = await DemoRideRig.started(at: t(17, 43, 5))
        XCTAssertNil(try details(rig).wish)
        rig.drive(to: t(17, 43, 34))
        XCTAssertNil(try details(rig).wish, "Not yet")
        rig.drive(to: t(17, 43, 36))
        let ride = try details(rig)
        XCTAssertEqual(ride.wish, ArrivalWish(id: "enjoyEvening", period: .evening), "Friday 5:43 PM: the evening pool")
        XCTAssertEqual(ride.kicker, "This is Clarkson", "The kicker stays")
        XCTAssertEqual(rig.onBoard.strip(formatter: formatter)?.countdown, "Now", "Schedule's strip keeps Now")

        // Opened later in the ride, the wish is already there, the same one; it stays while the sheet closes itself.
        let later = rig.tripDetails()
        rig.drive(to: t(17, 44, 30))
        XCTAssertEqual(later.rideDetails(formatter)?.wish?.id, "enjoyEvening")
        rig.drive(to: t(17, 45, 10))
        XCTAssertEqual(rig.engine?.state?.phase, .ended)
        XCTAssertEqual(later.rideDetails(formatter)?.wish?.id, "enjoyEvening")
    }

    func testTwoRidesInARowNeverShowTheSameWish() async throws {
        let wishes = ArrivalWishes(defaults: .ephemeral(), haptics: FakeHaptics(), index: { _ in 0 })
        let first = await DemoRideRig.started(at: t(17, 43, 30), wishes: wishes)
        first.drive(to: t(17, 44, 10))
        XCTAssertEqual(try details(first).wish?.id, "enjoyEvening")
        let second = await DemoRideRig.started(at: t(17, 43, 30), wishes: wishes)
        second.drive(to: t(17, 44, 10))
        XCTAssertEqual(try details(second).wish?.id, "goodEvening")
    }

    func testTheWishSendsItsEventsWithDemo() async throws {
        let analytics = RecordingAnalytics.install()
        defer { Analytics.tracker = nil }
        let rig = await DemoRideRig.started(at: t(17, 43, 30))
        rig.drive(to: t(17, 44, 10))
        XCTAssertNotNil(try details(rig).wish)
        rig.onBoard.wishes.shown()
        rig.onBoard.wishes.closed(.done)
        let shown = try XCTUnwrap(analytics.events.first { $0.name == "arrival_wish_shown" })
        XCTAssertEqual(shown.properties["demo"], .bool(true))
        XCTAssertEqual(shown.properties["wish"], .string("enjoyEvening"))
        let closed = try XCTUnwrap(analytics.events.first { $0.name == "arrival_wish_closed" })
        XCTAssertEqual(closed.properties["close"], .string("done"))
        XCTAssertEqual(closed.properties["taps"], .int(0))
    }

    // MARK: Live data, the timetable, a late train

    private func plan() -> RidePlan { DemoRide.plan(on: DemoRideRig.day) }

    private func station(_ id: String) -> Station? {
        plan().stops.first { $0.station.id == id }?.station
    }

    func testALateTrainSaysHowLateAndMovesTheTimesAhead() throws {
        let state = RideState(
            phase: .riding, currentStop: nil, nextStop: station("PO"), stopsLeft: 2, minutesToYourStop: 13,
            expectedArrival: t(17, 48), source: .trainFeed, lastUpdate: t(17, 30)
        )
        let ride = try XCTUnwrap(RideDetails(plan: plan(), state: state, now: t(17, 32), formatter: formatter))
        XCTAssertEqual(ride.kicker, "Clarkson in")
        XCTAssertFalse(ride.isClose, "Late reads ink and amber, not green")
        XCTAssertEqual(ride.countdown, "16 min")
        XCTAssertEqual(ride.late, "5 min late")
        XCTAssertEqual(ride.stops.map(\.time), [nil, nil, nil, nil, "5:41 PM", "5:48 PM"])
        XCTAssertEqual(ride.stops.map(\.isLate), [false, false, false, false, true, true])
        // The timetable's times, struck under the expected ones, on the stops ahead only (TT-277, D145).
        XCTAssertEqual(ride.stops.map(\.scheduled), [nil, nil, nil, nil, "5:36 PM", "5:43 PM"])
    }

    func testStandingAtAStationLateOnlyTheStopsAheadCarryTheStruckTime() throws {
        let state = RideState(
            phase: .atStation, currentStop: station("LO"), nextStop: station("PO"), stopsLeft: 2, minutesToYourStop: 17,
            expectedArrival: t(17, 48), source: .trainFeed, lastUpdate: t(17, 30)
        )
        let ride = try XCTUnwrap(RideDetails(plan: plan(), state: state, now: t(17, 31), formatter: formatter))
        XCTAssertEqual(ride.late, "5 min late")
        XCTAssertEqual(ride.stops.map(\.scheduled), [nil, nil, nil, nil, "5:36 PM", "5:43 PM"], "Not on Long Branch, where it stands")
    }

    func testAtYourStopLateNothingIsStruck() throws {
        let state = RideState(
            phase: .atYourStop, currentStop: station("CL"), nextStop: nil, stopsLeft: 0, minutesToYourStop: 0,
            expectedArrival: t(17, 48), source: .trainFeed, lastUpdate: t(17, 48)
        )
        let ride = try XCTUnwrap(RideDetails(plan: plan(), state: state, now: t(17, 48, 10), formatter: formatter))
        XCTAssertNil(ride.late)
        XCTAssertEqual(ride.stops.last?.time, "5:48 PM")
        XCTAssertEqual(ride.stops.map(\.scheduled), [nil, nil, nil, nil, nil, nil])
    }

    func testTheStruckTimeIsLeftOutWhereBothTimesReadTheSame() throws {
        // 40 s late rounds to "1 min late", yet 5:43:40 PM still reads 5:43 PM.
        let state = RideState(
            phase: .riding, currentStop: nil, nextStop: station("PO"), stopsLeft: 2, minutesToYourStop: 12,
            expectedArrival: t(17, 43, 40), source: .trainFeed, lastUpdate: t(17, 30)
        )
        let ride = try XCTUnwrap(RideDetails(plan: plan(), state: state, now: t(17, 32), formatter: formatter))
        XCTAssertEqual(ride.late, "1 min late")
        XCTAssertEqual(ride.stops.map(\.scheduled), [nil, nil, nil, nil, nil, nil])
    }

    func testUnderAMinuteLateIsOnTime() throws {
        let state = RideState(
            phase: .riding, currentStop: nil, nextStop: station("PO"), stopsLeft: 2, minutesToYourStop: 11,
            expectedArrival: t(17, 43, 25), source: .trainFeed, lastUpdate: t(17, 30)
        )
        let ride = try XCTUnwrap(RideDetails(plan: plan(), state: state, now: t(17, 32), formatter: formatter))
        XCTAssertNil(ride.late)
        XCTAssertFalse(ride.stops.contains(where: \.isLate))
        XCTAssertFalse(ride.stops.contains { $0.scheduled != nil })
    }

    func testOnTheTimetableTheScreenIsTheSame() throws {
        let state = RideState(
            phase: .riding, currentStop: nil, nextStop: station("PO"), stopsLeft: 2, minutesToYourStop: 11,
            expectedArrival: t(17, 43), source: .timetable, lastUpdate: nil
        )
        let ride = try XCTUnwrap(RideDetails(plan: plan(), state: state, now: t(17, 32), formatter: formatter))
        XCTAssertEqual(ride.kicker, "Clarkson in")
        XCTAssertEqual(ride.countdown, "11 min")
        XCTAssertNil(ride.late)
    }

    // MARK: The rail on a long trip

    private func stops(_ count: Int) -> [RideDetails.Stop] {
        (0..<count).map { index in
            RideDetails.Stop(
                id: "S\(index)", index: index, name: "Stop \(index)", time: nil, isFirst: index == 0,
                isYours: index == count - 1, isDone: false, isNext: false, isLate: false
            )
        }
    }

    func testALongTripFoldsSoYourStopFits() {
        // Union to Kitchener-like, 12 stops, just left the boarding stop: the next two, a fold, your stop.
        XCTAssertEqual(RideDetails.rows(stops(12), passed: 0).map(\.id), ["S0", "S1", "S2", "fold.S2", "S11"])
        // Half way: the boarding stop, a fold, the last one passed, the next two, a fold, yours.
        XCTAssertEqual(
            RideDetails.rows(stops(12), passed: 5).map(\.id), ["S0", "fold.S0", "S5", "S6", "S7", "fold.S7", "S11"]
        )
        // Four or fewer ahead all show.
        XCTAssertEqual(RideDetails.rows(stops(12), passed: 7).map(\.id), ["S0", "fold.S0", "S7", "S8", "S9", "S10", "S11"])
        // At your stop: the boarding stop, a fold, yours.
        XCTAssertEqual(RideDetails.rows(stops(12), passed: 11).map(\.id), ["S0", "fold.S0", "S11"])
    }

    func testAFoldNeverHidesASingleStop() {
        // Eight stops, two passed: Stop 1 alone between the boarding stop and the last one passed shows.
        XCTAssertEqual(RideDetails.rows(stops(8), passed: 2).map(\.id), ["S0", "S1", "S2", "S3", "S4", "fold.S4", "S7"])
        XCTAssertEqual(RideDetails.rows(stops(2), passed: 0).map(\.id), ["S0", "S1"])
    }

    // MARK: Every stop, and the fold that opens (TT-271, D139)

    func testSevenRowsOrFewerNeverFold() {
        for count in 2...7 {
            for passed in 0..<count {
                XCTAssertEqual(RideDetails.rows(stops(count), passed: passed).map(\.id), stops(count).map(\.id))
            }
        }
        // Grigor's ride, Clarkson to Union: six stations, just left Clarkson.
        XCTAssertEqual(RideDetails.rows(stops(6), passed: 0).count, 6)
    }

    func testATapOpensEveryRowOfALongRideAndFoldsItAgain() throws {
        let long = try longRide(stops: 12)
        XCTAssertTrue(long.folds)
        XCTAssertTrue(long.rows(at: 0.4).contains { $0.id.hasPrefix("fold.") }, "Folded as before")
        XCTAssertEqual(long.rows(at: 0.4, open: true).map(\.id), long.stops.map(\.id), "Open: every stop, no fold")
        XCTAssertEqual(long.rows(at: 0.4, open: false), long.rows(at: 0.4), "A second tap folds it again")
        // The fold hides Stop 3 to Stop 10 just after the boarding stop: eight stops.
        XCTAssertEqual(long.foldedCount(at: 0.4), 8)
        // Open, the times ahead show on every stop, the passed one has none.
        let open = long.rows(at: 0.4, open: true).compactMap { row -> RideDetails.Stop? in
            if case .stop(let stop) = row { return stop }
            return nil
        }
        XCTAssertNil(open[0].time)
        XCTAssertTrue(open.dropFirst().allSatisfy { $0.time != nil })

        let short = try longRide(stops: 6)
        XCTAssertFalse(short.folds, "Nothing to open: the card is no button")
        XCTAssertEqual(short.rows(at: 0.4, open: true), short.rows(at: 0.4))
        XCTAssertEqual(short.foldedCount(at: 0.4), 0)
    }

    /// A ride of `count` stops a few minutes apart, 2 min after it left its first one.
    private func longRide(stops count: Int) throws -> RideDetails {
        let start = t(17, 0)
        let stops = (0..<count).map { index -> RidePlan.Stop in
            let time = start.addingTimeInterval(TimeInterval(index * 4 * 60))
            return RidePlan.Stop(station: Station(id: "S\(index)", name: "Stop \(index) GO"), arrival: time, departure: time)
        }
        let plan = RidePlan(stops: stops, track: nil)
        let state = RideState(
            phase: .riding, currentStop: nil, nextStop: stops[1].station, stopsLeft: count - 1, minutesToYourStop: 0,
            expectedArrival: stops[count - 1].arrival, source: .timetable, lastUpdate: t(17, 2)
        )
        return try XCTUnwrap(RideDetails(plan: plan, state: state, now: t(17, 2), formatter: formatter))
    }

    // MARK: The ride strip

    /// D93: one line, the ride screen's kicker and minutes.
    func testTheStripSaysTheRideScreensLine() async throws {
        let rig = await DemoRideRig.started()
        let strip = try XCTUnwrap(rig.onBoard.strip(formatter: formatter))
        XCTAssertEqual(strip.line, "Clarkson in")
        XCTAssertEqual(strip.countdown, "11 min")
        XCTAssertTrue(strip.isLive)

        rig.drive(to: t(17, 43, 5))
        let there = try XCTUnwrap(rig.onBoard.strip(formatter: formatter))
        XCTAssertEqual(there.line, "This is Clarkson")
        XCTAssertEqual(there.countdown, "Now")
    }

    func testEndRideEndsTheDemoRideAndTheStripGoes() async throws {
        let rig = await DemoRideRig.started()
        let model = rig.tripDetails()
        XCTAssertTrue(model.isRiding)
        XCTAssertNotNil(model.rideDetails(formatter))
        model.endRide()
        XCTAssertNil(rig.onBoard.activeRide)
        XCTAssertNil(rig.onBoard.strip(formatter: formatter))
        XCTAssertFalse(model.isRiding, "Ended by the rider: the sheet goes back to the trip")
    }

    // MARK: Demo trains › Ride

    func testTheDemoPlaysOnItsOwnEngineAndStopsWhenTurnedOff() async throws {
        let rig = await DemoRideRig.started()
        XCTAssertNotNil(rig.onBoard.demo)
        XCTAssertEqual(rig.onBoard.activeRide, DemoRide.ride(on: DemoRideRig.day))
        XCTAssertFalse(rig.onBoard.canStart, "No real ride starts while the demo plays")
        let route = await rig.onBoard.rideRoute(stations: NoStations())
        XCTAssertEqual(route?.from.id, "UN")
        XCTAssertEqual(route?.to.id, "CL")
        XCTAssertEqual(route?.line?.id, "LW")

        await rig.onBoard.setDemo(false)
        XCTAssertNil(rig.onBoard.demo)
        XCTAssertNil(rig.onBoard.activeRide)
    }

    func testTheDemoRunsSixTimesAsFastFrom532() {
        let start = Date(timeIntervalSince1970: 1_800_000_000)
        let clock = DemoRideClock(start: t(17, 32), realStart: start, speed: DemoRide.speed)
        XCTAssertEqual(clock.start, t(17, 32))
        XCTAssertEqual(DemoRide.speed, 6)
        let demo = plan()
        XCTAssertEqual(demo.stops.map(\.station.id), ["UN", "EX", "MI", "LO", "PO", "CL"])
        XCTAssertEqual(demo.stops.first?.departure, t(17, 13))
        XCTAssertEqual(demo.stops.last?.arrival, t(17, 43))
        // Standing at Port Credit for 40 s, then at an even speed to Clarkson.
        let distances = demo.track?.stopDistances ?? []
        XCTAssertEqual(distances.count, 6)
        XCTAssertEqual(DemoRide.along(at: t(17, 36, 20), plan: demo), distances[4], accuracy: 0.001)
        XCTAssertEqual(DemoRide.along(at: t(17, 50), plan: demo), distances[5], accuracy: 0.001)
    }

    // MARK: "I'm on board"

    func testTheWindowOpens20MinutesBeforeDepartureAndClosesOnArrival() {
        let departure = t(17, 13), arrival = t(17, 43)
        XCTAssertFalse(TripDetailsViewModel.isInBoardingWindow(departure: departure, arrival: arrival, now: t(16, 52, 59)))
        XCTAssertTrue(TripDetailsViewModel.isInBoardingWindow(departure: departure, arrival: arrival, now: t(16, 53)))
        XCTAssertTrue(TripDetailsViewModel.isInBoardingWindow(departure: departure, arrival: arrival, now: t(17, 42, 59)))
        XCTAssertFalse(TripDetailsViewModel.isInBoardingWindow(departure: departure, arrival: arrival, now: t(17, 43)))
    }

    func testTheButtonShowsInTheWindowOnly() async throws {
        // 7:32 AM train, Oakville 7:32 to Union 8:12: 11 min before, and long before.
        let inWindow = try await TripDetailsViewModel.onBoardFixture()
        XCTAssertTrue(inWindow.showsOnBoardButton)
        XCTAssertFalse(inWindow.isRiding)
        let early = try await TripDetailsViewModel.onBoardFixture(minutesLater: -30)
        XCTAssertFalse(early.showsOnBoardButton)
    }

    func testWithoutOnBoardTheSheetHasNoButton() async throws {
        let model = try await TripDetailsViewModel.loadedFixture()
        XCTAssertFalse(model.showsOnBoardButton)
        XCTAssertNil(model.rideDetails(formatter))
    }

    func testTheFirstRideShowsTheSheetThenAsksOnStart() async throws {
        let location = FakeLocation()
        let model = try await TripDetailsViewModel.onBoardFixture(location: location)
        XCTAssertTrue(model.needsLocationIntro, "Not asked yet: the app's sheet comes first")
        XCTAssertEqual(location.requests, 0, "Showing the button or the sheet asks nothing")

        let started = await model.startRide()
        XCTAssertTrue(started)
        XCTAssertEqual(location.requests, 1, "Continue goes on to the iOS prompt")
        XCTAssertFalse(model.needsLocationIntro)
        XCTAssertTrue(model.isRiding)
        XCTAssertFalse(model.showsOnBoardButton)
        XCTAssertNotNil(model.rideDetails(formatter))
        XCTAssertEqual(model.onBoard?.route, model.route)
        XCTAssertFalse(model.ridesInPlace, "started from the journey card: the rows rise (TT-172)")
    }

    func testOnceAnsweredTheButtonStartsWithoutTheSheet() async throws {
        let model = try await TripDetailsViewModel.onBoardFixture(location: FakeLocation(authorized: true))
        XCTAssertFalse(model.needsLocationIntro)
    }
}

/// No stations: the demo's route does not need them.
private struct NoStations: StationRepository {
    func stations() async throws -> [Station] { [] }
    func route(from: Station, to: Station) async throws -> Route { Route(from: from, to: to, line: nil) }
}
