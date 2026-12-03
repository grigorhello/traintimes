import XCTest
@testable import TrainTimes

/// TT-132: the Notice chip follows today's notices for the route's line; dismissing one hides it, after a
/// relaunch too, until a notice with a new id arrives (D37). The feed is the replay of the Alerts samples
/// (`LineNoticeReplayTests`).
final class ScheduleLineNoticeTests: XCTestCase {
    private let monday = ServiceDay(year: 2026, month: 11, day: 9)

    @MainActor
    private func loadedModel(
        _ alerts: FeedReplay, clock: TestClock, defaults: UserDefaults, from: Station = Station(id: "OA", name: "Oakville GO")
    ) async throws -> ScheduleViewModel {
        let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }
        let route = Route(
            from: from,
            to: Station(id: "UN", name: "Union Station GO"),
            line: Line(id: "LW", name: "Lakeshore West", colorHex: "#98002e")
        )
        let model = ScheduleViewModel(
            route: route,
            repository: try GTFSScheduleRepository.replaying(nil, alerts: alerts, clock: clock, directory: directory),
            clock: clock,
            dismissedNotices: DismissedNotices(defaults: defaults)
        )
        await model.loadIfNeeded()
        return model
    }

    @MainActor
    func testDismissingHidesTheNoticeUntilANewIdArrives() async throws {
        let clock = TestClock(now: monday.date(hour: 7, minute: 2).addingTimeInterval(30))
        let alerts = try FeedReplay("alerts-0702")
        let defaults = UserDefaults.ephemeral()
        // LW-1001 names Port Credit, so it shows on a route from there (TT-266).
        let portCredit = Station(id: "PO", name: "Port Credit GO")
        let model = try await loadedModel(alerts, clock: clock, defaults: defaults, from: portCredit)
        XCTAssertEqual(model.lineNotices.map(\.id), ["LW-1001"])
        XCTAssertFalse(model.departures.contains { if case .cancelled = $0.status { true } else { false } })
        let row = try XCTUnwrap(model.noticeRows(TimeFormatter(format: .twelveHour)).first)
        XCTAssertEqual(row.title, "Lakeshore West notice")
        XCTAssertEqual(row.reported, "Reported at 7:00 AM")

        model.dismissNotice("LW-1001")
        XCTAssertTrue(model.lineNotices.isEmpty)
        await model.refresh()
        XCTAssertTrue(model.lineNotices.isEmpty, "Still in the feed, still dismissed")

        let relaunched = try await loadedModel(alerts, clock: clock, defaults: defaults, from: portCredit)
        XCTAssertTrue(relaunched.lineNotices.isEmpty, "Dismissed on device, so a relaunch keeps it hidden")

        try await alerts.serve("alerts-0705")
        clock.advance(minutes: 3)
        await relaunched.refresh()
        XCTAssertEqual(relaunched.lineNotices.map(\.id), ["LW-1002"], "A new notice id shows again")
    }

    /// TT-266: GO's December feed (`alerts-go-dec.pb`) on a Mimico to Union route: the line-wide notice and Mimico's copy
    /// of it are one card, and dismissing it keeps both copies hidden after a refresh and a relaunch. On Oakville to Union
    /// the chip counts only the line's notices and Oakville's.
    @MainActor
    func testCopiesOfANoticeAreOneAndDismissTogether() async throws {
        let clock = TestClock(now: monday.date(hour: 7, minute: 2).addingTimeInterval(30))
        let alerts = try FeedReplay("alerts-go-dec")
        let defaults = UserDefaults.ephemeral()
        let mimico = Station(id: "MI", name: "Mimico GO")
        let model = try await loadedModel(alerts, clock: clock, defaults: defaults, from: mimico)
        XCTAssertEqual(model.lineNotices.map(\.allIds), [["533640", "533642"], ["535232"]])
        XCTAssertEqual(model.noticeRows(TimeFormatter(format: .twelveHour)).map(\.title), ["Lakeshore West notice", "Lakeshore West notice"])

        model.dismissNotice("533640")
        XCTAssertEqual(model.lineNotices.map(\.id), ["535232"])
        await model.refresh()
        XCTAssertEqual(model.lineNotices.map(\.id), ["535232"], "Neither copy comes back")
        let relaunched = try await loadedModel(alerts, clock: clock, defaults: defaults, from: mimico)
        XCTAssertEqual(relaunched.lineNotices.map(\.id), ["535232"])

        let oakville = try await loadedModel(alerts, clock: clock, defaults: .ephemeral())
        XCTAssertEqual(oakville.lineNotices.map(\.id), ["533640", "534261", "535232"])
    }

    /// Another day shows scheduled times only, with no notice.
    @MainActor
    func testAnotherDayHasNoNotice() async throws {
        let model = try await ScheduleViewModel.loadedFixture(.delayed)
        XCTAssertEqual(model.lineNotices.count, 1)
        await model.select(model.days[1])
        XCTAssertTrue(model.lineNotices.isEmpty)
        // The Alerts tab and its notice sheet still list today's notice (TT-143).
        XCTAssertEqual(model.todayNotices.count, 1)
        XCTAssertEqual(model.noticeRows(TimeFormatter(format: .twelveHour)).count, 1)
        await model.backToNow()
        XCTAssertEqual(model.lineNotices.count, 1)
        XCTAssertEqual(model.todayNotices, model.lineNotices)
    }

    /// GO's notices start when they were posted (D91): one from another day says the day too.
    @MainActor
    func testANoticeFromAnotherDaySaysTheDay() async throws {
        let clock = TestClock(now: monday.date(hour: 7, minute: 2).addingTimeInterval(30))
        let model = try await loadedModel(FeedReplay("alerts-go-real"), clock: clock, defaults: .ephemeral())
        XCTAssertEqual(
            model.noticeRows(TimeFormatter(format: .twelveHour)).map(\.reported),
            ["Reported Nov 7 at 1:57 PM", "Reported at 6:40 AM"]
        )
        XCTAssertEqual(model.noticeRows(TimeFormatter(format: .twentyFourHour)).first?.reported, "Reported Nov 7 at 13:57")
        XCTAssertFalse(model.departures.contains { if case .cancelled = $0.status { true } else { false } })
    }
}
