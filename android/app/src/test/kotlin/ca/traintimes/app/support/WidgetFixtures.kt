package ca.traintimes.app.support

import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.widgets.WidgetFile
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * The widgets' sample (the iPhone's `WidgetFixtures` and board 6 of the TT-301 canvas): Wed Nov 11, 2026, Oakville ⇄
 * Union on Lakeshore West. From Oakville 7:28, 7:58 (saved on weekdays), the 8:06 express, 8:28, 8:58 and 9:28; from
 * Union 4:43, 5:13 (saved once) and 5:43 PM, and 11:43 PM; Wednesday to Friday.
 */
object WidgetFixtures {
    val wed = ServiceDay(2026, 11, 11)
    val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)
    val oakvilleToUnion = WidgetFile.RouteKey("OA", "UN")

    fun at(day: ServiceDay, time: String): Instant {
        val (hour, minute) = time.split(":").map { it.toInt() }
        return day.date(hour, minute)
    }

    private fun departure(day: ServiceDay, time: String, minutes: Int, prefix: String, express: Boolean = false, alertId: String? = null) =
        at(day, time).let { start ->
            WidgetFile.Departure(
                tripId = "$prefix-${time.replace(":", "")}-${day.gtfsDate}",
                serviceDay = day,
                departure = start,
                arrival = start + minutes.minutes,
                isExpress = express,
                isAlerted = alertId != null,
                alertId = alertId,
            )
        }

    fun file(saved: Boolean = true): WidgetFile {
        val days = listOf(wed, wed.adding(1), wed.adding(2))
        val out = days.flatMap { day ->
            listOf("07:28", "07:58", "08:06", "08:28", "08:58", "09:28").map { time ->
                departure(day, time, if (time == "08:06") 30 else 40, "LW", express = time == "08:06", alertId = if (saved && time == "07:58") "a" else null)
            }
        }
        val back = days.flatMap { day ->
            listOf("16:43", "17:13", "17:43", "23:43").map { time ->
                departure(day, time, 39, "UN", alertId = if (saved && time == "17:13" && day == wed) "b" else null)
            }
        }
        return WidgetFile(
            firstDay = wed,
            lastDay = wed.adding(2),
            openRoute = oakvilleToUnion,
            routes = listOf(
                WidgetFile.Timetable(
                    WidgetFile.Stop("OA", "Oakville GO"),
                    WidgetFile.Stop("UN", "Union Station GO"),
                    WidgetFile.TrainLine("LW", "Lakeshore West"),
                    out,
                    back,
                ),
            ),
            alerts = if (saved) {
                listOf(
                    WidgetFile.SavedDays("a", listOf(1, 2, 3, 4, 5), words = "Mon to Fri"),
                    WidgetFile.SavedDays("b", emptyList(), onceDay = 3, words = "Once"),
                )
            } else {
                emptyList()
            },
        )
    }
}
