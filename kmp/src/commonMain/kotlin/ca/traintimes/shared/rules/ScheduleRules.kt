package ca.traintimes.shared.rules

import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.LiveTripUpdate
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.secondsSince
import kotlin.time.Instant

/** The data mode the status row and Trip details' freshness line state (D14). The iPhone's `Freshness`. */
sealed interface Freshness {
    data class Live(val updatedAt: Instant) : Freshness
    data object ScheduledOnly : Freshness
    data class Stale(val lastReported: Instant) : Freshness
    data class Offline(val lastUpdated: Instant?) : Freshness

    val isLive: Boolean get() = this is Live

    companion object {
        /** Live data older than this many seconds is demoted to "Last reported" (Q2). */
        const val THRESHOLD_SECONDS = 3 * 60.0

        fun of(live: LiveSnapshot, now: Instant): Freshness {
            val updatedAt = live.updatedAt
            return when {
                live.isOffline -> Offline(updatedAt)
                updatedAt != null -> if (now.secondsSince(updatedAt) > THRESHOLD_SECONDS) Stale(updatedAt) else Live(updatedAt)
                else -> ScheduledOnly
            }
        }
    }
}

/** Delayed starts at a reported delay of 3 min (D12). */
const val DELAY_THRESHOLD_MINUTES = 3

/**
 * D12/D13: On time and Delayed need fresh live data for today. Missing, stale or offline data and any other day mean
 * Scheduled, never On time. A reported cancellation or skipped stop stands for the rest of the day.
 */
fun TrainStatus.Companion.resolve(trip: Trip, update: LiveTripUpdate?, freshness: Freshness, isToday: Boolean): TrainStatus {
    if (!isToday || update == null) return TrainStatus.Scheduled
    if (update.isCancelled) return TrainStatus.Cancelled(update.reportedAt)
    if (update.isStopSkipped) return TrainStatus.StopSkipped
    if (!freshness.isLive) return TrainStatus.Scheduled
    val delay = update.delayMinutes
        ?: update.expectedDeparture?.let { (it.secondsSince(trip.scheduledDeparture) / 60).toInt() }
        ?: 0
    return if (delay >= DELAY_THRESHOLD_MINUTES) TrainStatus.Delayed(delay, update.reportedAt) else TrainStatus.OnTime
}

/**
 * Resolves every trip's status and sorts by expected departure, else scheduled. Offline, a cached platform may have
 * changed since, so every card reads "Platform pending" (TT-115); otherwise today's trains take the platform GO posts
 * (TT-225), where the train feed places them and whether the feed says they have left (TT-233): offline and on another
 * day those say nothing, so the train follows the clock (`BoardingRule`).
 */
fun Departure.Companion.resolve(trips: List<Trip>, live: LiveSnapshot, freshness: Freshness, isToday: Boolean): List<Departure> =
    trips.map { scheduled ->
        var trip = scheduled
        var isSeen = isToday
        val posted = live.platforms[trip.key.tripId]
        if (freshness is Freshness.Offline) {
            trip = trip.copy(platform = Platform.Pending)
            isSeen = false
        } else if (isToday && posted != null) {
            trip = trip.copy(platform = Platform.Published(posted))
        }
        val update = live.updates[trip.key.tripId]
        val status = TrainStatus.resolve(trip, update, freshness, isToday)
        val hasEstimate = status is TrainStatus.OnTime || status is TrainStatus.Delayed
        Departure(
            trip = trip,
            status = status,
            expectedDeparture = if (hasEstimate) update?.expectedDeparture else null,
            expectedArrival = if (hasEstimate) update?.expectedArrival else null,
            originFix = if (isSeen) live.originFixes[trip.key.tripId] else null,
            hasLeftOrigin = isSeen && trip.key.tripId in live.leftOrigin,
        )
    }.sortedWith(compareBy({ it.departureTime }, { it.trip.key.tripId }))

/** Cancelled trains and skipped stops are never usable: never the next train, and left out of fold labels. */
val Departure.isUsable: Boolean
    get() = status !is TrainStatus.Cancelled && status !is TrainStatus.StopSkipped

/** A delayed train keeps a hollow marker and a struck pill at its scheduled time; its card moves to the expected time. */
val Departure.scheduledMarker: Instant?
    get() {
        val expected = expectedDeparture
        return if (status is TrainStatus.Delayed && expected != null && expected > trip.scheduledDeparture) trip.scheduledDeparture else null
    }

/** The countdown "in 1 min" to "in 15 min": the window in which the next train's card shows the platform placeholder. */
val PLATFORM_WAIT_MINUTES = 1..15

/**
 * The card shows the pulsing placeholder in place of the dash only while the platform is worth waiting for: the next
 * usable train within 15 min of leaving, its platform still pending, fresh live data and a station whose feed publishes
 * platforms (TT-162, D55; TT-248, D125).
 */
fun Departure.awaitsPlatform(isNext: Boolean, now: Instant, freshness: Freshness, hasPlatformSource: Boolean): Boolean {
    if (!isNext || !isUsable || !hasPlatformSource || !freshness.isLive || trip.platform != Platform.Pending) return false
    // The same whole minutes the card's countdown shows (`TimeFormatter.relative`).
    return (departureTime.secondsSince(now) / 60).toInt() in PLATFORM_WAIT_MINUTES
}

/** A notice reported longer ago than this many seconds is a standing advisory, not news, and rests (TT-266). */
const val LINE_NOTICE_MAX_AGE_SECONDS = 30 * 24 * 3600.0

/**
 * The notices a rider on [route] sees (TT-266): one per notice (a copy with the same id, or the same headline and text,
 * merged into the first), only those that name no station or name the route's From or To (D138), and none reported more
 * than 30 days before [now]. Order is kept.
 */
fun LineNotice.Companion.shown(notices: List<LineNotice>, route: Route, now: Instant): List<LineNotice> {
    val ends = setOf(route.from.id, route.to.id)
    val merged = mutableListOf<LineNotice>()
    for (notice in notices) {
        if (!(notice.stations.isEmpty() || notice.stations.any { it in ends })) continue
        if (now.secondsSince(notice.reportedAt) > LINE_NOTICE_MAX_AGE_SECONDS) continue
        val index = merged.indexOfFirst { it.isCopyOf(notice) }
        if (index >= 0) {
            val known = merged[index].allIds
            merged[index] = merged[index].copy(copyIds = merged[index].copyIds + notice.allIds.filter { it !in known })
        } else {
            merged += notice
        }
    }
    return merged
}

private fun LineNotice.isCopyOf(other: LineNotice): Boolean =
    allIds.any { it in other.allIds } ||
        (letters(text) == letters(other.text) && letters(details ?: "") == letters(other.details ?: ""))

/** The text without case or spaces: GO posts copies that differ by one space ("GO. There" and "GO.There"). */
private fun letters(text: String): String = text.lowercase().filterNot { it.isWhitespace() }
