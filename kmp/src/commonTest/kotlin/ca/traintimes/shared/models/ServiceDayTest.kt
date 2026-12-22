package ca.traintimes.shared.models

import ca.traintimes.shared.support.utc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The iPhone's `ServiceDayTests`, case for case. */
class ServiceDayTest {
    @Test
    fun tripAfterMidnightBelongsToPreviousServiceDay() {
        val lateTrip = utc("2026-11-06T05:40:00Z") // 00:40 Toronto, Nov 6
        assertEquals(ServiceDay(2026, 11, 5), ServiceDay.containing(lateTrip))
        assertEquals("2026-11-06", ServiceDay.containing(utc("2026-11-06T08:00:00Z")).toString()) // 3:00 AM
    }

    @Test
    fun tripAt0040SortsAfter2359() {
        val lastEvening = utc("2026-11-06T04:59:00Z") // 23:59 Nov 5
        val afterMidnight = utc("2026-11-06T05:40:00Z") // 00:40 Nov 6
        val morning = utc("2026-11-05T12:32:00Z") // 07:32 Nov 5
        assertEquals(1439, ServiceDay.minutesIntoServiceDay(lastEvening))
        assertEquals(1480, ServiceDay.minutesIntoServiceDay(afterMidnight))
        val sorted = listOf(afterMidnight, lastEvening, morning).sortedBy { ServiceDay.minutesIntoServiceDay(it) }
        assertEquals(listOf(morning, lastEvening, afterMidnight), sorted)
        assertEquals(ServiceDay.containing(lastEvening), ServiceDay.containing(afterMidnight))
    }

    @Test
    fun serviceDayAcrossDstChanges() {
        // Spring forward 2026-03-08: 1:30 AM EST is still March 7's service day.
        assertEquals("2026-03-07", ServiceDay.containing(utc("2026-03-08T06:30:00Z")).toString())
        assertEquals("2026-03-08", ServiceDay.containing(utc("2026-03-08T07:00:00Z")).toString()) // 3:00 AM EDT
        // Fall back 2026-11-01: both 1:30 AMs belong to October 31.
        assertEquals("2026-10-31", ServiceDay.containing(utc("2026-11-01T05:30:00Z")).toString())
        assertEquals("2026-10-31", ServiceDay.containing(utc("2026-11-01T06:30:00Z")).toString())
    }

    @Test
    fun serviceDaysOrderAcrossMonthAndYear() {
        assertEquals("2026-12-31", ServiceDay.containing(utc("2027-01-01T06:00:00Z")).toString())
        assertTrue(ServiceDay(2026, 12, 31) < ServiceDay(2027, 1, 1))
    }

    /** TT-110 follow-up: a time before 3:00 AM is the next calendar morning, still on this service day. */
    @Test
    fun dateAfterMidnightFallsOnTheNextMorning() {
        val day = ServiceDay(2026, 11, 30)
        assertEquals(utc("2026-12-01T06:05:00Z"), day.date(1, 5)) // 1:05 AM Dec 1, across the month end
        assertEquals(day, ServiceDay.containing(day.date(1, 5)))
        assertEquals(utc("2026-12-01T04:59:00Z"), day.date(23, 59))
    }

    @Test
    fun dayStripLabels() {
        val thursday = ServiceDay(2026, 11, 5)
        assertEquals("Thu", thursday.weekdayShort)
        assertEquals("Sun", thursday.adding(3).weekdayShort)
        assertEquals("Sun, Nov 8", thursday.adding(3).shortLabel)
        assertEquals(ServiceDay(2027, 1, 1), ServiceDay(2026, 12, 31).adding(1))
        // Fall back on Nov 1 does not skip or repeat a day.
        assertEquals(ServiceDay(2026, 11, 2), ServiceDay(2026, 10, 31).adding(2))
    }
}
