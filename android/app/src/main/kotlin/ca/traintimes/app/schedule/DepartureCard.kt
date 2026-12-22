package ca.traintimes.app.schedule

import ca.traintimes.app.design.TripStatus
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.TrainTag
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.rules.isUsable
import kotlin.time.Instant

/**
 * What one timeline card shows (the iPhone's `DepartureCard`, TT-113, TT-157), every time already formatted by the one
 * formatter (D17). Three fixed rows (D50): time and Express bolt; platform, countdown and trip length; status and arrival.
 */
data class DepartureCard(
    val id: TripKey,
    /** The next usable train: 34 sp time, the glint on its line, "in N min" once its platform is posted (TT-248). */
    val isNext: Boolean,
    /** "7:32 AM": the expected departure, else the scheduled one. */
    val time: String,
    /** A late train's scheduled departure, struck after [time] while 1 min or more late (TT-273, D141). */
    val scheduledTime: String?,
    /** The estimated arrival when the feed gives one, else the scheduled one; labelled "Arrival". */
    val arrivalTime: String,
    /** "40 min ride". */
    val tripLength: String,
    val status: TripStatus,
    /** Next train only, once its platform number is posted (TT-248, D125): "in 11 min", or "Departing". */
    val relativeTime: String?,
    /** "2", or null until GO posts it (the pill shows a dash). */
    val platform: String?,
    /** The next train within 15 min of leaving with no platform yet: the dash pulses (TT-162, D55). */
    val awaitsPlatform: Boolean,
    val isExpress: Boolean,
    /** Cancelled or stop skipped: red x marker, struck times, no bolt, never the lead. */
    val isCancelled: Boolean,
    /** A cancelled card with a usable train below it: "Next usable below". */
    val hasNextUsableBelow: Boolean,
    /** The train has left (D86, D114): flat, grey, "Departed", a small solid dot on the rail. */
    val isDeparted: Boolean,
    /** Standing at the rider's station with its platform posted (D114): the pill filled and "Boarding". */
    val isBoarding: Boolean,
    /** My trains' card only (TT-253, D129): when its train runs, "Tomorrow", in grey after the platform. */
    val dayWord: String? = null,
) {
    /** "Departed" once the train has left, unless cancelled; "Boarding" at its platform; else its status. */
    val shownStatus: TripStatus
        get() = when {
            isDeparted && !isCancelled -> TripStatus.Departed
            isBoarding -> TripStatus.Boarding
            else -> status
        }

    /** Delayed: the time and arrival are amber (D50). */
    val isDelayed: Boolean get() = status is TripStatus.Delayed

    companion object {
        fun of(
            departure: Departure,
            isNext: Boolean,
            nextUsableBelow: Boolean,
            awaitsPlatform: Boolean,
            isDeparted: Boolean,
            isBoarding: Boolean,
            now: Instant,
            formatter: TimeFormatter,
        ): DepartureCard {
            val time = formatter.time(departure.departureTime)
            val arrival = departure.expectedArrival ?: departure.trip.scheduledArrival
            // Ring = Scheduled (D50): stale and offline read Scheduled on the card; the status row says why.
            val status = TripStatus.of(departure.status, formatter).let { if (it.isLive) it else TripStatus.Scheduled }
            val platform = (departure.trip.platform as? Platform.Published)?.name
            val isCancelled = !departure.isUsable
            val scheduled = formatter.time(departure.trip.scheduledDeparture)
            val lateBy = departure.expectedDeparture?.let { it - departure.trip.scheduledDeparture }?.inWholeSeconds ?: 0
            return DepartureCard(
                id = departure.id,
                isNext = isNext,
                time = time,
                scheduledTime = if (!isCancelled && lateBy >= 60 && scheduled != time) scheduled else null,
                arrivalTime = formatter.time(arrival),
                tripLength = formatter.tripLength(departure.departureTime, arrival),
                status = status,
                relativeTime = if (isNext && platform != null) formatter.relative(departure.departureTime, now) else null,
                platform = platform,
                awaitsPlatform = awaitsPlatform,
                isExpress = TrainTag.EXPRESS in departure.trip.tags,
                isCancelled = isCancelled,
                hasNextUsableBelow = isCancelled && nextUsableBelow,
                isDeparted = isDeparted,
                isBoarding = isBoarding,
            )
        }
    }
}

/** The status for a resolved domain status (D12, D13); stale's time from the one formatter. */
fun TripStatus.Companion.of(status: TrainStatus, formatter: TimeFormatter): TripStatus = when (status) {
    TrainStatus.OnTime -> TripStatus.OnTime
    is TrainStatus.Delayed -> TripStatus.Delayed(status.minutes)
    is TrainStatus.Cancelled -> TripStatus.Cancelled
    TrainStatus.StopSkipped -> TripStatus.StopSkipped
    TrainStatus.Scheduled -> TripStatus.Scheduled
    is TrainStatus.Stale -> TripStatus.LastReported(formatter.time(status.lastReported))
    TrainStatus.Offline -> TripStatus.Offline
}
