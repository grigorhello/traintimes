import XCTest

/// TT-172: Demo trains › Ride starts the ride from Union to Clarkson at once (TT-243: its question went with train
/// detection); the ride opens by itself at launch and on coming back (TT-256, D130), the strip opens Trip details in ride
/// mode, closing the sheet keeps the ride, and Done at your stop closes it and the strip goes (TT-221). TT-177: Demo trains › Departure counts down to the same train; the Live Activity's link opens
/// its hero card (TT-205: Schedule has no countdown strip), and "I’m on board" turns it into the ride. TT-242 (D120): with
/// Demo trains › Depart › Automatic ride, the ride starts by itself when the demo phone leaves Union with the train, and not
/// when it stays. TT-243 (D120): Not on it ends that ride, and the one-time strip's OK and Turn off. TT-250 (D127): with
/// Demo trains › Ride › Wrong train, the wrong train warning comes about 10 s into the ride; "I’m fine" takes it away and
/// "Trains from Oakville" ends the ride and shows the way back. TT-289 (D155): with Demo trains › Ride › Arrives late, the
/// ride reaches Clarkson 18 min late, and back in the app Schedule shows the money back strip and its sheet.
final class OnBoardTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testDemoRideOpensByItselfAndDoneAtYourStopClosesIt() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute + ["-settings.demoTrains", "ride"]
        app.launch()

        // No question first: the demo ride runs from launch, and with a ride running the ride opens by itself over Schedule
        // (TT-256, D130), naming the train on its own line.
        let card = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 15), "The ride opens by itself at launch")
        XCTAssertTrue(app.buttons["trip.endRide"].exists, "A ride the rider started has End ride, not Not on it")
        // Share my train (TT-291, D160): the ride screen's share button, before the close button.
        XCTAssertTrue(app.buttons["ride.share"].waitForExistence(timeout: 15))
        let train = app.descendants(matching: .any).matching(identifier: "trip.onTrain").firstMatch
        XCTAssertTrue(train.exists)
        XCTAssertTrue(train.label.contains("You’re on the"), train.label)

        // Closing the sheet keeps the ride: the strip names the train and opens it again.
        app.buttons["trip.close"].tap()
        XCTAssertTrue(card.waitForNonExistence(timeout: 15))
        let strip = app.descendants(matching: .any).matching(identifier: "schedule.ride").firstMatch
        XCTAssertTrue(strip.waitForExistence(timeout: 15))
        XCTAssertTrue(strip.label.contains("Clarkson"), strip.label)
        XCTAssertTrue(strip.label.contains("You’re on the"), strip.label)
        XCTAssertFalse(app.descendants(matching: .any).matching(identifier: "schedule.question").firstMatch.exists)
        strip.tap()
        XCTAssertTrue(card.waitForExistence(timeout: 15), "The strip opens Trip details in ride mode")

        // Closed again and back from the background, the ride opens by itself again (TT-256, D130).
        app.buttons["trip.close"].tap()
        XCTAssertTrue(card.waitForNonExistence(timeout: 15))
        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssertTrue(card.waitForExistence(timeout: 15), "The ride opens by itself on coming back")

        // TT-221: at Clarkson the button is Done (the demo reaches it about 2 min after launch, at 6×), and Done closes the
        // sheet and ends the ride. The departure test below covers End ride.
        let done = app.buttons["trip.endRide"]
        let isDone = NSPredicate(format: "label == %@", "Done")
        let reachesStop = XCTWaiter().wait(for: [expectation(for: isDone, evaluatedWith: done)], timeout: 300)
        XCTAssertEqual(reachesStop, .completed, done.label)
        XCTAssertFalse(app.buttons["ride.share"].exists, "Nothing to share once the train is at your stop")
        // TT-223: 5 s later "Now" rolls into the arrival wish (the ride ends by itself 20 s after Clarkson at 6×). 15 s, as
        // slow runners need; the label is read once more after the wait, since a slow runner's last poll can come seconds
        // before the wait runs out with the wish already on screen (TT-293's CI).
        let wished = NSPredicate(format: "NOT (label CONTAINS %@)", "Now")
        _ = XCTWaiter().wait(for: [expectation(for: wished, evaluatedWith: card)], timeout: 15)
        XCTAssertFalse(card.label.contains("Now"), card.label)
        XCTAssertFalse(card.label.contains("wish."), "The wish's words, not its key: \(card.label)")
        done.tap()
        XCTAssertTrue(card.waitForNonExistence(timeout: 15), "Done closes the ride screen")
        XCTAssertTrue(strip.waitForNonExistence(timeout: 15), "Done ends the ride, and the strip goes")
    }

    @MainActor
    func testDemoDepartureCountsDownAndHandsOverIntoTheRide() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute + ["-settings.demoTrains", "departure"]
        app.launch()

        XCTAssertTrue(app.buttons["schedule.from"].waitForExistence(timeout: 15))
        XCTAssertFalse(
            app.descendants(matching: .any).matching(identifier: "schedule.departure").firstMatch.exists,
            "no countdown strip on Schedule (D93)"
        )

        // The departure's Live Activity link, as a tap on the Lock Screen card sends it.
        app.open(URL(string: "traintimes://departure")!)
        // iOS may ask first whether to open the link in the app.
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        if springboard.buttons["Open"].waitForExistence(timeout: 3) { springboard.buttons["Open"].tap() }
        let card = app.descendants(matching: .any).matching(identifier: "trip.departure").firstMatch
        // The demo loops every 150 s; for the last 60 s of it the train has left and the sheet shows the trip instead.
        XCTAssertTrue(card.waitForExistence(timeout: 30))

        app.buttons["trip.onboard"].tap()
        let ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 15))
        XCTAssertFalse(card.exists, "the hero card turned into the ride")

        // End ride stops the demo ride.
        app.buttons["trip.endRide"].tap()
        XCTAssertTrue(ride.waitForNonExistence(timeout: 15))
    }

    /// TT-231 (D110): when the alerted train leaves with the app open on Schedule, its strip asks, and Yes starts the ride.
    /// The demo departure leaves at 5:16 PM on its clock, 90 s after launch at 10×, and asks for 60 s.
    @MainActor
    func testScheduleAsksOnBoardWhenTheDemoTrainLeaves() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute + ["-settings.demoTrains", "departure"]
        app.launch()

        XCTAssertTrue(app.buttons["schedule.from"].waitForExistence(timeout: 15))
        let question = app.descendants(matching: .any).matching(identifier: "schedule.question").firstMatch
        XCTAssertFalse(question.exists, "not before the train leaves")
        XCTAssertTrue(question.waitForExistence(timeout: 130), "asks once the train has left")

        app.buttons["schedule.question.yes"].tap()
        let ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 15), "Yes lands in the ride")
        app.buttons["trip.endRide"].tap()
        XCTAssertTrue(ride.waitForNonExistence(timeout: 15))
    }

    /// TT-242 (D120): with Automatic ride on Boards the demo phone leaves Union with the train, and the ride starts by itself
    /// with no tap: ride mode opens over Schedule, and behind it the ride strip has taken the question's place. The train
    /// leaves 90 s after launch at 10×, and the start comes about 10 s later (the question shows only for those seconds, so
    /// it is not asserted).
    @MainActor
    func testDemoRideStartsByItselfWhenThePhoneLeavesWithTheTrain() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute + ["-settings.demoTrains", "departure"]
            + LaunchArguments.demoAutoRide("boards")
        app.launch()

        XCTAssertTrue(app.buttons["schedule.from"].waitForExistence(timeout: 15))
        let strip = app.descendants(matching: .any).matching(identifier: "schedule.ride").firstMatch
        let ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertFalse(strip.exists, "no ride before the train leaves")
        XCTAssertFalse(ride.exists)

        // Nothing is tapped until ride mode is up.
        XCTAssertTrue(ride.waitForExistence(timeout: 150), "the ride starts by itself and ride mode opens")

        // Closing the sheet keeps the ride: the strip is on Schedule.
        app.buttons["trip.close"].tap()
        XCTAssertTrue(ride.waitForNonExistence(timeout: 15))
        XCTAssertTrue(strip.waitForExistence(timeout: 15), "the ride strip on Schedule")
        XCTAssertTrue(strip.label.contains("Clarkson"), strip.label)
    }

    /// TT-242 (D120): with Automatic ride on Stays the demo phone stays at Union while the train moves off: Schedule asks
    /// "On board?" once the train has left, and no ride starts.
    @MainActor
    func testDemoRideDoesNotStartWhenThePhoneStays() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute + ["-settings.demoTrains", "departure"]
            + LaunchArguments.demoAutoRide("stays")
        app.launch()

        XCTAssertTrue(app.buttons["schedule.from"].waitForExistence(timeout: 15))
        let question = app.descendants(matching: .any).matching(identifier: "schedule.question").firstMatch
        XCTAssertTrue(question.waitForExistence(timeout: 130), "asks once the train has left")

        // With Boards the ride starts about 10 s after the train leaves; Stays is watched for three times as long.
        let strip = app.descendants(matching: .any).matching(identifier: "schedule.ride").firstMatch
        XCTAssertFalse(strip.waitForExistence(timeout: 30), "no ride starts: the phone stayed at Union")
        XCTAssertFalse(app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch.exists)
    }

    /// TT-243 (D120): the Boards demo's ride starts by itself, and Not on it on the ride screen ends it: the sheet closes, the
    /// ride strip goes and the question does not come back for that train. The one-time strip then says rides start by
    /// themselves, and OK closes it. Not on it shows for the ride's first 10 min, 60 s at the demo's 10×, so it is tapped at
    /// once.
    @MainActor
    func testNotOnItEndsARideThatStartedByItselfAndOKClosesTheStrip() {
        let app = launchBoards()
        let ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 150), "the ride starts by itself and ride mode opens")
        notOnIt(app, ride: ride)

        let autoStrip = app.descendants(matching: .any).matching(identifier: "autoride.strip").firstMatch
        XCTAssertTrue(autoStrip.waitForExistence(timeout: 15), "the one-time strip once the ride is over")
        app.buttons["autoride.strip.ok"].tap()
        XCTAssertTrue(autoStrip.waitForNonExistence(timeout: 15))
        let question = app.descendants(matching: .any).matching(identifier: "schedule.question").firstMatch
        XCTAssertFalse(question.waitForExistence(timeout: 10), "Not on it declined that train: nothing asks about it")
    }

    /// TT-243 (D120): the one-time strip's Turn off turns Automatic ride off, and its Settings switch reads off. The "off" is
    /// cleared for the first launch, so it is read in a second launch that keeps it, as `AutoDirectionTests` does; the
    /// switch then turns it on again (a demo mode needs no location), so nothing is left on the simulator.
    @MainActor
    func testTheStripsTurnOffTurnsAutomaticRideOff() {
        let app = launchBoards()
        let ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 150), "the ride starts by itself and ride mode opens")
        notOnIt(app, ride: ride)

        let autoStrip = app.descendants(matching: .any).matching(identifier: "autoride.strip").firstMatch
        XCTAssertTrue(autoStrip.waitForExistence(timeout: 15))
        app.buttons["autoride.strip.off"].tap()
        XCTAssertTrue(autoStrip.waitForNonExistence(timeout: 15))

        app.terminate()
        // No demo departure plays now; the Automatic ride mode alone makes the switch read the stored "off".
        app.launchArguments = LaunchArguments.fixtureRoute + LaunchArguments.demoAutoRide("boards")
            + LaunchArguments.noAutoRideStrip + LaunchArguments.noAutoRideNotOnIt
        app.launch()
        XCTAssertTrue(app.buttons["schedule.from"].waitForExistence(timeout: 15))
        app.tabBars.buttons["Settings"].tap()
        // Settings' row reads off, and the feature's page turns it on again (TT-262, D134).
        let row = app.buttons["settings.feature.auto_ride"]
        XCTAssertTrue(row.waitForExistence(timeout: 15))
        XCTAssertTrue(row.label.hasSuffix("Off"), row.label)
        row.tap()
        let button = app.buttons["intro.button"]
        XCTAssertTrue(button.waitForExistence(timeout: 15))
        XCTAssertEqual(button.label, "Turn on")
        button.tap()
        XCTAssertTrue(waitForLabel(button, "Turn off"), "the page's button turns it on again")
    }

    /// Waits up to 15 s for a button to read `label`.
    @MainActor
    private func waitForLabel(_ element: XCUIElement, _ label: String) -> Bool {
        let expectation = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", label), object: element)
        return XCTWaiter.wait(for: [expectation], timeout: 15) == .completed
    }

    /// TT-250 (D127): the warning takes the ride strip's place on Schedule; "I’m fine" takes it away and the ride goes on.
    @MainActor
    func testWrongTrainWarningComesAndImFineTakesItAway() {
        let app = launchWrongTrain()
        let warning = app.descendants(matching: .any).matching(identifier: "schedule.wrongTrain").firstMatch
        XCTAssertTrue(warning.waitForExistence(timeout: 30), "the warning comes about 10 s into the demo ride")
        let fine = app.buttons["schedule.wrongTrain.fine"]
        XCTAssertTrue(fine.exists)
        XCTAssertTrue(app.buttons["schedule.wrongTrain.trains"].label.hasPrefix("Trains from Oakville"))
        fine.tap()
        XCTAssertTrue(warning.waitForNonExistence(timeout: 15), "I’m fine takes it away")
        let strip = app.descendants(matching: .any).matching(identifier: "schedule.ride").firstMatch
        XCTAssertTrue(strip.waitForExistence(timeout: 15), "and the ride goes on")
    }

    /// TT-250 (D127): on the ride screen the warning stands in the hero's place; "Trains from Oakville" ends the ride, closes
    /// the sheet and turns Schedule to the way back. The fixture route is Oakville to Union, so the route is swapped first;
    /// on fixtures only Oakville to Union has trains, so the way back lands on the fall-back, from Oakville either way.
    @MainActor
    func testTrainsFromOakvilleEndsTheRideAndShowsTheWayBack() {
        let app = launchWrongTrain()
        let from = app.buttons["schedule.from"]
        app.buttons["schedule.swap"].tap()
        expect(from, beginsWith: "Union")

        // A tap on the warning's strip, away from its buttons, opens the ride's sheet.
        let warning = app.descendants(matching: .any).matching(identifier: "schedule.wrongTrain").firstMatch
        XCTAssertTrue(warning.waitForExistence(timeout: 30), "the warning comes about 10 s into the demo ride")
        warning.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.12)).tap()
        let card = app.descendants(matching: .any).matching(identifier: "trip.wrongTrain").firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 30), "the ride screen shows the warning")
        let trains = app.buttons["trip.wrongTrain.trains"]
        XCTAssertTrue(trains.label.hasPrefix("Trains from Oakville"), trains.label)
        trains.tap()

        XCTAssertTrue(card.waitForNonExistence(timeout: 15), "the sheet closes")
        let strip = app.descendants(matching: .any).matching(identifier: "schedule.ride").firstMatch
        XCTAssertTrue(strip.waitForNonExistence(timeout: 15), "the ride ended")
        XCTAssertFalse(warning.exists)
        expect(from, beginsWith: "Oakville")
    }

    /// TT-289 (D155): nothing changes at your stop; the arrival after the late ride shows the money back strip, See how opens
    /// the sheet, Copy trip details turns to Copied, and Not now takes the strip away.
    @MainActor
    func testLateDemoRideShowsTheMoneyBackStrip() {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute
            + ["-settings.demoTrains", "ride", "-settings.demoLate", "on"]
        app.launch()

        let card = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 15), "The ride opens by itself at launch")
        let done = app.buttons["trip.endRide"]
        let isDone = NSPredicate(format: "label == %@", "Done")
        let reachesStop = XCTWaiter().wait(for: [expectation(for: isDone, evaluatedWith: done)], timeout: 300)
        XCTAssertEqual(reachesStop, .completed, done.label)
        let strip = app.descendants(matching: .any).matching(identifier: "refund.strip").firstMatch
        XCTAssertFalse(strip.exists, "Nothing at your stop")
        // The ride also ends by itself 20 s after Clarkson at 6×: either way it ended at your stop.
        if done.exists { done.tap() }
        XCTAssertTrue(card.waitForNonExistence(timeout: 30), "The ride screen closes")
        XCTAssertFalse(strip.exists, "Not before the next arrival")

        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssertTrue(strip.waitForExistence(timeout: 15), "The next arrival shows the strip")
        // 18 min 45 s behind; the phone's fix places the train at Clarkson a few seconds before it stops.
        let title = strip.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Arrived 18 min late"))
        XCTAssertTrue(title.firstMatch.exists, strip.debugDescription)

        app.buttons["refund.strip.ok"].tap()
        let sheet = app.descendants(matching: .any).matching(identifier: "refund.sheet").firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: 15), "See how opens the sheet")
        XCTAssertTrue(app.buttons["refund.claim"].exists)
        let copy = app.buttons["refund.copy"]
        copy.tap()
        let copied = NSPredicate(format: "label CONTAINS %@", "Copied")
        XCTAssertEqual(XCTWaiter().wait(for: [expectation(for: copied, evaluatedWith: copy)], timeout: 15), .completed, copy.label)
        app.buttons["refund.close"].tap()
        XCTAssertTrue(sheet.waitForNonExistence(timeout: 15))

        XCTAssertTrue(strip.exists, "Closing the sheet keeps the strip")
        app.buttons["refund.strip.off"].tap()
        XCTAssertTrue(strip.waitForNonExistence(timeout: 15), "Not now takes it away")
    }

    /// Demo trains › Ride with Wrong train on, on Schedule. The ride opens by itself at launch (TT-256, D130), so its sheet is
    /// closed first; its close button is there whether the hero or, on a slow runner, already the warning shows.
    @MainActor
    private func launchWrongTrain() -> XCUIApplication {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute
            + ["-settings.demoTrains", "ride", "-settings.demoWrongTrain", "on"]
        app.launch()
        let close = app.buttons["trip.close"]
        XCTAssertTrue(close.waitForExistence(timeout: 15), "the ride opens by itself at launch")
        close.tap()
        XCTAssertTrue(close.waitForNonExistence(timeout: 15))
        XCTAssertTrue(app.buttons["schedule.from"].waitForExistence(timeout: 15))
        return app
    }

    /// Waits up to 15 s for the element's value to begin with `prefix` (slow runners, CLAUDE.md).
    @MainActor
    private func expect(_ element: XCUIElement, beginsWith prefix: String, line: UInt = #line) {
        let predicate = NSPredicate(format: "value BEGINSWITH %@", prefix)
        let result = XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: predicate, object: element)], timeout: 15)
        XCTAssertEqual(result, .completed, "line \(line): \(String(describing: element.value)) does not begin with \(prefix)", line: line)
    }

    /// The demo departure with Automatic ride on Boards, nothing held back by an earlier run, on Schedule.
    @MainActor
    private func launchBoards() -> XCUIApplication {
        let app = XCUIApplication.onFixtures()
        app.launchArguments += LaunchArguments.fixtureRoute + ["-settings.demoTrains", "departure"]
            + LaunchArguments.demoAutoRide("boards") + LaunchArguments.noAutoRideHolds
        app.launch()
        XCTAssertTrue(app.buttons["schedule.from"].waitForExistence(timeout: 15))
        return app
    }

    /// Not on it on the open ride screen: the sheet closes and the ride strip goes.
    @MainActor
    private func notOnIt(_ app: XCUIApplication, ride: XCUIElement) {
        let notOnIt = app.buttons["trip.notOnIt"]
        XCTAssertTrue(notOnIt.waitForExistence(timeout: 15), "Not on it in End ride's place")
        XCTAssertFalse(app.buttons["trip.endRide"].exists)
        // The sheet rises in place when the ride opens by itself (TT-256): on a slow runner the button exists before it
        // has settled, and a tap then can miss it (main's run after TT-256 failed here once, its twin passed).
        let settled = XCTNSPredicateExpectation(predicate: NSPredicate(format: "hittable == true"), object: notOnIt)
        XCTAssertEqual(XCTWaiter.wait(for: [settled], timeout: 15), .completed, "Not on it can be tapped")
        notOnIt.tap()
        XCTAssertTrue(
            ride.waitForNonExistence(timeout: 15),
            "Not on it closes the sheet (button still there: \(notOnIt.exists), hittable: \(notOnIt.isHittable))"
        )
        let strip = app.descendants(matching: .any).matching(identifier: "schedule.ride").firstMatch
        XCTAssertTrue(strip.waitForNonExistence(timeout: 15), "and ends the ride")
    }
}
