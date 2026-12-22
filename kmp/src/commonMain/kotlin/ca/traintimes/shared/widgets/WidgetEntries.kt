package ca.traintimes.shared.widgets

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * One moment of a widget (the iPhone's `WidgetEntry`, TT-182): what the widgets draw. Times stay [Instant]s; the content
 * formats them with the one formatter. Android has no timeline: each update makes the entry for its own moment and asks
 * for the next update at [WidgetEntryBuilder.nextUpdate].
 */
data class WidgetEntry(
    val date: Instant,
    val state: State,
    /** The widget's Show (TT-257, D131), for its links: the app counts a tap with it (`widget_opened`'s `mode`). */
    val mode: WidgetMode = WidgetMode.ROUTE,
) {
    sealed interface State {
        /** No file, a file of another version, or the widget's route is not in it. */
        data object NotLoaded : State

        /** No route open in the app and none on the widget. */
        data object NoRoute : State

        /** The current service day is past the file's last day; the route is still known. */
        data class OutOfDate(val header: Header) : State

        /** After the service day's last train until 3 AM: when that train left, and the next day's first train. */
        data class NoMoreTrainsTonight(val header: Header, val since: Instant, val next: Train?) : State

        /** No train in the shown direction on the current service day: the next day with trains and its first train. */
        data class NoTrainsToday(val header: Header, val next: Train?) : State

        data class Trains(
            val header: Header,
            /** The next three trains, in time order; Your train is always among them while it is due. */
            val trains: List<Train>,
            /** From 2 h before an alerted train: its index, and the train that leaves first is Earlier. */
            val yourTrain: Int? = null,
            val earlier: Int? = null,
            /** The train that arrives first, when it is not the first to leave (a tie gets none). */
            val arrivesFirst: Int? = null,
            /** The last train of its service day, from 10 PM, with the next day's first train. */
            val lastTrain: Int? = null,
            val nextDayFirst: Train? = null,
            /** The trains that leave after the first one on its service day, three at most: Departures' "Next" line. */
            val later: List<Train> = emptyList(),
            /** The next six trains from this moment, on any day of the file: the large widget's rows. */
            val ahead: List<Train> = emptyList(),
        ) : State

        /** The trains whose bell is on (a switched-on alert, D70), on every route in the file, soonest first; never empty. */
        data class MyTrains(val saved: List<Saved>) : State

        /** A route with a second route beside it (TT-258, D132; Departures and the large only): each direction's next trains. */
        data class TwoRoutes(val ways: List<Way>) : State
    }

    /** One direction of [State.TwoRoutes]: its route and its next trains from this moment, six at most, never empty. */
    data class Way(val header: Header, val trains: List<Train>)

    data class Saved(
        /** Its route, in the direction it is saved in. */
        val header: Header,
        val train: Train,
        /** The trains that leave after it in its direction on its service day, three at most. */
        val after: List<Train>,
        /** Its alert's days (TT-258, D132): the large widget's days row. */
        val days: WidgetFile.SavedDays? = null,
    ) {
        val route: WidgetFile.RouteKey get() = WidgetFile.RouteKey(header.from.id, header.to.id)
    }

    data class Header(
        val from: WidgetFile.Stop,
        val to: WidgetFile.Stop,
        val line: WidgetFile.TrainLine?,
        /** Schedule on this direction at Now. */
        val link: String,
    )

    data class Train(
        val key: TripKey,
        val departure: Instant,
        val arrival: Instant,
        val isExpress: Boolean,
        /** The bell. */
        val isAlerted: Boolean,
        /** Trip details for the train. */
        val link: String,
    )

    /** The header, in the states that know the route; in My trains, the first saved train's route. */
    val header: Header?
        get() = when (val state = state) {
            State.NotLoaded, State.NoRoute -> null
            is State.OutOfDate -> state.header
            is State.NoMoreTrainsTonight -> state.header
            is State.NoTrainsToday -> state.header
            is State.Trains -> state.header
            is State.MyTrains -> state.saved.firstOrNull()?.header
            is State.TwoRoutes -> state.ways.firstOrNull()?.header
        }

    /** Every train the entry could draw. */
    val trainsShown: List<Train>
        get() = when (val state = state) {
            is State.Trains -> state.trains + state.later + state.ahead + listOfNotNull(state.nextDayFirst)
            is State.MyTrains -> state.saved.flatMap { listOf(it.train) + it.after }
            is State.TwoRoutes -> state.ways.flatMap { it.trains }
            else -> emptyList()
        }

    /**
     * Android writes minutes only in the hour before a train (D164 (l)): while one of its trains is that close, the widget
     * is updated on every minute, so its minutes are never a minute stale.
     */
    val updatesEachMinute: Boolean
        get() = trainsShown.any { train -> (train.departure - date).let { it > Duration.ZERO && it <= WidgetEntryBuilder.MINUTES_LEAD } }

    /** The departure is a minute away or less: the minutes read "now". */
    fun isLeaving(train: Train): Boolean = train.departure - date <= WidgetEntryBuilder.LEAVING_LEAD

    /** A link as this widget opens it, with its name and Show (`widget_opened`). */
    fun tagged(link: String, widget: WidgetKind): String = WidgetLink.tagged(link, widget, mode)

    /** Schedule on the widget's route at Now; with no route, the Schedule tab. */
    fun routeLink(widget: WidgetKind): String = tagged(header?.link ?: WidgetLink.route(null), widget)
}

/**
 * Builds a widget's entry from the widget file (the iPhone's `WidgetEntryBuilder`, TT-182, D107), pure, so the widgets
 * and the tests share it. In: the file, the widget's route (null is the app's open route), "Turn around at 12 PM", its
 * Show (TT-257, D131), its second route (TT-258, D132: Departures' and the large's Also show; null elsewhere) and now.
 * My trains lists the saved trains while there is one to come, else shows the open route turned around at 12 PM. A route
 * with a second route shows both directions ([WidgetEntry.State.TwoRoutes]), whatever "Turn around at 12 PM" says.
 */
object WidgetEntryBuilder {
    /** Turn-around on: From → To from 3 AM to 12 PM, To → From from 12 PM to 3 AM (D101). */
    const val TURN_AROUND_HOUR = 12

    /** The last train is marked from 10 PM. */
    const val LAST_TRAIN_HOUR = 22
    val YOUR_TRAIN_LEAD: Duration = 2.hours
    const val TRAIN_COUNT = 3

    /** The large widget's rows for one route, and each direction's trains in a pair (TT-258, D132). */
    const val AHEAD_COUNT = 6

    /** The last minute before a departure, when the minutes read "now" (TT-183). */
    val LEAVING_LEAD: Duration = 60.seconds

    /** Android's minutes (D164 (l)): only in the hour before a train; before that, the time alone or the day. */
    val MINUTES_LEAD: Duration = 60.minutes

    /** The next update is 3 h on at the latest, or at 3 AM if sooner, as the iPhone's timeline ends (D117). */
    val HORIZON: Duration = 3.hours

    /** The entry at one moment. */
    fun entry(
        file: WidgetFile?,
        route: WidgetFile.RouteKey?,
        turnsAround: Boolean,
        mode: WidgetMode = WidgetMode.ROUTE,
        second: WidgetSecondRoute? = null,
        at: Instant,
    ): WidgetEntry {
        if (file == null) return WidgetEntry(at, WidgetEntry.State.NotLoaded, mode)
        if (mode == WidgetMode.MY_TRAINS) myTrains(file, at)?.let { return WidgetEntry(at, it, mode) }
        // A route with a second route: both directions while both are in the file and one has a train left; else the
        // widget's route alone.
        if (mode == WidgetMode.ROUTE && second != null) {
            pairWays(file, route, second, at)?.let { ways ->
                val pair = WidgetEntry.State.TwoRoutes(
                    ways.mapNotNull { shown ->
                        val trains = shown.trains.filter { it.departure > at }.take(AHEAD_COUNT).map { train(it, shown) }
                        if (trains.isEmpty()) null else WidgetEntry.Way(shown.header, trains)
                    },
                )
                if (pair.ways.isNotEmpty()) return WidgetEntry(at, pair, mode)
            }
        }
        // A route, or My trains with no saved train to come: the widget's route, else the open route (My trains has none
        // of its own and keeps "Turn around at 12 PM" on).
        val shownRoute = if (mode == WidgetMode.MY_TRAINS) null else route
        val turns = if (mode == WidgetMode.MY_TRAINS) true else turnsAround
        val shown = direction(file, shownRoute, turns, at)
        val state = when {
            shown != null -> state(file, shown, at)
            shownRoute == null && file.openRoute == null -> WidgetEntry.State.NoRoute
            else -> WidgetEntry.State.NotLoaded
        }
        return WidgetEntry(at, state, mode)
    }

    /**
     * When the widget should be drawn again after [now]: on the next whole minute while it writes minutes
     * ([WidgetEntry.updatesEachMinute]), else at its next change (a departure, the minute before it, the hour before it,
     * 12 PM, 10 PM, 2 h before an alerted train), and 3 h on or at 3 AM at the latest.
     */
    fun nextUpdate(
        file: WidgetFile?,
        route: WidgetFile.RouteKey?,
        turnsAround: Boolean,
        mode: WidgetMode = WidgetMode.ROUTE,
        second: WidgetSecondRoute? = null,
        now: Instant,
    ): Instant {
        val cutoff = ServiceDay.containing(now).adding(1).date(ServiceDay.CUTOFF_HOUR, 0)
        val end = minOf(cutoff, now + HORIZON)
        val change = changes(file, route, turnsAround, mode, second, now, end).firstOrNull() ?: end
        val minute = if (entry(file, route, turnsAround, mode, second, now).updatesEachMinute) nextWholeMinute(now) else end
        return minOf(change, minute, end)
    }

    /** The next whole minute after [now], when a widget's minutes step. */
    fun nextWholeMinute(now: Instant): Instant = Instant.fromEpochSeconds(now.epochSeconds - now.epochSeconds.mod(60L) + 60)

    // My trains

    /** Every direction in the file with a saved train, with all its trains in time order. */
    private fun savedDirections(file: WidgetFile): List<Shown> = file.routes.flatMap { timetable ->
        listOf(timetable.key, timetable.key.reversed).mapNotNull { key ->
            val way = timetable.direction(key) ?: return@mapNotNull null
            if (way.trains.none { it.isAlerted }) return@mapNotNull null
            val header = WidgetEntry.Header(way.from, way.to, timetable.line, WidgetLink.route(key))
            Shown(key, header, way.trains.sortedWith(byDeparture))
        }
    }

    /**
     * The saved trains to come at [date], one per alert at its next departure, soonest first; null when there is none
     * (the file is past its last day, no alert is switched on, or every saved train has left for good).
     */
    fun myTrains(file: WidgetFile, date: Instant): WidgetEntry.State.MyTrains? {
        val today = ServiceDay.containing(date)
        if (today > file.lastDay) return null
        val seen = mutableSetOf<String>()
        val upcoming = savedDirections(file).flatMap { shown ->
            shown.trains.filter { it.isAlerted && it.departure > date }.map { shown to it }
        }.sortedWith(compareBy({ it.second.departure }, { it.second.tripId }))
        val next = upcoming.filter { (shown, departure) ->
            // One alert is one saved train; with no id each train is its own.
            seen.add(departure.alertId ?: "${shown.key.fromId}>${shown.key.toId}>${departure.tripId}")
        }
        if (next.isEmpty()) return null
        return WidgetEntry.State.MyTrains(
            next.map { (shown, departure) ->
                val after = shown.trains.filter { it.serviceDay == departure.serviceDay && it.departure > departure.departure }
                WidgetEntry.Saved(
                    header = shown.header,
                    train = train(departure, shown),
                    after = after.take(TRAIN_COUNT).map { train(it, shown) },
                    days = departure.alertId?.let { id -> file.alerts.firstOrNull { it.id == id } },
                )
            },
        )
    }

    // Direction

    private data class Shown(val key: WidgetFile.RouteKey, val header: WidgetEntry.Header, val trains: List<WidgetFile.Departure>)

    private val byDeparture = compareBy<WidgetFile.Departure>({ it.departure }, { it.tripId })

    private fun isAfternoon(date: Instant): Boolean = date >= ServiceDay.containing(date).date(TURN_AROUND_HOUR, 0)

    /** The direction the widget shows at [date]: its route (or the open route), turned around after 12 PM. */
    private fun direction(file: WidgetFile, route: WidgetFile.RouteKey?, turnsAround: Boolean, date: Instant): Shown? {
        val base = route ?: file.openRoute ?: return null
        val key = if (turnsAround && isAfternoon(date)) base.reversed else base
        val timetable = file.timetable(key) ?: return null
        val way = timetable.direction(key) ?: return null
        return Shown(key, WidgetEntry.Header(way.from, way.to, timetable.line, WidgetLink.route(key)), way.trains.sortedWith(byDeparture))
    }

    /**
     * A pair's two directions at [date] (TT-258, D132): the widget's route and the way back, the way back first from
     * 12 PM; or the widget's route and another one. Null when the file is past its last day, the widget has no route, the
     * second route is the first one, or either direction is not in the file: the widget then shows its route alone.
     */
    private fun pairWays(file: WidgetFile, route: WidgetFile.RouteKey?, second: WidgetSecondRoute, date: Instant): List<Shown>? {
        if (ServiceDay.containing(date) > file.lastDay) return null
        val keys = pairKeys(file, route, second, date) ?: return null
        val ways = keys.mapNotNull { direction(file, it, turnsAround = false, date = date) }
        return ways.takeIf { it.size == keys.size }
    }

    private fun pairKeys(file: WidgetFile, route: WidgetFile.RouteKey?, second: WidgetSecondRoute, date: Instant): List<WidgetFile.RouteKey>? {
        val base = route ?: file.openRoute ?: return null
        return when (second) {
            WidgetSecondRoute.WayBack -> if (isAfternoon(date)) listOf(base.reversed, base) else listOf(base, base.reversed)
            is WidgetSecondRoute.Other -> if (second.route == base) null else listOf(base, second.route)
        }
    }

    // State

    private fun state(file: WidgetFile, shown: Shown, date: Instant): WidgetEntry.State {
        val today = ServiceDay.containing(date)
        if (today > file.lastDay) return WidgetEntry.State.OutOfDate(shown.header)
        val last = shown.trains.lastOrNull { it.serviceDay == today }
            ?: return WidgetEntry.State.NoTrainsToday(shown.header, shown.trains.firstOrNull { it.serviceDay > today }?.let { train(it, shown) })
        val upcoming = shown.trains.filter { it.departure > date }
        if (last.departure <= date) {
            return WidgetEntry.State.NoMoreTrainsTonight(shown.header, last.departure, upcoming.firstOrNull()?.let { train(it, shown) })
        }

        var three = upcoming.take(TRAIN_COUNT)
        val yours = upcoming.firstOrNull { it.isAlerted && it.departure - date <= YOUR_TRAIN_LEAD }
        if (yours != null && yours !in three) three = upcoming.take(TRAIN_COUNT - 1) + yours
        val first = upcoming.first()
        val yourIndex = yours?.let { three.indexOf(it) }?.takeIf { it >= 0 }
        val earliestArrival = three.minOf { it.arrival }
        val arrivesFirst = three.indexOfFirst { it.arrival == earliestArrival }
            .takeIf { three.count { it.arrival == earliestArrival } == 1 && it != 0 }
        val lastIndex = three.indexOfFirst { isLast(it, shown.trains) && date >= it.serviceDay.date(LAST_TRAIN_HOUR, 0) }.takeIf { it >= 0 }
        return WidgetEntry.State.Trains(
            header = shown.header,
            trains = three.map { train(it, shown) },
            yourTrain = yourIndex,
            earlier = if (yourIndex != null && yourIndex != 0) 0 else null,
            arrivesFirst = arrivesFirst,
            lastTrain = lastIndex,
            nextDayFirst = lastIndex?.let { index ->
                shown.trains.firstOrNull { it.serviceDay > three[index].serviceDay }?.let { train(it, shown) }
            },
            later = upcoming.drop(1).takeWhile { it.serviceDay == first.serviceDay }.take(TRAIN_COUNT).map { train(it, shown) },
            ahead = upcoming.take(AHEAD_COUNT).map { train(it, shown) },
        )
    }

    private fun isLast(departure: WidgetFile.Departure, trains: List<WidgetFile.Departure>): Boolean =
        trains.lastOrNull { it.serviceDay == departure.serviceDay } == departure

    private fun train(departure: WidgetFile.Departure, shown: Shown) = WidgetEntry.Train(
        key = departure.key,
        departure = departure.departure,
        arrival = departure.arrival,
        isExpress = departure.isExpress,
        isAlerted = departure.isAlerted,
        link = WidgetLink.trip(departure.key, shown.key),
    )

    // Update times

    /** A departure's moments: it leaves, its minute of "now" starts, and its hour of minutes starts (D164 (l)). */
    private fun moments(departure: Instant): List<Instant> = listOf(departure, departure - LEAVING_LEAD, departure - MINUTES_LEAD)

    /**
     * When the entry changes after [start] and before [end] (the iPhone's `changes`, without WidgetKit's relevance and the
     * Lock Screen's hand-over): each departure in the direction shown then, the minute and the hour before it, 12 PM,
     * 10 PM, and 2 h before an alerted train. My trains: each saved train's moments, then, once the last saved train to
     * come has left, the open route's. A pair: each departure of both directions and 12 PM.
     */
    private fun changes(
        file: WidgetFile?,
        route: WidgetFile.RouteKey?,
        turnsAround: Boolean,
        mode: WidgetMode,
        second: WidgetSecondRoute?,
        start: Instant,
        end: Instant,
    ): List<Instant> {
        file ?: return emptyList()
        fun within(moments: List<Instant>) = moments.filter { it > start && it < end }.distinct().sorted()
        val noon = ServiceDay.containing(start).date(TURN_AROUND_HOUR, 0)
        if (mode == WidgetMode.ROUTE && second != null && pairWays(file, route, second, start) != null) {
            val keys = listOf(noon, start).mapNotNull { pairKeys(file, route, second, it) }.flatten().distinct()
            val moments = listOf(noon) + keys.flatMap { key ->
                direction(file, key, turnsAround = false, date = start)?.trains.orEmpty().flatMap { moments(it.departure) }
            }
            return within(moments)
        }
        var fallbackFrom = start
        val mine = mutableListOf<Instant>()
        if (mode == WidgetMode.MY_TRAINS) {
            val saved = savedDirections(file).flatMap { shown -> shown.trains.filter { it.isAlerted }.map { it.departure } }.filter { it > start }
            saved.forEach { mine += moments(it) }
            // The open route shows only once no saved train is left to come (at once with none).
            saved.maxOrNull()?.let { last ->
                if (last >= end) return within(mine)
                fallbackFrom = last
            }
        }
        val shownRoute = if (mode == WidgetMode.MY_TRAINS) null else route
        val turns = if (mode == WidgetMode.MY_TRAINS) true else turnsAround
        val moments = mutableListOf(noon, ServiceDay.containing(start).date(LAST_TRAIN_HOUR, 0))
        for (moment in listOf(fallbackFrom, noon)) {
            val shown = direction(file, shownRoute, turns, maxOf(moment, fallbackFrom)) ?: continue
            for (train in shown.trains) {
                moments += moments(train.departure)
                if (train.isAlerted) moments += train.departure - YOUR_TRAIN_LEAD
            }
        }
        return within(mine + moments.filter { it >= fallbackFrom })
    }
}
