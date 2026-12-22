package ca.traintimes.shared.models

import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/**
 * The GO service day (D18): trips after midnight belong to the previous service day and sort after 11:59 PM. The day
 * changes at [CUTOFF_HOUR] Toronto time (D24). Used by the day strip, trip identity (D9), alerts and the widgets.
 * The iPhone's `ServiceDay` (`Shared/ServiceDay.swift`).
 */
data class ServiceDay(val year: Int, val month: Int, val day: Int) : Comparable<ServiceDay> {
    private val date: LocalDate get() = LocalDate(year, month, day)

    /** "2026-11-05", the service date half of a trip's identity (D9). */
    override fun toString(): String = "${pad(year, 4)}-${pad(month, 2)}-${pad(day, 2)}"

    override fun compareTo(other: ServiceDay): Int = compareValuesBy(this, other, { it.year }, { it.month }, { it.day })

    /** The service day [days] after this one. */
    fun adding(days: Int): ServiceDay = of(date.plus(days, DateTimeUnit.DAY))

    /** Whole days from this service day to [other]: 1 for the next, -1 for the one before. */
    fun daysTo(other: ServiceDay): Int = date.daysUntil(other.date)

    /** 1 for Sunday through 7 for Saturday. */
    val weekday: Int get() = date.dayOfWeek.isoDayNumber % 7 + 1

    /** "Sun". */
    val weekdayShort: String get() = WEEKDAYS_SHORT[weekday - 1]

    /** "Sunday", as in "No direct trains on Sunday" (TT-115). */
    val weekdayName: String get() = WEEKDAYS[weekday - 1]

    /** The day as a Repeat alert's weekdays count it, ISO: 1 is Monday, 7 is Sunday. */
    val isoWeekday: Int get() = date.dayOfWeek.isoDayNumber

    /** "Sun, Nov 8". */
    val shortLabel: String get() = "$weekdayShort, ${MONTHS_SHORT_NAMES[month - 1]} $day"

    /** Noon in Toronto, safely inside the service day whatever the DST change. GTFS times count from noon minus 12 h. */
    val noon: Instant get() = date.atTime(12, 0).toInstant(GoTime.zone, TransitionHandler.USE_OFFSET_BEFORE)

    /** The moment of a wall-clock time on this service day in Toronto; times before 3:00 AM fall on the next calendar day (D24). */
    fun date(hour: Int, minute: Int): Instant {
        val calendarDay = if (hour < CUTOFF_HOUR) date.plus(1, DateTimeUnit.DAY) else date
        return calendarDay.atTime(hour, minute).toInstant(GoTime.zone, TransitionHandler.USE_OFFSET_BEFORE)
    }

    /** The moment [minutes] into this service day, as [minutesIntoServiceDay] counts them: 1480 is 00:40 the next morning. */
    fun date(minutesIntoDay: Int): Instant {
        val hour = minutesIntoDay / 60
        return date(if (hour >= 24) hour - 24 else hour, minutesIntoDay % 60)
    }

    /** The GTFS date, 20261109. */
    val dateKey: Int get() = year * 10_000 + month * 100 + day

    /** "20261105", the service date as GTFS and the alert server write it. */
    val gtfsDate: String get() = dateKey.toString()

    /**
     * A GTFS stop time on this service day. GTFS counts from noon minus 12 h, Toronto time, so a DST day and a time past
     * 24:00 land on the right moment: 25:10:00 is 1:10 AM the next morning, still this service day (D24).
     */
    fun gtfsTime(seconds: Int): Instant = noon.plusSeconds((seconds - 12 * 3600).toDouble())

    companion object {
        const val CUTOFF_HOUR = 3

        private val WEEKDAYS = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        private val WEEKDAYS_SHORT = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val MONTHS_SHORT_NAMES = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

        private fun of(date: LocalDate) = ServiceDay(date.year, date.month.number, date.day)

        /** The service day a moment belongs to: before 3:00 AM it is still the previous day. */
        fun containing(instant: Instant): ServiceDay {
            val local = instant.toLocalDateTime(GoTime.zone)
            return of(if (local.hour < CUTOFF_HOUR) local.date.minus(1, DateTimeUnit.DAY) else local.date)
        }

        /**
         * The calendar day a moment falls on in Toronto, with no 3:00 AM cutoff: Schedule's Today (TT-159, D52). A trip
         * after midnight still belongs to the service day it started on; only the screen's idea of "today" turns over.
         */
        fun calendarDayContaining(instant: Instant): ServiceDay = of(instant.toLocalDateTime(GoTime.zone).date)

        /**
         * Wall-clock minutes since the start of this moment's service day: 23:59 is 1439, 00:40 the next morning is
         * 1480. Sort trips by this, never by raw clock time.
         */
        fun minutesIntoServiceDay(instant: Instant): Int {
            val local = instant.toLocalDateTime(GoTime.zone)
            return (if (local.hour < CUTOFF_HOUR) local.hour + 24 else local.hour) * 60 + local.minute
        }

        /** Before 12 PM on Toronto's clock, not the service day's (TT-257, D131). */
        fun isBeforeNoon(instant: Instant): Boolean = instant.toLocalDateTime(GoTime.zone).hour < 12

        /** Parses "2026-11-05". */
        fun parse(string: String): ServiceDay? {
            val parts = string.split("-").mapNotNull { it.toIntOrNull() }
            return if (parts.size == 3) ServiceDay(parts[0], parts[1], parts[2]) else null
        }

        /** The service day of a GTFS date, 20261109. */
        fun fromDateKey(dateKey: Int): ServiceDay = ServiceDay(dateKey / 10_000, dateKey / 100 % 100, dateKey % 100)

        private fun pad(value: Int, width: Int) = value.toString().padStart(width, '0')
    }
}

/** A trip's identity (D9): service date plus the feed's trip id, never departure time. */
data class TripKey(val serviceDay: ServiceDay, val tripId: String)
