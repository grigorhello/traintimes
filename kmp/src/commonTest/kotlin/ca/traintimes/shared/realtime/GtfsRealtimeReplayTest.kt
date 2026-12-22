package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.resolve
import ca.traintimes.shared.schedule.GtfsScheduleRepository
import ca.traintimes.shared.support.FeedReplay
import ca.traintimes.shared.support.FixedClock
import ca.traintimes.shared.support.Samples
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.at
import ca.traintimes.shared.support.replayingRepository
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/**
 * TT-131 feed replay (D36): the iPhone's GTFS-realtime samples (`scripts/make-realtime-samples.py`) for real GO trips in
 * the feed sample, Oakville GO to Union Station GO on Monday Nov 9, 2026, read at 7:00, 7:01 and 7:02 AM. The iPhone's
 * `GTFSRealtimeReplayTests`.
 */
class GtfsRealtimeReplayTest {
    private val monday = ServiceDay(2026, 11, 9)
    private val route = Route(Station("OA", "Oakville GO"), Station("UN", "Union Station GO"), line = null)

    private fun at(hour: Int, minute: Int, second: Int = 0): Instant = monday.at(hour, minute, second)

    /** The route's departures as the timeline resolves them, by train ("LW-1108"), with the freshness mode. */
    private suspend fun resolve(repository: GtfsScheduleRepository, now: Instant): Pair<Freshness, Map<String, Departure>> {
        val trips = repository.trips(route, monday)
        val live = repository.liveStatus(route, monday)
        val freshness = Freshness.of(live, now)
        val departures = Departure.resolve(trips, live, freshness, isToday = true)
        return freshness to departures.associateBy { it.id.tripId.drop(9) }
    }

    @Test
    fun decodesTheSample() {
        val feed = GtfsRealtimeFeed.decode(Samples.realtime("tripupdates-0702"))
        assertEquals(at(7, 2), feed.timestamp)
        val updates = feed.tripUpdates(monday)
        assertEquals(8, updates.size)
        val cancelled = updates.getValue("20261109-LW-1858")
        assertTrue(cancelled.isCancelled)
        assertEquals(at(7, 0, 40), cancelled.timestamp)
        assertEquals(GtfsRealtimeFeed.StopTimeUpdate.Relationship.SKIPPED, updates["20261109-LW-1758"]?.stopTimeUpdates?.first()?.relationship)
        assertEquals(at(7, 14), updates["20261109-LW-1256"]?.stopTimeUpdates?.first()?.departure?.time)
        assertEquals(-60, updates["20261109-LW-1258"]?.stopTimeUpdates?.first()?.arrival?.delay, "A negative int32 delay")
        assertEquals(180, updates["20261109-LW-1860"]?.delay)
        assertTrue(feed.tripUpdates(monday.adding(1)).isEmpty(), "Another service date is another trip (D9)")
    }

    @Test
    fun aTruncatedFeedThrows() {
        val data = Samples.realtime("tripupdates-0700")
        assertFailsWith<GtfsRealtimeFeed.DecodingException> { GtfsRealtimeFeed.decode(data.copyOf(data.size - 3)) }
    }

    /** Delay, increase and recovery: one train keeps one card whatever its estimate does (D9). */
    @Test
    fun delayIncreaseAndRecovery() = runTest {
        val clock = TestClock(at(7, 0, 30))
        val replay = FeedReplay("tripupdates-0700")
        val repository = replayingRepository(this, clock, live = replay)

        var (freshness, departures) = resolve(repository, clock.now())
        assertEquals(Freshness.Live(at(7, 0)), freshness)
        assertEquals(TrainStatus.Delayed(5, at(7, 0)), departures["LW-1108"]?.status)
        assertEquals(at(7, 26), departures["LW-1108"]?.expectedDeparture)
        assertNull(departures["LW-1108"]?.expectedArrival, "The feed gives no estimate at Union")
        assertEquals(TrainStatus.OnTime, departures["LW-1256"]?.status)
        assertEquals(at(7, 14), departures["LW-1256"]?.expectedDeparture)
        assertEquals(at(7, 48), departures["LW-1256"]?.expectedArrival)
        assertEquals(TrainStatus.Scheduled, departures["LW-1308"]?.status, "NO_DATA at Oakville is no live data")
        assertEquals(TrainStatus.Scheduled, departures["LW-1858"]?.status, "A train the feed leaves out is Scheduled")
        val trains = departures.keys

        replay.serve("tripupdates-0701")
        clock.advance(minutes = 1)
        resolve(repository, clock.now()).let { (f, d) -> freshness = f; departures = d }
        assertEquals(Freshness.Live(at(7, 1)), freshness)
        assertEquals(TrainStatus.Delayed(9, at(7, 1)), departures["LW-1108"]?.status)
        assertEquals(at(7, 30), departures["LW-1108"]?.expectedDeparture)
        assertEquals(trains, departures.keys, "A moving estimate never makes a new trip")

        replay.serve("tripupdates-0702")
        clock.advance(minutes = 1)
        resolve(repository, clock.now()).let { (f, d) -> freshness = f; departures = d }
        assertEquals(Freshness.Live(at(7, 2)), freshness)
        assertEquals(TrainStatus.OnTime, departures["LW-1108"]?.status)
        assertEquals(at(7, 22), departures["LW-1108"]?.expectedDeparture)
        assertEquals(trains, departures.keys)
    }

    @Test
    fun cancelledSkippedAndCarriedDelays() = runTest {
        val clock = FixedClock(at(7, 2, 30))
        val (_, departures) = resolve(replayingRepository(this, clock, live = FeedReplay("tripupdates-0702")), clock.now())
        assertEquals(TrainStatus.Cancelled(at(7, 0, 40)), departures["LW-1858"]?.status)
        assertNull(departures["LW-1858"]?.expectedDeparture)
        assertEquals(TrainStatus.StopSkipped, departures["LW-1758"]?.status)
        assertEquals(TrainStatus.Delayed(4, at(7, 2)), departures["LW-1308"]?.status, "Appleby's delay carries on")
        assertEquals(at(7, 55), departures["LW-1308"]?.expectedDeparture)
        assertNull(departures["LW-1308"]?.expectedArrival, "A carried delay is no arrival estimate (Q3)")
        assertEquals(TrainStatus.Delayed(3, at(7, 2)), departures["LW-1860"]?.status)
        assertEquals(TrainStatus.Scheduled, departures["LW-1258"]?.status, "An estimate at Union only is no departure estimate")
        assertNull(departures["LW-1258"]?.expectedArrival)
    }

    /**
     * Stale: the 7:02 feed read at 7:05:30. Every badge falls back to Scheduled at its scheduled time; a reported
     * cancellation or skipped stop stands (D13).
     */
    @Test
    fun staleFeedIsNeverLive() = runTest {
        val clock = FixedClock(at(7, 5, 30))
        val (freshness, departures) = resolve(replayingRepository(this, clock, live = FeedReplay("tripupdates-0702")), clock.now())
        assertEquals(Freshness.Stale(at(7, 2)), freshness)
        assertEquals(TrainStatus.Scheduled, departures["LW-1108"]?.status)
        assertNull(departures["LW-1108"]?.expectedDeparture)
        assertEquals(TrainStatus.Scheduled, departures["LW-1256"]?.status)
        assertNull(departures["LW-1256"]?.expectedArrival)
        assertEquals(TrainStatus.Cancelled(at(7, 0, 40)), departures["LW-1858"]?.status)
        assertEquals(TrainStatus.StopSkipped, departures["LW-1758"]?.status)
        assertFalse(departures.values.any { it.status == TrainStatus.OnTime }, "Cached data never shows On time")
    }

    /** Offline after a good feed: the last feed is kept as offline, never as live (D13, TT-115). */
    @Test
    fun offlineKeepsTheLastFeedAsOffline() = runTest {
        val clock = TestClock(at(7, 2, 30))
        val replay = FeedReplay("tripupdates-0702")
        val repository = replayingRepository(this, clock, live = replay)
        resolve(repository, clock.now())

        replay.goOffline()
        clock.advance(minutes = 1)
        val (freshness, departures) = resolve(repository, clock.now())
        assertEquals(Freshness.Offline(at(7, 2)), freshness)
        assertEquals(TrainStatus.Scheduled, departures["LW-1108"]?.status)
        assertEquals(TrainStatus.Cancelled(at(7, 0, 40)), departures["LW-1858"]?.status)
        assertFalse(departures.values.any { it.status == TrainStatus.OnTime })
        assertTrue(departures.values.all { it.trip.platform == Platform.Pending })
    }

    @Test
    fun offlineBeforeAnyFeedSaysOffline() = runTest {
        val replay = FeedReplay("tripupdates-0700")
        replay.goOffline()
        val clock = FixedClock(at(7, 0, 30))
        val (freshness, departures) = resolve(replayingRepository(this, clock, live = replay), clock.now())
        assertEquals(Freshness.Offline(null), freshness)
        assertTrue(departures.values.all { it.status == TrainStatus.Scheduled })
    }

    /** The Schedule screen and the Trip details sheet both poll every 30 s; they share one fetch every 20 s. */
    @Test
    fun callersShareOneFetch() = runTest {
        val clock = TestClock(at(7, 0, 30))
        val replay = FeedReplay("tripupdates-0700")
        val store = GtfsRealtimeStore(clock, EmptyCoroutineContext) { replay.download() }
        store.latest()
        store.latest()
        assertEquals(1, replay.downloads)
        clock.advance(minutes = 1)
        store.latest()
        assertEquals(2, replay.downloads)
    }

    /** Trip details (D32): each stop shows the feed's own estimate or skip, and nothing where the feed says nothing. */
    @Test
    fun tripDetailsStops() = runTest {
        val stops = replayingRepository(this, FixedClock(at(7, 0, 30)), live = FeedReplay("tripupdates-0700"))
            .stops(TripKey(monday, "20261109-LW-1108"), route)
        assertEquals(listOf("OA", "CL", "PO", "LO", "MI", "EX", "UN"), stops.map { it.station.id })
        assertEquals(at(7, 26), stops[0].expected)
        assertEquals(at(7, 33), stops[1].expected)
        assertNull(stops[2].expected)
        assertNull(stops[6].expected)

        val skipped = replayingRepository(this, FixedClock(at(7, 2, 30)), live = FeedReplay("tripupdates-0702"))
            .stops(TripKey(monday, "20261109-LW-1758"), route)
        assertEquals(listOf(true, false, false), skipped.map { it.isSkipped })
    }
}
