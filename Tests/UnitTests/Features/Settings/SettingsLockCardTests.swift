import XCTest
@testable import TrainTimes

/// Settings › Lock Screen card (TT-264, D136): the row's three states, the page's button with its feels and
/// `setting_changed`, and the iOS Settings page when Live Activities are off there.
@MainActor
final class SettingsLockCardTests: XCTestCase {
    private var recorder: RecordingAnalytics!
    private var opened: [URL] = []

    override func setUp() async throws {
        try await super.setUp()
        recorder = RecordingAnalytics.install()
        opened = []
    }

    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    private func makeModel(
        _ store: LockCardStore, enabledInIOS: @escaping @MainActor () -> Bool = { true }, haptics: FakeHaptics = FakeHaptics()
    ) -> SettingsViewModel {
        SettingsViewModel(
            settings: AppSettings(defaults: .ephemeral()), permissions: FakeNotificationPermission(.allowed),
            appInfo: AppInfo(version: "1.0", build: "169"), showsTesting: true, autoRideStore: AutoRideStore(defaults: .ephemeral()),
            haptics: haptics,
            direction: FakeDirectionLocation(), directionStore: DirectionStore(defaults: nil),
            lockCard: store, liveActivitiesEnabled: enabledInIOS, defaults: .ephemeral(),
            openSettings: { [weak self] url in self?.opened.append(url) }
        )
    }

    func testTheRowIsThirdAndReadsItsThreeStates() {
        let store = LockCardStore(defaults: nil)
        let enabled = ActiveSwitch()
        enabled.isActive = true
        let model = makeModel(store, enabledInIOS: { enabled.isActive })
        XCTAssertEqual(model.features, [.nearestStation, .autoRide, .lockCard, .widgets])
        XCTAssertEqual(model.state(of: .autoRide), .on, "location and Precise Location: the other two read on")
        XCTAssertEqual(model.state(of: .lockCard), .on)
        XCTAssertEqual(model.quietLine(for: .lockCard), "intro.lock.notifications")

        enabled.isActive = false
        XCTAssertEqual(model.state(of: .lockCard), .offInIOS)
        XCTAssertEqual(FeatureState.offInIOS.word, "Off in iOS Settings")
        XCTAssertEqual(model.quietLine(for: .lockCard), "intro.lock.needs_ios")

        store.isOff = true
        XCTAssertEqual(model.state(of: .lockCard), .off, "the rider's off wins")
        XCTAssertEqual(model.quietLine(for: .lockCard), "intro.lock.notifications")
        XCTAssertEqual(model.restingFeature, .lockCard, "the film rests on it")
    }

    func testTurnOffTapsTurnOnPlaysRailJointAndEachIsCounted() async {
        let store = LockCardStore(defaults: nil)
        let haptics = FakeHaptics()
        let model = makeModel(store, haptics: haptics)

        let refusedOff = await model.turn(.lockCard, on: false)
        XCTAssertFalse(refusedOff)
        XCTAssertTrue(store.isOff)
        XCTAssertEqual(model.state(of: .lockCard), .off)
        XCTAssertEqual(haptics.played, [.tap])

        let refusedOn = await model.turn(.lockCard, on: true)
        XCTAssertFalse(refusedOn)
        XCTAssertFalse(store.isOff)
        XCTAssertEqual(haptics.played, [.tap, .railJoint])
        XCTAssertEqual(
            recorder.events,
            [
                .settingChanged("live_activity", value: "off", from: "intro"),
                .settingChanged("live_activity", value: "on", from: "intro"),
            ]
        )
        XCTAssertTrue(opened.isEmpty)
    }

    /// Live Activities off in iOS Settings: Turn on clears the rider's off and opens the app's page in iOS Settings; the
    /// card stays off there, so Warning and the line shakes.
    func testWithLiveActivitiesOffInIOSTurnOnOpensIOSSettings() async {
        let store = LockCardStore(defaults: nil)
        store.isOff = true
        let haptics = FakeHaptics()
        let model = makeModel(store, enabledInIOS: { false }, haptics: haptics)

        let refused = await model.turn(.lockCard, on: true)
        XCTAssertTrue(refused)
        XCTAssertFalse(store.isOff)
        XCTAssertEqual(model.state(of: .lockCard), .offInIOS)
        XCTAssertEqual(opened, [SettingsViewModel.locationSettingsURL])
        XCTAssertEqual(haptics.played, [.warning])
        XCTAssertEqual(recorder.events, [.settingsLinkOpened(.iosLiveActivities)], "no setting_changed: it is still not on")
    }
}
