package ca.traintimes.app.tripdetails

import ca.traintimes.app.design.TripStatus
import ca.traintimes.app.schedule.of
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.TrainTag
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.rules.BoardingRule
import ca.traintimes.shared.rules.isUsable
import kotlin.time.Instant

/**
 * Trip details' top card (the iPhone's `DepartureHero`, TT-274, D142): for every train, also departed and cancelled.
 * Times come formatted by the one formatter (D17); the words are kinds the view turns into strings.
 */
data class DepartureHero(
    val state: State,
    /** The kicker after any struck time. */
    val line: Line,
    /** "5:13 PM": the expected departure, drawn in ink inside [line] (delay-ink while late). */
    val time: String,
    /** The scheduled time, struck before [line]: while the train runs a minute or more late, and a cancelled train's. */
    val struck: String?,
    /** The big slot. */
    val number: Number,
    /** The number counts down; false shows the expected clock time. */
    val showsCountdown: Boolean,
    /** "On time", "9 min late", "Boarding now" or the grey "Scheduled"; null once the train has left or when it does not run. */
    val status: Status?,
    /** The next usable train's time today, for "Next train 8:51 AM" under a cancelled train. */
    val nextTrain: String?,
    /** The posted platform, "7"; null shows the dash pill. */
    val platform: String?,
    /** "Platform" and the pill: today's running trains only. */
    val showsPlatform: Boolean,
    /** The dash pulses while a platform may be posted any minute (D55). */
    val pillPulses: Boolean,
    /** Boarding at the platform (D114): the pill filled and "Boarding now". */
    val isBoarding: Boolean,
    /** The accent bolt after the big number: an express that runs and has not left. */
    val showsBolt: Boolean,
) {
    enum class State { RUNNING, DEPARTED, CANCELLED }

    /** The words before the big slot. */
    sealed interface Line {
        /** "5:13 PM departs in". */
        data object DepartsIn : Line

        /** "Departs at", "Departs tomorrow at", "Departs Monday at", "Departs Fri 13 at". */
        data class DepartsAt(val day: AtDay) : Line

        /** "departs at" after a struck time. */
        data object DepartsAtAfterStruck : Line

        /** The departure time alone, once departed. */
        data object Time : Line

        /** Cancelled: the struck time is all of it. */
        data object None : Line
    }

    /** Which day "Departs … at" names (TT-254). */
    sealed interface AtDay {
        data object Today : AtDay
        data object Tomorrow : AtDay
        data class Weekday(val name: String) : AtDay
        /** Beyond a week: "Fri 13". */
        data class Date(val weekday: String, val day: Int) : AtDay
    }

    sealed interface Number {
        /** "12 min" ("5 h 23 min" from an hour, D123). */
        data class Minutes(val text: String) : Number
        /** Its time has come and it still stands at the station. */
        data object Departing : Number
        /** The expected clock time. */
        data class Clock(val time: String) : Number
        data object Departed : Number
        /** "Cancelled" or "Stop skipped". */
        data class Cancelled(val status: TripStatus) : Number
    }

    /** The status line under the big slot: its words and the status whose ink and dot it takes. */
    sealed interface Status {
        val look: TripStatus

        /** The status's own words: "On time", or the grey "Scheduled". */
        data class Plain(override val look: TripStatus) : Status

        /** "9 min late". */
        data class Late(val minutes: Int) : Status {
            override val look: TripStatus get() = TripStatus.Delayed(minutes)
        }

        /** "Boarding now". */
        data object BoardingNow : Status {
            override val look: TripStatus get() = TripStatus.Boarding
        }
    }

    /** The scheduled time is struck while the train runs late (a cancelled train's is struck too). */
    val runsLate: Boolean get() = struck != null && state != State.CANCELLED

    companion object {
        /**
         * Any train (TT-274). [atDay] names another day over a clock time ("Departs tomorrow at", TT-254). [nextTrain]: the
         * next usable train's time, said under a cancelled train.
         */
        fun of(
            departure: Departure,
            now: Instant,
            showsCountdown: Boolean,
            pillPulses: Boolean,
            isToday: Boolean,
            atDay: AtDay,
            nextTrain: String?,
            formatter: TimeFormatter,
        ): DepartureHero {
            val phase = BoardingRule.phase(departure, now)
            val time = formatter.time(departure.departureTime)
            val scheduled = formatter.time(departure.trip.scheduledDeparture)
            // A minute or more late, by the minute shown (D17): the scheduled time is struck before the kicker.
            val runsLate = (departure.departureTime - departure.trip.scheduledDeparture).inWholeSeconds >= 60 && scheduled != time
            val platform = (departure.trip.platform as? Platform.Published)?.name
            val base = DepartureHero(
                state = State.RUNNING, line = Line.None, time = time, struck = null, number = Number.Clock(time),
                showsCountdown = false, status = null, nextTrain = null, platform = platform, showsPlatform = false,
                pillPulses = pillPulses, isBoarding = false, showsBolt = false,
            )
            if (!departure.isUsable) {
                return base.copy(
                    state = State.CANCELLED,
                    struck = scheduled,
                    number = Number.Cancelled(TripStatus.of(departure.status, formatter)),
                    nextTrain = nextTrain,
                )
            }
            val struck = if (runsLate) scheduled else null
            if (phase.isDeparted) return base.copy(state = State.DEPARTED, line = Line.Time, struck = struck, number = Number.Departed)
            val untilDeparture = (departure.departureTime - now).inWholeSeconds
            val isBoarding = phase == BoardingRule.Phase.Boarding
            // Its time has come and it has not left, so a position places it at the station: no clock time is left to show
            // and no minute to count, on any train.
            val isDeparting = untilDeparture <= 0
            val counts = showsCountdown || isDeparting
            val line = when {
                counts -> Line.DepartsIn
                runsLate -> Line.DepartsAtAfterStruck
                else -> Line.DepartsAt(atDay)
            }
            val number = when {
                isDeparting -> Number.Departing
                counts -> Number.Minutes(TimeFormatter.duration(maxOf(1, TimeFormatter.minutes(departure.departureTime, now))))
                else -> Number.Clock(time)
            }
            val delayed = departure.status as? TrainStatus.Delayed
            val status = when {
                isBoarding -> Status.BoardingNow
                delayed != null -> Status.Late(delayed.minutes)
                // Ring = Scheduled (D50), as on the train's card: without fresh live data the grey "Scheduled".
                else -> Status.Plain(TripStatus.of(departure.status, formatter).let { if (it.isLive) it else TripStatus.Scheduled })
            }
            return base.copy(
                line = line,
                struck = struck,
                number = number,
                showsCountdown = counts,
                status = status,
                showsPlatform = isToday,
                isBoarding = isBoarding,
                showsBolt = TrainTag.EXPRESS in departure.trip.tags,
            )
        }

        /** "Departs at" today; tomorrow, a weekday within a week, then a short date (the iPhone's `atLine`, TT-254). */
        fun atDay(day: ServiceDay, today: ServiceDay): AtDay = when {
            day <= today -> AtDay.Today
            day == today.adding(1) -> AtDay.Tomorrow
            today.daysTo(day) > WEEKDAY_REACH -> AtDay.Date(day.weekdayShort, day.day)
            else -> AtDay.Weekday(day.weekdayName)
        }

        /** Past this many days "Departs Friday at" names a date instead (the iPhone's `AlertsViewModel.weekdayReach`). */
        const val WEEKDAY_REACH = 6
    }
}

/**
 * The rest of Trip details (the iPhone's `TripDetails`, TT-274, D142): the fact lines and the stops card, every time
 * already formatted.
 */
data class TripDetails(
    val departure: Time,
    val arrival: Time,
    /** From the stopping-pattern rule (D35): the accent "Express" fact line. Never on a cancelled train. */
    val isExpress: Boolean,
    /** GO's timetable (TT-275, D143): "Bikes allowed" or "No bikes"; null when the feed says nothing, and when cancelled. */
    val bikes: Trip.Bikes?,
    /** "26 min ride": arrival minus departure of the two times shown. */
    val rideLine: String,
    /** Cancelled itself (not only a skipped stop): every time is struck, no fact lines. */
    val isTrainCancelled: Boolean,
    /** The train has left (`BoardingRule`): the rows in grey. */
    val hasDeparted: Boolean,
    /** Every stop, the two ends included (the route's two stations when the stops are not loaded). */
    val stops: List<Stop>,
    /** The stretches the train runs through, where the line's order is known (`GoNetwork.stationsBetween`). */
    val skips: List<Skip>,
    /** The Directions button after the origin's name (TT-188, D64). */
    val showsDirections: Boolean,
) {
    /** A time, and while 1 min or more late the scheduled one, struck under it. */
    data class Time(val value: String, val scheduled: String? = null, val isLate: Boolean = false)

    data class Stop(
        val id: String,
        val name: String,
        val time: Time,
        /** The first or last stop: headline type. */
        val isEnd: Boolean,
        /** The live feed says the train does not stop here: a cross on the rail and a struck time. */
        val isSkipped: Boolean,
        /** GO says the station has no step-free access (D143): "No step-free access" under the name. */
        val lacksStepFree: Boolean = false,
    )

    /** A stretch the train runs through without stopping, after the stop at [after]: "Skips 4 stations". */
    data class Skip(val after: Int, val count: Int)

    /** One row of the stops card, top to bottom. */
    sealed interface Row {
        val key: String

        data class StopRow(val stop: Stop, val index: Int) : Row {
            override val key: String get() = "stop.${stop.id}"
        }

        data class SkipRow(val skip: Skip) : Row {
            override val key: String get() = "skip.${skip.after}"
        }

        /** "3 more stops" (folded) or "Hide stops" (open); [hasSkip]: a skipped stretch lies inside the fold. */
        data class Fold(val hidden: Int, val isOpen: Boolean, val hasSkip: Boolean) : Row {
            override val key: String get() = "fold"
        }
    }

    /** The list folds from six stations, unless the live feed skips a stop (that row stays in view). */
    val folds: Boolean get() = stops.size >= FOLD_FROM && stops.none { it.isSkipped }

    /** The stops hidden while folded: all but the first two and the last two. */
    val hidden: IntRange? get() = if (folds) 2..(stops.size - 3) else null

    /**
     * The rows of the stops card: folded, the fold row after the second stop stands for the stops in [hidden] and any
     * skipped stretch among them (its bolt then sits on the fold row); open, the fold row ("Hide stops") stays in its
     * place and every stop and stretch shows.
     */
    fun rows(open: Boolean): List<Row> {
        val rows = mutableListOf<Row>()
        val hidden = hidden
        // The stretches that start inside the fold: from the second stop to the last hidden one.
        val folded = hidden?.let { (it.first - 1)..it.last }
        stops.forEachIndexed { index, stop ->
            val skip = skips.firstOrNull { it.after == index }
            if (hidden == null || folded == null) {
                rows += Row.StopRow(stop, index)
                skip?.let { rows += Row.SkipRow(it) }
                return@forEachIndexed
            }
            if (open || index !in hidden) rows += Row.StopRow(stop, index)
            if (index == folded.first) {
                val inside = skips.any { it.after in folded }
                rows += Row.Fold(hidden = hidden.count(), isOpen = open, hasSkip = !open && inside)
            }
            if (skip != null && (open || index !in folded)) rows += Row.SkipRow(skip)
        }
        return rows
    }

    companion object {
        /** From this many stations the stops card folds (D142); five or fewer show whole. */
        const val FOLD_FROM = 6

        /** Hamilton GO Centre: Lakeshore West forks past Aldershot, and no train passes it without ending there. */
        private const val HAMILTON_CENTRE = "HA"

        /**
         * The stretches between two stops where the train passes stations of its line (the iPhone's `skips(of:)`): West
         * Harbour and Hamilton GO Centre sit on two branches, so neither counts where the trip ends at the other.
         */
        fun skips(stops: List<Stop>, lineId: String?): List<Skip> {
            val between = lineId?.let { GoNetwork.stationsBetween(stops.map(Stop::id), it) } ?: return emptyList()
            return between.mapIndexedNotNull { index, stations ->
                val ends = listOf(stops[index].id, stops[index + 1].id)
                val passed = stations.filter { it.id != HAMILTON_CENTRE && !(it.id == "WR" && HAMILTON_CENTRE in ends) }
                if (passed.isEmpty()) null else Skip(after = index, count = passed.size)
            }
        }

        /** The expected time with the scheduled one struck while 1 min or more late, by the minute shown. */
        fun time(expected: Instant?, scheduled: Instant, formatter: TimeFormatter): Time {
            if (expected == null) return Time(formatter.time(scheduled))
            val value = formatter.time(expected)
            val struck = formatter.time(scheduled)
            val isLate = (expected - scheduled).inWholeSeconds >= 60 && struck != value
            return Time(value, if (isLate) struck else null, isLate)
        }
    }
}
