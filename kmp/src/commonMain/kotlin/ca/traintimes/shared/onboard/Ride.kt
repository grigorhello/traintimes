package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.secondsSince
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One ride on one train (TT-171): the trip, its service date and the stretch the rider rides, from the station they got
 * on at to their stop. Saved on device while it lasts, so it survives a relaunch. The iPhone's `Ride`.
 */
@Serializable
data class Ride(
    val tripId: String,
    /** The GTFS service date, 20261127. */
    val serviceDate: Int,
    val originId: String,
    val destinationId: String,
) {
    constructor(trip: TripKey, from: String, to: String) : this(trip.tripId, trip.serviceDay.dateKey, from, to)

    val tripKey: TripKey get() = TripKey(ServiceDay.fromDateKey(serviceDate), tripId)
}

/**
 * What the ride engine needs from the schedule: the stops from the origin to your stop with their scheduled times and,
 * when the feed has the trip's track, where each is along it.
 */
data class RidePlan(
    /** The origin first, your stop last; two at least. */
    val stops: List<Stop>,
    /** Null when the feed gives the trip no track, or a stop no place: the ride then runs on the timetable alone. */
    val track: Track?,
    /**
     * The stations passed without stopping, in the order the train passes them ([RidePlan.skipped]); empty on a train that
     * stops everywhere, and where the line's order is not known.
     */
    val skipped: List<Skipped> = emptyList(),
    /** The Schedule card's express tag (D35) for this trip between the ride's two ends: the bolt by the train. */
    val isExpress: Boolean = false,
) {
    data class Stop(val station: Station, val arrival: Instant, val departure: Instant)

    /** The trip's track and each stop's distance along it, in the order of [stops]. */
    data class Track(val shape: TrackShape, val stopDistances: List<Double>)

    /**
     * A station the train passes without stopping between two of the ride's stops (TT-232, D111): a disabled row on the
     * ride screen, a hollow dot on the card's stop line.
     */
    data class Skipped(
        val station: Station,
        /** The stop in [stops] it comes after. */
        val after: Int,
        /**
         * How far from that stop to the next one it is, 0 to 1: by distance along the track where the feed places it,
         * evenly between the two otherwise. The train passes its row when the clock is that far along the stretch.
         */
        val along: Double,
    )

    /**
     * Where the timetable has the train at [time], in metres along its track: standing at each stop from its arrival to
     * its departure, at an even speed between them, waiting at the first stop before it leaves and at the last after.
     */
    fun scheduledAlong(time: Instant): Double {
        val distances = track?.stopDistances ?: return 0.0
        val lastDistance = distances.lastOrNull() ?: return 0.0
        for (index in stops.indices) {
            if (time < stops[index].arrival) {
                if (index == 0) return distances[0]
                val leaves = stops[index - 1].departure
                val span = stops[index].arrival.secondsSince(leaves)
                val fraction = if (span > 0) (time.secondsSince(leaves) / span).coerceIn(0.0, 1.0) else 1.0
                return distances[index - 1] + (distances[index] - distances[index - 1]) * fraction
            }
            if (time <= stops[index].departure) return distances[index]
        }
        return lastDistance
    }

    companion object {
        /**
         * A station this close to the trip's track is on the train's way; further off it is on another branch of its line
         * (Hamilton GO Centre for a Niagara train), and is left out.
         */
        const val ON_TRACK_DISTANCE = 750.0

        /** A skipped station's share of its stretch is kept inside these, so its row is never on a stop's. */
        val ALONG_LIMITS = 0.04..0.9

        /**
         * The stations the train passes without stopping between the ride's [stops], on line [lineId], in the order it
         * passes them (the iPhone's `RidePlan.skipped`). Each is placed along its stretch by distance where the trip has a
         * track and [places] has the station (so the train on screen passes its row about when the real train passes it),
         * evenly otherwise. Empty when the line's order is not known (`GoNetwork.stationsBetween`): the ride then shows its
         * stops only.
         */
        fun skipped(stops: List<Stop>, track: Track?, lineId: String?, places: Map<String, GeoPoint> = emptyMap()): List<Skipped> {
            if (lineId == null) return emptyList()
            val between = GoNetwork.stationsBetween(stops.map { it.station.id }, lineId) ?: return emptyList()
            val result = mutableListOf<Skipped>()
            for ((index, stations) in between.withIndex()) {
                if (stations.isEmpty()) continue
                var kept: List<Station> = stations
                val measured = mutableListOf<Double>()
                if (track != null && track.stopDistances.size == stops.size) {
                    val start = track.stopDistances[index]
                    val span = track.stopDistances[index + 1] - start
                    val placed = mutableListOf<Station>()
                    for (station in stations) {
                        val place = places[station.id]
                        if (span <= 0 || place == null) {
                            placed += station
                            continue
                        }
                        val projection = track.shape.project(place, start)
                        if (projection.off > ON_TRACK_DISTANCE) continue
                        placed += station
                        measured += (projection.along - start) / span
                    }
                    kept = placed
                }
                val edges = listOf(0.0) + measured + listOf(1.0)
                val isMeasured = measured.size == kept.size && edges.zipWithNext().all { (a, b) -> a < b }
                for ((order, station) in kept.withIndex()) {
                    val along = if (isMeasured) measured[order] else (order + 1).toDouble() / (kept.size + 1)
                    result += Skipped(station, index, along.coerceIn(ALONG_LIMITS.start, ALONG_LIMITS.endInclusive))
                }
            }
            return result
        }
    }
}

/** The live word on a trip from GO's TripUpdates feed (D36), as the ride uses it. */
data class RideStatus(
    /** Seconds late at your stop, or at the last stop before it with an estimate; null with none. */
    val delay: Double? = null,
    val isCancelled: Boolean = false,
) {
    companion object {
        val NONE = RideStatus()
    }
}

/** The schedule side of a ride: the GO GTFS feed (`GtfsScheduleRepository`), fakes in tests. */
interface RideDataProviding {
    /** The ride's stops and track; null when the trip does not run that day between those stations. */
    suspend fun ridePlan(ride: Ride): RidePlan?

    /** The trip's delay and cancellation from the live feed; [RideStatus.NONE] without one. */
    suspend fun rideStatus(ride: Ride): RideStatus
}

/** One fix from the phone, as the ride uses it. */
data class LocationFix(
    val coordinate: GeoPoint,
    /** Metres; a negative value means the fix is not valid. */
    val horizontalAccuracy: Double,
    /** The phone has stopped moving, so the system pauses its updates until it moves again: the last fix still holds. */
    val isStationary: Boolean = false,
    /** Seconds since the system measured it: a fix can be handed over late, after a pause in the background (TT-220). */
    val age: Double = 0.0,
)

/**
 * The phone's location during a ride (TT-171), and the automatic ride's watch's (TT-242, D120): When In Use permission, and
 * updates in the background while a ride lasts. Through it When In Use is asked only when a ride the rider asked for starts
 * (D60 rule 4 as revised by D116 and D120). The app's system reader on each phone, a fake in tests.
 */
interface LocationProviding {
    /** When In Use or Always is allowed. Reading it never asks. */
    val isAuthorized: Boolean

    /** The rider has not answered the When In Use prompt yet, so [requestWhenInUse] would show it. Reading it never asks. */
    val canAsk: Boolean

    /** Precise Location is on. Reading it never asks. An automatic start needs it (TT-242, D120). */
    val isPrecise: Boolean

    /** Shows the system's When In Use prompt if the rider has not answered it yet; true when location is allowed. */
    suspend fun requestWhenInUse(): Boolean

    /**
     * Starts the ride's updates, about one a second, which keep coming in the background until [stopUpdates]. Called while
     * updates already run, it only swaps the callback: the same session goes on.
     */
    fun startUpdates(onFix: (LocationFix) -> Unit)

    fun stopUpdates()

    /** Starts the running updates again with the same callback (TT-251, D127). Nothing while no updates run. */
    fun restartUpdates() {}
}

/** How a ride started (TT-242), saved with it, so `ride_ended` says it after a relaunch. The iPhone's `RideStartSource`. */
@Serializable
enum class RideStartSource(val value: String) {
    /** "I'm on board" in Trip details. */
    @SerialName("on_board")
    ON_BOARD("on_board"),

    /** Yes on the departure question: the card, its notification or Schedule's strip (TT-231). */
    @SerialName("departure")
    DEPARTURE("departure"),

    /** By itself, on an alerted train the phone left the station with (TT-242, D120). */
    @SerialName("auto")
    AUTO("auto"),
}

/** A ride that ended at your stop after the phone's own fix placed the train there (TT-234, D116): Automatic direction's proof. */
data class RideArrival(val stopId: String, val at: Instant)
