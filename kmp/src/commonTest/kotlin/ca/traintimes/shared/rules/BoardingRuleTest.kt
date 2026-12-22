package ca.traintimes.shared.rules

import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.OriginFix
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.rules.BoardingRule.Phase
import ca.traintimes.shared.rules.BoardingRule.Source
import ca.traintimes.shared.support.at
import kotlin.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Boarding at the platform (TT-233, D114): the iPhone's `BoardingRuleTests`, case for case. Boarding while the train feed
 * places the train at the station with its platform posted, Departed when it moves off or the feed drops the station, the
 * clock when no fresh position says anything.
 */
class BoardingRuleTest {
    private val day = ServiceDay(2026, 11, 5)

    private fun at(hour: Int, minute: Int, second: Int = 0) = day.at(hour, minute, second)

    /** The 5:58 PM train, with what the feeds say about it at [seen]. */
    private fun train(
        status: TrainStatus = TrainStatus.OnTime,
        delay: Int = 0,
        platform: Platform = Platform.Published("12"),
        metres: Double? = null,
        seen: Instant? = null,
        hasLeftOrigin: Boolean = false,
    ): Departure {
        val scheduled = at(17, 58)
        val hasEstimate = status is TrainStatus.OnTime || status is TrainStatus.Delayed
        return Departure(
            trip = Trip(
                key = TripKey(day, "A"),
                scheduledDeparture = scheduled,
                scheduledArrival = scheduled.plusSeconds(30 * 60.0),
                platform = platform,
                tags = emptyList(),
            ),
            status = status,
            expectedDeparture = if (hasEstimate) scheduled.plusSeconds(delay * 60.0) else null,
            expectedArrival = null,
            originFix = metres?.let { OriginFix(it, seen ?: at(17, 50)) },
            hasLeftOrigin = hasLeftOrigin,
        )
    }

    private fun phase(departure: Departure, now: Instant) = BoardingRule.phase(departure, now)

    @Test
    fun aTrainAtTheStationWithItsPlatformPostedIsBoarding() {
        assertEquals(Phase.Boarding, phase(train(metres = 150.0, seen = at(17, 43)), at(17, 43, 20)), "15 min before")
        assertEquals(Phase.Boarding, phase(train(metres = 350.0, seen = at(17, 50)), at(17, 50, 5)), "350 m is still at the station")
        assertTrue(train(metres = 150.0, seen = at(17, 50)).isBoarding(at(17, 50, 5)))
    }

    @Test
    fun itStaysBoardingPastItsTimeWhileItStandsThere() {
        assertEquals(Phase.Boarding, phase(train(metres = 120.0, seen = at(17, 58, 30)), at(17, 58, 40)))
        assertEquals(Phase.Boarding, phase(train(metres = 120.0, seen = at(18, 4)), at(18, 4, 10)), "6 min past, still there")
        assertFalse(train(metres = 120.0, seen = at(18, 4)).hasLeft(at(18, 4, 10)))
    }

    @Test
    fun withNoPlatformPostedItIsNotBoardingAndNotDepartedWhileItStandsThere() {
        val waiting = train(platform = Platform.Pending, metres = 120.0, seen = at(17, 32))
        assertEquals(Phase.Waiting, phase(waiting, at(17, 32, 10)), "26 min before, at Union before its platform is posted")
        assertEquals(Phase.Waiting, phase(train(platform = Platform.Pending, metres = 120.0, seen = at(17, 59)), at(17, 59, 10)), "past its time")
    }

    @Test
    fun aLateTrainBoardsAgainstItsExpectedTime() {
        val reported = at(17, 50)
        val late = train(status = TrainStatus.Delayed(5, reported), delay = 5, metres = 140.0, seen = at(18, 1))
        assertEquals(Phase.Boarding, phase(late, at(18, 1, 10)))
        val away = train(status = TrainStatus.Delayed(5, reported), delay = 5, metres = 2_000.0, seen = at(18, 1))
        assertEquals(Phase.Waiting, phase(away, at(18, 1, 10)), "past the timetable, 2 min before its expected time, not here yet")
        assertEquals(Phase.Departed(Source.MOVED), phase(away, at(18, 3)))
    }

    @Test
    fun itHasLeftWhenItsPositionIsAwayOnceItsTimeHasCome() {
        assertEquals(Phase.Departed(Source.MOVED), phase(train(metres = 351.0, seen = at(17, 58)), at(17, 58)))
        assertEquals(Phase.Departed(Source.MOVED), phase(train(metres = 900.0, seen = at(17, 58, 20)), at(17, 58, 30)))
        assertEquals(Source.MOVED, phase(train(metres = 900.0, seen = at(17, 58, 20)), at(17, 58, 30)).source)
    }

    @Test
    fun aFarPositionInTheMinuteBeforeItsTimeIsATrainStillRollingIn() {
        assertEquals(Phase.Waiting, phase(train(metres = 900.0, seen = at(17, 57, 20)), at(17, 57, 30)))
        assertEquals(Phase.Waiting, phase(train(metres = 900.0, seen = at(17, 40)), at(17, 40, 10)))
    }

    @Test
    fun theFeedDroppingTheStationIsADepartureFromAMinuteBeforeItsTime() {
        assertEquals(Phase.Waiting, phase(train(hasLeftOrigin = true), at(17, 56, 59)), "too early to be this train leaving")
        assertEquals(Phase.Departed(Source.FEED), phase(train(hasLeftOrigin = true), at(17, 57)))
        assertEquals(
            Phase.Departed(Source.FEED),
            phase(train(metres = 200.0, seen = at(17, 58, 20), hasLeftOrigin = true), at(17, 58, 30)),
            "the feed comes first, though the position is still within 350 m",
        )
    }

    @Test
    fun withNoPositionItFollowsTheClock() {
        assertEquals(Phase.Waiting, phase(train(), at(17, 57, 59)))
        assertEquals(Phase.Departed(Source.CLOCK), phase(train(), at(17, 58)))
        assertFalse(BoardingRule.hasSighting(train(), at(17, 50)))
    }

    @Test
    fun aPositionOlderThan2MinSaysNothing() {
        val stale = train(metres = 120.0, seen = at(17, 50))
        assertEquals(Phase.Boarding, phase(stale, at(17, 52)), "2 min old")
        assertEquals(Phase.Waiting, phase(stale, at(17, 52, 1)), "never Boarding on a guess")
        assertFalse(BoardingRule.hasSighting(stale, at(17, 52, 1)))
        assertEquals(Phase.Departed(Source.CLOCK), phase(train(metres = 120.0, seen = at(17, 57)), at(18, 8)), "10 min past with no fresh position")
        assertEquals(Phase.Departed(Source.CLOCK), phase(train(metres = 900.0, seen = at(17, 55)), at(17, 58, 10)), "a stale far position is the clock")
    }

    @Test
    fun cancelledAndSkippedTrainsNeverBoard() {
        val cancelled = train(status = TrainStatus.Cancelled(at(17, 30)), metres = 120.0, seen = at(17, 50))
        assertEquals(Phase.Waiting, phase(cancelled, at(17, 50, 10)))
        assertEquals(Phase.Departed(Source.CLOCK), phase(cancelled, at(17, 58)))
        val skipped = train(status = TrainStatus.StopSkipped, metres = 120.0, seen = at(17, 59))
        assertEquals(Phase.Departed(Source.CLOCK), phase(skipped, at(17, 59, 10)), "standing there does not hold a skipped stop")
    }

    @Test
    fun aTimetableOnlyTrainBoardsOnItsPositionToo() {
        assertEquals(Phase.Boarding, phase(train(status = TrainStatus.Scheduled, metres = 120.0, seen = at(17, 50)), at(17, 50, 10)))
    }
}
