package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.support.FeedReplay
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.replayingRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/** TT-251 (D127): the stops a trip still has ahead in the TripUpdates feed, from the TT-131 replays (Oakville to Union, Monday Nov 9). The iPhone's `LiveStopsAheadTests`. */
class LiveStopsAheadTest {
    private val monday = ServiceDay(2026, 11, 9)

    private fun at(hour: Int, minute: Int, second: Int = 0): Instant = monday.date(hour, minute).plusSeconds(second.toDouble())

    private fun key(train: String) = TripKey(monday, "20261109-$train")

    @Test
    fun theStopsGoStillLists() = runTest {
        val clock = TestClock(at(7, 2, 30))
        val repository = replayingRepository(backgroundScope, clock, live = FeedReplay("tripupdates-0702"))

        val cancelled = assertNotNull(repository.stopsAhead(key("LW-1858")))
        assertTrue(cancelled.isCancelled)
        assertTrue(cancelled.isFresh)

        val skipping = assertNotNull(repository.stopsAhead(key("LW-1758")))
        assertFalse(skipping.skipped.isEmpty(), "the skipped stop is told apart")
        assertTrue(skipping.skipped.all { !skipping.lists(it) }, "and not listed")

        val timed = assertNotNull(repository.stopsAhead(key("LW-1256")))
        assertEquals(at(7, 14), timed.stops.firstOrNull()?.time, "the feed's own time")
        assertFalse(timed.isCancelled)

        assertNull(repository.stopsAhead(key("LW-9999")), "no update: nothing to say")

        clock.advance(minutes = 4)
        val stale = assertNotNull(repository.stopsAhead(key("LW-1256")))
        assertFalse(stale.isFresh, "a feed over 3 min old is not fresh")
    }

    @Test
    fun nothingWithoutALiveFeed() = runTest {
        val repository = replayingRepository(backgroundScope, TestClock(at(7, 2)))
        assertNull(repository.stopsAhead(key("LW-1256")))
    }
}
