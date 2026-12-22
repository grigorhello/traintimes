package ca.traintimes.shared.schedule

import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.LiveTripUpdate
import ca.traintimes.shared.models.OriginFix
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.TrainTag
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.resolve
import ca.traintimes.shared.support.Samples
import ca.traintimes.shared.support.at
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** TT-111, the timeline layout engine (requirements § Schedule screen, Timeline geometry): the iPhone's `TimelineLayoutTests`. */
class TimelineLayoutTest {
    private val day = ServiceDay(2026, 11, 5)
    private val standard = TimelineCardSize.STANDARD
    private val gap = TimelineMetrics.MIN_CARD_GAP
    private val twelve = TimeFormatter(TimeFormat.TWELVE_HOUR)

    private fun at(hour: Int, minute: Int) = day.at(hour, minute)

    private fun train(
        id: String,
        hour: Int,
        minute: Int,
        status: TrainStatus = TrainStatus.Scheduled,
        expected: Instant? = null,
    ): Departure {
        val scheduled = at(hour, minute)
        val trip = Trip(TripKey(day, id), scheduled, scheduled.plusSeconds(40 * 60.0), Platform.Pending, emptyList())
        return Departure(trip, status, expectedDeparture = expected, expectedArrival = null)
    }

    private fun delayed732() = train("LW-0732", 7, 32, TrainStatus.Delayed(9, at(7, 14)), expected = at(7, 41))

    private fun layout(
        departures: List<Departure>,
        now: Instant? = null,
        scale: Double = TimelineMetrics.POINTS_PER_MINUTE,
        sizes: Map<TripKey, TimelineCardSize> = emptyMap(),
    ) = TimelineLayout.of(TimelineInput(departures, now, scale, sizes))

    private fun gridline(layout: TimelineLayout, hour: Int, minute: Int): TimelineLayout.Gridline =
        assertNotNull(layout.gridlines.firstOrNull { it.time == at(hour, minute) }, "No gridline at $hour:$minute")

    private fun label(fold: TimelineLayout.Fold) = fold.label(twelve)

    /** Every `TTTimeline` value in the iPhone's `Shared/DesignTokens.swift` has its twin here, with the same value. */
    @Test
    fun metricsMatchTheIphonesTokens() {
        val swift = Samples.bytes("Shared/DesignTokens.swift").decodeToString()
        val block = swift.substringAfter("enum TTTimeline {").substringBefore("}")
        val tokens = Regex("static let (\\w+)(?:: \\w+)? = ([0-9.]+)").findAll(block).associate { it.groupValues[1] to it.groupValues[2].toDouble() }
        val ours = mapOf(
            "pointsPerMinute" to TimelineMetrics.POINTS_PER_MINUTE,
            "pointsPerMinuteCompact" to TimelineMetrics.POINTS_PER_MINUTE_COMPACT,
            "gridlineEveryMinutes" to TimelineMetrics.GRIDLINE_EVERY_MINUTES.toDouble(),
            "minCardGap" to TimelineMetrics.MIN_CARD_GAP,
            "connectorLength" to TimelineMetrics.CONNECTOR_LENGTH,
            "foldAfterMinutes" to TimelineMetrics.FOLD_AFTER_MINUTES.toDouble(),
            "pillLabelHideDistance" to TimelineMetrics.PILL_LABEL_HIDE_DISTANCE,
            "leftInset" to TimelineMetrics.LEFT_INSET,
            "labelWidth" to TimelineMetrics.LABEL_WIDTH,
            "nowOffsetFromTopMinutes" to TimelineMetrics.NOW_OFFSET_FROM_TOP_MINUTES.toDouble(),
            "foregroundRefreshSeconds" to TimelineMetrics.FOREGROUND_REFRESH_SECONDS,
            "departedLift" to TimelineMetrics.DEPARTED_LIFT,
            "departedRailLift" to TimelineMetrics.DEPARTED_RAIL_LIFT,
            "departedScale" to TimelineMetrics.DEPARTED_SCALE,
        )
        assertEquals(tokens, ours)
    }

    // MARK: Minimum gap

    @Test
    fun twoTrainsOneMinuteApartZoomOnlyThatSegment() {
        val lead = train("a", 7, 52)
        val result = layout(listOf(lead, train("b", 7, 53), train("c", 8, 13)), sizes = mapOf(lead.id to TimelineCardSize(122.0, 35.0)))
        val cards = result.cards
        assertEquals(122.0, cards[0].bottom - cards[0].top, 0.001)
        assertEquals(gap, cards[1].top - cards[0].bottom, 0.001, "Cards 16 pt apart")
        assertEquals(20.0 * 7, cards[2].markerY - cards[1].markerY, 0.001, "The next segment keeps its scale")
    }

    @Test
    fun gridlinesFollowTheZoom() {
        val result = layout(listOf(train("a", 7, 44), train("b", 7, 46), train("c", 8, 10)))
        val a = result.cards[0]
        val b = result.cards[1]
        assertEquals(gap, b.top - a.bottom, 0.001)
        assertEquals((a.markerY + b.markerY) / 2, gridline(result, 7, 45).y, 0.001)
        assertEquals(b.markerY + 14 * 7, gridline(result, 8, 0).y, 0.001)
    }

    @Test
    fun trainsAtTheSameMinuteStillGetTheGap() {
        val cards = layout(listOf(train("a", 7, 32), train("b", 7, 32))).cards
        assertEquals(gap, cards[1].top - cards[0].bottom, 0.001)
    }

    // MARK: Fold

    /**
     * The fixtures' evening scenario (`design/handoff/Fixtures.json`, eveningDark): Union to Oakville at 5:03 PM, the
     * 5:10 on time, the 5:28 cancelled, the 5:52 express and the 6:40.
     */
    @Test
    fun fortyEightMinuteGapFolds() {
        val now = at(17, 3)
        val trips = listOf(
            Trip(TripKey(day, "LW-1710"), at(17, 10), at(17, 50), Platform.Published("9"), emptyList()),
            Trip(TripKey(day, "LW-1728"), at(17, 28), at(18, 8), Platform.Pending, emptyList()),
            Trip(TripKey(day, "LW-1752"), at(17, 52), at(18, 27), Platform.Pending, listOf(TrainTag.EXPRESS)),
            Trip(TripKey(day, "LW-1840"), at(18, 40), at(19, 20), Platform.Pending, emptyList()),
        )
        val live = LiveSnapshot(
            updatedAt = now,
            updates = mapOf(
                "LW-1710" to LiveTripUpdate(expectedDeparture = at(17, 10), expectedArrival = at(17, 50), reportedAt = now),
                "LW-1728" to LiveTripUpdate(isCancelled = true, reportedAt = at(16, 40)),
            ),
        )
        val departures = Departure.resolve(trips, live, Freshness.of(live, now), isToday = true)
        // Short cards, so no card stretches the rail before the pill (foldPillClearsATallCardAbove covers that).
        val short = TimelineCardSize(98.0, 33.0)
        val result = layout(departures, now = now, sizes = departures.associate { it.id to short })

        assertEquals(1, result.folds.size)
        val fold = result.folds.first()
        assertEquals(48, fold.minutes)
        assertEquals(at(18, 40), fold.next)
        assertEquals("No trains for 48 min · next 6:40 PM", label(fold))

        // 30 min of rail: 10 min to scale beside each train, the dashed middle carries the pill.
        val before = result.cards[2]
        val after = result.cards[3]
        assertEquals(30.0 * 7, after.markerY - before.markerY, 0.001)
        assertEquals(before.markerY + 70, fold.dashed.start, 0.001)
        assertEquals(after.markerY - 70, fold.dashed.endInclusive, 0.001)
        assertEquals(before.markerY + 105, fold.pillY, 0.001)
        assertEquals(before.markerY + 8 * 7, gridline(result, 18, 0).y, 0.001)
        assertNull(result.gridlines.firstOrNull { it.time == at(18, 15) }, "No gridline inside the dashed part")
    }

    @Test
    fun foldLabelSkipsACancelledTrain() {
        val cancelled = train("b", 18, 0, TrainStatus.Cancelled(at(16, 40)))
        val fold = layout(listOf(train("a", 17, 0), cancelled, train("c", 18, 10))).folds.first()
        assertEquals(at(18, 10), fold.next)
        assertEquals(70, fold.minutes, "Counted from the 5:00 PM train to the 6:10 PM one it names")
        assertEquals("No trains for 1 h 10 min · next 6:10 PM", label(fold), "TT-246, D123")
    }

    /** TT-153: a cancelled train at the start of a fold is left out too, so the label gives the real wait. */
    @Test
    fun foldLabelCountsFromTheLastUsableTrain() {
        val cancelled = train("b", 17, 10, TrainStatus.Cancelled(at(16, 40)))
        val fold = layout(listOf(train("a", 17, 0), cancelled, train("c", 17, 50))).folds.first()
        assertEquals(at(17, 50), fold.next)
        assertEquals(50, fold.minutes, "Counted from the 5:00 PM train, not the cancelled 5:10 PM one")
    }

    /** TT-153: when every train after a fold is cancelled, the fold names no next train and has no pill. */
    @Test
    fun foldBeforeOnlyCancelledTrainsHasNoLabel() {
        val cancelled = train("b", 19, 0, TrainStatus.Cancelled(at(17, 40)))
        val fold = layout(listOf(train("a", 18, 0), cancelled)).folds.first()
        assertNull(fold.next)
        assertNull(label(fold))
    }

    /** TT-153: a tall card before a fold (an Express row that wraps) stretches the rail so the pill stays readable. */
    @Test
    fun foldPillClearsATallCardAbove() {
        val first = train("a", 17, 0)
        val result = layout(listOf(first, train("b", 17, 48)), sizes = mapOf(first.id to TimelineCardSize(143.0, 35.0)))
        val fold = result.folds.first()
        assertTrue(fold.pillY - 11 >= result.cards[0].bottom + gap - 0.001)
        assertEquals(48, fold.minutes)
    }

    @Test
    fun longWaitBeforeTheFirstTrainFolds() {
        val result = layout(listOf(train("a", 15, 50), train("b", 16, 20)), now = at(10, 0))
        assertEquals(1, result.folds.size)
        val fold = result.folds.first()
        assertEquals(350, fold.minutes)
        assertEquals(at(15, 50), fold.next)
        assertEquals("No trains for 5 h 50 min · next 3:50 PM", label(fold), "TT-246, D123")
        val nowY = assertNotNull(result.nowY)
        assertEquals(5.0 * 7, nowY - result.initialScrollOffset, 0.001)
        assertEquals(30.0 * 7, result.cards[0].markerY - nowY, 0.001, "The first train is on the first screen")
    }

    /** TT-267: once Now is inside a gap the pill names the wait from Now, counted as the next card counts it. */
    @Test
    fun foldCountsFromNowOnceNowIsInTheGap() {
        val trains = listOf(train("a", 21, 29), train("b", 22, 0))
        assertEquals("No trains for 31 min · next 10:00 PM", label(layout(trains, now = at(21, 20)).folds.first()), "Now before the gap: the whole gap")

        val now = at(21, 31).plusSeconds(5.0)
        assertEquals("No trains for 28 min · next 10:00 PM", label(layout(trains, now = now).folds.first()))
        assertEquals("in 28 min", twelve.relative(at(22, 0), now), "The card's countdown at the same moment")
        assertEquals(28, layout(trains, now = at(21, 32)).folds.first().minutes)
        assertEquals("in 28 min", twelve.relative(at(22, 0), at(21, 32)))

        assertNull(label(layout(trains, now = at(21, 59).plusSeconds(30.0)).folds.first()), "The card says Departing: the pill goes")
        assertEquals(31, layout(trains + train("c", 22, 20), now = at(22, 10)).folds.first().minutes, "A gap above Now keeps its whole length")
    }

    /** TT-267: the fold from Now counts as the card does too, never rounding a part minute up. */
    @Test
    fun foldFromNowCountsLikeTheCard() {
        val now = at(10, 0).plusSeconds(20.0)
        val fold = layout(listOf(train("a", 15, 50), train("b", 16, 20)), now = now).folds.first()
        assertEquals(349, fold.minutes, "5 h 49 min 40 s")
        assertEquals("No trains for 5 h 49 min · next 3:50 PM", label(fold))
        assertEquals("in 5 h 49 min", twelve.relative(at(15, 50), now))
    }

    // MARK: Delay

    @Test
    fun nineMinuteDelayDrawsASixtyThreePointBar() {
        val result = layout(listOf(delayed732(), train("b", 7, 58)), now = at(7, 21))
        val card = result.cards[0]
        val bar = assertNotNull(card.delayBar)
        assertEquals(63.0, bar.endInclusive - bar.start, 0.001)
        assertEquals(card.markerY, bar.endInclusive, "The bar runs down to the expected marker")
        assertEquals(card.markerY - standard.anchor, card.top, "The card sits at the expected time")
        assertNull(result.cards[1].delayBar)
    }

    @Test
    fun delayOverThirtyMinutesIsNotFolded() {
        val late = train("b", 7, 32, TrainStatus.Delayed(40, at(7, 14)), expected = at(8, 12))
        val result = layout(listOf(train("a", 7, 25), late))
        val bar = assertNotNull(result.cards[1].delayBar)
        assertEquals(40.0 * 7, bar.endInclusive - bar.start, 0.001, "The bar's length is the delay")
        assertTrue(result.folds.isEmpty())
    }

    // MARK: Gridline labels, Now and the ends

    /** Every 15 min of wall-clock time gets a line, whatever the trains; the lines carry no train times (D49). */
    @Test
    fun gridlinesRunEveryFifteenMinutes() {
        val result = layout(listOf(train("a", 7, 32), train("b", 7, 58)), now = at(7, 21))
        val half = gridline(result, 7, 30)
        val quarter = gridline(result, 7, 45)
        gridline(result, 8, 0)
        assertEquals(result.cards[0].markerY - 14, half.y, 0.001)
        assertEquals(15.0 * 7, quarter.y - half.y, 0.001)
    }

    @Test
    fun initialScrollPutsNowFiveMinutesBelowTheTop() {
        val result = layout(listOf(train("a", 7, 32), train("b", 7, 58)), now = at(7, 40))
        val nowY = assertNotNull(result.nowY)
        assertEquals(5.0 * 7, nowY - result.initialScrollOffset, 0.001, "Now sits 5 min below the top edge (D49)")
        assertEquals(8.0 * 7, nowY - result.cards[0].markerY, 0.001, "Earlier trains stay above, reachable by scrolling")
        assertEquals(result.cards[1].bottom + gap, result.endOfServiceY, 0.001)
        assertTrue(result.height > result.endOfServiceY)
    }

    @Test
    fun anotherDayStartsAtTheFirstTrainWithNoNowLine() {
        val result = layout(listOf(train("a", 6, 10), train("b", 6, 40)))
        assertNull(result.nowY)
        assertEquals(0.0, result.initialScrollOffset)
        assertEquals(gap, result.cards[0].top, 0.001)
        assertFalse(result.cards.any { it.isSteppedUp }, "Another day has no Now line to clear (D86)")
    }

    // MARK: Landing (TT-255, D129)

    /** See trains on another day: the card with the train before it above, that train's top 16 pt under the top edge. */
    @Test
    fun landingShowsTheCardWithTheTrainBeforeItAbove() {
        val result = layout(listOf(train("a", 16, 40), train("b", 17, 10), train("c", 17, 40), train("d", 18, 10)))
        val cards = result.cards
        assertEquals(cards[0].top - gap, assertNotNull(result.scrollOffset(cards[1].id)), 0.001)
        assertEquals(cards[1].top - gap, assertNotNull(result.scrollOffset(cards[2].id)), 0.001)
        assertEquals(0.0, result.scrollOffset(cards[0].id), "The first train shows from the top")
        assertNull(result.scrollOffset(TripKey(day, "x")), "No such card")
    }

    /** On Today, the next train's card: Now stays near the top, and the train before it, which has left, stays out of the way. */
    @Test
    fun landingOnTheNextTrainKeepsNowAtTheTop() {
        val result = layout(listOf(train("a", 7, 5), train("b", 7, 32), train("c", 7, 58)), now = at(7, 21))
        assertTrue(result.cards[0].isSteppedUp)
        val offset = assertNotNull(result.scrollOffset(result.cards[1].id))
        assertEquals(result.initialScrollOffset, offset, 0.001)
        assertTrue(result.cards[1].top > offset, "The card's top shows")
    }

    /** On Today, a later train's card: the train before it above, wherever Now is. */
    @Test
    fun landingOnALaterTrainTodayShowsTheTrainBeforeIt() {
        val result = layout(listOf(train("a", 7, 32), train("b", 7, 58), train("c", 17, 10), train("d", 17, 40)), now = at(7, 21))
        val offset = assertNotNull(result.scrollOffset(result.cards[3].id))
        assertEquals(result.cards[2].top - gap, offset, 0.001)
        assertTrue(offset > result.initialScrollOffset)
    }

    /** A train leaving within the minute: its own top still shows, though Now would sit lower. */
    @Test
    fun landingNeverHidesTheCardsTop() {
        val result = layout(listOf(train("a", 7, 5), train("b", 7, 21)), now = at(7, 20))
        val card = result.cards[1]
        assertEquals(card.top - gap, assertNotNull(result.scrollOffset(card.id)), 0.001)
    }

    /** A train 50 min late behind an hourly one: the timeline goes on until the whole card shows, its top still in view. */
    @Test
    fun landingBehindALongDelayStillShowsTheWholeCard() {
        val late = train("b", 22, 0, TrainStatus.Delayed(50, at(20, 45)), expected = at(22, 50))
        val result = layout(listOf(train("a", 21, 0), late, train("c", 23, 0)), now = at(20, 50))
        val cards = result.cards
        val card = cards.first { it.id == late.id }
        val before = max(cards[0].top - gap, result.initialScrollOffset)
        assertTrue(card.bottom - before > TimelineLayout.LANDING_WINDOW, "The train before it alone would push it out of view")

        val offset = assertNotNull(result.scrollOffset(card.id))
        assertTrue(card.bottom - offset <= TimelineLayout.LANDING_WINDOW - gap + 0.001, "The whole card shows")
        assertTrue(card.top - offset >= gap - 0.001, "Its top too")
    }

    // MARK: Departed (TT-203, D86)

    /** Trains that have left sit 88 pt above their place, tied to the rail 30 pt above their time; they move together. */
    @Test
    fun departedCardsStepUpAboveTheNowLine() {
        val result = layout(listOf(train("a", 7, 25), train("b", 7, 32), train("c", 7, 58)), now = at(7, 32))
        val cards = result.cards
        assertEquals(listOf(true, true, false), cards.map { it.isSteppedUp }, "Departed at or before now")
        val nowY = assertNotNull(result.nowY)
        assertEquals(cards[1].markerY - standard.anchor - TimelineMetrics.DEPARTED_LIFT, cards[1].top, 0.001)
        assertEquals(cards[1].markerY - TimelineMetrics.DEPARTED_RAIL_LIFT, cards[1].railY, 0.001)
        assertEquals(cards[2].markerY, cards[2].railY, 0.001)
        assertEquals(3.0, nowY - cards[1].bottom, 0.001, "4 pt clear of the line once pressed to 0.96")
        assertEquals(gap, cards[1].top - cards[0].bottom, 0.001, "No overlap")
        assertEquals(gap, cards[0].top, 0.001, "The content starts above the raised card")
    }

    /** A delayed train leaves at its expected time and drops its amber bar and scheduled ring. */
    @Test
    fun delayedTrainStepsUpAtItsExpectedTime() {
        assertFalse(layout(listOf(delayed732(), train("b", 7, 58)), now = at(7, 40)).cards[0].isSteppedUp)
        val gone = layout(listOf(delayed732(), train("b", 7, 58)), now = at(7, 41)).cards[0]
        assertTrue(gone.isSteppedUp)
        assertNull(gone.delayBar)
    }

    /** A train still standing at its station past its time has not left (TT-233, D114): a later train that has waits behind it. */
    @Test
    fun aTrainStandingAtItsStationPastItsTimeDoesNotStepUp() {
        var standing = train("b", 7, 32).copy(originFix = OriginFix(120.0, at(7, 33)))
        val held = layout(listOf(train("a", 7, 25), standing, train("c", 7, 33), train("d", 7, 58)), now = at(7, 34)).cards
        assertEquals(listOf(true, false, false, false), held.map { it.isSteppedUp })
        assertEquals(held[1].markerY, held[1].railY, 0.001)

        standing = standing.copy(originFix = OriginFix(900.0, at(7, 33)))
        val gone = layout(listOf(train("a", 7, 25), standing, train("c", 7, 33), train("d", 7, 58)), now = at(7, 34)).cards
        assertEquals(listOf(true, true, true, false), gone.map { it.isSteppedUp })
    }

    // MARK: Compact scale

    @Test
    fun compactScale() {
        val result = layout(listOf(delayed732(), train("b", 8, 5)), now = at(7, 21), scale = TimelineMetrics.POINTS_PER_MINUTE_COMPACT)
        val bar = assertNotNull(result.cards[0].delayBar)
        assertEquals(9.0 * 6, bar.endInclusive - bar.start, 0.001)
        assertEquals(15.0 * 6, gridline(result, 7, 45).y - gridline(result, 7, 30).y, 0.001)
        assertEquals(5.0 * 6, assertNotNull(result.nowY) - result.initialScrollOffset, 0.001)
    }

    // MARK: Determinism and identity

    @Test
    fun layoutIsDeterministicAndKeyedByTrip() {
        val departures = listOf(delayed732(), train("b", 7, 42), train("c", 8, 21), train("d", 9, 30))
        val input = TimelineInput(departures, at(7, 21))
        val shuffled = TimelineInput(departures.reversed(), at(7, 21))
        assertEquals(TimelineLayout.of(input), TimelineLayout.of(input))
        assertEquals(TimelineLayout.of(input), TimelineLayout.of(shuffled))
        assertEquals(departures.map { it.id }, TimelineLayout.of(input).cards.map { it.id })

        // A moving estimate keeps the card's identity (D9).
        val later = departures.toMutableList()
        later[0] = train("LW-0732", 7, 32, TrainStatus.Delayed(11, at(7, 16)), expected = at(7, 43))
        assertEquals(listOf(later[1].id, later[0].id, later[2].id, later[3].id), layout(later, now = at(7, 21)).cards.map { it.id })
    }

    /** The cascade counts from the first card in view (TT-164, D61); the cards above count as the first. */
    @Test
    fun cascadeCountsFromTheFirstCardInView() {
        val result = layout(listOf(train("a", 7, 0), train("b", 7, 30), train("c", 8, 0), train("d", 8, 30)))
        val order = result.cascadeOrder(result.cards[1].top)
        assertEquals(listOf(0, 0, 1, 2), result.cards.map { order[it.id] })
    }
}
