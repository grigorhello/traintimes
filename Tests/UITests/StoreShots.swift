import XCTest

/// App Store screenshots (branch only, never merged): stills of the real app on real GO data at the iPhone 17 Pro Max's
/// size, saved by `appstore/shoot.sh` through `Film.shot`. Each test opens one state the film's takes do not keep still.
final class StoreShots: XCTestCase {
    override func setUp() {
        continueAfterFailure = true
    }

    /// The film's app (`Film.app`) with another Live data choice and, unless asked for, no line notices.
    @MainActor
    private func app(_ mockTime: String, demoTrains: String = "off", live: String = "onTime", notices: Bool = false) -> XCUIApplication {
        let app = Film.app(mockTime: mockTime, demoTrains: demoTrains, extra: notices ? [] : ["-film.noNotices", "YES"])
        if let i = app.launchArguments.firstIndex(of: "-settings.mockLive") { app.launchArguments[i + 1] = live }
        return app
    }

    @MainActor
    private func waitForCards(_ app: XCUIApplication) {
        let card = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.card.'")).firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 60), "FILM MISSING cards")
        Film.hold(4)
        for c in app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'schedule.card.'")).allElementsBoundByIndex.prefix(6) {
            Film.info("card | \(c.label)")
        }
    }

    /// The evening's Schedule with Live data › Mixed: one train late, one cancelled, one skipping the stop, a line notice.
    @MainActor
    func testDelaysMixed() {
        let app = app(Film.mockTime(18, 0, 30), live: "mixed", notices: true)
        app.launch()
        waitForCards(app)
        Film.shot("S-delays-mixed")
        app.terminate()
    }

    /// Demo trains › Delays: the next train 9 min late and the one after it cancelled, the rest on time.
    @MainActor
    func testDelaysDemo() {
        let app = app(Film.mockTime(18, 0, 30), demoTrains: "delays", live: "off")
        app.launch()
        waitForCards(app)
        Film.shot("S-delays-demo")
        app.terminate()
    }

    /// The plain evening Schedule, the story train next with no notice: 5:00 PM.
    @MainActor
    func testSchedule() {
        let app = app(Film.mockTime(17, 0, 30))
        app.launch()
        waitForCards(app)
        Film.shot("S-schedule")
        app.terminate()
    }
}
