import XCTest

/// App Store preview film (branch `claude/project-thread-35q2w5`, never merged): the takes of the film, each one a test
/// that drives the real app on real GO data while `scripts/film/record.sh` records the simulator's screen. Not part of the
/// app's test suite: nothing here asserts on behaviour, it only waits, taps and prints where it tapped.
///
/// The story follows one real train, `Film.storyTime` from Union to Clarkson. The app's demo ride and demo departure are
/// moved onto that train's times with the `-film.*` launch arguments (`FilmStaging`), so every shot shows the same train.
/// Every line this file prints starts with "FILM": `FILM MARK` for a moment, `FILM TAP` for a tap with the element's frame
/// in points, `FILM INFO` for what is on screen.
enum Film {
    /// The story's train: its departure from Union as the app writes it, its six calls in minutes after 5:00 PM (Union,
    /// Exhibition, Mimico, Long Branch, Port Credit, Clarkson), and the platform its Schedule card shows (Live data › On
    /// time numbers the day's trains 3, 4, 5, 6 in turn: the 5:05 PM gets 3). Check all three against `testA_Setup`'s
    /// FILM INFO lines and change them here when the timetable says otherwise.
    static let storyTime = "5:05 PM"
    static let demoMinutes = "5,12,20,27,34,41"
    static let demoPlatform = "7/8"  // Union posts pairs (D122)
    /// The day the film plays on: a Monday, so the weekday timetable shows.
    static let day = (year: 2026, month: 12, day: 14)

    static let eveningRoute = ##"{fromId = UN; fromName = "Union Station GO"; toId = CL; toName = "Clarkson GO"; lineId = LW; lineName = "Lakeshore West";}"##
    static let morningRoute = ##"{fromId = CL; fromName = "Clarkson GO"; toId = UN; toName = "Union Station GO"; lineId = LW; lineName = "Lakeshore West";}"##

    /// Seconds since 1970 for a clock time in Toronto, `dayOffset` days after `day`: Mock time's launch argument.
    static func mockTime(_ hour: Int, _ minute: Int, _ second: Int = 0, dayOffset: Int = 0) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "America/Toronto") ?? .current
        let parts = DateComponents(year: day.year, month: day.month, day: day.day + dayOffset, hour: hour, minute: minute, second: second)
        let date = calendar.date(from: parts) ?? Date()
        return String(Int(date.timeIntervalSince1970))
    }

    /// The app on real data with the film's staging: the route, Mock time, every train on time with its platform, demo
    /// weather, and the demo train on the story train's times.
    @MainActor
    static func app(route: String = eveningRoute, mockTime: String, demoTrains: String = "off", extra: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments += [
            "-route.last", route,
            "-route.recent", "",
            "-settings.mockTime", mockTime,
            "-settings.mockLive", "onTime",
            "-film.platforms", "YES",
            "-settings.demoTrains", demoTrains,
            "-settings.demoWeather", "on",
            "-film.demoMinutes", demoMinutes,
            "-film.demoPlatform", demoPlatform,
            "-film.demoDelay", "0",
            "-film.demoLead", "145",
            "-film.hideTesting", "YES",
        ] + extra
        return app
    }

    static func mark(_ name: String) {
        print(String(format: "FILM MARK %@ %.3f", name, Date().timeIntervalSince1970))
    }

    static func info(_ text: String) {
        print("FILM INFO \(text)")
    }

    static func hold(_ seconds: TimeInterval) {
        Thread.sleep(forTimeInterval: seconds)
    }

    /// `<FILM_SHOTS>/../plates`, made if missing: where the app writes each Live Activity moment (`-film.dumpActivity`), for
    /// `FilmPlateTests` to draw the card again at a higher scale.
    static func platesFolder() -> String {
        let shots = ProcessInfo.processInfo.environment["FILM_SHOTS"] ?? NSTemporaryDirectory()
        let folder = URL(fileURLWithPath: shots).deletingLastPathComponent().appendingPathComponent("plates")
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder.path
    }

    /// Saves a still of the screen as `<FILM_SHOTS>/<name>.png` (the folder comes from `record.sh` through
    /// `TEST_RUNNER_FILM_SHOTS`), so a take can be checked without opening its video.
    @MainActor
    static func shot(_ name: String) {
        guard let folder = ProcessInfo.processInfo.environment["FILM_SHOTS"], !folder.isEmpty else { return }
        let url = URL(fileURLWithPath: folder).appendingPathComponent("\(name).png")
        do {
            try XCUIScreen.main.screenshot().pngRepresentation.write(to: url)
            print("FILM SHOT \(name)")
        } catch {
            print("FILM INFO shot \(name) not saved: \(error)")
        }
    }
}

final class FilmCapture: XCTestCase {
    override func setUp() {
        continueAfterFailure = true
    }

    // MARK: Helpers

    /// Taps an element and prints where: its frame in points on the screen, and the time before and after the tap.
    @MainActor
    private func tap(_ element: XCUIElement, _ name: String, timeout: TimeInterval = 15) {
        guard element.waitForExistence(timeout: timeout) else {
            XCTFail("FILM MISSING \(name)")
            return
        }
        let frame = element.frame
        let before = Date().timeIntervalSince1970
        element.tap()
        print(String(
            format: "FILM TAP %@ before=%.3f after=%.3f x=%.1f y=%.1f w=%.1f h=%.1f",
            name, before, Date().timeIntervalSince1970, frame.midX, frame.midY, frame.width, frame.height
        ))
    }

    /// Taps the middle of a frame read earlier, with no new query: for the bell capsule's Repeat, which hides 5 s after the
    /// bell tap, where an element tap's own waits (existence, idle, hit point) land after it has gone.
    @MainActor
    private func tap(at frame: CGRect, in app: XCUIApplication, _ name: String) {
        let before = Date().timeIntervalSince1970
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: frame.midX, dy: frame.midY)).tap()
        print(String(
            format: "FILM TAP %@ before=%.3f after=%.3f x=%.1f y=%.1f w=%.1f h=%.1f",
            name, before, Date().timeIntervalSince1970, frame.midX, frame.midY, frame.width, frame.height
        ))
    }

    /// The bell of the story's train, found by its label ("Alert for 5:05 PM train", "Alert on for 5:05 PM train").
    @MainActor
    private func storyBell(_ app: XCUIApplication, time: String = Film.storyTime) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.bell.' AND label ENDSWITH %@", "\(time) train")).firstMatch
    }

    /// The card that belongs to a bell: same trip id.
    @MainActor
    private func trainCard(_ app: XCUIApplication, of bell: XCUIElement) -> XCUIElement {
        let tripId = String(bell.identifier.dropFirst("schedule.bell.".count))
        return app.buttons["schedule.card.\(tripId)"]
    }

    @MainActor
    private func allowNotificationsIfAsked() {
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.buttons["Allow"]
        if allow.waitForExistence(timeout: 6) {
            allow.tap()
            Film.info("notifications: the iOS dialog came and was allowed")
        } else {
            Film.info("notifications: no iOS dialog (already answered)")
        }
    }

    /// Prints every train card and bell in the hierarchy, in order.
    @MainActor
    private func printCards(_ app: XCUIApplication) {
        let cards = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.card.'")).allElementsBoundByIndex
        for card in cards {
            Film.info("card \(card.identifier) | \(card.label)")
        }
        let bells = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.bell.'")).allElementsBoundByIndex
        for bell in bells {
            Film.info("bell \(bell.identifier) | \(bell.label)")
        }
    }

    /// A slow drag on the timeline that ends at rest (no fling): the list moves up by about `points`.
    @MainActor
    private func scrollTimeline(_ app: XCUIApplication, by points: CGFloat, velocity: CGFloat = 320) {
        let frame = app.windows.firstMatch.frame
        let start = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: frame.width * 0.5, dy: frame.height * 0.74))
        let end = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: frame.width * 0.5, dy: frame.height * 0.74 - points))
        Film.mark("scroll-start")
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: XCUIGestureVelocity(rawValue: velocity), thenHoldForDuration: 0.3)
        Film.mark("scroll-end")
    }

    // MARK: A. Setup (not filmed)

    /// Run first. Downloads the timetable if the simulator has none, answers the iOS notification dialog, leaves the story
    /// train's bell off, and prints the evening's cards and the story train's stops so the constants in `Film` can be
    /// checked against the real timetable.
    @MainActor
    func testA_Setup() {
        let app = Film.app(mockTime: Film.mockTime(16, 55))
        app.launch()

        let anyCard = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.card.'")).firstMatch
        XCTAssertTrue(anyCard.waitForExistence(timeout: 300), "FILM MISSING any train card (timetable download?)")
        Film.hold(4)
        Film.shot("A-schedule")
        printCards(app)

        let bell = storyBell(app)
        guard bell.waitForExistence(timeout: 20) else {
            XCTFail("FILM MISSING the story train's bell: no \(Film.storyTime) train from Union to Clarkson on this day. Pick the all-stops train nearest 5 PM from the FILM INFO lines above and set Film.storyTime, Film.demoMinutes and Film.demoPlatform.")
            return
        }
        Film.info("story bell \(bell.identifier) | \(bell.label)")
        let card = trainCard(app, of: bell)
        Film.info("story card \(card.identifier) | \(card.label)")

        // Leave no alert from an earlier run on the story train.
        if bell.label.hasPrefix("Alert on") {
            tap(bell, "setup-bell-off")
            Film.hold(7)
        }
        // The first bell tap ever brings the iOS dialog: answer it here, so no take shows it. Then take the alert off again.
        tap(bell, "setup-bell-on")
        allowNotificationsIfAsked()
        let capsule = app.descendants(matching: .any).matching(identifier: "alert.capsule").firstMatch
        Film.info("capsule exists: \(capsule.waitForExistence(timeout: 20))")
        for text in app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'My trains' OR label CONTAINS 'Couldn' OR label CONTAINS 'Notifications'")).allElementsBoundByIndex {
            Film.info("text \(text.label)")
        }
        Film.hold(7)
        Film.info("story bell now | \(bell.label)")
        if bell.label.hasPrefix("Alert on") {
            tap(bell, "setup-bell-off-again")
            Film.hold(7)
        }
        Film.info("story bell left | \(bell.label)")

        // The story train's Trip details: its stops and times, for Film.demoMinutes.
        tap(card, "setup-card")
        if app.buttons["trip.close"].waitForExistence(timeout: 15) {
            Film.hold(2)
            Film.shot("A-trip-details")
            for text in app.staticTexts.allElementsBoundByIndex {
                Film.info("trip text \(text.identifier) | \(text.label)")
            }
            for button in app.buttons.allElementsBoundByIndex where button.identifier.hasPrefix("trip.") {
                Film.info("trip button \(button.identifier) | \(button.label)")
            }
            tap(app.buttons["trip.close"], "setup-close")
        }
        Film.hold(1)
    }

    // MARK: B. The timeline and the bell

    /// Take 1: the app opens on the full Schedule page (the cards arrive, Now plays), holds, then the bell of the story
    /// train: the capsule "In My trains · 5:05 PM" with Repeat, the day panel (Mon to Fri), the tick. Then the timeline
    /// scrolls on to later trains and comes back to Now. Mock time 5:00:02 PM: the story train reads "in 4 min" until
    /// 5:01, so the hold and the bell must finish within about 55 s of the launch.
    @MainActor
    func testB_TimelineAndBell() {
        let app = Film.app(mockTime: Film.mockTime(17, 0, 2))
        Film.mark("launch")
        app.launch()
        Film.mark("launched")

        let bell = storyBell(app)
        XCTAssertTrue(bell.waitForExistence(timeout: 60), "FILM MISSING story bell")
        let card = trainCard(app, of: bell)
        Film.info("story card frame \(card.frame) | \(card.label)")
        Film.info("story bell frame \(bell.frame) | \(bell.label)")
        Film.mark("settled")
        Film.hold(6.5)
        Film.shot("B-schedule")

        tap(bell, "bell")
        let action = app.buttons["alert.capsule.action"]
        XCTAssertTrue(action.waitForExistence(timeout: 15), "FILM MISSING capsule action")
        let actionFrame = action.frame
        Film.hold(0.6)
        tap(at: actionFrame, in: app, "repeat")
        let days = app.staticTexts["alert.panel.days"]
        XCTAssertTrue(days.waitForExistence(timeout: 15), "FILM MISSING day panel")
        Film.info("day panel | \(days.label)")
        Film.hold(1.7)
        Film.shot("B-day-panel")
        tap(app.buttons["alert.panel.done"], "done")
        Film.hold(3.5)
        Film.info("story bell after | \(bell.label)")
        Film.shot("B-bell-on")
        Film.mark("bell-finished")

        // The whole timeline: on to later trains, a rest, then the Schedule tab again brings it back to Now.
        scrollTimeline(app, by: 300)
        Film.hold(1.2)
        scrollTimeline(app, by: 300)
        Film.hold(1.5)
        tap(app.tabBars.buttons["Schedule"], "back-to-now")
        Film.hold(4)
        Film.mark("end")
    }

    // MARK: C. Trip details, on board, the ride leaves Union

    /// Take 2: Schedule two minutes before the story train (its bell is on from take 1), its Trip details open (the demo
    /// departure, moved onto the story train: "5:05 PM departs in 2 min", its platform, On time, then Boarding now about
    /// 2 s later), "I'm on board", and the ride takes the sheet's place; the train leaves Union about 14 s after that.
    @MainActor
    func testC_DetailsBoardRide() {
        let app = Film.app(mockTime: Film.mockTime(17, 2, 2), demoTrains: "departure")
        Film.mark("launch")
        app.launch()
        Film.mark("launched")

        let bell = storyBell(app)
        XCTAssertTrue(bell.waitForExistence(timeout: 60), "FILM MISSING story bell")
        let card = trainCard(app, of: bell)
        Film.info("story card frame \(card.frame) | \(card.label)")
        Film.mark("settled")
        Film.hold(5)

        // A real tap on the story train's card: in film runs with the demo departure on, the card opens the demo's train
        // (`RootView`'s `onOpenTrip`), whose clock starts at the tap. (`app.open` of the demo's link relaunches the app on
        // iOS 26, so its splash came instead of the sheet's rise.)
        tap(card, "card")
        let hero = app.descendants(matching: .any).matching(identifier: "trip.departure").firstMatch
        XCTAssertTrue(hero.waitForExistence(timeout: 20), "FILM MISSING trip.departure")
        Film.mark("sheet-up")
        Film.shot("C-details")
        Film.info("hero | \(hero.label)")
        // Boarding now comes 2 min before the train's time, 2.5 s after the tap; "I'm on board" about 2 s after that.
        let boarding = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label CONTAINS 'Boarding'"), object: hero)
        Film.info("boarding seen: \(XCTWaiter().wait(for: [boarding], timeout: 10) == .completed)")
        Film.mark("boarding")
        Film.info("hero boarding | \(hero.label)")
        Film.hold(0.6)

        tap(app.buttons["trip.onboard"], "onboard")
        let ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 20), "FILM MISSING trip.ride")
        Film.mark("ride-up")
        Film.info("ride | \(ride.label)")
        Film.hold(3)
        Film.shot("C-ride-start")
        Film.hold(31)
        Film.shot("C-ride-moving")
        Film.info("ride later | \(ride.label)")
        Film.mark("end")
    }

    // MARK: L, M. The Lock Screen card, start to stop (second film)

    /// Locks the simulator and wakes it on the Lock Screen.
    @MainActor
    private func lockAndWake() {
        XCUIDevice.shared.perform(NSSelectorFromString("pressLockButton"))
        Film.hold(1.2)
        XCUIDevice.shared.perform(NSSelectorFromString("pressLockButton"))
        Film.mark("lock-screen")
    }

    /// The first "N min" in a label.
    private func minutes(in label: String) -> Int? {
        guard let r = label.range(of: #"(\d+) min"#, options: .regularExpression) else { return nil }
        return Int(label[r].split(separator: " ")[0])
    }

    /// Every static text on SpringBoard's screen, read from one snapshot (no element can vanish between finding it and
    /// reading it, which fails the test).
    @MainActor
    private func lockTextList() -> [String] {
        guard let root = try? XCUIApplication(bundleIdentifier: "com.apple.springboard").snapshot() else { return [] }
        var out: [String] = []
        func walk(_ e: XCUIElementSnapshot) {
            if e.elementType == .staticText, !e.label.isEmpty { out.append(e.label) }
            e.children.forEach(walk)
        }
        walk(root)
        return out
    }

    /// The Lock Screen card's minutes ("8 min", "35 min"), if it shows them.
    @MainActor
    private func lockMinutesValue() -> Int? {
        lockTextList().first { $0.range(of: "^[0-9]+ min$", options: .regularExpression) != nil }.flatMap { minutes(in: $0) }
    }

    @MainActor
    private func lockTexts() -> String { lockTextList().joined(separator: " | ") }

    /// Answers iOS's "continue to allow Live Activities" question on the card, once per simulator.
    @MainActor
    private func allowLiveActivities() {
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Always Allow"]
        if allow.waitForExistence(timeout: 2.5) {
            allow.tap()
            Film.info("live activities: Always Allow tapped")
        }
    }

    /// Asks `record.sh` to set the status bar (and the Lock Screen's clock) to this time, 24-hour.
    static func clock(_ minutesAfterMidnight: Int) {
        print(String(format: "FILM CLOCK %d:%02d", minutesAfterMidnight / 60, minutesAfterMidnight % 60))
    }

    /// Follows the Lock Screen card for `seconds`, keeping the clock on the card's own time: the card's "N min" to
    /// `target` (minutes after midnight) sets the clock to target − N.
    @MainActor
    private func followLockCard(_ seconds: TimeInterval, target: Int, shots prefix: String) {
        var last: Int? = nil
        var lastTexts = ""
        let start = Date()
        var nextShot = 0.0
        while Date().timeIntervalSince(start) < seconds {
            let texts = lockTextList()
            let n = texts.first { $0.range(of: "^[0-9]+ min$", options: .regularExpression) != nil }.flatMap { minutes(in: $0) }
                ?? (texts.contains("Now") ? 0 : nil)
            if let n, n != last {
                last = n
                Self.clock(target - n)
                Film.info(String(format: "lock card +%.1f s | %d min", Date().timeIntervalSince(start), n))
            }
            let t = Date().timeIntervalSince(start)
            if t >= nextShot {
                Film.shot(String(format: "%@-%03.0f", prefix, t))
                let texts = lockTexts()
                if texts != lastTexts { Film.info(String(format: "lock texts +%.1f s | %@", t, texts)); lastTexts = texts }
                nextShot += 10
            }
            Film.hold(0.25)
        }
    }

    /// Take L: the story train's card on the Lock Screen before it leaves (its countdown and platform, then Boarding now),
    /// "I'm on board" in the app, and the ride's card. The demo departure starts 10 min before the train
    /// (`-film.demoLead 600`). The card does not count down while the screen is locked (the app is not in front), so the
    /// clock is set to the card's time before each look.
    @MainActor
    func testL_LockScreen() {
        let app = Film.app(mockTime: Film.mockTime(16, 54, 30), demoTrains: "departure",
                           extra: ["-film.demoLead", "600", "-film.dumpActivity", Film.platesFolder()])
        Film.mark("launch")
        app.launch()
        Film.mark("launched")
        let bell = storyBell(app)
        XCTAssertTrue(bell.waitForExistence(timeout: 60), "FILM MISSING story bell")
        let card = trainCard(app, of: bell)
        Film.hold(2)
        tap(card, "card")
        let hero = app.descendants(matching: .any).matching(identifier: "trip.departure").firstMatch
        XCTAssertTrue(hero.waitForExistence(timeout: 20), "FILM MISSING trip.departure")
        Film.mark("sheet-up")
        Film.hold(1.5)
        if let n = minutes(in: hero.label) { Self.clock(17 * 60 + 5 - n) }
        Film.info("hero | \(hero.label)")
        Film.hold(0.8)
        lockAndWake()
        allowLiveActivities()
        if let n = lockMinutesValue() { Self.clock(17 * 60 + 5 - n) }
        Film.hold(1)
        Film.info("lock texts | \(lockTexts())")
        Film.shot("L-departure")
        Film.hold(6)

        XCUIDevice.shared.press(.home)
        Film.hold(1.5)
        if !app.wait(for: .runningForeground, timeout: 2) { app.activate() }
        Film.mark("back-in-app")
        let boarding = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label CONTAINS 'Boarding'"), object: hero)
        Film.info("boarding seen: \(XCTWaiter().wait(for: [boarding], timeout: 60) == .completed)")
        Film.mark("boarding")
        Film.info("hero | \(hero.label)")
        Film.hold(2.5)
        if let n = minutes(in: hero.label) { Self.clock(17 * 60 + 5 - n) } else { Self.clock(17 * 60 + 5) }
        Film.hold(0.8)
        lockAndWake()
        if let n = lockMinutesValue() { Self.clock(17 * 60 + 5 - n) }
        Film.hold(1)
        Film.info("lock texts | \(lockTexts())")
        Film.shot("L-boarding")
        Film.hold(6)

        XCUIDevice.shared.press(.home)
        Film.hold(1.5)
        if !app.wait(for: .runningForeground, timeout: 2) { app.activate() }
        Film.mark("back-in-app-2")
        tap(app.buttons["trip.onboard"], "onboard")
        let ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 20), "FILM MISSING trip.ride")
        Film.mark("ride-up")
        Film.hold(2.5)
        if let n = minutes(in: ride.label) { Self.clock(17 * 60 + 41 - n) }
        Film.info("ride | \(ride.label)")
        Film.hold(0.8)
        lockAndWake()
        followLockCard(40, target: 17 * 60 + 41, shots: "L-ride")
        XCUIDevice.shared.press(.home)
        Film.hold(1.5)
        app.activate()
        Film.mark("end")
    }

    /// Take M: the demo ride (4 min before Port Credit, six times as fast) on the Lock Screen to the arrival at Clarkson:
    /// the card's countdown, the train moving along its stops, the one alert a minute out, and the arrival.
    @MainActor
    func testM_LockScreenArrival() {
        let app = Film.app(mockTime: Film.mockTime(17, 30, 0), demoTrains: "ride")
        Film.mark("launch")
        app.launch()
        Film.mark("launched")
        let ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 60), "FILM MISSING trip.ride")
        Film.mark("ride-up")
        Film.hold(2)
        if let n = minutes(in: ride.label) { Self.clock(17 * 60 + 41 - n) }
        Film.info("ride | \(ride.label)")
        Film.hold(0.8)
        lockAndWake()
        allowLiveActivities()
        followLockCard(150, target: 17 * 60 + 41, shots: "M-ride")
        XCUIDevice.shared.press(.home)
        Film.hold(1.5)
        app.activate()
        Film.mark("end")
    }

    // MARK: D. The ride to your stop

    /// Take 3: the demo ride on the story train from 4 min before Port Credit, six times as fast. It opens by itself at
    /// launch; about 47 s in the train leaves Port Credit and the hero turns to "Clarkson is next", about 110 s in it
    /// arrives, 5 s later the arrival wish rolls in, and the sheet closes itself about 20 s after the arrival.
    @MainActor
    func testD_RideToYourStop() {
        let app = Film.app(mockTime: Film.mockTime(17, 30, 0), demoTrains: "ride")
        Film.mark("launch")
        app.launch()
        Film.mark("launched")

        let ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 60), "FILM MISSING trip.ride")
        Film.mark("ride-up")
        for second in stride(from: 0, to: 140, by: 10) {
            Film.info("ride at +\(second) s | \(ride.exists ? ride.label : "gone")")
            if [0, 50, 110, 120].contains(second) { Film.shot("D-ride-\(second)") }
            Film.hold(10)
        }
        Film.mark("end")
    }

    /// Second film, option B: take C again, but the ride runs on to about 5:30 (the demo ride runs at 6× from the tap
    /// on "I'm on board"), so the train passes Exhibition, Mimico and Long Branch. The cut speeds it up.
    @MainActor
    func testN_RideSteps() {
        let app = Film.app(mockTime: Film.mockTime(17, 2, 2), demoTrains: "departure")
        Film.mark("launch")
        app.launch()
        Film.mark("launched")

        let bell = storyBell(app)
        XCTAssertTrue(bell.waitForExistence(timeout: 60), "FILM MISSING story bell")
        Film.hold(2)
        tap(trainCard(app, of: bell), "card")
        let hero = app.descendants(matching: .any).matching(identifier: "trip.departure").firstMatch
        XCTAssertTrue(hero.waitForExistence(timeout: 20), "FILM MISSING trip.departure")
        let boarding = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label CONTAINS 'Boarding'"), object: hero)
        Film.info("boarding seen: \(XCTWaiter().wait(for: [boarding], timeout: 10) == .completed)")
        Film.hold(0.6)

        tap(app.buttons["trip.onboard"], "onboard")
        let ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 20), "FILM MISSING trip.ride")
        Film.mark("ride-up")
        for second in stride(from: 0, to: 260, by: 10) {
            Film.info("ride at +\(second) s | \(ride.exists ? ride.label : "gone")")
            if [0, 60, 120, 180, 240].contains(second) { Film.shot("N-ride-\(second)") }
            Film.hold(10)
        }
        Film.mark("end")
    }

    // MARK: E. Settings and the features' pages

    /// Take 4: the Settings tab (its film plays one round), then the Lock Screen card's page for a full loop of its three
    /// steps, the Widgets page and Ride starts by itself.
    @MainActor
    func testE_FeaturePages() {
        let app = Film.app(mockTime: Film.mockTime(17, 42, 0))
        Film.mark("launch")
        app.launch()
        XCTAssertTrue(storyBell(app).waitForExistence(timeout: 60), "FILM MISSING story bell")
        Film.hold(3)

        tap(app.tabBars.buttons["Settings"], "settings-tab")
        Film.hold(6)
        Film.shot("E-settings")
        Film.hold(1)
        for feature in ["lock_card", "widgets", "auto_ride", "nearest_station"] {
            let row = app.descendants(matching: .any).matching(identifier: "settings.feature.\(feature)").firstMatch
            tap(row, "feature-\(feature)")
            let page = app.descendants(matching: .any).matching(identifier: "intro.\(feature)").firstMatch
            Film.info("page intro.\(feature) exists: \(page.waitForExistence(timeout: 10))")
            Film.mark("page-\(feature)")
            Film.hold(2)
            Film.shot("E-\(feature)")
            Film.hold(feature == "lock_card" ? 11 : 9)
            tap(app.buttons["settings.back"], "back-\(feature)")
            Film.hold(1.8)
        }
        Film.mark("end")
    }

    // MARK: F. My trains

    /// Not filmed: saves a second train, the morning one the other way (Clarkson to Union, Mon to Fri), so My trains shows
    /// a commute. It takes the third train still to leave at 7:00 AM.
    @MainActor
    func testF1_SaveMorningTrain() {
        let app = Film.app(route: Film.morningRoute, mockTime: Film.mockTime(7, 0, 0, dayOffset: 1))
        app.launch()
        let anyBell = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.bell.' AND label BEGINSWITH 'Alert for'")).firstMatch
        XCTAssertTrue(anyBell.waitForExistence(timeout: 120), "FILM MISSING morning bells")
        Film.hold(4)
        printCards(app)
        // Bells of trains still to leave are hittable below the Now line; take the first that is on screen and not on yet.
        let bells = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.bell.' AND label BEGINSWITH 'Alert for'")).allElementsBoundByIndex
        let window = app.windows.firstMatch.frame
        let onScreen = bells.filter { $0.frame.midY > window.height * 0.42 && $0.frame.midY < window.height * 0.86 }
        guard let bell = onScreen.first else {
            XCTFail("FILM MISSING a morning bell on screen")
            return
        }
        Film.info("morning bell \(bell.identifier) | \(bell.label)")
        tap(bell, "morning-bell")
        let action = app.buttons["alert.capsule.action"]
        XCTAssertTrue(action.waitForExistence(timeout: 15), "FILM MISSING capsule action")
        let actionFrame = action.frame
        Film.hold(0.4)
        tap(at: actionFrame, in: app, "morning-repeat")
        let days = app.staticTexts["alert.panel.days"]
        Film.info("day panel exists: \(days.waitForExistence(timeout: 15)) | \(days.exists ? days.label : "")")
        Film.hold(1.5)
        tap(app.buttons["alert.panel.done"], "morning-done")
        Film.hold(3)
        Film.shot("F1-morning-saved")
        Film.info("morning bell after | \(bell.label)")
    }

    /// Take 5: the next morning at Clarkson. Schedule (the morning direction), the My trains tab with the saved trains,
    /// then "See trains" on the first card lands on its train in Schedule.
    @MainActor
    func testF2_MyTrains() {
        // 7:00:30: the saved morning train (7:06 AM in the December timetable) still counts minutes on its card; from 7:05
        // it reads "Departing".
        let app = Film.app(route: Film.morningRoute, mockTime: Film.mockTime(7, 0, 30, dayOffset: 1))
        Film.mark("launch")
        app.launch()
        let anyCard = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.card.'")).firstMatch
        XCTAssertTrue(anyCard.waitForExistence(timeout: 120), "FILM MISSING morning cards")
        Film.mark("settled")
        Film.hold(6)

        tap(app.tabBars.buttons[MyTrainsCopy.tab], "mytrains-tab")
        let root = app.descendants(matching: .any).matching(identifier: "alerts.root").firstMatch
        Film.info("alerts.root exists: \(root.waitForExistence(timeout: 15))")
        Film.hold(2)
        for card in app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'alerts.card.'")).allElementsBoundByIndex {
            Film.info("my train \(card.identifier) | \(card.frame) | \(card.label)")
        }
        Film.shot("F-my-trains")
        Film.hold(6)
        let seeTrains = app.buttons.matching(identifier: "alerts.seeTrains").firstMatch
        tap(seeTrains, "see-trains")
        Film.hold(5)
        Film.shot("F-landed")
        Film.hold(1)
        Film.mark("end")
    }

    // MARK: G. Welcome

    /// Take 6: a first launch. The welcome (its picture draws itself), "Choose your line", Lakeshore West, Clarkson, and
    /// Schedule opens on the route with its first trains.
    @MainActor
    func testG_Welcome() {
        let app = Film.app(route: "", mockTime: Film.mockTime(17, 0, 2))
        Film.mark("launch")
        app.launch()
        Film.mark("launched")
        let choose = app.buttons["welcome.choose"]
        XCTAssertTrue(choose.waitForExistence(timeout: 60), "FILM MISSING welcome.choose")
        Film.mark("welcome")
        Film.hold(8)
        Film.shot("G-welcome")
        Film.hold(1)
        tap(choose, "choose")
        let line = app.buttons["welcome.line.LW"]
        XCTAssertTrue(line.waitForExistence(timeout: 15), "FILM MISSING welcome.line.LW")
        Film.hold(2)
        Film.shot("G-lines")
        Film.hold(0.5)
        tap(line, "line")
        let station = app.buttons["welcome.station.CL"]
        XCTAssertTrue(station.waitForExistence(timeout: 15), "FILM MISSING welcome.station.CL")
        Film.hold(2)
        Film.shot("G-stations")
        Film.hold(0.5)
        tap(station, "station")
        let from = app.buttons["schedule.from"]
        Film.info("schedule.from exists: \(from.waitForExistence(timeout: 30)) | \(from.exists ? String(describing: from.value) : "")")
        Film.hold(7)
        Film.mark("end")
    }

    // MARK: S. The App Store screenshots' stills (not filmed)

    /// The stills of the App Store screenshots, in one pass: every screen shows the story train on the same platform
    /// (`-film.stationPlatforms`: Union's pair on Schedule and My trains too) and the status bar's clock is on the moment
    /// the screen itself tells. Run with "norec" after `testZ_Cleanup` (no train saved yet), and run `testZ_Cleanup` again
    /// after it: it saves the story train and a morning train. Stills: `S-*`.
    @MainActor
    func testS_StoreStills() {
        let station = ["-film.stationPlatforms", "YES"]

        // 1. Monday 5:00 PM: Schedule, the bell's capsule, the days, the bell on, My trains with the one train.
        var app = Film.app(mockTime: Film.mockTime(17, 0, 2), extra: station)
        Self.clock(17 * 60)
        app.launch()
        var bell = storyBell(app)
        XCTAssertTrue(bell.waitForExistence(timeout: 120), "FILM MISSING story bell")
        Film.info("S story card | \(trainCard(app, of: bell).label)")
        Film.info("S story bell | \(bell.label)")
        Film.hold(6.5)
        printCards(app)
        Film.shot("S-schedule")
        // The capsule hides 5 s after the bell tap: one still, then Repeat at once.
        tap(bell, "bell")
        var action = app.buttons["alert.capsule.action"]
        XCTAssertTrue(action.waitForExistence(timeout: 15), "FILM MISSING capsule action")
        var actionFrame = action.frame
        Film.hold(0.7)
        Film.shot("S-bell-capsule")
        tap(at: actionFrame, in: app, "repeat")
        var days = app.staticTexts["alert.panel.days"]
        XCTAssertTrue(days.waitForExistence(timeout: 15), "FILM MISSING day panel")
        Film.info("S day panel | \(days.label)")
        Film.hold(1.7)
        Film.shot("S-day-panel")
        tap(app.buttons["alert.panel.done"], "done")
        Film.hold(3.5)
        Film.info("S story bell after | \(bell.label)")
        Film.shot("S-bell-on")
        tap(app.tabBars.buttons[MyTrainsCopy.tab], "mytrains-tab")
        var root = app.descendants(matching: .any).matching(identifier: "alerts.root").firstMatch
        Film.info("S alerts.root exists: \(root.waitForExistence(timeout: 15))")
        Film.hold(2.5)
        Film.shot("S-mytrains-one")
        app.terminate()

        // 2. The next morning, 7:00 AM at Clarkson: a morning train saved Mon to Fri, then My trains with both.
        app = Film.app(route: Film.morningRoute, mockTime: Film.mockTime(7, 0, 2, dayOffset: 1), extra: station)
        Self.clock(7 * 60)
        app.launch()
        let anyBell = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.bell.' AND label BEGINSWITH 'Alert for'")).firstMatch
        XCTAssertTrue(anyBell.waitForExistence(timeout: 120), "FILM MISSING morning bells")
        Film.hold(5)
        printCards(app)
        Film.shot("S-morning")
        let bells = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.bell.' AND label BEGINSWITH 'Alert for'")).allElementsBoundByIndex
        let window = app.windows.firstMatch.frame
        if let morningBell = bells.first(where: { $0.frame.midY > window.height * 0.42 && $0.frame.midY < window.height * 0.86 }) {
            Film.info("S morning bell \(morningBell.identifier) | \(morningBell.label)")
            tap(morningBell, "morning-bell")
            action = app.buttons["alert.capsule.action"]
            XCTAssertTrue(action.waitForExistence(timeout: 15), "FILM MISSING capsule action")
            actionFrame = action.frame
            Film.hold(0.4)
            tap(at: actionFrame, in: app, "morning-repeat")
            days = app.staticTexts["alert.panel.days"]
            Film.info("S day panel exists: \(days.waitForExistence(timeout: 15)) | \(days.exists ? days.label : "")")
            Film.hold(1.5)
            tap(app.buttons["alert.panel.done"], "morning-done")
            Film.hold(3.5)
            Film.shot("S-morning-saved")
        } else {
            XCTFail("FILM MISSING a morning bell on screen")
        }
        tap(app.tabBars.buttons[MyTrainsCopy.tab], "mytrains-tab")
        root = app.descendants(matching: .any).matching(identifier: "alerts.root").firstMatch
        Film.info("S alerts.root exists: \(root.waitForExistence(timeout: 15))")
        Film.hold(2.5)
        for card in app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'alerts.card.'")).allElementsBoundByIndex {
            Film.info("S my train (morning) \(card.identifier) | \(card.label)")
        }
        Film.shot("S-mytrains-am")
        app.terminate()

        // 3. Monday 5:00 PM again: My trains with both trains, the story train four minutes away.
        app = Film.app(mockTime: Film.mockTime(17, 0, 20), extra: station)
        Self.clock(17 * 60)
        app.launch()
        bell = storyBell(app)
        XCTAssertTrue(bell.waitForExistence(timeout: 120), "FILM MISSING story bell")
        Film.hold(5)
        tap(app.tabBars.buttons[MyTrainsCopy.tab], "mytrains-tab")
        root = app.descendants(matching: .any).matching(identifier: "alerts.root").firstMatch
        Film.info("S alerts.root exists: \(root.waitForExistence(timeout: 15))")
        Film.hold(2.5)
        for card in app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'alerts.card.'")).allElementsBoundByIndex {
            Film.info("S my train (evening) \(card.identifier) | \(card.label)")
        }
        Film.shot("S-mytrains-pm")
        app.terminate()

        // 4. Monday 5:02 PM: the story train's Trip details, Boarding now, on board, the ride leaving Union.
        app = Film.app(mockTime: Film.mockTime(17, 2, 2), demoTrains: "departure", extra: station)
        Self.clock(17 * 60 + 2)
        app.launch()
        bell = storyBell(app)
        XCTAssertTrue(bell.waitForExistence(timeout: 120), "FILM MISSING story bell")
        Film.hold(5)
        Film.info("S story card at 5:02 | \(trainCard(app, of: bell).label)")
        Film.shot("S-schedule-502")
        tap(trainCard(app, of: bell), "card")
        let hero = app.descendants(matching: .any).matching(identifier: "trip.departure").firstMatch
        XCTAssertTrue(hero.waitForExistence(timeout: 20), "FILM MISSING trip.departure")
        // The demo's clock runs ten times as fast from the tap: "2 min, On time" for about 2.5 s, then "1 min, Boarding
        // now" for about 6 s, so each still is taken as soon as its state is up.
        Film.shot("S-details")
        Film.info("S hero | \(hero.label)")
        let boarding = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label CONTAINS 'Boarding'"), object: hero)
        Film.info("S boarding seen: \(XCTWaiter().wait(for: [boarding], timeout: 20) == .completed)")
        Self.clock(17 * 60 + 4)
        Film.hold(1.0)
        Film.shot("S-boarding")
        Film.info("S hero boarding | \(hero.label)")
        tap(app.buttons["trip.onboard"], "onboard")
        var ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 20), "FILM MISSING trip.ride")
        Film.hold(2.5)
        rideStill("S-ride-start", ride)
        Film.hold(26)
        rideStill("S-ride-moving", ride)
        app.terminate()

        // 5. The ride from 4 min before Port Credit to Clarkson, six times as fast: mid ride, "Clarkson is next", the arrival.
        app = Film.app(mockTime: Film.mockTime(17, 30, 0), demoTrains: "ride", extra: station)
        Self.clock(17 * 60 + 30)
        app.launch()
        ride = app.descendants(matching: .any).matching(identifier: "trip.ride").firstMatch
        XCTAssertTrue(ride.waitForExistence(timeout: 60), "FILM MISSING trip.ride")
        Film.hold(2.5)
        rideStill("S-ride-far", ride)
        var sawNext = false
        var sawNextLater = false
        let start = Date()
        while Date().timeIntervalSince(start) < 150 {
            guard ride.exists else { break }
            let label = ride.label
            if label.contains("This is") {
                Self.clock(17 * 60 + 41)
                Film.hold(0.9)
                Film.info("S ride arrived | \(ride.exists ? ride.label : "gone")")
                Film.shot("S-ride-arrived")
                break
            }
            if label.contains("is next") {
                if !sawNext {
                    sawNext = true
                    rideStill("S-ride-next", ride)
                } else if !sawNextLater, let n = minutes(in: label), n <= 3 {
                    sawNextLater = true
                    rideStill("S-ride-next-3", ride)
                }
            }
            Film.hold(0.4)
        }
        Film.hold(1)
        app.terminate()
    }

    /// A still of the ride with the status bar's clock on the moment the ride's own minutes tell (the train reaches
    /// Clarkson at 5:41 PM): tries again when the minutes turn while the clock is being set.
    @MainActor
    private func rideStill(_ name: String, _ ride: XCUIElement) {
        for _ in 0..<4 {
            let before = ride.label
            guard let n = minutes(in: before) else { break }
            Self.clock(17 * 60 + 41 - n)
            Film.hold(0.9)
            if ride.label == before {
                Film.shot(name)
                Film.info("S \(name) | \(before)")
                return
            }
        }
        Film.shot(name)
        Film.info("S \(name) without a matched clock | \(ride.label)")
    }

    // MARK: Z. Cleanup (not filmed)

    /// Run last. Removes every saved train through its Trip details, so nothing of the film stays on the alert server.
    @MainActor
    func testZ_Cleanup() {
        let app = Film.app(mockTime: Film.mockTime(16, 55))
        app.launch()
        let anyCard = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.card.'")).firstMatch
        XCTAssertTrue(anyCard.waitForExistence(timeout: 120))
        tap(app.tabBars.buttons[MyTrainsCopy.tab], "cleanup-tab")
        let empty = app.descendants(matching: .any).matching(identifier: "alerts.empty").firstMatch
        for round in 0..<5 {
            Film.hold(2)
            // The empty tab shows next trains as cards too: tapping one would save it, so stop once the tab is empty.
            if empty.exists {
                Film.info("cleanup: no saved train left after \(round) removed")
                break
            }
            let saved = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'alerts.card.'")).firstMatch
            guard saved.waitForExistence(timeout: 6) else {
                Film.info("cleanup: no saved train left after \(round) removed")
                break
            }
            Film.info("cleanup: removing \(saved.identifier) | \(saved.label)")
            saved.tap()
            let myTrains = app.buttons["trip.myTrains"]
            guard myTrains.waitForExistence(timeout: 15) else {
                XCTFail("FILM MISSING trip.myTrains")
                break
            }
            myTrains.tap()
            let remove = app.buttons["trip.myTrain.remove"]
            guard remove.waitForExistence(timeout: 15) else {
                XCTFail("FILM MISSING trip.myTrain.remove")
                break
            }
            remove.tap()
            Film.hold(3)
            if app.buttons["trip.close"].exists { app.buttons["trip.close"].tap() }
        }
        Film.hold(2)
        Film.info("cleanup: empty tab shows: \(app.descendants(matching: .any).matching(identifier: "alerts.empty").firstMatch.exists)")
    }
}
