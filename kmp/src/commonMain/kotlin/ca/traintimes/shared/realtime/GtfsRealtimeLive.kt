package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveTripUpdate
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripStop
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.schedule.GtfsFeed
import ca.traintimes.shared.schedule.GtfsTimetable
import ca.traintimes.shared.realtime.GtfsRealtimeFeed.StopTimeUpdate.Relationship
import kotlin.time.Instant

/** The trip updates for one service day, by trip id (D9). An update dated another day is left out. */
fun GtfsRealtimeFeed.tripUpdates(on: ServiceDay): Map<String, GtfsRealtimeFeed.TripUpdate> {
    val date = on.dateKey.toString()
    val updates = mutableMapOf<String, GtfsRealtimeFeed.TripUpdate>()
    for (update in tripUpdates) {
        if (update.startDate == null || update.startDate == date) updates[update.tripId] = update
    }
    return updates
}

/**
 * What the feed says about one direct trip between the route's stations (TT-131, D36). Null when it gives no estimate for
 * the departure from the route's origin, so the trip stays Scheduled: a trip in the feed with no applicable estimate is
 * missing live data and never On time (D12, D13).
 *
 * - Cancelled: the trip is CANCELED or DELETED.
 * - Stop skipped: the origin or the destination is SKIPPED.
 * - Departure: the origin's own departure, else its arrival; else the delay of the nearest earlier stop with an estimate,
 *   which carries on down the line as GTFS-realtime defines; else the trip-wide delay. NO_DATA at the origin, or at that
 *   earlier stop, means no estimate.
 * - Arrival: only the destination's own estimate (Q3, D15); a delay carried from earlier stops is not one. GO's feed posts
 *   departures only, so the destination's departure stands in when it has no arrival (D89).
 */
fun GtfsRealtimeFeed.TripUpdate.live(on: GtfsTimetable.Call, feedTime: Instant): LiveTripUpdate? {
    val call = on
    val reportedAt = timestamp ?: feedTime
    if (isCancelled) return LiveTripUpdate(isCancelled = true, reportedAt = reportedAt)

    val positioned = stopTimeUpdates.mapNotNull { update ->
        val position = update.stopId?.let { call.stops.indexOf(it) }?.takeIf { it >= 0 } ?: return@mapNotNull null
        position to update
    }
    val origin = positioned.lastOrNull { it.first == call.from }?.second
    val destination = positioned.lastOrNull { it.first == call.to }?.second
    if (origin?.relationship == Relationship.SKIPPED || destination?.relationship == Relationship.SKIPPED) {
        return LiveTripUpdate(isStopSkipped = true, reportedAt = reportedAt)
    }

    val scheduledDeparture = call.departures[call.from]
    val earlier = positioned.lastOrNull { it.first < call.from && it.second.relationship != Relationship.SKIPPED }
    val departureDelay = when {
        origin != null -> origin.lateness(call.arrivals[call.from], scheduledDeparture)
        earlier != null -> earlier.second.lateness(call.arrivals[earlier.first], call.departures[earlier.first])
        else -> delay?.toDouble()
    } ?: return null

    val scheduledArrival = call.arrivals[call.to]
    val expectedArrival = destination?.let { stop ->
        if (stop.relationship != Relationship.SCHEDULED) return@let null
        val event = stop.arrival ?: stop.departure ?: return@let null
        event.time ?: event.delay?.let { scheduledArrival.plusSeconds(it.toDouble()) }
    }
    return LiveTripUpdate(
        expectedDeparture = scheduledDeparture.plusSeconds(departureDelay),
        expectedArrival = expectedArrival,
        delayMinutes = (departureDelay / 60).toInt(),
        reportedAt = reportedAt,
    )
}

/**
 * The train has left the route's origin (TT-233, D114): GO lists only the stops still ahead and drops each one once the
 * train has left it (D89), so an update that lists stops after the origin and none at or before it is a train past it.
 * A cancelled trip keeps every stop, and an update with no stop of this trip says nothing.
 */
fun GtfsRealtimeFeed.TripUpdate.hasLeft(call: GtfsTimetable.Call): Boolean {
    if (isCancelled) return false
    val positions = stopTimeUpdates.mapNotNull { update -> update.stopId?.let { call.stops.indexOf(it) }?.takeIf { it >= 0 } }
    return positions.isNotEmpty() && positions.all { it > call.from }
}

/**
 * Trip details' stop list with the feed's own estimate and skipped flag at each stop (D32). A stop the feed says nothing
 * about keeps its scheduled time only.
 */
fun GtfsRealtimeFeed.TripUpdate.applied(to: List<TripStop>): List<TripStop> {
    if (isCancelled) return to
    return to.mapIndexed { index, stop ->
        val update = stopTimeUpdates.lastOrNull { it.stopId == stop.station.id } ?: return@mapIndexed stop
        when (update.relationship) {
            Relationship.SKIPPED -> stop.copy(isSkipped = true)
            Relationship.SCHEDULED -> {
                // The origin's time is its departure, every later stop's its arrival.
                val events = if (index == 0) listOf(update.departure, update.arrival) else listOf(update.arrival, update.departure)
                stop.copy(
                    expected = events.filterNotNull().firstNotNullOfOrNull { event ->
                        event.time ?: event.delay?.let { stop.scheduled.plusSeconds(it.toDouble()) }
                    },
                )
            }
            Relationship.NO_DATA -> stop
        }
    }
}

/**
 * The alert as a notice for a line (TT-132, D37), or null when it is not one. A line notice names one of the line's routes
 * without a trip (a stop may narrow it); an alert about a trip or a stop alone is not a line notice. It shows while one of
 * its active periods holds [now], or always with none. Its reported time is the start of that period, else the feed's
 * time. The stations it names, with the line's route or alone, are kept (TT-266, D138).
 */
fun GtfsRealtimeFeed.Alert.lineNotice(line: Line, routeCodes: Set<String>, now: Instant, feedTime: Instant): LineNotice? {
    fun isLine(entity: GtfsRealtimeFeed.InformedEntity) = entity.routeId?.let { GtfsFeed.routeCode(it) in routeCodes } == true
    val scoped = informedEntities.any { !it.hasTrip && isLine(it) }
    // GO writes an unused field as "" (D91): a station entity has route "", a line entity stop "".
    val stations = informedEntities.filter { !it.hasTrip && (it.routeId.isNullOrEmpty() || isLine(it)) }
        .mapNotNull { it.stopId }.filter { it.isNotEmpty() }
    val period = if (activePeriods.isEmpty()) {
        GtfsRealtimeFeed.ActivePeriod()
    } else {
        activePeriods.firstOrNull { (it.start == null || it.start <= now) && (it.end == null || now <= it.end) }
    }
    val text = header ?: description
    if (!scoped || period == null || text.isNullOrEmpty()) return null
    return LineNotice(
        id = id,
        lineName = line.name,
        text = text,
        details = if (header == null || description?.isEmpty() == true) null else description,
        reportedAt = period.start ?: feedTime,
        stations = stations.toSet(),
    )
}

/** Seconds late at this stop: the departure's time or delay, else the arrival's. Null for NO_DATA, or with no times. */
private fun GtfsRealtimeFeed.StopTimeUpdate.lateness(scheduledArrival: Instant, scheduledDeparture: Instant): Double? {
    if (relationship != Relationship.SCHEDULED) return null
    return departure?.lateness(scheduledDeparture) ?: arrival?.lateness(scheduledArrival)
}

/** Seconds late against a scheduled time: from the estimated time, else the reported delay. */
private fun GtfsRealtimeFeed.Event.lateness(scheduled: Instant): Double? = time?.secondsSince(scheduled) ?: delay?.toDouble()
