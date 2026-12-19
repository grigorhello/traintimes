import XCTest
@testable import TrainTimes

/// TT-285: numbers we can trust. An event that says the rider saw something goes only while the app is on screen, so a
/// launch iOS makes unseen (a push, a location wake, an update) sends none; one answer on the departure question is one
/// event from every surface; the feedback button's counts are the showings the rider saw.
@MainActor
final class OnScreenAnalyticsTests: XCTestCase {
    private let day = ServiceDay(year: 2026, month: 12, day: 2)

    override func tearDown() async throws {
        // Also stops following the scene, so no other test sees an unseen app.
        Analytics.tracker = nil
        try await super.tearDown()
    }

    private func boardingTrain() -> Departure {
        let leaves = day.date(hour: 9, minute: 11)
        let trip = Trip(
            key: TripKey(serviceDay: day, tripId: "LW-0911"), scheduledDeparture: leaves,
            scheduledArrival: leaves.addingTimeInterval(30 * 60), platform: .pending, tags: []
        )
        return Departure(trip: trip, status: .onTime, expectedDeparture: nil, expectedArrival: nil)
    }

    // MARK: Only while on screen

    /// A launch that never comes on screen names no screen and sends none of the events that say the rider saw something;
    /// the work the app does unseen still goes.
    func testALaunchNeverOnScreenSendsNothingTheRiderSaw() {
        let recorder = RecordingAnalytics()
        Analytics.start(recorder)
        Analytics.sceneChanged(onScreen: false)
        let defaults = UserDefaults.ephemeral()
        let nudge = FeedbackNudge(defaults: defaults, clock: TestClock(now: day.date(hour: 9, minute: 0)), playsByItself: true)

        Analytics.screen(.schedule)
        Analytics.track(.launchSplashEnded(scheduleReady: true, full: false))
        Analytics.track(.offlineShown(.live))
        BoardingShown(defaults: defaults).shown(boardingTrain(), surface: .schedule, now: day.date(hour: 9, minute: 5))
        Analytics.track(.trainDeparted(source: .clock, secondsAfter: 10))
        Analytics.track(.weatherUnavailable(.failed))
        nudge.play()
        Analytics.track(.rideEnded(.arrived))

        XCTAssertEqual(recorder.screens, [])
        XCTAssertEqual(recorder.names, ["ride_ended"], "Only the work done unseen")
        XCTAssertNil(defaults.stringArray(forKey: BoardingShown.key), "Boarding counts when the rider first sees it")
        XCTAssertEqual(nudge.showings, 0, "A showing nobody saw is not counted")
    }

    /// Coming on screen names the screen on top once (a cold start names it before the scene is up), and the events go;
    /// back from the background to the same screen names nothing more, as before.
    func testOnScreenNamesTheScreenOnceAndSendsWhatTheRiderSees() {
        let recorder = RecordingAnalytics()
        Analytics.start(recorder)
        Analytics.screen(.schedule)
        XCTAssertEqual(recorder.screens, [])

        Analytics.sceneChanged(onScreen: true)
        Analytics.track(.offlineShown(.timetable))
        BoardingShown(defaults: .ephemeral()).shown(boardingTrain(), surface: .trip, now: day.date(hour: 9, minute: 5))
        XCTAssertEqual(recorder.screens, [.schedule])
        XCTAssertEqual(recorder.names, ["offline_shown", "boarding_shown"])

        Analytics.sceneChanged(onScreen: false)
        Analytics.track(.offlineShown(.live))
        Analytics.sceneChanged(onScreen: true)
        XCTAssertEqual(recorder.screens, [.schedule], "The same screen again is not named again")
        XCTAssertEqual(recorder.names, ["offline_shown", "boarding_shown"])

        Analytics.sceneChanged(onScreen: false)
        Analytics.screen(.tripDetails)
        Analytics.sceneChanged(onScreen: true)
        XCTAssertEqual(recorder.screens, [.schedule, .tripDetails], "A screen that came on top unseen is named once seen")
    }

    /// Tests set a tracker by hand and follow no scene: everything goes, as before.
    func testATrackerSetByHandFollowsNoScene() {
        let recorder = RecordingAnalytics.install()
        Analytics.sceneChanged(onScreen: false)
        Analytics.screen(.settings)
        Analytics.track(.offlineShown(.live))
        XCTAssertTrue(Analytics.isOnScreen)
        XCTAssertEqual(recorder.screens, [.settings])
        XCTAssertEqual(recorder.names, ["offline_shown"])
    }

    // MARK: One answer, one event

    /// The card's No ran twice for one tap (Dec 2): each surface's answer counts once per train per day, and the same
    /// answer from another surface counts no more.
    func testOneAnswerIsOneEventFromEverySurface() {
        let recorder = RecordingAnalytics.install()
        let defaults = UserDefaults.ephemeral()
        let card = TripKey(serviceDay: day, tripId: "LW-0911")
        let notification = TripKey(serviceDay: day, tripId: "LW-1711")
        let schedule = TripKey(serviceDay: day, tripId: "LW-1741")

        DepartureQuestion.decline(card, in: defaults, surface: .card)
        DepartureQuestion.decline(card, in: defaults, surface: .card)
        DepartureQuestion.decline(card, in: defaults, surface: .notification)
        DepartureQuestion.count(notification, yes: true, surface: .notification, in: defaults)
        DepartureQuestion.count(notification, yes: true, surface: .notification, in: defaults)
        DepartureQuestion.count(notification, yes: true, surface: .card, in: defaults)
        DepartureQuestion.count(schedule, yes: true, surface: .schedule, in: defaults)
        DepartureQuestion.count(schedule, yes: true, surface: .schedule, in: defaults)

        XCTAssertEqual(recorder.events, [
            .departureQuestionAnswered(yes: false, surface: .card),
            .departureQuestionAnswered(yes: true, surface: .notification),
            .departureQuestionAnswered(yes: true, surface: .schedule),
        ])
        XCTAssertTrue(DepartureQuestion.isDeclined(card, in: defaults))
    }

    /// Another answer about the same train is another event, and the next day's train counts again; only today's answers
    /// are kept.
    func testAnotherAnswerOrDayCountsAgain() {
        let recorder = RecordingAnalytics.install()
        let defaults = UserDefaults.ephemeral()
        let today = TripKey(serviceDay: day, tripId: "LW-1711")
        let tomorrow = TripKey(serviceDay: ServiceDay(year: 2026, month: 12, day: 3), tripId: "LW-1711")

        DepartureQuestion.count(today, yes: true, surface: .schedule, in: defaults)
        DepartureQuestion.decline(today, in: defaults, surface: .schedule)
        DepartureQuestion.count(tomorrow, yes: true, surface: .card, in: defaults)

        XCTAssertEqual(recorder.names, Array(repeating: "departure_question_answered", count: 3))
        XCTAssertEqual(defaults.stringArray(forKey: DepartureQuestion.answeredKey), ["20261203/LW-1711/yes"])
    }

    // MARK: The feedback button's counts

    /// Two showings count 1 and 2, `nudges_seen` matches, and Settings › Testing's play keeps the count (TT-228's build
    /// cleared it, which sent `count` 1 twice and `nudges_seen` 0 after a showing).
    func testTwoShowingsCountOneAndTwoAndTheSheetSeesThem() {
        let recorder = RecordingAnalytics.install()
        let clock = TestClock(now: day.date(hour: 9, minute: 0))
        let nudge = FeedbackNudge(defaults: .ephemeral(), clock: clock, playsByItself: true)

        nudge.play()
        clock.advance(seconds: 20)
        nudge.sheetOpened(from: .schedule)
        nudge.playOnNextStill()
        nudge.play()
        nudge.sheetOpened(from: .settingsTab)

        XCTAssertEqual(recorder.events, [
            .feedbackNudgeShown(count: 1, reason: .open),
            .feedbackOpened(source: .schedule, afterNudge: true, nudgesSeen: 1),
            .feedbackNudgeShown(count: 2, reason: .testing),
            .feedbackOpened(source: .settingsTab, afterNudge: true, nudgesSeen: 2),
        ])
    }
}
