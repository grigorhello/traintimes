package ca.traintimes.shared.onboard

import ca.traintimes.shared.alerts.IsoInstantSerializer
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.secondsSince
import kotlin.math.max
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * A ride that reached your stop 15 min or more late (TT-289, D155): what the money back reminder needs. Kept on the phone
 * only, for the 30 days GO takes a claim, and never uploaded: the day, the train, the two stations and the scheduled and
 * real arrival. The iPhone's `LateRide`.
 */
@Serializable
data class LateRide(
    val tripId: String,
    /** The GTFS service date, 20261215. */
    val serviceDate: Int,
    val originId: String,
    val originName: String,
    val destinationId: String,
    val destinationName: String,
    /** The line, once read from the station list; null until then, or when it could not be read. */
    val lineId: String? = null,
    val lineName: String? = null,
    /** The scheduled departure from your station. */
    @Serializable(with = IsoInstantSerializer::class) val departs: Instant,
    /** The scheduled arrival at your stop. */
    @Serializable(with = IsoInstantSerializer::class) val due: Instant,
    /** When the ride placed the train at your stop: the phone's fix, the train feed or the timetable corrected by them. */
    @Serializable(with = IsoInstantSerializer::class) val arrived: Instant,
    /** When the ride ended there and the app noted it. */
    @Serializable(with = IsoInstantSerializer::class) val notedAt: Instant,
    /** A demo ride with Settings › Testing › Arrives late: kept in memory only. */
    val isDemo: Boolean,
) {
    /** Whole minutes late at your stop, rounded down, so 14 min 59 s is 14 (GO's rule is 15 min or more). */
    val minutesLate: Int get() = max(0, (arrived.secondsSince(due) / 60).toInt())

    /** The day of the trip in Toronto, from its scheduled departure. */
    val day: ServiceDay get() = ServiceDay.calendarDayContaining(departs)

    /** The last day GO takes a claim: the 30th day after the ride. */
    val claimBy: ServiceDay get() = day.adding(LateRideRule.CLAIM_DAYS)

    val line: Line? get() = lineId?.let { Line(id = it, name = lineName ?: it, colorHex = null) }

    val ride: Ride get() = Ride(TripKey(ServiceDay.fromDateKey(serviceDate), tripId), originId, destinationId)
}

/**
 * When a ride is a late ride (TT-289, D155): it ended at your stop, by itself 2 min after or by Done or End ride there,
 * 15 min or more after its scheduled arrival there, by the ride's own measure. Never a ride ended early, Not on it, the
 * undo by itself, the wrong train's ending, a cancelled or left-the-line ride, and never a demo ride outside Settings ›
 * Testing › Arrives late. The iPhone's `LateRideRule`.
 */
object LateRideRule {
    /** GO's service guarantee: an arrival 15 min or more late. */
    const val MINUTES_LATE = 15

    /** GO takes a claim within 30 days; the strip goes with them. */
    const val CLAIM_DAYS = 30

    /** Not now hides the strip this long; it then shows once more. */
    const val PAUSE_SECONDS = 3 * 24 * 3600.0

    /** The strip shows at most this many times: once, and once more after Not now. */
    const val SHOWINGS = 2

    fun noted(
        ride: Ride,
        plan: RidePlan?,
        arrivedAt: Instant?,
        reason: RideEndReason?,
        isDemo: Boolean,
        demoCounts: Boolean,
        now: Instant,
    ): LateRide? {
        if (reason != RideEndReason.ARRIVED && reason != RideEndReason.BY_RIDER) return null
        if (arrivedAt == null || plan == null || plan.stops.size < 2) return null
        if (isDemo && !demoCounts) return null
        val origin = plan.stops.first()
        val stop = plan.stops.last()
        val late = LateRide(
            tripId = ride.tripId, serviceDate = ride.serviceDate,
            originId = origin.station.id, originName = origin.station.name,
            destinationId = stop.station.id, destinationName = stop.station.name,
            departs = origin.departure, due = stop.arrival, arrived = arrivedAt, notedAt = now, isDemo = isDemo,
        )
        return if (late.minutesLate >= MINUTES_LATE) late else null
    }
}
