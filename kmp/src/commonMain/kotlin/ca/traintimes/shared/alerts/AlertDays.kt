package ca.traintimes.shared.alerts

import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.models.ServiceDay

/** An alert's days (the iPhone's `AlertDays`): ISO weekdays, Monday 1, and how they read. */
object AlertDays {
    val WEEK: List<Int> = (1..7).toList()

    private val SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val FULL = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    /** Repeat's first days: Monday to Friday for a weekday train, else its own day. */
    fun repeatDays(day: ServiceDay): List<Int> = if (day.isoWeekday <= 5) (1..5).toList() else listOf(day.isoWeekday)

    /** "Every day", "Mon to Fri", "Sat and Sun", or "Mon, Wed, Fri"; null for none. */
    fun summary(days: List<Int>): String? {
        val sorted = days.distinct().sorted()
        val first = sorted.firstOrNull() ?: return null
        val last = sorted.last()
        if (sorted.size == 7) return Copy.text("alert.days.every_day")
        if (sorted.size >= 3 && last - first == sorted.size - 1) return Copy.text("alert.days.range", shortName(first), shortName(last))
        if (sorted.size == 2) return Copy.text("alert.days.pair", shortName(first), shortName(last))
        return sorted.joinToString(", ") { shortName(it) }
    }

    /** My trains' days row (D129): "Every Mon" for one, "5 days" for four to six not in a row, else [summary]. */
    fun cardWords(days: List<Int>): String? {
        val sorted = days.distinct().sorted()
        val first = sorted.firstOrNull() ?: return null
        val last = sorted.last()
        if (sorted.size == 1) return Copy.text("alerts.days.every", shortName(first))
        val inARow = last - first == sorted.size - 1
        if (sorted.size in 4..6 && !inARow) return Copy.text("alerts.days.count", sorted.size)
        return summary(sorted)
    }

    /** A day tile tapped: lit, or unlit unless it is the last; with none lit, the train's own day and this one. */
    fun toggled(day: Int, days: List<Int>, ownDay: Int): List<Int> {
        val lit = days.toSet()
        if (lit.isEmpty()) return setOf(ownDay, day).sorted()
        if (day !in lit) return (lit + day).sorted()
        return if (lit.size == 1) lit.sorted() else (lit - day).sorted()
    }

    fun letter(isoWeekday: Int): String = SHORT[isoWeekday - 1].take(1)
    fun shortName(isoWeekday: Int): String = SHORT[isoWeekday - 1]
    fun fullName(isoWeekday: Int): String = FULL[isoWeekday - 1]
}
