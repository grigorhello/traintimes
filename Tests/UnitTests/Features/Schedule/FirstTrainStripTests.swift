import XCTest
@testable import TrainTimes

/// The first train strip (TT-288, D157): shown once Schedule's cards are in on Today, on at most 5 days, until the first
/// train is saved or "Not now"; never with a train in My trains; its place in the strip slot; its sheet and its events.
@MainActor
final class FirstTrainStripTests: XCTestCase {
    private var recorder: RecordingAnalytics!
    /// Sunday Dec 20, 2026, 9:00 AM in Toronto.
    private let morning = Date(timeIntervalSince1970: 1_797_775_200)

    private final class MyTrains {
        var hasTrain = false
    }

    override func setUp() async throws {
        try await super.setUp()
        recorder = RecordingAnalytics.install()
    }

    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    private func strip(
        defaults: UserDefaults? = .ephemeral(), clock: TestClock? = nil, myTrains: MyTrains = MyTrains(),
        haptics: FakeHaptics = FakeHaptics(), ready: Bool = true
    ) -> FirstTrainStrip {
        let strip = FirstTrainStrip(
            defaults: defaults, clock: clock ?? TestClock(now: morning), hasTrain: { myTrains.hasTrain }, haptics: haptics
        )
        strip.scheduleReady = ready
        return strip
    }

    func testShowsOnceScheduleIsReady() {
        let strip = strip(ready: false)
        XCTAssertFalse(strip.isShown, "Not before the first cards are in")

        strip.scheduleReady = true
        XCTAssertTrue(strip.isShown)
    }

    func testNeverWithATrainInMyTrains() {
        let myTrains = MyTrains()
        myTrains.hasTrain = true
        XCTAssertFalse(strip(myTrains: myTrains).isShown)
    }

    func testShownCountsOncePerInstall() {
        let defaults = UserDefaults.ephemeral()
        let first = strip(defaults: defaults)
        first.stripAppeared()
        first.stripAppeared()
        strip(defaults: defaults).stripAppeared()

        XCTAssertEqual(recorder.events, [.firstTrainStripShown])
    }

    func testOnFiveDaysAtMost() {
        let defaults = UserDefaults.ephemeral()
        let clock = TestClock(now: morning)
        for _ in 0..<5 {
            let strip = strip(defaults: defaults, clock: clock)
            XCTAssertTrue(strip.isShown)
            strip.stripAppeared()
            strip.stripAppeared()
            clock.advance(minutes: 24 * 60)
        }

        XCTAssertFalse(strip(defaults: defaults, clock: clock).isShown, "Not on a sixth day")
        clock.advance(minutes: -24 * 60)
        XCTAssertTrue(strip(defaults: defaults, clock: clock).isShown, "Still on the fifth day")
    }

    func testShowMeKeepsTheStripAndCountsTheFirstTapOnly() {
        let strip = strip()
        strip.showMe()
        XCTAssertNotNil(strip.intro)
        strip.closeIntro()
        XCTAssertNil(strip.intro)
        strip.showMe()

        XCTAssertTrue(strip.isShown, "Show me does not answer the strip")
        XCTAssertEqual(recorder.events, [.firstTrainStripAnswered("show_me")])
    }

    func testNotNowClosesItForGood() {
        let defaults = UserDefaults.ephemeral()
        let strip = strip(defaults: defaults)

        strip.notNow()

        XCTAssertFalse(strip.isShown)
        XCTAssertEqual(recorder.events, [.firstTrainStripAnswered("not_now")])
        XCTAssertFalse(self.strip(defaults: defaults).isShown, "Not again after a relaunch")
    }

    func testAKeptTrainAnswersItSaved() {
        let strip = strip()
        strip.stripAppeared()

        strip.trainKept()
        strip.trainKept()

        XCTAssertFalse(strip.isShown)
        XCTAssertEqual(recorder.events, [.firstTrainStripShown, .firstTrainStripAnswered("saved")])
    }

    /// An install that already has a train never saw the strip: it is answered with nothing sent.
    func testATrainBeforeTheStripSendsNothing() {
        let strip = strip()
        strip.trainKept()

        XCTAssertFalse(strip.isShown)
        XCTAssertTrue(recorder.events.isEmpty)
    }

    func testPickMyTrainClosesTheSheetAndPointsAtTheBell() {
        let strip = strip()
        strip.showMe()
        strip.intro?.session.landed(plays: false)
        let before = recorder.events.count

        strip.pickMyTrain()

        XCTAssertNil(strip.intro)
        XCTAssertEqual(strip.pickRequest, 1)
        XCTAssertTrue(strip.isShown, "The strip stays until a train is saved")
        XCTAssertEqual(
            Array(recorder.events.dropFirst(before)),
            [.featureIntroClosed(.lockCard, stepsSeen: 1, byHand: false, seconds: 0, outcome: .pickMyTrain)]
        )
    }

    func testTheSheetCountsAsAFirstTrainVisit() {
        let strip = strip()
        strip.showMe()
        let before = recorder.events.count

        strip.intro?.session.landed(plays: false)
        strip.closeIntro()

        XCTAssertEqual(strip.pickRequest, 0, "A swipe down leaves Schedule as it was")
        XCTAssertEqual(
            Array(recorder.events.dropFirst(before)),
            [
                .featureIntroOpened(.lockCard, source: .firstTrain),
                .featureIntroClosed(.lockCard, stepsSeen: 1, byHand: false, seconds: 0, outcome: .dismissed),
            ]
        )
    }

    func testAStepByHandTicks() {
        let haptics = FakeHaptics()
        strip(haptics: haptics).introStepped()
        XCTAssertEqual(haptics.played, [.tick])
    }

    func testTestingShowsItWhateverTheRuleSaysAndCountsNothing() {
        let myTrains = MyTrains()
        myTrains.hasTrain = true
        let strip = strip(myTrains: myTrains)
        strip.showForTesting()
        XCTAssertTrue(strip.isShown)

        strip.stripAppeared()
        strip.showMe()
        strip.notNow()

        XCTAssertFalse(strip.isShown)
        XCTAssertTrue(recorder.events.isEmpty)
        XCTAssertFalse(strip.kept.isAnswered, "Nothing of the forced strip is kept")
    }

    func testNoneInFixtureRuns() {
        let strip = FirstTrainStrip(shows: false, defaults: nil, hasTrain: { false })
        strip.scheduleReady = true
        XCTAssertFalse(strip.isShown)
    }

    /// The wrong train warning, the ride, the departure question and the other one-time strips come first.
    func testItsPlaceInTheStripSlot() {
        XCTAssertEqual(RideStripContent(warnsWrongTrain: true, isRiding: false, showsFirstTrainStrip: true), .wrongTrain)
        XCTAssertEqual(RideStripContent(isRiding: true, showsFirstTrainStrip: true), .riding)
        XCTAssertEqual(RideStripContent(isRiding: false, asksDeparture: true, showsFirstTrainStrip: true), .asking)
        XCTAssertEqual(RideStripContent(isRiding: false, showsAutoRideStrip: true, showsFirstTrainStrip: true), .autoRide)
        XCTAssertEqual(RideStripContent(isRiding: false, showsRefundStrip: true, showsFirstTrainStrip: true), .refund)
        XCTAssertEqual(RideStripContent(isRiding: false, showsFirstTrainStrip: true), .firstTrain)
        XCTAssertEqual(RideStripContent(isRiding: false), .otherwise)
    }
}
