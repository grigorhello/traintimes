package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.resolve
import ca.traintimes.shared.support.FeedReplay
import ca.traintimes.shared.support.FixedClock
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.replayingRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest

/**
 * TT-225: GO's platforms come from its departures board for the route's origin, relayed by the alert server, and land on
 * today's cards by GO's trip number. The iPhone's `PlatformStoreTests`.
 */
class PlatformStoreTest {
    private val monday = ServiceDay(2026, 11, 9)
    private val route = Route(Station("OA", "Oakville GO"), Station("UN", "Union Station GO"), line = null)

    /** The alert server's answer for Oakville: 1108 posted, 1256 planned (the server already picked one), 1308 none. */
    private val oakville = """
        {"fetchedAt":1762689600,"trips":[
          {"trip":"1108","line":"LW","departure":"2026-11-09 07:21:00","platform":"3"},
          {"trip":"1256","line":"LW","departure":"2026-11-09 07:14:00","platform":"9 & 10"},
          {"trip":"1308","line":"LW","departure":"2026-11-09 07:51:00","platform":null}
        ]}
    """.trimIndent().encodeToByteArray()

    @Test
    fun decodesTheBoardAndMatchesGtfsTripIds() {
        val board = PlatformStore.decode(oakville)
        assertEquals(mapOf("1108" to "3", "1256" to "9 & 10"), board.platforms)
        assertEquals("3", board.platform("20261109-LW-1108"))
        assertNull(board.platform("20261109-LW-1308"))
    }

    @Test
    fun aStationIsReusedFor20Seconds() = runTest {
        val clock = TestClock(monday.date(7, 0))
        val stops = mutableListOf<String>()
        val store = PlatformStore(clock) { stop ->
            stops += stop
            oakville
        }
        store.board("OA")
        store.board("OA")
        assertEquals(listOf("OA"), stops)
        clock.advance(seconds = 21.0)
        assertEquals("3", store.board("OA")?.platforms?.get("1108"))
        assertEquals(listOf("OA", "OA"), stops)
    }

    private suspend fun CoroutineScope.resolved(platforms: PlatformStore, isToday: Boolean = true): Pair<LiveSnapshot, Map<String, Departure>> {
        val clock = FixedClock(monday.date(7, 0).plusSeconds(30.0))
        val repository = replayingRepository(this, clock, live = FeedReplay("tripupdates-0700"), platforms = platforms)
        val trips = repository.trips(route, monday)
        val live = repository.liveStatus(route, monday)
        val resolved = Departure.resolve(trips, live, Freshness.of(live, clock.now()), isToday)
        return live to resolved.associateBy { it.id.tripId.drop(9) }
    }

    @Test
    fun todaysCardsShowThePostedPlatform() = runTest {
        val (live, departures) = resolved(PlatformStore { oakville })
        assertTrue(live.hasPlatformSource)
        assertEquals(Platform.Published("3"), departures["LW-1108"]?.trip?.platform)
        assertEquals(Platform.Published("9 & 10"), departures["LW-1256"]?.trip?.platform)
        assertEquals(Platform.Pending, departures["LW-1308"]?.trip?.platform, "No platform posted yet")
    }

    @Test
    fun aFailedBoardLeavesTheDashAndNoSource() = runTest {
        val (live, departures) = resolved(PlatformStore { throw IllegalStateException("Bad server response") })
        assertFalse(live.hasPlatformSource)
        assertEquals(Platform.Pending, departures["LW-1108"]?.trip?.platform)
    }

    @Test
    fun anotherDayKeepsTheDash() = runTest {
        val (_, departures) = resolved(PlatformStore { oakville }, isToday = false)
        assertEquals(Platform.Pending, departures["LW-1108"]?.trip?.platform)
    }
}
