package ca.traintimes.shared.onboard

import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.time.Instant

/**
 * The ride as Trip details shows it in ride mode (the iPhone's `RideDetails`, TT-204, D87): one job, how long until your
 * stop. A kicker over the minutes, "5 min late" only when late, the stops from where you got on to your stop with the
 * train on their rail, and the button. Every time is already formatted by the one formatter (D17).
 */
data class RideDetails(
    val moment: Moment,
    /** "5:13 PM train". */
    val title: String,
    /** "You’re on the 5:13 PM": the line between the header and the hero card (TT-256, D130). */
    val onTrain: String,
    /** "Clarkson in", "Clarkson is next", "Arriving at Clarkson", "This is Clarkson". */
    val kicker: String,
    /** The minutes to your stop, "11 min", or "Now" at it. */
    val countdown: String,
    /** The arrival wish that takes "Now"'s place 5 s after the train reached your stop (TT-223, D103). */
    val wish: ArrivalWish?,
    /** "5 min late" when 1 min or more late (TT-277, D145); null on time and at your stop. */
    val late: String?,
    /** Every station from where you got on to your stop, the skipped ones between (TT-232). */
    val stops: List<Stop>,
    val isExpress: Boolean,
    /** The rail as drawn at [trainPosition] ([rows]). */
    val rows: List<Row>,
    /** Where the train is on [stops]; null at your stop. */
    val trainPosition: Double?,
    /** The stop the train stands at, or the last one it passed, as its row. */
    val passed: Int,
    /** From the stop the train last left to the next one it stops at, in rows. */
    val stretch: ClosedFloatingPointRange<Double>,
    /** Your stop is the next one: moving to it, or standing at the stop before it. */
    val yoursIsNext: Boolean,
    /** Your stop is next, the train is arriving, or it is there: the kicker and the number turn to the accent. */
    val isClose: Boolean,
    val button: Button,
    /** The wrong train warning on this ride (TT-250, D127): it stands in the hero's place and the rail dims; null otherwise. */
    val wrongTrain: WrongTrainDisplay? = null,
) {
    enum class Moment { RIDING, AT_STATION, YOUR_STOP_NEXT, ARRIVING, AT_YOUR_STOP }

    /** End ride, Done at your stop, or Not on it in a ride's first 10 min after it started by itself (TT-243, D120). */
    enum class Button { END, DONE, NOT_ON_IT }

    /** A row of the drawn rail: a stop, or a fold of stops left out after the stop with id [after]. */
    sealed interface Row {
        val id: String

        data class StopRow(val stop: Stop) : Row {
            override val id: String get() = stop.id
        }

        data class Fold(val after: String) : Row {
            override val id: String get() = "fold.$after"
        }

        val stopIndex: Int? get() = (this as? StopRow)?.stop?.index
    }

    data class Stop(
        val id: String,
        /** Its row in [stops], where [trainPosition] counts. */
        val index: Int,
        /** "Port Credit", without " GO". */
        val name: String,
        /** The expected time of a stop ahead, and your stop's once the train stands there; null for a stop it has passed. */
        val time: String?,
        val isFirst: Boolean,
        val isYours: Boolean,
        /** The train has left it, or stands at it. */
        val isDone: Boolean,
        /** The first stop ahead. */
        val isNext: Boolean,
        /** The time is 1 min or more after the timetable's. */
        val isLate: Boolean,
        /** A station the train passes without stopping (TT-232, D111). */
        val isSkipped: Boolean = false,
        /** The timetable's time, struck under a late stop's expected one (TT-277, D145). */
        val scheduled: String? = null,
    )

    val isComplete: Boolean get() = moment == Moment.AT_YOUR_STOP

    /** The accent bolt after the minutes on an express, not once "Now" or the wish takes the number's place. */
    val showsBolt: Boolean get() = isExpress && !isComplete && wrongTrain == null

    /** Arriving and at your stop tint the hero card. */
    val isTinted: Boolean get() = moment == Moment.ARRIVING || moment == Moment.AT_YOUR_STOP

    /** Your stop's pin rings until the train stops there. */
    val pingsYourStop: Boolean get() = moment == Moment.YOUR_STOP_NEXT || moment == Moment.ARRIVING

    /** The train is between two stations: the loop plays (TT-224). */
    val isMoving: Boolean get() = moment == Moment.RIDING || moment == Moment.YOUR_STOP_NEXT || moment == Moment.ARRIVING

    /** The loop's length in seconds while the train moves, quicker in the last minute; null standing at a station. */
    val loopSeconds: Double?
        get() = if (!isMoving) null else if (moment == Moment.ARRIVING) ARRIVING_LOOP else MOVING_LOOP

    /** The rail from the train to your pin is soft green: your stop is next, or the train is arriving. */
    val softensLastStretch: Boolean get() = (yoursIsNext || moment == Moment.ARRIVING) && !isComplete

    /** The rail is too long to show whole, so it folds and a tap on the stop card opens it (TT-271, D139). */
    val folds: Boolean get() = stops.size > MAX_ROWS

    /** The rows as the view draws them, with the train where it holds it ([forward]); [open] shows every row. */
    fun rows(at: Double?, open: Boolean = false): List<Row> = if (open && folds) stops.map { Row.StopRow(it) } else rows(stops, at)

    /** How many rows the fold hides with the train at [position]: `ride_stops_toggled`'s `stops`. */
    fun foldedCount(position: Double?): Int = stops.size - rows(stops, position).count { it.stopIndex != null }

    companion object {
        const val MOVING_LOOP = 2.4
        const val ARRIVING_LOOP = 1.5

        /** The most rows the stop card draws without a fold. */
        const val MAX_ROWS = 7

        /** The furthest the clock places the train on a stretch ([RideTimes.fraction]). */
        const val FURTHEST = 0.92

        /** "Clarkson GO" reads "Clarkson": every stop on a GO train is a GO station. */
        fun shortName(name: String): String = if (name.endsWith(" GO")) name.dropLast(3) else name

        /**
         * The display model at [now] (the ride engine's clock), or null for a plan with fewer than two stops. [undoable]:
         * the ride started by itself less than 10 min ago, so Not on it stands in End ride's place.
         */
        fun of(
            plan: RidePlan,
            state: RideState,
            now: Instant,
            formatter: TimeFormatter,
            wish: ArrivalWish? = null,
            undoable: Boolean = false,
        ): RideDetails? {
            val times = RideTimes.of(plan, state) ?: return null
            val stops = plan.stops
            val last = times.last
            val moment = when (state.phase) {
                RidePhase.RIDING -> Moment.RIDING
                RidePhase.AT_STATION -> Moment.AT_STATION
                RidePhase.YOUR_STOP_NEXT -> Moment.YOUR_STOP_NEXT
                RidePhase.ARRIVING -> Moment.ARRIVING
                RidePhase.AT_YOUR_STOP, RidePhase.ENDED -> Moment.AT_YOUR_STOP
            }
            val isComplete = moment == Moment.AT_YOUR_STOP
            val passed = if (isComplete) last else times.passed
            val minutes = TimeFormatter.duration(max(1, times.minutes(last, now)))
            val isLate = times.delayMinutes >= 1
            val yours = shortName(stops[last].station.name)
            // Standing at the stop before yours, your stop is the next one.
            val yoursIsNext = moment == Moment.YOUR_STOP_NEXT || (moment == Moment.AT_STATION && passed + 1 == last)
            val kicker: String
            val countdown: String
            val isClose: Boolean
            when (moment) {
                Moment.RIDING, Moment.AT_STATION, Moment.YOUR_STOP_NEXT -> {
                    kicker = Copy.text(if (yoursIsNext) "onboard.isNext" else "onboard.yourStopIn", yours)
                    isClose = yoursIsNext
                    countdown = minutes
                }
                Moment.ARRIVING -> {
                    kicker = Copy.text("onboard.arrivingAt", yours)
                    isClose = true
                    countdown = minutes
                }
                Moment.AT_YOUR_STOP -> {
                    kicker = Copy.text("onboard.thisIs", yours)
                    isClose = true
                    countdown = Copy.text("onboard.now")
                }
            }
            // Each stretch's skipped stations, and each stop's row with them between (TT-232).
            val between = (0 until last).map { index -> plan.skipped.filter { it.after == index } }
            val rowOfStop = mutableListOf<Int>()
            var nextRow = 0
            for (index in stops.indices) {
                rowOfStop += nextRow
                nextRow += 1 + if (index < last) between[index].size else 0
            }
            val place: Double? = when (moment) {
                Moment.AT_YOUR_STOP -> null
                Moment.AT_STATION -> rowOfStop[passed].toDouble()
                else -> rowOfStop[passed] + rowsPast(
                    times.fraction(passed, now),
                    if (passed < last) between[passed].map { it.along } else emptyList(),
                )
            }
            val built = mutableListOf<Stop>()
            for ((index, stop) in stops.withIndex()) {
                val shows = index > passed || (isComplete && index == last)
                val time = if (shows) formatter.time(times.time(index)) else null
                val stopIsLate = isLate && index > passed
                val scheduled = if (stopIsLate) formatter.time(times.scheduled(index)) else null
                built += Stop(
                    id = stop.station.id,
                    index = rowOfStop[index],
                    name = shortName(stop.station.name),
                    time = time,
                    isFirst = index == 0,
                    isYours = index == last,
                    isDone = index <= passed,
                    isNext = !isComplete && index == passed + 1,
                    isLate = stopIsLate,
                    scheduled = scheduled?.takeIf { it != time },
                )
                if (index >= last) continue
                for (skipped in between[index]) {
                    val row = built.size
                    built += Stop(
                        id = skipped.station.id,
                        index = row,
                        name = shortName(skipped.station.name),
                        time = null,
                        isFirst = false,
                        isYours = false,
                        isDone = hasPassed(row, place),
                        isNext = false,
                        isLate = false,
                        isSkipped = true,
                    )
                }
            }
            val button = when {
                isComplete -> Button.DONE
                undoable -> Button.NOT_ON_IT
                else -> Button.END
            }
            return RideDetails(
                moment = moment,
                title = Copy.text("trip.title", formatter.time(stops[0].departure)),
                onTrain = onTrain(plan, formatter),
                kicker = kicker,
                countdown = countdown,
                wish = if (isComplete) wish else null,
                late = if (isLate && !isComplete) Copy.text("onboard.late", TimeFormatter.duration(times.delayMinutes)) else null,
                stops = built,
                isExpress = plan.isExpress,
                rows = rows(built, place),
                trainPosition = place,
                passed = rowOfStop[passed],
                stretch = rowOfStop[passed].toDouble()..rowOfStop[min(passed + 1, last)].toDouble(),
                yoursIsNext = yoursIsNext,
                isClose = isClose,
                button = button,
            )
        }

        /** "You’re on the 5:13 PM": the ride's train by its scheduled departure from where you got on (D9). */
        fun onTrain(plan: RidePlan, formatter: TimeFormatter): String =
            Copy.text("onboard.youreOnThe", formatter.time(plan.stops.first().departure))

        /**
         * The train never goes back on screen (TT-220's rule, D60): a later delay moves the clock's position back a little
         * on the same stretch, and the train holds where it was instead.
         */
        fun forward(position: Double?, held: Double?, stretch: ClosedFloatingPointRange<Double>? = null): Double? {
            if (position == null || held == null) return position
            val low = stretch?.start ?: floor(position)
            val high = stretch?.endInclusive ?: (floor(position) + 1)
            // The iPhone's half-open range: the stretch's far end is the next one's start.
            if (position <= low || held < low || held >= high) return position
            return max(position, held)
        }

        /** How many rows past the stop it left the train is, [fraction] of the way to the next stop by the clock (TT-232). */
        fun rowsPast(fraction: Double, along: List<Double>): Double {
            if (along.isEmpty()) return fraction
            val knots = listOf(0.0) + along + listOf(FURTHEST)
            if (!knots.zipWithNext().all { (a, b) -> a < b }) return fraction * (along.size + 1)
            val rows = (0..along.size).map { it.toDouble() } + (along.size + FURTHEST)
            if (fraction >= FURTHEST) return rows.last()
            val index = knots.indexOfLast { it <= fraction }.coerceAtLeast(0)
            val share = (fraction - knots[index]) / (knots[index + 1] - knots[index])
            return rows[index] + share * (rows[index + 1] - rows[index])
        }

        /** A skipped station's ring turns to the accent once the train is at or past its row; at your stop (null) all have. */
        fun hasPassed(row: Int, position: Double?): Boolean = position == null || position >= row

        /** The rail's rows with the train at [position]; at your stop (null) the row before it stays drawn. */
        fun rows(stops: List<Stop>, position: Double?): List<Row> =
            rows(stops, passed = position?.let { floor(it).toInt() } ?: max(0, stops.size - 2))

        /**
         * Every row shows while there are seven at most (TT-271, D139). Longer, the boarding stop, the last stop passed and
         * your stop always show; stops passed before the last one fold; stops ahead all show while there are four at most,
         * else the next two, then a fold, then yours. A fold never hides a single stop.
         */
        fun rows(stops: List<Stop>, passed: Int): List<Row> {
            val last = stops.size - 1
            if (last < 0) return emptyList()
            if (stops.size <= MAX_ROWS) return stops.map { Row.StopRow(it) }
            val at = passed.coerceIn(0, last)
            val shown = mutableSetOf(0, at, last)
            val ahead = last - at
            for (index in (at + 1)..last) if (ahead <= 4 || index <= at + 2) shown += index
            for (index in 0..last) if (index !in shown && (index - 1) in shown && (index + 1) in shown) shown += index
            val rows = mutableListOf<Row>()
            for (index in 0..last) {
                if (index in shown) rows += Row.StopRow(stops[index]) else if ((index - 1) in shown) rows += Row.Fold(stops[index - 1].id)
            }
            return rows
        }
    }
}

/**
 * The ride strip on Schedule (the iPhone's `RideStrip`, TT-172, D93, D130): the train, the ride screen's kicker and
 * minutes. A tap opens Trip details in ride mode.
 */
data class RideStrip(
    /** "You’re on the 5:13 PM". */
    val train: String,
    /** "Clarkson in", …: the ride screen's kicker. */
    val line: String,
    /** "11 min" to your stop, or "Now" at it. */
    val countdown: String,
    /** The dot ripples while the phone or the feed places the train, grey on the timetable. */
    val isLive: Boolean,
) {
    companion object {
        fun of(plan: RidePlan, state: RideState, now: Instant, formatter: TimeFormatter): RideStrip? {
            val details = RideDetails.of(plan, state, now, formatter) ?: return null
            return RideStrip(details.onTrain, details.kicker, details.countdown, state.source != RidePositionSource.TIMETABLE)
        }
    }
}

/** The train a running ride is on, as Schedule marks its card (the iPhone's `RiddenTrain`, TT-256, D130). */
data class RiddenTrain(
    val key: TripKey,
    val originId: String,
    val destinationId: String,
    /** Your stop's expected time from the ride. */
    val arrival: Instant,
    /** That time is 1 min or more after the timetable's. */
    val isLate: Boolean,
)

/**
 * The ride's times as the screen, the strip and the ride card read them (the iPhone's `RideTimes`): the timetable moved by
 * the ride's delay (never earlier), and which stop the train last passed.
 */
class RideTimes private constructor(val plan: RidePlan, val last: Int, val delay: Double, val passed: Int) {
    val delayMinutes: Int get() = schoolRound(delay / 60).toInt()

    /** The stop's scheduled time: the departure at the origin, the arrival elsewhere. */
    fun scheduled(index: Int): Instant = if (index == 0) plan.stops[0].departure else plan.stops[index].arrival

    /** The stop's expected time. */
    fun time(index: Int): Instant = scheduled(index).plusSeconds(delay)

    /** Whole minutes until the stop's expected time, rounded up from the whole seconds. */
    fun minutes(index: Int, now: Instant): Int = ceil(schoolRound(time(index).secondsSince(now)) / 60).toInt()

    /** How far the train is from stop [index] to the next one by the clock, kept off both ends. */
    fun fraction(index: Int, now: Instant): Double {
        val to = min(index + 1, last)
        val leaves = plan.stops[index].departure.plusSeconds(delay)
        val reaches = plan.stops[to].arrival.plusSeconds(delay)
        val span = reaches.secondsSince(leaves)
        if (span <= 0) return 0.0
        return (now.secondsSince(leaves) / span).coerceIn(0.08, 0.92)
    }

    companion object {
        fun of(plan: RidePlan, state: RideState): RideTimes? {
            val stops = plan.stops
            if (stops.size < 2) return null
            val last = stops.size - 1
            // To the second, so a measured offset of a few microseconds does not tip a countdown over a minute.
            val delay = max(0.0, schoolRound(state.expectedArrival.secondsSince(stops[last].arrival)))
            fun index(id: String?): Int? = id?.let { wanted -> stops.indexOfFirst { it.station.id == wanted }.takeIf { it >= 0 } }
            val passed = when {
                state.phase == RidePhase.AT_YOUR_STOP || state.phase == RidePhase.ENDED -> last
                index(state.currentStop?.id) != null -> index(state.currentStop?.id)!!
                else -> max(0, (index(state.nextStop?.id) ?: last) - 1)
            }
            return RideTimes(plan, last, delay, passed)
        }

        /** Swift's `rounded()`: halves away from zero. */
        private fun schoolRound(value: Double): Double = sign(value) * floor(abs(value) + 0.5)
    }
}
