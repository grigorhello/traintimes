package ca.traintimes.shared.widgets

import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.StationNames
import kotlin.math.ceil
import kotlin.math.max
import kotlin.time.Instant

// What the Home Screen widgets write (the iPhone's `Shared/WidgetContent.swift`, TT-183): each widget's entry as words,
// times and links, made here so the rules are unit tested and the Glance views only lay them out. Times come from the
// one formatter (D17). Android writes minutes only in the hour before a train (D164 (l)).

/** A time as the widgets draw it: the digits, with AM or PM apart so it can be smaller or left out. */
data class WidgetClock(
    /** "7:58", or "07:58" on the 24-hour clock. */
    val digits: String,
    /** "AM" or "PM"; null on the 24-hour clock. */
    val period: String?,
) {
    /** "7:58 AM". */
    val full: String get() = period?.let { "$digits $it" } ?: digits

    companion object {
        fun of(instant: Instant, formatter: TimeFormatter): WidgetClock {
            val parts = formatter.time(instant).split(" ", limit = 2)
            return WidgetClock(parts.first(), parts.getOrNull(1))
        }
    }
}

/** A line of a widget's message, its first value strong: "First train " and "5:43 AM". */
data class WidgetText(val pieces: List<Piece>) {
    data class Piece(val text: String, val isStrong: Boolean)

    val plain: String get() = pieces.joinToString("") { it.text }

    companion object {
        fun plain(text: String) = WidgetText(listOf(Piece(text, false)))

        /** A template with its first value strong and the rest plain: "First train tomorrow %1$@, arrives %2$@". */
        fun format(template: String, strong: String, vararg rest: String): WidgetText {
            val mark = "\u0001"
            val parts = Copy.format(template, listOf("$mark$strong$mark") + rest).split(mark)
            return WidgetText(parts.mapIndexedNotNull { index, part -> if (part.isEmpty()) null else Piece(part, index % 2 == 1) })
        }
    }
}

/** The header the widgets share: the line's tile and the stations by the names a widget has room for. */
data class WidgetHeaderContent(val line: WidgetFile.TrainLine?, val from: String, val to: String) {
    companion object {
        fun of(header: WidgetEntry.Header) =
            WidgetHeaderContent(header.line, StationNames.short(header.from.name), StationNames.short(header.to.name))
    }
}

/** A state with no train to show: its two lines. */
data class WidgetMessage(val title: String, val detail: WidgetText?) {
    companion object {
        /** "No more trains today" when the last train left before 6 PM, "tonight" after. */
        const val TONIGHT_HOUR = 18

        val notLoaded: WidgetMessage get() = WidgetMessage(Copy.text("widget.not_loaded.title"), WidgetText.plain(Copy.text("widget.not_loaded.body")))

        /** The message for an entry with no trains; null while it has some. Departures adds when the first train arrives. */
        fun of(entry: WidgetEntry, formatter: TimeFormatter, addsArrival: Boolean): WidgetMessage? = when (val state = entry.state) {
            is WidgetEntry.State.Trains, is WidgetEntry.State.MyTrains, is WidgetEntry.State.TwoRoutes -> null
            WidgetEntry.State.NotLoaded -> notLoaded
            WidgetEntry.State.NoRoute -> WidgetMessage(Copy.text("widget.no_route.title"), WidgetText.plain(Copy.text("widget.no_route.body")))
            is WidgetEntry.State.OutOfDate ->
                WidgetMessage(Copy.text("widget.out_of_date.title"), WidgetText.plain(Copy.text("widget.out_of_date.body")))
            is WidgetEntry.State.NoMoreTrainsTonight -> {
                val isEvening = ServiceDay.minutesIntoServiceDay(state.since) >= TONIGHT_HOUR * 60
                WidgetMessage(
                    Copy.text(if (isEvening) "widget.none_tonight.title" else "widget.none_today.title"),
                    state.next?.let { firstTrain(it, entry.date, formatter, addsArrival) },
                )
            }
            is WidgetEntry.State.NoTrainsToday -> WidgetMessage(
                Copy.text("widget.no_trains.title"),
                state.next?.let { train ->
                    val time = unbroken("${train.key.serviceDay.weekdayShort} ${formatter.time(train.departure)}")
                    WidgetText.format(Copy.templates.getValue("widget.no_trains.body"), time)
                },
            )
        }

        /** A time with no-break spaces, so a line never ends between "5:43" and "AM" or "Mon" and its time. */
        private fun unbroken(time: String) = time.replace(' ', '\u00A0')

        /** "First train 5:43 AM" (a later day's with its weekday); Departures: "First train tomorrow 5:43 AM, arrives 6:21 AM". */
        private fun firstTrain(train: WidgetEntry.Train, date: Instant, formatter: TimeFormatter, addsArrival: Boolean): WidgetText {
            val isTomorrow = train.key.serviceDay == ServiceDay.containing(date).adding(1)
            val time = unbroken(formatter.time(train.departure))
            val dayAndTime = if (isTomorrow) time else unbroken("${train.key.serviceDay.weekdayShort} $time")
            if (!addsArrival) return WidgetText.format(Copy.templates.getValue("widget.first_train"), dayAndTime)
            val arrival = unbroken(formatter.time(train.arrival))
            return if (isTomorrow) {
                WidgetText.format(Copy.templates.getValue("widget.first_train_tomorrow"), time, arrival)
            } else {
                WidgetText.format(Copy.templates.getValue("widget.first_train_arrives"), dayAndTime, arrival)
            }
        }
    }
}

/**
 * When a train leaves, as the widgets write it on Android (D164 (l)): "now" in its last minute, its minutes in the hour
 * before it, and farther out the time alone ("4:43 PM") on a route's rows today, or its day ("Today", "Tomorrow", the
 * weekday, "Fri 6" more than six days on) for a saved train and for any train of a later day. Never minutes that could
 * be stale: the widget is drawn again each minute while it shows some.
 */
sealed interface WidgetWhen {
    data object Now : WidgetWhen

    /** "11 min". */
    data class Countdown(val minutes: String) : WidgetWhen

    data class Day(val day: String) : WidgetWhen

    /** "4:43 PM": a route's train today, more than an hour away. */
    data class Time(val time: String) : WidgetWhen

    /** "in 11 min", "now", the day or the time, in one line. */
    val text: String
        get() = when (this) {
            Now -> Copy.text("widget.now")
            is Countdown -> Copy.text("widget.lock.in", minutes)
            is Day -> day
            is Time -> time
        }

    companion object {
        /** [isRoute]: a route's train, whose time stands in for its day while it leaves today. */
        fun of(train: WidgetEntry.Train, date: Instant, formatter: TimeFormatter, fullWeekday: Boolean, isRoute: Boolean = false): WidgetWhen {
            val lead = train.departure - date
            if (lead <= WidgetEntryBuilder.LEAVING_LEAD) return Now
            if (lead <= WidgetEntryBuilder.MINUTES_LEAD) return Countdown(WidgetCountdown.minutes(date, train.departure))
            val today = ServiceDay.containing(date)
            val day = train.key.serviceDay
            return when {
                day <= today -> if (isRoute) Time(formatter.time(train.departure)) else Day(Copy.text("widget.when.today"))
                day == today.adding(1) -> Day(Copy.text("widget.when.tomorrow"))
                today.daysTo(day) <= 6 -> Day(if (fullWeekday) day.weekdayName else day.weekdayShort)
                else -> Day(Copy.text("widget.when.date", day.weekdayShort, day.day))
            }
        }
    }
}

/** Next train, small (2×2): one train in the big slot, its minutes under it in the last hour, and one footer line. */
data class NextTrainContent(
    val header: WidgetHeaderContent?,
    val body: Body,
    /** The whole widget's tap: the big slot's train in Trip details, else Schedule on the route. */
    val link: String,
) {
    sealed interface Body {
        data class Train(val train: NextTrainContent.Train) : Body

        data class Message(val message: WidgetMessage) : Body
    }

    data class Train(
        /** The alerted train from 2 h before it, and every My trains train: "Your train" with the bell above the time. */
        val isYourTrain: Boolean,
        val time: WidgetClock,
        val isExpress: Boolean,
        /** "11 min" in the hour before the train; null before it (D164 (l)). */
        val countdown: String?,
        /** The last minute: "now" in the minutes' place. */
        val isLeavingNow: Boolean,
        /** The day's last train from 10 PM: "Last train" before the minutes. */
        val isLastTrain: Boolean,
        val footer: Footer?,
        /** My trains: "Today", "Tomorrow" or "Monday" in the minutes' place while the train is more than an hour away. */
        val day: String? = null,
    )

    data class Footer(val label: Label, val time: String, val mark: Mark?) {
        /** The train after the big slot's; the one that leaves before Your train; the next day's first. */
        enum class Label { THEN, EARLIER, FIRST }

        enum class Mark { EXPRESS, ALERT }
    }

    companion object {
        fun of(entry: WidgetEntry, formatter: TimeFormatter): NextTrainContent {
            val state = entry.state
            if (state is WidgetEntry.State.MyTrains && state.saved.isNotEmpty()) return mine(state, entry, formatter)
            val header = entry.header?.let(WidgetHeaderContent::of)
            if (state !is WidgetEntry.State.Trains || state.trains.isEmpty()) {
                val message = WidgetMessage.of(entry, formatter, addsArrival = false) ?: WidgetMessage.notLoaded
                return NextTrainContent(header, Body.Message(message), entry.routeLink(WidgetKind.NEXT_TRAIN))
            }
            val index = state.yourTrain?.takeIf { it in state.trains.indices } ?: 0
            val train = state.trains[index]
            val isLast = state.lastTrain == index
            val earlier = state.earlier
            val footer = when {
                isLast -> state.nextDayFirst?.let { Footer(Footer.Label.FIRST, formatter.time(it.departure), null) }
                earlier != null && earlier != index && earlier in state.trains.indices ->
                    Footer(Footer.Label.EARLIER, formatter.time(state.trains[earlier].departure), null)
                index + 1 in state.trains.indices -> {
                    val then = state.trains[index + 1]
                    if (then.key.serviceDay == train.key.serviceDay) {
                        val mark = if (then.isAlerted) Footer.Mark.ALERT else if (then.isExpress) Footer.Mark.EXPRESS else null
                        Footer(Footer.Label.THEN, formatter.time(then.departure), mark)
                    } else {
                        // The day's last train before 10 PM: the train after it is another day's first.
                        Footer(Footer.Label.FIRST, formatter.time(then.departure), null)
                    }
                }
                else -> null
            }
            val `when` = WidgetWhen.of(train, entry.date, formatter, fullWeekday = true, isRoute = true)
            return NextTrainContent(
                header = header,
                body = Body.Train(
                    Train(
                        isYourTrain = state.yourTrain == index,
                        time = WidgetClock.of(train.departure, formatter),
                        isExpress = train.isExpress,
                        countdown = (`when` as? WidgetWhen.Countdown)?.minutes,
                        isLeavingNow = `when` == WidgetWhen.Now,
                        isLastTrain = isLast,
                        footer = footer,
                        day = (`when` as? WidgetWhen.Day)?.day,
                    ),
                ),
                link = entry.tagged(train.link, WidgetKind.NEXT_TRAIN),
            )
        }

        /** My trains (TT-257, D131): the next saved train, and "Then" naming the saved train after it, or the train after it. */
        private fun mine(mine: WidgetEntry.State.MyTrains, entry: WidgetEntry, formatter: TimeFormatter): NextTrainContent {
            val first = mine.saved.first()
            val then = mine.saved.getOrNull(1)
            val next = first.after.firstOrNull()
            val footer = when {
                then != null -> {
                    val time = formatter.time(then.train.departure)
                    val day = then.train.key.serviceDay
                    Footer(Footer.Label.THEN, if (day == first.train.key.serviceDay) time else "${day.weekdayShort} $time", null)
                }
                next != null -> Footer(Footer.Label.THEN, formatter.time(next.departure), if (next.isExpress) Footer.Mark.EXPRESS else null)
                else -> null
            }
            val `when` = WidgetWhen.of(first.train, entry.date, formatter, fullWeekday = true)
            return NextTrainContent(
                header = WidgetHeaderContent.of(first.header),
                body = Body.Train(
                    Train(
                        isYourTrain = true,
                        time = WidgetClock.of(first.train.departure, formatter),
                        isExpress = first.train.isExpress,
                        countdown = (`when` as? WidgetWhen.Countdown)?.minutes,
                        isLeavingNow = `when` == WidgetWhen.Now,
                        isLastTrain = false,
                        footer = footer,
                        day = (`when` as? WidgetWhen.Day)?.day,
                    ),
                ),
                link = entry.tagged(first.train.link, WidgetKind.NEXT_TRAIN),
            )
        }
    }
}

/**
 * Departures, medium (4×2; TT-257, D131): two train rows, or one row and a "Next" line. My trains: the next saved train of
 * each of two routes; with saved trains on one route only, its next two; with one saved train, it and the trains after it.
 * A route: the next train and "Next" with the three after it that day, or "First" and the next day's first train when it
 * is the day's last. A route with a second route (TT-258, D132): each direction's next train with the two after it.
 */
data class DeparturesContent(
    /** The route over a message, or over a route's one row; My trains' and a pair's rows carry their own. */
    val header: WidgetHeaderContent?,
    val body: Body,
    /** A tap outside the trains: Schedule on the widget's route at Now; in My trains, the My trains tab. */
    val link: String,
) {
    sealed interface Body {
        data class Rows(val first: Row, val second: Second?) : Body

        data class Message(val message: WidgetMessage) : Body
    }

    sealed interface Second {
        data class Row(val row: DeparturesContent.Row) : Second

        /** "Next 8:06 8:28 8:58": the trains after the first row's on its service day, three at most. */
        data class Next(val trains: List<Later>) : Second

        /** "First 5:43 AM": the first row's train is the day's last, so the next day's first train. */
        data class First(val train: Later) : Second
    }

    data class Row(
        val header: WidgetHeaderContent,
        /** The bell beside the route: a saved train. */
        val isSaved: Boolean,
        val time: WidgetClock,
        val isExpress: Boolean,
        /** "8:38", no AM or PM. */
        val arrival: String,
        /** A route beside another: the two trains after it that day ("8:06", "8:28"), in the arrival's place. */
        val nextTimes: List<String> = emptyList(),
        val `when`: WidgetWhen,
        /** The first row: its minutes in the accent. */
        val isLead: Boolean,
        val link: String,
    )

    data class Later(val time: String, val link: String)

    companion object {
        fun of(entry: WidgetEntry, formatter: TimeFormatter): DeparturesContent {
            val kind = WidgetKind.DEPARTURES
            fun row(header: WidgetEntry.Header, train: WidgetEntry.Train, `when`: WidgetWhen, isLead: Boolean, isSaved: Boolean = false) = Row(
                header = WidgetHeaderContent.of(header),
                isSaved = isSaved,
                time = WidgetClock.of(train.departure, formatter),
                isExpress = train.isExpress,
                arrival = formatter.railTime(train.arrival),
                `when` = `when`,
                isLead = isLead,
                link = entry.tagged(train.link, kind),
            )
            fun next(trains: List<WidgetEntry.Train>): Second? =
                if (trains.isEmpty()) null else Second.Next(trains.map { Later(formatter.railTime(it.departure), entry.tagged(it.link, kind)) })
            fun routeWhen(train: WidgetEntry.Train) = WidgetWhen.of(train, entry.date, formatter, fullWeekday = false, isRoute = true)
            fun savedWhen(train: WidgetEntry.Train) = WidgetWhen.of(train, entry.date, formatter, fullWeekday = false)

            val state = entry.state
            return when {
                state is WidgetEntry.State.TwoRoutes && state.ways.isNotEmpty() -> {
                    fun wayRow(way: WidgetEntry.Way, isLead: Boolean): Row {
                        val train = way.trains.first()
                        val nextTimes = way.trains.drop(1).takeWhile { it.key.serviceDay == train.key.serviceDay }.take(2)
                            .map { formatter.railTime(it.departure) }
                        return row(way.header, train, routeWhen(train), isLead).copy(nextTimes = nextTimes)
                    }
                    val second = state.ways.getOrNull(1)?.let { Second.Row(wayRow(it, isLead = false)) }
                    DeparturesContent(null, Body.Rows(wayRow(state.ways.first(), isLead = true), second), entry.routeLink(kind))
                }
                state is WidgetEntry.State.MyTrains && state.saved.isNotEmpty() -> {
                    val first = state.saved.first()
                    val others = state.saved.drop(1)
                    // The soonest saved train of another route, else the next one on the same route, else the trains after it.
                    val other = others.firstOrNull { it.route != first.route } ?: others.firstOrNull()
                    val second = other?.let { Second.Row(row(it.header, it.train, savedWhen(it.train), isLead = false, isSaved = it.train.isAlerted)) }
                        ?: next(first.after)
                    val lead = row(first.header, first.train, savedWhen(first.train), isLead = true, isSaved = first.train.isAlerted)
                    DeparturesContent(null, Body.Rows(lead, second), entry.tagged(WidgetLink.alerts(), kind))
                }
                state is WidgetEntry.State.Trains && state.trains.isNotEmpty() -> {
                    val train = state.trains.first()
                    // The day's last train: the next day's first in the lower half rather than nothing.
                    val first = if (state.later.isEmpty()) state.nextDayFirst ?: state.trains.getOrNull(1) else null
                    val second = first?.let { Second.First(Later(formatter.time(it.departure), entry.tagged(it.link, kind))) } ?: next(state.later)
                    DeparturesContent(
                        WidgetHeaderContent.of(state.header),
                        Body.Rows(row(state.header, train, routeWhen(train), isLead = true), second),
                        entry.routeLink(kind),
                    )
                }
                else -> DeparturesContent(
                    entry.header?.let(WidgetHeaderContent::of),
                    Body.Message(WidgetMessage.of(entry, formatter, addsArrival = true) ?: WidgetMessage.notLoaded),
                    entry.routeLink(kind),
                )
            }
        }
    }
}

/**
 * The large widget (4×4; TT-258, D132): trains under their routes. My trains: "My trains" over the saved trains that
 * leave soonest, grouped by route, each with its alert's days, as many as fit, then "+2 more" with the soonest hidden
 * train's line and day. A route with a second route: each direction's next three trains; one route: its next six.
 */
data class LargeContent(val body: Body, val link: String) {
    sealed interface Body {
        /** [title]: the bell and "My trains" on top. [more]: the saved trains left out. */
        data class Sections(val sections: List<Section>, val title: Boolean, val more: More?) : Body

        data class Message(val header: WidgetHeaderContent?, val message: WidgetMessage) : Body
    }

    data class Section(val header: WidgetHeaderContent, val rows: List<Row>)

    data class Row(
        val time: WidgetClock,
        val isExpress: Boolean,
        /** "8:38", no AM or PM. */
        val arrival: String,
        val `when`: WidgetWhen,
        /** The first row: its minutes in the accent. */
        val isLead: Boolean,
        /** A saved train's days row; null on a route's rows. */
        val days: Days?,
        val link: String,
    )

    /** The My trains card's days (TT-253): seven dots from Monday and the words. */
    data class Days(val dots: List<Dot>, val words: String) {
        enum class Dot { OFF, ON, RING }

        companion object {
            fun of(days: WidgetFile.SavedDays) = Days(
                (1..7).map { day -> if (day in days.weekdays) Dot.ON else if (days.onceDay == day) Dot.RING else Dot.OFF },
                days.words,
            )
        }
    }

    /** "+2 more" and "Lakeshore East, Sat". */
    data class More(val count: String, val detail: String?)

    companion object {
        const val SAVED_ROWS = 4
        const val PAIR_ROWS = 3

        /** The large's room for saved trains in dp: a 4×4 widget about 356 dp tall on the Pixel 9, less margins, title and "+2 more". */
        const val SAVED_ROOM = 286
        const val MORE_HEIGHT = 17
        const val SAVED_ROW_HEIGHT = 52
        const val SECTION_HEIGHT = 32

        fun of(entry: WidgetEntry, formatter: TimeFormatter): LargeContent {
            val kind = WidgetKind.LARGE
            fun row(train: WidgetEntry.Train, `when`: WidgetWhen, isLead: Boolean, days: Days?) = Row(
                time = WidgetClock.of(train.departure, formatter),
                isExpress = train.isExpress,
                arrival = formatter.railTime(train.arrival),
                `when` = `when`,
                isLead = isLead,
                days = days,
                link = entry.tagged(train.link, kind),
            )
            fun routeRows(trains: List<WidgetEntry.Train>, leads: Boolean) = trains.mapIndexed { index, train ->
                row(train, WidgetWhen.of(train, entry.date, formatter, fullWeekday = false, isRoute = true), leads && index == 0, null)
            }
            val state = entry.state
            return when {
                state is WidgetEntry.State.MyTrains && state.saved.isNotEmpty() -> {
                    val groups = mutableListOf<Pair<WidgetEntry.Header, MutableList<Row>>>()
                    var used = 0
                    var listed = 0
                    for ((index, saved) in state.saved.take(SAVED_ROWS).withIndex()) {
                        // Soonest first while they fit: a train that would not stops the list, so none after it jumps ahead.
                        val group = groups.firstOrNull { (header, _) -> header.from.id == saved.header.from.id && header.to.id == saved.header.to.id }
                        val cost = SAVED_ROW_HEIGHT + if (group == null) SECTION_HEIGHT else 0
                        val room = SAVED_ROOM + if (index == state.saved.size - 1) MORE_HEIGHT else 0
                        if (used + cost > room) break
                        used += cost
                        listed += 1
                        val made = row(
                            saved.train,
                            WidgetWhen.of(saved.train, entry.date, formatter, fullWeekday = false),
                            isLead = index == 0,
                            days = saved.days?.let(Days::of),
                        )
                        if (group != null) group.second += made else groups += saved.header to mutableListOf(made)
                    }
                    val hidden = state.saved.drop(listed)
                    val more = hidden.firstOrNull()?.let { first ->
                        val day = WidgetWhen.of(first.train, entry.date, formatter, fullWeekday = false).text
                        val detail = first.header.line?.let { Copy.text("widget.large.more_detail", it.name, day) } ?: day
                        More(Copy.text("widget.large.more", hidden.size), detail)
                    }
                    LargeContent(
                        Body.Sections(groups.map { (header, rows) -> Section(WidgetHeaderContent.of(header), rows) }, title = true, more = more),
                        entry.tagged(WidgetLink.alerts(), kind),
                    )
                }
                state is WidgetEntry.State.TwoRoutes && state.ways.isNotEmpty() -> LargeContent(
                    Body.Sections(
                        state.ways.mapIndexed { index, way ->
                            Section(WidgetHeaderContent.of(way.header), routeRows(way.trains.take(PAIR_ROWS), leads = index == 0))
                        },
                        title = false,
                        more = null,
                    ),
                    entry.routeLink(kind),
                )
                state is WidgetEntry.State.Trains && state.trains.isNotEmpty() -> {
                    val ahead = state.ahead.ifEmpty { state.trains }
                    LargeContent(
                        Body.Sections(
                            listOf(Section(WidgetHeaderContent.of(state.header), routeRows(ahead.take(WidgetEntryBuilder.AHEAD_COUNT), leads = true))),
                            title = false,
                            more = null,
                        ),
                        entry.routeLink(kind),
                    )
                }
                else -> LargeContent(
                    Body.Message(
                        entry.header?.let(WidgetHeaderContent::of),
                        WidgetMessage.of(entry, formatter, addsArrival = true) ?: WidgetMessage.notLoaded,
                    ),
                    entry.routeLink(kind),
                )
            }
        }
    }
}

/**
 * The minutes to a departure as the widgets write them (TT-183, D113): "11 min", whole minutes rounded up, so the number
 * steps on the minute the widget is drawn again; "1 h" at an hour (TT-246, D123).
 */
object WidgetCountdown {
    fun minutes(now: Instant, departure: Instant): String = TimeFormatter.duration(wholeMinutes(now, departure))

    fun wholeMinutes(now: Instant, departure: Instant): Int =
        max(0, ceil((departure - now).inWholeMilliseconds / 60_000.0).toInt())
}
