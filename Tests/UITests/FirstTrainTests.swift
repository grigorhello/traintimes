import XCTest

/// The first train strip (TT-288, D157): after the welcome, Schedule's first cards bring "Got a usual train?"; Show me opens
/// the sheet, Pick my train closes it, and the first bell tap saves the train and takes the strip away for good. Fixture runs
/// meet the strip only with `TT_FIRST_TRAIN` (in memory), so no other test sees it.
final class FirstTrainTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testShowMeThenTheFirstBellTapAnswersTheStrip() {
        let app = XCUIApplication.onFixtures()
        app.launchEnvironment["TT_FIRST_TRAIN"] = "1"
        app.launchEnvironment["TT_NOTIFICATIONS"] = "allowed"
        app.launchArguments += LaunchArguments.freshInstall + LaunchArguments.noAlerts
        app.launch()

        let choose = app.buttons["welcome.choose"]
        require(choose, "welcome.choose", in: app)
        choose.tap()
        require(app.buttons["welcome.line.LW"], "welcome.line.LW", in: app)
        app.buttons["welcome.line.LW"].tap()
        require(app.buttons["welcome.station.OA"], "welcome.station.OA", in: app)
        app.buttons["welcome.station.OA"].tap()

        let strip = app.descendants(matching: .any).matching(identifier: "firstTrain.strip").firstMatch
        XCTAssertTrue(strip.waitForExistence(timeout: 20), "The strip comes with the first trains")
        app.buttons["firstTrain.strip.ok"].tap()

        let pick = app.buttons["firstTrain.pick"]
        XCTAssertTrue(pick.waitForExistence(timeout: 15))
        pick.tap()
        XCTAssertTrue(pick.waitForNonExistence(timeout: 15))
        XCTAssertTrue(strip.exists, "Show me does not answer the strip")

        let bell = app.buttons["schedule.bell.LW-0732-20261105"]
        XCTAssertTrue(bell.waitForExistence(timeout: 15))
        bell.tap()
        XCTAssertTrue(strip.waitForNonExistence(timeout: 15), "The first saved train takes the strip away")
    }

    @MainActor
    func testNotNowClosesTheStrip() {
        let app = XCUIApplication.onFixtures()
        app.launchEnvironment["TT_FIRST_TRAIN"] = "1"
        app.launchArguments += LaunchArguments.fixtureRoute + LaunchArguments.noAlerts
        app.launch()

        let strip = app.descendants(matching: .any).matching(identifier: "firstTrain.strip").firstMatch
        XCTAssertTrue(strip.waitForExistence(timeout: 20))
        app.buttons["firstTrain.strip.off"].tap()
        XCTAssertTrue(strip.waitForNonExistence(timeout: 15))
    }

    /// Waits for `element` (15 s for slow runners); on a miss fails with what is on screen.
    @MainActor
    private func require(
        _ element: XCUIElement, _ what: String, in app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line
    ) {
        guard !element.waitForExistence(timeout: 15) else { return }
        XCTFail("\(what) is missing. On screen:\n\(app.debugDescription.prefix(7000))", file: file, line: line)
    }
}
