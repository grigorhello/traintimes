import XCTest
@testable import TrainTimes

/// TT-118, TT-163, TT-274 (D142): every fact shown comes from the feed or the schedule, and a missing estimate is left out,
/// never guessed. The top card, the stops card and My trains at the foot.
@MainActor
final class TripDetailsViewModelTests: XCTestCase {
    private let formatter = TimeFormatter(format: .twelveHour)

    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    // MARK: The stops card

    func testOnTimeTrip() async throws {
        let model = try await TripDetailsViewModel.loadedFixture()
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.title, "7:32 AM train")
        XCTAssertEqual(model.route.line?.name, "Lakeshore West")
        XCTAssertEqual(details.origin, "Oakville GO")
        XCTAssertEqual(details.destination, "Union Station GO")
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:32 AM"))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:12 AM"), "The feed gives no arrival estimate for this trip")
        XCTAssertEqual(details.rideLine, "40 min ride")
        XCTAssertFalse(details.isExpress)
        XCTAssertFalse(details.isCancelled)
        XCTAssertFalse(details.isTrainCancelled)
        XCTAssertFalse(details.hasDeparted)
        XCTAssertEqual(details.stops.map(\.time.value), ["7:32 AM", "7:40 AM", "7:46 AM", "7:52 AM", "7:57 AM", "8:04 AM", "8:12 AM"])
        XCTAssertEqual(details.stops.map(\.time.isLate), Array(repeating: false, count: 7))
        XCTAssertEqual(details.stops.map(\.isEnd), [true, false, false, false, false, false, true])
        XCTAssertTrue(details.skips.isEmpty, "the fixture's Mimico id is not GO's: no stretch is known")
        XCTAssertTrue(details.showsDirections)
    }

    /// Delayed: every time is the expected one in delay-ink over the scheduled one struck (TT-274 brings the struck times
    /// back, revising D96).
    func testDelayedStrikesTheScheduledTimes() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.delayed, hasAlert: true)
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:41 AM", scheduled: "7:32 AM", isLate: true))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:21 AM", scheduled: "8:12 AM", isLate: true))
        XCTAssertEqual(details.rideLine, "40 min ride")
        XCTAssertEqual(details.stops.map(\.name), [
            "Oakville GO", "Clarkson GO", "Port Credit GO", "Long Branch GO", "Mimico GO", "Exhibition GO", "Union Station GO",
        ])
        XCTAssertEqual(details.stops.map(\.time.value), ["7:41 AM", "7:49 AM", "7:55 AM", "8:01 AM", "8:06 AM", "8:13 AM", "8:21 AM"])
        XCTAssertEqual(details.stops.map(\.time.scheduled), ["7:32 AM", "7:40 AM", "7:46 AM", "7:52 AM", "7:57 AM", "8:04 AM", "8:12 AM"])
        XCTAssertTrue(details.stops.allSatisfy(\.time.isLate))
    }

    /// Timetable only: the scheduled times in ink, the Express fact line on an express train.
    func testTimetableOnly() async throws {
        let model = try await TripDetailsViewModel.timetableOnlyFixture()
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:58 AM"))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:38 AM"))
        XCTAssertTrue(details.isExpress)
        XCTAssertEqual(details.rideLine, "40 min ride")
    }

    /// Acceptance: a trip with no estimate shows only scheduled values.
    func testNoEstimateShowsOnlyScheduledValues() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(tripId: "LW-0821-20261105")
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.departure, TripDetails.Time(value: "8:21 AM"))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "9:01 AM"))
        XCTAssertTrue(details.isExpress)
        XCTAssertEqual(details.stops.first?.time, TripDetails.Time(value: "8:21 AM"))
        XCTAssertEqual(details.stops.last?.time, TripDetails.Time(value: "9:01 AM"))
        XCTAssertEqual(model.departureHero(formatter)?.status?.look, .scheduled, "No live status: Scheduled, as on the card (D50)")
    }

    /// Stale live data drops every estimate (D13): the scheduled times, and the grey Scheduled status.
    func testStaleDataShowsNoEstimates() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.delayed, minutesLater: 5)
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:32 AM"))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:12 AM"))
        XCTAssertEqual(details.stops.first?.time, TripDetails.Time(value: "7:32 AM"))
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.status, DepartureHero.Status(text: "Scheduled", look: .scheduled))
        XCTAssertNil(hero.struck)
    }

    func testOfflineShowsScheduledAndNoPlatform() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.offline)
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.status?.look, .scheduled)
        XCTAssertNil(hero.platform, "A cached platform may have changed")
    }

    func testCancelledStrikesTheTripAndShowsNoFacts() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.cancelled)
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertTrue(details.isCancelled)
        XCTAssertTrue(details.isTrainCancelled, "Every stop time is struck only for a cancelled train")
        XCTAssertFalse(details.isExpress)
        XCTAssertTrue(details.skips.isEmpty)
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:32 AM"))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:12 AM"))
        XCTAssertFalse(details.showsDirections)
    }

    func testDepartedShowsTheActualTimesInGrey() async throws {
        let model = try await TripDetailsViewModel.departedFixture()
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertTrue(model.hasDeparted)
        XCTAssertTrue(details.hasDeparted)
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:43 AM", scheduled: "7:32 AM", isLate: true))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:23 AM", scheduled: "8:12 AM", isLate: true))
        XCTAssertEqual(details.stops.last?.time.value, "8:23 AM")
        XCTAssertFalse(details.showsDirections)
    }

    /// A stop the live feed skips keeps its row with its scheduled time, and the list does not fold.
    func testSkippedStopKeepsItsRowAndTheListStaysOpen() async throws {
        let model = try await TripDetailsViewModel.departedFixture(skipping: ["MO"])
        let details = try XCTUnwrap(model.details(formatter))
        let mimico = try XCTUnwrap(details.stops.first { $0.id == "MO" })
        XCTAssertTrue(mimico.isSkipped)
        XCTAssertEqual(mimico.time, TripDetails.Time(value: "7:57 AM"))
        XCTAssertFalse(details.folds)
        XCTAssertEqual(details.rows(open: false).count, 7)
    }

    func testLongTripFoldsToFourStations() async throws {
        let model = try await TripDetailsViewModel.longTripFixture()
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.origin, "West Harbour GO")
        XCTAssertEqual(details.destination, "Union Station GO")
        XCTAssertEqual(details.rideLine, "1 h 4 min ride", "TT-246, D123")
        XCTAssertTrue(details.folds)
        XCTAssertEqual(details.hidden, 2...9)
        let rows = details.rows(open: false)
        XCTAssertEqual(rows.map(\.id), ["stop.WH", "stop.AL", "fold", "stop.EX", "stop.UN"])
        XCTAssertEqual(rows[2], .fold(words: "8 more stops", isOpen: false, hasSkip: false))
        XCTAssertEqual(model.myTrainControl(formatter)?.state, .add)
    }

    /// The fold rule (D142): five stations show whole; from six the first, the next, "N more stops", the one before the
    /// last and the last; open, "Hide stops" stays where the fold row was.
    func testTheStopsFoldFromSixStations() {
        XCTAssertFalse(trip(stops: 5).folds)
        XCTAssertEqual(trip(stops: 5).rows(open: false).count, 5)

        let six = trip(stops: 6)
        XCTAssertEqual(six.rows(open: false).map(\.id), ["stop.S0", "stop.S1", "fold", "stop.S4", "stop.S5"])
        XCTAssertEqual(six.rows(open: false)[2], .fold(words: "2 more stops", isOpen: false, hasSkip: false))

        let open = trip(stops: 7).rows(open: true)
        XCTAssertEqual(open.map(\.id), ["stop.S0", "stop.S1", "fold", "stop.S2", "stop.S3", "stop.S4", "stop.S5", "stop.S6"])
        XCTAssertEqual(open[2], .fold(words: "Hide stops", isOpen: true, hasSkip: false))
    }

    /// A skipped stretch shows as its own row; folded inside the fold, its bolt goes onto the fold row.
    func testASkippedStretchInsideTheFoldPutsItsBoltOnTheFoldRow() {
        let inside = trip(stops: 7, skips: [TripDetails.Skip(after: 2, words: "Skips 2 stations")])
        XCTAssertEqual(inside.rows(open: false).map(\.id), ["stop.S0", "stop.S1", "fold", "stop.S5", "stop.S6"])
        XCTAssertEqual(inside.rows(open: false)[2], .fold(words: "3 more stops", isOpen: false, hasSkip: true))
        XCTAssertEqual(
            inside.rows(open: true).map(\.id),
            ["stop.S0", "stop.S1", "fold", "stop.S2", "skip.2", "stop.S3", "stop.S4", "stop.S5", "stop.S6"]
        )

        let outside = trip(stops: 7, skips: [TripDetails.Skip(after: 0, words: "Skips 1 station"), .init(after: 5, words: "x")])
        XCTAssertEqual(
            outside.rows(open: false).map(\.id), ["stop.S0", "skip.0", "stop.S1", "fold", "stop.S5", "skip.5", "stop.S6"]
        )
        XCTAssertEqual(outside.rows(open: false)[3], .fold(words: "3 more stops", isOpen: false, hasSkip: false))
    }

    /// An express from Clarkson to Union that stops nowhere between: one row "Skips 4 stations" on GO's line order.
    func testAnExpressSaysTheStationsItSkips() async throws {
        let model = try await TripDetailsViewModel.expressFixture()
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertTrue(details.isExpress)
        XCTAssertEqual(details.skips, [TripDetails.Skip(after: 0, words: "Skips 4 stations")])
        XCTAssertEqual(details.rows(open: false).map(\.id), ["stop.CL", "skip.0", "stop.UN"])

        let stopping = try await TripDetailsViewModel.expressFixture(extraStops: true)
        XCTAssertEqual(stopping.details(formatter)?.skips, [
            TripDetails.Skip(after: 0, words: "Skips 1 station"), TripDetails.Skip(after: 1, words: "Skips 2 stations"),
        ])
    }

    /// TT-275 (D143): GO's bikes word follows "Express" on the first fact line; nothing when GO says nothing, and none on a
    /// cancelled train.
    func testTheFactLineSaysWhatGOSaysOfBikes() async throws {
        let allowed = try await TripDetailsViewModel.amenitiesFixture().details(formatter)
        XCTAssertEqual(allowed?.isExpress, false)
        XCTAssertEqual(allowed?.bikesWords, "Bikes allowed")

        let rushHour = try await TripDetailsViewModel.expressFixture(bikes: .notAllowed).details(formatter)
        XCTAssertEqual(rushHour?.isExpress, true)
        XCTAssertEqual(rushHour?.bikesWords, "No bikes")

        let unknown = try await TripDetailsViewModel.amenitiesFixture(bikes: nil).details(formatter)
        XCTAssertNotNil(unknown)
        XCTAssertNil(unknown?.bikesWords)

        let cancelled = try await TripDetailsViewModel.amenitiesFixture(cancelled: true).details(formatter)
        XCTAssertEqual(cancelled?.isTrainCancelled, true)
        XCTAssertNil(cancelled?.bikes)
    }

    /// TT-275 (D143): a station GO marks not step-free says so under its name; the others say nothing, and a cancelled
    /// train says it nowhere.
    func testStationsWithoutStepFreeAccessSaySo() async throws {
        let details = try await TripDetailsViewModel.amenitiesFixture().details(formatter)
        XCTAssertEqual(details?.stops.filter(\.lacksStepFree).map(\.name), ["Long Branch GO", "Mimico GO"])
        XCTAssertEqual(details?.stops.count, 5)

        let cancelled = try await TripDetailsViewModel.amenitiesFixture(cancelled: true).details(formatter)
        XCTAssertEqual(cancelled?.stops.contains(where: \.lacksStepFree), false)
    }

    /// The fold row plays Tick and sends `trip_stops_toggled`.
    func testTheFoldRowTicksAndIsCounted() async throws {
        let recorder = RecordingAnalytics.install()
        let haptics = FakeHaptics()
        let model = TripDetailsViewModel(
            route: AlertFixtures.route, key: TripKey(serviceDay: ServiceDay(year: 2026, month: 11, day: 5), tripId: "A"),
            repository: StubScheduleRepository(tripList: [], live: .empty, stopList: []), clock: FixedClock(now: .now),
            haptics: haptics
        )
        model.stopsToggled(open: true, stops: 7)
        XCTAssertEqual(recorder.events, [AnalyticsEvent.tripStopsToggled(open: true, stops: 7)])
        XCTAssertEqual(haptics.played, [.tick])
    }

    // MARK: The top card (TT-207 for every train; TT-274)

    func testTheNextTrainCountsDown() async throws {
        let model = try await TripDetailsViewModel.loadedFixture()
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.state, .running)
        XCTAssertEqual(hero.line, "7:32 AM departs in")
        XCTAssertEqual(hero.number, "11 min")
        XCTAssertEqual(hero.countdown, "11 min")
        XCTAssertNil(hero.struck)
        XCTAssertEqual(hero.status, DepartureHero.Status(text: "On time", look: .onTime))
        XCTAssertEqual(hero.platform, "2")
        XCTAssertTrue(hero.showsPlatform)
        XCTAssertFalse(hero.showsBolt)
        XCTAssertTrue(model.followsClock)
    }

    /// TT-246 (D123): the next train hours away counts down in hours, as on Schedule. 3:31 AM, the 7:32 in 241 min.
    func testTheTopCardCountsDownInHours() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(minutesLater: -230)
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.line, "7:32 AM departs in")
        XCTAssertEqual(hero.number, "4 h 1 min")
    }

    /// Late: the scheduled time struck before the kicker, the countdown to the expected time, the delay said once.
    func testALateTrainStrikesTheScheduledTime() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.delayed)
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.struck, "7:32 AM")
        XCTAssertEqual(hero.line, "7:41 AM departs in")
        XCTAssertEqual(hero.number, "20 min")
        XCTAssertEqual(hero.status, DepartureHero.Status(text: "9 min late", look: .delayed(minutes: 9)))
        XCTAssertTrue(hero.runsLate)
    }

    /// A later train has no countdown: "Departs at" over its time; late, "~~7:58 AM~~ departs at" over the late time.
    /// Express: the bolt after the big number.
    func testALaterTrainSaysDepartsAt() async throws {
        let onTimeModel = try await TripDetailsViewModel.loadedFixture(tripId: "LW-0758-20261105")
        let onTime = try XCTUnwrap(onTimeModel.departureHero(formatter))
        XCTAssertEqual(onTime.line, "Departs at")
        XCTAssertEqual(onTime.number, "7:58 AM")
        XCTAssertNil(onTime.countdown)
        XCTAssertNil(onTime.struck)
        XCTAssertTrue(onTime.showsBolt)

        let lateModel = try await TripDetailsViewModel.laterDelayedFixture()
        let late = try XCTUnwrap(lateModel.departureHero(formatter))
        XCTAssertEqual(late.struck, "7:58 AM")
        XCTAssertEqual(late.line, "departs at")
        XCTAssertEqual(late.number, "8:07 AM")
        XCTAssertEqual(late.status?.text, "9 min late")
    }

    /// Timetable only: the same card, the grey Scheduled status, the dash pill.
    func testTheTopCardOnTheTimetableOnly() async throws {
        let model = try await TripDetailsViewModel.timetableOnlyFixture()
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.line, "Departs at", "7:32 AM is the next train")
        XCTAssertEqual(hero.number, "7:58 AM")
        XCTAssertEqual(hero.status, DepartureHero.Status(text: "Scheduled", look: .scheduled))
        XCTAssertNil(hero.platform)
    }

    /// The express fixture, 9 min late: struck time, late countdown, Platform 4 and the bolt.
    func testALateExpressShowsTheBolt() async throws {
        let model = try await TripDetailsViewModel.expressFixture(late: 9)
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.struck, "8:21 AM")
        XCTAssertEqual(hero.line, "8:30 AM departs in")
        XCTAssertEqual(hero.number, "20 min")
        XCTAssertEqual(hero.platform, "4")
        XCTAssertTrue(hero.showsBolt)
    }

    /// Cancelled: the time struck, "Cancelled", the next train that still runs today, no pill and no bolt; the countdown
    /// moves to that next train.
    func testACancelledTrainNamesTheNextTrain() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.cancelled)
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.state, .cancelled)
        XCTAssertEqual(hero.struck, "7:32 AM")
        XCTAssertEqual(hero.number, "Cancelled")
        XCTAssertEqual(hero.nextTrain, "7:58 AM")
        XCTAssertNil(hero.status)
        XCTAssertNil(hero.countdown)
        XCTAssertFalse(hero.showsPlatform)
        XCTAssertFalse(hero.showsBolt)

        let next = try await TripDetailsViewModel.loadedFixture(.cancelled, tripId: "LW-0758-20261105")
        XCTAssertEqual(next.departureHero(formatter)?.countdown, "37 min")
    }

    /// Departed: the time it left over a grey "Departed", no pill.
    func testADepartedTrainSaysDeparted() async throws {
        let model = try await TripDetailsViewModel.departedFixture()
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.state, .departed)
        XCTAssertEqual(hero.line, "7:43 AM")
        XCTAssertEqual(hero.number, "Departed")
        XCTAssertNil(hero.status)
        XCTAssertFalse(hero.showsPlatform)
        XCTAssertFalse(model.followsClock)
    }

    /// Another day names it over the clock time.
    func testTheTopCardNamesAnotherDay() {
        let thursday = ServiceDay(year: 2026, month: 11, day: 5)
        XCTAssertNil(TripDetailsViewModel.atLine(thursday, today: thursday))
        XCTAssertEqual(TripDetailsViewModel.atLine(thursday.adding(days: 1), today: thursday), "Departs tomorrow at")
        XCTAssertEqual(TripDetailsViewModel.atLine(thursday.adding(days: 4), today: thursday), "Departs Monday at")
        XCTAssertEqual(TripDetailsViewModel.atLine(thursday.adding(days: 8), today: thursday), "Departs Fri 13 at")
    }

    // MARK: Boarding at the platform (TT-233, D114)

    /// A train standing at its platform shows "Boarding now" and the filled pill, alerted or not, next or not.
    func testATrainStandingAtItsPlatformSaysBoardingNow() async throws {
        let rig = try await TripBoardingRig.opened(TripBoardingRig.laterTrain, hour: 7, minute: 29, metres: 120)
        XCTAssertFalse(rig.model.hasAlert)
        XCTAssertNotEqual(rig.model.nextDepartureId, rig.model.key, "the 7:32 AM train is the next one")
        let hero = try XCTUnwrap(rig.model.departureHero(formatter))
        XCTAssertTrue(hero.isBoarding)
        XCTAssertEqual(hero.status, DepartureHero.Status(text: "Boarding now", look: .boarding))
        XCTAssertEqual(hero.line, "Departs at")
        XCTAssertEqual(hero.number, "7:58 AM", "a later train keeps its clock time")
        XCTAssertEqual(hero.platform, "3")
        XCTAssertFalse(rig.model.followsClock, "a clock time does not tick")

        let next = try await TripBoardingRig.opened(TripBoardingRig.nextTrain, hour: 7, minute: 24, metres: 120)
        let counting = try XCTUnwrap(next.model.departureHero(formatter))
        XCTAssertTrue(counting.isBoarding)
        XCTAssertEqual(counting.line, "7:32 AM departs in")
        XCTAssertEqual(counting.countdown, "8 min")
    }

    /// It stays while the train stands there past its time: the number reads "Departing", Add and Directions stay.
    func testBoardingPastItsTimeReadsDeparting() async throws {
        let rig = try await TripBoardingRig.opened(TripBoardingRig.laterTrain, hour: 7, minute: 29, metres: 120)
        await rig.sight(metres: 140, hour: 7, minute: 58, second: 40)

        let hero = try XCTUnwrap(rig.model.departureHero(formatter))
        XCTAssertTrue(hero.isBoarding)
        XCTAssertEqual(hero.number, "Departing")
        XCTAssertEqual(hero.countdown, "Departing")
        XCTAssertEqual(rig.model.nextDepartureId, rig.model.key, "the 7:32 AM train left by the clock; this one has not left")
        XCTAssertTrue(rig.model.followsClock)
        XCTAssertFalse(rig.model.hasDeparted)
        XCTAssertEqual(rig.model.myTrainControl(formatter)?.state, .add)
        XCTAssertEqual(rig.model.details(formatter)?.showsDirections, true)
    }

    /// A later poll places the train 900 m down the line: "Departed", no Add, no Directions, the rows grey.
    func testTheTrainMovingOffSaysDeparted() async throws {
        let rig = try await TripBoardingRig.opened(TripBoardingRig.laterTrain, hour: 7, minute: 58, second: 40, metres: 140)
        await rig.sight(metres: 900, hour: 7, minute: 59, second: 10)

        XCTAssertEqual(rig.model.departureHero(formatter)?.state, .departed)
        XCTAssertTrue(rig.model.hasDeparted)
        XCTAssertNil(rig.model.myTrainControl(formatter), "not in My trains and gone: nothing to add")
        let details = try XCTUnwrap(rig.model.details(formatter))
        XCTAssertTrue(details.hasDeparted)
        XCTAssertFalse(details.showsDirections)
        XCTAssertFalse(rig.model.followsClock)
    }

    /// With no position nothing is said of boarding: the last 2 min count on, and the train leaves at its time by the
    /// clock. A train 2 km away 80 s before its time is not boarding either.
    func testWithNoPositionTheCardFollowsTheClock() async throws {
        let rig = try await TripBoardingRig.opened(TripBoardingRig.nextTrain, hour: 7, minute: 30, second: 30, metres: nil)
        let hero = try XCTUnwrap(rig.model.departureHero(formatter))
        XCTAssertEqual(hero.line, "7:32 AM departs in")
        XCTAssertEqual(hero.countdown, "1 min")
        XCTAssertFalse(hero.isBoarding)

        await rig.sight(metres: 2_000, hour: 7, minute: 30, second: 40)
        XCTAssertEqual(rig.model.departureHero(formatter)?.isBoarding, false)

        await rig.sight(metres: nil, hour: 7, minute: 32)
        XCTAssertEqual(rig.model.departureHero(formatter)?.state, .departed, "departed at its time, by the clock")
        XCTAssertTrue(rig.model.hasDeparted)
    }

    /// `boarding_shown` goes once per train per day from Trip details, however often the sheet ticks, reloads or opens
    /// again, and never on the clock alone.
    func testBoardingShownIsCountedOnceFromTripDetails() async throws {
        let recorder = RecordingAnalytics.install()
        let counted = BoardingShown(defaults: .ephemeral())
        let rig = try await TripBoardingRig.opened(
            TripBoardingRig.laterTrain, hour: 7, minute: 29, metres: 120, boardingShown: counted
        )
        rig.model.tick()
        await rig.sight(metres: 130, hour: 7, minute: 30)
        XCTAssertEqual(recorder.events, [.boardingShown(minutesBefore: 29, surface: .trip)])

        _ = try await TripBoardingRig.opened(TripBoardingRig.laterTrain, hour: 7, minute: 31, metres: 120, boardingShown: counted)
        _ = try await TripBoardingRig.opened(
            TripBoardingRig.nextTrain, hour: 7, minute: 31, metres: nil, boardingShown: BoardingShown(defaults: .ephemeral())
        )
        XCTAssertEqual(recorder.names, ["boarding_shown"])
    }

    // MARK: My trains (TT-274, D142)

    /// The control reads the train's one alert, live: Add with the outline bell; In My trains with the repeat days; Off
    /// while switched off on the My trains tab.
    func testTheControlReadsTheTrainsAlert() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let model = try await alertModel(rules)
        let add = try XCTUnwrap(model.myTrainControl(formatter))
        XCTAssertEqual(add.state, .add)
        XCTAssertEqual(add.value, "add")
        XCTAssertEqual(add.face, .off)

        let trip = try XCTUnwrap(model.departure?.trip)
        var alert = AlertRule(kind: .repeating, trip: trip, route: model.route, weekdays: [1, 2, 3, 4, 5])
        await rules.save(alert)
        let saved = try XCTUnwrap(model.myTrainControl(formatter))
        XCTAssertEqual(saved.state, .saved)
        XCTAssertEqual(saved.face, .on)
        XCTAssertEqual(saved.days.map(\.letter), ["M", "T", "W", "T", "F", "S", "S"])
        XCTAssertEqual(saved.days.map(\.isOn), [true, true, true, true, true, false, false])
        XCTAssertNil(saved.dayWord)

        alert.paused = true
        await rules.save(alert)
        XCTAssertEqual(model.myTrainControl(formatter)?.state, .off)
        XCTAssertEqual(model.myTrainControl(formatter)?.value, "off")
    }

    /// Add saves the train for its day and opens the sheet: Thursday lit, "Today" on the button, `my_train_sheet_opened`
    /// with source add. No capsule.
    func testAddSavesForTheDayAndOpensTheSheet() async throws {
        let recorder = RecordingAnalytics.install()
        let rules = AlertFixtures.rules(FakeAlertServer())
        let model = try await alertModel(rules)

        await model.addToMyTrains(form: .button)
        XCTAssertEqual(rules.rules.map(\.kind), [.thisTrip])
        XCTAssertTrue(model.isMyTrainSheetOpen)
        let control = try XCTUnwrap(model.myTrainControl(formatter))
        XCTAssertEqual(control.state, .saved)
        XCTAssertEqual(control.dayWord, "Today")
        XCTAssertTrue(control.days.isEmpty)
        let sheet = try XCTUnwrap(model.myTrainSheet(formatter))
        XCTAssertEqual(sheet.subtitle, "7:32 AM · Oakville to Union")
        XCTAssertEqual(sheet.days.map(\.isOn), [false, false, false, true, false, false, false], "the fixture's day is a Thursday")
        XCTAssertEqual(sheet.lines, [.lockScreen, .headsUp, .buzz])
        XCTAssertFalse(sheet.isOff)
        XCTAssertFalse(sheet.notificationsOff)
        XCTAssertNil(model.capsule)
        XCTAssertTrue(recorder.events.contains(AnalyticsEvent.myTrainSheetOpened(source: .add, form: .button, repeats: false)))

        model.closeMyTrain()
        XCTAssertFalse(model.isMyTrainSheetOpen)
        model.openMyTrain(form: .bell)
        XCTAssertTrue(model.isMyTrainSheetOpen)
        XCTAssertEqual(recorder.events.last, AnalyticsEvent.myTrainSheetOpened(source: .saved, form: .bell, repeats: false))
    }

    /// The one-day rule: lighting any day makes it repeat and keeps its own day, under the same id, shown at once with
    /// Tick; its own day alone changes nothing; the last lit day stays lit.
    func testADayCircleMakesAOneDayTrainRepeatAndKeepsItsDay() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let haptics = FakeHaptics()
        let model = try await alertModel(rules, haptics: haptics)
        await model.addToMyTrains(form: .button)
        let id = try XCTUnwrap(rules.rules.first?.id)

        model.tapMyTrainDay(4)
        XCTAssertEqual(rules.rules.first?.kind, .thisTrip, "its own day alone changes nothing")

        model.tapMyTrainDay(1)
        XCTAssertEqual(model.myTrainSheet(formatter)?.days.map(\.isOn), [true, false, false, true, false, false, false], "at once")
        XCTAssertEqual(haptics.played.last, .tick)
        await eventually { rules.rules.first?.kind == .repeating }
        XCTAssertEqual(rules.rules.map(\.id), [id], "the same train")
        XCTAssertEqual(rules.rules.first?.weekdays, [1, 4])
        XCTAssertEqual(model.myTrainControl(formatter)?.days.map(\.isOn), [true, false, false, true, false, false, false])

        model.tapMyTrainDay(4)
        await eventually { rules.rules.first?.weekdays == [1] }
        XCTAssertNotNil(model.myTrainSheet(formatter), "the sheet stays without this train's day")

        let ticks = haptics.played.filter { $0 == .tick }.count
        model.tapMyTrainDay(1)
        XCTAssertEqual(model.myTrainSheet(formatter)?.days.first?.isOn, true, "the last lit day stays lit")
        XCTAssertEqual(haptics.played.filter { $0 == .tick }.count, ticks, "nothing changed, nothing played")
    }

    /// Switched off on the My trains tab: the circles take no tap, Turn on switches it on again with Rail joint.
    func testTurnOnSwitchesAnOffTrainBackOn() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let haptics = FakeHaptics()
        let model = try await alertModel(rules, haptics: haptics)
        let trip = try XCTUnwrap(model.departure?.trip)
        await rules.save(AlertRule(kind: .repeating, trip: trip, route: model.route, weekdays: [1, 2, 3, 4, 5], paused: true))
        XCTAssertEqual(model.myTrainSheet(formatter)?.isOff, true)

        model.tapMyTrainDay(6)
        XCTAssertEqual(rules.rules.first?.weekdays, [1, 2, 3, 4, 5], "no tap while off")

        await model.turnMyTrainOn()
        XCTAssertEqual(rules.rules.first?.paused, false)
        XCTAssertEqual(model.myTrainControl(formatter)?.state, .saved)
        XCTAssertEqual(haptics.played.last, .railJoint)
    }

    /// A day change the server cannot take goes back with Fail and "Couldn't change days".
    func testAFailedDayChangeGoesBackWithFail() async throws {
        let server = FakeAlertServer()
        let rules = AlertFixtures.rules(server)
        let haptics = FakeHaptics()
        let model = try await alertModel(rules, haptics: haptics)
        await model.addToMyTrains(form: .button)

        await server.setFailing(true)
        model.tapMyTrainDay(1)
        await eventually { model.capsule?.kind == .failed(.changeDays) }
        XCTAssertEqual(rules.rules.first?.kind, .thisTrip, "back to what was saved")
        XCTAssertEqual(haptics.played.last, .fail)
    }

    /// With notifications off Add saves nothing: the bell shakes, the notifications-off sheet rises over Trip details
    /// (TT-294, D157), no capsule and no My train sheet.
    func testARefusalShowsTheNotificationsSheetAndNoMyTrainSheet() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer(), permission: .off)
        let model = try await alertModel(rules)

        await model.addToMyTrains(form: .bell)
        XCTAssertNil(model.capsule)
        XCTAssertEqual(model.bells?.notificationsSheet?.trip, model.departure?.trip)
        XCTAssertEqual(model.bellShakes, 1)
        XCTAssertEqual(model.bell, .off)
        XCTAssertTrue(rules.rules.isEmpty)
        XCTAssertFalse(model.isMyTrainSheetOpen)
        XCTAssertEqual(model.myTrainControl(formatter)?.state, .add)
    }

    /// The sheet's lines: the heads-up alone while the Lock Screen card is off; the notifications card while iOS
    /// notifications are off.
    func testTheSheetSaysOnlyWhatTheRiderGets() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer(), permission: .off)
        let lockCard = LockCardStore(defaults: nil)
        lockCard.isOff = true
        let model = try await alertModel(rules, lockCard: lockCard)
        let trip = try XCTUnwrap(model.departure?.trip)
        await rules.save(AlertRule(kind: .repeating, trip: trip, route: model.route, weekdays: [1, 2, 3, 4, 5]))
        await rules.refreshPermission()

        let sheet = try XCTUnwrap(model.myTrainSheet(formatter))
        XCTAssertEqual(sheet.lines, [.headsUp])
        XCTAssertTrue(sheet.notificationsOff)
    }

    /// Remove from My trains closes the sheet and hands the train to where the sheet was opened from.
    func testRemoveClosesTheSheetAndHandsTheTrainOn() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let model = try await alertModel(rules)
        await model.addToMyTrains(form: .button)
        let id = try XCTUnwrap(rules.rules.first?.id)
        var removed: AlertRule?
        model.onRemoveAlert = { removed = $0 }

        model.removeAlert()
        XCTAssertFalse(model.isMyTrainSheetOpen)
        XCTAssertEqual(removed?.id, id)
    }

    /// Not offered for a cancelled train or one that has left, unless it is in My trains.
    func testNoAddOnceCancelledUnlessSaved() async throws {
        let cancelled = try await TripDetailsViewModel.loadedFixture(.cancelled)
        XCTAssertNil(cancelled.myTrainControl(formatter))
        XCTAssertFalse(cancelled.offersMyTrains)
        let saved = try await TripDetailsViewModel.loadedFixture(.cancelled, hasAlert: true)
        XCTAssertEqual(saved.myTrainControl(formatter)?.state, .saved)
        let scheduled = try await TripDetailsViewModel.loadedFixture(tripId: "LW-0821-20261105", minutesLater: 61)
        XCTAssertNil(scheduled.myTrainControl(formatter), "its scheduled 8:21 AM has passed")
    }

    /// Time changed: the card alone, its sentence, no My trains control, and Pick a new train handing the alert to the
    /// door; opened from the My trains tab by the alert's id, with no train to look it up by.
    func testATimeChangedAlertIsTheCardAlone() async throws {
        let rule = AlertsFixtures.burlington
        let rules = await AlertsFixtures.rules(FakeAlertServer(), reviewNeeded: [rule])
        let repository = try FixtureScheduleRepository(bundle: Bundle(for: Self.self))
        let model = TripDetailsViewModel(
            route: AlertsFixtures.burlingtonToUnion, key: try XCTUnwrap(rule.trip), repository: repository,
            clock: FixedClock(now: repository.now), alerts: rules,
            bells: AlertBellModel(rules: rules, refusalDelay: .zero, afterPrompt: {}), alertID: rule.id
        )
        await model.load()

        let card = try XCTUnwrap(model.changedCard(formatter))
        XCTAssertEqual(card.changedLine, "8:05 AM is no longer in the timetable.")
        XCTAssertNil(model.myTrainControl(formatter))
        XCTAssertNil(model.myTrainSheet(formatter))

        var picked: AlertRule?
        model.onPickNewTrain = { picked = $0 }
        model.pickNewTrain()
        XCTAssertEqual(picked?.id, rule.id)
    }

    /// The top card counts the minutes whenever the My trains card does: the 7:58 AM train in My trains, 37 min out,
    /// counts down although it is not the next train.
    func testTheTopCardCountsDownForASavedTrainWithinTheHour() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let model = try await alertModel(rules, tripId: "LW-0758-20261105")
        XCTAssertNil(model.departureHero(formatter)?.countdown, "not saved: a clock time")

        await model.addToMyTrains(form: .button)
        XCTAssertEqual(model.departureHero(formatter)?.countdown, "37 min")
        XCTAssertTrue(model.followsClock)
    }

    // MARK: Directions (TT-188, D64)

    /// The button opens Apple Maps with directions to the departure station, at its place from the feed.
    func testDirectionsOpenMapsAtTheDepartureStation() async throws {
        let maps = FakeMapsOpener()
        let model = try await directionsFixture(.delayed, maps: maps)
        XCTAssertEqual(model.details(formatter)?.showsDirections, true, "A delayed train that has not left yet")
        model.openDirections()
        XCTAssertEqual(maps.opened, [.init(name: "Oakville GO", place: GeoPoint(latitude: 43.455594, longitude: -79.682242))])
    }

    // MARK: Which maps app (TT-276, D144)

    private var oakville: GeoPoint { GeoPoint(latitude: 43.455594, longitude: -79.682242) }

    func testWithOnlyAppleMapsDirectionsOpensItAtOnce() async throws {
        let maps = FakeMapsOpener()
        let settings = AppSettings(defaults: .ephemeral())
        let model = try await directionsFixture(.delayed, maps: maps, installed: [.apple], settings: settings)
        let analytics = RecordingAnalytics.install()
        model.openDirections()
        XCTAssertNil(model.mapsQuestion, "one maps app: never asks")
        XCTAssertEqual(maps.opened, [.init(name: "Oakville GO", place: oakville, app: .apple)])
        XCTAssertNil(settings.mapsApp, "nothing chosen, nothing kept")
        XCTAssertEqual(analytics.events, [AnalyticsEvent("directions_opened", ["app": .string("apple"), "asked": .bool(false)])])
    }

    func testWithTwoAppsTheFirstTapAsksAndTheChoiceOpensFromThenOn() async throws {
        let maps = FakeMapsOpener()
        let haptics = FakeHaptics()
        let settings = AppSettings(defaults: .ephemeral())
        let model = try await directionsFixture(
            .delayed, maps: maps, installed: [.apple, .google, .waze], settings: settings, haptics: haptics
        )
        let analytics = RecordingAnalytics.install()
        model.openDirections()
        XCTAssertEqual(model.mapsQuestion, [.apple, .google, .waze], "Open directions in, the apps on the iPhone")
        XCTAssertTrue(maps.opened.isEmpty)

        model.chooseMaps(.google)
        XCTAssertNil(model.mapsQuestion)
        XCTAssertEqual(settings.mapsApp, .google, "kept in settings.mapsApp")
        XCTAssertEqual(haptics.played, [.tick])
        XCTAssertEqual(maps.opened, [.init(name: "Oakville GO", place: oakville, app: .google)])
        XCTAssertEqual(analytics.events, [
            AnalyticsEvent("maps_app_chosen", ["app": .string("google"), "source": .string("directions")]),
            AnalyticsEvent("directions_opened", ["app": .string("google"), "asked": .bool(true)]),
        ])

        model.openDirections()
        XCTAssertNil(model.mapsQuestion, "the kept app opens with no question")
        XCTAssertEqual(maps.opened.map(\.app), [.google, .google])
        XCTAssertEqual(analytics.events.last, AnalyticsEvent("directions_opened", ["app": .string("google"), "asked": .bool(false)]))
        XCTAssertEqual(haptics.played, [.tick], "no Tick without a choice")
    }

    func testAKeptAppThatWasDeletedAsksAgain() async throws {
        let maps = FakeMapsOpener()
        let settings = AppSettings(defaults: .ephemeral())
        settings.mapsApp = .waze
        let model = try await directionsFixture(.delayed, maps: maps, installed: [.apple, .google], settings: settings)
        model.openDirections()
        XCTAssertEqual(model.mapsQuestion, [.apple, .google])
        XCTAssertTrue(maps.opened.isEmpty)
    }

    func testCancelOpensNothingAndKeepsNothing() async throws {
        let maps = FakeMapsOpener()
        let settings = AppSettings(defaults: .ephemeral())
        let model = try await directionsFixture(.delayed, maps: maps, installed: [.apple, .waze], settings: settings)
        model.openDirections()
        model.dismissMapsQuestion()
        XCTAssertNil(model.mapsQuestion)
        XCTAssertNil(settings.mapsApp)
        XCTAssertTrue(maps.opened.isEmpty)
    }

    func testTheRuleOpensTheOnlyAppOrTheKeptOneStillThere() {
        XCTAssertEqual(MapsApp.opening(installed: [.apple], kept: nil), .apple)
        XCTAssertEqual(MapsApp.opening(installed: [.apple], kept: .google), .apple, "Google Maps deleted, Apple Maps alone")
        XCTAssertNil(MapsApp.opening(installed: [.apple, .google], kept: nil))
        XCTAssertEqual(MapsApp.opening(installed: [.apple, .google], kept: .google), .google)
        XCTAssertEqual(MapsApp.opening(installed: [.apple, .google], kept: .apple), .apple)
        XCTAssertNil(MapsApp.opening(installed: [.apple, .google], kept: .waze), "a deleted choice asks again")
    }

    func testGoogleMapsAndWazeOpenDirectionsToThePlace() {
        let place = GeoPoint(latitude: 43.5, longitude: -79.6)
        XCTAssertNil(MapsApp.apple.directionsURL(to: place), "MapKit opens Apple Maps")
        XCTAssertEqual(MapsApp.google.directionsURL(to: place)?.absoluteString, "comgooglemaps://?daddr=43.5,-79.6")
        XCTAssertEqual(MapsApp.waze.directionsURL(to: place)?.absoluteString, "waze://?ll=43.5,-79.6&navigate=yes")
    }

    func testNoDirectionsOnACancelledTrain() async throws {
        let maps = FakeMapsOpener()
        let model = try await directionsFixture(.cancelled, maps: maps)
        XCTAssertEqual(model.details(formatter)?.showsDirections, false)
        model.openDirections()
        XCTAssertTrue(maps.opened.isEmpty)
    }

    func testNoDirectionsOnceTheTrainHasLeft() async throws {
        let departed = try await TripDetailsViewModel.departedFixture()
        XCTAssertEqual(departed.details(formatter)?.showsDirections, false, "Left at 7:43 AM by the live feed")
        let scheduled = try await TripDetailsViewModel.loadedFixture(tripId: "LW-0821-20261105", minutesLater: 61)
        XCTAssertEqual(scheduled.details(formatter)?.showsDirections, false, "No live data: its scheduled 8:21 AM has passed")
    }

    func testNoDirectionsWithoutTheStationsPlace() async throws {
        let model = try await TripDetailsViewModel.longTripFixture()
        XCTAssertEqual(model.details(formatter)?.showsDirections, false, "The stops of this fixture have no coordinates")
    }

    func testUnknownTripShowsNothing() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(tripId: "LW-0000")
        XCTAssertNil(model.details(formatter))
        XCTAssertNil(model.departureHero(formatter))
        XCTAssertNil(model.myTrainControl(formatter))
    }

    // MARK: Helpers

    /// A trip of `stops` stations S0, S1, … for the fold rule.
    private func trip(stops count: Int, skips: [TripDetails.Skip] = []) -> TripDetails {
        let stops = (0..<count).map { index in
            TripDetails.Stop(
                id: "S\(index)", name: "Station \(index)", time: TripDetails.Time(value: "7:\(10 + index) AM"),
                isEnd: index == 0 || index == count - 1, isSkipped: false
            )
        }
        return TripDetails(
            title: "7:10 AM train", origin: "Station 0", destination: "Station \(count - 1)",
            departure: TripDetails.Time(value: "7:10 AM"), arrival: TripDetails.Time(value: "7:40 AM"), isExpress: false, bikes: nil,
            rideLine: "30 min ride", isCancelled: false, isTrainCancelled: false, hasDeparted: false, stops: stops,
            skips: skips, showsDirections: false
        )
    }

    /// A fixture train (the 7:32 AM by default) with the alert rules and the sheet's own bell model, loaded.
    private func alertModel(
        _ rules: AlertRules, tripId: String = TripDetailsViewModel.fixtureTripId, haptics: FakeHaptics = FakeHaptics(),
        lockCard: LockCardStore? = nil
    ) async throws -> TripDetailsViewModel {
        let repository = try FixtureScheduleRepository(bundle: Bundle(for: Self.self))
        let model = TripDetailsViewModel(
            route: repository.route, key: TripKey(serviceDay: repository.serviceDay, tripId: tripId),
            repository: repository, clock: FixedClock(now: repository.now), alerts: rules,
            bells: AlertBellModel(rules: rules, refusalDelay: .zero, afterPrompt: {}, haptics: haptics), haptics: haptics,
            lockCard: lockCard
        )
        await model.load()
        return model
    }

    /// One fixture trip (the 7:32 AM train) at 7:21 AM, with the Maps opener a test hands it, the maps apps on the iPhone
    /// (Apple Maps alone unless told) and where the chosen one is kept (TT-276).
    private func directionsFixture(
        _ scenario: FixtureScheduleRepository.Scenario, maps: FakeMapsOpener, installed: [MapsApp] = [.apple],
        settings: AppSettings? = nil, haptics: FakeHaptics = FakeHaptics()
    ) async throws -> TripDetailsViewModel {
        let repository = try FixtureScheduleRepository(scenario: scenario, bundle: Bundle(for: Self.self))
        let model = TripDetailsViewModel(
            route: repository.route,
            key: TripKey(serviceDay: repository.serviceDay, tripId: TripDetailsViewModel.fixtureTripId),
            repository: repository,
            clock: FixedClock(now: repository.now),
            maps: maps,
            installedMaps: FakeInstalledMaps(installed),
            settings: settings,
            haptics: haptics
        )
        await model.load()
        return model
    }

    /// Waits up to 3 s for work the bell model runs in its own task (the day circles' saves).
    private func eventually(
        _ condition: () async -> Bool, file: StaticString = #filePath, line: UInt = #line
    ) async {
        for _ in 0..<300 {
            if await condition() { return }
            try? await Task.sleep(for: .milliseconds(10))
        }
        XCTFail("Timed out", file: file, line: line)
    }
}
