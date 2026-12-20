import XCTest

/// Tapping a notification opens Trip details for its trip and service date, even from a closed app; a past service date
/// opens the Alerts tab (TT-144). The app launches with the alert server's payload as a stand-in for the tap that
/// launched it, on the fixture clock, Thu Nov 5.
final class DeepLinkTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// From a cold start with no saved route, as after the route was changed: the trip opens on the alert's route.
    @MainActor
    func testNotificationOpensTheTripFromAColdStart() {
        let app = XCUIApplication.onFixtures(notification: Self.payload(serviceDate: "20261105"))
        app.launchArguments += LaunchArguments.freshInstall
        app.launch()

        let sheet = app.descendants(matching: .any).matching(identifier: "sheet.tripDetails").firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: 10))
        // The line names the sheet; the train's name is the sheet's label; the train has not left, so the hero card shows (TT-207).
        XCTAssertTrue(app.staticTexts["trip.title"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.staticTexts["trip.title"].label, "Lakeshore West")
        XCTAssertEqual(sheet.label, "7:58 AM train")
        XCTAssertTrue(app.descendants(matching: .any).matching(identifier: "trip.departure").firstMatch.exists)
        XCTAssertTrue(app.descendants(matching: .any).matching(identifier: "trip.stop.UN").firstMatch.waitForExistence(timeout: 5))

        // Closing the sheet shows the next trains on that route.
        app.buttons["trip.close"].tap()
        XCTAssertTrue(sheet.waitForNonExistence(timeout: 5))
        XCTAssertTrue(app.buttons["schedule.from"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.descendants(matching: .any).matching(identifier: "schedule.card.LW-0758-20261105").firstMatch.exists)
    }

    @MainActor
    func testPastServiceDateOpensAlerts() {
        let app = XCUIApplication.onFixtures(notification: Self.payload(serviceDate: "20261104"))
        app.launchArguments += LaunchArguments.fixtureRoute
        app.launch()

        XCTAssertTrue(app.descendants(matching: .any).matching(identifier: "alerts.root").firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.tabBars.buttons[MyTrainsCopy.tab].isSelected)
        XCTAssertFalse(app.descendants(matching: .any).matching(identifier: "sheet.tripDetails").firstMatch.exists)
    }

    /// A widget's train (TT-182, D107) opens its Trip details from a closed app.
    @MainActor
    func testWidgetTripLinkOpensTheTripFromAColdStart() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute
        app.terminate()
        app.open(URL(string: "traintimes://trip?tripId=LW-0758-20261105&serviceDate=20261105&originId=OA&destinationId=UN&source=widget")!)
        Self.allowOpeningTheLink()

        let sheet = app.descendants(matching: .any).matching(identifier: "sheet.tripDetails").firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["trip.title"].waitForExistence(timeout: 15))
        XCTAssertEqual(sheet.label, "7:58 AM train")
    }

    /// A widget's header (TT-182, D107) opens Schedule on its route while the app runs.
    @MainActor
    func testWidgetRouteLinkOpensScheduleOnThatRoute() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute
        app.launch()
        let from = app.buttons["schedule.from"]
        XCTAssertTrue(from.waitForExistence(timeout: 15))
        XCTAssertTrue((from.value as? String)?.hasPrefix("Oakville") == true)

        app.open(URL(string: "traintimes://route?originId=UN&destinationId=OA")!)
        Self.allowOpeningTheLink()
        // The fixture stations' names: "Union Station GO", "Oakville GO".
        let union = NSPredicate(format: "value BEGINSWITH %@", "Union")
        XCTAssertEqual(XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: union, object: from)], timeout: 15), .completed)
        XCTAssertTrue((app.buttons["schedule.to"].value as? String)?.hasPrefix("Oakville") == true)
    }

    /// A shared train's traintimes.ca link (TT-291, D160), as a tap in Messages opens the app for a friend who has it: the
    /// train's Trip details on the sharer's stations, with its own share button. The link comes in the launch environment
    /// (`TT_LINK`), since the simulator cannot vouch for traintimes.ca's association file.
    @MainActor
    func testSharedTrainLinkOpensTheTrainFromAColdStart() {
        let app = XCUIApplication.onFixtures()
        app.launchEnvironment["TT_LINK"] = "https://traintimes.ca/ride/?t=LW-0758-20261105&d=20261105&f=OA&to=UN"
        app.launchArguments += LaunchArguments.fixtureRoute
        app.launch()

        let sheet = app.descendants(matching: .any).matching(identifier: "sheet.tripDetails").firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["trip.title"].waitForExistence(timeout: 15))
        XCTAssertEqual(sheet.label, "7:58 AM train")
        XCTAssertTrue(app.buttons["trip.share"].waitForExistence(timeout: 15))
    }

    /// iOS may ask first whether to open the link in the app.
    @MainActor
    private static func allowOpeningTheLink() {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        if springboard.buttons["Open"].waitForExistence(timeout: 3) { springboard.buttons["Open"].tap() }
    }

    /// What `server/src/monitor.ts` puts beside `aps` for the 7:58 AM train, Oakville to Union.
    private static func payload(serviceDate: String) -> String {
        #"{"tripId":"LW-0758-20261105","serviceDate":"\#(serviceDate)","originId":"OA","destinationId":"UN"}"#
    }
}

extension XCUIApplication {
    /// The app on the fixtures, launched as if by a tap on a notification with this payload (JSON).
    static func onFixtures(notification payload: String) -> XCUIApplication {
        let app = onFixtures()
        app.launchEnvironment["TT_NOTIFICATION"] = payload
        return app
    }
}
