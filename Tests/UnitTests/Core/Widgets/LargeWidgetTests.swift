import XCTest
@testable import TrainTimes

/// The large Departures widget and the second route (TT-258, D132; boards "Commute first" 2, 6 and 8): My trains as the
/// four soonest saved trains under their routes with their days and "+2 more", a route with the way back or another route
/// beside it, and the medium's two-route rows. Wed Nov 11, 2026, 12-hour clock (`WidgetFixtures`).
final class LargeWidgetTests: XCTestCase {
    private func at(_ hour: Int, _ minute: Int, on day: ServiceDay = WidgetFixtures.day) -> Date {
        WidgetFixtures.at(hour, minute, on: day)
    }

    // MARK: - My trains, large

    /// 7:47 AM Wednesday: the 7:58 and Thursday's 7:28 to Union, the 5:13 PM and Friday's 5:43 PM home; the weekend's two
    /// Lakeshore East trains are counted, the soonest named.
    func testMyTrainsListsTheFourSoonestSavedTrainsUnderTheirRoutes() throws {
        let entry = WidgetFixtures.mine(at(7, 47), file: WidgetFixtures.largeFile())
        let content = LargeContent(entry)
        guard case .sections(let sections, let title, let more) = content.body else { return XCTFail("Expected sections") }
        XCTAssertTrue(title)
        XCTAssertEqual(sections.map(\.header.from), ["Oakville", "Union"])
        XCTAssertEqual(sections.map(\.header.to), ["Union", "Oakville"])
        XCTAssertEqual(sections[0].rows.map(\.time.full), ["7:58 AM", "7:28 AM"])
        XCTAssertEqual(sections[1].rows.map(\.time.full), ["5:13 PM", "5:43 PM"])
        XCTAssertEqual(sections[0].rows.map(\.arrival), ["8:38", "8:08"])

        // The soonest leads, in the accent; the others say their day.
        let rows = sections.flatMap(\.rows)
        XCTAssertEqual(rows.map(\.isLead), [true, false, false, false])
        XCTAssertEqual(rows.map(\.when), [.countdown("11 min"), .day("Tomorrow"), .day("Today"), .day("Fri")])

        // Each with its alert's days, as the Alerts tab's card.
        XCTAssertEqual(rows.compactMap(\.days?.words), ["Mon to Fri", "Tue and Thu", "Mon to Fri", "Every Fri"])
        XCTAssertEqual(rows[1].days?.dots, [.off, .on, .off, .on, .off, .off, .off])

        XCTAssertEqual(more, LargeContent.More(count: "+2 more", detail: "Lakeshore East, Sat"))
        XCTAssertEqual(content.link, entry.tagged(WidgetLink.alerts(), from: .large))
        XCTAssertEqual(WidgetLink.widget(of: rows[0].link), .large)
    }

    /// Friday evening with Tuesday in the file: Saturday's and Sunday's trains to Pickering and Monday's 7:58 fit; Monday's
    /// 5:13 PM would open a third route with no room left beside "+2 more", so it is counted and nothing after it jumps ahead.
    func testAThirdRouteTakesARowsPlace() throws {
        let friday = WidgetFixtures.day.adding(days: 2)
        let content = LargeContent(WidgetFixtures.mine(at(19, 0, on: friday), file: WidgetFixtures.largeFile(days: 7)))
        guard case .sections(let sections, _, let more) = content.body else { return XCTFail("Expected sections") }
        XCTAssertEqual(sections.map(\.header.to), ["Pickering", "Union"])
        XCTAssertEqual(sections.map(\.rows.count), [2, 1])
        XCTAssertEqual(sections.flatMap(\.rows).map(\.when), [.day("Tomorrow"), .day("Sun"), .day("Mon")])
        XCTAssertEqual(more, LargeContent.More(count: "+2 more", detail: "Lakeshore West, Mon"))
    }

    /// The file ends on Monday, so Monday's 5:13 PM is the last saved train: no "+1 more" follows it, and it takes that
    /// line's room, so all four trains show on their three routes.
    func testTheLastSavedTrainTakesTheMoreLinesRoom() throws {
        let friday = WidgetFixtures.day.adding(days: 2)
        let content = LargeContent(WidgetFixtures.mine(at(19, 0, on: friday), file: WidgetFixtures.largeFile()))
        guard case .sections(let sections, true, nil) = content.body else { return XCTFail("Expected sections, no more line") }
        XCTAssertEqual(sections.map(\.header.to), ["Pickering", "Union", "Oakville"])
        XCTAssertEqual(sections.map(\.rows.count), [2, 1, 1])
    }

    /// Two saved trains: both, no "+ more".
    func testFewSavedTrainsHaveNoMoreLine() {
        let content = LargeContent(WidgetFixtures.mine(at(7, 47), file: WidgetFixtures.commuteFile(writesDays: true)))
        guard case .sections(let sections, true, nil) = content.body else { return XCTFail("Expected sections, no more line") }
        XCTAssertEqual(sections.flatMap(\.rows).map(\.time.full), ["7:58 AM", "5:13 PM"])
    }

    /// A file from before TT-258 has no days: the rows draw without them.
    func testAFileWithoutDaysHasNoDaysRow() {
        let content = LargeContent(WidgetFixtures.mine(at(7, 47)))
        guard case .sections(let sections, _, _) = content.body else { return XCTFail("Expected sections") }
        XCTAssertTrue(sections.flatMap(\.rows).allSatisfy { $0.days == nil })
    }

    /// A one-day alert's own day is a ring; a Repeat alert's days are lit from Monday.
    func testDaysDots() {
        let once = LargeContent.Days(WidgetFile.SavedDays(id: "a", weekdays: [], onceDay: 4, words: "Once"))
        XCTAssertEqual(once.dots, [.off, .off, .off, .ring, .off, .off, .off])
        XCTAssertEqual(once.words, "Once")
        let weekend = LargeContent.Days(WidgetFile.SavedDays(id: "b", weekdays: [6, 7], onceDay: nil, words: "Sat and Sun"))
        XCTAssertEqual(weekend.dots, [.off, .off, .off, .off, .off, .on, .on])
    }

    /// The builder hands each saved train its alert's days by id.
    func testSavedTrainsCarryTheirDays() throws {
        guard case .myTrains(let mine) = WidgetFixtures.mine(at(7, 47), file: WidgetFixtures.largeFile()).state else {
            return XCTFail("Expected My trains")
        }
        XCTAssertEqual(mine.saved.map(\.days?.id), ["alert-07:58", "alert-17:13", "alert-07:28", "alert-17:43", "alert-LE-09:13", "alert-LE-10:13"])
    }

    // MARK: - A second route

    /// The way back: the widget's route on top in the morning, the way back on top from 12 PM.
    func testTheWayBackGoesOnTopFromNoon() throws {
        func order(_ date: Date) -> [String] {
            guard case .pair(let pair) = WidgetFixtures.pair(date).state else { return [] }
            return pair.ways.map { "\($0.header.from.id)>\($0.header.to.id)" }
        }
        XCTAssertEqual(order(at(7, 47)), ["OA>UN", "UN>OA"])
        XCTAssertEqual(order(at(11, 59)), ["OA>UN", "UN>OA"])
        XCTAssertEqual(order(at(12, 0)), ["UN>OA", "OA>UN"])
    }

    /// Another route keeps its order all day.
    func testAnotherRouteKeepsItsOrder() {
        let other = WidgetFile.RouteKey(fromId: "UN", toId: "PIN")
        for date in [at(7, 0), at(15, 0)] {
            guard case .pair(let pair) = WidgetFixtures.pair(date, second: .route(other), file: WidgetFixtures.largeFile()).state else {
                return XCTFail("Expected a pair")
            }
            XCTAssertEqual(pair.ways.map(\.header.to.id), ["UN", "PIN"])
        }
    }

    /// Another route not in the file yet, or the same as the first: the widget's route alone.
    func testAMissingOrSameSecondRouteShowsOneRoute() {
        let missing = WidgetFixtures.pair(at(7, 47), second: .route(WidgetFile.RouteKey(fromId: "UN", toId: "PIN")))
        guard case .trains = missing.state else { return XCTFail("Expected one route") }
        let same = WidgetFixtures.pair(at(7, 47), second: .route(WidgetFixtures.route))
        guard case .trains = same.state else { return XCTFail("Expected one route") }
        // Nothing: as before.
        guard case .trains = WidgetFixtures.pair(at(7, 47), second: nil).state else { return XCTFail("Expected one route") }
    }

    /// Each direction's trains still to come, the next day's after tonight's last; a direction with none left drops out.
    func testPairTrains() throws {
        guard case .pair(let pair) = WidgetFixtures.pair(at(7, 47)).state else { return XCTFail("Expected a pair") }
        XCTAssertEqual(pair.ways[0].trains.prefix(3).map(\.key.tripId), ["LW-0758", "LW-0806", "LW-0828"])
        XCTAssertEqual(pair.ways[1].trains.prefix(3).map(\.key.tripId), ["LW-1643", "LW-1713", "LW-1743"])
        XCTAssertTrue(pair.ways.allSatisfy { $0.trains.count <= WidgetEntryBuilder.aheadCount })
    }

    /// A day of two routes stays well under the archive iOS keeps (D117: about 150 entries).
    func testAPairTimelineStaysSmall() {
        for hour in [5, 7, 12, 16, 22] {
            let timeline = WidgetEntryBuilder.timeline(
                file: WidgetFixtures.commuteFile(), route: WidgetFixtures.route, turnsAround: true, mode: .route, second: .wayBack,
                now: at(hour, 0)
            )
            XCTAssertLessThan(timeline.entries.count, 150, "at \(hour):00")
            XCTAssertFalse(timeline.entries.isEmpty)
        }
    }

    /// The large with a second route: each direction's next three, no title, no days; the first leads, every route row
    /// counts down through its own day.
    func testLargePairRows() throws {
        let entry = WidgetFixtures.pair(at(7, 47))
        let content = LargeContent(entry)
        guard case .sections(let sections, false, nil) = content.body else { return XCTFail("Expected sections, no title") }
        XCTAssertEqual(sections.map(\.rows.count), [3, 3])
        XCTAssertEqual(sections[0].rows.map(\.time.full), ["7:58 AM", "8:06 AM", "8:28 AM"])
        XCTAssertEqual(sections[1].rows.map(\.time.full), ["4:43 PM", "5:13 PM", "5:43 PM"])
        XCTAssertEqual(sections.flatMap(\.rows).map(\.isLead), [true, false, false, false, false, false])
        XCTAssertEqual(sections[1].rows[0].when, .countdown("8 h 56 min"))
        XCTAssertTrue(sections.flatMap(\.rows).allSatisfy { $0.days == nil })
        XCTAssertEqual(content.link, entry.routeLink(from: .large))
    }

    /// The large with one route: its next six.
    func testLargeOneRoute() throws {
        let entry = WidgetFixtures.pair(at(7, 47), second: nil)
        guard case .sections(let sections, false, nil) = LargeContent(entry).body else { return XCTFail("Expected sections") }
        XCTAssertEqual(sections.count, 1)
        XCTAssertEqual(sections[0].rows.count, 6)
        XCTAssertEqual(sections[0].rows.prefix(4).map(\.time.full), ["7:58 AM", "8:06 AM", "8:28 AM", "8:58 AM"])
        XCTAssertEqual(sections[0].rows[4].when, .day("Tomorrow"))
    }

    func testLargeMessage() {
        guard case .message(nil, let message) = LargeContent(WidgetFixtures.noRoute).body else { return XCTFail("Expected a message") }
        XCTAssertEqual(message.title, String(localized: "widget.no_route.title"))
    }

    // MARK: - Medium

    /// The medium with a second route: a row per direction, each the next train and the next two that day in the arrival's
    /// place; no bell.
    func testMediumPairRows() throws {
        let content = DeparturesContent(WidgetFixtures.pair(at(7, 47)))
        guard case .rows(let rows) = content.body, case .row(let second)? = rows.second else { return XCTFail("Expected two rows") }
        XCTAssertEqual(rows.first.time.full, "7:58 AM")
        XCTAssertEqual(rows.first.nextTimes, ["8:06", "8:28"])
        XCTAssertEqual(rows.first.when, .countdown("11 min"))
        XCTAssertTrue(rows.first.isLead)
        XCTAssertEqual(second.header.from, "Union")
        XCTAssertEqual(second.time.full, "4:43 PM")
        XCTAssertEqual(second.nextTimes, ["5:13", "5:43"])
        XCTAssertFalse(second.isLead)
        XCTAssertFalse(rows.first.isSaved || second.isSaved)
    }

    /// The day's last trains: only the ones left that day beside the row.
    func testMediumPairRowKeepsToItsDay() throws {
        guard case .rows(let rows) = DeparturesContent(WidgetFixtures.pair(at(17, 50))).body else { return XCTFail("Expected rows") }
        XCTAssertEqual(rows.first.time.full, "6:13 PM")
        XCTAssertEqual(rows.first.nextTimes, [])
    }

    /// A route's last train of the day: tomorrow's first in the lower half rather than nothing (ticket A's handoff).
    func testMediumLastTrainShowsTheFirstTomorrow() throws {
        guard case .rows(let rows) = DeparturesContent(WidgetFixtures.lastTrain).body else { return XCTFail("Expected rows") }
        guard case .first(let first)? = rows.second else { return XCTFail("Expected the first train") }
        XCTAssertEqual(first.time, "5:43 AM")
        // With trains after it that day, "Next" as before.
        guard case .rows(let more) = DeparturesContent(WidgetFixtures.oneLater).body, case .next(let later)? = more.second else {
            return XCTFail("Expected Next")
        }
        XCTAssertEqual(later.map(\.time), ["11:47"])
    }
}
