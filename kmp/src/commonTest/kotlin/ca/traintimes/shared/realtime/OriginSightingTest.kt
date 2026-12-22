package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.realtime.GtfsRealtimeFeed.Event
import ca.traintimes.shared.realtime.GtfsRealtimeFeed.StopTimeUpdate
import ca.traintimes.shared.realtime.GtfsRealtimeFeed.TripUpdate
import ca.traintimes.shared.rules.BoardingRule
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.resolve
import ca.traintimes.shared.schedule.GtfsScheduleRepository
import ca.traintimes.shared.schedule.GtfsTimetable
import ca.traintimes.shared.support.FeedReplay
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.at
import ca.traintimes.shared.support.replayingRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest

/**
 * Boarding at the platform (TT-233, D114): what the schedule reads from GO's feeds about a train at the route's origin.
 * How far the train feed places it from the station (never its `stopped` flag, which flickered to moving while a train
 * stood at Union), and whether the station has dropped out of the trip's TripUpdates. Oakville GO to Union Station GO on
 * the TT-131 samples, Monday Nov 9, 2026. The iPhone's `OriginSightingTests`; its rule cases are in `ScheduleRulesTest`.
 */
class OriginSightingTest {
    private val monday = ServiceDay(2026, 11, 9)
    private val route = Route(Station("OA", "Oakville GO"), Station("UN", "Union Station GO"), line = null)

    /** Leaves Oakville at 7:14 AM, on time in the 7:00 sample. */
    private val train = "20261109-LW-1256"

    private fun at(hour: Int, minute: Int, second: Int = 0): Instant = monday.at(hour, minute, second)

    private fun CoroutineScope.repository(clock: TestClock, trains: TrainPositionProviding? = null) =
        replayingRepository(this, clock, live = FeedReplay("tripupdates-0700"), trains = trains)

    /** Oakville GO's place in the feed sample. */
    private suspend fun oakville(repository: GtfsScheduleRepository): GeoPoint =
        assertNotNull(repository.stations().first { it.id == "OA" }.place)

    /** [metres] north of [place]. */
    private fun north(place: GeoPoint, metres: Double) = GeoPoint(place.latitude + metres / 111_195.08, place.longitude)

    /** The alert server's `/v1/trains` with the 7:14 train at [point], as the app reads it. */
    private fun relay(point: GeoPoint, stopped: Boolean, seen: Instant, clock: TestClock): RelayTrainPositions {
        val time = seen.epochSeconds
        val body = """
            {"timestamp":$time,"trains":[
              {"tripId":"$train","startDate":"20261109","latitude":${point.latitude},"longitude":${point.longitude},"stopped":$stopped,"timestamp":$time}
            ]}
        """.trimIndent().encodeToByteArray()
        return RelayTrainPositions(clock) { body }
    }

    private suspend fun departure(live: LiveSnapshot, repository: GtfsScheduleRepository, now: Instant): Departure {
        val trips = repository.trips(route, monday)
        return Departure.resolve(trips, live, Freshness.of(live, now), isToday = true).first { it.id.tripId == train }
    }

    @Test
    fun aTrainStandingAtTheOriginBoardsWhateverItsStoppedFlagSays() = runTest {
        val clock = TestClock(at(7, 0, 30))
        val place = oakville(repository(clock))

        for (stopped in listOf(true, false)) {
            val repository = repository(clock, relay(north(place, 150.0), stopped, at(7, 0, 20), clock))
            val live = repository.liveStatus(route, monday)
            val fix = assertNotNull(live.originFixes[train])
            assertEquals(150.0, fix.metres, 2.0)
            assertEquals(at(7, 0, 20), fix.reportedAt)
            assertEquals(1, live.originFixes.size, "a train the feed does not carry gets no fix")
            assertFalse(train in live.leftOrigin, "Oakville is still in its update")

            val waiting = departure(live, repository, clock.now())
            assertEquals(BoardingRule.Phase.Waiting, BoardingRule.phase(waiting, clock.now()), "no platform posted yet")
            val boarding = departure(live.copy(platforms = live.platforms + (train to "3")), repository, clock.now())
            assertEquals(BoardingRule.Phase.Boarding, BoardingRule.phase(boarding, clock.now()), "stopped: $stopped")
        }
    }

    @Test
    fun aTrainAwayFromTheOriginIsRollingInUntilItsTimeThenHasLeft() = runTest {
        val clock = TestClock(at(7, 0, 30))
        val place = oakville(repository(clock))
        val away = north(place, 900.0)
        var repository = repository(clock, relay(away, stopped = false, seen = at(7, 0, 20), clock = clock))

        var live = repository.liveStatus(route, monday)
        assertEquals(900.0, assertNotNull(live.originFixes[train]).metres, 5.0)
        val rolling = departure(live, repository, clock.now())
        assertEquals(BoardingRule.Phase.Waiting, BoardingRule.phase(rolling, clock.now()), "14 min before its time it is still rolling in")

        // 7:14:10, the train feed placed it away from the station 5 s ago.
        clock.advance(seconds = 13 * 60 + 40.0)
        repository = repository(clock, relay(away, stopped = false, seen = at(7, 14, 5), clock = clock))
        live = repository.liveStatus(route, monday)
        val gone = departure(live, repository, clock.now())
        assertEquals(BoardingRule.Phase.Departed(BoardingRule.Source.MOVED), BoardingRule.phase(gone, clock.now()))
    }

    @Test
    fun onlyTrainsNearTheirTimeAreLookedUp() = runTest {
        val clock = TestClock(at(7, 0, 30))
        val place = oakville(repository(clock))
        // A feed that places every train it is asked about at the station.
        val repository = repository(clock) { TrainPosition(place, at(7, 0, 20)) }

        val live = repository.liveStatus(route, monday)
        val trips = repository.trips(route, monday)
        val near = trips.filter { trip ->
            val until = trip.scheduledDeparture.secondsSince(clock.now())
            until <= GtfsScheduleRepository.SIGHTING_LEAD_SECONDS && until >= -GtfsScheduleRepository.SIGHTING_TAIL_SECONDS
        }
        assertEquals(near.map { it.key.tripId }.toSet(), live.originFixes.keys)
        assertFalse(near.isEmpty())
        assertTrue(near.size < trips.size, "the rest of the day is not looked up")
        assertEquals(0.0, assertNotNull(live.originFixes[train]).metres, 1.0)
    }

    @Test
    fun withoutATrainFeedThereAreNoFixes() = runTest {
        assertTrue(repository(TestClock(at(7, 0, 30))).liveStatus(route, monday).originFixes.isEmpty())
    }

    // MARK: The station dropping out of TripUpdates (D89)

    /** The trip from Clarkson to Aldershot, ridden from Oakville (OA). */
    private val call: GtfsTimetable.Call
        get() {
            val times = listOf(at(19, 53), at(20, 0), at(20, 6), at(20, 12), at(20, 19), at(20, 27))
            return GtfsTimetable.Call("20261109-LW-1031", listOf("CL", "OA", "BO", "AP", "BU", "AL"), times, times, from = 1, to = 5)
        }

    private fun update(stops: List<String>, isCancelled: Boolean = false) = TripUpdate(
        tripId = "20261109-LW-1031",
        isCancelled = isCancelled,
        stopTimeUpdates = stops.map { StopTimeUpdate(stopId = it, departure = Event(delay = 0)) },
    )

    @Test
    fun aTrainHasLeftTheOriginWhenOnlyLaterStopsAreListed() {
        assertFalse(update(listOf("CL", "OA", "BO", "AP", "BU", "AL")).hasLeft(call), "not left Clarkson yet")
        assertFalse(update(listOf("OA", "BO", "AP", "BU", "AL")).hasLeft(call), "Oakville is still ahead")
        assertTrue(update(listOf("BO", "AP", "BU", "AL")).hasLeft(call))
        assertTrue(update(listOf("AL")).hasLeft(call))
        assertFalse(update(emptyList()).hasLeft(call), "an update with no stops says nothing")
        assertFalse(update(listOf("XX")).hasLeft(call), "nor one with only stops of another trip")
        assertFalse(update(listOf("BO", "AP", "BU", "AL"), isCancelled = true).hasLeft(call), "a cancelled trip never leaves")
    }
}
