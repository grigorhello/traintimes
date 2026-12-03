import XCTest
@testable import TrainTimes

/// TT-266: the notices a rider sees are one per notice, only those about the line or the route's own two stations, and
/// none reported more than 30 days ago (`LineNotice.shown`).
final class LineNoticeRuleTests: XCTestCase {
    private let now = ServiceDay(year: 2026, month: 12, day: 2).date(hour: 22, minute: 9)
    private let route = Route(
        from: Station(id: "UN", name: "Union Station GO"),
        to: Station(id: "OA", name: "Oakville GO"),
        line: Line(id: "LW", name: "Lakeshore West", colorHex: "#98002e")
    )

    private func notice(
        _ id: String, _ text: String = "Dec. 5-6: Service adjustments", details: String? = nil, daysAgo: Double = 1,
        stations: Set<String> = []
    ) -> LineNotice {
        LineNotice(
            id: id, lineName: "Lakeshore West", text: text, details: details,
            reportedAt: now.addingTimeInterval(-daysAgo * 24 * 3600), stations: stations
        )
    }

    func testTheSameNoticeShowsOnce() {
        let shown = LineNotice.shown([
            notice("1", details: "No trains between Aldershot GO and Union Station. No service at Mimico GO."),
            notice("2", "Elevator out of service", stations: ["OA"]),
            notice("3", "DEC. 5-6: Service  adjustments", details: "No trains between Aldershot GO and Union Station.No service at Mimico GO."),
            notice("2", "Elevator out of service", stations: ["OA"]),
        ], on: route, now: now)
        XCTAssertEqual(shown.map(\.id), ["1", "2"], "Copies by text (case and spaces ignored) and by id are merged, in order")
        XCTAssertEqual(shown.first?.allIds, ["1", "3"])
        XCTAssertEqual(shown.last?.allIds, ["2"])
    }

    func testTheSameHeadlineWithOtherTextStaysTwo() {
        let shown = LineNotice.shown([
            notice("534260", "Lakeshore West Service Adjustments Dec. 5-6", details: "GO train service is adjusted.", stations: ["OA"]),
            notice("534261", "Lakeshore West Service Adjustments Dec. 5-6", details: "There is no GO train service at this station.", stations: ["UN"]),
        ], on: route, now: now)
        XCTAssertEqual(shown.map(\.id), ["534260", "534261"])
    }

    func testOnlyTheRoutesOwnStations() {
        let shown = LineNotice.shown([
            notice("line"),
            notice("from", "Street level access", stations: ["UN"]),
            notice("to", "Elevator out of service", stations: ["OA", "BU"]),
            notice("passed", "Pedestrian Bridge Closed", stations: ["EX"]),
            notice("elsewhere", "Platform repairs", stations: ["WR"]),
        ], on: route, now: now)
        XCTAssertEqual(shown.map(\.id), ["line", "from", "to"], "A station the train only passes, or another one, is not the rider's")
    }

    func testANoticeOlderThanThirtyDaysRests() {
        let shown = LineNotice.shown([
            notice("old", "Street level access after station hours", daysAgo: 344, stations: ["UN"]),
            notice("month", "Elevator out of service", daysAgo: 31),
            notice("recent", "Parking garage rehabilitation", daysAgo: 29),
        ], on: route, now: now)
        XCTAssertEqual(shown.map(\.id), ["recent"])
    }
}
