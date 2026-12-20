import XCTest

/// My trains on Trip details (TT-274, D142): Add saves the train for its day and opens the My train sheet; a day circle
/// makes it repeat; Done closes the sheet and the button says "In My trains"; Remove from My trains closes the sheets and
/// Schedule (or the My trains tab, when the sheet came from there) says "Removed from My trains" with Undo. With
/// notifications off Add saves nothing and the capsule in the sheet says so.
final class TripMyTrainsTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// The 7:58 AM express, 37 min out: the wide button.
    @MainActor
    func testAddOpensTheSheetADaySavesAndRemoveOffersUndo() {
        let app = XCUIApplication.onFixtures()
        app.launchEnvironment["TT_NOTIFICATIONS"] = "allowed"
        app.launchEnvironment["TT_TOAST_SECONDS"] = "60"
        app.launchArguments += LaunchArguments.fixtureRoute + LaunchArguments.noAlerts
        app.launch()
        openTrip(app, "LW-0758-20261105")

        let button = app.buttons["trip.myTrains"]
        XCTAssertTrue(button.waitForExistence(timeout: 15))
        XCTAssertEqual(button.value as? String, "add")
        XCTAssertEqual(button.label, "Add to My trains")
        button.tap()
        XCTAssertTrue(myTrain(app).waitForExistence(timeout: 15), "the My train sheet opens after Add")
        XCTAssertTrue(app.buttons["trip.myTrain.day.4"].isSelected, "saved for its own day, a Thursday")

        let monday = app.buttons["trip.myTrain.day.1"]
        XCTAssertFalse(monday.isSelected)
        monday.tap()
        XCTAssertTrue(wait(for: monday, selected: true))
        app.buttons["trip.myTrain.done"].tap()
        XCTAssertTrue(myTrain(app).waitForNonExistence(timeout: 15), "Done closes the sheet")
        XCTAssertTrue(wait(for: button, value: "saved"))
        XCTAssertEqual(button.label, "In My trains")

        button.tap()
        XCTAssertTrue(myTrain(app).waitForExistence(timeout: 15), "In My trains opens the sheet")
        XCTAssertTrue(app.buttons["trip.myTrain.day.1"].isSelected, "the days stayed")
        app.buttons["trip.myTrain.remove"].tap()
        XCTAssertTrue(sheet(app).waitForNonExistence(timeout: 15), "Remove closes the sheets")
        XCTAssertTrue(app.staticTexts["Removed from My trains"].waitForExistence(timeout: 15))
        let bell = app.buttons["schedule.bell.LW-0758-20261105"]
        XCTAssertTrue(wait(for: bell, label: "Alert for 7:58 AM train"))
        undo(app).tap()
        XCTAssertTrue(wait(for: bell, label: "Alert on for 7:58 AM train"), "Undo brings it back")
    }

    /// Opened from the My trains tab, the green bell opens the sheet, and Remove closes it and the tab offers Undo.
    @MainActor
    func testRemoveFromTheMyTrainsTab() {
        let app = XCUIApplication.onFixtures()
        app.launchEnvironment["TT_NOTIFICATIONS"] = "allowed"
        app.launchEnvironment["TT_TOAST_SECONDS"] = "60"
        app.launchArguments += LaunchArguments.fixtureRoute + LaunchArguments.noAlerts
        app.launch()

        let bell = app.buttons["schedule.bell.LW-0732-20261105"]
        XCTAssertTrue(bell.waitForExistence(timeout: 20))
        bell.tap()
        XCTAssertTrue(wait(for: bell, label: "Alert on for 7:32 AM train"))
        app.tabBars.buttons[MyTrainsCopy.tab].tap()
        let alerts = app.descendants(matching: .any).matching(identifier: "alerts.root").firstMatch
        let item = alerts.descendants(matching: .any).matching(identifier: "alerts.rule.LW-0732-20261105").firstMatch
        XCTAssertTrue(item.waitForExistence(timeout: 15))
        item.buttons["alerts.card.LW-0732-20261105"].tap()
        XCTAssertTrue(sheet(app).waitForExistence(timeout: 15))

        let saved = app.buttons["trip.myTrains"]
        XCTAssertTrue(wait(for: saved, value: "saved"), "the green bell beside I’m on board")
        saved.tap()
        XCTAssertTrue(myTrain(app).waitForExistence(timeout: 15))
        app.buttons["trip.myTrain.remove"].tap()
        XCTAssertTrue(sheet(app).waitForNonExistence(timeout: 15), "the sheets close")
        XCTAssertTrue(app.staticTexts["Removed from My trains"].waitForExistence(timeout: 15))
        XCTAssertTrue(item.waitForNonExistence(timeout: 15), "the tab's card shuts")
        undo(app).tap()
        XCTAssertTrue(item.waitForExistence(timeout: 15), "Undo brings it back")
    }

    /// With notifications off, Add saves nothing, the My train sheet stays closed and the notifications-off sheet says
    /// "Notifications are off" with Turn on in iOS Settings; Not now closes it (TT-294, D157).
    @MainActor
    func testNotificationsOffShowsTheNotificationsSheet() {
        let app = XCUIApplication.onFixtures()
        app.launchEnvironment["TT_NOTIFICATIONS"] = "off"
        app.launchArguments += LaunchArguments.fixtureRoute + LaunchArguments.noAlerts
        app.launch()
        openTrip(app, "LW-0758-20261105")

        let button = app.buttons["trip.myTrains"]
        XCTAssertTrue(button.waitForExistence(timeout: 15))
        button.tap()
        let later = app.buttons["notifications.sheet.later"]
        XCTAssertTrue(later.waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["Notifications are off"].exists)
        XCTAssertEqual(app.buttons["notifications.sheet.turnOn"].label, "Turn on in iOS Settings")
        XCTAssertFalse(myTrain(app).exists)
        later.tap()
        XCTAssertTrue(later.waitForNonExistence(timeout: 15))
        XCTAssertEqual(button.value as? String, "add", "nothing saved")
        XCTAssertFalse(myTrain(app).exists)
    }

    /// A train's Trip details from its Schedule card.
    @MainActor
    private func openTrip(_ app: XCUIApplication, _ tripId: String) {
        let card = app.descendants(matching: .any).matching(identifier: "schedule.card.\(tripId)").firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 20))
        card.tap()
        XCTAssertTrue(sheet(app).waitForExistence(timeout: 15))
    }

    /// The capsule's Undo: Schedule's capsule stays in the tab view's tree under the My trains tab, so the action is told by
    /// its word.
    @MainActor
    private func undo(_ app: XCUIApplication) -> XCUIElement {
        app.buttons.matching(identifier: "alert.capsule.action").matching(NSPredicate(format: "label == 'Undo'")).firstMatch
    }

    @MainActor
    private func sheet(_ app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: "sheet.tripDetails").firstMatch
    }

    @MainActor
    private func myTrain(_ app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: "trip.myTrain.sheet").firstMatch
    }

    private func wait(for element: XCUIElement, label: String) -> Bool {
        wait(for: element, NSPredicate(format: "label == %@", label))
    }

    private func wait(for element: XCUIElement, value: String) -> Bool {
        wait(for: element, NSPredicate(format: "value == %@", value))
    }

    private func wait(for element: XCUIElement, selected: Bool) -> Bool {
        wait(for: element, NSPredicate(format: "isSelected == %@", NSNumber(value: selected)))
    }

    private func wait(for element: XCUIElement, _ predicate: NSPredicate) -> Bool {
        XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: predicate, object: element)], timeout: 15) == .completed
    }
}
