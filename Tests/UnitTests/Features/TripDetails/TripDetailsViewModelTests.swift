import XCTest
@testable import TrainTimes

/// TT-118, TT-163: every fact shown comes from the feed or the schedule, and a missing estimate is left out, never guessed.
@MainActor
final class TripDetailsViewModelTests: XCTestCase {
    private let formatter = TimeFormatter(format: .twelveHour)

    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    func testOnTimeJourneyCard() async throws {
        let model = try await TripDetailsViewModel.loadedFixture()
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.title, "7:32 AM train")
        XCTAssertEqual(model.route.line?.name, "Lakeshore West")
        XCTAssertEqual(details.origin, "Oakville GO")
        XCTAssertEqual(details.destination, "Union Station GO")
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:32 AM"))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:12 AM"), "The feed gives no arrival estimate for this trip")
        XCTAssertEqual(details.countdown, "in 11 min")
        XCTAssertEqual(details.platform, "Platform 2")
        XCTAssertTrue(details.hasPlatform)
        XCTAssertFalse(details.isExpress)
        XCTAssertEqual(details.tripLength, "40 min ride")
        XCTAssertEqual(details.status, .onTime)
        XCTAssertEqual(details.freshnessText, "Updated just now")
        XCTAssertFalse(details.isCancelled)
        XCTAssertFalse(details.isTrainCancelled)
        XCTAssertEqual(details.stopCount, "5 stops", "The stops between the two stations (TT-268)")
        XCTAssertEqual(details.stopsHeader, "Scheduled")
        XCTAssertEqual(details.stops.map(\.time), ["7:32 AM", "7:40 AM", "7:46 AM", "7:52 AM", "7:57 AM", "8:04 AM", "8:12 AM"])
        XCTAssertEqual(details.stops.map(\.isEnd), [true, false, false, false, false, false, true])
        XCTAssertEqual(details.footnote, "Arrival times are scheduled.")
        XCTAssertEqual(details.alertButton, "Alert me")
        XCTAssertTrue(details.showsDirections)
    }

    // MARK: Alert first (TT-254, D129)

    /// The card reads the train's one alert from the alert rules, live: none shows "Alert me"; a repeating alert covering
    /// this train's day shows the card with its days lit and no bar; switched off, the card stays, off.
    func testTheAlertCardReadsTheTrainsAlert() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let model = try await alertModel(rules)
        XCTAssertNil(model.alertCard(formatter))
        XCTAssertTrue(model.showsAlertBar)
        XCTAssertEqual(model.details(formatter)?.alertButton, "Alert me")

        let trip = try XCTUnwrap(model.departure?.trip)
        var alert = AlertRule(kind: .repeating, trip: trip, route: model.route, weekdays: [1, 2, 3, 4, 5])
        await rules.save(alert)
        let card = try XCTUnwrap(model.alertCard(formatter))
        XCTAssertTrue(card.isOn)
        XCTAssertNil(card.words, "the marks say the days")
        XCTAssertEqual(card.days.map(\.letter), ["M", "T", "W", "T", "F", "S", "S"])
        XCTAssertEqual(card.days.map(\.mark), [.lit, .lit, .lit, .lit, .lit, .off, .off])
        XCTAssertFalse(card.isChanged)
        XCTAssertFalse(model.showsAlertBar, "no bar while the train has an alert")

        alert.paused = true
        await rules.save(alert)
        XCTAssertEqual(model.alertCard(formatter)?.isOn, false)
        XCTAssertFalse(model.showsAlertBar)
    }

    /// "Alert me" turns a one-day alert on in place; then the card takes over: "Once, today", Thursday's ring, no bar and
    /// no capsule.
    func testAlertMeBringsTheCardOfAOneDayAlert() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let model = try await alertModel(rules)

        await model.tapAlert()
        XCTAssertEqual(rules.rules.map(\.kind), [.thisTrip])
        let card = try XCTUnwrap(model.alertCard(formatter))
        XCTAssertEqual(card.words, "Once, today")
        XCTAssertEqual(card.days.map(\.mark), [.off, .off, .off, .ring, .off, .off, .off], "the fixture's day is a Thursday")
        XCTAssertFalse(model.showsAlertBar)
        XCTAssertNil(model.capsule)
    }

    /// The one-day rule: lighting any day makes a one-day alert repeat and keeps its own day, under the same id, shown at
    /// once with Tick; clearing this train's weekday keeps the card (held by id); the last lit day stays lit.
    func testADayMarkMakesAOneDayAlertRepeatAndKeepsItsDay() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let haptics = FakeHaptics()
        let model = try await alertModel(rules, haptics: haptics)
        await model.tapAlert()
        let id = try XCTUnwrap(rules.rules.first?.id)

        model.tapAlertDay(1)
        XCTAssertEqual(model.alertCard(formatter)?.days.map(\.mark), [.lit, .off, .off, .lit, .off, .off, .off], "at once")
        XCTAssertNil(model.alertCard(formatter)?.words)
        XCTAssertEqual(haptics.played.last, .tick)
        await eventually { rules.rules.first?.kind == .repeating }
        XCTAssertEqual(rules.rules.map(\.id), [id], "the same alert")
        XCTAssertEqual(rules.rules.first?.weekdays, [1, 4])

        model.tapAlertDay(4)
        await eventually { rules.rules.first?.weekdays == [1] }
        XCTAssertEqual(model.alertCard(formatter)?.ruleID, id, "the card stays without this train's day")

        let ticks = haptics.played.filter { $0 == .tick }.count
        model.tapAlertDay(1)
        XCTAssertEqual(model.alertCard(formatter)?.days.first?.mark, .lit, "the last lit day stays lit")
        XCTAssertEqual(haptics.played.filter { $0 == .tick }.count, ticks, "nothing changed, nothing played")
        XCTAssertEqual(rules.rules.first?.weekdays, [1])
    }

    /// The switch pauses the alert with the same id (a one-day alert too: it stays), with Click; switched off, the marks
    /// take no tap and Remove stays live; switched on again it is the same alert.
    func testTheSwitchPausesTheSameAlert() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let haptics = FakeHaptics()
        let model = try await alertModel(rules, haptics: haptics)
        await model.tapAlert()
        let id = try XCTUnwrap(rules.rules.first?.id)

        await model.setAlertOn(false)
        XCTAssertEqual(rules.rules.map(\.id), [id])
        XCTAssertEqual(rules.rules.first?.paused, true)
        XCTAssertEqual(model.alertCard(formatter)?.isOn, false)
        XCTAssertFalse(model.showsAlertBar)
        await eventually { haptics.played.last == .click }

        model.tapAlertDay(1)
        XCTAssertEqual(rules.rules.first?.kind, .thisTrip, "the marks take no tap while off")

        var removed: AlertRule?
        model.onRemoveAlert = { removed = $0 }
        model.removeAlert()
        XCTAssertEqual(removed?.id, id, "Remove stays live")

        await model.setAlertOn(true)
        XCTAssertEqual(rules.rules.first?.paused, false)
        XCTAssertEqual(rules.rules.map(\.id), [id])
        XCTAssertEqual(model.alertCard(formatter)?.isOn, true)
    }

    /// The switch turned while a day mark still saves waits for it, and a day tapped while the switch saves goes after it:
    /// both changes are kept on the same alert (a second save in flight would send nothing).
    func testTheSwitchAndTheDaysSaveOneAfterTheOther() async throws {
        let server = FakeAlertServer()
        let rules = AlertFixtures.rules(server)
        let model = try await alertModel(rules)
        await model.tapAlert()
        let id = try XCTUnwrap(rules.rules.first?.id)

        await server.holdSaves()
        model.tapAlertDay(1)
        await server.waitUntilHolding()
        let off = Task { await model.setAlertOn(false) }
        await server.release()
        await off.value
        await eventually { rules.rules.first?.paused == true }
        XCTAssertEqual(rules.rules.map(\.id), [id])
        XCTAssertEqual(rules.rules.first?.weekdays, [1, 4], "the day was kept")

        await server.holdSaves()
        let on = Task { await model.setAlertOn(true) }
        await server.waitUntilHolding()
        model.tapAlertDay(2)
        await server.release()
        await on.value
        await eventually { rules.rules.first?.weekdays == [1, 2, 4] }
        XCTAssertEqual(rules.rules.first?.paused, false, "the switch was kept")
        XCTAssertEqual(rules.rules.map(\.id), [id])
    }

    /// A day change the server cannot take goes back with Fail and "Couldn't change days".
    func testAFailedDayChangeGoesBackWithFail() async throws {
        let server = FakeAlertServer()
        let rules = AlertFixtures.rules(server)
        let haptics = FakeHaptics()
        let model = try await alertModel(rules, haptics: haptics)
        await model.tapAlert()

        await server.setFailing(true)
        model.tapAlertDay(1)
        await eventually { model.capsule?.kind == .failed(.changeDays) }
        XCTAssertEqual(rules.rules.first?.kind, .thisTrip, "back to what was saved")
        XCTAssertEqual(haptics.played.last, .fail)
    }

    /// A save the server cannot take goes back, with Fail and "Couldn't turn alert off · Try again" in the sheet.
    func testAFailedSwitchGoesBackWithTryAgain() async throws {
        let server = FakeAlertServer()
        let rules = AlertFixtures.rules(server)
        let haptics = FakeHaptics()
        let model = try await alertModel(rules, haptics: haptics)
        await model.tapAlert()

        await server.setFailing(true)
        await model.setAlertOn(false)
        XCTAssertEqual(rules.rules.first?.paused, false, "back to what was saved")
        XCTAssertEqual(model.alertCard(formatter)?.isOn, true)
        XCTAssertEqual(model.capsule?.kind, .failed(.turnOff))
        XCTAssertTrue(haptics.played.contains(.fail))

        await server.setFailing(false)
        await model.bells?.tryAgain()
        XCTAssertEqual(rules.rules.first?.paused, true)
    }

    /// Notifications off: a switch tap nudges as the crossed bell does (Warning, "Notifications are off" with Turn on) and
    /// changes nothing; the days still work.
    func testWithNotificationsOffTheSwitchNudgesAndTheDaysWork() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer(), permission: .off)
        let haptics = FakeHaptics()
        let model = try await alertModel(rules, haptics: haptics)
        let trip = try XCTUnwrap(model.departure?.trip)
        await rules.save(AlertRule(kind: .repeating, trip: trip, route: model.route, weekdays: [1, 2, 3, 4, 5]))

        await model.setAlertOn(false)
        XCTAssertEqual(model.capsule?.kind, .notificationsOff)
        XCTAssertEqual(haptics.played.last, .warning)
        XCTAssertEqual(rules.rules.first?.paused, false, "nothing saved")

        model.tapAlertDay(6)
        await eventually { rules.rules.first?.weekdays == [1, 2, 3, 4, 5, 6] }
    }

    /// Time changed: the card alone, its sentence, and Pick a new train handing the alert to the door; opened from the
    /// Alerts tab by the alert's id, with no train to look it up by.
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

        let card = try XCTUnwrap(model.alertCard(formatter))
        XCTAssertTrue(card.isChanged)
        XCTAssertEqual(card.changedLine, "8:05 AM is no longer in the timetable.")
        XCTAssertTrue(card.days.isEmpty)
        XCTAssertFalse(model.showsAlertBar)

        var picked: AlertRule?
        model.onPickNewTrain = { picked = $0 }
        model.pickNewTrain()
        XCTAssertEqual(picked?.id, rule.id)
    }

    /// The hero counts the minutes whenever the Alerts card does: the 7:58 AM train with an alert, 37 min out, counts down
    /// although it is not the next train.
    func testTheHeroCountsDownForAnAlertedTrainWithinTheHour() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let model = try await alertModel(rules, tripId: "LW-0758-20261105")
        XCTAssertNil(model.departureHero(formatter)?.countdown, "no alert: a clock time")

        await model.tapAlert()
        XCTAssertEqual(model.departureHero(formatter)?.countdown, "37 min")
        XCTAssertTrue(model.followsClock)
    }

    /// Another day names it over the clock time.
    func testTheHeroNamesAnotherDay() {
        let thursday = ServiceDay(year: 2026, month: 11, day: 5)
        XCTAssertNil(TripDetailsViewModel.atLine(thursday, today: thursday))
        XCTAssertEqual(TripDetailsViewModel.atLine(thursday.adding(days: 1), today: thursday), "Departs tomorrow at")
        XCTAssertEqual(TripDetailsViewModel.atLine(thursday.adding(days: 4), today: thursday), "Departs Monday at")
        XCTAssertEqual(TripDetailsViewModel.atLine(thursday.adding(days: 8), today: thursday), "Departs Fri 13 at")
        XCTAssertEqual(TripDetailsViewModel.onceWords(thursday.adding(days: 1), today: thursday), "Once, tomorrow")
        XCTAssertEqual(TripDetailsViewModel.onceWords(thursday.adding(days: 1), today: thursday.adding(days: -1)), "Once, Fri 6")
    }

    /// With notifications off a tap on "Alert me" saves nothing, the bar's bell shakes and the capsule shows in the sheet.
    func testARefusalShowsTheCapsuleInTheSheet() async throws {
        let rules = AlertFixtures.rules(FakeAlertServer(), permission: .off)
        let model = try await alertModel(rules)

        await model.tapAlert()
        XCTAssertEqual(model.capsule?.kind, .notificationsOff)
        XCTAssertEqual(model.bellShakes, 1)
        XCTAssertEqual(model.bell, .off)
        XCTAssertTrue(rules.rules.isEmpty)
        XCTAssertTrue(model.showsAlertBar)
    }

    /// A fixture train (the 7:32 AM by default) with the alert rules and the sheet's own bell model, loaded.
    private func alertModel(
        _ rules: AlertRules, tripId: String = TripDetailsViewModel.fixtureTripId, haptics: FakeHaptics = FakeHaptics()
    ) async throws -> TripDetailsViewModel {
        let repository = try FixtureScheduleRepository(bundle: Bundle(for: Self.self))
        let model = TripDetailsViewModel(
            route: repository.route, key: TripKey(serviceDay: repository.serviceDay, tripId: tripId),
            repository: repository, clock: FixedClock(now: repository.now), alerts: rules,
            bells: AlertBellModel(rules: rules, refusalDelay: .zero, afterPrompt: {}, haptics: haptics), haptics: haptics
        )
        await model.load()
        return model
    }

    /// Waits up to 3 s for work the bell model runs in its own task (the panel's saves).
    private func eventually(
        _ condition: () async -> Bool, file: StaticString = #filePath, line: UInt = #line
    ) async {
        for _ in 0..<300 {
            if await condition() { return }
            try? await Task.sleep(for: .milliseconds(10))
        }
        XCTFail("Timed out", file: file, line: line)
    }

    /// Delayed: both times are the expected ones in delay-ink, the scheduled ones struck under them.
    func testDelayedStrikesTheScheduledTimes() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.delayed, hasAlert: true)
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.status, .delayed(minutes: 9))
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:41 AM", scheduled: "7:32 AM", isLate: true))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:21 AM", scheduled: "8:12 AM", isLate: true))
        XCTAssertEqual(details.countdown, "in 20 min", "The countdown runs to the expected departure")
        XCTAssertEqual(details.tripLength, "40 min ride")
        XCTAssertEqual(details.freshnessText, "Updated just now")
        XCTAssertEqual(details.stopCount, "5 stops", "The stops between the two stations (TT-268)")
        XCTAssertEqual(details.stopsHeader, "Expected")
        XCTAssertEqual(details.stops.map(\.name), [
            "Oakville GO", "Clarkson GO", "Port Credit GO", "Long Branch GO", "Mimico GO", "Exhibition GO", "Union Station GO",
        ])
        XCTAssertEqual(details.stops.map(\.time), ["7:41 AM", "7:49 AM", "7:55 AM", "8:01 AM", "8:06 AM", "8:13 AM", "8:21 AM"])
        XCTAssertEqual(details.footnote, "Arrival times are estimates from the live feed. Scheduled arrival 8:12 AM.")
    }

    // MARK: Hero card for every train (TT-207, D96)

    /// The next train counts down to its expected departure, with no late line while on time.
    func testHeroOnTimeNextTrainCountsDown() async throws {
        let model = try await TripDetailsViewModel.loadedFixture()
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.line, "7:32 AM departs in")
        XCTAssertEqual(hero.number, "11 min")
        XCTAssertEqual(hero.countdown, "11 min")
        XCTAssertNil(hero.late)
        XCTAssertEqual(hero.platform, "2")
        XCTAssertFalse(hero.isExpress)
        XCTAssertTrue(model.followsClock)
    }

    /// TT-246 (D123): the next train hours away counts down in hours, as on Schedule. 3:31 AM, the 7:32 in 241 min.
    func testHeroCountsDownInHours() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(minutesLater: -230)
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.line, "7:32 AM departs in")
        XCTAssertEqual(hero.number, "4 h 1 min")
    }

    /// Late: the countdown and the time are the expected ones, and the delay is said once.
    func testHeroLateNextTrainSaysTheDelayOnce() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.delayed)
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.line, "7:41 AM departs in")
        XCTAssertEqual(hero.number, "20 min")
        XCTAssertEqual(hero.late, "9 min late")
    }

    /// A later train has no countdown: "Departs at" over its expected clock time, late or not.
    func testHeroLaterTrainSaysDepartsAt() async throws {
        let onTimeModel = try await TripDetailsViewModel.loadedFixture(tripId: "LW-0758-20261105")
        let onTime = try XCTUnwrap(onTimeModel.departureHero(formatter))
        XCTAssertEqual(onTime.line, "Departs at")
        XCTAssertEqual(onTime.number, "7:58 AM")
        XCTAssertNil(onTime.countdown)
        XCTAssertNil(onTime.late)
        XCTAssertTrue(onTime.isExpress)

        let lateModel = try await TripDetailsViewModel.laterDelayedFixture()
        let late = try XCTUnwrap(lateModel.departureHero(formatter))
        XCTAssertEqual(late.line, "Departs at")
        XCTAssertEqual(late.number, "8:07 AM")
        XCTAssertEqual(late.late, "9 min late")
    }

    /// Timetable only: the same hero, no late line.
    func testHeroTimetableOnly() async throws {
        let model = try await TripDetailsViewModel.timetableOnlyFixture()
        let hero = try XCTUnwrap(model.departureHero(formatter))
        XCTAssertEqual(hero.line, "Departs at", "7:32 AM is the next train")
        XCTAssertEqual(hero.number, "7:58 AM")
        XCTAssertNil(hero.late)
    }

    /// No hero for a cancelled train or one that has left: the sheet shows the trip as before.
    func testNoHeroWhenCancelledOrDeparted() async throws {
        let cancelled = try await TripDetailsViewModel.loadedFixture(.cancelled)
        XCTAssertNil(cancelled.departureHero(formatter))
        let departed = try await TripDetailsViewModel.departedFixture()
        XCTAssertNil(departed.departureHero(formatter))
    }

    // MARK: Boarding at the platform (TT-233, D114)

    /// A train standing at its platform shows the Boarding hero, alerted or not, next or not: "7:58 AM boarding now" over
    /// what the hero showed before (a later train's clock time, the next train's minutes).
    func testATrainStandingAtItsPlatformShowsTheBoardingHero() async throws {
        let rig = try await TripBoardingRig.opened(TripBoardingRig.laterTrain, hour: 7, minute: 29, metres: 120)
        XCTAssertFalse(rig.model.hasAlert)
        XCTAssertNotEqual(rig.model.nextDepartureId, rig.model.key, "the 7:32 AM train is the next one")
        let hero = try XCTUnwrap(rig.model.departureHero(formatter))
        XCTAssertTrue(hero.isBoarding)
        XCTAssertFalse(hero.boardsByClock)
        XCTAssertEqual(hero.line, "7:58 AM boarding now")
        XCTAssertEqual(hero.number, "7:58 AM", "a later train keeps its clock time")
        XCTAssertNil(hero.countdown)
        XCTAssertEqual(hero.platform, "3")
        XCTAssertFalse(rig.model.followsClock, "a clock time does not tick")

        let next = try await TripBoardingRig.opened(TripBoardingRig.nextTrain, hour: 7, minute: 24, metres: 120)
        let counting = try XCTUnwrap(next.model.departureHero(formatter))
        XCTAssertTrue(counting.isBoarding)
        XCTAssertEqual(counting.line, "7:32 AM boarding now")
        XCTAssertEqual(counting.countdown, "8 min")
    }

    /// It stays while the train stands there past its time: no Departed by the clock, the number reads "Departing", and the
    /// alert button and the Directions link stay.
    func testTheBoardingHeroStaysPastItsTimeAndReadsDeparting() async throws {
        let rig = try await TripBoardingRig.opened(TripBoardingRig.laterTrain, hour: 7, minute: 29, metres: 120)
        await rig.sight(metres: 140, hour: 7, minute: 58, second: 40)

        let hero = try XCTUnwrap(rig.model.departureHero(formatter), "40 s past its time and still at the platform")
        XCTAssertTrue(hero.isBoarding)
        XCTAssertEqual(hero.line, "7:58 AM boarding now")
        XCTAssertEqual(hero.number, "Departing")
        XCTAssertEqual(hero.countdown, "Departing")
        XCTAssertEqual(rig.model.nextDepartureId, rig.model.key, "the 7:32 AM train left by the clock; this one has not left")
        XCTAssertTrue(rig.model.followsClock)
        XCTAssertFalse(rig.model.hasDeparted)
        let details = try XCTUnwrap(rig.model.details(formatter))
        XCTAssertEqual(details.status, .onTime)
        XCTAssertEqual(details.alertButton, "Alert me")
        XCTAssertTrue(details.showsDirections)
    }

    /// A later poll places the train 900 m down the line: it has left, the hero gives way to the trip and the sheet says
    /// Departed, with no alert button and no Directions link.
    func testTheHeroGoesWhenTheTrainMovesOff() async throws {
        let rig = try await TripBoardingRig.opened(TripBoardingRig.laterTrain, hour: 7, minute: 58, second: 40, metres: 140)
        XCTAssertNotNil(rig.model.departureHero(formatter))

        await rig.sight(metres: 900, hour: 7, minute: 59, second: 10)

        XCTAssertNil(rig.model.departureHero(formatter))
        XCTAssertTrue(rig.model.hasDeparted)
        let details = try XCTUnwrap(rig.model.details(formatter))
        XCTAssertEqual(details.status, .departed)
        XCTAssertNil(details.alertButton)
        XCTAssertFalse(details.showsDirections)
        XCTAssertNil(details.countdown)
        XCTAssertFalse(rig.model.followsClock)
    }

    /// With no position the hero is the clock's, as before (D69): "boarding now" for the last 2 min of a counting train,
    /// without the Boarding look, and no hero from its time on. With a position nothing is guessed: a train still 2 km away
    /// 80 s before its time is not boarding.
    func testWithNoPositionTheHeroFollowsTheClock() async throws {
        let rig = try await TripBoardingRig.opened(TripBoardingRig.nextTrain, hour: 7, minute: 30, second: 30, metres: nil)
        let hero = try XCTUnwrap(rig.model.departureHero(formatter))
        XCTAssertEqual(hero.line, "7:32 AM boarding now")
        XCTAssertEqual(hero.countdown, "1 min")
        XCTAssertTrue(hero.boardsByClock)
        XCTAssertFalse(hero.isBoarding, "no outline and no filled pill on a guess")

        await rig.sight(metres: 2_000, hour: 7, minute: 30, second: 40)
        let away = try XCTUnwrap(rig.model.departureHero(formatter))
        XCTAssertEqual(away.line, "7:32 AM departs in")
        XCTAssertFalse(away.boardsByClock)
        XCTAssertFalse(away.isBoarding)

        await rig.sight(metres: nil, hour: 7, minute: 32)
        XCTAssertNil(rig.model.departureHero(formatter), "departed at its time, by the clock")
        XCTAssertTrue(rig.model.hasDeparted)
    }

    /// `boarding_shown` goes once per train per day from Trip details, however often the sheet ticks, reloads or opens
    /// again, and never for the clock's last 2 min.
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

    /// Timetable only: ink times, the Scheduled ring and the service day, "Platform —", the Express bolt on express trains.
    func testTimetableOnly() async throws {
        let model = try await TripDetailsViewModel.timetableOnlyFixture()
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.status, .scheduled)
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:58 AM"))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:38 AM"))
        XCTAssertEqual(details.platform, "Platform —")
        XCTAssertFalse(details.hasPlatform)
        XCTAssertTrue(details.isExpress)
        XCTAssertEqual(details.freshnessText, "Thu, Nov 5", "The service day takes the place of \"Scheduled times only\"")
        XCTAssertEqual(details.stopsHeader, "Scheduled")
        XCTAssertEqual(details.alertButton, "Alert me")
    }

    /// Acceptance: a trip with no estimate shows only scheduled values.
    func testNoEstimateShowsOnlyScheduledValues() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(tripId: "LW-0821-20261105")
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.status, .scheduled, "No live status: Scheduled, as on the card (D50)")
        XCTAssertEqual(details.departure, TripDetails.Time(value: "8:21 AM"))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "9:01 AM"))
        XCTAssertEqual(details.platform, "Platform —")
        XCTAssertTrue(details.isExpress)
        XCTAssertEqual(details.stopsHeader, "Scheduled")
        XCTAssertEqual(details.stops.first?.time, "8:21 AM")
        XCTAssertEqual(details.stops.last?.time, "9:01 AM")
    }

    /// Stale live data drops every estimate (D13): the status falls back to Scheduled (D50) and the stops show scheduled times.
    func testStaleDataShowsNoEstimates() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.delayed, minutesLater: 5)
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.status, .scheduled)
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:32 AM"))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:12 AM"))
        XCTAssertEqual(details.stopsHeader, "Scheduled")
        XCTAssertEqual(details.stops.first?.time, "7:32 AM")
        XCTAssertEqual(details.freshnessText, "Last reported 7:21 AM")
    }

    func testOfflineFreshnessSlot() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.offline)
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.status, .scheduled)
        XCTAssertEqual(details.freshnessText, "Offline · last updated 6:52 AM")
        XCTAssertEqual(details.platform, "Platform —", "A cached platform may have changed")
    }

    /// The countdown is the next usable train's alone, as on the cards: not a later train, not a cancelled one.
    func testCountdownOnlyOnTheNextUsableTrain() async throws {
        let next = try await TripDetailsViewModel.loadedFixture()
        XCTAssertEqual(next.details(formatter)?.countdown, "in 11 min")
        let later = try await TripDetailsViewModel.loadedFixture(tripId: "LW-0758-20261105")
        XCTAssertNil(later.details(formatter)?.countdown)

        // 7:32 is cancelled, so 7:58 is the next usable train.
        let cancelled = try await TripDetailsViewModel.loadedFixture(.cancelled)
        XCTAssertNil(cancelled.details(formatter)?.countdown)
        let nextAfterCancelled = try await TripDetailsViewModel.loadedFixture(.cancelled, tripId: "LW-0758-20261105")
        XCTAssertEqual(nextAfterCancelled.details(formatter)?.countdown, "in 37 min")
    }

    func testCancelledHidesTheButtonAndSaysSo() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.cancelled, hasAlert: true)
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertTrue(details.isCancelled)
        XCTAssertTrue(details.isTrainCancelled, "Every stop time is struck only for a cancelled train")
        XCTAssertEqual(details.status, .cancelled)
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:32 AM"))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:12 AM"))
        XCTAssertNil(details.alertButton, "No alert for a cancelled train, even one that has an alert")
        XCTAssertFalse(model.showsAlertButton)
        XCTAssertEqual(details.footnote, "This train is cancelled. Times are the timetable's.")
        XCTAssertEqual(details.stopsHeader, "Scheduled")
        XCTAssertEqual(details.freshnessText, "Updated just now")
    }

    /// TT-268: a cancelled or departed train counts the stops the same as when it runs (the folded trip's "5 stops"), not
    /// every stop with both ends.
    func testCancelledAndDepartedCountTheStopsAsWhenItRuns() async throws {
        let runningModel = try await TripDetailsViewModel.loadedFixture()
        let cancelledModel = try await TripDetailsViewModel.loadedFixture(.cancelled)
        let departedModel = try await TripDetailsViewModel.departedFixture()
        let running = try XCTUnwrap(runningModel.details(formatter))
        let cancelled = try XCTUnwrap(cancelledModel.details(formatter))
        let departed = try XCTUnwrap(departedModel.details(formatter))
        XCTAssertEqual(running.stops.count, 7)
        XCTAssertEqual(running.stopCount, "5 stops")
        XCTAssertEqual(cancelled.stopCount, "5 stops")
        XCTAssertEqual(departed.stopCount, "5 stops")
    }

    func testStopCountSaysOneStopAndNoneForNone() {
        XCTAssertEqual(TripDetailsViewModel.stopCount(between: 1), "1 stop")
        XCTAssertEqual(TripDetailsViewModel.stopCount(between: 5), "5 stops")
        XCTAssertNil(TripDetailsViewModel.stopCount(between: 0), "Two stations next to each other: no count")
        XCTAssertNil(TripDetailsViewModel.stopCount(between: -2), "No stops loaded")
    }

    func testDepartedShowsTheActualTimeAndHidesAlert() async throws {
        let model = try await TripDetailsViewModel.departedFixture()
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertTrue(model.hasDeparted)
        XCTAssertEqual(details.status, .departed)
        XCTAssertEqual(details.status.text, "Departed")
        XCTAssertEqual(details.departure, TripDetails.Time(value: "7:43 AM", scheduled: "7:32 AM", isLate: true))
        XCTAssertEqual(details.arrival, TripDetails.Time(value: "8:23 AM", scheduled: "8:12 AM", isLate: true))
        XCTAssertEqual(details.stops.last?.time, "8:23 AM")
        XCTAssertNil(details.countdown)
        XCTAssertNil(details.alertButton)
    }

    func testScheduledTrainThatHasLeftOffersNoAlert() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(tripId: "LW-0821-20261105", minutesLater: 61)
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.status, .scheduled, "Without live data the sheet never claims the train departed")
        XCTAssertNil(details.departure.scheduled)
        XCTAssertNil(details.alertButton)
    }

    func testSkippedStopKeepsItsScheduledTimeStruck() async throws {
        let model = try await TripDetailsViewModel.departedFixture(skipping: ["MO"])
        let details = try XCTUnwrap(model.details(formatter))
        let mimico = try XCTUnwrap(details.stops.first { $0.id == "MO" })
        XCTAssertTrue(mimico.isSkipped)
        XCTAssertEqual(mimico.time, "7:57 AM")
        XCTAssertEqual(details.stopsHeader, "Expected")
    }

    func testLongTripCountsTheStopsBetween() async throws {
        let model = try await TripDetailsViewModel.longTripFixture()
        let details = try XCTUnwrap(model.details(formatter))
        XCTAssertEqual(details.stopCount, "10 stops", "12 stops, both ends left out (TT-268)")
        XCTAssertEqual(details.origin, "West Harbour GO")
        XCTAssertEqual(details.destination, "Union Station GO")
        XCTAssertEqual(details.tripLength, "1 h 4 min ride", "TT-246, D123")
        XCTAssertEqual(details.stops.map(\.isEnd).filter { $0 }.count, 2)
        XCTAssertEqual(details.alertButton, "Alert me")
    }

    // MARK: Directions (TT-188, D64)

    /// The link opens Apple Maps with directions to the departure station, at its place from the feed.
    func testDirectionsOpenMapsAtTheDepartureStation() async throws {
        let maps = FakeMapsOpener()
        let model = try await directionsFixture(.delayed, maps: maps)
        XCTAssertEqual(model.details(formatter)?.showsDirections, true, "A delayed train that has not left yet")
        model.openDirections()
        XCTAssertEqual(maps.opened, [.init(name: "Oakville GO", place: GeoPoint(latitude: 43.455594, longitude: -79.682242))])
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

    /// One fixture trip (the 7:32 AM train) at 7:21 AM, with the Maps opener a test hands it.
    private func directionsFixture(
        _ scenario: FixtureScheduleRepository.Scenario, maps: FakeMapsOpener
    ) async throws -> TripDetailsViewModel {
        let repository = try FixtureScheduleRepository(scenario: scenario, bundle: Bundle(for: Self.self))
        let model = TripDetailsViewModel(
            route: repository.route,
            key: TripKey(serviceDay: repository.serviceDay, tripId: TripDetailsViewModel.fixtureTripId),
            repository: repository,
            clock: FixedClock(now: repository.now),
            maps: maps
        )
        await model.load()
        return model
    }

    func testUnknownTripShowsNothing() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(tripId: "LW-0000")
        XCTAssertNil(model.details(formatter))
    }
}
