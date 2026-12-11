import SnapshotTesting
import SwiftUI
import XCTest
@testable import TrainTimes

/// Trip details against the Trip details canvas's boards 1 to 10 (TT-274, D142), light and dark: one layout for every train,
/// the top card, the fact lines, the stops card and My trains at the foot (the bell beside "I’m on board", or the wide
/// button), and the My train sheet on its own. The sheet content is drawn on its own in the key window; the system draws
/// the grabber.
final class TripDetailsSnapshotTests: XCTestCase {
    /// Board 1: the next train in My trains, Mon to Fri, 11 min out: "I’m on board" with the green bell beside it.
    @MainActor func testNextSavedLight() async throws { snap(try await alerted(.repeating), .light) }
    @MainActor func testNextSavedDark() async throws { snap(try await alerted(.repeating), .dark) }
    /// Board 2: the same train not in My trains: the empty bell.
    @MainActor func testNextLight() async throws { snap(try await next(), .light) }
    @MainActor func testNextDark() async throws { snap(try await next(), .dark) }
    /// Board 3: a later train, the 7:58 AM express on the timetable only: "Departs at", the bolt, the Express line and the
    /// wide "Add to My trains".
    @MainActor func testLaterLight() async throws { snap(try await .timetableOnlyFixture(), .light) }
    @MainActor func testLaterDark() async throws { snap(try await .timetableOnlyFixture(), .dark) }
    @MainActor func testOnTimeLight() async throws { snap(try await .loadedFixture(), .light) }
    @MainActor func testOnTimeDark() async throws { snap(try await .loadedFixture(), .dark) }
    /// Board 6: 9 min late, in My trains today: the struck time before the kicker, every stop's expected time over the
    /// struck scheduled one.
    @MainActor func testDelayedLight() async throws { snap(try await .loadedFixture(.delayed, hasAlert: true), .light) }
    @MainActor func testDelayedDark() async throws { snap(try await .loadedFixture(.delayed, hasAlert: true), .dark) }
    /// A later train 9 min late: "~~7:58 AM~~ departs at" over 8:07 AM.
    @MainActor func testLaterDelayedLight() async throws { snap(try await .laterDelayedFixture(), .light) }
    @MainActor func testLaterDelayedDark() async throws { snap(try await .laterDelayedFixture(), .dark) }
    /// Board 7: the 7:32 AM train standing at Platform 2, 8 min before it leaves: "Boarding now", the pill filled.
    @MainActor func testBoardingLight() async throws { snap(try await boarding(), .light) }
    @MainActor func testBoardingDark() async throws { snap(try await boarding(), .dark) }
    /// Board 8: left at 7:43 AM: the time over a grey "Departed", the rows grey.
    @MainActor func testDepartedLight() async throws { snap(try await .departedFixture(), .light) }
    @MainActor func testDepartedDark() async throws { snap(try await .departedFixture(), .dark) }
    /// Board 9: cancelled: the struck time, "Cancelled", "Next train 7:58 AM", no facts and no button.
    @MainActor func testCancelledLight() async throws { snap(try await .loadedFixture(.cancelled), .light) }
    @MainActor func testCancelledDark() async throws { snap(try await .loadedFixture(.cancelled), .dark) }
    /// An express from Clarkson in My trains Mon to Fri: the bolt, "Skips 4 stations", the wide button with the days.
    @MainActor func testExpressLight() async throws { snap(try await express(), .light) }
    @MainActor func testExpressDark() async throws { snap(try await express(), .dark) }
    /// The express 9 min late, stopping at Long Branch: late rows of 56 pt and two skipped stretches.
    @MainActor func testExpressLateLight() async throws { snap(try await .expressFixture(late: 9, extraStops: true), .light) }
    @MainActor func testExpressLateDark() async throws { snap(try await .expressFixture(late: 9, extraStops: true), .dark) }
    /// 12 stations, folded: the first, the next, "8 more stops", the one before the last, the last.
    /// TT-275 (D143): a midday train GO allows bikes on, calling at Long Branch and Mimico, which have no step-free access.
    @MainActor func testBikesAndStepFreeLight() async throws { snap(try await .amenitiesFixture(), .light) }
    @MainActor func testBikesAndStepFreeDark() async throws { snap(try await .amenitiesFixture(), .dark) }

    /// TT-275: a rush hour express, "Express" then the struck bicycle and "No bikes" on the first fact line.
    @MainActor func testNoBikesLight() async throws { snap(try await .expressFixture(bikes: .notAllowed), .light) }
    @MainActor func testNoBikesDark() async throws { snap(try await .expressFixture(bikes: .notAllowed), .dark) }

    @MainActor func testLongFoldedLight() async throws { snap(try await .longTripFixture(), .light) }
    @MainActor func testLongFoldedDark() async throws { snap(try await .longTripFixture(), .dark) }
    /// The long trip after it left (7:10 AM), opened, scrolled to its end.
    @MainActor func testEndLight() async throws {
        snap(try await .longTripFixture(hour: 7, minute: 10), .light, startsAtEnd: true, stopsOpen: true)
    }
    @MainActor func testEndDark() async throws {
        snap(try await .longTripFixture(hour: 7, minute: 10), .dark, startsAtEnd: true, stopsOpen: true)
    }
    /// TT-246 (D123): 3:31 AM, the 7:32 AM train 241 min away: the number in hours, "4 h 1 min".
    @MainActor func testLongWaitLight() async throws { snap(try await .loadedFixture(minutesLater: -230), .light) }
    @MainActor func testLongWaitDark() async throws { snap(try await .loadedFixture(minutesLater: -230), .dark) }
    /// Thu 8:05 PM, tomorrow's 7:32 AM in My trains Mon to Fri: "Departs tomorrow at"; then switched off: "In My trains"
    /// with a grey "Off".
    @MainActor func testTomorrowLight() async throws { snap(try await alerted(.tomorrow), .light) }
    @MainActor func testTomorrowDark() async throws { snap(try await alerted(.tomorrow), .dark) }
    @MainActor func testOffLight() async throws { snap(try await alerted(.off), .light) }
    @MainActor func testOffDark() async throws { snap(try await alerted(.off), .dark) }
    /// The 7:58 AM express in My trains for today only: "Today" in the circles' place.
    @MainActor func testOneDayLight() async throws { snap(try await alerted(.once), .light) }
    @MainActor func testOneDayDark() async throws { snap(try await alerted(.once), .dark) }
    /// Time changed (TT-254): the card alone, "Remove from My trains".
    @MainActor func testChangedLight() async throws { snap(try await alerted(.changed), .light) }
    @MainActor func testChangedDark() async throws { snap(try await alerted(.changed), .dark) }

    /// Board 5: the My train sheet, Mon to Fri, the three lines, Done and Remove.
    @MainActor func testSheetLight() async throws { snapSheet(try await alerted(.repeating), .light) }
    @MainActor func testSheetDark() async throws { snapSheet(try await alerted(.repeating), .dark) }
    /// Board 4: right after Add, saved for today, Thursday lit.
    @MainActor func testSheetAddedLight() async throws { snapSheet(try await alerted(.once), .light) }
    @MainActor func testSheetAddedDark() async throws { snapSheet(try await alerted(.once), .dark) }
    /// Switched off, the Lock Screen card off: grey circles, the heads-up line alone, "Turn on".
    @MainActor func testSheetOffLight() async throws { snapSheet(try await alerted(.off, lockCardOff: true), .light) }
    @MainActor func testSheetOffDark() async throws { snapSheet(try await alerted(.off, lockCardOff: true), .dark) }

    /// The 7:32 AM train at 7:24 AM, placed 120 m from Oakville by the train feed, its platform posted.
    @MainActor
    private func boarding() async throws -> TripDetailsViewModel {
        try await TripBoardingRig.opened(TripBoardingRig.nextTrain, hour: 7, minute: 24, metres: 120).model
    }

    /// The 7:32 AM train at 7:21 AM with the alert rules and no alert: "I’m on board" and the empty bell.
    @MainActor
    private func next() async throws -> TripDetailsViewModel {
        try await TripDetailsViewModel.onBoardFixture(alerts: AlertFixtures.rules(FakeAlertServer()))
    }

    /// The express from Clarkson, in My trains Mon to Fri.
    @MainActor
    private func express() async throws -> TripDetailsViewModel {
        let rules = AlertFixtures.rules(FakeAlertServer())
        let model = try await TripDetailsViewModel.expressFixture(alerts: rules)
        let trip = try XCTUnwrap(model.departure?.trip)
        await rules.save(AlertRule(kind: .repeating, trip: trip, route: model.route, weekdays: [1, 2, 3, 4, 5]))
        return model
    }

    private enum AlertScene {
        case repeating, once, tomorrow, off, changed
    }

    /// Thu 7:21 AM, the 7:32 with a Mon to Fri alert, 11 min out, "I’m on board" in its window; the 7:58 express with a
    /// one-day alert; Thu 8:05 PM, tomorrow's 7:32 with the Mon to Fri alert, switched on, then off; Time changed.
    @MainActor
    private func alerted(_ scene: AlertScene, lockCardOff: Bool = false) async throws -> TripDetailsViewModel {
        let repository = try FixtureScheduleRepository(bundle: Bundle(for: Self.self))
        let today = repository.serviceDay
        let route = repository.route
        func train(_ id: String, on day: ServiceDay) async throws -> Trip {
            let trips = try await repository.trips(for: route, on: day)
            return try XCTUnwrap(trips.first { $0.key.tripId == id })
        }
        let weekdays = [1, 2, 3, 4, 5]
        let lockCard = LockCardStore(defaults: nil)
        lockCard.isOff = lockCardOff
        switch scene {
        case .repeating:
            let rules = AlertFixtures.rules(FakeAlertServer())
            let trip = try await train(TripDetailsViewModel.fixtureTripId, on: today)
            await rules.save(AlertRule(kind: .repeating, trip: trip, route: route, weekdays: weekdays))
            return try await TripDetailsViewModel.onBoardFixture(alerts: rules)
        case .once:
            let rules = AlertFixtures.rules(FakeAlertServer())
            let trip = try await train("LW-0758-20261105", on: today)
            await rules.save(AlertRule(kind: .thisTrip, trip: trip, route: route))
            return await model(trip.key, rules: rules, at: repository.now, repository: repository, lockCard: lockCard)
        case .tomorrow, .off:
            let rules = AlertFixtures.rules(FakeAlertServer())
            let trip = try await train(TripDetailsViewModel.fixtureTripId, on: today.adding(days: 1))
            await rules.save(AlertRule(kind: .repeating, trip: trip, route: route, weekdays: weekdays, paused: scene == .off))
            return await model(
                trip.key, rules: rules, at: today.date(hour: 20, minute: 5), repository: repository, lockCard: lockCard
            )
        case .changed:
            let trip = try await train(TripDetailsViewModel.fixtureTripId, on: today)
            let rule = AlertRule(id: "changed", kind: .repeating, trip: trip, route: route, weekdays: weekdays)
            let rules = await AlertsFixtures.rules(FakeAlertServer(), reviewNeeded: [rule])
            return await model(trip.key, rules: rules, at: repository.now, repository: repository, alertID: rule.id)
        }
    }

    @MainActor
    private func model(
        _ key: TripKey, rules: AlertRules, at now: Date, repository: FixtureScheduleRepository, alertID: AlertRule.ID? = nil,
        lockCard: LockCardStore? = nil
    ) async -> TripDetailsViewModel {
        let model = TripDetailsViewModel(
            route: repository.route, key: key, repository: repository, clock: FixedClock(now: now), alerts: rules,
            bells: AlertBellModel(rules: rules, refusalDelay: .zero, afterPrompt: {}), alertID: alertID, lockCard: lockCard
        )
        await model.load()
        return model
    }

    @MainActor
    private func snap(
        _ model: TripDetailsViewModel, _ style: UIUserInterfaceStyle, startsAtEnd: Bool = false, stopsOpen: Bool = false,
        testName: String = #function, line: UInt = #line
    ) {
        verify(TripDetailsView(viewModel: model, startsAtEnd: startsAtEnd, stopsOpen: stopsOpen), style, testName: testName, line: line)
    }

    /// The My train sheet alone at the foot of the screen, over the page's grey.
    @MainActor
    private func snapSheet(
        _ model: TripDetailsViewModel, _ style: UIUserInterfaceStyle, testName: String = #function, line: UInt = #line
    ) {
        guard let sheet = model.myTrainSheet(TimeFormatter(format: .twelveHour)) else {
            XCTFail("No My train sheet", line: line)
            return
        }
        let view = VStack(spacing: 0) {
            Spacer(minLength: 0)
            MyTrainSheetView(
                sheet: sheet, onDay: { _ in }, onDone: {}, onTurnOn: {}, onRemove: {}, onTurnOnNotifications: {}
            )
            .padding(.bottom, 20)
            .background(
                TTColor.canvas,
                in: UnevenRoundedRectangle(topLeadingRadius: TTRadius.sheet, topTrailingRadius: TTRadius.sheet, style: .continuous)
            )
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(TTColor.inkTertiary.opacity(0.35))
        .ignoresSafeArea(edges: .bottom)
        verify(view, style, testName: testName, line: line)
    }

    @MainActor
    private func verify(_ content: some View, _ style: UIUserInterfaceStyle, testName: String, line: UInt) {
        let view = content
            .environment(\.timeFormatter, TimeFormatter(format: .twelveHour))
            // Dark glass drew 5% of the image differently from one run to the next (CI, TT-163); the close button and the
            // bottom buttons are drawn as their solid fallbacks here, and the real glass is checked on the simulator.
            .environment(\.rendersGlass, false)
            // The train in its departure window: the Live dot pulses from the clock.
            .environment(\.playsRideMotion, false)
        layOutOnce(view)
        // The whole failure message on one line, so the CI log shows how far the image is from the reference.
        let failure = verifySnapshot(
            of: view,
            as: .image(
                drawHierarchyInKeyWindow: true,
                precision: glassSnapshotPrecision,
                perceptualPrecision: 0.98,
                layout: .device(config: .iPhone17Pro),
                traits: UITraitCollection(userInterfaceStyle: style)
            ).comparedAsRecorded,
            file: #filePath,
            testName: testName,
            line: line
        )
        if let failure {
            XCTFail(failure.replacingOccurrences(of: "\n", with: " | "), line: line)
        }
    }
}
