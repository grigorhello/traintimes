package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.instantOfEpochSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.onboard.ReadPosition
import ca.traintimes.shared.onboard.TrainPositionHistory
import ca.traintimes.shared.onboard.TrainPositionHistoryProviding
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where GO's train feed placed a train. */
data class TrainPosition(
    val coordinate: GeoPoint,
    val reportedAt: Instant,
    /**
     * [reportedAt] is the vehicle's own time; false where the feed gave none and the header's time stood in for it
     * (TT-242, D120: an automatic start never counts such a position).
     */
    val hasVehicleTime: Boolean = true,
)

/** The train feed's positions. */
fun interface TrainPositionProviding {
    suspend fun position(of: TripKey): TrainPosition?
}

/**
 * Where GO's train feed (GTFS-realtime VehiclePosition) places each train, from the alert server's `GET /v1/trains`
 * (TT-179, D88). One fetch per 20 s is shared by every trip asked about; a failed fetch gives no positions until the next.
 * The iPhone's `RelayTrainPositions`.
 *
 * The wrong train check (TT-251, D127) also reads every train's last timed positions ([positions]): the last four per trip
 * with when each was read, kept across a failed fetch; while the phone moves it asks for the fast form, a copy of GO's
 * feed at most 15 s old (`?fresh=15`, `server/src/relay.ts`), reused for 10 s.
 */
class RelayTrainPositions(
    private val clock: AppClock = SystemClock,
    /** The fast form's download; null reads [download] for both. */
    fastDownload: (suspend () -> ByteArray)? = null,
    private val download: suspend () -> ByteArray,
) : TrainPositionProviding, TrainPositionHistoryProviding {
    private class Train(val startDate: Int?, val position: TrainPosition)

    private class History(val startDate: Int?, val positions: List<ReadPosition>)

    private class Latest(val startDate: Int?, val position: ReadPosition)

    private val fastDownload: suspend () -> ByteArray = fastDownload ?: download
    private val mutex = Mutex()
    private val flight = SingleFlight<Map<String, Train>>()
    private var trains: Map<String, Train> = emptyMap()
    private var history: Map<String, History> = emptyMap()
    private var latest: Map<String, Latest> = emptyMap()
    private var lastAttempt: Instant? = null

    override suspend fun position(of: TripKey): TrainPosition? {
        refreshIfDue()
        val train = mutex.withLock { trains[of.tripId] } ?: return null
        if (train.startDate != null && train.startDate != of.serviceDay.dateKey) return null
        return train.position
    }

    /** Every trip's last timed positions and latest position on [day] (TT-251, D127). */
    override suspend fun positions(day: ServiceDay, fast: Boolean): TrainPositionHistory {
        refreshIfDue(fast)
        return mutex.withLock {
            TrainPositionHistory(
                timed = history.filterValues { it.startDate == null || it.startDate == day.dateKey }.mapValues { it.value.positions },
                latest = latest.filterValues { it.startDate == null || it.startDate == day.dateKey }.mapValues { it.value.position },
            )
        }
    }

    private suspend fun refreshIfDue(fast: Boolean = false) {
        val now = clock.now()
        val last = mutex.withLock { lastAttempt }
        val reuse = if (fast) FAST_REUSE_SECONDS else REUSE_SECONDS
        if (!flight.isRunning() && last != null && now.secondsSince(last) < reuse) return
        mutex.withLock { lastAttempt = now }
        val read = if (fast) fastDownload else download
        val fetched = orNull { flight.run { decode(read()) } }
        mutex.withLock {
            trains = fetched.orEmpty()
            // The history stays on a failed fetch: it says nothing about where the trains were.
            if (fetched != null) record(fetched, now)
        }
    }

    /** Adds a fetch's positions to the history; two callers may record the same fetch, so a position is told by its time. */
    private fun record(fetched: Map<String, Train>, readAt: Instant) {
        val newLatest = latest.toMutableMap()
        val newHistory = history.toMutableMap()
        for ((trip, train) in fetched) {
            newLatest[trip] = Latest(train.startDate, ReadPosition(train.position, readAt))
            if (!train.position.hasVehicleTime) continue
            val positions = newHistory[trip]?.positions.orEmpty()
            if (positions.any { it.position.reportedAt == train.position.reportedAt }) continue
            val sorted = (positions + ReadPosition(train.position, readAt)).sortedBy { it.position.reportedAt }
            newHistory[trip] = History(train.startDate, sorted.takeLast(HISTORY_COUNT))
        }
        history = newHistory.filterValues { entry ->
            readAt.secondsSince(entry.positions.lastOrNull()?.readAt ?: Instant.DISTANT_PAST) <= HISTORY_KEEPS_SECONDS
        }
        latest = newLatest.filterValues { readAt.secondsSince(it.position.readAt) <= HISTORY_KEEPS_SECONDS }
    }

    @Serializable
    private class Body(val timestamp: Double? = null, val trains: List<Train>) {
        @Serializable
        class Train(
            val tripId: String,
            val startDate: String? = null,
            val latitude: Double,
            val longitude: Double,
            val timestamp: Double? = null,
        )
    }

    companion object {
        /** A fetch this recent is reused. */
        const val REUSE_SECONDS = 20.0

        /** The fast form's reuse. */
        const val FAST_REUSE_SECONDS = 10.0

        /** Timed positions kept per trip. */
        const val HISTORY_COUNT = 4

        /** A trip with no new position for this long leaves the history. */
        const val HISTORY_KEEPS_SECONDS = 10 * 60.0

        private val json = Json { ignoreUnknownKeys = true }

        fun relay(http: HttpGet, clock: AppClock = SystemClock) =
            RelayTrainPositions(clock, fastDownload = { http.get(Relay.TRAINS_FAST) }) { http.get(Relay.TRAINS) }

        private fun decode(data: ByteArray): Map<String, Train> {
            val body = json.decodeFromString<Body>(data.decodeToString())
            val feedTime = body.timestamp ?: 0.0
            return body.trains.associate { train ->
                // A train with no time of its own takes the feed's (TT-242, D120: an automatic start never counts it).
                val position = TrainPosition(
                    coordinate = GeoPoint(train.latitude, train.longitude),
                    reportedAt = instantOfEpochSeconds(train.timestamp ?: feedTime),
                    hasVehicleTime = train.timestamp != null,
                )
                train.tripId to Train(train.startDate?.toIntOrNull(), position)
            }
        }
    }
}
