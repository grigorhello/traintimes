package ca.traintimes.shared.formatter

import ca.traintimes.shared.models.GoTime
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.secondsSince
import kotlin.math.roundToInt
import kotlin.time.Instant
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime

/** The Time format setting (TT-105). Since TT-262 the app always follows the phone's 12 or 24-hour setting. */
enum class TimeFormat { DEVICE, TWELVE_HOUR, TWENTY_FOUR_HOUR }

/**
 * The one formatter for every time in the app, in notifications and in the widgets (D17): the iPhone's `TimeFormatter`
 * (`Shared/TimeFormatter.swift`). Times are Toronto's whatever the phone's zone. In [TimeFormat.DEVICE] mode it follows
 * [deviceUsesTwentyFourHour], which the app reads from the phone (`DateFormat.is24HourFormat` on Android).
 */
data class TimeFormatter(
    val format: TimeFormat,
    val deviceUsesTwentyFourHour: Boolean = false,
) {
    val usesTwentyFourHour: Boolean
        get() = when (format) {
            TimeFormat.TWELVE_HOUR -> false
            TimeFormat.TWENTY_FOUR_HOUR -> true
            TimeFormat.DEVICE -> deviceUsesTwentyFourHour
        }

    /** Clock time in America/Toronto: "7:32 AM" or "07:32". Also the `%@` value for notification and toast strings. */
    fun time(instant: Instant): String {
        val local = instant.toLocalDateTime(GoTime.zone)
        val minute = local.minute.toString().padStart(2, '0')
        if (usesTwentyFourHour) return "${local.hour.toString().padStart(2, '0')}:$minute"
        val hour12 = if (local.hour % 12 == 0) 12 else local.hour % 12
        return "$hour12:$minute ${if (local.hour < 12) "AM" else "PM"}"
    }

    /** The timeline's rail labels (gridlines and the Now label): the clock time without AM or PM, "7:32" or "07:32". */
    fun railTime(instant: Instant): String = time(instant).substringBefore(' ')

    /** A day in America/Toronto as month and day, "Nov 7": a line notice reported on another day (D91). */
    fun shortDate(instant: Instant): String {
        val local = instant.toLocalDateTime(GoTime.zone)
        return "${ServiceDay.MONTHS_SHORT_NAMES[local.month.number - 1]} ${local.day}"
    }

    /** The next train's relative time: "in 12 min", "in 5 h 23 min", or "Departing" under 1 min. */
    fun relative(until: Instant, now: Instant): String {
        val minutes = minutes(until, now)
        if (minutes < 1) return Copy.text("schedule.departing")
        return Copy.text("schedule.in_wait", duration(minutes))
    }

    /** The freshness line: "Updated just now" under 1 min, else "Updated 4 min ago". */
    fun updated(at: Instant, now: Instant): String {
        val minutes = (now.secondsSince(at) / 60).toInt()
        if (minutes < 1) return Copy.text("schedule.updated_just_now")
        return Copy.text("schedule.updated_ago", duration(minutes))
    }

    /** A trip's length (TT-157, TT-198, D81): "40 min ride", "1 h 15 min ride", "2 h ride". */
    fun tripLength(from: Instant, to: Instant): String {
        val minutes = maxOf(0, (to.secondsSince(from) / 60).roundToInt())
        return Copy.text("schedule.trip_length", duration(minutes))
    }

    companion object {
        /**
         * A count of minutes, the one wording wherever minutes show (TT-246, D123): "45 min" under an hour, "1 h 20 min"
         * ("1 h" on the hour) under a day, then "1 d 5 h" ("2 d" on the day). The caller rounds the minutes its own way.
         * The alert server writes the same (`duration` in `server/src/copy.ts`).
         */
        fun duration(minutes: Int): String {
            val count = maxOf(0, minutes)
            if (count < 60) return Copy.text("duration.minutes", count)
            if (count < 24 * 60) {
                val hours = count / 60
                val rest = count % 60
                return if (rest == 0) Copy.text("duration.hours", hours) else Copy.text("duration.hours_minutes", hours, rest)
            }
            val days = count / 60 / 24
            val hours = count / 60 % 24
            return if (hours == 0) Copy.text("duration.days", days) else Copy.text("duration.days_hours", days, hours)
        }

        /**
         * The whole minutes from [now] to a train's departure, rounded down: the one count behind every "in 29 min", so
         * whatever else names the same wait (the gap pill, the first turn's sheet) says the same number (TT-267).
         */
        fun minutes(until: Instant, now: Instant): Int = (until.secondsSince(now) / 60).toInt()
    }
}
