package ca.traintimes.shared.models

import kotlin.time.Instant

/** A place on the map, WGS 84. */
data class GeoPoint(val latitude: Double, val longitude: Double)

/**
 * A GO station. One station is one id, whatever name or lines it was loaded with, so a station from the saved route
 * equals the same station picked in search.
 */
data class Station(
    val id: String,
    val name: String,
    /** The lines that serve the station, for its line context in the station picker (TT-121). */
    val lines: List<String> = emptyList(),
    /** Where the station is (GTFS stop_lat/stop_lon), for Directions (TT-188, D64); null where the feed gives none. */
    val place: GeoPoint? = null,
    /** Metres from Union along each of its lines, by line name (TT-200, D83): the station picker's line order. */
    val distanceFromUnion: Map<String, Double> = emptyMap(),
    /** GTFS `wheelchair_boarding` on a trip's stops (TT-275, D143); null where the feed says nothing. */
    val isStepFree: Boolean? = null,
) {
    override fun equals(other: Any?): Boolean = other is Station && other.id == id
    override fun hashCode(): Int = id.hashCode()
}

/** A GO line: its code ("LW"), its name and the feed's colour ("#98002e", null when the feed has none). */
data class Line(val id: String, val name: String, val colorHex: String?)

data class Route(val from: Station, val to: Station, val line: Line?)

sealed interface Platform {
    data class Published(val name: String) : Platform
    data object Pending : Platform
}

/** Express is the only tag in v1 (D21); it is shown only when the feed verifies it. */
enum class TrainTag { EXPRESS }

/** The closed status set (D12). */
sealed interface TrainStatus {
    data object OnTime : TrainStatus
    data class Delayed(val minutes: Int, val reportedAt: Instant) : TrainStatus
    data class Cancelled(val reportedAt: Instant) : TrainStatus
    data object StopSkipped : TrainStatus
    data object Scheduled : TrainStatus
    data class Stale(val lastReported: Instant) : TrainStatus
    data object Offline : TrainStatus

    companion object
}

/** One direct train between the route's stations, as published in the schedule. */
data class Trip(
    val key: TripKey,
    val scheduledDeparture: Instant,
    val scheduledArrival: Instant,
    /** "Platform pending" while offline (`Departure.resolve`). */
    val platform: Platform,
    val tags: List<TrainTag>,
    /** GTFS `bikes_allowed` (TT-275, D143): GO says no bikes on its rush hour trains. Null where the feed says nothing. */
    val bikes: Bikes? = null,
) {
    val id: TripKey get() = key

    enum class Bikes { ALLOWED, NOT_ALLOWED }
}

/** Live evidence for one trip, as reported by the feed. */
data class LiveTripUpdate(
    val expectedDeparture: Instant? = null,
    val expectedArrival: Instant? = null,
    /** Reported departure delay; derived from [expectedDeparture] when the feed gives none. */
    val delayMinutes: Int? = null,
    val isCancelled: Boolean = false,
    val isStopSkipped: Boolean = false,
    val reportedAt: Instant,
)

/** How far a train stood from the route's origin station when GO's train feed last placed it (TT-233, D114). */
data class OriginFix(
    /** Metres from the origin station's place. */
    val metres: Double,
    /** When the feed placed the train there. */
    val reportedAt: Instant,
)

/** Everything the live feed said for a route and service day. */
data class LiveSnapshot(
    /** When the live data was produced: the feed's own timestamp, never later than the fetch (TT-131). */
    val updatedAt: Instant?,
    val isOffline: Boolean = false,
    /** GO's departures board for the origin posts platforms, so a train with none yet is waiting for one (TT-162, TT-225). */
    val hasPlatformSource: Boolean = false,
    /** Keyed by feed trip id. */
    val updates: Map<String, LiveTripUpdate> = emptyMap(),
    /** The platform GO posts at the route's origin, keyed by feed trip id (TT-225). */
    val platforms: Map<String, String> = emptyMap(),
    /** How far each train near its time stood from the route's origin, keyed by feed trip id (TT-233, D114). */
    val originFixes: Map<String, OriginFix> = emptyMap(),
    /** The trips whose update no longer lists the route's origin: they have left it (D89, TT-233, D114). */
    val leftOrigin: Set<String> = emptySet(),
) {
    companion object {
        val EMPTY = LiveSnapshot(updatedAt = null)
    }
}

/** One stop of a trip between the route's stations (Trip details, TT-118). */
data class TripStop(
    /** Full stop name from the schedule: "Oakville GO". */
    val station: Station,
    val scheduled: Instant,
    /** The live feed's estimate for this stop; null when it gives none. */
    val expected: Instant? = null,
    /** Reported by the live feed: the train does not stop here. */
    val isSkipped: Boolean = false,
) {
    val id: String get() = station.id
}

/** A line-wide service notice (TT-132): shown as the Notice chip under the line name, never as a trip status. */
data class LineNotice(
    /** The feed's notice id; dismissing hides this id until a notice with a new id arrives. */
    val id: String,
    val lineName: String,
    /** One sentence: "Delays of up to 15 min near Port Credit". */
    val text: String,
    /** The full notice, when the feed gives more than the one sentence. */
    val details: String? = null,
    val reportedAt: Instant,
    /** The stations the notice names (TT-266): it shows only on a route from or to one of them. Empty: line-wide. */
    val stations: Set<String> = emptySet(),
    /** The feed ids of the same notice's other copies, merged into this one (TT-266); dismissing hides them all. */
    val copyIds: List<String> = emptyList(),
) {
    /** This notice's feed id and its copies'. */
    val allIds: List<String> get() = listOf(id) + copyIds

    companion object
}

/** A trip with its resolved status: what one timeline card shows. Identity is the trip's key (D9). */
data class Departure(
    val trip: Trip,
    val status: TrainStatus,
    /** Only set while the status rests on fresh live data; otherwise the card sits at its scheduled time. */
    val expectedDeparture: Instant?,
    val expectedArrival: Instant?,
    /** Where GO's train feed last placed the train against the route's origin (TT-233, D114). */
    val originFix: OriginFix? = null,
    /** The origin has dropped out of the trip's TripUpdates: the train has left it (TT-233, D114). */
    val hasLeftOrigin: Boolean = false,
) {
    val id: TripKey get() = trip.key

    /** Where the card sits on the timeline: expected when known, else scheduled. */
    val departureTime: Instant get() = expectedDeparture ?: trip.scheduledDeparture

    companion object
}
