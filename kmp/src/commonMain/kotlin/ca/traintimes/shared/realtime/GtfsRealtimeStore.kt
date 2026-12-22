package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.models.secondsSince
import kotlin.coroutines.CoroutineContext
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Fetches one of GO's GTFS-realtime feeds: TripUpdates (TT-131, D36) or Alerts (TT-132, D37), relayed by the alert server
 * (TT-179, D88). One feed covers the whole network, so Schedule and Trip details share each fetch: a feed fetched in the
 * last 20 s is reused. The last good feed is kept in memory only, so a feed from an earlier run of the app can never show
 * as live. The iPhone's `GTFSRealtimeStore`.
 */
class GtfsRealtimeStore(
    private val clock: AppClock = SystemClock,
    /** Where the feed is decoded. */
    private val work: CoroutineContext = Dispatchers.Default,
    private val download: suspend () -> ByteArray,
) {
    /** The latest feed, and whether the last fetch failed. */
    data class Result(
        /** The last good feed, null before the first one. */
        val feed: GtfsRealtimeFeed?,
        /** When the last good feed was fetched. */
        val fetchedAt: Instant?,
        /** The last fetch failed: [feed], if any, is from an earlier fetch. */
        val isOffline: Boolean,
    )

    private class Attempt(val at: Instant, val failed: Boolean)

    private val mutex = Mutex()
    private val flight = SingleFlight<GtfsRealtimeFeed>()
    private var lastGood: Pair<GtfsRealtimeFeed, Instant>? = null
    private var lastAttempt: Attempt? = null

    /** The feed, fetched again unless the last fetch is under 20 s old. A failed fetch keeps the last good feed and says so. */
    suspend fun latest(): Result {
        val now = clock.now()
        val held = mutex.withLock { lastAttempt }
        if (held != null && now.secondsSince(held.at) < REUSE_SECONDS && !flight.isRunning()) {
            return mutex.withLock { result(isOffline = held.failed) }
        }
        val feed = orNull { flight.run { withContext(work) { GtfsRealtimeFeed.decode(download()) } } }
        return mutex.withLock {
            if (feed != null) lastGood = feed to clock.now()
            lastAttempt = Attempt(now, failed = feed == null)
            result(isOffline = feed == null)
        }
    }

    private fun result(isOffline: Boolean) = Result(lastGood?.first, lastGood?.second, isOffline)

    companion object {
        /** A fetch this recent is reused. */
        const val REUSE_SECONDS = 20.0

        /** A feed from the alert server's relay: TripUpdates unless another feed's URL is given. A 503 shows as Offline. */
        fun relay(http: HttpGet, url: String = Relay.TRIP_UPDATES, clock: AppClock = SystemClock) =
            GtfsRealtimeStore(clock) { http.get(url) }
    }
}
