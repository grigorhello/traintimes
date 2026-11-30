import XCTest
@testable import TrainTimes

@MainActor
final class AppSettingsTests: XCTestCase {
    /// 5:05 PM in Toronto on 2026-11-05 (EST).
    private var evening: Date { ISO8601DateFormatter().date(from: "2026-11-05T22:05:00Z")! }

    func testDefaultsAreOff() {
        let settings = AppSettings(defaults: .ephemeral())
        XCTAssertEqual(settings.demoTrains, .off)
        XCTAssertNil(settings.mockTime, "Real time unless Mock time is on (TT-158)")
    }

    func testMockTimeIsStoredOnDevice() {
        let defaults = UserDefaults.ephemeral()
        let setting = MockTimeSetting(start: evening, setAt: Date(timeIntervalSince1970: 1_000_000_000))
        AppSettings(defaults: defaults).mockTime = setting
        XCTAssertEqual(AppSettings(defaults: defaults).mockTime, setting)
        let settings = AppSettings(defaults: defaults)
        settings.mockTime = nil
        XCTAssertNil(AppSettings(defaults: defaults).mockTime)
    }

    func testChoicesAreStoredOnDevice() {
        let defaults = UserDefaults.ephemeral()
        let settings = AppSettings(defaults: defaults)
        settings.demoTrains = .delays

        let reopened = AppSettings(defaults: defaults)
        XCTAssertEqual(reopened.demoTrains, .delays)
    }

    func testUnknownStoredValuesFallBackToDefaults() {
        let defaults = UserDefaults.ephemeral()
        defaults.set("everything", forKey: DemoTrains.key)
        let settings = AppSettings(defaults: defaults)
        XCTAssertEqual(settings.demoTrains, .off)
    }

    /// Time format went with TT-262 (D134): times follow the iPhone's 12 or 24-hour setting, and a stored choice is dropped.
    func testTimesFollowTheIPhoneAndAStoredChoiceIsDropped() {
        let defaults = UserDefaults.ephemeral()
        defaults.set("twentyFourHour", forKey: AppSettings.retiredTimeFormatKey)
        let settings = AppSettings(defaults: defaults)
        XCTAssertNil(defaults.string(forKey: AppSettings.retiredTimeFormatKey))
        XCTAssertEqual(settings.timeFormatter.time(evening), TimeFormatter(format: .device).time(evening))
    }
}
