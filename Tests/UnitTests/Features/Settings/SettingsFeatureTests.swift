import XCTest
@testable import TrainTimes

/// Settings' features since TT-262 (D134): each row's state, where the film rests, the page's button and its feels, and
/// one visit to a page as `feature_intro_opened` and `feature_intro_closed`.
@MainActor
final class SettingsFeatureTests: XCTestCase {
    private var recorder: RecordingAnalytics!

    override func setUp() async throws {
        try await super.setUp()
        recorder = RecordingAnalytics.install()
    }

    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    private func makeModel(
        _ location: (any DirectionLocating)?, direction: DirectionStore? = DirectionStore(defaults: nil),
        autoRide: AutoRideStore? = AutoRideStore(defaults: .ephemeral()), haptics: FakeHaptics = FakeHaptics()
    ) -> SettingsViewModel {
        SettingsViewModel(
            settings: AppSettings(defaults: .ephemeral()), permissions: FakeNotificationPermission(.allowed),
            appInfo: AppInfo(version: "1.0", build: "169"), showsTesting: true, autoRideStore: autoRide, haptics: haptics,
            direction: location, directionStore: direction, defaults: .ephemeral(), openSettings: { _ in }
        )
    }

    // MARK: The rows and the film

    func testBothFeaturesReadOnWithLocationAndPreciseLocation() {
        let model = makeModel(FakeDirectionLocation())
        XCTAssertEqual(model.features, [.nearestStation, .autoRide, .lockCard])
        XCTAssertEqual(model.state(of: .nearestStation), .on)
        XCTAssertEqual(model.state(of: .autoRide), .on)
        XCTAssertEqual(model.restingFeature, .nearestStation, "all set up: the film rests on the first")
    }

    func testIOSKeepingLocationReadsNeedsYourLocationUnlessTheRiderTurnedItOff() {
        let direction = DirectionStore(defaults: nil)
        let model = makeModel(FakeDirectionLocation(permission: .refused), direction: direction)
        XCTAssertEqual(model.state(of: .nearestStation), .needsLocation)
        XCTAssertEqual(model.state(of: .autoRide), .needsLocation)
        XCTAssertEqual(FeatureState.needsLocation.wordKey, "settings.state.needs_location")

        direction.isOff = true
        XCTAssertEqual(makeModel(FakeDirectionLocation(permission: .refused), direction: direction).state(of: .nearestStation), .off)
        XCTAssertEqual(makeModel(FakeDirectionLocation(isPrecise: false)).state(of: .autoRide), .needsLocation)
    }

    func testTheFilmRestsOnTheFirstFeatureNotSetUp() {
        let autoRide = AutoRideStore(defaults: .ephemeral())
        autoRide.isOff = true
        let model = makeModel(FakeDirectionLocation(), autoRide: autoRide)
        XCTAssertEqual(model.state(of: .autoRide), .off)
        XCTAssertEqual(model.restingFeature, .autoRide)
    }

    /// Fixture runs and previews have no location reader: both read off and the film rests on the first.
    func testWithNoReaderBothReadOff() {
        let model = makeModel(nil)
        XCTAssertEqual(model.state(of: .nearestStation), .off)
        XCTAssertEqual(model.state(of: .autoRide), .off)
        XCTAssertEqual(model.restingFeature, .nearestStation)
    }

    // MARK: The button

    func testTurningOffTapsAndTurningOnPlaysRailJoint() async {
        let haptics = FakeHaptics()
        let model = makeModel(FakeDirectionLocation(), haptics: haptics)

        let refusedOff = await model.turn(.nearestStation, on: false)
        XCTAssertFalse(refusedOff)
        XCTAssertEqual(model.state(of: .nearestStation), .off)
        XCTAssertEqual(haptics.played, [.tap])

        let refusedOn = await model.turn(.nearestStation, on: true)
        XCTAssertFalse(refusedOn)
        XCTAssertEqual(model.state(of: .nearestStation), .on)
        XCTAssertEqual(haptics.played, [.tap, .railJoint])

        await model.turn(.autoRide, on: false)
        XCTAssertEqual(model.state(of: .autoRide), .off)
        XCTAssertEqual(haptics.played, [.tap, .railJoint, .tap])
        XCTAssertEqual(
            recorder.events.filter { $0.name == "setting_changed" },
            [
                .settingChanged("auto_direction", value: "off", from: "intro"),
                .settingChanged("auto_direction", value: "on", from: "intro"),
                .settingChanged("auto_ride", value: "off", from: "intro"),
            ]
        )
    }

    /// iOS keeps it off (location refused, or a prompt answered Don't Allow): Warning, and the page shakes its line.
    func testIOSKeepingItOffWarns() async {
        let haptics = FakeHaptics()
        let model = makeModel(FakeDirectionLocation(permission: .refused), haptics: haptics)
        let refused = await model.turn(.nearestStation, on: true)
        XCTAssertTrue(refused)
        XCTAssertEqual(haptics.played, [.warning])

        let asked = FakeDirectionLocation(permission: .notAsked)
        asked.answer = .refused
        let promptHaptics = FakeHaptics()
        let prompted = makeModel(asked, haptics: promptHaptics)
        let refusedAtPrompt = await prompted.turn(.autoRide, on: true)
        XCTAssertTrue(refusedAtPrompt)
        XCTAssertEqual(asked.requests, 1)
        XCTAssertEqual(promptHaptics.played, [.warning])
    }

    func testAPromptAllowedTurnsItOn() async {
        let haptics = FakeHaptics()
        let location = FakeDirectionLocation(permission: .notAsked)
        let model = makeModel(location, haptics: haptics)
        let refused = await model.turn(.nearestStation, on: true)
        XCTAssertFalse(refused)
        XCTAssertEqual(location.requests, 1)
        XCTAssertEqual(model.state(of: .nearestStation), .on)
        XCTAssertEqual(haptics.played, [.railJoint])
    }

    // MARK: One visit

    func testAVisitIsCountedOnceWhenItLandsAndOnceWhenItGoes() {
        let clock = TestClock(now: Date(timeIntervalSinceReferenceDate: 800_000_000))
        let session = FeatureIntroSession(feature: .autoRide, source: .film, now: { clock.now })
        XCTAssertTrue(recorder.events.isEmpty, "making the page sends nothing")

        session.landed(plays: true)
        session.landed(plays: true)
        XCTAssertEqual(recorder.events, [.featureIntroOpened(.autoRide, source: .film)])

        clock.advance(seconds: 7)
        session.close()
        session.close()
        XCTAssertEqual(
            recorder.events,
            [
                .featureIntroOpened(.autoRide, source: .film),
                .featureIntroClosed(.autoRide, stepsSeen: 3, byHand: false, seconds: 7, outcome: .back),
            ]
        )
    }

    func testTheClosingEventSaysWhatTheButtonDidAndWhetherTheRiderSteppedByHand() {
        let clock = TestClock(now: Date(timeIntervalSinceReferenceDate: 800_000_000))
        let session = FeatureIntroSession(feature: .nearestStation, source: .row, now: { clock.now })
        session.landed(plays: false)
        session.steps.next(at: clock.now)

        session.record(turnedOn: true, refused: true)
        XCTAssertEqual(session.refusals, 1, "iOS kept it off: the line shakes")
        XCTAssertEqual(session.outcome, .back)
        session.record(turnedOn: true, refused: false)
        XCTAssertEqual(session.outcome, .turnedOn)

        clock.advance(seconds: 2)
        session.close()
        XCTAssertEqual(
            recorder.events.last,
            .featureIntroClosed(.nearestStation, stepsSeen: 2, byHand: true, seconds: 2, outcome: .turnedOn)
        )
    }

    /// A page closed before it landed (a snapshot, a redraw that made the session again) sends nothing.
    func testAPageThatNeverLandedSendsNothing() {
        let session = FeatureIntroSession(feature: .autoRide, source: .row)
        session.close()
        XCTAssertTrue(recorder.events.isEmpty)
    }
}
