package ca.traintimes.shared.schedule

import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.instantOfEpochSeconds
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.rules.hasLeft
import ca.traintimes.shared.rules.isUsable
import ca.traintimes.shared.rules.scheduledMarker
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.time.Instant

/**
 * The timeline's geometry in points, the iPhone's `TTTimeline` (`Shared/DesignTokens.swift`), value for value (a test
 * compares them by name): the layout engine reads the first part, the Android timeline draws with the rest (TT-304).
 */
object TimelineMetrics {
    /** 6 on compact phones (375 pt wide). */
    const val POINTS_PER_MINUTE = 7.0
    const val POINTS_PER_MINUTE_COMPACT = 6.0
    const val GRIDLINE_EVERY_MINUTES = 15

    /** Cards never touch; zoom the segment locally if they would. */
    const val MIN_CARD_GAP = 16.0

    /** Gaps longer than this fold to a dashed 30-min segment. */
    const val FOLD_AFTER_MINUTES = 30

    /** The initial scroll puts Now about 5 min below the top edge. */
    const val NOW_OFFSET_FROM_TOP_MINUTES = 5

    /** A departed card on Today sits this far above its timetable place (D86). */
    const val DEPARTED_LIFT = 88.0

    /** Its dot and connector, level with its bottom row ("Departed"). */
    const val DEPARTED_RAIL_LIFT = 30.0

    /** Marker to card. */
    const val CONNECTOR_LENGTH = 14.0

    /** A gridline label hides within this distance of the Now label. */
    const val PILL_LABEL_HIDE_DISTANCE = 22.0
    const val LEFT_INSET = 12.0

    /** The gridline time column (40 pt after the 12 pt inset). */
    const val LABEL_WIDTH = 40.0
    const val FOREGROUND_REFRESH_SECONDS = 30.0

    /** A departed card, pressed back. */
    const val DEPARTED_SCALE = 0.96
}

/** The measured size of one timeline card. The app measures the cards; the engine only places them. */
data class TimelineCardSize(
    val height: Double,
    /** From the card's top to the centre of its departure time line, which is centred on the marker. */
    val anchor: Double,
) {
    companion object {
        /** Every card (D50): 14 pt padding, a 38 pt time row, a 20 pt and a 24 pt row 4 pt apart, 14 pt padding. */
        val STANDARD = TimelineCardSize(height = 118.0, anchor = 33.0)
    }
}

/** Everything the timeline layout reads. The same input always gives the same layout. */
data class TimelineInput(
    val departures: List<Departure>,
    /** The device clock on today's timeline. Null on any other day: no Now line, and the timeline starts at the first train. */
    val now: Instant? = null,
    val pointsPerMinute: Double = TimelineMetrics.POINTS_PER_MINUTE,
    /** Measured card sizes by trip. A card that has not been measured yet uses [TimelineCardSize.STANDARD]. */
    val cardSizes: Map<TripKey, TimelineCardSize> = emptyMap(),
)

/**
 * Where everything on the to-scale timeline goes (requirements § Schedule screen, Timeline geometry), in points from the
 * top of the scroll content: the iPhone's `TimelineLayout` (TT-111). Pure maths with no views; cards keep their trip key
 * as identity, so a refresh does not reset the scroll position.
 */
data class TimelineLayout(
    /** In departure order. */
    val cards: List<Card> = emptyList(),
    val gridlines: List<Gridline> = emptyList(),
    val folds: List<Fold> = emptyList(),
    val nowY: Double? = null,
    /** The line after the last train of the service day. */
    val endOfServiceY: Double = 0.0,
    val height: Double = 0.0,
    /** Puts Now about 5 min below the top edge; 0 on another day, where the timeline starts at the first train. */
    val initialScrollOffset: Double = 0.0,
) {
    data class Card(
        val id: TripKey,
        /** The train's place on the rail: the expected departure, else the scheduled one. */
        val markerY: Double,
        val top: Double,
        val bottom: Double,
        /** Delayed train only: the hollow marker at the scheduled time. None once the train has left. */
        val scheduledMarkerY: Double?,
        /** Departed on Today (TT-203, D86; by the boarding rule, TT-233): drawn `DEPARTED_LIFT` above its place. */
        val isSteppedUp: Boolean = false,
    ) {
        /** Where the marker and the connector are drawn: the train's place, or for a stepped-up card above it. */
        val railY: Double get() = if (isSteppedUp) markerY - TimelineMetrics.DEPARTED_RAIL_LIFT else markerY

        /** The 4 pt bar from the scheduled marker down to the expected one; its length is the delay. */
        val delayBar: ClosedFloatingPointRange<Double>? get() = scheduledMarkerY?.let { it..markerY }
    }

    data class Gridline(val time: Instant, val y: Double)

    /** A gap over 30 min between two markers, folded to 30 min of rail. */
    data class Fold(
        /** The dashed part of the rail. */
        val dashed: ClosedFloatingPointRange<Double>,
        /** The centre of the fold pill. */
        val pillY: Double,
        /**
         * The wait the pill names: the real length of the gap, or once Now is inside it (and for the fold from Now) the
         * wait from Now by the card's countdown rule, so the pill and the next card say the same number (TT-267).
         */
        val minutes: Int,
        /** The departure of the next usable train after the gap; null when none follows, and then the fold has no pill. */
        val next: Instant?,
    ) {
        /** "No trains for 48 min · next 6:40 PM" (TT-246, D123). None in the last minute before the next train. */
        fun label(formatter: TimeFormatter): String? {
            if (minutes < 1) return null
            val next = next ?: return null
            return Copy.text("schedule.no_trains_gap", TimeFormatter.duration(minutes), formatter.time(next))
        }
    }

    /**
     * Where See trains or Pick a new train scrolls the timeline (TT-255, D129): the card [id] in view with the train
     * before it above, that train's top `MIN_CARD_GAP` under the top edge. On Today Now stays near the top when it falls
     * between the two. The whole card shows within [LANDING_WINDOW], and the card's own top always shows. Null when no
     * card has that id.
     */
    fun scrollOffset(showing: TripKey): Double? {
        val index = cards.indexOfFirst { it.id == showing }
        if (index < 0) return null
        val gap = TimelineMetrics.MIN_CARD_GAP
        val card = cards[index]
        var offset = if (index > 0) maxOf(0.0, cards[index - 1].top - gap) else 0.0
        if (nowY != null) offset = maxOf(offset, initialScrollOffset)
        offset = maxOf(offset, card.bottom + gap - LANDING_WINDOW)
        return minOf(offset, maxOf(0.0, card.top - gap))
    }

    /**
     * Each card's place in the cascade when a new set of trains is shown (TT-164, D61), counted from the first card in
     * view with the timeline scrolled to [scrolledTo]. The cards above count as the first.
     */
    fun cascadeOrder(scrolledTo: Double): Map<TripKey, Int> {
        val first = cards.indexOfFirst { it.bottom > scrolledTo }.takeIf { it >= 0 } ?: 0
        val order = mutableMapOf<TripKey, Int>()
        cards.forEachIndexed { index, card -> if (card.id !in order) order[card.id] = maxOf(0, index - first) }
        return order
    }

    companion object {
        /** How much of the timeline a landing counts on seeing under the header and above the tab bar. */
        const val LANDING_WINDOW = 470.0

        /** The first card's marker keeps this much room above it, as its old time pill did. */
        private const val MARKER_ROOM = 22.0

        /** A fold's pill: one 13 pt footnote line with 3 pt above and below. */
        private const val FOLD_PILL_HEIGHT = 22.0

        private class Marker(val minute: Double, val card: Int, val isScheduled: Boolean)
        private class FoldPiece(val piece: Int, val start: Double, val end: Double, val fromNow: Boolean)

        fun of(input: TimelineInput): TimelineLayout {
            val departures = input.departures.sortedWith(compareBy({ it.departureTime }, { it.trip.key.tripId }))
            if (departures.isEmpty()) return TimelineLayout()
            val ppm = input.pointsPerMinute
            val gap = TimelineMetrics.MIN_CARD_GAP
            fun size(index: Int) = input.cardSizes[departures[index].id] ?: TimelineCardSize.STANDARD
            // Departed on Today by the boarding rule (TT-203, D86; TT-233, D114). A train standing at its platform past its
            // time has not left, so a later train that has waits until that one goes: the stepped-up cards stay the first.
            val steppedUp = input.now?.let { now -> departures.takeWhile { it.hasLeft(now) }.size } ?: 0
            fun stepsUp(index: Int) = index < steppedUp
            fun lift(index: Int) = if (stepsUp(index)) TimelineMetrics.DEPARTED_LIFT else 0.0

            // Every marker on the rail, in time order: each card's marker, plus the scheduled marker of a delayed train.
            val origin = departures.minOf { it.scheduledMarker ?: it.departureTime }
            fun minutes(instant: Instant) = instant.secondsSince(origin) / 60
            val markers = mutableListOf<Marker>()
            departures.forEachIndexed { index, departure ->
                markers += Marker(minutes(departure.departureTime), index, false)
                departure.scheduledMarker?.let { markers += Marker(minutes(it), index, true) }
            }
            markers.sortWith(compareBy({ it.minute }, { it.card }))

            // The rail is pieces between breakpoints. A piece covers fixed minutes; its length can stretch.
            val foldAfter = TimelineMetrics.FOLD_AFTER_MINUTES.toDouble()
            val breaks = mutableListOf<Double>()
            val lengths = mutableListOf<Double>()
            val foldPieces = mutableListOf<FoldPiece>()
            fun addFold(start: Double, end: Double, fromNow: Boolean = false) {
                // Fold: 30 min of rail. The 10 min at each end stay to scale; the middle 10 min stand for the rest.
                val side = foldAfter / 3
                breaks += listOf(start + side, end - side, end)
                repeat(3) { lengths += side * ppm }
                foldPieces += FoldPiece(lengths.size - 2, start, end, fromNow)
            }
            // A wait of over 30 min from Now to the first train folds too, so the first screen is never empty rail.
            val nowMinute = input.now?.let { minutes(it) }
            if (nowMinute != null && markers[0].minute - nowMinute > foldAfter) {
                breaks += nowMinute
                addFold(nowMinute, markers[0].minute, fromNow = true)
            } else {
                breaks += markers[0].minute
            }
            val markerBreak = mutableListOf(breaks.size - 1)
            // A delay bar is never folded: its length is the delay.
            val delayBars = markers.filter { it.isScheduled }.mapNotNull { scheduled ->
                markers.firstOrNull { it.card == scheduled.card && !it.isScheduled }?.let { scheduled.minute to it.minute }
            }
            for ((previous, marker) in markers.zipWithNext()) {
                val span = marker.minute - previous.minute
                val isDelayBar = delayBars.any { it.first <= previous.minute && marker.minute <= it.second }
                if (span > foldAfter && !isDelayBar) {
                    addFold(previous.minute, marker.minute)
                } else {
                    breaks += marker.minute
                    lengths += span * ppm
                }
                markerBreak += breaks.size - 1
            }
            val cardBreak = IntArray(departures.size)
            val scheduledBreak = mutableMapOf<Int, Int>()
            for ((marker, point) in markers.zip(markerBreak)) {
                if (marker.isScheduled) scheduledBreak[marker.card] = point else cardBreak[marker.card] = point
            }

            // Minimum gap: cards never come closer than 16 pt. Stretch only the pieces between the two markers.
            for (index in 1 until departures.size) {
                val above = size(index - 1)
                val required = above.height - above.anchor + gap + size(index).anchor
                val pieces = cardBreak[index - 1] until cardBreak[index]
                val actual = pieces.sumOf { lengths[it] }
                if (actual >= required) continue
                if (actual > 0) {
                    for (piece in pieces) lengths[piece] *= required / actual
                } else {
                    lengths[pieces.last] = required // trains at the same minute
                }
            }

            // A fold's pill keeps 16 pt below the card above it: a tall card stretches the 10 min of rail before the dash.
            for (fold in foldPieces) {
                if (fold.fromNow) continue
                val above = departures.indices.lastOrNull { cardBreak[it] == fold.piece - 1 } ?: continue
                val card = size(above)
                val required = card.height - card.anchor + gap + FOLD_PILL_HEIGHT / 2 - lengths[fold.piece] / 2
                if (lengths[fold.piece - 1] < required) lengths[fold.piece - 1] = required
            }

            val breakY = mutableListOf(0.0)
            for (length in lengths) breakY += breakY.last() + length
            fun rawY(minute: Double): Double {
                val firstBreak = breaks.first()
                val lastBreak = breaks.last()
                if (minute <= firstBreak) return breakY.first() - (firstBreak - minute) * ppm
                if (minute >= lastBreak) return breakY.last() + (minute - lastBreak) * ppm
                val piece = breaks.indexOfLast { it <= minute }.takeIf { it >= 0 } ?: 0
                val fraction = (minute - breaks[piece]) / (breaks[piece + 1] - breaks[piece])
                return breakY[piece] + fraction * lengths[piece]
            }

            // Shift everything down so the first card and marker sit 16 pt below the top, and Now can sit 5 min below it.
            val nowOffset = TimelineMetrics.NOW_OFFSET_FROM_TOP_MINUTES * ppm
            // Today always keeps room for the first card's stepped-up place (D86).
            val firstCardTop = breakY[cardBreak[0]] - size(0).anchor - (if (input.now == null) 0.0 else TimelineMetrics.DEPARTED_LIFT)
            var top = minOf(firstCardTop, breakY[markerBreak[0]] - MARKER_ROOM / 2) - gap
            if (nowMinute != null) top = minOf(top, rawY(nowMinute) - nowOffset)
            val contentTop = top
            fun y(minute: Double) = rawY(minute) - contentTop

            val cards = departures.indices.map { index ->
                val markerY = breakY[cardBreak[index]] - contentTop
                val card = size(index)
                val cardTop = markerY - card.anchor - lift(index)
                Card(
                    id = departures[index].id,
                    markerY = markerY,
                    top = cardTop,
                    bottom = cardTop + card.height,
                    scheduledMarkerY = if (stepsUp(index)) null else scheduledBreak[index]?.let { breakY[it] - contentTop },
                    isSteppedUp = stepsUp(index),
                )
            }

            val folds = foldPieces.map { fold ->
                val dashed = (breakY[fold.piece] - contentTop)..(breakY[fold.piece + 1] - contentTop)
                // The real gap runs between usable trains: a cancelled train at either end is left out of the label.
                val next = departures.firstOrNull { it.isUsable && minutes(it.departureTime) >= fold.end }?.departureTime
                val start = if (fold.fromNow) fold.start
                else departures.lastOrNull { it.isUsable && minutes(it.departureTime) <= fold.start }?.let { minutes(it.departureTime) }
                    ?: fold.start
                // Once Now is in the gap, the wait from Now, counted as the card counts it (TT-267).
                val now = input.now
                val wait = if (now != null && next != null && minutes(now) >= start && now < next) TimeFormatter.minutes(next, now) else null
                Fold(
                    dashed = dashed,
                    pillY = (dashed.start + dashed.endInclusive) / 2,
                    minutes = wait ?: ((next?.let { minutes(it) } ?: fold.end) - start).roundToInt(),
                    next = next,
                )
            }

            val nowY = nowMinute?.let { y(it) }
            val endOfServiceY = (cards.lastOrNull()?.bottom ?: 0.0) + gap

            // Gridlines every 15 min of Toronto wall-clock time, from the top of the content to the end of service.
            // Toronto's UTC offset is whole hours, so 15-min steps land on :00, :15, :30 and :45. None inside a fold's
            // dashed part, where the rail is not to scale. Every line carries its time (D49).
            val gridlines = mutableListOf<Gridline>()
            val lastBreakY = breakY.last() - contentTop
            val startMinute = breaks.first() - (breakY.first() - contentTop) / ppm
            val endMinute = breaks.last() + (endOfServiceY - lastBreakY) / ppm
            val step = TimelineMetrics.GRIDLINE_EVERY_MINUTES * 60.0
            val start = origin.plusSeconds(startMinute * 60).toEpochMilliseconds() / 1000.0
            var time = instantOfEpochSeconds(ceil(start / step) * step)
            while (minutes(time) <= endMinute) {
                val minute = minutes(time)
                val isFolded = foldPieces.any { breaks[it.piece] < minute && minute < breaks[it.piece + 1] }
                if (!isFolded) gridlines += Gridline(time, y(minute))
                time = time.plusSeconds(step)
            }

            return TimelineLayout(
                cards = cards,
                gridlines = gridlines,
                folds = folds,
                nowY = nowY,
                endOfServiceY = endOfServiceY,
                height = maxOf(endOfServiceY, nowY ?: 0.0) + gap,
                initialScrollOffset = nowY?.let { maxOf(0.0, it - nowOffset) } ?: 0.0,
            )
        }
    }
}
