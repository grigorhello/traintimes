package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.SystemClock
import java.nio.file.Files
import kotlin.test.Test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath

/** TT-320 measurement: imports the feed at TT_FULL_FEED through the store, then reads the copy back, in this JVM's heap. */
class FullFeedMemoryCheck {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test
    fun importsTheFullFeed() {
        val zip = System.getenv("TT_FULL_FEED") ?: return
        val heap = Runtime.getRuntime().maxMemory() / 1_048_576
        val directory = Files.createTempDirectory("gtfs").toOkioPath()
        val started = System.nanoTime()
        val stats = import(directory, zip)
        val imported = (System.nanoTime() - started) / 1e9
        val again = System.nanoTime()
        val trips = readCopy(directory)
        val read = (System.nanoTime() - again) / 1e9
        check(trips == stats[0])
        val json = FileSystem.SYSTEM.metadata(directory / "feed.json").size ?: 0
        println(
            "TT320 RESULT heap=${heap}MB import=${"%.1f".format(imported)}s readCopy=${"%.1f".format(read)}s " +
                "railTrips=${stats[0]} calls=${stats[1]} shapes=${stats[2]} stations=${stats[3]} feedJson=${json / 1024}KB",
        )
        FileSystem.SYSTEM.deleteRecursively(directory)
    }

    private fun import(directory: Path, zip: String): List<Int> {
        val timetable = runBlocking {
            GtfsFeedStore(FileSystem.SYSTEM, directory, SystemClock, scope, Dispatchers.Default, DOWNLOAD(zip)).refresh()
        }
        val feed = timetable.feed
        return listOf(feed.trips.size, feed.trips.sumOf { it.stops.size }, feed.shapes?.size ?: 0, timetable.stations.size)
    }

    private fun readCopy(directory: Path): Int = runBlocking {
        GtfsFeedStore(FileSystem.SYSTEM, directory, SystemClock, scope, Dispatchers.Default, FAIL).timetable().feed.trips.size
    }
}
