package ca.traintimes.shared.formatter

import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.support.utc
import kotlin.test.Test
import kotlin.test.assertEquals

/** The iPhone's `TimeFormatterTests`, case for case. */
class TimeFormatterTest {
    private val twelve = TimeFormatter(TimeFormat.TWELVE_HOUR)
    private val twentyFour = TimeFormatter(TimeFormat.TWENTY_FOUR_HOUR)

    @Test
    fun twelveAndTwentyFourHourInToronto() {
        val morning = utc("2026-11-05T12:32:00Z") // 7:32 EST
        val evening = utc("2026-11-05T23:05:00Z") // 18:05 EST
        val afterMidnight = utc("2026-11-06T05:40:00Z") // 00:40 EST
        assertEquals("7:32 AM", twelve.time(morning))
        assertEquals("6:05 PM", twelve.time(evening))
        assertEquals("12:40 AM", twelve.time(afterMidnight))
        assertEquals("07:32", twentyFour.time(morning))
        assertEquals("18:05", twentyFour.time(evening))
        assertEquals("00:40", twentyFour.time(afterMidnight))
    }

    /** Time pills and gridline labels drop AM and PM (TT-113). */
    @Test
    fun railTimeDropsTheDayPeriod() {
        val morning = utc("2026-11-05T12:32:00Z")
        val evening = utc("2026-11-05T23:05:00Z")
        assertEquals("7:32", twelve.railTime(morning))
        assertEquals("6:05", twelve.railTime(evening))
        assertEquals("07:32", twentyFour.railTime(morning))
        assertEquals("18:05", twentyFour.railTime(evening))
    }

    /** The iPhone reads the locale's hour cycle; Android passes the phone's 24-hour setting. */
    @Test
    fun deviceModeFollowsThePhonesSetting() {
        val date = utc("2026-11-05T23:05:00Z")
        assertEquals("6:05 PM", TimeFormatter(TimeFormat.DEVICE, deviceUsesTwentyFourHour = false).time(date))
        assertEquals("18:05", TimeFormatter(TimeFormat.DEVICE, deviceUsesTwentyFourHour = true).time(date))
    }

    @Test
    fun springForwardDay() {
        // 2026-03-08: 1:59 AM EST is followed by 3:00 AM EDT.
        assertEquals("01:59", twentyFour.time(utc("2026-03-08T06:59:00Z")))
        assertEquals("03:00", twentyFour.time(utc("2026-03-08T07:00:00Z")))
        assertEquals("7:32 AM", twelve.time(utc("2026-03-08T11:32:00Z")))
    }

    @Test
    fun fallBackDay() {
        // 2026-11-01: 1:30 AM happens twice, first in EDT then in EST.
        assertEquals("01:30", twentyFour.time(utc("2026-11-01T05:30:00Z")))
        assertEquals("01:30", twentyFour.time(utc("2026-11-01T06:30:00Z")))
        assertEquals("7:32 AM", twelve.time(utc("2026-11-01T12:32:00Z")))
    }

    @Test
    fun relativeNextTrain() {
        val now = utc("2026-11-05T12:21:00Z")
        assertEquals("in 11 min", twelve.relative(now.plusSeconds(11 * 60.0), now))
        assertEquals("Departing", twelve.relative(now.plusSeconds(59.0), now))
        assertEquals("Departing", twelve.relative(now.plusSeconds(-30.0), now))
        // TT-246 (D123): an hour or more reads in hours.
        assertEquals("in 5 h 23 min", twelve.relative(now.plusSeconds(323 * 60 + 30.0), now))
    }

    /** TT-246 (D123): minutes under an hour, hours and minutes under a day, then days and hours. */
    @Test
    fun duration() {
        assertEquals("0 min", TimeFormatter.duration(0))
        assertEquals("59 min", TimeFormatter.duration(59))
        assertEquals("1 h", TimeFormatter.duration(60))
        assertEquals("1 h 1 min", TimeFormatter.duration(61))
        assertEquals("1 h 20 min", TimeFormatter.duration(80))
        assertEquals("2 h 3 min", TimeFormatter.duration(123))
        assertEquals("5 h 24 min", TimeFormatter.duration(324))
        assertEquals("23 h 59 min", TimeFormatter.duration(23 * 60 + 59))
        assertEquals("1 d", TimeFormatter.duration(24 * 60))
        assertEquals("1 d", TimeFormatter.duration(24 * 60 + 59), "Days drop the minutes")
        assertEquals("1 d 5 h", TimeFormatter.duration(29 * 60 + 10))
        assertEquals("2 d 10 h", TimeFormatter.duration(58 * 60))
        assertEquals("0 min", TimeFormatter.duration(-5))
    }

    @Test
    fun updatedLine() {
        val now = utc("2026-11-05T12:21:00Z")
        assertEquals("Updated just now", twelve.updated(now.plusSeconds(-20.0), now))
        assertEquals("Updated 4 min ago", twelve.updated(now.plusSeconds(-4 * 60.0), now))
        assertEquals("Updated 1 h 15 min ago", twelve.updated(now.plusSeconds(-75 * 60.0), now), "TT-246, D123")
    }
}
