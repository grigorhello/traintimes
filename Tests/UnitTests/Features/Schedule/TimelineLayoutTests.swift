import XCTest
@testable import TrainTimes

/// TT-111: the timeline layout engine (requirements § Schedule screen, Timeline geometry).
final class TimelineLayoutTests: XCTestCase {
    private let day = ServiceDay(year: 2026, month: 11, day: 5)
    private let standard = TimelineCardSize.standard

    private func at(_ hour: Int, _ minute: Int) -> Date { day.date(hour: hour, minute: minute) }

    private func train(
        _ id: String, _ hour: Int, _ minute: Int, status: TrainStatus = .scheduled, expected: Date? = nil
    ) -> Departure {
        let scheduled = at(hour, minute)
        let trip = Trip(
            key: TripKey(serviceDay: day, tripId: id),
            scheduledDeparture: scheduled,
            scheduledArrival: scheduled.addingTimeInterval(40 * 60),
            platform: .pending,
            tags: []
        )
        return Departure(trip: trip, status: status, expectedDeparture: expected, expectedArrival: nil)
    }

    private func delayed7_32() -> Departure {
        train("LW-0732", 7, 32, status: .delayed(minutes: 9, reportedAt: at(7, 14)), expected: at(7, 41))
    }

    private func layout(
        _ departures: [Departure], now: Date? = nil, scale: CGFloat = TTTimeline.pointsPerMinute,
        sizes: [TripKey: TimelineCardSize] = [:]
    ) -> TimelineLayout {
        TimelineLayout(TimelineInput(departures: departures, now: now, pointsPerMinute: scale, cardSizes: sizes))
    }

    private func gridline(_ layout: TimelineLayout, _ hour: Int, _ minute: Int) throws -> TimelineLayout.Gridline {
        try XCTUnwrap(layout.gridlines.first { $0.time == at(hour, minute) }, "No gridline at \(hour):\(minute)")
    }

    // MARK: Minimum gap

    func testTwoTrainsOneMinuteApartZoomOnlyThatSegment() {
        let lead = train("a", 7, 52)
        let sizes = [lead.id: TimelineCardSize(height: 122, anchor: 35)]
        let result = layout([lead, train("b", 7, 53), train("c", 8, 13)], sizes: sizes)
        let cards = result.cards
        XCTAssertEqual(cards[0].bottom - cards[0].top, 122, accuracy: 0.001)
        XCTAssertEqual(cards[1].top - cards[0].bottom, TTTimeline.minCardGap, accuracy: 0.001, "Cards 16 pt apart")
        XCTAssertEqual(cards[2].markerY - cards[1].markerY, 20 * 7, accuracy: 0.001, "The next segment keeps its scale")
    }

    func testGridlinesFollowTheZoom() throws {
        let result = layout([train("a", 7, 44), train("b", 7, 46), train("c", 8, 10)])
        let (a, b) = (result.cards[0], result.cards[1])
        XCTAssertEqual(b.top - a.bottom, TTTimeline.minCardGap, accuracy: 0.001)
        XCTAssertEqual(try gridline(result, 7, 45).y, (a.markerY + b.markerY) / 2, accuracy: 0.001)
        XCTAssertEqual(try gridline(result, 8, 0).y, b.markerY + 14 * 7, accuracy: 0.001)
    }

    func testTrainsAtTheSameMinuteStillGetTheGap() {
        let cards = layout([train("a", 7, 32), train("b", 7, 32)]).cards
        XCTAssertEqual(cards[1].top - cards[0].bottom, TTTimeline.minCardGap, accuracy: 0.001)
    }

    // MARK: Fold

    func testFortyEightMinuteGapFolds() async throws {
        let repo = try FixtureScheduleRepository(scenario: .eveningDark, bundle: Bundle(for: TimelineLayoutTests.self))
        let trips = try await repo.trips(for: repo.route, on: repo.serviceDay)
        let live = try await repo.liveStatus(for: repo.route, on: repo.serviceDay)
        let departures = Departure.resolve(trips, live: live, freshness: Freshness(live, now: repo.now), isToday: true)
        // Short cards, so no card stretches the rail before the pill (testFoldPillClearsATallCardAbove covers that).
        let short = TimelineCardSize(height: 98, anchor: 33)
        let result = layout(departures, now: repo.now, sizes: Dictionary(uniqueKeysWithValues: departures.map { ($0.id, short) }))

        XCTAssertEqual(result.folds.count, 1)
        let fold = try XCTUnwrap(result.folds.first)
        XCTAssertEqual(fold.minutes, 48)
        XCTAssertEqual(fold.next, at(18, 40))
        XCTAssertEqual(fold.label(TimeFormatter(format: .twelveHour)), "No trains for 48 min · next 6:40 PM")

        // 30 min of rail: 10 min to scale beside each train, the dashed middle carries the pill.
        let (before, after) = (result.cards[2], result.cards[3])
        XCTAssertEqual(after.markerY - before.markerY, 30 * 7, accuracy: 0.001)
        XCTAssertEqual(fold.dashed.lowerBound, before.markerY + 70, accuracy: 0.001)
        XCTAssertEqual(fold.dashed.upperBound, after.markerY - 70, accuracy: 0.001)
        XCTAssertEqual(fold.pillY, before.markerY + 105, accuracy: 0.001)
        XCTAssertEqual(try gridline(result, 18, 0).y, before.markerY + 8 * 7, accuracy: 0.001)
        XCTAssertNil(result.gridlines.first { $0.time == at(18, 15) }, "No gridline inside the dashed part")
    }

    func testFoldLabelSkipsACancelledTrain() throws {
        let cancelled = train("b", 18, 0, status: .cancelled(reportedAt: at(16, 40)))
        let result = layout([train("a", 17, 0), cancelled, train("c", 18, 10)])
        let fold = try XCTUnwrap(result.folds.first)
        XCTAssertEqual(fold.next, at(18, 10))
        XCTAssertEqual(fold.minutes, 70, "Counted from the 5:00 PM train to the 6:10 PM one it names")
        XCTAssertEqual(fold.label(TimeFormatter(format: .twelveHour)), "No trains for 1 h 10 min · next 6:10 PM", "TT-246, D123")
    }

    /// TT-153: a cancelled train at the start of a fold is left out too, so the label gives the real wait.
    func testFoldLabelCountsFromTheLastUsableTrain() throws {
        let cancelled = train("b", 17, 10, status: .cancelled(reportedAt: at(16, 40)))
        let result = layout([train("a", 17, 0), cancelled, train("c", 17, 50)])
        let fold = try XCTUnwrap(result.folds.first)
        XCTAssertEqual(fold.next, at(17, 50))
        XCTAssertEqual(fold.minutes, 50, "Counted from the 5:00 PM train, not the cancelled 5:10 PM one")
    }

    /// TT-153: when every train after a fold is cancelled, the fold names no next train and has no pill.
    func testFoldBeforeOnlyCancelledTrainsHasNoLabel() throws {
        let cancelled = train("b", 19, 0, status: .cancelled(reportedAt: at(17, 40)))
        let result = layout([train("a", 18, 0), cancelled])
        let fold = try XCTUnwrap(result.folds.first)
        XCTAssertNil(fold.next)
        XCTAssertNil(fold.label(TimeFormatter(format: .twelveHour)))
    }

    /// TT-153: a tall card before a fold (an Express row that wraps) stretches the rail so the pill stays readable.
    func testFoldPillClearsATallCardAbove() throws {
        let first = train("a", 17, 0)
        let result = layout([first, train("b", 17, 48)], sizes: [first.id: TimelineCardSize(height: 143, anchor: 35)])
        let fold = try XCTUnwrap(result.folds.first)
        XCTAssertGreaterThanOrEqual(fold.pillY - 11, result.cards[0].bottom + TTTimeline.minCardGap - 0.001)
        XCTAssertEqual(fold.minutes, 48)
    }

    func testLongWaitBeforeTheFirstTrainFolds() throws {
        let result = layout([train("a", 15, 50), train("b", 16, 20)], now: at(10, 0))
        let fold = try XCTUnwrap(result.folds.first)
        XCTAssertEqual(result.folds.count, 1)
        XCTAssertEqual(fold.minutes, 350)
        XCTAssertEqual(fold.next, at(15, 50))
        XCTAssertEqual(fold.label(TimeFormatter(format: .twelveHour)), "No trains for 5 h 50 min · next 3:50 PM", "TT-246, D123")
        let nowY = try XCTUnwrap(result.nowY)
        XCTAssertEqual(nowY - result.initialScrollOffset, 5 * 7, accuracy: 0.001)
        XCTAssertEqual(result.cards[0].markerY - nowY, 30 * 7, accuracy: 0.001, "The first train is on the first screen")
    }

    /// TT-267: once Now is inside a gap the pill names the wait from Now, counted as the next card counts it (whole minutes,
    /// rounded down, on Schedule's clock), so "No trains for 29 min" sits above "in 29 min" and both count down together.
    func testFoldCountsFromNowOnceNowIsInTheGap() throws {
        let trains = [train("a", 21, 29), train("b", 22, 0)]
        let formatter = TimeFormatter(format: .twelveHour)
        let before = try XCTUnwrap(layout(trains, now: at(21, 20)).folds.first)
        XCTAssertEqual(before.label(formatter), "No trains for 31 min · next 10:00 PM", "Now before the gap: the whole gap")

        let now = at(21, 31).addingTimeInterval(5)
        let inside = try XCTUnwrap(layout(trains, now: now).folds.first)
        XCTAssertEqual(inside.label(formatter), "No trains for 28 min · next 10:00 PM")
        XCTAssertEqual(formatter.relative(until: at(22, 0), now: now), "in 28 min", "The card's countdown at the same moment")
        let minuteLater = try XCTUnwrap(layout(trains, now: at(21, 32)).folds.first)
        XCTAssertEqual(minuteLater.minutes, 28)
        XCTAssertEqual(formatter.relative(until: at(22, 0), now: at(21, 32)), "in 28 min")

        let lastMinute = try XCTUnwrap(layout(trains, now: at(21, 59).addingTimeInterval(30)).folds.first)
        XCTAssertNil(lastMinute.label(formatter), "The card says Departing: the pill goes")
        let after = try XCTUnwrap(layout(trains + [train("c", 22, 20)], now: at(22, 10)).folds.first)
        XCTAssertEqual(after.minutes, 31, "A gap above Now keeps its whole length")
    }

    /// TT-267: the fold from Now counts as the card does too, never rounding a part minute up.
    func testFoldFromNowCountsLikeTheCard() throws {
        let now = at(10, 0).addingTimeInterval(20)
        let fold = try XCTUnwrap(layout([train("a", 15, 50), train("b", 16, 20)], now: now).folds.first)
        XCTAssertEqual(fold.minutes, 349, "5 h 49 min 40 s")
        XCTAssertEqual(label(fold), "No trains for 5 h 49 min · next 3:50 PM")
        XCTAssertEqual(TimeFormatter(format: .twelveHour).relative(until: at(15, 50), now: now), "in 5 h 49 min")
    }

    private func label(_ fold: TimelineLayout.Fold) -> String? { fold.label(TimeFormatter(format: .twelveHour)) }

    // MARK: Delay

    func testNineMinuteDelayDrawsASixtyThreePointBar() throws {
        let result = layout([delayed7_32(), train("b", 7, 58)], now: at(7, 21))
        let card = result.cards[0]
        let bar = try XCTUnwrap(card.delayBar)
        XCTAssertEqual(bar.upperBound - bar.lowerBound, 63, accuracy: 0.001)
        XCTAssertEqual(bar.upperBound, card.markerY, "The bar runs down to the expected marker")
        XCTAssertEqual(card.top, card.markerY - standard.anchor, "The card sits at the expected time")
        XCTAssertNil(result.cards[1].delayBar)
    }

    func testDelayOverThirtyMinutesIsNotFolded() throws {
        let late = train("b", 7, 32, status: .delayed(minutes: 40, reportedAt: at(7, 14)), expected: at(8, 12))
        let result = layout([train("a", 7, 25), late])
        let bar = try XCTUnwrap(result.cards[1].delayBar)
        XCTAssertEqual(bar.upperBound - bar.lowerBound, 40 * 7, accuracy: 0.001, "The bar's length is the delay")
        XCTAssertTrue(result.folds.isEmpty)
    }

    // MARK: Gridline labels, Now and the ends

    /// Every 15 min of wall-clock time gets a line, whatever the trains; the lines carry no train times (D49).
    func testGridlinesRunEveryFifteenMinutes() throws {
        let result = layout([train("a", 7, 32), train("b", 7, 58)], now: at(7, 21))
        let half = try gridline(result, 7, 30)
        let quarter = try gridline(result, 7, 45)
        _ = try gridline(result, 8, 0)
        XCTAssertEqual(half.y, result.cards[0].markerY - 14, accuracy: 0.001)
        XCTAssertEqual(quarter.y - half.y, 15 * 7, accuracy: 0.001)
    }

    func testInitialScrollPutsNowFiveMinutesBelowTheTop() throws {
        let result = layout([train("a", 7, 32), train("b", 7, 58)], now: at(7, 40))
        let nowY = try XCTUnwrap(result.nowY)
        XCTAssertEqual(nowY - result.initialScrollOffset, 5 * 7, accuracy: 0.001, "Now sits 5 min below the top edge (D49)")
        XCTAssertEqual(nowY - result.cards[0].markerY, 8 * 7, accuracy: 0.001, "Earlier trains stay above, reachable by scrolling")
        XCTAssertEqual(result.endOfServiceY, result.cards[1].bottom + TTTimeline.minCardGap, accuracy: 0.001)
        XCTAssertGreaterThan(result.height, result.endOfServiceY)
    }

    func testAnotherDayStartsAtTheFirstTrainWithNoNowLine() {
        let result = layout([train("a", 6, 10), train("b", 6, 40)])
        XCTAssertNil(result.nowY)
        XCTAssertEqual(result.initialScrollOffset, 0)
        XCTAssertEqual(result.cards[0].top, TTTimeline.minCardGap, accuracy: 0.001)
        XCTAssertFalse(result.cards.contains { $0.isSteppedUp }, "Another day has no Now line to clear (D86)")
    }

    // MARK: Landing (TT-255, D129)

    /// See trains on another day: the card with the train before it above, that train's top 16 pt under the top edge
    /// (board 52); the first card from the top of the timeline.
    func testLandingShowsTheCardWithTheTrainBeforeItAbove() throws {
        let result = layout([train("a", 16, 40), train("b", 17, 10), train("c", 17, 40), train("d", 18, 10)])
        let cards = result.cards
        let offset = try XCTUnwrap(result.scrollOffset(showing: cards[1].id))
        XCTAssertEqual(offset, cards[0].top - TTTimeline.minCardGap, accuracy: 0.001)
        XCTAssertEqual(try XCTUnwrap(result.scrollOffset(showing: cards[2].id)), cards[1].top - TTTimeline.minCardGap, accuracy: 0.001)
        XCTAssertEqual(result.scrollOffset(showing: cards[0].id), 0, "The first train shows from the top")
        XCTAssertNil(result.scrollOffset(showing: TripKey(serviceDay: day, tripId: "x")), "No such card")
    }

    /// On Today, the next train's card: Now stays near the top, as the Schedule tab puts it, and the train before it, which
    /// has left, stays out of the way (board 51).
    func testLandingOnTheNextTrainKeepsNowAtTheTop() throws {
        let result = layout([train("a", 7, 5), train("b", 7, 32), train("c", 7, 58)], now: at(7, 21))
        XCTAssertTrue(result.cards[0].isSteppedUp)
        let offset = try XCTUnwrap(result.scrollOffset(showing: result.cards[1].id))
        XCTAssertEqual(offset, result.initialScrollOffset, accuracy: 0.001)
        XCTAssertGreaterThan(result.cards[1].top, offset, "The card's top shows")
    }

    /// On Today, a later train's card: the train before it above, wherever Now is.
    func testLandingOnALaterTrainTodayShowsTheTrainBeforeIt() throws {
        let result = layout([train("a", 7, 32), train("b", 7, 58), train("c", 17, 10), train("d", 17, 40)], now: at(7, 21))
        let offset = try XCTUnwrap(result.scrollOffset(showing: result.cards[3].id))
        XCTAssertEqual(offset, result.cards[2].top - TTTimeline.minCardGap, accuracy: 0.001)
        XCTAssertGreaterThan(offset, result.initialScrollOffset)
    }

    /// A train leaving within the minute: its own top still shows, though Now would sit lower.
    func testLandingNeverHidesTheCardsTop() throws {
        let result = layout([train("a", 7, 5), train("b", 7, 21)], now: at(7, 20))
        let card = result.cards[1]
        XCTAssertEqual(try XCTUnwrap(result.scrollOffset(showing: card.id)), card.top - TTTimeline.minCardGap, accuracy: 0.001)
    }

    /// A train 50 min late behind an hourly one: its delay bar, never folded, would leave the card under the tab bar, so the
    /// timeline goes on until the whole card shows, its top still in view.
    func testLandingBehindALongDelayStillShowsTheWholeCard() throws {
        let late = train("b", 22, 0, status: .delayed(minutes: 50, reportedAt: at(20, 45)), expected: at(22, 50))
        let result = layout([train("a", 21, 0), late, train("c", 23, 0)], now: at(20, 50))
        let cards = result.cards
        let card = try XCTUnwrap(cards.first { $0.id == late.id })
        let gap = TTTimeline.minCardGap
        let before = max(cards[0].top - gap, result.initialScrollOffset)
        XCTAssertGreaterThan(card.bottom - before, TimelineLayout.landingWindow, "The train before it alone would push it out of view")

        let offset = try XCTUnwrap(result.scrollOffset(showing: card.id))
        XCTAssertLessThanOrEqual(card.bottom - offset, TimelineLayout.landingWindow - gap + 0.001, "The whole card shows")
        XCTAssertGreaterThanOrEqual(card.top - offset, gap - 0.001, "Its top too")
    }

    // MARK: Departed (TT-203, D86)

    /// Trains that have left sit 88 pt above their place, the last one just above the Now line at its minute, tied to the
    /// rail 30 pt above their time; they move together, so the gap between them stays.
    func testDepartedCardsStepUpAboveTheNowLine() throws {
        let result = layout([train("a", 7, 25), train("b", 7, 32), train("c", 7, 58)], now: at(7, 32))
        let cards = result.cards
        XCTAssertEqual(cards.map(\.isSteppedUp), [true, true, false], "Departed at or before now")
        let nowY = try XCTUnwrap(result.nowY)
        XCTAssertEqual(cards[1].top, cards[1].markerY - standard.anchor - TTTimeline.departedLift, accuracy: 0.001)
        XCTAssertEqual(cards[1].railY, cards[1].markerY - TTTimeline.departedRailLift, accuracy: 0.001)
        XCTAssertEqual(cards[2].railY, cards[2].markerY, accuracy: 0.001)
        XCTAssertEqual(nowY - cards[1].bottom, 3, accuracy: 0.001, "4 pt clear of the line once pressed to 0.96")
        XCTAssertEqual(cards[1].top - cards[0].bottom, TTTimeline.minCardGap, accuracy: 0.001, "No overlap")
        XCTAssertEqual(cards[0].top, TTTimeline.minCardGap, accuracy: 0.001, "The content starts above the raised card")
    }

    /// A delayed train leaves at its expected time and drops its amber bar and scheduled ring.
    func testDelayedTrainStepsUpAtItsExpectedTime() {
        XCTAssertFalse(layout([delayed7_32(), train("b", 7, 58)], now: at(7, 40)).cards[0].isSteppedUp)
        let gone = layout([delayed7_32(), train("b", 7, 58)], now: at(7, 41)).cards[0]
        XCTAssertTrue(gone.isSteppedUp)
        XCTAssertNil(gone.delayBar)
    }

    /// A train still standing at its station past its time has not left (TT-233, D114): it keeps its place, and a later
    /// train that has left waits behind it, so no stepped-up card lands on it. Once it moves off they step up together.
    func testATrainStandingAtItsStationPastItsTimeDoesNotStepUp() {
        var standing = train("b", 7, 32)
        standing.originFix = OriginFix(metres: 120, reportedAt: at(7, 33))
        let held = layout([train("a", 7, 25), standing, train("c", 7, 33), train("d", 7, 58)], now: at(7, 34)).cards
        XCTAssertEqual(held.map(\.isSteppedUp), [true, false, false, false])
        XCTAssertEqual(held[1].railY, held[1].markerY, accuracy: 0.001)

        standing.originFix = OriginFix(metres: 900, reportedAt: at(7, 33))
        let gone = layout([train("a", 7, 25), standing, train("c", 7, 33), train("d", 7, 58)], now: at(7, 34)).cards
        XCTAssertEqual(gone.map(\.isSteppedUp), [true, true, true, false])
    }

    // MARK: Compact scale

    func testCompactScale() throws {
        let result = layout([delayed7_32(), train("b", 8, 5)], now: at(7, 21), scale: TTTimeline.pointsPerMinuteCompact)
        let bar = try XCTUnwrap(result.cards[0].delayBar)
        XCTAssertEqual(bar.upperBound - bar.lowerBound, 9 * 6, accuracy: 0.001)
        XCTAssertEqual(try gridline(result, 7, 45).y - gridline(result, 7, 30).y, 15 * 6, accuracy: 0.001)
        XCTAssertEqual(try XCTUnwrap(result.nowY) - result.initialScrollOffset, 5 * 6, accuracy: 0.001)
    }

    // MARK: Determinism and identity

    func testLayoutIsDeterministicAndKeyedByTrip() {
        let departures = [delayed7_32(), train("b", 7, 42), train("c", 8, 21), train("d", 9, 30)]
        let input = TimelineInput(departures: departures, now: at(7, 21))
        let shuffled = TimelineInput(departures: departures.reversed(), now: at(7, 21))
        XCTAssertEqual(TimelineLayout(input), TimelineLayout(input))
        XCTAssertEqual(TimelineLayout(input), TimelineLayout(shuffled))
        XCTAssertEqual(TimelineLayout(input).cards.map(\.id), departures.map(\.id))

        // A moving estimate keeps the card's identity (D9).
        var later = departures
        later[0] = train("LW-0732", 7, 32, status: .delayed(minutes: 11, reportedAt: at(7, 16)), expected: at(7, 43))
        XCTAssertEqual(layout(later, now: at(7, 21)).cards.map(\.id), [later[1].id, later[0].id, later[2].id, later[3].id])
    }
}
