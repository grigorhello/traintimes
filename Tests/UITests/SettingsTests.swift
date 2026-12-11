import XCTest

final class SettingsTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// Settings since TT-262 (D134): no Time format, About or Email us; a feature's row opens its page, whose button turns
    /// it off and on again, and back on Settings the row says so. Ride starts by itself reads on through the Demo Automatic
    /// ride mode (fixture runs have no location reader); Nearest station first reads off there; the Lock Screen card turns
    /// off and on again (TT-264). Widgets' row reads "None yet" and its page closes with "Got it" (TT-263). The foot's links
    /// and Testing › Haptics (TT-214) are still reached.
    @MainActor
    func testOpenAFeatureTurnItOffAndOnAndComeBack() {
        let app = XCUIApplication.onFixtures()
        // Not asked yet, whatever an earlier test answered in the iOS dialog (TT-142).
        app.launchEnvironment["TT_NOTIFICATIONS"] = "notAsked"
        // Not `noAutoRideOff`: it reads the stored "off" as cleared for the whole run, so Turn off could never stick. The
        // test ends with the feature on again, which removes the "off".
        app.launchArguments += LaunchArguments.noAlerts + LaunchArguments.demoAutoRide("boards") + LaunchArguments.noAutoRideStrip
            + LaunchArguments.noAutoRideNotOnIt
        app.launch()

        app.tabBars.buttons["Settings"].tap()
        XCTAssertTrue(app.staticTexts["settings.title"].waitForExistence(timeout: 15))
        XCTAssertFalse(app.buttons["settings.timeFormat.device"].exists)
        XCTAssertFalse(app.buttons["settings.about"].exists)
        XCTAssertFalse(app.buttons["settings.emailUs"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["settings.film"].exists)

        let nearest = app.buttons["settings.feature.nearest_station"]
        XCTAssertTrue(nearest.waitForExistence(timeout: 15))
        XCTAssertTrue(nearest.label.contains("Off"), "no location reader in a fixture run")

        let ride = app.buttons["settings.feature.auto_ride"]
        XCTAssertTrue(ride.label.hasSuffix("On") || ride.label.hasSuffix("Off"), ride.label)
        ride.tap()
        let button = app.buttons["intro.button"]
        XCTAssertTrue(button.waitForExistence(timeout: 15))
        XCTAssertTrue(app.descendants(matching: .any)["intro.auto_ride"].exists)
        // On through the demo mode, unless a run that stopped half way left the rider's "off": then turn it on first.
        if button.label == "Turn on" {
            button.tap()
        }
        XCTAssertTrue(wait(for: button, label: "Turn off"))
        button.tap()
        XCTAssertTrue(wait(for: button, label: "Turn on"))
        button.tap()
        XCTAssertTrue(wait(for: button, label: "Turn off"))
        // The tab bar stays on a pushed page.
        XCTAssertTrue(app.tabBars.buttons["Settings"].exists)
        app.buttons["settings.back"].tap()
        XCTAssertTrue(ride.waitForExistence(timeout: 15))
        XCTAssertTrue(ride.label.hasSuffix("On"), ride.label)

        // The Lock Screen card (TT-264, D136): on by default, Turn off and on again on its page, and the row follows. A
        // fixture run keeps the switch in memory, so nothing stays on the simulator.
        let lockCard = app.buttons["settings.feature.lock_card"]
        XCTAssertTrue(wait(for: lockCard, labelEndingWith: "On"), lockCard.label)
        lockCard.tap()
        XCTAssertTrue(app.descendants(matching: .any)["intro.lock_card"].waitForExistence(timeout: 15))
        XCTAssertTrue(wait(for: button, label: "Turn off"))
        button.tap()
        XCTAssertTrue(wait(for: button, label: "Turn on"))
        app.buttons["settings.back"].tap()
        XCTAssertTrue(lockCard.waitForExistence(timeout: 15))
        XCTAssertTrue(wait(for: lockCard, labelEndingWith: "Off"), lockCard.label)
        lockCard.tap()
        XCTAssertTrue(wait(for: button, label: "Turn on"))
        button.tap()
        XCTAssertTrue(wait(for: button, label: "Turn off"))
        app.buttons["settings.back"].tap()
        XCTAssertTrue(lockCard.waitForExistence(timeout: 15))
        XCTAssertTrue(wait(for: lockCard, labelEndingWith: "On"), lockCard.label)

        // Widgets (TT-263): the row says how many are placed (none in a fixture run), its page closes with "Got it".
        let widgets = app.buttons["settings.feature.widgets"]
        XCTAssertTrue(widgets.waitForExistence(timeout: 15))
        XCTAssertTrue(wait(for: widgets, labelEndingWith: "None yet"), widgets.label)
        widgets.tap()
        XCTAssertTrue(app.descendants(matching: .any)["intro.widgets"].waitForExistence(timeout: 15))
        let gotIt = app.buttons["intro.button"]
        XCTAssertTrue(wait(for: gotIt, label: "Got it"))
        XCTAssertEqual(app.staticTexts["intro.badge"].label, "None yet")
        gotIt.tap()
        XCTAssertTrue(gotIt.waitForNonExistence(timeout: 15))
        XCTAssertTrue(widgets.waitForExistence(timeout: 15))

        // The app never asks before an alert is set or the row is tapped (TT-142), so a fresh install reads Off.
        let notifications = app.buttons["settings.notifications"]
        XCTAssertTrue(notifications.exists)
        XCTAssertTrue(notifications.label.contains("Off"))
        // The simulator has Apple Maps alone, so there is no Maps app row (TT-276, D144).
        XCTAssertFalse(app.buttons["settings.mapsApp"].exists)

        app.swipeUp()
        XCTAssertTrue(app.buttons["settings.privacy"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.buttons["settings.scheduleData"].exists)

        app.buttons["settings.testing"].tap()
        XCTAssertTrue(app.staticTexts["Demo trains"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.buttons["settings.demoTrains.off"].isSelected)
        // Demo place (TT-234, D116) is off: no station of the route is chosen.
        XCTAssertTrue(app.buttons["settings.demoPlace.off"].isSelected)
        // Testing › Haptics opens (TT-214): a row per feel. With Demo place the page is longer than the screen, so the
        // row is brought up first.
        app.swipeUp()
        XCTAssertTrue(app.buttons["settings.haptics"].waitForExistence(timeout: 15))
        app.buttons["settings.haptics"].tap()
        XCTAssertTrue(app.buttons["haptics.feel.railJoint"].waitForExistence(timeout: 15))
        app.buttons["settings.back"].tap()
        XCTAssertTrue(app.staticTexts["Demo trains"].waitForExistence(timeout: 15))
        app.buttons["settings.back"].tap()
        XCTAssertTrue(app.staticTexts["settings.title"].waitForExistence(timeout: 15))
    }

    /// Waits up to 15 s for a button to read `label`.
    @MainActor
    private func wait(for element: XCUIElement, label: String) -> Bool {
        let expectation = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", label), object: element)
        return XCTWaiter.wait(for: [expectation], timeout: 15) == .completed
    }

    /// Waits up to 15 s for a row's label to end with `suffix` (its value, read a moment after the row shows).
    @MainActor
    private func wait(for element: XCUIElement, labelEndingWith suffix: String) -> Bool {
        let expectation = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label ENDSWITH %@", suffix), object: element)
        return XCTWaiter.wait(for: [expectation], timeout: 15) == .completed
    }

    /// Settings › Testing › Demo trains (D49), in Debug and TestFlight builds: Offline shows the cached timetable with the
    /// Offline status row on Schedule, and the control reads Offline. Launched with the stored choice as an argument, so
    /// nothing is left on the simulator for the next run.
    @MainActor
    func testDemoTrainsOfflineShowsTheOfflineRow() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute + ["-settings.demoTrains", "offline"]
        app.launch()

        XCTAssertTrue(app.buttons["schedule.from"].waitForExistence(timeout: 15))
        let offline = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Offline · last updated")).firstMatch
        XCTAssertTrue(offline.waitForExistence(timeout: 15))

        app.tabBars.buttons["Settings"].tap()
        let testing = app.buttons["settings.testing"]
        XCTAssertTrue(testing.waitForExistence(timeout: 15))
        XCTAssertTrue(testing.label.contains("Offline"), "The Testing row says what is on")
        // Under the three feature rows (TT-263) the row reaches the tab bar: bring it up first.
        app.swipeUp()
        testing.tap()
        XCTAssertTrue(app.staticTexts["Demo trains"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.buttons["settings.demoTrains.offline"].isSelected)
        XCTAssertFalse(app.buttons["settings.demoTrains.off"].isSelected)
    }

    /// Settings › Testing › Mock time (TT-158, D51), in Debug and TestFlight builds: Mock time with a quick choice moves
    /// Schedule's clock (the 7:32 AM train is no longer "in 11 min"), and Reset brings the real time back.
    @MainActor
    func testMockTimeMovesTheScheduleClockAndResetBringsItBack() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute
        app.launch()

        let card = app.descendants(matching: .any).matching(identifier: "schedule.card.LW-0732-20261105").firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 15))
        XCTAssertTrue(card.label.contains("in 11 min"), "The fixture clock is 7:21 AM")

        // Tapping stores Mock time on the simulator, so a failure part way still turns it off for the next test.
        addTeardownBlock {
            app.tabBars.buttons["Settings"].tap()
            let testing = app.buttons["settings.testing"]
            if testing.exists {
                app.swipeUp()
                testing.tap()
            }
            let reset = app.buttons["settings.testing.reset"]
            if reset.waitForExistence(timeout: 2), reset.isHittable { reset.tap() }
        }
        app.tabBars.buttons["Settings"].tap()
        XCTAssertTrue(app.buttons["settings.testing"].waitForExistence(timeout: 15))
        // Under the three feature rows (TT-263) the row reaches the tab bar: bring it up first.
        app.swipeUp()
        app.buttons["settings.testing"].tap()
        let mockTime = app.switches["settings.mockTime"]
        XCTAssertTrue(mockTime.waitForExistence(timeout: 15))
        // The switch is labelled, so its element spans the row: tap at the trailing edge, where the switch is.
        mockTime.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap()
        let dayChange = app.buttons["settings.mockTime.dayChange"]
        XCTAssertTrue(dayChange.waitForExistence(timeout: 15))
        XCTAssertTrue(app.descendants(matching: .any)["settings.mockTime.picker"].exists)
        dayChange.tap()
        XCTAssertEqual(app.switches["settings.mockTime"].value as? String, "1")

        app.tabBars.buttons["Schedule"].tap()
        wait(for: [expectation(for: NSPredicate(format: "NOT (label CONTAINS 'in 11 min')"), evaluatedWith: card)], timeout: 15)

        // The Settings tab still shows the Testing page; Reset turns Mock time off and goes back to the real time.
        app.tabBars.buttons["Settings"].tap()
        let reset = app.buttons["settings.testing.reset"]
        XCTAssertTrue(reset.waitForExistence(timeout: 15))
        reset.tap()
        XCTAssertEqual(app.switches["settings.mockTime"].value as? String, "0")
        XCTAssertFalse(app.buttons["settings.mockTime.dayChange"].exists)

        app.tabBars.buttons["Schedule"].tap()
        wait(for: [expectation(for: NSPredicate(format: "label CONTAINS 'in 11 min'"), evaluatedWith: card)], timeout: 15)
    }
}
