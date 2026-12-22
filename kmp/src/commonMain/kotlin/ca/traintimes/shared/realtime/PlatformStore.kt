package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.models.secondsSince
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * GO's platforms at one station (TT-225): its timetable and live feeds carry none (D35, D36), so the alert server relays
 * GO's per-station departures board (`/v1/live/platforms?stop=UN`, at most 30 s old). A station fetched in the last 20 s
 * is reused, so Schedule and Trip details share each fetch. Kept in memory only. The iPhone's `PlatformStore`.
 */
class PlatformStore(
    private val clock: AppClock = SystemClock,
    /** The board's JSON for a station code. */
    private val download: suspend (stop: String) -> ByteArray,
) {
    /** One station's posted platforms. */
    data class Board(
        /** Platform by GO's trip number ("1713"); trains without one are left out. */
        val platforms: Map<String, String>,
    ) {
        /** The platform for a GTFS trip id: GO's trip number is its last part ("20261118-LW-1713" is "1713"). */
        fun platform(forTrip: String): String? = forTrip.split('-').lastOrNull { it.isNotEmpty() }?.let { platforms[it] }
    }

    private class Held(val board: Board?, val at: Instant)

    private val mutex = Mutex()
    private val boards = mutableMapOf<String, Held>()
    private val flights = mutableMapOf<String, SingleFlight<Board>>()

    /**
     * The station's board, fetched again unless the last try is under 20 s old; null when the last fetch failed, so a
     * platform from an earlier fetch is never shown as current.
     */
    suspend fun board(at: String): Board? {
        val now = clock.now()
        val (held, flight) = mutex.withLock { boards[at] to flights.getOrPut(at) { SingleFlight() } }
        if (held != null && now.secondsSince(held.at) < REUSE_SECONDS && !flight.isRunning()) return held.board
        val board = orNull { flight.run { decode(download(at)) } }
        mutex.withLock { boards[at] = Held(board, now) }
        return board
    }

    @Serializable
    private class Payload(val trips: List<Trip>) {
        @Serializable
        class Trip(val trip: String, val platform: String? = null)
    }

    companion object {
        const val REUSE_SECONDS = 20.0

        private val json = Json { ignoreUnknownKeys = true }

        /** The alert server's relay. */
        fun relay(http: HttpGet, clock: AppClock = SystemClock) =
            PlatformStore(clock) { stop -> http.get("${Relay.PLATFORMS}?stop=$stop") }

        fun decode(data: ByteArray): Board {
            val payload = json.decodeFromString<Payload>(data.decodeToString())
            val platforms = mutableMapOf<String, String>()
            for (trip in payload.trips) {
                val platform = trip.platform?.trim { it == ' ' || it == '\t' }
                if (platform.isNullOrEmpty()) continue
                platforms[trip.trip] = platform
            }
            return Board(platforms)
        }
    }
}
