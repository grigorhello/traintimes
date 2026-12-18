import XCTest
@testable import TrainTimes

/// iOS's rating prompt at a good moment (TT-287, D153): each good moment asks, each "never" holds it back, and the version
/// and 120-day limits hold across a relaunch.
@MainActor
final class RatingPromptTests: XCTestCase {
    private var defaults: UserDefaults!
    private var clock: TestClock!
    private var recorder: RecordingAnalytics!

    /// Noon on Thursday, Nov 19, 2026, in Toronto.
    private let start = Date(timeIntervalSince1970: 1_795_107_600)
    private let day: TimeInterval = 24 * 60 * 60

    override func setUp() async throws {
        try await super.setUp()
        defaults = .ephemeral()
        clock = TestClock(now: start)
        recorder = RecordingAnalytics.install()
    }

    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    // MARK: The rule

    /// Three days of use, nothing asked yet, the app opened an hour ago.
    private func history(_ change: (inout RatingRule.History) -> Void = { _ in }) -> RatingRule.History {
        var history = RatingRule.History(daysUsed: 3, version: "1.0.1", openedAt: start.addingTimeInterval(-3600))
        change(&history)
        return history
    }

    private func screen(
        _ myTrains: [TrainStatus] = [.onTime], today: Bool = true, freshness: Freshness? = nil
    ) -> RatingScreen {
        RatingScreen(isToday: today, freshness: freshness ?? .live(updatedAt: start), myTrains: myTrains)
    }

    private func moment(_ history: RatingRule.History, _ screen: RatingScreen) -> RatingMoment? {
        RatingRule.moment(history, screen: screen, now: start)
    }

    /// A good ride's moment comes at the next arrival, not while the app is still open from the ride.
    func testAGoodRideAsksAtTheNextArrival() {
        let ended = start.addingTimeInterval(-2 * 3600)
        XCTAssertEqual(moment(history { $0.rideAt = ended }, screen([])), .ride)
        XCTAssertNil(moment(history { $0.rideAt = ended; $0.openedAt = ended.addingTimeInterval(-60) }, screen([])))
        // A day later it has gone.
        let old = start.addingTimeInterval(-RatingRule.rideMomentLasts - 60)
        XCTAssertNil(moment(history { $0.rideAt = old; $0.openedAt = start.addingTimeInterval(-60) }, screen([])))
    }

    /// Schedule today with a switched-on My train on time, or one fresh live data says nothing about.
    func testAMyTrainOnTimeAsks() {
        XCTAssertEqual(moment(history(), screen([.onTime])), .myTrain)
        XCTAssertEqual(moment(history(), screen([.scheduled])), .myTrain)
        XCTAssertNil(moment(history(), screen([])))
        XCTAssertNil(moment(history(), screen([.onTime], today: false)))
        XCTAssertNil(moment(history(), screen([.onTime], freshness: .stale(lastReported: start))))
        XCTAssertNil(moment(history(), screen([.onTime], freshness: .scheduledOnly)))
    }

    func testNeverWhileAMyTrainIsLateOrCancelled() {
        let ride = history { $0.rideAt = start.addingTimeInterval(-7200) }
        for status: TrainStatus in [.delayed(minutes: 6, reportedAt: start), .cancelled(reportedAt: start), .stopSkipped] {
            XCTAssertNil(moment(history(), screen([.onTime, status])), "\(status)")
            XCTAssertNil(moment(ride, screen([status])), "\(status)")
        }
    }

    func testNeverOffline() {
        let ride = history { $0.rideAt = start.addingTimeInterval(-7200) }
        XCTAssertNil(moment(ride, screen([], freshness: .offline(lastUpdated: nil))))
        XCTAssertNil(moment(history(), screen([.onTime], freshness: .offline(lastUpdated: start))))
    }

    func testNeverOnABadDayOrSoonAfterFeedback() {
        XCTAssertNil(moment(history { $0.badDay = ServiceDay(containing: start) }, screen()))
        XCTAssertEqual(moment(history { $0.badDay = ServiceDay(containing: start - day) }, screen()), .myTrain)
        XCTAssertNil(moment(history { $0.feedbackAt = start - 13 * day }, screen()))
        XCTAssertEqual(moment(history { $0.feedbackAt = start - 15 * day }, screen()), .myTrain)
    }

    func testNeedsThreeDaysOfUse() {
        XCTAssertNil(moment(history { $0.daysUsed = 2 }, screen()))
    }

    func testOncePerVersionAndOnceIn120Days() {
        XCTAssertNil(moment(history { $0.askedVersion = "1.0.1"; $0.askedAt = start - 200 * day }, screen()))
        XCTAssertNil(moment(history { $0.askedVersion = "1.0"; $0.askedAt = start - 119 * day }, screen()))
        XCTAssertEqual(moment(history { $0.askedVersion = "1.0"; $0.askedAt = start - 121 * day }, screen()), .myTrain)
    }

    func testAGoodRideEndsAtYourStopLessThanFiveMinutesLate() {
        let due = start
        XCTAssertTrue(RatingRule.isGoodRide(.arrived, arrivedAt: due.addingTimeInterval(4 * 60 + 59), scheduledArrival: due))
        XCTAssertTrue(RatingRule.isGoodRide(.byRider, arrivedAt: due.addingTimeInterval(-60), scheduledArrival: due))
        XCTAssertFalse(RatingRule.isGoodRide(.arrived, arrivedAt: due.addingTimeInterval(5 * 60), scheduledArrival: due))
        // End ride before your stop, or any other ending, is no good moment.
        XCTAssertFalse(RatingRule.isGoodRide(.byRider, arrivedAt: nil, scheduledArrival: due))
        for reason: RideEndReason in [.leftTheLine, .cancelled, .notOnIt, .autoUndone, .wrongTrain] {
            XCTAssertFalse(RatingRule.isGoodRide(reason, arrivedAt: due, scheduledArrival: due), "\(reason)")
        }
    }

    // MARK: The store

    private func prompt(version: String = "1.0.1", asksByItself: Bool = true) -> RatingPrompt {
        RatingPrompt(defaults: defaults, clock: clock, version: version, asksByItself: asksByItself)
    }

    /// The app opened on three different days, from the background each time.
    private func use(_ prompt: RatingPrompt, days: Int) {
        for index in 0..<days {
            if index > 0 { clock.advance(seconds: day) }
            prompt.wentToBackground()
            prompt.opened()
        }
    }

    func testDaysOfUseCountOncePerDayAcrossARelaunch() {
        let first = prompt()
        first.opened()
        first.opened()
        clock.advance(minutes: 60)
        first.opened()
        XCTAssertEqual(first.daysUsed, 1)
        clock.advance(seconds: day)
        let relaunched = prompt()
        relaunched.opened()
        XCTAssertEqual(relaunched.daysUsed, 2)
    }

    func testAsksOncePerVersionAcrossARelaunch() {
        let first = prompt()
        use(first, days: 3)
        XCTAssertEqual(first.ask(screen()), .myTrain)
        XCTAssertEqual(recorder.events.last, AnalyticsEvent(
            "rating_prompt_requested", ["moment": .string("my_train"), "days_used": .int(3), "rides": .int(0)]
        ))
        XCTAssertNil(first.ask(screen()))

        // The same version never asks again; a new one waits out the 120 days.
        clock.advance(seconds: 200 * day)
        let sameVersion = prompt()
        sameVersion.opened()
        XCTAssertNil(sameVersion.ask(screen()))
        clock.set(start.addingTimeInterval(2 * day + 30 * day))
        let newVersion = prompt(version: "1.1")
        newVersion.opened()
        XCTAssertFalse(newVersion.mayAsk)
        XCTAssertNil(newVersion.ask(screen()))
        clock.set(start.addingTimeInterval(2 * day + 121 * day))
        let later = prompt(version: "1.1")
        later.opened()
        XCTAssertEqual(later.ask(screen()), .myTrain)
        XCTAssertEqual(recorder.names.filter { $0 == "rating_prompt_requested" }.count, 2)
    }

    func testAGoodRideAsksOnceTheAppComesBack() {
        let rating = prompt()
        use(rating, days: 3)
        let due = clock.now
        rating.rideEnded(.arrived, arrivedAt: due.addingTimeInterval(120), scheduledArrival: due)
        XCTAssertEqual(rating.rides, 1)
        // Still open from the ride: no ask.
        XCTAssertNil(rating.ask(screen([])))
        rating.wentToBackground()
        clock.advance(minutes: 30)
        rating.opened()
        XCTAssertEqual(rating.ask(screen([])), .ride)
        XCTAssertEqual(recorder.events.last?.properties["rides"], .int(1))
    }

    func testALateRideCountsButLeavesNoMoment() {
        let rating = prompt()
        use(rating, days: 3)
        let due = clock.now
        rating.rideEnded(.arrived, arrivedAt: due.addingTimeInterval(8 * 60), scheduledArrival: due)
        rating.wentToBackground()
        clock.advance(minutes: 30)
        rating.opened()
        XCTAssertEqual(rating.rides, 1)
        XCTAssertNil(rating.ask(screen([])))
    }

    /// Not on it, the undo by itself and a wrong train warning hold it back for the rest of the day.
    func testASpoiledDayHoldsItBackUntilTomorrow() {
        for reason: RideEndReason in [.notOnIt, .autoUndone, .wrongTrain] {
            defaults = .ephemeral()
            clock.set(start)
            let rating = prompt()
            use(rating, days: 3)
            rating.rideEnded(reason, arrivedAt: nil, scheduledArrival: nil)
            XCTAssertEqual(rating.rides, 0)
            XCTAssertFalse(rating.mayAsk, "\(reason)")
            XCTAssertNil(rating.ask(screen()), "\(reason)")
            clock.advance(seconds: day)
            XCTAssertEqual(rating.ask(screen()), .myTrain, "\(reason)")
        }
        defaults = .ephemeral()
        clock.set(start)
        let warned = prompt()
        use(warned, days: 3)
        warned.markBadDay()
        XCTAssertNil(warned.ask(screen()))
    }

    func testSentFeedbackHoldsItBackForTwoWeeks() {
        let rating = prompt()
        use(rating, days: 3)
        rating.feedbackSent()
        clock.advance(seconds: 13 * day)
        XCTAssertNil(prompt().ask(screen()))
        clock.advance(seconds: 2 * day)
        XCTAssertEqual(prompt().ask(screen()), .myTrain)
    }

    /// Settings › Testing asks on the next still Schedule whatever the rule says, once, and leaves the real ask untouched.
    func testTestingAsksOnceAndIsNotCounted() {
        let rating = prompt(asksByItself: false)
        XCTAssertFalse(rating.mayAsk)
        rating.askOnNextStill()
        XCTAssertTrue(rating.mayAsk)
        XCTAssertEqual(rating.ask(screen([.delayed(minutes: 9, reportedAt: start)])), .testing)
        XCTAssertEqual(recorder.events.last?.properties["moment"], .string("testing"))
        XCTAssertNil(rating.ask(screen()))
        XCTAssertNil(defaults.string(forKey: RatingPrompt.Key.askedVersion))
    }

    /// Fixture runs, previews and the unit test host never ask by itself, and keep nothing on device.
    func testNeverByItselfWhereItDoesNotAsk() {
        let rating = prompt(asksByItself: false)
        use(rating, days: 3)
        XCTAssertNil(rating.ask(screen()))
        // With no defaults it counts in memory only: a relaunch starts from nothing.
        let memory = RatingPrompt(defaults: nil, clock: clock, version: "1.0.1", asksByItself: true)
        use(memory, days: 3)
        XCTAssertEqual(memory.daysUsed, 3)
        XCTAssertEqual(RatingPrompt(defaults: nil, clock: clock, version: "1.0.1", asksByItself: true).daysUsed, 0)
    }
}
