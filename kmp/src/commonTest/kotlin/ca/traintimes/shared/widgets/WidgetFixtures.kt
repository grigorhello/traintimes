package ca.traintimes.shared.widgets

import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.GoTime
import ca.traintimes.shared.models.ServiceDay
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime

/**
 * The iPhone's widget test file (`WidgetEntryBuilderTests`), Oakville ⇄ Union, Wed Nov 11 to Fri Nov 13, 2026; times are on
 * the service day, so 00:40 is the next morning. From Oakville: 6:00, 7:00, the 7:10 express (25 min, so it arrives before
 * the 7:00), 8:00, 9:45, 10:15, 11:30 (alerted on Wednesday), 12:30, 23:30 and 00:40. From Union: 12:15, 17:00, 18:00, 23:00.
 */
object WidgetFixtures {
    val wed = ServiceDay(2026, 11, 11)
    val thu = wed.adding(1)
    val fri = wed.adding(2)
    val oakvilleToUnion = WidgetFile.RouteKey("OA", "UN")
    val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)
    val oakville = WidgetFile.Stop("OA", "Oakville GO")
    val union = WidgetFile.Stop("UN", "Union Station GO")
    val lakeshoreWest = WidgetFile.TrainLine("LW", "Lakeshore West", "#8B1A31")

    fun at(day: ServiceDay, time: String): Instant {
        val (hour, minute) = time.split(":").map { it.toInt() }
        return day.date(hour, minute)
    }

    fun departure(
        day: ServiceDay,
        time: String,
        minutes: Int = 40,
        express: Boolean = false,
        alerted: Boolean = false,
        prefix: String = "LW",
        alertId: String? = null,
    ): WidgetFile.Departure {
        val start = at(day, time)
        return WidgetFile.Departure(
            tripId = "$prefix-${time.replace(":", "")}-${day.gtfsDate}",
            serviceDay = day,
            departure = start,
            arrival = start + minutes.minutes,
            isExpress = express,
            isAlerted = alerted,
            alertId = alertId,
        )
    }

    fun file(
        days: List<ServiceDay> = listOf(wed, thu, fri),
        outbound: List<WidgetFile.Departure>? = null,
        openRoute: WidgetFile.RouteKey? = oakvilleToUnion,
    ): WidgetFile {
        val out = outbound ?: days.flatMap { day ->
            listOf("06:00", "07:00", "08:00", "09:45", "10:15", "11:30", "12:30", "23:30", "00:40").map { time ->
                departure(day, time, alerted = day == wed && time == "11:30")
            } + departure(day, "07:10", minutes = 25, express = true)
        }
        val inbound = days.flatMap { day -> listOf("12:15", "17:00", "18:00", "23:00").map { departure(day, it, prefix = "UN") } }
        return WidgetFile(
            firstDay = wed,
            lastDay = fri,
            openRoute = openRoute,
            routes = listOf(WidgetFile.Timetable(oakville, union, lakeshoreWest, out.reversed(), inbound)),
        )
    }

    fun entry(
        day: ServiceDay,
        time: String,
        file: WidgetFile? = file(),
        route: WidgetFile.RouteKey? = null,
        turnsAround: Boolean = true,
        mode: WidgetMode = WidgetMode.ROUTE,
        second: WidgetSecondRoute? = null,
    ): WidgetEntry = WidgetEntryBuilder.entry(file, route, turnsAround, mode, second, at(day, time))

    /** "HH:mm" of each train, to compare lists quickly. */
    fun times(trains: List<WidgetEntry.Train>?): List<String> = trains.orEmpty().map { clock(it.departure) }

    fun clock(instant: Instant): String {
        val local = instant.toLocalDateTime(GoTime.zone)
        return "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
    }

    /**
     * My trains on two routes (the iPhone's `WidgetFixtures.commuteFile`): Oakville → Union with the 7:58 saved on
     * weekdays (alert "a") and Union → Oakville with the 5:13 PM saved (alert "b"), Wednesday to Friday.
     */
    fun commuteFile(saved: Boolean = true): WidgetFile {
        val days = listOf(wed, thu, fri)
        val out = days.flatMap { day ->
            listOf("07:28", "07:58", "08:06", "08:28", "08:58").map { time ->
                departure(day, time, express = time == "08:06", alerted = saved && time == "07:58", alertId = if (saved && time == "07:58") "a" else null)
            }
        }
        val inbound = days.flatMap { day ->
            listOf("16:43", "17:13", "17:43").map { time ->
                departure(day, time, prefix = "UN", alerted = saved && time == "17:13", alertId = if (saved && time == "17:13") "b" else null)
            }
        }
        return WidgetFile(
            firstDay = wed,
            lastDay = fri,
            openRoute = oakvilleToUnion,
            routes = listOf(WidgetFile.Timetable(oakville, union, lakeshoreWest, out, inbound)),
            alerts = if (saved) {
                listOf(
                    WidgetFile.SavedDays("a", listOf(1, 2, 3, 4, 5), words = "Weekdays"),
                    WidgetFile.SavedDays("b", emptyList(), onceDay = 3, words = "Wed only"),
                )
            } else {
                emptyList()
            },
        )
    }
}
