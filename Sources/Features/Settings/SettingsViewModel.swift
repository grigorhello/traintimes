import Foundation
import Observation
import UIKit

/// Version and build from the bundle, for Settings' foot.
struct AppInfo: Equatable, Sendable {
    var version: String
    var build: String

    static var main: AppInfo {
        AppInfo(
            version: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "",
            build: Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? ""
        )
    }
}

/// One station on Settings › Testing › Demo place's switch (TT-234, D116): its id and its short name.
struct DemoPlaceStation: Equatable, Identifiable, Sendable {
    let id: String
    let name: String
}

/// Settings (TT-105, TT-168, redesigned in TT-262, D134): the film and the features' rows with their pages (Nearest station
/// first, TT-234, D116; Ride starts by itself and its closed switch, TT-243, D120; the Lock Screen card, TT-264, D136;
/// Widgets and the placed count, TT-263), the Notifications row, the foot and the Testing page of TestFlight and Debug builds.
@Observable @MainActor
final class SettingsViewModel {
    /// Pages on traintimes.ca (TT-151), the foot's links, opened in Safari.
    static let dataURL = URL(string: "https://traintimes.ca/data")!
    static let privacyURL = URL(string: "https://traintimes.ca/privacy")!
    /// The App Store's write-a-review page for Train Times (TT-287, D153), so a rider can always rate it.
    static let rateURL = URL(string: "https://apps.apple.com/app/id6832124777?action=write-review")!
    /// The app's page in the Settings app, where location and Precise Location are allowed (TT-234, D116), and Live
    /// Activities (TT-264).
    static let locationSettingsURL = URL(string: UIApplication.openSettingsURLString)!

    /// The Notifications row's dot: green while notifications are allowed, red once the rider turned them off in iOS
    /// Settings, grey while the app has never asked.
    enum NotificationDot: Equatable {
        case green, red, grey
    }

    let settings: AppSettings
    let appInfo: AppInfo
    /// The Testing page (Demo trains, Mock time) shows in TestFlight and Debug builds only (D49).
    let showsTesting: Bool
    /// nil until the first read from the system; refreshed each time Settings appears or the app returns to the foreground.
    var permission: NotificationPermission?
    private let permissions: any NotificationPermissionProviding
    /// The alert rules, for the Notifications row's prompt and the off card's count; nil in tests that need neither.
    private let alerts: AlertRules?
    /// The app's clock (with Mock time off, the device or fixture clock): Mock time starts from its "now".
    private let clock: any AppClock
    /// Automatic ride's "off" and When the app is closed's "on" (TT-243, D120); nil (previews, most tests) reads both off.
    private let autoRideStore: AutoRideStore?
    /// When the app is closed: Always and the wake-ups; nil hides the row (fixture runs, previews, most tests).
    private let autoRideWake: AutoRideWake?
    /// The one-time strip on Schedule, drawn again when Automatic ride changes here.
    private let autoRideStrip: AutoRideStrip?
    /// Done when the Notifications row turned them on (TT-215, D100); the feature pages' feels (TT-262, D134).
    private let haptics: any HapticPlaying
    /// Automatic direction's location reader and what it keeps on device (TT-234, D116). With either missing (previews,
    /// most tests) the switch reads off and a tap does nothing, as with a reader that is `.unavailable` (fixture runs).
    private let direction: (any DirectionLocating)?
    private let directionStore: DirectionStore?
    /// The look, for Settings › Testing › Last look.
    private let look: DirectionLook?
    /// Schedule's route: Demo place is one of its two stations.
    private let route: @MainActor () -> Route?
    /// How the automatic ride's last watch ended (TT-242, D120), for Settings › Testing › Last check; nil before any.
    private let autoRideCheck: @MainActor () -> AutoRideCheck?
    /// How the last wrong train check ended (TT-251, D127), for Settings › Testing › Last wrong train check; nil before any.
    private let wrongTrainCheck: @MainActor () -> WrongTrainCheckResult?
    /// Schedule's open meter, for Last open (TT-293, D156).
    private let openMeter: @MainActor () -> ScheduleOpenMeter?
    /// The Lock Screen card switch (TT-264, D136): the rider's "off". Nil (previews, most tests) reads on.
    private let lockCard: LockCardStore?
    /// Live Activities are allowed for the app in iOS Settings (`ActivityAuthorizationInfo`); true where nothing reads it
    /// (fixture runs, previews, tests that do not set it).
    private let liveActivitiesEnabled: @MainActor () -> Bool
    /// Where Demo place is stored: the app's defaults, as `AppSettings` stores Demo trains; tests pass their own.
    private let defaults: UserDefaults
    /// Opens a page of the Settings app or Safari; tests record the page instead.
    private let openSettings: @MainActor (URL) -> Void
    /// The placed widgets (TT-263): WidgetKit in the app, none in fixture runs; nil (previews, most tests) never reads.
    private let placedWidgets: (any PlacedWidgetsProviding)?
    /// The maps apps on the iPhone (TT-276, D144): Settings › Maps app shows with two or more.
    private let installedMaps: any InstalledMapsReading
    /// Read when Settings is made and each time it appears or the app comes back, so an app installed or deleted counts.
    private(set) var mapsApps: [MapsApp]
    /// "Open directions in" shows over Settings, from the Maps app row.
    var asksMaps = false
    /// How many widgets are placed, on the Home Screen, the Lock Screen and in StandBy: Widgets' row, badge and resting
    /// rule. nil until the first read; a read WidgetKit could not answer keeps the last count.
    var placedCount: Int?
    /// Bumped when the location permission, Live Activities in iOS Settings, the stored "off" or Demo place may have
    /// changed. Neither iOS reading is observed, so the features' states read this to be drawn again.
    private var directionReads = 0
    /// The stored Demo place, whichever route shows.
    private var storedDemoPlace: String?

    init(
        settings: AppSettings,
        permissions: any NotificationPermissionProviding = SystemNotificationPermission(),
        appInfo: AppInfo = .main,
        showsTesting: Bool = BuildChannel.showsTesting,
        clock: any AppClock = SystemClock(),
        alerts: AlertRules? = nil,
        autoRideStore: AutoRideStore? = nil,
        autoRideWake: AutoRideWake? = nil,
        autoRideStrip: AutoRideStrip? = nil,
        haptics: any HapticPlaying = TTHaptics.shared,
        direction: (any DirectionLocating)? = nil,
        directionStore: DirectionStore? = nil,
        look: DirectionLook? = nil,
        route: @escaping @MainActor () -> Route? = { nil },
        autoRideCheck: @escaping @MainActor () -> AutoRideCheck? = { nil },
        wrongTrainCheck: @escaping @MainActor () -> WrongTrainCheckResult? = { nil },
        openMeter: @escaping @MainActor () -> ScheduleOpenMeter? = { nil },
        lockCard: LockCardStore? = nil,
        liveActivitiesEnabled: @escaping @MainActor () -> Bool = { true },
        defaults: UserDefaults = .standard,
        placedWidgets: (any PlacedWidgetsProviding)? = nil,
        installedMaps: any InstalledMapsReading = SystemInstalledMaps(),
        openSettings: @escaping @MainActor (URL) -> Void = { UIApplication.shared.open($0, options: [:], completionHandler: nil) }
    ) {
        self.haptics = haptics
        self.settings = settings
        self.showsTesting = showsTesting
        self.permissions = permissions
        self.appInfo = appInfo
        self.clock = clock
        self.alerts = alerts
        self.autoRideStore = autoRideStore
        self.autoRideWake = autoRideWake
        self.autoRideStrip = autoRideStrip
        self.direction = direction
        self.directionStore = directionStore
        self.look = look
        self.route = route
        self.autoRideCheck = autoRideCheck
        self.wrongTrainCheck = wrongTrainCheck
        self.openMeter = openMeter
        self.lockCard = lockCard
        self.liveActivitiesEnabled = liveActivitiesEnabled
        self.defaults = defaults
        self.placedWidgets = placedWidgets
        self.installedMaps = installedMaps
        mapsApps = installedMaps.apps
        self.openSettings = openSettings
        storedDemoPlace = defaults.string(forKey: DemoPlace.key).flatMap { $0.isEmpty ? nil : $0 }
    }

    /// Delays, Offline and Platform make their own live status, so choosing one turns Live data off (TT-195). The switches
    /// under a mode go with it (TT-270): leaving Depart turns Automatic ride off, leaving Ride turns Wrong train off, and
    /// leaving both turns Express off, so nothing stays stored while the row reads Off.
    var demoTrains: DemoTrains {
        get { settings.demoTrains }
        set {
            settings.demoTrains = newValue
            if newValue.makesLiveStatus { settings.mockLive = .off }
            if newValue != .departure { settings.demoAutoRide = .off }
            if newValue != .ride { settings.demoWrongTrain = false }
            if newValue != .ride { settings.demoLate = false }
            if newValue != .ride, newValue != .departure { settings.demoExpress = false }
        }
    }

    /// Settings › Testing › Express (TT-232): the demo ride, from Ride's question or Depart's "I’m on board", is the express
    /// that does not stop between Union and Clarkson. The switch shows with those two modes.
    var demoExpress: Bool {
        get { settings.demoExpress }
        set { settings.demoExpress = newValue }
    }

    var showsDemoExpress: Bool { demoTrains == .ride || demoTrains == .departure }

    /// Settings › Testing › Demo trains › Ride › Wrong train (TT-250, D127): about 10 s into the demo ride the wrong train
    /// warning comes and buzzes five times. The switch shows with Ride only; turning it on or off starts the ride again.
    var demoWrongTrain: Bool {
        get { settings.demoWrongTrain }
        set { settings.demoWrongTrain = newValue }
    }

    var showsDemoWrongTrain: Bool { demoTrains == .ride }

    /// Settings › Testing › Demo trains › Ride › Arrives late (TT-289, D155): the demo ride reaches Clarkson 18 min late and
    /// the money back strip shows at the next arrival. Shows with Ride, beside Wrong train; turning it on or off starts the
    /// ride again.
    var demoLate: Bool {
        get { settings.demoLate }
        set { settings.demoLate = newValue }
    }

    /// Settings › Testing › Demo trains › Depart › Automatic ride (TT-242, D120): the demo watch decides whether the phone
    /// left with the demo departure's train. The switch shows with Depart only.
    var demoAutoRide: DemoAutoRide {
        get { settings.demoAutoRide }
        set { settings.demoAutoRide = newValue }
    }

    var showsDemoAutoRide: Bool { demoTrains == .departure }

    /// Settings › Testing › Live data (TT-195): choosing a feed turns off a Demo trains mode that makes its own.
    var mockLive: MockLive {
        get { settings.mockLive }
        set {
            settings.mockLive = newValue
            if newValue != .off, settings.demoTrains.makesLiveStatus { settings.demoTrains = .off }
        }
    }

    /// Settings › Testing › Demo weather (TT-226).
    var isDemoWeatherOn: Bool {
        get { settings.demoWeather }
        set { settings.demoWeather = newValue }
    }

    // MARK: Notifications

    /// The dot beside the Notifications row; nil until the permission has been read.
    var notificationDot: NotificationDot? {
        switch permission {
        case .allowed: .green
        case .off: .red
        case .notAsked: .grey
        case nil: nil
        }
    }

    /// "On" while allowed; "Off" for a denied or never asked permission.
    var notificationWord: String? {
        switch permission {
        case .allowed: String(localized: "settings.notifications.on")
        case .off, .notAsked: String(localized: "settings.notifications.off")
        case nil: nil
        }
    }

    /// Alerts switched on and still in force: the number the off card speaks of, as on the Alerts tab (TT-169).
    var switchedOnCount: Int {
        alerts?.switchedOnCount(on: ServiceDay(containing: clock.now)) ?? 0
    }

    /// The app's page in the Settings app, where notifications are turned back on.
    var notificationSettingsURL: URL {
        URL(string: UIApplication.openNotificationSettingsURLString)!
    }

    /// The "Notifications are off" card over the film (TT-262, D134), as on the My trains tab: notifications turned off in
    /// iOS Settings with alerts switched on.
    var warnsNotificationsOff: Bool {
        permission == .off && switchedOnCount > 0
    }

    /// The Notifications row: the iOS prompt while the app has never asked, otherwise the app's page in iOS Settings.
    func notificationsTapped() async {
        if permission == .notAsked {
            await turnOnNotifications()
        } else {
            open(.iosNotifications)
        }
    }

    // MARK: Maps app (TT-276, D144)

    /// The Maps app row, between Notifications and Send feedback, only while the iPhone has two or more maps apps.
    var showsMapsApp: Bool { mapsApps.count >= 2 }

    /// The row's value: the kept app while it is still on the iPhone, else "Not chosen" (Directions then asks).
    var mapsAppValue: String {
        guard let app = settings.mapsApp, mapsApps.contains(app) else {
            return String(localized: "settings.maps_app.not_chosen")
        }
        return app.name
    }

    /// Reads the maps apps on the iPhone again.
    func refreshMaps() {
        mapsApps = installedMaps.apps
    }

    /// The row's tap: "Open directions in", as Directions asks it.
    func mapsAppTapped() {
        refreshMaps()
        asksMaps = true
    }

    /// An app picked in the dialog: kept for Directions, with a Tick.
    func chooseMaps(_ app: MapsApp) {
        asksMaps = false
        settings.mapsApp = app
        haptics.play(.mapsChosen)
        Analytics.track(.mapsAppChosen(app, source: .settings))
    }

    /// Opens one of Settings' links outside the app and counts it (`settings_link_opened`).
    func open(_ link: SettingsLink) {
        Analytics.track(.settingsLinkOpened(link))
        switch link {
        case .privacy: openSettings(Self.privacyURL)
        case .scheduleData: openSettings(Self.dataURL)
        case .iosNotifications: openSettings(notificationSettingsURL)
        case .iosLocation, .iosLiveActivities: openSettings(Self.locationSettingsURL)
        case .rate: openSettings(Self.rateURL)
        }
    }

    /// Reads the notification permission, and has the Automatic direction switch read the location permission again
    /// (TT-234): at once, and once more after the wait, when iOS has had a moment to hand over a change made in the
    /// Settings app.
    func refreshPermission() async {
        directionReads += 1
        permission = await permissions.current()
        directionReads += 1
    }

    /// The iOS prompt, once, through the alert rules (D41, revised by D57); the row updates with the answer.
    func turnOnNotifications() async {
        if let alerts {
            await alerts.requestPermission()
        } else {
            _ = await permissions.request()
        }
        let was = permission
        await refreshPermission()
        if permission == .allowed, was != .allowed { haptics.play(.confirmed) }
    }

    // MARK: Automatic direction (TT-234, D116)

    /// The reader and the store, where Automatic direction can work; nil in fixture runs, previews and the unit test host.
    private var directionReader: (location: any DirectionLocating, store: DirectionStore)? {
        guard let direction, let directionStore, direction.permission != .unavailable else { return nil }
        return (direction, directionStore)
    }

    /// The Automatic direction switch. It reads on while location is allowed with Precise Location, unless the rider
    /// turned it off: only that "off" is stored. Setting it is the rider's tap (`tapAutoDirection(_:)`).
    var autoDirection: Bool {
        get {
            _ = directionReads
            guard let reader = directionReader else { return false }
            return reader.location.readsOn(reader.store)
        }
        set { tapAutoDirection(newValue) }
    }

    /// What iOS keeps the features from, as a strings key: location refused, or Precise Location off; nil when neither
    /// (or with no location reader).
    private var locationBlock: String? {
        _ = directionReads
        guard let location = direction, location.permission != .unavailable else { return nil }
        switch location.permission {
        case .refused: return "settings.auto_direction.needs_location"
        case .allowed where !location.isPrecise: return "settings.auto_direction.needs_precise"
        case .allowed, .notAsked, .unavailable: return nil
        }
    }

    /// The rider's tap on the switch. Off stores the "off". On clears it, and then: location never asked (or Allow Once
    /// ran out) shows the iOS prompt at once; location refused, or Precise Location off, opens the app's page in the
    /// Settings app and the switch stays off. Everything but the prompt is done before the switch is drawn again, so it
    /// never jumps back under the finger. Returns the task that waits for the prompt's answer, nil when none was shown.
    @discardableResult
    func tapAutoDirection(_ on: Bool) -> Task<Void, Never>? {
        guard let reader = directionReader else {
            autoDirectionSettled(from: false)
            return nil
        }
        let was = reader.location.readsOn(reader.store)
        var prompt: Task<Void, Never>?
        if on {
            reader.store.isOff = false
            switch reader.location.permission {
            case .notAsked:
                prompt = Task {
                    _ = await self.direction?.requestWhenInUse()
                    self.autoDirectionSettled(from: was)
                }
            case .refused:
                open(.iosLocation)
            case .allowed:
                if !reader.location.isPrecise { open(.iosLocation) }
            case .unavailable:
                break
            }
        } else if was {
            reader.store.isOff = true
            // An unanswered one-time strip on Schedule goes and counts as answered (TT-236).
            look?.turnedOffInSettings()
        }
        if prompt == nil { autoDirectionSettled(from: was) }
        return prompt
    }

    /// A tap is done. `setting_changed` is sent only when it left the switch changed: not when iOS refuses, not when the
    /// tap only opened the Settings app, and never when the permission alone changes the switch. The switch is drawn
    /// again either way, so one the tap could not change goes back.
    private func autoDirectionSettled(from was: Bool) {
        directionReads += 1
        let isOn = autoDirection
        if isOn != was { Analytics.track(.settingChanged("auto_direction", value: isOn ? "on" : "off", from: "intro")) }
    }

    // MARK: Automatic ride (TT-243, D120)

    /// A Demo Automatic ride mode is set (TT-242): the switch reads on with no location, as the demo watch needs none.
    private var demoAutoRideOn: Bool { showsTesting && settings.demoAutoRide != .off }

    /// The reader and the store, where Automatic ride can work; nil in previews and most tests, and in fixture runs with no
    /// demo mode.
    private var autoRideReader: (location: any DirectionLocating, store: AutoRideStore)? {
        guard let direction, let autoRideStore, direction.permission != .unavailable || demoAutoRideOn else { return nil }
        return (direction, autoRideStore)
    }

    /// The Automatic ride switch. It reads on while location is allowed with Precise Location (or a Demo Automatic ride mode
    /// is set), unless the rider turned it off: only that "off" is stored (`AutoRideStore.isOff`). Setting it is the
    /// rider's tap (`tapAutoRide(_:)`).
    var autoRide: Bool {
        get {
            _ = directionReads
            guard let reader = autoRideReader else { return false }
            return reader.location.readsOn(reader.store, demo: demoAutoRideOn)
        }
        set { tapAutoRide(newValue) }
    }

    /// The rider's tap on Automatic ride. Off stores the "off" (an unanswered one-time strip counts as answered, as D116's
    /// does). On clears it, with two Not on it's note and count, and then: location never asked shows the When In Use
    /// prompt at once; refused, or Precise Location off, opens the app's page in the Settings app and the switch stays
    /// off. Returns the task that waits for the prompt's answer, nil when none was shown.
    @discardableResult
    func tapAutoRide(_ on: Bool) -> Task<Void, Never>? {
        guard let reader = autoRideReader else {
            autoRideSettled(from: false)
            return nil
        }
        let was = reader.location.readsOn(reader.store, demo: demoAutoRideOn)
        var prompt: Task<Void, Never>?
        if on {
            reader.store.turnOn()
            if !demoAutoRideOn {
                switch reader.location.permission {
                case .notAsked:
                    prompt = Task {
                        _ = await self.direction?.requestWhenInUse()
                        self.autoRideSettled(from: was)
                    }
                case .refused:
                    open(.iosLocation)
                case .allowed:
                    if !reader.location.isPrecise { open(.iosLocation) }
                case .unavailable:
                    break
                }
            }
        } else if was {
            reader.store.isOff = true
            if reader.store.stripDue { reader.store.stripAnswered = true }
        }
        if prompt == nil { autoRideSettled(from: was) }
        return prompt
    }

    /// A tap on Automatic ride is done: `setting_changed` only when it left the switch changed, and the strip and the
    /// wake-ups follow.
    private func autoRideSettled(from was: Bool) {
        directionReads += 1
        let isOn = autoRide
        if isOn != was { Analytics.track(.settingChanged("auto_ride", value: isOn ? "on" : "off", from: "intro")) }
        autoRideStrip?.refresh()
        autoRideWake?.resume()
    }

    /// When the app is closed shows while Automatic ride reads on, where the app has wake-ups (not in fixture runs).
    var showsAutoRideClosed: Bool { autoRideWake != nil && autoRide }

    /// When the app is closed: on only with Always allowed and the rider's own "on" (off by default); Always taken back
    /// reads off. Setting it is the rider's tap (`tapAutoRideClosed(_:)`).
    var autoRideClosed: Bool {
        get {
            _ = directionReads
            return autoRideWake?.isOn ?? false
        }
        set { tapAutoRideClosed(newValue) }
    }

    /// The rider's tap on When the app is closed. On keeps the rider's "on" at once, then with Always not allowed shows
    /// iOS's prompts (When In Use first where location was never asked, then Always) where iOS still can, and otherwise
    /// opens the app's page in the Settings app, the switch staying off. Off stops the wake-ups. Returns the task that
    /// waits for the prompts, nil when none was shown.
    @discardableResult
    func tapAutoRideClosed(_ on: Bool) -> Task<Void, Never>? {
        guard let wake = autoRideWake else { return nil }
        let was = wake.isOn
        var prompt: Task<Void, Never>?
        if on {
            if !wake.switchOn() {
                if wake.canAskAlways {
                    prompt = Task {
                        _ = await wake.turnOn()
                        self.autoRideClosedSettled(from: was)
                    }
                } else {
                    open(.iosLocation)
                }
            }
        } else if was {
            wake.turnOff()
        }
        if prompt == nil { autoRideClosedSettled(from: was) }
        return prompt
    }

    private func autoRideClosedSettled(from was: Bool) {
        directionReads += 1
        let isOn = autoRideClosed
        if isOn != was { Analytics.track(.settingChanged("auto_ride_closed", value: isOn ? "on" : "off", from: "intro")) }
    }

    // MARK: The Lock Screen card (TT-264, D136)

    /// Live Activities are allowed for the app in iOS Settings, as last read.
    private var liveActivitiesAllowed: Bool {
        _ = directionReads
        return liveActivitiesEnabled()
    }

    /// The rider's tap on the Lock Screen card's button. Off stores the "off": the app ends a card that runs at the tap
    /// (`RideLiveActivity`, through `RootView`) and the alert server hears it with the registration. On clears it, and while
    /// Live Activities are off for the app in iOS opens the app's page in iOS Settings, the card staying off.
    /// `setting_changed` only when the tap left it changed.
    func tapLockCard(_ on: Bool) {
        guard let lockCard else { return }
        let was = state(of: .lockCard) == .on
        if on {
            lockCard.isOff = false
            if !liveActivitiesAllowed { open(.iosLiveActivities) }
        } else {
            lockCard.isOff = true
        }
        directionReads += 1
        let isOn = state(of: .lockCard) == .on
        if isOn != was { Analytics.track(.settingChanged("live_activity", value: isOn ? "on" : "off", from: "intro")) }
    }

    // MARK: The features (TT-262, D134)

    /// A feel of the film or a page: the swipe's Tick, the open's Tap, a step moved by hand.
    func play(_ moment: HapticMoment) {
        haptics.play(moment)
    }

    /// The film's slides and the rows, in order.
    var features: [IntroFeature] { IntroFeature.allCases }

    /// A feature's row: On; "Needs your location" while iOS keeps it off (location refused or Precise Location off) and
    /// the rider did not turn it off; otherwise Off. Widgets: how many are placed.
    func state(of feature: IntroFeature) -> FeatureState {
        switch feature {
        case .nearestStation:
            if autoDirection { return .on }
            if locationBlock != nil, directionStore?.isOff == false { return .needsLocation }
            return .off
        case .autoRide:
            if autoRide { return .on }
            if locationBlock != nil, !demoAutoRideOn, autoRideStore?.isOff == false { return .needsLocation }
            return .off
        case .lockCard:
            // The rider's "off" first, as the location features' (a card iOS would allow still stays off); then iOS's.
            if lockCard?.isOff == true { return .off }
            return liveActivitiesAllowed ? .on : .offInIOS
        case .widgets:
            return .placed(placedCount)
        }
    }

    /// Reads how many widgets are placed (TT-263): each time Settings appears and the app comes back to the front, where a
    /// widget added or removed meanwhile shows.
    func refreshPlacedWidgets() async {
        guard let placedWidgets, let placed = await placedWidgets.widgets() else { return }
        placedCount = placed.count
    }

    /// Widgets' "Got it": Tap; the page closes itself.
    func gotIt() {
        haptics.play(.introGotIt)
    }

    /// The film rests on the first feature that is not set up (not on, or no widget placed), with "Not set up yet · See
    /// how"; with every one set up, on the first.
    var restingFeature: IntroFeature {
        features.first { !state(of: $0).isSetUp } ?? features[0]
    }

    /// The quiet line under a page's button, as a strings key: what iOS keeps the feature from, that two Not on it turned
    /// Ride starts by itself off (until it is turned on again, TT-243), else that the location stays on the phone; for the
    /// Lock Screen card, that Live Activities are off in iOS Settings, else that notifications still come (TT-264); for
    /// Widgets, that Edit Widget changes what one shows.
    func quietLine(for feature: IntroFeature) -> String {
        if feature == .widgets { return "intro.widgets.line" }
        if feature == .lockCard {
            return state(of: feature) == .offInIOS ? "intro.lock.needs_ios" : "intro.lock.notifications"
        }
        if state(of: feature) != .on, let block = locationBlock, !(feature == .autoRide && demoAutoRideOn) { return block }
        if feature == .autoRide, let autoRideStore, autoRideStore.isOff, autoRideStore.turnedOffAt != nil {
            return "settings.auto_ride.turned_off"
        }
        return "intro.location_stays"
    }

    /// A page's button, with the same rules and prompts as the switches it replaces (`tapAutoDirection(_:)`,
    /// `tapAutoRide(_:)`; the Lock Screen card's `tapLockCard(_:)`), and its feel: Rail joint when it turned on, Tap when it
    /// turned off, Warning when iOS kept it off (refused, or the tap could only open iOS Settings). Returns true in that last
    /// case, so the page shakes its line.
    @discardableResult
    func turn(_ feature: IntroFeature, on: Bool) async -> Bool {
        let was = state(of: feature) == .on
        switch feature {
        case .nearestStation: await tapAutoDirection(on)?.value
        case .autoRide: await tapAutoRide(on)?.value
        case .lockCard: tapLockCard(on)
        // Nothing to turn: Widgets' page has "Got it" (`gotIt()`).
        case .widgets: return false
        }
        let isOn = state(of: feature) == .on
        if on, !isOn {
            haptics.play(.featureRefused)
            return true
        }
        if isOn != was { haptics.play(isOn ? .featureOn : .featureOff) }
        return false
    }

    // MARK: Testing

    /// Mock time (TT-158, D51): Off pretends nothing; On starts from the app's current time.
    var isMockTimeOn: Bool {
        get { settings.mockTime != nil }
        set { settings.mockTime = newValue ? MockTimeSetting(start: clock.now, setAt: Date()) : nil }
    }

    /// The moment the app pretends it is, at the moment it was chosen; the picker's value. Toronto time, as Schedule reads it.
    var mockTimeStart: Date {
        get { settings.mockTime?.start ?? clock.now }
        set {
            // The picker can hand back the value it was given, or the same minute; neither is a choice.
            if let current = settings.mockTime?.start, Self.sameMinute(current, newValue) { return }
            settings.mockTime = MockTimeSetting(start: newValue, setAt: Date())
        }
    }

    private static func sameMinute(_ a: Date, _ b: Date) -> Bool {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = goTimeZone
        return calendar.isDate(a, equalTo: b, toGranularity: .minute)
    }

    /// A quick choice: the picker's date at the preset's time. Always a fresh choice, even for the minute already set, so
    /// "Midnight" can be tapped again to run the day change again.
    func chooseMockTime(_ preset: MockTimePreset) {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = goTimeZone
        let moment = calendar.date(bySettingHour: preset.hour, minute: preset.minute, second: 0, of: mockTimeStart)
        settings.mockTime = MockTimeSetting(start: moment ?? mockTimeStart, setAt: Date())
    }

    /// Settings › Testing › Demo place (TT-234, D116): the station Automatic direction reads the phone as at, by id; nil
    /// is Off. It is stored under `DemoPlace.key`, where `DemoPlaceLocation` reads it; a stored id that is neither of the
    /// route's two stations reads Off.
    var demoPlace: String? {
        get { DemoPlace.station(on: route(), stored: storedDemoPlace) }
        set {
            storedDemoPlace = newValue
            if let newValue {
                defaults.set(newValue, forKey: DemoPlace.key)
            } else {
                defaults.removeObject(forKey: DemoPlace.key)
            }
            // A demo place counts as location allowed, so the Automatic direction switch reads again.
            directionReads += 1
        }
    }

    /// The stations on the Demo place switch: the route's two, From first, by their short names; none without a route.
    var demoPlaceStations: [DemoPlaceStation] {
        guard let route = route() else { return [] }
        return [route.from, route.to].map { DemoPlaceStation(id: $0.id, name: StationNames.short($0.name)) }
    }

    /// Nearest station first's scenes on the rider's own stations (TT-265, D135): From as the closer one, by short names;
    /// Oakville and Union before a route is chosen.
    var introStations: IntroStations {
        guard let route = route() else { return .sample }
        return IntroStations(near: StationNames.short(route.from.name), far: StationNames.short(route.to.name))
    }

    /// Settings › Testing › First-turn intro (TT-265): the next turn by itself brings the sheet again, seen or not.
    func showFirstTurnIntroNext() {
        look?.showIntroNext()
    }

    /// Settings › Testing › Last look (TT-234, D116): how long the last look waited and what it did.
    var lastLookText: String {
        Self.lastLookText(look?.lastLook)
    }

    /// A look in words: the seconds it waited, with one decimal, and what it did, with the reason when it did nothing.
    /// Never a place.
    static func lastLookText(_ last: DirectionLook.LastLook?) -> String {
        guard let last else { return String(localized: "settings.last_look.none") }
        let seconds = String(format: "%.1f", last.waited)
        switch last.outcome {
        case .turn:
            return String(format: String(localized: "settings.last_look.turn"), seconds)
        case .ask:
            return String(format: String(localized: "settings.last_look.ask"), seconds)
        case .nothing(let reason):
            let key = "settings.last_look.reason." + reason.rawValue
            let why = String(localized: String.LocalizationValue(key))
            return String(format: String(localized: "settings.last_look.nothing"), seconds, why)
        }
    }

    /// Settings › Testing › Last check (TT-242, D120): how the automatic ride's last watch ended. The view passes the
    /// formatter it reads from the environment, so a Time format change shows at once.
    func lastCheckText(formatter: any TimeFormatting) -> String {
        Self.lastCheckText(autoRideCheck(), formatter: formatter)
    }

    /// A check in words: the outcome, with the whole seconds after the train left (0 when it had not left) and, when it
    /// could not tell, the reason; then, on a second line, when the hold reached the server. Never a place.
    static func lastCheckText(_ check: AutoRideCheck?, formatter: any TimeFormatting) -> String {
        guard let check else { return String(localized: "settings.last_check.none") }
        let seconds = String(check.secondsAfter ?? 0)
        var text: String
        switch check.outcome {
        case .started:
            text = String(format: String(localized: "settings.last_check.started"), seconds)
        case .notOnBoard:
            text = String(format: String(localized: "settings.last_check.not_on_board"), seconds)
        case .unsure:
            if let reason = check.reason {
                let why = String(localized: String.LocalizationValue("settings.last_check.reason." + reason.rawValue))
                text = String(format: String(localized: "settings.last_check.unsure"), seconds, why)
            } else {
                // Ended with no verdict (a relaunch past its deadline, or a train that never read as left).
                text = String(format: String(localized: "settings.last_check.unsure_plain"), seconds)
            }
        case .answered:
            text = String(localized: "settings.last_check.answered")
        case .stopped:
            text = String(localized: "settings.last_check.stopped")
        case .notArmed:
            text = String(localized: "settings.last_check.not_armed")
        case .wrongTrain:
            text = String(format: String(localized: "settings.last_check.wrong_train"), seconds)
        }
        if let hold = check.holdReachedAt {
            text += "\n" + String(format: String(localized: "settings.last_check.hold"), formatter.time(hold))
        }
        return text
    }

    /// Settings › Testing › Last wrong train check (TT-251, D127): how the last check ended.
    var lastWrongText: String {
        Self.lastWrongText(wrongTrainCheck())
    }

    /// A wrong train check in words: what it decided, after how many whole seconds from the first moving fix, and why.
    /// Never a place.
    static func lastWrongText(_ result: WrongTrainCheckResult?) -> String {
        guard let result else { return String(localized: "settings.last_wrong.none") }
        let seconds = String(result.seconds ?? 0)
        let text: String
        switch result.outcome {
        case .warned:
            let why = String(localized: String.LocalizationValue("settings.last_wrong.reason." + (result.reason ?? .skipsStop).rawValue))
            text = String(format: String(localized: "settings.last_wrong.warned"), seconds, why)
        case .withTrain:
            text = String(format: String(localized: "settings.last_wrong.with_train"), seconds)
        case .noMatch, .stayed:
            let key = result.outcome == .noMatch ? "settings.last_wrong.no_match" : "settings.last_wrong.stayed"
            let why = String(localized: String.LocalizationValue("settings.last_wrong.why." + (result.why ?? .limit).rawValue))
            text = String(format: String(localized: String.LocalizationValue(key)), why)
        }
        let source = String(localized: String.LocalizationValue("settings.last_wrong.source." + result.source.rawValue))
        return text + "\n" + source
    }

    /// Settings › Testing › Last open (TT-293, D156): what the last open of Schedule did. Nil until one has been measured,
    /// so the row shows only once there is something to read.
    var lastOpenText: String? {
        let meter = openMeter()
        return Self.lastOpenText(meter?.last, scrollGap: meter?.lastScrollGap)
    }

    /// An open in words: its scrolls and how many glided, whether the route turned, then the longest gap between two frames
    /// during the arrival and during the last scroll by hand, in whole milliseconds. Never a place.
    static func lastOpenText(_ last: ScheduleOpenMeter.Record?, scrollGap: TimeInterval?) -> String? {
        guard last != nil || scrollGap != nil else { return nil }
        func ms(_ gap: TimeInterval?) -> String {
            guard let gap else { return String(localized: "settings.last_open.unread") }
            return String(format: String(localized: "settings.last_open.ms"), Int((gap * 1000).rounded()))
        }
        var lines: [String] = []
        if let last {
            let turned = String(localized: String.LocalizationValue(last.turned ? "settings.last_open.turned" : "settings.last_open.stayed"))
            lines.append(String(format: String(localized: "settings.last_open.moves"), last.scrolls, last.animated) + " · " + turned)
        }
        lines.append(String(format: String(localized: "settings.last_open.gaps"), ms(last?.longestGap), ms(scrollGap)))
        return lines.joined(separator: "\n")
    }

    /// Anything on the Testing page is switched on: the row turns amber and Reset appears. A Demo Automatic ride mode
    /// counts outside Depart too (a launch argument, or a choice an older build left), as it still makes Ride starts by
    /// itself read on (TT-270).
    var isTestingActive: Bool {
        demoTrains != .off || mockLive != .off || demoPlace != nil || isMockTimeOn || isDemoWeatherOn || demoAutoRideOn
    }

    /// The Testing row's value: "Off", or what is on, "Delays · Mock time".
    var testingValue: String {
        var parts: [String] = []
        switch demoTrains {
        case .off: break
        case .delays: parts.append(String(localized: "settings.demo_trains.delays"))
        case .offline: parts.append(String(localized: "settings.demo_trains.offline"))
        case .awaitingPlatform: parts.append(String(localized: "settings.demo_trains.platform"))
        case .ride: parts.append(String(localized: "settings.demo_trains.ride"))
        case .departure: parts.append(String(localized: "settings.demo_trains.departure"))
        }
        // Automatic ride is named wherever it is set: outside Depart it plays no demo but still makes Ride starts by itself
        // read on (TT-270).
        if demoAutoRideOn { parts.append(String(localized: "settings.demo_auto_ride")) }
        // Wrong train counts only under Ride: with another mode its stored choice plays nothing.
        if showsDemoWrongTrain, demoWrongTrain { parts.append(String(localized: "settings.demo_wrong_train")) }
        if showsDemoWrongTrain, demoLate { parts.append(String(localized: "settings.demo_late")) }
        if let live = mockLive.labelKey {
            let word = String(localized: String.LocalizationValue(live))
            parts.append(String(format: String(localized: "settings.live_data.value"), word))
        }
        if demoPlace != nil { parts.append(String(localized: "settings.demo_place")) }
        if isMockTimeOn { parts.append(String(localized: "settings.mock_time")) }
        if isDemoWeatherOn { parts.append(String(localized: "settings.demo_weather")) }
        return parts.isEmpty ? String(localized: "settings.testing.off") : parts.joined(separator: " · ")
    }

    /// "Reset": Demo trains (with Express and Automatic ride), Live data and Demo place off and the real time.
    func resetTesting() {
        demoTrains = .off
        demoExpress = false
        demoWrongTrain = false
        demoLate = false
        demoAutoRide = .off
        mockLive = .off
        if storedDemoPlace != nil { demoPlace = nil }
        settings.mockTime = nil
        isDemoWeatherOn = false
    }

    // MARK: The foot

    /// "1.0 (169)" beside the name.
    var versionValue: String {
        String(format: String(localized: "settings.version_value"), appInfo.version, appInfo.build)
    }
}

extension DemoTrains {
    /// Delays, Offline and Platform make their own live status; the others leave it to the feed or to Live data (TT-195).
    var makesLiveStatus: Bool {
        switch self {
        case .delays, .offline, .awaitingPlatform: true
        case .off, .ride, .departure: false
        }
    }
}

extension MockLive {
    /// The word on the switch, nil for Off.
    var labelKey: String? {
        switch self {
        case .off: nil
        case .onTime: "settings.live_data.on_time"
        case .mixed: "settings.live_data.mixed"
        case .changing: "settings.live_data.changing"
        case .stale: "settings.live_data.stale"
        case .boarding: "settings.live_data.boarding"
        }
    }
}
