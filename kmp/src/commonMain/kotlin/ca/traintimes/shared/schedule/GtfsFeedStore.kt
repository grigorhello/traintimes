package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.realtime.SingleFlight
import ca.traintimes.shared.realtime.orNull
import kotlin.coroutines.CoroutineContext
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okio.BufferedSink
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/**
 * Downloads the GO GTFS feed, imports its rail part and keeps the last good import on device, so the timetable works
 * offline (TT-130, D35). The first use waits for the download; after that the copy on device answers at once and is
 * refreshed in the background once it is a week old. A copy that no longer covers today waits for its refresh. A failed
 * refresh keeps the copy. The iPhone's `GTFSFeedStore`.
 */
class GtfsFeedStore(
    private val fileSystem: FileSystem,
    /** The folder the copy is kept in (`feed.json`). */
    private val directory: Path,
    private val clock: AppClock = SystemClock,
    /** Where a background refresh runs: one that outlives the screen that asked. */
    private val scope: CoroutineScope,
    /** Where the feed is imported, read and written. */
    private val work: CoroutineContext = Dispatchers.Default,
    /**
     * Writes the zip ([FEED_URL] in the app) to the sink it is given, as it arrives: the store keeps it in a file while it
     * imports it, never in memory (TT-320).
     */
    private val download: suspend (BufferedSink) -> Unit,
) {
    private val file = directory / "feed.json"
    private val mutex = Mutex()
    private val refreshing = SingleFlight<GtfsTimetable>()
    private var current: GtfsTimetable? = null
    private var hasReadCopy = false
    private var lastAttempt: Instant? = null

    /** The timetable on device, refreshed when due; the first use downloads it. */
    suspend fun timetable(): GtfsTimetable {
        val held = mutex.withLock {
            if (!hasReadCopy) {
                hasReadCopy = true
                current = orNull { withContext(work) { readCopy() } }
            }
            current
        } ?: return refresh()
        val now = clock.now()
        if (!isDue(held, now)) return held
        // A copy that no longer covers today would show no trains, so its refresh is waited for (the copy if that fails,
        // as offline); a copy that is only a week old answers at once and is refreshed in the background.
        val expired = held.lastServiceDay?.let { it < ServiceDay.containing(now) } ?: true
        if (!refreshing.isRunning()) {
            val retry = if (expired) RUN_OUT_RETRY_SECONDS else RETRY_SECONDS
            val tries = mutex.withLock {
                val last = lastAttempt
                (last == null || now.secondsSince(last) >= retry).also { if (it) lastAttempt = now }
            }
            if (!tries) return held
            if (!expired) {
                scope.launch { orNull { refresh() } }
                return held
            }
        }
        if (!expired) return held
        return orNull { refresh() } ?: held
    }

    /** Downloads and imports the feed, once however many callers ask at the same time, and keeps it on device. */
    suspend fun refresh(): GtfsTimetable {
        val timetable = refreshing.run {
            withContext(work) {
                fileSystem.createDirectories(directory)
                // The zip goes to a file and each feed file is read from it as a stream (TT-320): GO's 38 MB zip held in
                // memory, with its files unzipped whole, ran a 192 MB heap (a 4 GB phone's) out on the first download.
                val zip = directory / "feed.zip.tmp"
                val feed = try {
                    val sink = fileSystem.sink(zip).buffer()
                    try {
                        download(sink)
                    } finally {
                        sink.close()
                    }
                    fileSystem.openReadOnly(zip).use { GtfsFeed.fromZip(ZipArchive(it), clock.now()) }
                } finally {
                    fileSystem.delete(zip)
                }
                // Written whole or not at all, so a failed refresh leaves the last good copy.
                val temporary = directory / "feed.json.tmp"
                fileSystem.write(temporary) { writeUtf8(json.encodeToString(GtfsFeed.serializer(), feed)) }
                fileSystem.atomicMove(temporary, file)
                GtfsTimetable(feed)
            }
        }
        mutex.withLock { current = timetable }
        return timetable
    }

    private fun readCopy(): GtfsTimetable? {
        if (!fileSystem.exists(file)) return null
        val text = fileSystem.read(file) { readUtf8() }
        return GtfsTimetable(json.decodeFromString(GtfsFeed.serializer(), text))
    }

    companion object {
        /** Metrolinx open data; public, no API key (Metrolinx Access and Use Agreement). */
        const val FEED_URL = "https://assets.metrolinx.com/raw/upload/Documents/Metrolinx/Open%20Data/GO-GTFS.zip"
        const val REFRESH_SECONDS = 7 * 24 * 60 * 60.0

        /** A refresh that failed is not tried again for this long. */
        const val RETRY_SECONDS = 60 * 60.0

        /** The same when the copy has run out, so a pull to refresh soon tries again. */
        const val RUN_OUT_RETRY_SECONDS = 60.0

        private val json = Json { ignoreUnknownKeys = true }

        /**
         * A week old, the feed's last service day has passed, a copy with no track shapes, or a copy stored in an older
         * form ([GtfsFeed.CURRENT_VERSION]), which is imported again once while it still shows.
         */
        fun isDue(timetable: GtfsTimetable, now: Instant): Boolean {
            val lastServiceDay = timetable.lastServiceDay
            if (timetable.feed.shapes == null || (timetable.feed.version ?: 0) < GtfsFeed.CURRENT_VERSION ||
                lastServiceDay == null || lastServiceDay < ServiceDay.containing(now)
            ) {
                return true
            }
            return now.secondsSince(timetable.feed.importedAt) >= REFRESH_SECONDS
        }
    }
}
