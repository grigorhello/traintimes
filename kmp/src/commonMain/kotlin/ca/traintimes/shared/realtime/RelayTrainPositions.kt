package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.instantOfEpochSeconds
import ca.traintimes.shared.models.secondsSince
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
 * The iPhone's `RelayTrainPositions`; the wrong train check's history of positions comes with TT-317.
 */
class RelayTrainPositions(
    private val clock: AppClock = SystemClock,
    private val download: suspend () -> ByteArray,
) : TrainPositionProviding {
    private class Train(val startDate: Int?, val position: TrainPosition)

    private val mutex = Mutex()
    private val flight = SingleFlight<Map<String, Train>>()
    private var trains: Map<String, Train> = emptyMap()
    private var lastAttempt: Instant? = null

    override suspend fun position(of: TripKey): TrainPosition? {
        refreshIfDue()
        val train = mutex.withLock { trains[of.tripId] } ?: return null
        if (train.startDate != null && train.startDate != of.serviceDay.dateKey) return null
        return train.position
    }

    private suspend fun refreshIfDue() {
        val now = clock.now()
        val last = mutex.withLock { lastAttempt }
        if (!flight.isRunning() && last != null && now.secondsSince(last) < REUSE_SECONDS) return
        mutex.withLock { lastAttempt = now }
        val fetched = orNull { flight.run { decode(download()) } }
        mutex.withLock { trains = fetched.orEmpty() }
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

        private val json = Json { ignoreUnknownKeys = true }

        fun relay(http: HttpGet, clock: AppClock = SystemClock) = RelayTrainPositions(clock) { http.get(Relay.TRAINS) }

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
