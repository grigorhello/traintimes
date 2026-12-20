import XCTest

/// Share my train (TT-291, D160): the share button shows on Trip details for a train that has not left, and not on a
/// cancelled train, one that has left or a past day's. The demo ride's button is checked in `OnBoardTests`, the shared
/// link in `DeepLinkTests`.
final class ShareButtonTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// Thu 7:21 AM on the cancelled fixture: the 7:32 AM is cancelled, the 7:58 AM runs.
    @MainActor
    func testNoShareOnACancelledTrain() {
        let app = XCUIApplication.onFixtures()
        app.launchEnvironment["TT_FIXTURES"] = "cancelled"
        app.launchArguments += LaunchArguments.fixtureRoute
        app.launch()

        open(app, "LW-0732-20261105")
        XCTAssertFalse(app.buttons["trip.share"].exists, "a cancelled train")
        close(app)
        open(app, "LW-0758-20261105")
        XCTAssertTrue(app.buttons["trip.share"].waitForExistence(timeout: 15))
    }

    /// Fri 7:34 AM (Mock time): today's 7:32 AM has left, the 7:58 AM has not, and yesterday's trains are a past day's.
    @MainActor
    func testNoShareOnATrainThatLeftOrAPastDaysTrain() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute + ["-settings.mockTime", "1793968440", "-settings.mockTimeSetAt", "0"]
        app.launch()

        open(app, "LW-0732-20261105")
        XCTAssertFalse(app.buttons["trip.share"].exists, "a train that has left")
        close(app)
        open(app, "LW-0758-20261105")
        XCTAssertTrue(app.buttons["trip.share"].waitForExistence(timeout: 15))
        close(app)

        app.buttons["schedule.day.-1"].tap()
        open(app, "LW-0758-20261105")
        XCTAssertFalse(app.buttons["trip.share"].exists, "a past day's train")
    }

    /// Opens the train's Trip details from its Schedule card and waits for its top card, so the button has been decided.
    @MainActor
    private func open(_ app: XCUIApplication, _ tripId: String) {
        let card = app.descendants(matching: .any).matching(identifier: "schedule.card.\(tripId)").firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 20))
        card.tap()
        let hero = app.descendants(matching: .any).matching(identifier: "trip.departure").firstMatch
        XCTAssertTrue(hero.waitForExistence(timeout: 15))
    }

    @MainActor
    private func close(_ app: XCUIApplication) {
        app.buttons["trip.close"].tap()
        let sheet = app.descendants(matching: .any).matching(identifier: "sheet.tripDetails").firstMatch
        XCTAssertTrue(sheet.waitForNonExistence(timeout: 15))
    }
}
