import XCTest
@testable import TrainTimes

/// Automatic direction's look (TT-234, D116; the trains first, TT-235), driven as `ScheduleView` drives it: the scene on every change, the
/// readings as the reader hands them over, touches, the background and the return. The route is Oakville to Union, so
/// a reading at Union is the rider at the To end. Times the look counts are passed in: a test that wants an answer in
/// time gives the look a long quick time, one that wants it late a short one.
@MainActor
final class DirectionLookTests: XCTestCase {
    private let route = DirectionFixtures.route
    /// 8:00 AM on Thu Nov 19, Toronto.
    private let morning = ServiceDay(year: 2026, month: 11, day: 19).date(hour: 8, minute: 0)
    /// 5:30 PM the same day.
    private let evening = ServiceDay(year: 2026, month: 11, day: 19).date(hour: 17, minute: 30)

    /// Union to Oakville: the route after a turn.
    private var turned: Route { Route(from: route.to, to: route.from, line: route.line) }
    /// Clarkson to Union: another route the rider may pick.
    private var picked: Route { Route(from: Station(id: "CL", name: "Clarkson GO"), to: route.to, line: route.line) }

    /// Schedule in front on Today with nothing over it.
    private var front: DirectionLook.Scene { DirectionLook.Scene(isActive: true, isInFront: true) }
    /// The same under the launch splash.
    private var underSplash: DirectionLook.Scene {
        DirectionLook.Scene(isActive: true, isInFront: true, launchCovers: true)
    }
    /// The scene no longer active: Control Centre, an iOS prompt.
    private var inactive: DirectionLook.Scene { DirectionLook.Scene(isActive: false, isInFront: true) }
    /// Something over Schedule while the scene stays active: a sheet of the app's, something of Schedule's own, a
    /// bell's capsule.
    private var covers: [DirectionLook.Scene] {
        [
            DirectionLook.Scene(isActive: true, isInFront: false),
            DirectionLook.Scene(isActive: true, isInFront: true, isBusy: true),
            DirectionLook.Scene(isActive: true, isInFront: true, hasBellCapsule: true),
        ]
    }

    private var atUnion: DirectionReading { DirectionFixtures.reading(at: DirectionFixtures.unionPlace) }
    private var atOakville: DirectionReading { DirectionFixtures.reading(at: DirectionFixtures.oakvillePlace) }
    /// Half way between the two stations, 16 km from each.
    private var middle: GeoPoint {
        let oakville = DirectionFixtures.oakvillePlace
        let union = DirectionFixtures.unionPlace
        return GeoPoint(
            latitude: (oakville.latitude + union.latitude) / 2, longitude: (oakville.longitude + union.longitude) / 2
        )
    }
    /// In between, wherever in its small circle the phone is.
    private var inBetween: DirectionReading { DirectionFixtures.reading(at: middle) }
    /// Barrie, 104 km from Oakville and 86 km from Union: far from both.
    private var farFromBoth: DirectionReading {
        DirectionFixtures.reading(at: GeoPoint(latitude: 44.389, longitude: -79.69))
    }
    /// Circles too wide to tell: at Union within 14 km, which reaches in between; at Union 400 s ago, which 42 m for
    /// each second makes wider still; and in between within 5 km, which reaches Union's end.
    private var tooWide: [DirectionReading] {
        [
            DirectionFixtures.reading(at: DirectionFixtures.unionPlace, radius: 14_000),
            DirectionFixtures.reading(at: DirectionFixtures.unionPlace, age: 400),
            DirectionFixtures.reading(at: middle, radius: 5_000),
        ]
    }

    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    // MARK: Helpers

    /// Waits for what the look does in its own tasks: the station list, the turn, a capsule.
    private func eventually(_ condition: () -> Bool, file: StaticString = #filePath, line: UInt = #line) async {
        for _ in 0..<500 {
            if condition() { return }
            try? await Task.sleep(for: .milliseconds(10))
        }
        XCTFail("Timed out", file: file, line: line)
    }

    /// Long enough for the look's tasks and its short timers to have run, before a check that nothing happened.
    private func pause() async {
        try? await Task.sleep(for: .milliseconds(200))
    }

    /// A look at the To station that turns the route, up to its "Now from Union" capsule.
    private func turnAtUnion(_ rig: Rig, file: StaticString = #filePath, line: UInt = #line) async {
        rig.look.update(front)
        rig.location.send(atUnion)
        await eventually({ rig.schedule.turnCount == 1 && rig.capsule == .turned(station: "Union") }, file: file, line: line)
    }

    /// A look whose answer comes after a touch, up to its "Trains from Union?" capsule.
    private func askAtUnion(_ rig: Rig, file: StaticString = #filePath, line: UInt = #line) async {
        rig.look.update(front)
        rig.look.touched()
        rig.location.send(atUnion)
        await eventually({ rig.capsule == .asks(station: "Union") }, file: file, line: line)
    }

    // MARK: The gates

    /// The launch where the welcome sets the first route has no look; the next visit has one.
    func testNoLookInTheLaunchThatBeganWithoutARoute() {
        let rig = Rig(route: nil, now: evening)
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .nothing(.noRoute))

        let welcomed = Rig(route: nil, now: evening)
        welcomed.schedule.route = route
        welcomed.look.update(front)
        XCTAssertEqual(welcomed.outcome, .nothing(.noRoute))
        XCTAssertEqual(welcomed.look.lastLook?.waited, 0)
        XCTAssertEqual(welcomed.location.starts, 0)
        XCTAssertFalse(welcomed.look.isLooking)

        welcomed.look.wentToBackground()
        welcomed.look.update(front)
        XCTAssertEqual(welcomed.location.starts, 1)
        XCTAssertTrue(welcomed.look.isLooking)
    }

    func testNoLookWhileTheRiderTurnedItOff() {
        let rig = Rig(now: evening)
        XCTAssertTrue(rig.look.isOn)
        rig.store.isOff = true
        XCTAssertFalse(rig.look.isOn)

        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .nothing(.off))
        XCTAssertEqual(rig.location.starts, 0)
        XCTAssertEqual(rig.location.requests, 0)
    }

    /// Location not asked yet, refused or with no reader: no look, and the look never asks.
    func testNoLookWithoutLocationAndTheLookNeverAsks() {
        for permission in [DirectionPermission.notAsked, .refused, .unavailable] {
            let rig = Rig(permission: permission, now: evening)
            XCTAssertFalse(rig.look.isOn, "\(permission)")
            rig.look.update(front)
            XCTAssertEqual(rig.outcome, .nothing(.off), "\(permission)")
            XCTAssertEqual(rig.location.starts, 0, "\(permission)")
            XCTAssertEqual(rig.location.requests, 0, "\(permission)")
            XCTAssertEqual(rig.location.permission, permission, "the prompt would have changed it")
        }
    }

    func testNoLookWithPreciseLocationOff() {
        let rig = Rig(isPrecise: false, now: evening)
        XCTAssertFalse(rig.look.isOn)
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .nothing(.off))
        XCTAssertEqual(rig.location.starts, 0)
        XCTAssertEqual(rig.location.requests, 0)
    }

    /// The permission is read right before each start: Allow Once can run out between two visits.
    func testThePermissionIsReadBeforeEachStart() {
        let rig = Rig(now: evening)
        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 1)

        rig.look.wentToBackground()
        rig.location.permission = .notAsked
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .nothing(.off))
        XCTAssertEqual(rig.location.starts, 1)

        rig.look.wentToBackground()
        rig.location.permission = .allowed
        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 2)
        XCTAssertEqual(rig.location.requests, 0)
    }

    /// During a ride, or while one is saved on device and not restored yet.
    func testNoLookWhileARideIsHeld() {
        let rig = Rig(now: evening)
        rig.ride.holdsRide = true
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .nothing(.riding))
        XCTAssertEqual(rig.location.starts, 0)
    }

    /// A route chosen by hand is kept until the app has been out of view for more than 10 min.
    func testAChoiceByHandHoldsUntilMoreThan10MinOutOfView() {
        let rig = Rig(now: evening)
        rig.look.chose(route, by: .byHand)
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .nothing(.chosenByHand))
        XCTAssertEqual(rig.location.starts, 0)

        rig.look.wentToBackground()
        rig.clock.advance(minutes: 10)
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .nothing(.chosenByHand))
        XCTAssertEqual(rig.location.starts, 0, "10 min out of view")

        rig.look.wentToBackground()
        rig.clock.advance(minutes: 11)
        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 1, "more than 10 min out of view")
        XCTAssertTrue(rig.look.isLooking)
    }

    /// After Undo the route is not turned between those two stations for an hour, whichever way it points.
    func testTheUndoHourHoldsTheLook() {
        let rig = Rig(now: evening)
        rig.store.startUndoHour(for: turned, at: rig.clock.now)
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .nothing(.undone))
        XCTAssertEqual(rig.location.starts, 0)

        rig.look.wentToBackground()
        rig.clock.advance(minutes: 59)
        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 0)

        rig.look.wentToBackground()
        rig.clock.advance(minutes: 1)
        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 1, "the hour is over")
    }

    func testTheLookWaitsForToday() {
        let rig = Rig(now: evening)
        rig.schedule.isToday = false
        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 0)
        XCTAssertNil(rig.look.lastLook)

        rig.schedule.isToday = true
        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 1)
    }

    /// With something over Schedule, or the scene not active yet, the look starts once that is gone.
    func testTheLookWaitsUntilNothingIsOverSchedule() {
        for cover in covers + [inactive] {
            let rig = Rig(now: evening)
            rig.look.update(cover)
            XCTAssertEqual(rig.location.starts, 0, "\(cover)")
            XCTAssertFalse(rig.look.isLooking, "\(cover)")
            XCTAssertNil(rig.look.lastLook, "\(cover)")

            rig.look.update(front)
            XCTAssertEqual(rig.location.starts, 1, "\(cover)")
            XCTAssertTrue(rig.look.isLooking, "\(cover)")
            XCTAssertTrue(rig.location.isReading, "\(cover)")
        }
    }

    // MARK: One look per visit

    /// One look per visit, whatever opens and closes over Schedule; back from the background is a new visit.
    func testOneLookPerVisit() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.location.send(atOakville)
        await eventually { rig.outcome == .nothing(.alreadyCloser) }

        for cover in covers + [inactive] {
            rig.look.update(cover)
            rig.look.update(front)
        }
        XCTAssertEqual(rig.location.starts, 1)

        rig.look.wentToBackground()
        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 2)
        XCTAssertTrue(rig.look.isLooking)
    }

    /// A new visit cancels a look still running: the reader stops and a reading on its way is not heard.
    func testTheBackgroundEndsARunningLook() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.wentToBackground()

        XCTAssertFalse(rig.look.isLooking)
        XCTAssertFalse(rig.location.isReading)
        XCTAssertEqual(rig.outcome, .nothing(.left))
        rig.location.send(atUnion)
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertNil(rig.capsule)
    }

    /// The scene leaving active stops the look, and coming back from inactive is not a new visit.
    func testLeavingActiveStopsTheLook() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.update(inactive)

        XCTAssertFalse(rig.look.isLooking)
        XCTAssertFalse(rig.location.isReading)
        XCTAssertEqual(rig.location.stops, 1)
        XCTAssertEqual(rig.outcome, .nothing(.left))

        rig.look.update(front)
        await pause()
        XCTAssertEqual(rig.location.starts, 1)
        XCTAssertEqual(rig.schedule.turnCount, 0)
    }

    // MARK: Turn or ask

    /// An answer in time turns the route: silent, and "Now from Union" comes after the capsule's delay.
    func testAnAnswerInTimeTurnsTheRoute() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        XCTAssertTrue(rig.look.isLooking)
        XCTAssertTrue(rig.location.isReading)

        let sent = ContinuousClock.now
        rig.location.send(atUnion)
        await eventually { rig.schedule.turnCount == 1 }
        XCTAssertEqual(rig.schedule.route, turned)
        XCTAssertEqual(rig.outcome, .turn)
        XCTAssertFalse(rig.look.isLooking)
        XCTAssertFalse(rig.location.isReading)

        await eventually { rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .turned(station: "Union"))
        XCTAssertGreaterThanOrEqual(ContinuousClock.now - sent, rig.capsuleDelay)
        XCTAssertTrue(rig.haptics.played.isEmpty, "the turn is silent")
        XCTAssertEqual(rig.location.requests, 0)
        XCTAssertFalse(rig.store.holdsChoice(at: rig.clock.now), "the app's turn is not the rider's choice")
        XCTAssertNil(rig.store.morningWay)
    }

    /// A reading comes with its radius and its age: a fresh enough one still gives the answer.
    func testAReadingWithAnAgeStillAnswers() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.location.send(DirectionFixtures.reading(at: DirectionFixtures.unionPlace, radius: 65, age: 12))
        await eventually { rig.schedule.turnCount == 1 }
        XCTAssertEqual(rig.outcome, .turn)
    }

    /// The places come from the station list by id: the saved route carries none.
    func testThePlacesComeFromTheStationList() async {
        let saved = Route(
            from: Station(id: "OA", name: "Oakville GO"), to: Station(id: "UN", name: "Union Station"), line: nil
        )
        XCTAssertNil(saved.from.place)
        let rig = Rig(route: saved, now: evening)
        rig.look.update(front)
        rig.location.send(atUnion)
        await eventually { rig.schedule.turnCount == 1 }
        XCTAssertEqual(rig.schedule.route?.from.id, "UN")
    }

    /// No place for one of the two stations, or no station list yet: no look.
    func testNoPlacesNoLook() async {
        let unplaced = PlacedDirectionStations(list: [DirectionFixtures.oakville, Station(id: "UN", name: "Union Station")])
        let stationLists: [any StationRepository] = [unplaced, PlacedDirectionStations(list: []), FailingStations()]
        for stations in stationLists {
            let rig = Rig(stations: stations, now: evening)
            rig.look.update(front)
            rig.location.send(atUnion)
            await eventually { rig.outcome == .nothing(.noPlaces) }
            XCTAssertFalse(rig.look.isLooking)
            XCTAssertFalse(rig.location.isReading)
            XCTAssertEqual(rig.schedule.turnCount, 0)
            XCTAssertNil(rig.capsule)
        }
    }

    /// From is already the closer station: nothing changes and nothing is said.
    func testFromAlreadyCloserSaysNothing() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.location.send(atOakville)
        await eventually { rig.outcome == .nothing(.alreadyCloser) }

        XCTAssertFalse(rig.look.isLooking)
        XCTAssertFalse(rig.location.isReading)
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertEqual(rig.schedule.route, route)
        XCTAssertNil(rig.capsule)
        XCTAssertTrue(rig.haptics.played.isEmpty)
    }

    /// In between the two stations or far from both, wherever in its circle the phone is, is an answer: the look ends
    /// at once with nothing changed and nothing said, and a later reading is not heard.
    func testInBetweenOrFarFromBothEndsTheLook() async {
        for reading in [inBetween, farFromBoth] {
            let rig = Rig(now: evening)
            rig.look.update(front)
            rig.location.send(reading)
            await eventually { rig.outcome == .nothing(.inBetween) }
            XCTAssertFalse(rig.look.isLooking)
            XCTAssertFalse(rig.location.isReading)
            XCTAssertEqual(rig.location.stops, 1)

            rig.location.send(atUnion)
            rig.look.update(front)
            await pause()
            XCTAssertEqual(rig.location.starts, 1, "one look per visit")
            XCTAssertEqual(rig.schedule.turnCount, 0)
            XCTAssertEqual(rig.schedule.route, route)
            XCTAssertNil(rig.capsule)
            XCTAssertTrue(rig.haptics.played.isEmpty)
        }
    }

    /// A circle too wide to tell (a rough reading, an old one, a rough one in between) is skipped: the reader waits for
    /// the next, and a later good reading decides.
    func testAReadingTooWideToTellWaitsForTheNext() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        // The places are read in the look's own task: once they are in, each reading is judged as it comes.
        await pause()
        for reading in tooWide {
            rig.location.send(reading)
            XCTAssertTrue(rig.look.isLooking, "\(reading)")
            XCTAssertTrue(rig.location.isReading, "\(reading)")
        }
        await pause()
        XCTAssertTrue(rig.look.isLooking)
        XCTAssertTrue(rig.location.isReading)
        XCTAssertNil(rig.look.lastLook)
        XCTAssertEqual(rig.schedule.turnCount, 0)

        rig.location.send(atUnion)
        await eventually { rig.schedule.turnCount == 1 }
        XCTAssertEqual(rig.outcome, .turn)
    }

    /// Back in the app, an answer after the quick time asks: nothing moves, and the capsule offers the switch.
    func testAnAnswerAfterTheQuickTimeAsks() async {
        let rig = Rig(now: evening, quick: .milliseconds(20))
        rig.look.update(front)
        rig.look.wentToBackground()

        // Schedule waits for the look's decision; with no answer it gets a no once the quick time has passed.
        let didTurn = await rig.look.cameBack(front)
        XCTAssertFalse(didTurn)
        XCTAssertTrue(rig.look.isLooking, "the reader goes on until its limit")

        rig.location.send(atUnion)
        await eventually { rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
        XCTAssertEqual(rig.outcome, .ask)
        XCTAssertFalse(rig.location.isReading)
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertEqual(rig.schedule.route, route)
        XCTAssertTrue(rig.haptics.played.isEmpty)
    }

    /// Where no splash plays, a cold start follows the coming-back rule: the quick time counts from the look's start.
    func testAColdStartWithNoSplashFollowsTheQuickRule() async {
        let rig = Rig(now: evening, quick: .zero, playsSplash: false)
        rig.look.update(front)
        await pause()

        rig.location.send(atUnion)
        await eventually { rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
        XCTAssertEqual(rig.schedule.turnCount, 0)
    }

    /// A drag or a tap on Schedule means the rider is reading: the answer asks, however soon it comes.
    func testATouchBeforeTheAnswerAsks() async {
        let rig = Rig(now: evening)
        rig.look.touched()
        rig.look.update(front)
        rig.look.touched()
        rig.location.send(atUnion)

        await eventually { rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
        XCTAssertEqual(rig.outcome, .ask)
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0)
    }

    /// A cold start under the splash may turn until the splash lifts, however long that takes, and its capsule waits
    /// for the lift.
    func testAColdStartUnderTheSplashMayTurnUntilItLifts() async {
        let rig = Rig(now: evening, quick: .zero, playsSplash: true)
        rig.look.update(underSplash)
        // Longer than the quick time, which does not count under the splash.
        await pause()

        rig.location.send(atUnion)
        await eventually { rig.schedule.turnCount == 1 }
        XCTAssertEqual(rig.schedule.route, turned)
        XCTAssertEqual(rig.outcome, .turn)

        await pause()
        XCTAssertNil(rig.capsule, "the capsule waits under the splash")

        let lifted = ContinuousClock.now
        rig.look.update(front)
        await eventually { rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .turned(station: "Union"))
        XCTAssertGreaterThanOrEqual(ContinuousClock.now - lifted, rig.capsuleDelay)
    }

    /// Once the splash has lifted the trains can be read: an answer from then on asks.
    func testAnAnswerAfterTheSplashLiftsAsks() async {
        let rig = Rig(now: evening, playsSplash: true)
        rig.look.update(underSplash)
        rig.look.update(front)
        XCTAssertTrue(rig.look.isLooking, "the same look goes on")
        XCTAssertEqual(rig.location.starts, 1)

        rig.location.send(atUnion)
        await eventually { rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
        XCTAssertEqual(rig.schedule.turnCount, 0)
    }

    /// A question decided while the splash still covers Schedule (the rider may be on the train) is not drawn under
    /// it: it waits for the lift, as "Now from Union" does, and nothing has moved.
    func testAQuestionDecidedUnderTheSplashWaitsForTheLift() async {
        let shape = TrackShape(points: [DirectionFixtures.oakvillePlace, DirectionFixtures.unionPlace])
        let rails = DirectionRule.Track(shape: shape, along: ["OA": 0, "UN": shape.length])
        let rig = Rig(now: evening, track: { _, _ in rails }, playsSplash: true)
        rig.look.update(underSplash)
        rig.location.send(DirectionFixtures.reading(at: shape.point(at: shape.length - 5_000)))
        await eventually { rig.outcome == .ask }
        XCTAssertFalse(rig.look.isLooking)
        XCTAssertFalse(rig.location.isReading)

        await pause()
        XCTAssertNil(rig.capsule, "the question waits under the splash")
        XCTAssertEqual(rig.schedule.turnCount, 0)

        rig.look.update(front)
        await eventually { rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertEqual(rig.schedule.route, route)
        XCTAssertEqual(rig.location.starts, 1, "the lift starts no second look")
    }

    /// The same for an answer after a touch under the splash, and the question is shown once only: a later change of
    /// the scene does not bring it back.
    func testAQuestionHeldForTheLiftIsShownOnce() async {
        let rig = Rig(now: evening, playsSplash: true)
        rig.look.update(underSplash)
        rig.look.touched()
        rig.location.send(atUnion)
        await eventually { rig.outcome == .ask }
        await pause()
        XCTAssertNil(rig.capsule)

        rig.look.update(front)
        await eventually { rig.capsule == .asks(station: "Union") }
        rig.look.capsule.dismiss()

        for cover in covers {
            rig.look.update(cover)
            rig.look.update(front)
        }
        await pause()
        XCTAssertNil(rig.capsule)
        XCTAssertEqual(rig.schedule.turnCount, 0)
    }

    /// After the limit the reader stops and that visit is over, with nothing said: no reading gave an answer.
    func testTheLimitStopsTheReaderWithNothing() async {
        let rig = Rig(now: evening, limit: .milliseconds(50))
        rig.look.update(front)
        rig.location.send(tooWide[0])
        await eventually { rig.outcome == .nothing(.noReading) }

        XCTAssertFalse(rig.look.isLooking)
        XCTAssertFalse(rig.location.isReading)
        XCTAssertEqual(rig.location.stops, 1)
        XCTAssertGreaterThan(rig.look.lastLook?.waited ?? 0, 0)

        rig.location.send(atUnion)
        rig.look.update(front)
        await pause()
        XCTAssertEqual(rig.location.starts, 1)
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertNil(rig.capsule)
    }

    /// An answer that comes while something has opened over Schedule, or while a bell's capsule is up, is dropped:
    /// no turn, no question, and no second look when it is gone.
    func testAnAnswerWhileSomethingIsOverScheduleIsDropped() async {
        for touches in [false, true] {
            for cover in covers {
                let rig = Rig(now: evening)
                rig.look.update(front)
                if touches { rig.look.touched() }
                rig.look.update(cover)
                XCTAssertTrue(rig.look.isLooking, "the look goes on while the scene is active")

                rig.location.send(atUnion)
                await eventually { rig.outcome == .nothing(.covered) }
                XCTAssertFalse(rig.location.isReading, "\(cover)")

                rig.look.update(front)
                await pause()
                XCTAssertEqual(rig.location.starts, 1, "\(cover)")
                XCTAssertEqual(rig.schedule.turnCount, 0, "\(cover)")
                XCTAssertNil(rig.capsule, "\(cover)")
            }
        }
    }

    /// The same when the day or the route changed under the look.
    func testAnAnswerForAnotherDayOrRouteIsDropped() async {
        let otherDay = Rig(now: evening)
        otherDay.look.update(front)
        otherDay.schedule.isToday = false
        otherDay.location.send(atUnion)
        await eventually { otherDay.outcome == .nothing(.covered) }

        let otherRoute = Rig(now: evening)
        otherRoute.look.update(front)
        otherRoute.schedule.route = picked
        otherRoute.location.send(atUnion)
        await eventually { otherRoute.outcome == .nothing(.covered) }

        await pause()
        XCTAssertEqual(otherDay.schedule.turnCount, 0)
        XCTAssertNil(otherDay.capsule)
        XCTAssertEqual(otherRoute.schedule.turnCount, 0)
        XCTAssertEqual(otherRoute.schedule.route, picked)
        XCTAssertNil(otherRoute.capsule)
    }

    /// On the track well before the station the rider may be on the train: the look asks, even with the answer in time.
    func testMaybeOnTheTrainAsks() async {
        let shape = TrackShape(points: [DirectionFixtures.oakvillePlace, DirectionFixtures.unionPlace])
        let rails = DirectionRule.Track(shape: shape, along: ["OA": 0, "UN": shape.length])

        let riding = Rig(now: evening, track: { _, _ in rails })
        riding.look.update(front)
        riding.location.send(DirectionFixtures.reading(at: shape.point(at: shape.length - 5_000)))
        await eventually { riding.capsule != nil }
        XCTAssertEqual(riding.capsule, .asks(station: "Union"))
        XCTAssertEqual(riding.outcome, .ask)
        XCTAssertEqual(riding.schedule.turnCount, 0)

        // At the station the same track lets the route turn.
        let arrived = Rig(now: evening, track: { _, _ in rails })
        arrived.look.update(front)
        arrived.location.send(atUnion)
        await eventually { arrived.schedule.turnCount == 1 }
    }

    // MARK: Coming back

    /// Schedule awaits the look on a return: true when the route turned in time, so the turn is the one arrival.
    func testComingBackReturnsTrueWhenTheRouteTurnsInTime() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.wentToBackground()

        let back = ComingBack(to: rig.look, front)
        await eventually { rig.location.isReading }
        XCTAssertNil(back.didTurn, "Schedule waits for the look")
        rig.location.send(atUnion)
        await eventually { back.didTurn != nil }

        XCTAssertEqual(back.didTurn, true)
        await eventually { rig.schedule.turnCount == 1 }
        XCTAssertEqual(rig.schedule.route, turned)
    }

    /// Schedule's own scene update usually reaches the look first and starts it: the wait joins that look.
    func testComingBackJoinsTheLookTheSceneUpdateStarted() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.wentToBackground()

        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 2)
        let back = ComingBack(to: rig.look, front)
        await pause()
        XCTAssertNil(back.didTurn, "Schedule waits for the look")
        XCTAssertEqual(rig.location.starts, 2, "the same look")

        rig.location.send(atUnion)
        await eventually { back.didTurn != nil }
        XCTAssertEqual(back.didTurn, true)
        await eventually { rig.schedule.turnCount == 1 }
    }

    /// False as soon as the look ends with nothing to do: From is already the closer station, or the rider is in
    /// between.
    func testComingBackReturnsFalseWhenTheLookEndsWithNothing() async {
        let answers: [(DirectionReading, DirectionRule.Reason)] = [
            (atOakville, .alreadyCloser), (inBetween, .inBetween),
        ]
        for (reading, reason) in answers {
            let rig = Rig(now: evening)
            rig.look.update(front)
            rig.look.wentToBackground()

            let back = ComingBack(to: rig.look, front)
            await eventually { rig.location.isReading }
            rig.location.send(reading)
            await eventually { back.didTurn != nil }

            XCTAssertEqual(back.didTurn, false, "\(reason)")
            XCTAssertEqual(rig.outcome, .nothing(reason))
            XCTAssertEqual(rig.schedule.turnCount, 0, "\(reason)")
        }
    }

    /// A reading too wide to tell is no answer: Schedule goes on waiting, and the next reading ends the wait.
    func testComingBackWaitsThroughAReadingTooWideToTell() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.wentToBackground()

        let back = ComingBack(to: rig.look, front)
        await eventually { rig.location.isReading }
        rig.location.send(tooWide[0])
        await pause()
        XCTAssertNil(back.didTurn, "Schedule still waits")
        XCTAssertTrue(rig.look.isLooking)

        rig.location.send(atUnion)
        await eventually { back.didTurn != nil }
        XCTAssertEqual(back.didTurn, true)
    }

    /// False at once when there is no look to wait for.
    func testComingBackDoesNotWaitWithNoLook() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.wentToBackground()
        rig.store.isOff = true

        let didTurn = await rig.look.cameBack(front)
        XCTAssertFalse(didTurn)
        XCTAssertEqual(rig.outcome, .nothing(.off))
        XCTAssertEqual(rig.location.starts, 1)
    }

    /// The cold start does not wait: its look runs under the splash, or beside the first load.
    func testTheColdStartDoesNotWait() async {
        let rig = Rig(now: evening, quick: .seconds(60))
        let began = ContinuousClock.now
        let didTurn = await rig.look.cameBack(front)

        XCTAssertFalse(didTurn)
        XCTAssertTrue(rig.look.isLooking)
        XCTAssertLessThan(ContinuousClock.now - began, .seconds(30))
    }

    /// A touch ends the wait: from there the answer can only ask.
    func testATouchEndsTheWait() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.wentToBackground()

        let back = ComingBack(to: rig.look, front)
        await eventually { rig.location.isReading }
        rig.look.touched()
        await eventually { back.didTurn != nil }

        XCTAssertEqual(back.didTurn, false)
        XCTAssertTrue(rig.look.isLooking)
    }

    /// A widget's route link that changes the route while Schedule waits: the look starts again for the new route and
    /// Schedule goes on waiting, until the new look answers.
    func testAWidgetsRouteWhileScheduleWaitsKeepsItWaiting() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.wentToBackground()

        let back = ComingBack(to: rig.look, front)
        await eventually { rig.location.isReading }
        XCTAssertEqual(rig.location.starts, 2)

        rig.schedule.route = turned
        rig.look.chose(turned, by: .widgetRoute)
        XCTAssertEqual(rig.outcome, .nothing(.restarted))
        XCTAssertEqual(rig.location.starts, 3)
        XCTAssertTrue(rig.look.isLooking)
        await pause()
        XCTAssertNil(back.didTurn, "Schedule still waits, now for the new look")

        // The widget's route is Union to Oakville: at Oakville the new look turns it, and that turn is the arrival.
        rig.location.send(atOakville)
        await eventually { back.didTurn != nil }
        XCTAssertEqual(back.didTurn, true)
        await eventually { rig.schedule.turnCount == 1 }
        XCTAssertEqual(rig.schedule.route, route)
        XCTAssertEqual(rig.outcome, .turn)
    }

    /// When the look cannot start again for the widget's route (here that pair's Undo hour runs), the wait ends at
    /// once with nothing turned.
    func testAWidgetsRouteWithNoNewLookEndsTheWait() async {
        let rig = Rig(now: evening)
        rig.store.startUndoHour(for: picked, at: rig.clock.now)
        rig.look.update(front)
        rig.look.wentToBackground()

        let back = ComingBack(to: rig.look, front)
        await eventually { rig.location.isReading }

        rig.schedule.route = picked
        rig.look.chose(picked, by: .widgetRoute)
        XCTAssertFalse(rig.look.isLooking)
        XCTAssertFalse(rig.location.isReading)
        XCTAssertEqual(rig.outcome, .nothing(.undone))
        await eventually { back.didTurn != nil }
        XCTAssertEqual(back.didTurn, false)
        XCTAssertEqual(rig.location.starts, 2)
        XCTAssertEqual(rig.schedule.turnCount, 0)
    }

    // MARK: A ride that ended at your stop

    private func arrival(at stop: String = "UN", minutesAgo: Double = 10) -> RideArrival {
        RideArrival(stopId: stop, at: evening.addingTimeInterval(-minutesAgo * 60))
    }

    /// The ride is the proof: the route turns to leave from the stop with no reading, as an answer in time does.
    func testARideThatEndedAtTheToStationTurnsTheRouteWithNoReading() async {
        let rig = Rig(now: evening)
        rig.ride.arrival = arrival()
        rig.look.update(front)

        XCTAssertEqual(rig.outcome, .turn)
        XCTAssertEqual(rig.look.lastLook?.waited, 0)
        XCTAssertEqual(rig.location.starts, 0, "no reading")
        await eventually { rig.schedule.turnCount == 1 && rig.capsule != nil }
        XCTAssertEqual(rig.schedule.route, turned)
        XCTAssertEqual(rig.capsule, .turned(station: "Union"))
        XCTAssertTrue(rig.haptics.played.isEmpty)
        XCTAssertEqual(rig.location.requests, 0)

        // The proof is used once, and it was this visit's look.
        rig.look.update(front)
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 1)
        XCTAssertEqual(rig.location.starts, 0)

        // The next visit looks as usual.
        rig.look.wentToBackground()
        rig.look.update(front)
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 1)
        XCTAssertEqual(rig.location.starts, 1)
    }

    /// A ride that ran on the timetable alone, a ride restored as long over and a demo ride leave no arrival: the look
    /// runs as usual.
    func testARideWithNoArrivalIsNoProof() async {
        let rig = Rig(now: evening)
        rig.ride.arrival = nil
        rig.look.update(front)

        XCTAssertNil(rig.look.lastLook)
        XCTAssertEqual(rig.location.starts, 1)
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0)
    }

    /// The ride ends while the app is open: the turn plays once the ride's sheet is gone and Schedule shows.
    func testTheProofWaitsUntilScheduleShows() async {
        for cover in covers {
            let rig = Rig(now: evening)
            rig.ride.holdsRide = true
            rig.look.update(cover)

            rig.ride.holdsRide = false
            rig.ride.arrival = arrival(minutesAgo: 0)
            rig.look.update(cover)
            XCTAssertNil(rig.look.lastLook, "\(cover)")

            rig.look.update(front)
            XCTAssertEqual(rig.outcome, .turn, "\(cover)")
            XCTAssertEqual(rig.location.starts, 0, "\(cover)")
            await eventually { rig.schedule.turnCount == 1 }
        }
    }

    /// Not on another day, and not while another ride is held.
    func testTheProofWaitsForTodayAndForNoRide() async {
        let otherDay = Rig(now: evening)
        otherDay.ride.arrival = arrival()
        otherDay.schedule.isToday = false
        otherDay.look.update(front)
        XCTAssertNil(otherDay.look.lastLook)
        otherDay.schedule.isToday = true
        otherDay.look.update(front)
        XCTAssertEqual(otherDay.outcome, .turn)

        let riding = Rig(now: evening)
        riding.ride.arrival = arrival()
        riding.ride.holdsRide = true
        riding.look.update(front)
        XCTAssertEqual(riding.outcome, .nothing(.riding))
        riding.ride.holdsRide = false
        riding.look.update(front)
        XCTAssertEqual(riding.outcome, .turn)

        await eventually { otherDay.schedule.turnCount == 1 && riding.schedule.turnCount == 1 }
    }

    /// Only when the stop is the route's To station: at the From station, or any other stop, the look decides.
    func testTheProofNeedsTheRoutesToStation() async {
        for stop in ["OA", "CL"] {
            let rig = Rig(now: evening)
            rig.ride.arrival = arrival(at: stop)
            rig.look.update(front)

            XCTAssertNil(rig.look.lastLook, stop)
            XCTAssertEqual(rig.location.starts, 1, "the look runs as usual")
            await pause()
            XCTAssertEqual(rig.schedule.turnCount, 0, stop)
            XCTAssertNil(rig.capsule, stop)
        }
    }

    /// Within an hour of the ride's end; after that the look decides.
    func testTheProofLastsAnHour() async {
        let inTime = Rig(now: evening)
        inTime.ride.arrival = arrival(minutesAgo: 60)
        inTime.look.update(front)
        XCTAssertEqual(inTime.outcome, .turn)
        XCTAssertEqual(inTime.location.starts, 0)
        await eventually { inTime.schedule.turnCount == 1 }

        let late = Rig(now: evening)
        late.ride.arrival = arrival(minutesAgo: 61)
        late.look.update(front)
        XCTAssertNil(late.look.lastLook)
        XCTAssertEqual(late.location.starts, 1, "the look runs as usual")
        await pause()
        XCTAssertEqual(late.schedule.turnCount, 0)
    }

    /// An Undo hour for the pair stops the proof, and the look with it.
    func testTheUndoHourStopsTheProof() async {
        let rig = Rig(now: evening)
        rig.store.startUndoHour(for: route, at: rig.clock.now)
        rig.ride.arrival = arrival()
        rig.look.update(front)

        XCTAssertEqual(rig.outcome, .nothing(.undone))
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertNil(rig.capsule)
    }

    /// The 10 min hold of a choice by hand does not stop it: the ride is newer than the choice.
    func testAChoiceByHandDoesNotStopTheProof() async {
        let rig = Rig(now: evening)
        rig.look.chose(route, by: .byHand)
        rig.ride.arrival = arrival()
        rig.look.update(front)

        XCTAssertEqual(rig.outcome, .turn)
        await eventually { rig.schedule.turnCount == 1 && rig.capsule == .turned(station: "Union") }
    }

    /// Only while Automatic direction reads on when Schedule shows: the setting off, Allow Once run out, Precise off.
    func testTheProofNeedsAutomaticDirectionOn() async {
        let off = Rig(now: evening)
        off.store.isOff = true
        let ranOut = Rig(permission: .notAsked, now: evening)
        let refused = Rig(permission: .refused, now: evening)
        let rough = Rig(isPrecise: false, now: evening)

        for rig in [off, ranOut, refused, rough] {
            rig.ride.arrival = arrival()
            rig.look.update(front)
            XCTAssertEqual(rig.outcome, .nothing(.off))
        }
        await pause()
        for rig in [off, ranOut, refused, rough] {
            XCTAssertEqual(rig.schedule.turnCount, 0)
            XCTAssertNil(rig.capsule)
            XCTAssertEqual(rig.location.requests, 0)
        }
    }

    /// A look still running gives way to the proof.
    func testTheProofEndsALookStillRunning() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        XCTAssertTrue(rig.look.isLooking)

        rig.ride.arrival = arrival(minutesAgo: 0)
        rig.look.update(front)
        XCTAssertFalse(rig.look.isLooking)
        XCTAssertFalse(rig.location.isReading)
        XCTAssertEqual(rig.outcome, .turn)
        await eventually { rig.schedule.turnCount == 1 }

        rig.location.send(atOakville)
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 1)
    }

    /// Back in the app after the ride: the proof's turn is the arrival, with no wait.
    func testComingBackAfterTheRideReturnsTrueAtOnce() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.wentToBackground()
        rig.ride.arrival = arrival()

        let didTurn = await rig.look.cameBack(front)
        XCTAssertTrue(didTurn)
        XCTAssertEqual(rig.location.starts, 1, "only the first visit's look read the location")
        await eventually { rig.schedule.turnCount == 1 }
    }

    /// Schedule's own scene update can reach the look before its wait does: the turn the proof made there is still
    /// that arrival's, and only that one's.
    func testComingBackCountsATurnTheSceneUpdateMadeFirst() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.wentToBackground()
        rig.ride.arrival = arrival()

        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .turn)
        let didTurn = await rig.look.cameBack(front)
        XCTAssertTrue(didTurn)

        let again = await rig.look.cameBack(front)
        XCTAssertFalse(again, "the turn was the first arrival's")
        await eventually { rig.schedule.turnCount == 1 }
    }

    // MARK: The rider's choice

    /// A route chosen by hand ends a running look, starts the hold and sets the widgets' morning way.
    func testAChoiceByHandEndsTheLookAndIsKept() async {
        let rig = Rig(now: morning)
        rig.look.update(front)
        rig.schedule.route = picked
        rig.look.chose(picked, by: .byHand)

        XCTAssertFalse(rig.look.isLooking)
        XCTAssertFalse(rig.location.isReading)
        XCTAssertEqual(rig.outcome, .nothing(.chosenByHand))
        XCTAssertTrue(rig.store.holdsChoice(at: rig.clock.now))
        XCTAssertEqual(rig.store.morningWay, WidgetFile.RouteKey(fromId: "CL", toId: "UN"), "chosen before 12 PM")
        XCTAssertFalse(rig.store.holdsUndo(for: picked, at: rig.clock.now))
        XCTAssertNil(rig.capsule)

        rig.location.send(atUnion)
        rig.look.update(front)
        await pause()
        XCTAssertEqual(rig.location.starts, 1)
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertEqual(rig.schedule.route, picked)
    }

    /// Chosen after 12 PM, the route is the way home: the morning way is its reverse.
    func testAChoiceByHandInTheEveningSetsTheReverseAsTheMorningWay() {
        let rig = Rig(now: evening)
        rig.schedule.route = turned
        rig.look.chose(turned, by: .byHand)
        XCTAssertEqual(rig.store.morningWay, WidgetFile.RouteKey(fromId: "OA", toId: "UN"))
    }

    /// The swap button back, in a visit where the app turned the route, is the Undo: the hour starts and the capsule
    /// says so. The look turns nothing and plays nothing: the swap is the button's own.
    func testASwapBackByHandAfterATurnIsTheUndo() async {
        let rig = Rig(now: evening)
        await turnAtUnion(rig)

        rig.schedule.route = route
        rig.look.chose(route, by: .byHand)
        XCTAssertEqual(rig.capsule, .kept)
        XCTAssertTrue(rig.store.holdsUndo(for: route, at: rig.clock.now))
        XCTAssertTrue(rig.store.holdsUndo(for: turned, at: rig.clock.now))
        XCTAssertTrue(rig.store.holdsChoice(at: rig.clock.now))
        XCTAssertEqual(rig.schedule.turnCount, 1)
        XCTAssertTrue(rig.haptics.played.isEmpty)
    }

    /// The same once the capsule has gone, and before it has come.
    func testASwapBackIsTheUndoWithoutTheCapsuleToo() async {
        let gone = Rig(now: evening)
        await turnAtUnion(gone)
        gone.look.capsule.dismiss()
        gone.schedule.route = route
        gone.look.chose(route, by: .byHand)
        XCTAssertEqual(gone.capsule, .kept)
        XCTAssertTrue(gone.store.holdsUndo(for: route, at: gone.clock.now))

        let early = Rig(now: evening, capsuleDelay: .milliseconds(100))
        early.look.update(front)
        early.location.send(atUnion)
        await eventually { early.schedule.turnCount == 1 }
        early.schedule.route = route
        early.look.chose(route, by: .byHand)
        XCTAssertEqual(early.capsule, .kept)
        XCTAssertTrue(early.store.holdsUndo(for: route, at: early.clock.now))
        // "Now from Union" does not come after it.
        await pause()
        XCTAssertEqual(early.capsule, .kept)
    }

    /// Another route picked after a turn is a plain choice: the capsule goes and no Undo hour starts.
    func testAnotherRoutePickedAfterATurnIsNotTheUndo() async {
        let rig = Rig(now: evening)
        await turnAtUnion(rig)

        rig.schedule.route = picked
        rig.look.chose(picked, by: .byHand)
        XCTAssertNil(rig.capsule)
        XCTAssertFalse(rig.store.holdsUndo(for: route, at: rig.clock.now))
        XCTAssertFalse(rig.store.holdsUndo(for: picked, at: rig.clock.now))
        XCTAssertTrue(rig.store.holdsChoice(at: rig.clock.now))
    }

    /// A swap in a visit where the app turned nothing is a plain choice, and so is one in a later visit.
    func testASwapWithNoTurnInThisVisitIsNotTheUndo() async {
        let plain = Rig(now: evening)
        plain.look.update(front)
        plain.schedule.route = turned
        plain.look.chose(turned, by: .byHand)
        XCTAssertNil(plain.capsule)
        XCTAssertFalse(plain.store.holdsUndo(for: route, at: plain.clock.now))

        let later = Rig(now: evening)
        await turnAtUnion(later)
        later.look.wentToBackground()
        later.look.update(front)
        later.schedule.route = route
        later.look.chose(route, by: .byHand)
        XCTAssertNil(later.capsule)
        XCTAssertFalse(later.store.holdsUndo(for: route, at: later.clock.now))
    }

    /// One train's link ends this visit's look and is kept as a choice by hand is, but leaves the morning way.
    func testATrainsLinkEndsThisVisitsLookAndHolds() {
        let rig = Rig(now: morning)
        rig.look.update(front)
        rig.look.chose(route, by: .trainLink)

        XCTAssertFalse(rig.look.isLooking)
        XCTAssertFalse(rig.location.isReading)
        XCTAssertEqual(rig.outcome, .nothing(.chosenByLink))
        XCTAssertTrue(rig.store.holdsChoice(at: rig.clock.now))
        XCTAssertNil(rig.store.morningWay)

        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 1)

        rig.look.wentToBackground()
        rig.clock.advance(minutes: 5)
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .nothing(.chosenByHand))
        XCTAssertEqual(rig.location.starts, 1)
    }

    /// A link that arrives before the look could start still ends this visit's look.
    func testATrainsLinkBeforeTheLookEndsIt() {
        let rig = Rig(now: evening)
        rig.look.chose(route, by: .trainLink)
        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 0)
        XCTAssertFalse(rig.look.isLooking)
    }

    /// A train's link takes the direction capsule away.
    func testATrainsLinkEndsTheCapsule() async {
        let rig = Rig(now: evening)
        await turnAtUnion(rig)
        rig.look.chose(turned, by: .trainLink)
        XCTAssertNil(rig.capsule)
        XCTAssertFalse(rig.store.holdsUndo(for: route, at: rig.clock.now))
    }

    /// A widget's route link is neither a hold nor the morning way: a look that ran for the old route starts again
    /// for the new one, and may turn it.
    func testAWidgetsRouteRestartsARunningLook() async {
        let rig = Rig(now: evening)
        rig.look.update(front)

        rig.schedule.route = turned
        rig.look.chose(turned, by: .widgetRoute)
        XCTAssertEqual(rig.location.starts, 2)
        XCTAssertEqual(rig.location.stops, 1)
        XCTAssertTrue(rig.look.isLooking)
        XCTAssertFalse(rig.store.holdsChoice(at: rig.clock.now))
        XCTAssertNil(rig.store.morningWay)

        // The widget's route is Union to Oakville: at Oakville the look turns it.
        rig.location.send(atOakville)
        await eventually { rig.schedule.turnCount == 1 && rig.capsule != nil }
        XCTAssertEqual(rig.schedule.route, route)
        XCTAssertEqual(rig.capsule, .turned(station: "Oakville"))
        XCTAssertEqual(rig.outcome, .turn)
    }

    /// Applied before the look starts, a widget's route changes nothing for it.
    func testAWidgetsRouteBeforeTheLookLeavesItToLook() {
        let rig = Rig(now: evening)
        rig.schedule.route = turned
        rig.look.chose(turned, by: .widgetRoute)
        XCTAssertEqual(rig.location.starts, 0)
        XCTAssertNil(rig.look.lastLook)

        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 1)
        XCTAssertTrue(rig.look.isLooking)
    }

    /// A widget's route that comes after this visit's look has answered: what the look said about the old route goes
    /// with it, and the new route gets its own look, which may turn it.
    func testAWidgetsRouteAfterTheLookGetsItsOwnLook() async {
        let rig = Rig(now: evening)
        await turnAtUnion(rig)
        XCTAssertEqual(rig.location.starts, 1)

        // The widget shows Oakville to Union again.
        rig.schedule.route = route
        rig.look.chose(route, by: .widgetRoute)
        XCTAssertNil(rig.capsule, "Now from Union was about the old route")
        XCTAssertEqual(rig.location.starts, 2)
        XCTAssertTrue(rig.look.isLooking)
        XCTAssertFalse(rig.store.holdsChoice(at: rig.clock.now))
        XCTAssertFalse(rig.store.holdsUndo(for: route, at: rig.clock.now))
        XCTAssertNil(rig.store.morningWay)

        // Still at Union: the new look turns the widget's route.
        rig.location.send(atUnion)
        await eventually { rig.schedule.turnCount == 2 && rig.capsule != nil }
        XCTAssertEqual(rig.schedule.route, turned)
        XCTAssertEqual(rig.capsule, .turned(station: "Union"))
        XCTAssertEqual(rig.outcome, .turn)
    }

    // MARK: Undo and Switch

    /// Undo turns the route back, plays the undo feel at once, and the route is left alone for an hour.
    func testUndoTurnsBackAndHoldsForAnHour() async {
        let rig = Rig(now: evening)
        await turnAtUnion(rig)

        await rig.look.undo()
        XCTAssertEqual(rig.schedule.turnCount, 2)
        XCTAssertEqual(rig.schedule.route, route)
        XCTAssertEqual(rig.capsule, .kept)
        XCTAssertEqual(rig.haptics.played, [.tap])
        XCTAssertTrue(rig.store.holdsUndo(for: route, at: rig.clock.now))
        XCTAssertTrue(rig.store.holdsUndo(for: turned, at: rig.clock.now))
        XCTAssertNil(rig.store.morningWay)

        // A visit inside the hour leaves the route alone and says nothing.
        rig.look.wentToBackground()
        rig.clock.advance(minutes: 30)
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .nothing(.undone))
        XCTAssertEqual(rig.location.starts, 1)
        XCTAssertNil(rig.capsule)

        // After the hour the app looks again.
        rig.look.wentToBackground()
        rig.clock.advance(minutes: 31)
        rig.look.update(front)
        XCTAssertEqual(rig.location.starts, 2)
    }

    /// A swap back after Undo is a plain choice: the app's turn was already undone.
    func testASwapAfterUndoIsAPlainChoice() async {
        let rig = Rig(now: evening)
        await turnAtUnion(rig)
        await rig.look.undo()
        rig.look.capsule.dismiss()

        rig.schedule.route = turned
        rig.look.chose(turned, by: .byHand)
        XCTAssertNil(rig.capsule)
    }

    /// Undo is the Turned capsule's only: with no capsule, or the question, it does nothing.
    func testUndoNeedsTheTurnedCapsule() async {
        let rig = Rig(now: evening)
        await rig.look.undo()
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertTrue(rig.haptics.played.isEmpty)

        await askAtUnion(rig)
        await rig.look.undo()
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
        XCTAssertTrue(rig.haptics.played.isEmpty)
        XCTAssertFalse(rig.store.holdsUndo(for: route, at: rig.clock.now))
    }

    /// Switch turns the route with no capsule after it, and plays the swap feel 310 ms after the tap.
    func testSwitchTurnsTheRouteWithNoCapsuleAfter() async {
        let rig = Rig(now: evening)
        await askAtUnion(rig)
        XCTAssertEqual(rig.schedule.turnCount, 0)

        await rig.look.switchRoute()
        XCTAssertEqual(rig.schedule.turnCount, 1)
        XCTAssertEqual(rig.schedule.route, turned)
        XCTAssertNil(rig.capsule)
        XCTAssertTrue(rig.haptics.played.isEmpty, "the swap feel comes 310 ms after the tap")
        XCTAssertFalse(rig.store.holdsUndo(for: route, at: rig.clock.now))
        XCTAssertNil(rig.store.morningWay)

        await eventually { rig.haptics.played == [.tap] }
        XCTAssertNil(rig.capsule)
    }

    /// Switch is the question's only: with no capsule, or "Now from Union", it does nothing.
    func testSwitchNeedsTheAskingCapsule() async {
        let rig = Rig(now: evening)
        await rig.look.switchRoute()
        XCTAssertEqual(rig.schedule.turnCount, 0)

        await turnAtUnion(rig)
        await rig.look.switchRoute()
        XCTAssertEqual(rig.schedule.turnCount, 1)
        XCTAssertEqual(rig.capsule, .turned(station: "Union"))
        XCTAssertTrue(rig.haptics.played.isEmpty)
    }

    /// The question left alone changes nothing.
    func testTheQuestionLeftAloneChangesNothing() async {
        let rig = Rig(now: evening)
        await askAtUnion(rig)
        rig.look.capsule.dismiss()
        rig.look.wentToBackground()

        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertEqual(rig.schedule.route, route)
        XCTAssertFalse(rig.store.holdsUndo(for: route, at: rig.clock.now))
        XCTAssertFalse(rig.store.holdsChoice(at: rig.clock.now))
        XCTAssertTrue(rig.haptics.played.isEmpty)
    }

    // MARK: The capsule's stage

    /// When a bell's capsule takes the stage, the direction capsule is over and does not come back.
    func testABellsCapsuleEndsTheDirectionCapsule() async {
        let rig = Rig(now: evening)
        await turnAtUnion(rig)

        var bell = front
        bell.hasBellCapsule = true
        rig.look.update(bell)
        XCTAssertNil(rig.capsule)

        rig.look.update(front)
        await pause()
        XCTAssertNil(rig.capsule)
        XCTAssertEqual(rig.schedule.turnCount, 1, "the turn stays")
    }

    /// A bell's capsule that comes before "Now from Union" keeps it away.
    func testABellsCapsuleBeforeTheTurnedCapsuleKeepsItAway() async {
        let rig = Rig(now: evening, capsuleDelay: .milliseconds(100))
        rig.look.update(front)
        rig.location.send(atUnion)
        await eventually { rig.schedule.turnCount == 1 }

        var bell = front
        bell.hasBellCapsule = true
        rig.look.update(bell)
        await pause()
        XCTAssertNil(rig.capsule)
        rig.look.update(front)
        await pause()
        XCTAssertNil(rig.capsule)
    }

    /// The background ends the capsule, shown or still waiting for the splash to lift.
    func testTheBackgroundEndsTheCapsule() async {
        let shown = Rig(now: evening)
        await turnAtUnion(shown)
        shown.look.wentToBackground()
        XCTAssertNil(shown.capsule)

        let waiting = Rig(now: evening, playsSplash: true)
        waiting.look.update(underSplash)
        waiting.location.send(atUnion)
        await eventually { waiting.schedule.turnCount == 1 }
        waiting.look.wentToBackground()
        waiting.look.update(front)
        await pause()
        XCTAssertNil(waiting.capsule)
    }

    // MARK: Last look

    /// Settings › Testing shows the last look: what it did and how long it waited, and nothing of where.
    func testTheLastLookRecordsWhatItDid() async {
        let rig = Rig(now: evening)
        XCTAssertNil(rig.look.lastLook)

        rig.look.update(front)
        XCTAssertNil(rig.look.lastLook, "still looking")
        rig.location.send(atOakville)
        await eventually { rig.look.lastLook != nil }
        XCTAssertEqual(rig.outcome, .nothing(.alreadyCloser))
        XCTAssertGreaterThanOrEqual(rig.look.lastLook?.waited ?? -1, 0)

        // A visit whose look cannot start is noted with no wait.
        rig.look.wentToBackground()
        XCTAssertEqual(rig.outcome, .nothing(.alreadyCloser), "no look was running")
        rig.store.isOff = true
        rig.look.update(front)
        XCTAssertEqual(rig.look.lastLook, DirectionLook.LastLook(waited: 0, outcome: .nothing(.off)))
    }

    // MARK: The trains first (TT-235)

    /// A turn never empties the timeline: Schedule reads the other direction's trains first, and the route turns, with
    /// its capsule after, only once they are in.
    func testTheRouteTurnsOnceItsTrainsAreIn() async {
        let rig = Rig(now: evening)
        rig.schedule.holdsTrains = true
        rig.look.update(front)
        rig.location.send(atUnion)
        await eventually { rig.schedule.asked == 1 }
        XCTAssertEqual(rig.outcome, .turn)

        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0, "Nothing moves while the trains are read")
        XCTAssertEqual(rig.schedule.route, route)
        XCTAssertNil(rig.capsule)

        rig.schedule.releaseTrains()
        await eventually { rig.schedule.turnCount == 1 && rig.capsule != nil }
        XCTAssertEqual(rig.schedule.route, turned)
        XCTAssertEqual(rig.schedule.kinds, [.byItself])
        XCTAssertEqual(rig.capsule, .turned(station: "Union"))
        XCTAssertEqual(rig.outcome, .turn)
    }

    /// Coming back, Schedule's arrival waits for the trains too, and the turn is then the arrival.
    func testComingBackWaitsForTheTrains() async {
        let rig = Rig(now: evening)
        rig.look.update(front)
        rig.look.wentToBackground()
        rig.schedule.holdsTrains = true

        let back = ComingBack(to: rig.look, front)
        await eventually { rig.location.isReading }
        rig.location.send(atUnion)
        await eventually { rig.schedule.asked == 1 }
        await pause()
        XCTAssertNil(back.didTurn, "Schedule waits for the trains")

        rig.schedule.releaseTrains()
        await eventually { back.didTurn != nil }
        XCTAssertEqual(back.didTurn, true)
        XCTAssertEqual(rig.schedule.turnCount, 1)
    }

    /// Trains that are not in within the quick time count as a late answer: nothing moves, Schedule's arrival goes on
    /// by itself and the capsule asks. Trains that come after that change nothing.
    func testTrainsLaterThanTheQuickTimeAsk() async {
        let rig = Rig(now: evening, quick: .milliseconds(1500))
        rig.look.update(front)
        rig.look.wentToBackground()
        rig.schedule.holdsTrains = true

        let back = ComingBack(to: rig.look, front)
        await eventually { rig.location.isReading }
        rig.location.send(atUnion)
        // The answer itself was in time: Schedule was asked for the trains.
        await eventually { rig.schedule.asked == 1 }

        await eventually { rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
        XCTAssertEqual(rig.outcome, .ask)
        await eventually { back.didTurn != nil }
        XCTAssertEqual(back.didTurn, false)
        XCTAssertEqual(rig.schedule.turnCount, 0)

        rig.schedule.releaseTrains()
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0, "Too late to turn by itself")
        XCTAssertEqual(rig.schedule.route, route)
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
    }

    /// A cold start: the trains have until the splash lifts. Not in by then, the launch plays as it is and the capsule
    /// asks, a moment after the lift as a question held under the splash does.
    func testTrainsNotInByTheLiftAsk() async {
        let rig = Rig(now: evening, playsSplash: true)
        rig.schedule.holdsTrains = true
        rig.look.update(underSplash)
        rig.location.send(atUnion)
        await eventually { rig.schedule.asked == 1 }
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertNil(rig.capsule)

        let lifted = ContinuousClock.now
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .ask)
        await eventually { rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
        XCTAssertGreaterThanOrEqual(ContinuousClock.now - lifted, rig.capsuleDelay)

        rig.schedule.releaseTrains()
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertEqual(rig.schedule.route, route)
    }

    /// Under the splash the quick time does not count: trains read before the lift turn the route.
    func testTrainsInBeforeTheLiftTurnTheRoute() async {
        let rig = Rig(now: evening, quick: .zero, playsSplash: true)
        rig.schedule.holdsTrains = true
        rig.look.update(underSplash)
        rig.location.send(atUnion)
        await eventually { rig.schedule.asked == 1 }
        await pause()

        rig.schedule.releaseTrains()
        await eventually { rig.schedule.turnCount == 1 }
        XCTAssertEqual(rig.schedule.route, turned)
        XCTAssertEqual(rig.outcome, .turn)
    }

    /// With no timetable to read there are no trains to show: the capsule asks.
    func testNoTimetableToReadAsks() async {
        let rig = Rig(now: evening)
        rig.schedule.hasTimetable = false
        rig.look.update(front)
        rig.location.send(atUnion)

        await eventually { rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
        XCTAssertEqual(rig.outcome, .ask)
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertEqual(rig.schedule.route, route)
    }

    /// A drag or a day tap while the trains are read: the rider is reading the old ones, so the capsule asks.
    func testATouchWhileTheTrainsAreReadAsks() async {
        let rig = Rig(now: evening)
        rig.schedule.holdsTrains = true
        rig.look.update(front)
        rig.location.send(atUnion)
        await eventually { rig.schedule.asked == 1 }

        rig.look.touched()
        XCTAssertEqual(rig.capsule, .asks(station: "Union"))
        XCTAssertEqual(rig.outcome, .ask)

        rig.schedule.releaseTrains()
        await pause()
        XCTAssertEqual(rig.schedule.turnCount, 0)
        XCTAssertEqual(rig.schedule.route, route)
    }

    /// What ends a look ends a turn that waits for its trains too: the scene leaving active, the background, something
    /// over Schedule by the time the trains are in, and a route chosen by hand. Nothing turns and nothing is asked.
    func testATurnWaitingForItsTrainsEndsAsALookDoes() async {
        let endings: [(String, (Rig) -> Void)] = [
            ("inactive", { $0.look.update(self.inactive) }),
            ("background", { $0.look.wentToBackground() }),
            ("covered", { $0.look.update(self.covers[0]) }),
            ("chosen by hand", {
                $0.schedule.route = self.picked
                $0.look.chose(self.picked, by: .byHand)
            }),
        ]
        for (name, end) in endings {
            let rig = Rig(now: evening)
            rig.schedule.holdsTrains = true
            rig.look.update(front)
            rig.location.send(atUnion)
            await eventually { rig.schedule.asked == 1 }

            end(rig)
            rig.schedule.releaseTrains()
            await pause()
            XCTAssertEqual(rig.schedule.turnCount, 0, name)
            XCTAssertNil(rig.capsule, name)
        }
    }

    /// The ride's proof turns the same way: once the trains are in.
    func testTheProofWaitsForTheTrainsToo() async {
        let rig = Rig(now: evening)
        rig.schedule.holdsTrains = true
        rig.ride.arrival = arrival()
        rig.look.update(front)
        XCTAssertEqual(rig.outcome, .turn)
        await eventually { rig.schedule.asked == 1 }
        XCTAssertEqual(rig.schedule.turnCount, 0)

        rig.schedule.releaseTrains()
        await eventually { rig.schedule.turnCount == 1 && rig.capsule != nil }
        XCTAssertEqual(rig.capsule, .turned(station: "Union"))
    }

    /// Schedule is told who turns: the look by itself, the capsule's Undo, the capsule's Switch.
    func testUndoAndSwitchSayWhatTheyAre() async {
        let undone = Rig(now: evening)
        await turnAtUnion(undone)
        await undone.look.undo()
        XCTAssertEqual(undone.schedule.kinds, [.byItself, .undone])

        let switched = Rig(now: evening)
        await askAtUnion(switched)
        await switched.look.switchRoute()
        XCTAssertEqual(switched.schedule.kinds, [.switched])
    }

    // MARK: The first turn's sheet and AUTO (TT-265, D135)

    /// A look at Union whose first turn by itself brings the sheet.
    private func introAtUnion(_ rig: Rig, file: StaticString = #filePath, line: UInt = #line) async {
        rig.look.update(front)
        rig.location.send(atUnion)
        await eventually({ rig.look.intro != nil }, file: file, line: line)
    }

    /// A train leaving `minutes` after the evening's 5:30 PM.
    private func train(inMinutes minutes: Double) -> Departure {
        let day = ServiceDay(year: 2026, month: 11, day: 19)
        let leaves = evening.addingTimeInterval(minutes * 60)
        let trip = Trip(
            key: TripKey(serviceDay: day, tripId: "LW-1"), scheduledDeparture: leaves,
            scheduledArrival: leaves.addingTimeInterval(30 * 60), platform: .pending, tags: []
        )
        return Departure(trip: trip, status: .onTime, expectedDeparture: nil, expectedArrival: nil)
    }

    /// The first turn by itself: AUTO lands with a pop, then the sheet on the rider's two stations (Union the closer one,
    /// Oakville 32 km off) with the next train; "Now from Union" waits. Got it closes it for good with a Tap, sends the
    /// visit's two events, and the capsule rises at once.
    func testTheFirstTurnBringsAUTOThenTheSheetAndGotItShowsTheCapsule() async throws {
        let recorder = RecordingAnalytics.install()
        let rig = Rig(now: evening, meetsIntro: true)
        rig.schedule.nextTrain = train(inMinutes: 11)
        XCTAssertFalse(rig.look.showsMark)
        await introAtUnion(rig)
        XCTAssertEqual(rig.schedule.turnCount, 1)
        XCTAssertTrue(rig.look.showsMark)
        XCTAssertEqual(rig.look.markPops, 1)
        let intro = try XCTUnwrap(rig.look.intro)
        XCTAssertEqual(intro.stations, IntroStations(near: "Union", far: "Oakville", farKm: 32))
        XCTAssertEqual(intro.next, DirectionIntro.NextTrain(station: "Union", departs: train(inMinutes: 11).departureTime, minutes: 11))
        XCTAssertNil(rig.capsule)
        XCTAssertTrue(rig.haptics.played.isEmpty, "the sheet rises with no haptic")

        intro.session.landed(plays: false)
        rig.look.closeIntro(gotIt: true)
        XCTAssertNil(rig.look.intro)
        XCTAssertTrue(rig.store.introSeen)
        XCTAssertEqual(rig.capsule, .turned(station: "Union"))
        XCTAssertEqual(rig.haptics.played, [.tap])
        XCTAssertEqual(recorder.names, ["feature_intro_opened", "feature_intro_closed"])
        XCTAssertEqual(
            recorder.events.last,
            .featureIntroClosed(.nearestStation, stepsSeen: 1, byHand: false, seconds: 0, outcome: .gotIt)
        )
        XCTAssertEqual(recorder.events.first, .featureIntroOpened(.nearestStation, source: .firstTurn))

        // Seen: the next turn, and a new launch's, show the capsule alone.
        let relaunched = Rig(store: rig.store, now: evening, meetsIntro: true)
        await turnAtUnion(relaunched)
        XCTAssertNil(relaunched.look.intro)
    }

    /// A swipe down or a tap outside closes it the same way, as dismissed.
    func testASwipeDownClosesItAsDismissed() async throws {
        let recorder = RecordingAnalytics.install()
        let rig = Rig(now: evening, meetsIntro: true)
        await introAtUnion(rig)
        try XCTUnwrap(rig.look.intro).session.landed(plays: false)
        rig.look.closeIntro(gotIt: false)
        XCTAssertTrue(rig.store.introSeen)
        XCTAssertEqual(rig.capsule, .turned(station: "Union"))
        XCTAssertEqual(
            recorder.events.last,
            .featureIntroClosed(.nearestStation, stepsSeen: 1, byHand: false, seconds: 0, outcome: .dismissed)
        )
    }

    /// A touch before the sheet rises, or a next train leaving within 3 min: "Now from Union" instead, AUTO still lands,
    /// and the sheet waits for the next turn.
    func testATouchOrAHurryShowsTheCapsuleAndKeepsTheSheet() async {
        let touched = Rig(now: evening, introDelay: .seconds(300), meetsIntro: true)
        touched.look.update(front)
        touched.location.send(atUnion)
        await eventually { touched.schedule.turnCount == 1 && touched.look.awaitsIntro }
        touched.look.touched()
        XCTAssertFalse(touched.look.awaitsIntro)
        XCTAssertEqual(touched.capsule, .turned(station: "Union"))
        await eventually { touched.look.showsMark }
        XCTAssertFalse(touched.store.introSeen)

        touched.look.wentToBackground()
        touched.look.update(front)
        touched.location.send(atOakville)
        await eventually { touched.schedule.turnCount == 2 && touched.look.awaitsIntro }

        let hurried = Rig(now: evening, meetsIntro: true)
        hurried.schedule.nextTrain = train(inMinutes: 2)
        hurried.look.update(front)
        hurried.location.send(atUnion)
        await eventually { hurried.capsule == .turned(station: "Union") }
        XCTAssertNil(hurried.look.intro)
        XCTAssertFalse(hurried.store.introSeen)
    }

    /// Under the splash AUTO and the sheet wait for the lift.
    func testUnderTheSplashTheyWaitForTheLift() async {
        let rig = Rig(now: evening, playsSplash: true, meetsIntro: true)
        rig.look.update(underSplash)
        rig.location.send(atUnion)
        await eventually { rig.schedule.turnCount == 1 }
        await pause()
        XCTAssertFalse(rig.look.showsMark)
        XCTAssertNil(rig.look.intro)

        rig.look.update(front)
        await eventually { rig.look.intro != nil }
        XCTAssertTrue(rig.look.showsMark)
    }

    /// A ride's proof is a turn by itself too: AUTO and the sheet, the distance read from the station list (there was no
    /// reading). A rider who answered TT-236's strip never gets it.
    func testARidesTurnBringsTheSheetAndTheOldStripsAnswerNone() async {
        let rig = Rig(now: evening, meetsIntro: true)
        rig.ride.arrival = arrival()
        rig.look.update(front)
        await eventually { rig.schedule.turnCount == 1 }
        await eventually { rig.look.intro != nil }
        XCTAssertTrue(rig.look.showsMark)
        XCTAssertEqual(rig.look.intro?.stations.near, "Union")
        XCTAssertEqual(rig.look.intro?.stations.farKm, 32, "from the station list")
        XCTAssertNil(rig.capsule)

        let answered = Rig(now: evening, meetsIntro: true)
        answered.store.stripAnswered = true
        XCTAssertTrue(answered.look.isOn)
        await turnAtUnion(answered)
        XCTAssertNil(answered.look.intro)
    }

    /// A first Switch earns AUTO and brings the sheet (board 26: "after a first Switch"); as it goes no capsule rises,
    /// since Switch shows none.
    func testAFirstSwitchBringsAUTOAndTheSheetWithNoCapsule() async {
        let rig = Rig(now: evening, meetsIntro: true)
        await askAtUnion(rig)
        await rig.look.switchRoute()
        await eventually { rig.look.intro != nil }
        XCTAssertTrue(rig.look.showsMark)
        XCTAssertEqual(rig.look.markPops, 1)
        XCTAssertEqual(rig.look.intro?.stations, IntroStations(near: "Union", far: "Oakville", farKm: 32))
        rig.look.closeIntro(gotIt: true)
        XCTAssertNil(rig.look.intro)
        XCTAssertTrue(rig.store.introSeen)
        await pause()
        XCTAssertNil(rig.capsule)
    }

    /// Turned off in Settings while the sheet is up: it goes, seen, with no capsule, and AUTO goes too.
    func testTurnedOffInSettingsTheSheetAndAUTOGo() async {
        let rig = Rig(now: evening, meetsIntro: true)
        await introAtUnion(rig)
        rig.store.isOff = true
        rig.look.turnedOffInSettings()
        XCTAssertNil(rig.look.intro)
        XCTAssertTrue(rig.store.introSeen)
        XCTAssertFalse(rig.look.showsMark)
        await pause()
        XCTAssertNil(rig.capsule)
        XCTAssertEqual(rig.look.swapAuto, .off)
    }

    /// AUTO and `route_swapped`'s `auto` follow what keeps the route: on, held through the Undo hour or a route chosen by
    /// hand, off with the setting.
    func testAUTOStepsAsideWhileTheRidersChoiceHolds() async {
        let rig = Rig(now: evening)
        await turnAtUnion(rig)
        await eventually { rig.look.showsMark }
        XCTAssertEqual(rig.look.swapAuto, .on)

        await rig.look.undo()
        XCTAssertFalse(rig.look.showsMark, "the Undo hour holds the route")
        XCTAssertEqual(rig.look.swapAuto, .held)

        let chosen = Rig(now: evening)
        await turnAtUnion(chosen)
        await eventually { chosen.look.showsMark }
        chosen.look.chose(picked, by: .byHand)
        XCTAssertFalse(chosen.look.showsMark)
        XCTAssertEqual(chosen.look.swapAuto, .held)
    }

    /// Settings › Testing: the next turn by itself brings the sheet again, seen or not.
    func testShowIntroNextBringsItAgain() async {
        let rig = Rig(now: evening)
        XCTAssertTrue(rig.store.introSeen)
        rig.look.showIntroNext()
        await introAtUnion(rig)
    }

    // MARK: Quiet after 8 turns (TT-236)

    /// "Now from …" shows on the app's first 8 turns; from the 9th on a turn is quiet, and the route still turns.
    func testTheCapsuleShowsOnTheFirst8TurnsOnly() async {
        let rig = Rig(now: evening)
        for turn in 1...9 {
            rig.look.wentToBackground()
            let station = rig.schedule.route?.to
            rig.look.update(front)
            rig.location.send(station?.id == "UN" ? atUnion : atOakville)
            await eventually { rig.schedule.turnCount == turn }
            if turn <= DirectionRule.capsuleTurns {
                let name = StationNames.short(station?.name ?? "")
                await eventually { rig.capsule == .turned(station: name) }
            } else {
                await pause()
                XCTAssertNil(rig.capsule, "turn \(turn) is quiet")
            }
        }
        XCTAssertEqual(rig.store.turnsCounted, 8, "the count stops at 8")
    }

    /// Every turn the app makes counts: undone or not, after a ride, also when a bell's capsule took the capsule's place.
    /// A turn made with Switch does not, and nor does Undo's.
    func testWhichTurnsCount() async {
        let undone = Rig(now: evening)
        await turnAtUnion(undone)
        await undone.look.undo()
        XCTAssertEqual(undone.store.turnsCounted, 1)

        let afterARide = Rig(now: evening)
        afterARide.ride.arrival = arrival()
        afterARide.look.update(front)
        await eventually { afterARide.schedule.turnCount == 1 }
        XCTAssertEqual(afterARide.store.turnsCounted, 1)

        let bell = Rig(now: evening)
        bell.look.update(front)
        bell.location.send(atUnion)
        await eventually { bell.schedule.turnCount == 1 }
        bell.look.update(DirectionLook.Scene(isActive: true, isInFront: true, hasBellCapsule: true))
        await pause()
        XCTAssertNil(bell.capsule)
        XCTAssertEqual(bell.store.turnsCounted, 1)

        let switched = Rig(now: evening)
        await askAtUnion(switched)
        await switched.look.switchRoute()
        XCTAssertEqual(switched.schedule.turnCount, 1)
        XCTAssertEqual(switched.store.turnsCounted, 0)
    }

    /// With Reduce Motion on the names do not trade, so "Now from …" shows on every turn; the count still counts.
    func testWithReduceMotionTheCapsuleShowsOnEveryTurn() async {
        let store = DirectionStore(defaults: nil)
        for _ in 0..<12 { store.countTurn() }
        XCTAssertEqual(store.turnsCounted, 8)

        let quiet = Rig(store: store, now: evening)
        quiet.look.update(front)
        quiet.location.send(atUnion)
        await eventually { quiet.schedule.turnCount == 1 }
        await pause()
        XCTAssertNil(quiet.capsule)

        let reduced = Rig(store: store, now: evening)
        reduced.look.update(DirectionLook.Scene(isActive: true, isInFront: true, reduceMotion: true))
        reduced.location.send(atUnion)
        await eventually { reduced.schedule.turnCount == 1 && reduced.capsule != nil }
        XCTAssertEqual(reduced.capsule, .turned(station: "Union"))
        XCTAssertEqual(store.turnsCounted, 8)
    }

    /// The question and the line after Undo always show, whatever the count.
    func testTheQuestionAndTheLineAfterUndoAlwaysShow() async {
        let store = DirectionStore(defaults: nil)
        for _ in 0..<8 { store.countTurn() }

        let asked = Rig(store: store, now: evening)
        await askAtUnion(asked)
        XCTAssertEqual(asked.capsule, .asks(station: "Union"))

        // A quiet turn, then the swap button back from it: that is the Undo, with its line.
        let swapped = Rig(store: store, now: evening)
        swapped.look.update(front)
        swapped.location.send(atUnion)
        await eventually { swapped.schedule.turnCount == 1 }
        await pause()
        XCTAssertNil(swapped.capsule)
        swapped.schedule.route = route
        swapped.look.chose(route, by: .byHand)
        XCTAssertEqual(swapped.capsule, .kept)
        XCTAssertTrue(store.holdsUndo(for: route, at: swapped.clock.now))
    }

    // MARK: No events

    /// A turn and its Undo, the question shown, left and answered, and the turn after a ride send no event: each would
    /// say the rider is at their station now.
    func testTheLookSendsNoEvent() async {
        let recorder = RecordingAnalytics.install()

        let undone = Rig(now: evening)
        await turnAtUnion(undone)
        await undone.look.undo()

        let switched = Rig(now: evening)
        await askAtUnion(switched)
        await switched.look.switchRoute()

        let left = Rig(now: evening)
        await askAtUnion(left)
        left.look.wentToBackground()

        let afterARide = Rig(now: evening)
        afterARide.ride.arrival = arrival()
        afterARide.look.update(front)
        await eventually { afterARide.schedule.turnCount == 1 && afterARide.capsule != nil }

        let nothing = Rig(now: evening)
        nothing.look.update(front)
        nothing.location.send(atOakville)
        await eventually { nothing.outcome == .nothing(.alreadyCloser) }

        XCTAssertEqual(undone.schedule.turnCount, 2)
        XCTAssertEqual(switched.schedule.turnCount, 1)
        XCTAssertTrue(recorder.events.isEmpty, "\(recorder.names)")
        XCTAssertTrue(recorder.screens.isEmpty)
    }
}

/// A look with everything under it faked: Schedule's route, the reader, the store in memory, the clock and the ride. The capsule stays up until a test ends it, and the quick time and the limit are long unless
/// a test shortens them. The one-time strip comes at once with its turn unless a test gives it a delay.
@MainActor
private final class Rig {
    let schedule: FakeRouteTurning
    let location: FakeDirectionLocation
    let store: DirectionStore
    let clock: TestClock
    let ride: FakeRideSource
    let haptics: FakeHaptics
    let capsuleDelay: Duration
    let look: DirectionLook

    init(
        route: Route? = DirectionFixtures.route, permission: DirectionPermission = .allowed, isPrecise: Bool = true,
        stations: any StationRepository = DirectionFixtures.stations, store: DirectionStore? = nil, now: Date,
        track: @escaping @Sendable (Route, ServiceDay) async -> DirectionRule.Track? = { _, _ in nil },
        quick: Duration = .seconds(300), limit: Duration = .seconds(300), capsuleDelay: Duration = .milliseconds(20),
        markDelay: Duration = .milliseconds(10), introDelay: Duration = .milliseconds(20), playsSplash: Bool = false,
        meetsIntro: Bool = false
    ) {
        let schedule = FakeRouteTurning(route: route)
        let location = FakeDirectionLocation(permission: permission, isPrecise: isPrecise)
        // A test that relaunches the app passes the same store to a second rig.
        let store = store ?? DirectionStore(defaults: nil)
        // The first turn's sheet (TT-265) is seen unless a test is about it, so a first turn shows "Now from …".
        if !meetsIntro { store.introSeen = true }
        let clock = TestClock(now: now)
        let ride = FakeRideSource()
        let haptics = FakeHaptics()
        self.schedule = schedule
        self.location = location
        self.store = store
        self.clock = clock
        self.ride = ride
        self.haptics = haptics
        self.capsuleDelay = capsuleDelay
        look = DirectionLook(
            schedule: schedule, location: location, stations: stations, store: store, clock: clock, ride: ride,
            track: track,
            capsule: DirectionCapsuleModel(actionDuration: .seconds(300), plainDuration: .seconds(300)), haptics: haptics,
            quick: quick, limit: limit, capsuleDelay: capsuleDelay, markDelay: markDelay, introDelay: introDelay,
            liftFade: .zero, playsSplash: playsSplash
        )
    }

    /// The capsule on Schedule.
    var capsule: DirectionCapsule.Kind? { look.capsule.shown?.kind }
    /// What the last look did.
    var outcome: DirectionRule.Outcome? { look.lastLook?.outcome }
}

/// Schedule's wait for the look on a return (`cameBack(_:)`), run beside the test as Schedule's own arrival runs beside
/// the screen: `didTurn` is nil while the look keeps Schedule waiting, then its answer. A test polls it, so a wait the
/// look never ends fails that test instead of holding up the whole run.
@MainActor
private final class ComingBack {
    private(set) var didTurn: Bool?

    init(to look: DirectionLook, _ scene: DirectionLook.Scene) {
        Task { self.didTurn = await look.cameBack(scene) }
    }
}

/// A station list that cannot be read: the first timetable is still downloading.
private struct FailingStations: StationRepository {
    func stations() async throws -> [Station] { throw URLError(.notConnectedToInternet) }
    func route(from: Station, to: Station) async throws -> Route { Route(from: from, to: to, line: nil) }
}
