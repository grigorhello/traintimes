package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RivalTrain
import ca.traintimes.shared.support.FeedReplay
import ca.traintimes.shared.support.Samples
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.replayingRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.Instant
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * TT-242 (D120): the trains that could stand beside an alerted one at Oakville on Monday Nov 9, from the TT-130 feed sample
 * with tracks drawn for some of its trains, at the TT-131 TripUpdates replays' expected departures (7:00, 7:01 and 7:02 AM)
 * where they give one, else scheduled. The iPhone's `GTFSRivalTrainsTests`.
 */
class GtfsRivalTrainsTest {
    private val monday = ServiceDay(2026, 11, 9)

    private fun at(hour: Int, minute: Int, second: Int = 0): Instant = monday.date(hour, minute).plusSeconds(second.toDouble())

    /** The sample with those tracks, kept as the store's copy on device. */
    private fun TestScope.repository(replay: FeedReplay?, clock: TestClock): GtfsScheduleRepository {
        val archive = ZipArchive(Samples.gtfsZip())
        val feed = GtfsFeed.import(clock.now()) { name -> if (name == "shapes.txt") SHAPES.encodeToByteArray() else archive.data(name) }
        return replayingRepository(backgroundScope, clock, live = replay, feed = feed)
    }

    /** The rivals of an Oakville train ("LW-1858"), by train. */
    private suspend fun rivals(repository: GtfsScheduleRepository, train: String, around: Instant): List<RivalTrain> =
        repository.rivals(Ride(TripKey(monday, "20261109-$train"), "OA", "UN"), around)

    private fun names(rivals: List<RivalTrain>) = rivals.map { it.trip.tripId.drop(9) }

    @Test
    fun scheduledTimesWithNoLiveFeed() = runTest {
        val repository = repository(null, TestClock(at(7, 0)))

        // The 7:21 Appleby train and the 7:21 West Harbour train leave together, either way: the rule tells the tracks apart.
        var found = rivals(repository, "LW-1605", at(7, 21))
        assertEquals(listOf("LW-1108"), names(found), "Never the ride's own train")
        val rival = assertNotNull(found.firstOrNull())
        assertEquals(at(7, 21), rival.departure)
        val plan = repository.ridePlan(Ride(rival.trip, "OA", "UN"))
        assertEquals(plan?.track?.shape, rival.shape)
        assertEquals(plan?.track?.stopDistances?.first(), rival.originAlong, "Oakville placed as its ride plan places it")
        assertEquals(5_400.0, rival.originAlong, 300.0, "Bronte to Oakville")
        found = rivals(repository, "LW-1108", at(7, 21))
        assertEquals(listOf("LW-1605"), names(found))

        found = rivals(repository, "LW-1858", at(7, 28))
        assertEquals(emptyList(), names(found), "The 7:21 trains are 7 min away")
        found = rivals(repository, "LW-1858", at(7, 45))
        assertEquals(listOf("LW-1758"), names(found))
        found = rivals(repository, "LW-1108", at(7, 15))
        assertEquals(emptyList(), names(found), "The 7:13 Aldershot train has no track")
    }

    @Test
    fun liveExpectedDepartures() = runTest {
        val clock = TestClock(at(7, 0, 30))
        val replay = FeedReplay("tripupdates-0700")
        val repository = repository(replay, clock)

        // 7:00: the 7:21 Appleby train is 5 min late, 2 min before the 7:28 Hamilton train and away from the 7:21.
        var found = rivals(repository, "LW-1858", at(7, 28))
        assertEquals(listOf("LW-1108"), names(found))
        assertEquals(at(7, 26), found.firstOrNull()?.departure)
        found = rivals(repository, "LW-1605", at(7, 21))
        assertEquals(emptyList(), names(found))

        // 7:01: 9 min late, it leaves 2 min after the Hamilton train, which is cancelled and so stands beside no one.
        replay.serve("tripupdates-0701")
        clock.advance(minutes = 1)
        found = rivals(repository, "LW-1858", at(7, 28))
        assertEquals(listOf(at(7, 30)), found.map { it.departure })
        found = rivals(repository, "LW-1108", at(7, 30))
        assertEquals(emptyList(), names(found))

        // 7:02: the 7:44 Confederation train skips Oakville; the 7:51 Appleby train is 4 min late from Appleby on.
        replay.serve("tripupdates-0702")
        clock.advance(minutes = 1)
        found = rivals(repository, "LW-1858", at(7, 45))
        assertEquals(emptyList(), names(found))
        found = rivals(repository, "LW-1860", at(7, 57))
        assertEquals(listOf("LW-1308"), names(found))
        assertEquals(at(7, 55), found.firstOrNull()?.departure)
    }

    @Test
    fun scheduledTimesWhileOfflineOrStale() = runTest {
        val clock = TestClock(at(7, 0, 30))
        val replay = FeedReplay("tripupdates-0700")
        val repository = repository(replay, clock)
        var found = rivals(repository, "LW-1858", at(7, 28))
        assertEquals(listOf(at(7, 26)), found.map { it.departure })

        replay.goOffline()
        clock.advance(seconds = 20.0)
        found = rivals(repository, "LW-1858", at(7, 28))
        assertEquals(emptyList(), names(found), "Offline: the 7:21 is at its scheduled time again")
        found = rivals(repository, "LW-1605", at(7, 21))
        assertEquals(listOf(at(7, 21)), found.map { it.departure })

        replay.serve("tripupdates-0700")
        clock.advance(seconds = 20.0)
        found = rivals(repository, "LW-1858", at(7, 28))
        assertEquals(listOf(at(7, 26)), found.map { it.departure })

        clock.advance(minutes = 3)
        found = rivals(repository, "LW-1858", at(7, 28))
        assertEquals(emptyList(), names(found), "A feed over 3 min old is stale: scheduled times")
    }

    private companion object {
        /** Union to Oakville through the line's stations, as On board's fixture track, then on to Bronte. */
        val westbound = listOf(
            43.645195 to -79.380600, 43.641500 to -79.399000, 43.635549 to -79.418927, 43.627500 to -79.458000,
            43.616411 to -79.497762, 43.604500 to -79.522500, 43.591317 to -79.546149, 43.574000 to -79.567000,
            43.555999 to -79.586881, 43.535000 to -79.611000, 43.513127 to -79.633206, 43.455594 to -79.682242,
            43.416774 to -79.722294,
        )

        /** Tracks for the West Harbour trains out of Union and the Appleby, Hamilton and Confederation trains into it. */
        val SHAPES: String = buildList {
            add("shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence")
            val tracks = listOf("UNWR" to westbound) + listOf("APUN", "HAUN", "CFUN").map { it to westbound.reversed() }
            for ((id, points) in tracks) {
                points.forEachIndexed { index, (lat, lon) -> add("$id,$lat,$lon,${index + 1}") }
            }
        }.joinToString("\n")
    }
}
