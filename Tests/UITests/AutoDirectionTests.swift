import XCTest

/// Automatic direction (TT-234, D116). Fixture runs have no location reader, so the Demo place stands the phone at the
/// route's To station: the app opens with the route turned round, the first time with the first turn's sheet (TT-265,
/// D135) and AUTO on the swap button, then "Now from Union" with Undo; Undo puts the route back, and for the hour after it
/// the app leaves the route alone, in a new launch too.
final class AutoDirectionTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// The fixture route is Oakville to Union; the Demo place is Union. The store is on device in fixture runs and the
    /// fixture clock stands still, so the Undo hour of the first launch still runs in the second, which passes no
    /// `noDirectionUndo`. That Undo hour stays on the simulator: a later test that needs a turn clears it with
    /// `LaunchArguments.noDirectionHolds`, as this one does first.
    @MainActor
    func testOpeningAtTheOtherStationTurnsTheRouteAndUndoHoldsForAnHour() {
        let app = XCUIApplication.onFixtures()
        // The capsule stays up for the test: on a slow runner reading it can take longer than its 5 s.
        app.launchEnvironment["TT_TOAST_SECONDS"] = "60"
        app.launchArguments += LaunchArguments.fixtureRoute + LaunchArguments.noRecents
            + LaunchArguments.demoPlace("UN") + LaunchArguments.noDirectionHolds
        app.launch()

        let from = app.buttons["schedule.from"].firstMatch
        let to = app.buttons["schedule.to"].firstMatch
        XCTAssertTrue(from.waitForExistence(timeout: Self.waitTime))
        expect(from, value: "Union")
        expect(to, value: "Oakville")

        // The first turn's sheet (TT-265): Got it closes it and "Now from Union" with Undo rises at once. The turned
        // route's fixture has no trains, so no next train hurries it away.
        let sheet = app.descendants(matching: .any).matching(identifier: "direction.intro").firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: Self.waitTime))
        app.buttons["direction.intro.gotIt"].tap()
        XCTAssertTrue(sheet.waitForNonExistence(timeout: Self.waitTime))
        expect(app.buttons["schedule.swap"].firstMatch, value: "AUTO")

        let capsule = app.descendants(matching: .any).matching(identifier: "direction.capsule").firstMatch
        XCTAssertTrue(capsule.waitForExistence(timeout: Self.waitTime))
        let undo = app.buttons["direction.capsule.action"]
        XCTAssertTrue(undo.waitForExistence(timeout: Self.waitTime))
        XCTAssertEqual(undo.label, "Undo")

        undo.tap()
        expect(from, value: "Oakville")
        expect(to, value: "Union")
        // "Won’t switch by itself for an hour" takes the capsule's place, with no action.
        XCTAssertTrue(undo.waitForNonExistence(timeout: Self.waitTime))
        XCTAssertTrue(capsule.exists, "The line after Undo shows in the capsule's place")

        // A new launch inside the hour, still at Union, with no choice by hand and the setting on: only the Undo hour
        // keeps the route as it is.
        app.terminate()
        app.launchArguments = LaunchArguments.fixtureRoute + LaunchArguments.noRecents + LaunchArguments.demoPlace("UN")
            + LaunchArguments.noDirectionChoice + LaunchArguments.noDirectionOff
        app.launch()

        XCTAssertTrue(from.waitForExistence(timeout: Self.waitTime))
        expect(from, value: "Oakville")
        // A turn would come at once and its capsule a second later.
        XCTAssertFalse(capsule.waitForExistence(timeout: 5), "The Undo hour holds: no capsule")
        expect(from, value: "Oakville")
        expect(to, value: "Union")
    }

    /// A tap outside the sheet closes it as Got it does, and it is seen for good: a new launch that turns the route again
    /// shows "Now from Union" alone. Only the sheet's seen mark is read from the device: the other holds stay cleared.
    @MainActor
    func testATapOutsideClosesTheSheetForGood() {
        let app = XCUIApplication.onFixtures()
        app.launchEnvironment["TT_TOAST_SECONDS"] = "60"
        app.launchArguments += LaunchArguments.fixtureRoute + LaunchArguments.noRecents
            + LaunchArguments.demoPlace("UN") + LaunchArguments.noDirectionHolds
        app.launch()

        let from = app.buttons["schedule.from"].firstMatch
        XCTAssertTrue(from.waitForExistence(timeout: Self.waitTime))
        expect(from, value: "Union")
        let sheet = app.descendants(matching: .any).matching(identifier: "direction.intro").firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: Self.waitTime))
        // The timeline above the 488 pt sheet, under the scrim.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.38)).tap()
        XCTAssertTrue(sheet.waitForNonExistence(timeout: Self.waitTime))
        let capsule = app.descendants(matching: .any).matching(identifier: "direction.capsule").firstMatch
        XCTAssertTrue(capsule.waitForExistence(timeout: Self.waitTime))

        app.terminate()
        app.launchArguments = LaunchArguments.fixtureRoute + LaunchArguments.noRecents + LaunchArguments.demoPlace("UN")
            + LaunchArguments.noDirectionUndo + LaunchArguments.noDirectionChoice + LaunchArguments.noDirectionOff
            + LaunchArguments.noDirectionTurns
        app.launch()

        XCTAssertTrue(from.waitForExistence(timeout: Self.waitTime))
        expect(from, value: "Union")
        XCTAssertTrue(capsule.waitForExistence(timeout: Self.waitTime))
        XCTAssertFalse(sheet.exists, "seen for good")
    }

    /// A swipe down that starts on the steps' stage closes the sheet too (the stage takes taps only, so a drag is the
    /// sheet's), and "Now from Union" rises.
    @MainActor
    func testASwipeDownOnTheStageClosesTheSheet() {
        let app = XCUIApplication.onFixtures()
        app.launchEnvironment["TT_TOAST_SECONDS"] = "60"
        app.launchArguments += LaunchArguments.fixtureRoute + LaunchArguments.noRecents
            + LaunchArguments.demoPlace("UN") + LaunchArguments.noDirectionHolds
        app.launch()

        let sheet = app.descendants(matching: .any).matching(identifier: "direction.intro").firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: Self.waitTime))
        let stage = sheet.descendants(matching: .any).matching(identifier: "intro.stage").firstMatch
        XCTAssertTrue(stage.waitForExistence(timeout: Self.waitTime))
        // For the failure message: about 362 by 196 pt is the stage itself; anything much smaller is a label in it.
        let stageFrame = stage.frame
        // A rider's swipe down, not `stage.swipeDown()`: an element's swipe is short and slow, and after it the sheet
        // stayed up in every CI run. Press on the stage, drag to near the screen's foot and let go while still moving:
        // over 300 pt, well past the middle of the 488 pt sheet.
        let start = stage.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.95))
        start.press(forDuration: 0.1, thenDragTo: end, withVelocity: .fast, thenHoldForDuration: 0)
        XCTAssertTrue(
            sheet.waitForNonExistence(timeout: Self.waitTime), "the swipe down closed the sheet (stage at \(stageFrame))"
        )
        let capsule = app.descendants(matching: .any).matching(identifier: "direction.capsule").firstMatch
        XCTAssertTrue(capsule.waitForExistence(timeout: Self.waitTime))
    }

    /// A query's first check can take over 5 s on a slow CI runner, so waits after a launch or a tap get 15 s.
    private static let waitTime: TimeInterval = 15

    @MainActor
    private func expect(_ element: XCUIElement, value: String, file: StaticString = #filePath, line: UInt = #line) {
        let predicate = NSPredicate(format: "value == %@", value)
        let result = XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: predicate, object: element)], timeout: Self.waitTime)
        // The line goes in the message too: the CI log drops the failure's location.
        XCTAssertEqual(
            result, .completed, "line \(line): \(String(describing: element.value)) is not \(value)", file: file, line: line
        )
    }
}
