import SnapshotTesting
import SwiftUI
import XCTest
@testable import TrainTimes

/// Settings since TT-262 (D134) against boards 51 to 53 and the feature pages against boards 34 to 37 of the Settings canvas,
/// light and dark: the screen with everything set up, resting on a feature that is not set up (Widgets with none placed
/// too, TT-263), and with notifications off; each feature's page at each of its three steps and with the feature off; the
/// Lock Screen card's row Off and Off in iOS Settings (TT-264); and the Testing and Haptics pages. Drawn in the
/// key window so the safe areas render as on the simulator; the tab bar is in the app shell snapshots. Glass is drawn as
/// its solid fallback and nothing plays (`\.rendersGlass`, `\.playsSettingsMotion` and `\.playsFeatureIntros` off), so
/// the film rests and every step is its last frame.
final class SettingsSnapshotTests: XCTestCase {
    // MARK: Settings (boards 51 to 53)

    /// Board 51: both features on, two widgets placed, notifications on, Testing under the foot (a TestFlight build); the
    /// film rests on the first feature, "See how it works".
    @MainActor func testMainLight() { snapMain(.allowed, .light, showsTesting: true, direction: FakeDirectionLocation()) }
    /// Board 52: the same in dark, with Delays and Mock time on in Testing.
    @MainActor func testMainDark() {
        snapMain(.allowed, .dark, showsTesting: true, testingOn: true, direction: FakeDirectionLocation())
    }
    /// Board 53: location refused, so both rows say "Needs your location" and the film rests on Nearest station first with
    /// "Not set up yet · See how". An App Store build: no Testing.
    @MainActor func testMainNotSetUpLight() { snapMain(.allowed, .light, direction: FakeDirectionLocation(permission: .refused)) }
    @MainActor func testMainNotSetUpDark() { snapMain(.allowed, .dark, direction: FakeDirectionLocation(permission: .refused)) }
    /// Ride starts by itself turned off by two "Not on it", Nearest station first on: the film rests on the ride.
    @MainActor func testMainRideOffLight() { snapMain(.allowed, .light, direction: FakeDirectionLocation(), autoRideTurnedOff: true) }
    @MainActor func testMainRideOffDark() { snapMain(.allowed, .dark, direction: FakeDirectionLocation(), autoRideTurnedOff: true) }
    /// Board 53 (TT-263): both features on and no widget placed, so the Widgets row says "None yet" and the film rests on
    /// Widgets with "Not set up yet · See how", the widget landed on its small Home Screen.
    @MainActor func testMainNoWidgetsLight() { snapMain(.allowed, .light, direction: FakeDirectionLocation(), placed: 0) }
    @MainActor func testMainNoWidgetsDark() { snapMain(.allowed, .dark, direction: FakeDirectionLocation(), placed: 0) }
    /// Notifications off with two alerts switched on: the My trains tab's card over the film (board 13).
    @MainActor func testMainNotificationsOffLight() async {
        snapMain(.off, .light, direction: FakeDirectionLocation(), alerts: await twoAlerts())
    }
    @MainActor func testMainNotificationsOffDark() async {
        snapMain(.off, .dark, direction: FakeDirectionLocation(), alerts: await twoAlerts())
    }
    /// The Lock Screen card turned off by the rider (TT-264), the rest on: its row reads Off and the film rests on it.
    @MainActor func testMainLockCardOffLight() { snapMain(.allowed, .light, direction: FakeDirectionLocation(), lockCard: .riderOff) }
    @MainActor func testMainLockCardOffDark() { snapMain(.allowed, .dark, direction: FakeDirectionLocation(), lockCard: .riderOff) }
    /// Live Activities off for the app in iOS Settings: "Off in iOS Settings".
    // The Maps app row between Notifications and Send feedback, with Google Maps chosen (TT-276, D144; board 12).
    @MainActor func testMainMapsAppLight() { snapMain(.allowed, .light, direction: FakeDirectionLocation(), mapsApp: .google) }
    @MainActor func testMainMapsAppDark() { snapMain(.allowed, .dark, direction: FakeDirectionLocation(), mapsApp: .google) }

    @MainActor func testMainLockCardOffInIOSLight() { snapMain(.allowed, .light, direction: FakeDirectionLocation(), lockCard: .iosOff) }
    @MainActor func testMainLockCardOffInIOSDark() { snapMain(.allowed, .dark, direction: FakeDirectionLocation(), lockCard: .iosOff) }

    // MARK: The feature pages (boards 34 to 37)

    /// Board 37: Nearest station first on, at each step.
    @MainActor func testNearestStep1Light() { snapPage(.nearestStation, step: 0, .light) }
    @MainActor func testNearestStep1Dark() { snapPage(.nearestStation, step: 0, .dark) }
    @MainActor func testNearestStep2Light() { snapPage(.nearestStation, step: 1, .light) }
    @MainActor func testNearestStep2Dark() { snapPage(.nearestStation, step: 1, .dark) }
    @MainActor func testNearestStep3Light() { snapPage(.nearestStation, step: 2, .light) }
    @MainActor func testNearestStep3Dark() { snapPage(.nearestStation, step: 2, .dark) }
    /// Off: location never asked, "Turn on" and "Your location stays on the phone."
    @MainActor func testNearestOffLight() {
        snapPage(.nearestStation, step: 0, .light, direction: FakeDirectionLocation(permission: .notAsked))
    }
    @MainActor func testNearestOffDark() {
        snapPage(.nearestStation, step: 0, .dark, direction: FakeDirectionLocation(permission: .notAsked))
    }
    /// Board 35: Ride starts by itself on, with "Also when the app is closed" over the button, at each step.
    @MainActor func testRideStep1Light() { snapPage(.autoRide, step: 0, .light) }
    @MainActor func testRideStep1Dark() { snapPage(.autoRide, step: 0, .dark) }
    @MainActor func testRideStep2Light() { snapPage(.autoRide, step: 1, .light) }
    @MainActor func testRideStep2Dark() { snapPage(.autoRide, step: 1, .dark) }
    @MainActor func testRideStep3Light() { snapPage(.autoRide, step: 2, .light) }
    @MainActor func testRideStep3Dark() { snapPage(.autoRide, step: 2, .dark) }
    /// Off after two "Not on it": no closed switch, "Turn on" and its quiet line.
    @MainActor func testRideOffLight() { snapPage(.autoRide, step: 0, .light, autoRideTurnedOff: true) }
    @MainActor func testRideOffDark() { snapPage(.autoRide, step: 0, .dark, autoRideTurnedOff: true) }
    /// Board 36: the Lock Screen card on, at each step (TT-264).
    @MainActor func testLockStep1Light() { snapPage(.lockCard, step: 0, .light) }
    @MainActor func testLockStep1Dark() { snapPage(.lockCard, step: 0, .dark) }
    @MainActor func testLockStep2Light() { snapPage(.lockCard, step: 1, .light) }
    @MainActor func testLockStep2Dark() { snapPage(.lockCard, step: 1, .dark) }
    @MainActor func testLockStep3Light() { snapPage(.lockCard, step: 2, .light) }
    @MainActor func testLockStep3Dark() { snapPage(.lockCard, step: 2, .dark) }
    /// Off: "Turn on" and "Notifications still come when it is off."
    @MainActor func testLockOffLight() { snapPage(.lockCard, step: 0, .light, lockCard: .riderOff) }
    @MainActor func testLockOffDark() { snapPage(.lockCard, step: 0, .dark, lockCard: .riderOff) }
    /// Board 34 (TT-263): Widgets with none placed, "None yet", "Got it" and Edit Widget's line, at each step: the finger
    /// holding while the apps wiggle, Edit and Add Widget tapped, the widget landed with its check.
    @MainActor func testWidgetsStep1Light() { snapPage(.widgets, step: 0, .light, placed: 0) }
    @MainActor func testWidgetsStep1Dark() { snapPage(.widgets, step: 0, .dark, placed: 0) }
    @MainActor func testWidgetsStep2Light() { snapPage(.widgets, step: 1, .light, placed: 0) }
    @MainActor func testWidgetsStep2Dark() { snapPage(.widgets, step: 1, .dark, placed: 0) }
    @MainActor func testWidgetsStep3Light() { snapPage(.widgets, step: 2, .light, placed: 0) }
    @MainActor func testWidgetsStep3Dark() { snapPage(.widgets, step: 2, .dark, placed: 0) }

    // MARK: Testing

    /// settings-testing.png without Mock time: everything off, Demo place with the route's two stations and no look yet
    /// (TT-234, D116).
    @MainActor func testTestingOffLight() { snap(SettingsTestingPage(viewModel: testingModel()), .light) }
    @MainActor func testTestingOffDark() { snap(SettingsTestingPage(viewModel: testingModel()), .dark) }
    /// settings-testing.png: Delays and Mock time at 11:58 PM on Thu Nov 5 (TT-158, D51).
    @MainActor func testTestingMockTimeLight() {
        snap(SettingsTestingPage(viewModel: testingModel(testingOn: true)), .light, waits: true)
    }
    @MainActor func testTestingMockTimeDark() {
        snap(SettingsTestingPage(viewModel: testingModel(testingOn: true)), .dark, waits: true)
    }
    /// TT-195: Live data on Mixed (Demo trains off, as choosing it turns Delays off).
    @MainActor func testTestingLiveDataLight() { snap(SettingsTestingPage(viewModel: liveModel()), .light) }
    @MainActor func testTestingLiveDataDark() { snap(SettingsTestingPage(viewModel: liveModel()), .dark) }
    /// TT-234, D116: Demo place at Union, the route's To station.
    @MainActor func testTestingDemoPlaceLight() { snap(SettingsTestingPage(viewModel: demoPlaceModel()), .light) }
    @MainActor func testTestingDemoPlaceDark() { snap(SettingsTestingPage(viewModel: demoPlaceModel()), .dark) }
    /// TT-242, D120: Depart with Automatic ride on Boards, and Last check under the card: the ride started 104 s after the
    /// train left, the hold reached the server at 5:14 PM.
    @MainActor func testTestingDemoAutoRideLight() { snap(autoRidePage(), .light) }
    @MainActor func testTestingDemoAutoRideDark() { snap(autoRidePage(), .dark) }

    /// TT-250, D127: Ride with Express off and Wrong train on, its line under the switch.
    @MainActor func testTestingDemoWrongTrainLight() { snap(SettingsTestingPage(viewModel: wrongTrainModel()), .light) }
    @MainActor func testTestingDemoWrongTrainDark() { snap(SettingsTestingPage(viewModel: wrongTrainModel()), .dark) }

    /// TT-251, D127: the automatic ride's Last check after a wrong train warning, and Last wrong train check under Last
    /// look. Drawn taller than the screen so both lines show.
    @MainActor func testTestingWrongTrainCheckLight() { snap(wrongTrainCheckPage(), .light, layout: Self.tall) }
    @MainActor func testTestingWrongTrainCheckDark() { snap(wrongTrainCheckPage(), .dark, layout: Self.tall) }

    /// The iPhone 17 Pro's width and a page's length past the fold.
    private static var tall: SwiftUISnapshotLayout { .fixed(width: 402, height: 1500) }

    // MARK: Haptics (TT-214; Alarm and its moment since TT-250)

    @MainActor func testHapticsLight() { snap(SettingsHapticsPage(), .light) }
    @MainActor func testHapticsDark() { snap(SettingsHapticsPage(), .dark) }

    // MARK: Helpers

    /// The Testing page's model on the fixture route, Oakville to Union, so Demo place shows its two stations.
    @MainActor
    private func testingModel(testingOn: Bool = false) -> SettingsViewModel {
        model(.allowed, showsTesting: true, testingOn: testingOn, route: AlertFixtures.route)
    }

    @MainActor
    private func liveModel() -> SettingsViewModel {
        let page = testingModel()
        page.mockLive = .mixed
        return page
    }

    @MainActor
    private func wrongTrainModel() -> SettingsViewModel {
        let page = testingModel()
        page.demoTrains = .ride
        page.demoWrongTrain = true
        return page
    }

    @MainActor
    private func demoPlaceModel() -> SettingsViewModel {
        let page = testingModel()
        page.demoPlace = AlertFixtures.route.to.id
        return page
    }

    /// The Testing page with Depart and Automatic ride on Boards, its times in the 12-hour format so the hold reads 5:14 PM
    /// on any simulator.
    @MainActor
    private func autoRidePage() -> some View {
        let check = AutoRideCheck(
            outcome: .started, reason: nil, secondsAfter: 104, holdReachedAt: Date(timeIntervalSince1970: 1_793_916_840)
        )
        let page = model(.allowed, showsTesting: true, route: AlertFixtures.route, autoRideCheck: check)
        page.demoTrains = .departure
        page.demoAutoRide = .boards
        return SettingsTestingPage(viewModel: page).environment(\.timeFormatter, TimeFormatter(format: .twelveHour))
    }

    /// The Testing page with Depart and Automatic ride on Boards, the watch finished by a wrong train warning 95 s after
    /// the train left, and the wrong train check's warning: 95 s after the phone moved, the other way, from an alert.
    @MainActor
    private func wrongTrainCheckPage() -> some View {
        let check = AutoRideCheck(outcome: .wrongTrain, reason: nil, secondsAfter: 95, holdReachedAt: nil)
        let wrong = WrongTrainCheckResult(outcome: .warned, source: .alert, seconds: 95, reason: .wrongWay, why: nil)
        let page = model(.allowed, showsTesting: true, route: AlertFixtures.route, autoRideCheck: check, wrongTrainCheck: wrong)
        page.demoTrains = .departure
        page.demoAutoRide = .boards
        return SettingsTestingPage(viewModel: page).environment(\.timeFormatter, TimeFormatter(format: .twelveHour))
    }

    /// `direction` is Nearest station first's location reader, with nothing stored; nil is no reader, which reads off.
    /// Demo place is kept in defaults of its own, never the app's. `autoRideCheck` is what Last check shows. `wake` is Also
    /// when the app is closed; `autoRideStore` keeps Ride starts by itself's "off".
    @MainActor
    private func model(
        _ permission: NotificationPermission, showsTesting: Bool = false, testingOn: Bool = false, alerts: AlertRules? = nil,
        direction: (any DirectionLocating)? = nil, route: Route? = nil, autoRideCheck: AutoRideCheck? = nil,
        wrongTrainCheck: WrongTrainCheckResult? = nil, autoRideStore: AutoRideStore? = nil, wake: AutoRideWake? = nil,
        clock: any AppClock = SystemClock(), lockCard: LockCard = .on, mapsApp: MapsApp? = nil
    ) -> SettingsViewModel {
        let settings = AppSettings(defaults: .ephemeral())
        // Apple Maps alone shows no Maps app row; with a chosen app, all three are on the iPhone (TT-276).
        settings.mapsApp = mapsApp
        if testingOn {
            settings.demoTrains = .delays
            settings.mockTime = MockTimeSetting(
                start: Date(timeIntervalSince1970: 1_793_941_080), setAt: Date(timeIntervalSince1970: 1_000_000_000)
            )
        }
        let model = SettingsViewModel(
            settings: settings, permissions: FakeNotificationPermission(permission), appInfo: AppInfo(version: "1.0", build: "12"),
            showsTesting: showsTesting, clock: clock, alerts: alerts, autoRideStore: autoRideStore, autoRideWake: wake, direction: direction,
            directionStore: DirectionStore(defaults: nil), route: { route }, autoRideCheck: { autoRideCheck },
            wrongTrainCheck: { wrongTrainCheck }, lockCard: lockCard.store, liveActivitiesEnabled: { lockCard != .iosOff },
            defaults: .ephemeral(), installedMaps: FakeInstalledMaps(mapsApp == nil ? [.apple] : MapsApp.allCases)
        )
        model.permission = permission
        return model
    }

    /// The Lock Screen card (TT-264): on, turned off by the rider, or Live Activities off for the app in iOS Settings.
    private enum LockCard {
        case on, riderOff, iosOff

        @MainActor var store: LockCardStore {
            let store = LockCardStore(defaults: nil)
            store.isOff = self == .riderOff
            return store
        }
    }

    /// The My trains tab's two rules, one of them switched on.
    @MainActor
    private func twoAlerts() async -> AlertRules {
        await AlertsFixtures.rules(FakeAlertServer(), on: [AlertsFixtures.morning, AlertsFixtures.evening])
    }

    /// Ride starts by itself's store, turned off by two "Not on it" when asked, and its closed switch on with Always.
    @MainActor
    private func rideParts(turnedOff: Bool) -> (AutoRideStore, AutoRideWake) {
        let store = AutoRideStore(defaults: .ephemeral())
        if turnedOff {
            store.recordNotOnIt(at: Date(timeIntervalSince1970: 1_795_000_000))
            store.recordNotOnIt(at: Date(timeIntervalSince1970: 1_795_100_000))
        }
        store.closed = true
        return (store, AutoRideWake.switchOnly(location: FakeWakeLocation(allowsAlways: true), store: store))
    }

    @MainActor
    private func snapMain(
        _ permission: NotificationPermission, _ style: UIUserInterfaceStyle, showsTesting: Bool = false, testingOn: Bool = false,
        direction: (any DirectionLocating)? = nil, autoRideTurnedOff: Bool = false, alerts: AlertRules? = nil,
        placed: Int = 2, lockCard: LockCard = .on, mapsApp: MapsApp? = nil, testName: String = #function, line: UInt = #line
    ) {
        let (store, wake) = rideParts(turnedOff: autoRideTurnedOff)
        let settings = model(
            permission, showsTesting: showsTesting, testingOn: testingOn, alerts: alerts, direction: direction,
            autoRideStore: store, wake: wake, clock: FixedClock(now: AlertsFixtures.now), lockCard: lockCard, mapsApp: mapsApp
        )
        // How many widgets are placed (TT-263): set here, as the snapshot's model reads no WidgetKit.
        settings.placedCount = placed
        snap(SettingsView(viewModel: settings), style, testName: testName, line: line)
    }

    @MainActor
    private func snapPage(
        _ feature: IntroFeature, step: Int, _ style: UIUserInterfaceStyle,
        direction: any DirectionLocating = FakeDirectionLocation(), autoRideTurnedOff: Bool = false, placed: Int? = nil,
        lockCard: LockCard = .on,
        testName: String = #function, line: UInt = #line
    ) {
        let (store, wake) = rideParts(turnedOff: autoRideTurnedOff)
        let settings = model(.allowed, direction: direction, autoRideStore: store, wake: wake, lockCard: lockCard)
        settings.placedCount = placed
        let page = SettingsFeaturePage(
            viewModel: settings, session: FeatureIntroSession(feature: feature, source: .row, step: step)
        )
        snap(page.environment(\.timeFormatter, TimeFormatter(format: .twelveHour)), style, testName: testName, line: line)
    }

    @MainActor
    private func snap(
        _ view: some View, _ style: UIUserInterfaceStyle, waits: Bool = false,
        layout: SwiftUISnapshotLayout = .device(config: .iPhone17Pro), testName: String = #function, line: UInt = #line
    ) {
        let content = AnyView(
            view.environment(\.rendersGlass, false).environment(\.playsSettingsMotion, false).environment(\.playsFeatureIntros, false)
        )
        let image = Snapshotting<AnyView, UIImage>.image(
            drawHierarchyInKeyWindow: true,
            // The compact date picker and the system switch lay out a moment after they appear and anti-alias slightly
            // differently from run to run, so the Mock time page waits a moment and tolerates 1 % of pixels (TT-159).
            precision: waits ? 0.99 : 1,
            perceptualPrecision: 0.98,
            layout: layout,
            traits: UITraitCollection(userInterfaceStyle: style)
        ).comparedAsRecorded
        let strategy: Snapshotting<AnyView, UIImage> = waits ? .wait(for: 0.5, on: image) : image
        assertSnapshot(of: content, as: strategy, testName: testName, line: line)
    }
}
