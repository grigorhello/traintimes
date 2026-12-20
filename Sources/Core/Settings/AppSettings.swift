import Foundation
import Observation

/// The Testing switches and the maps app Directions opens (TT-276), stored on device (TT-105). One instance, owned by the
/// root view, which puts `timeFormatter` in the environment. Times follow the iPhone's 12 or 24-hour setting: the Time
/// format choice went with TT-262 (D134). The app follows the iOS appearance (D84).
@Observable @MainActor
final class AppSettings {
    /// Where Time format was stored until TT-262; a stored 12h or 24h choice is dropped at launch.
    static let retiredTimeFormatKey = "settings.timeFormat"

    /// Settings › Testing › Demo trains (D49), shown in TestFlight and Debug builds only.
    var demoTrains: DemoTrains {
        didSet { defaults.set(demoTrains.rawValue, forKey: DemoTrains.key) }
    }

    /// Settings › Testing › Express (TT-232): the demo ride is an express (`DemoRide.playsExpress` reads the same key).
    var demoExpress: Bool {
        didSet { defaults.set(demoExpress, forKey: DemoRide.expressKey) }
    }

    /// Settings › Testing › Automatic ride (TT-242, D120): the demo watch under Depart.
    var demoAutoRide: DemoAutoRide {
        didSet { defaults.set(demoAutoRide.rawValue, forKey: DemoAutoRide.key) }
    }

    /// Settings › Testing › Live data (TT-195), shown in TestFlight and Debug builds only.
    var mockLive: MockLive {
        didSet { defaults.set(mockLive.rawValue, forKey: MockLive.key) }
    }

    /// Settings › Testing › Mock time (TT-158, D51), shown in TestFlight and Debug builds only; nil is the real time.
    var mockTime: MockTimeSetting? {
        // Written only when it differs from what is stored, so reading it at launch (a launch argument, the stored value)
        // never writes it back: a UI test's Mock time must not stay on the simulator for the next test.
        didSet {
            guard mockTime != MockTime.read(from: defaults) else { return }
            MockTime.write(mockTime, to: defaults)
        }
    }

    /// Settings › Testing › Demo weather (TT-226): fixture weather on the weather tile; TestFlight and Debug builds only.
    var demoWeather: Bool {
        didSet { demoWeather ? defaults.set("on", forKey: DemoWeather.key) : defaults.removeObject(forKey: DemoWeather.key) }
    }

    /// Settings › Testing › Demo trains › Ride › Wrong train (TT-250, D127): the demo ride plays the wrong train warning.
    /// Stored in Demo weather's string form, so `-settings.demoWrongTrain on` works as a launch argument.
    var demoWrongTrain: Bool {
        didSet { demoWrongTrain ? defaults.set("on", forKey: Self.demoWrongTrainKey) : defaults.removeObject(forKey: Self.demoWrongTrainKey) }
    }

    static let demoWrongTrainKey = "settings.demoWrongTrain"

    /// Settings › Testing › Demo trains › Ride › Arrives late (TT-289, D155): the demo ride reaches Clarkson 18 min late, so
    /// the money back strip shows at the next arrival. `DemoRide.playsLate` reads the same key, in the same "on" form.
    var demoLate: Bool {
        didSet { demoLate ? defaults.set("on", forKey: DemoRide.lateKey) : defaults.removeObject(forKey: DemoRide.lateKey) }
    }

    /// The maps app Directions opens (TT-276, D144), chosen in the dialog or on Settings › Maps app; nil until chosen.
    var mapsApp: MapsApp? {
        didSet { defaults.set(mapsApp?.rawValue, forKey: MapsApp.key) }
    }

    /// The one formatter (D17), following the iPhone's 12 or 24-hour setting.
    var timeFormatter: TimeFormatter { TimeFormatter(format: .device) }

    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        defaults.removeObject(forKey: Self.retiredTimeFormatKey)
        demoTrains = defaults.string(forKey: DemoTrains.key).flatMap(DemoTrains.init(rawValue:)) ?? .off
        demoExpress = defaults.bool(forKey: DemoRide.expressKey)
        demoAutoRide = defaults.string(forKey: DemoAutoRide.key).flatMap(DemoAutoRide.init(rawValue:)) ?? .off
        mockLive = defaults.string(forKey: MockLive.key).flatMap(MockLive.init(rawValue:)) ?? .off
        mockTime = MockTime.read(from: defaults)
        demoWeather = defaults.string(forKey: DemoWeather.key) == "on"
        demoWrongTrain = defaults.string(forKey: Self.demoWrongTrainKey) == "on"
        demoLate = defaults.string(forKey: DemoRide.lateKey) == "on"
        mapsApp = defaults.string(forKey: MapsApp.key).flatMap(MapsApp.init(rawValue:))
    }
}
