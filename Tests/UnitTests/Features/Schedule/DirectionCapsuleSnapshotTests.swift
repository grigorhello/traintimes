import SnapshotTesting
import SwiftUI
import XCTest
@testable import TrainTimes

/// Automatic direction's capsule on Schedule (TT-234, D116; boards 14 and 20 of the Route and stations canvas), above the
/// tab bar where a bell's capsule shows, light and dark: "Now from Union" with Undo over the turned route, Union to
/// Oakville, with the location arrow in the From ring's place (TT-235: board 14's last frame; Schedule is drawn at rest,
/// after the turn's motion); "Trains from Union?" with Switch over the route as it was; the line after Undo; and a
/// station name too long for the capsule's room, cut short so the words before it, the question mark and Switch still
/// show. The capsule's glass is off (`\.rendersGlass`), as in the other Schedule state snapshots.
///
/// Part 3 (TT-236): a quiet turn from the 9th on, with the arrow on From and no capsule (board 16). The one-time strip gave
/// way to the first turn's sheet (TT-265, D135, `DirectionIntroSnapshotTests`); its AUTO under the swap button's arrows
/// shows here over the turned route with the capsule, and after a Switch with none (board 26), and the sheet itself over
/// Schedule: the scrim, the line row and route card bright above it with AUTO, and the sheet at its last step (board 23).
///
/// The system glass tab bar under the capsule is left out (`keepingTop`): in dark it settles in one of two looks from run
/// to run, and failed testTurnedDark, testQuietTurnDark and testStripDark that way (TT-261).
final class DirectionCapsuleSnapshotTests: XCTestCase {
    /// The strip snapshots hung on CI twice after TT-256 (main on 4bb750a, PR #262; the host was killed with SIGTERM, which
    /// leaves no crash report) and passed on three other runs of the same code, with no cause found in the code. A test here
    /// takes a few seconds even on a slow runner, so one still running after 90 s aborts the host: the crash report carries
    /// every thread's stack, which `scripts/ci-test.sh` prints, and the run goes red in 90 s instead of 5 to 10 min.
    private var watchdog: DispatchSourceTimer?

    override func setUp() {
        super.setUp()
        let timer = DispatchSource.makeTimerSource(queue: .global())
        timer.schedule(deadline: .now() + 90)
        timer.setEventHandler { abort() }
        timer.resume()
        watchdog = timer
    }

    override func tearDown() {
        watchdog?.cancel()
        watchdog = nil
        super.tearDown()
    }

    @MainActor func testTurnedLight() async throws { try await snap(turned(), .turned(station: "Union"), .light) }
    @MainActor func testTurnedDark() async throws { try await snap(turned(), .turned(station: "Union"), .dark) }
    @MainActor func testAsksLight() async throws { try await snap(.loadedFixture(), .asks(station: "Union"), .light) }
    @MainActor func testAsksDark() async throws { try await snap(.loadedFixture(), .asks(station: "Union"), .dark) }
    @MainActor func testKeptLight() async throws { try await snap(.loadedFixture(), .kept, .light) }
    @MainActor func testKeptDark() async throws { try await snap(.loadedFixture(), .kept, .dark) }
    @MainActor func testLongNameLight() async throws { try await snap(longName(), .asks(station: Self.longShortName), .light) }
    @MainActor func testLongNameDark() async throws { try await snap(longName(), .asks(station: Self.longShortName), .dark) }
    @MainActor func testAutoMarkLight() async throws { try await snap(turned(), .turned(station: "Union"), auto: true, .light) }
    @MainActor func testAutoMarkDark() async throws { try await snap(turned(), .turned(station: "Union"), auto: true, .dark) }
    @MainActor func testAutoAfterSwitchLight() async throws { try await snap(turned(.switched), nil, auto: true, .light) }
    @MainActor func testAutoAfterSwitchDark() async throws { try await snap(turned(.switched), nil, auto: true, .dark) }
    @MainActor func testSheetOverScheduleLight() async throws { try await snapSheet(.light) }
    @MainActor func testSheetOverScheduleDark() async throws { try await snapSheet(.dark) }
    @MainActor func testQuietTurnLight() async throws { try await snap(turned(), nil, .light) }
    @MainActor func testQuietTurnDark() async throws { try await snap(turned(), nil, .dark) }

    /// The fixture list's longest station name, and what the capsule says of it ("Brampton Innovation District").
    private static let longStationName = "Brampton Innovation District GO"
    private static let longShortName = StationNames.short(longStationName)

    /// The app opened at Union and turned the route (`ScheduleViewModel.turn(_:while:)`), by itself or with Switch: Union
    /// to Oakville, with trains and the arrow on From.
    @MainActor
    private func turned(_ kind: RouteTurnKind = .byItself) async throws -> ScheduleViewModel {
        let fixtures = try FixtureScheduleRepository(bundle: Bundle(for: Self.self))
        let model = try await schedule(on: fixtures.route, fixtures: fixtures)
        await model.turn(kind)
        return model
    }

    /// Union to Brampton Innovation District GO on the Kitchener line: the capsule asks about the To station.
    @MainActor
    private func longName() async throws -> ScheduleViewModel {
        let fixtures = try FixtureScheduleRepository(bundle: Bundle(for: Self.self))
        let route = Route(
            from: fixtures.route.to, to: Station(id: "BR", name: Self.longStationName),
            line: Line(id: "KI", name: "Kitchener", colorHex: nil)
        )
        return try await schedule(on: route, fixtures: fixtures)
    }

    /// `route` with the fixture day's trains and live status on the fixture clock, already loaded. The fixture repository
    /// itself only runs Oakville to Union.
    @MainActor
    private func schedule(on route: Route, fixtures: FixtureScheduleRepository) async throws -> ScheduleViewModel {
        let trips = try await fixtures.trips(for: fixtures.route, on: fixtures.serviceDay)
        let live = try await fixtures.liveStatus(for: fixtures.route, on: fixtures.serviceDay)
        let repository = StubScheduleRepository(tripList: trips, live: live, stopList: [])
        let model = ScheduleViewModel(route: route, repository: repository, clock: FixedClock(now: fixtures.now))
        await model.loadIfNeeded()
        return model
    }

    /// Schedule in the shell, as the other Schedule snapshots draw it, with `capsule` up. The look is the one `RootView`
    /// makes and hands to Schedule, which follows each route chosen (`ScheduleViewModel.choices`): `RootView` sets it on
    /// its tabs, so a look put in the environment from outside would never reach Schedule. The capsule goes up after the
    /// first layout and is held, as under a finger, so its time cannot run out before the picture; a capsule already up
    /// when the snapshot first draws stands at rest. With `auto` the app has turned the route before (TT-265), so the swap
    /// button carries AUTO from the first layout; it shows only while Automatic direction reads on, so the look then reads
    /// a location that is allowed (the unit test host has no reader).
    @MainActor
    private func snap(
        _ schedule: ScheduleViewModel, _ capsule: DirectionCapsule.Kind?, auto: Bool = false, _ style: UIUserInterfaceStyle,
        testName: String = #function, line: UInt = #line
    ) throws {
        let store = DirectionStore(defaults: nil)
        store.earnMark()
        let root = auto
            ? RootView(
                schedule: schedule, settings: AppSettings(defaults: .ephemeral()),
                direction: DirectionDependencies(location: FakeDirectionLocation(), store: store)
            )
            : RootView(schedule: schedule, settings: AppSettings(defaults: .ephemeral()))
        let view = root.environment(\.rendersGlass, false)
        let look = try XCTUnwrap(schedule.choices as? DirectionLook, line: line)
        layOutOnce(view)
        XCTAssertEqual(look.showsMark, auto, line: line)
        if let capsule {
            look.capsule.show(capsule)
            look.capsule.hold(true)
        }
        assertSnapshot(
            of: view,
            as: .image(
                drawHierarchyInKeyWindow: true,
                precision: glassSnapshotPrecision,
                perceptualPrecision: 0.98,
                layout: .device(config: .iPhone17Pro),
                traits: UITraitCollection(userInterfaceStyle: style)
            ).keepingTop(Self.keptHeight).comparedAsRecorded,
            testName: testName,
            line: line
        )
    }

    /// Down to just under the capsule, whose body ends at 776 pt, above the tab bar's top at 791 pt.
    private static let keptHeight: CGFloat = 780

    /// The first turn's sheet over the turned route (TT-265, D135). A system sheet presented in the test host's window
    /// is not drawn in a fixed state, so Schedule presents none (`\.presentsIntroSheet`) and the test draws the sheet at
    /// the screen's bottom with its 38 pt corners, as iOS places it; it covers the tab bar, so the whole screen is kept.
    @MainActor
    private func snapSheet(_ style: UIUserInterfaceStyle, testName: String = #function, line: UInt = #line) async throws {
        let schedule = try await turned()
        let store = DirectionStore(defaults: nil)
        store.earnMark()
        let root = RootView(
            schedule: schedule, settings: AppSettings(defaults: .ephemeral()),
            direction: DirectionDependencies(location: FakeDirectionLocation(), store: store)
        )
        let look = try XCTUnwrap(schedule.choices as? DirectionLook, line: line)
        let route = try XCTUnwrap(schedule.route, line: line)
        let departs = ServiceDay(year: 2026, month: 11, day: 30).date(hour: 17, minute: 2)
        let intro = DirectionIntro(
            id: 1,
            stations: IntroStations(near: "Union", far: "Oakville", farKm: 32),
            next: DirectionIntro.NextTrain(station: "Union", departs: departs),
            session: FeatureIntroSession(feature: .nearestStation, source: .firstTurn, step: 2, loops: false, outcome: .dismissed)
        )
        look.showIntro(intro, over: route)
        let view = root
            .overlay(alignment: .bottom) {
                DirectionIntroSheet(look: look, intro: intro, now: departs.addingTimeInterval(-11 * 60))
                    .frame(height: DirectionIntroSheet.height)
                    .background(TTColor.canvas)
                    .clipShape(UnevenRoundedRectangle(topLeadingRadius: 38, topTrailingRadius: 38, style: .continuous))
                    .environment(\.timeFormatter, TimeFormatter(format: .twelveHour))
                    .ignoresSafeArea(edges: .bottom)
            }
            .environment(\.rendersGlass, false)
            .environment(\.presentsIntroSheet, false)
        layOutOnce(view)
        XCTAssertNotNil(look.intro, line: line)
        XCTAssertTrue(look.showsMark, line: line)
        assertSnapshot(
            of: view,
            as: .image(
                drawHierarchyInKeyWindow: true,
                precision: glassSnapshotPrecision,
                perceptualPrecision: glassPerceptualPrecision(style),
                layout: .device(config: .iPhone17Pro),
                traits: UITraitCollection(userInterfaceStyle: style)
            ).comparedAsRecorded,
            testName: testName,
            line: line
        )
    }
}
