package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.support.FixedClock
import ca.traintimes.shared.support.Samples
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.utc
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

/** TT-130: the feed is downloaded on first use and kept on device, so the timetable shows offline after one import. The iPhone's `GTFSFeedStoreTests`. */
@OptIn(ExperimentalCoroutinesApi::class)
class GtfsFeedStoreTest {
    private class NotConnected : Exception("Not connected to the internet")

    private val fileSystem = FakeFileSystem()
    private val directory = "/gtfs".toPath()
    private val route = Route(Station("OA", "Oakville GO"), Station("UN", "Union Station GO"), line = null)
    private val monday = ServiceDay(2026, 11, 9)
    private val now = utc("2026-11-09T12:21:00Z")
    private val clock = FixedClock(now)
    private val zip = Samples.gtfsZip()
    private val offline: suspend () -> ByteArray = { throw NotConnected() }

    private fun CoroutineScope.store(clock: AppClock = this@GtfsFeedStoreTest.clock, download: suspend () -> ByteArray) =
        GtfsFeedStore(fileSystem, directory, clock, this, EmptyCoroutineContext) { it.write(download()) }

    /** Acceptance: airplane mode after one import still shows the timetable. */
    @Test
    fun oneImportWorksOffline() = runTest {
        val online = GtfsScheduleRepository(store { zip })
        assertEquals(29, online.stations().size)

        // A later launch with no network reads the copy on device.
        val repository = GtfsScheduleRepository(store(download = offline))
        assertEquals(46, repository.trips(route, monday).size)
        assertEquals(ServiceDay(2026, 11, 27), repository.lastServiceDay())
        assertEquals("Lakeshore West", repository.route(route.from, route.to).line?.name)
        assertEquals(listOf("OA", "CL", "UN"), repository.stops(TripKey(monday, "20261109-LW-1858"), route).map { it.station.id })
        assertEquals(LiveSnapshot.EMPTY, repository.liveStatus(route, monday), "No live feed: scheduled only")
    }

    @Test
    fun firstUseWithNoNetworkHasNoTimetable() = runTest {
        assertFailsWith<NotConnected> { store(download = offline).timetable() }
    }

    @Test
    fun aFailedRefreshKeepsTheLastGoodCopy() = runTest {
        store { zip }.timetable()

        val failing = store(download = offline)
        failing.timetable()
        assertFailsWith<NotConnected> { failing.refresh() }
        assertEquals(46, failing.timetable().trips("OA", "UN", monday).size)
    }

    /** A copy that has run out would show no trains, so the first call after it waits for the new feed; offline it still answers with the copy. */
    @Test
    fun aRunOutCopyWaitsForTheNewFeed() = runTest {
        store { zip }.timetable()
        // Mon Nov 30, after the feed's last service day (Fri Nov 27).
        val later = FixedClock(now.plusSeconds(21 * 86_400.0))

        assertEquals(now, store(later, offline).timetable().feed.importedAt, "Offline keeps the copy")
        assertEquals(later.now(), store(later) { zip }.timetable().feed.importedAt, "Waited for the new import")
    }

    /** After a failed download a run-out copy is tried again a minute later (a pull to refresh), not an hour later. */
    @Test
    fun aRunOutCopyRetriesSoonAfterAFailedDownload() = runTest {
        store { zip }.timetable()
        val later = TestClock(now.plusSeconds(21 * 86_400.0))
        var attempts = 0
        val flaky = store(later) {
            attempts += 1
            if (attempts <= 1) throw NotConnected()
            zip
        }

        assertEquals(now, flaky.timetable().feed.importedAt, "The first download failed")
        later.advance(minutes = 1)
        assertEquals(later.now(), flaky.timetable().feed.importedAt, "Tried again a minute later")
    }

    /** TT-320: the zip is downloaded to a file for its import, never into memory, and deleted after it, whether it came or not. */
    @Test
    fun theDownloadedZipIsNotKept() = runTest {
        store { zip }.timetable()
        assertEquals(listOf(directory / "feed.json"), fileSystem.list(directory))

        val cutOff = GtfsFeedStore(fileSystem, directory, clock, this, EmptyCoroutineContext) { sink ->
            sink.write(zip, 0, 1_000)
            throw NotConnected()
        }
        assertFailsWith<NotConnected> { cutOff.refresh() }
        assertEquals(listOf(directory / "feed.json"), fileSystem.list(directory), "The last good copy, and nothing else")
        assertEquals(46, cutOff.timetable().trips("OA", "UN", monday).size)
        fileSystem.checkNoOpenFiles()
    }

    @Test
    fun refreshIsDueWeeklyOrWhenTheFeedRunsOut() {
        val timetable = GtfsTimetable(GtfsFeed.fromZip(zip, now))
        assertFalse(GtfsFeedStore.isDue(timetable, now.plusSeconds(6 * 86_400.0)))
        assertTrue(GtfsFeedStore.isDue(timetable, now.plusSeconds(7 * 86_400.0)))
        // The feed's last service day is Fri Nov 27: on Nov 28 it no longer covers today, whatever its age.
        val late = GtfsTimetable(GtfsFeed.fromZip(zip, now.plusSeconds(17 * 86_400.0)))
        assertFalse(GtfsFeedStore.isDue(late, now.plusSeconds(18 * 86_400.0)), "Fri Nov 27")
        assertTrue(GtfsFeedStore.isDue(late, now.plusSeconds(19 * 86_400.0)), "Sat Nov 28")
        // A copy imported before TT-171 has no track shapes: it is refreshed for them (On board).
        assertTrue(GtfsFeedStore.isDue(GtfsTimetable(timetable.feed.copy(shapes = null)), now.plusSeconds(86_400.0)))
        // A copy stored before TT-275 has no bikes or step-free access: it is imported again.
        assertTrue(GtfsFeedStore.isDue(GtfsTimetable(timetable.feed.copy(version = null)), now.plusSeconds(86_400.0)))
    }

    /**
     * TT-275 acceptance: an install from before the update shows its copy at once, imports the timetable again once in the
     * background, and then shows the bikes; the new copy is not due again.
     */
    @Test
    fun aCopyInAnOlderFormIsImportedAgainOnce() = runTest {
        val fresh = GtfsFeed.fromZip(zip, now.plusSeconds(-86_400.0))
        val old = fresh.copy(version = null, trips = fresh.trips.map { it.copy(bikesAllowed = null) })
        fileSystem.createDirectories(directory)
        fileSystem.write(directory / "feed.json") { writeUtf8(Json.encodeToString(old)) }
        var downloads = 0
        val feedStore = store {
            downloads += 1
            zip
        }

        val first = feedStore.timetable()
        assertNull(first.feed.version, "The copy on device shows meanwhile")
        advanceUntilIdle()
        val timetable = feedStore.timetable()
        assertEquals(GtfsFeed.CURRENT_VERSION, timetable.feed.version)
        val trips = timetable.trips("OA", "UN", monday)
        assertEquals(Trip.Bikes.NOT_ALLOWED, trips.first { it.key.tripId == "20261109-LW-1858" }.bikes)
        assertFalse(GtfsFeedStore.isDue(timetable, now), "Imported once")
        assertEquals(1, downloads)
    }
}
