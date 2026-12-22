package ca.traintimes.shared.rules

import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.OriginFix
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import kotlin.time.Instant

/**
 * Boarding at the platform (TT-233, D114): one rule for the Schedule card, Trip details and the Live Activity, and the
 * alert server's port of it (`server/src/activity.ts`). The iPhone's `BoardingRule`.
 *
 * - **Boarding** while GO's train feed places the train within 350 m of the rider's station, not more than 2 min ago,
 *   and its platform is posted. It stays Boarding past its time while the train stands there.
 * - **Departed** when the origin has dropped out of the trip's TripUpdates (from 1 min before its time), or its position
 *   is farther than 350 m once its time has come. In the minute before its time a far position alone is not a departure.
 * - **No fresh position**: the clock. Never Boarding on a guess.
 * - Cancelled trains and skipped stops never board; they follow the clock.
 */
object BoardingRule {
    /** A train this close to the station's place, in metres, stands at it. */
    const val RADIUS = 350.0

    /** A position older than this many seconds says nothing. */
    const val FIX_MAX_AGE_SECONDS = 2 * 60.0

    /** The feed's word that the train has left counts from this many seconds before its time. */
    const val DEPART_LEAD_SECONDS = 60.0

    /** What said the train has left (`train_departed`'s `source`). */
    enum class Source(val value: String) {
        /** Its position is away from the station. */
        MOVED("moved"),

        /** The station dropped out of the trip's TripUpdates. */
        FEED("feed"),

        /** Its time came and no position says otherwise. */
        CLOCK("clock"),
    }

    sealed interface Phase {
        /** Not at the platform as far as anyone knows, and not left. */
        data object Waiting : Phase

        /** Standing at the rider's station with its platform posted. */
        data object Boarding : Phase

        data class Departed(val by: Source) : Phase

        val isDeparted: Boolean get() = this is Departed

        /** What said so; null while the train has not left. */
        val source: Source? get() = (this as? Departed)?.by
    }

    /** The train's phase at [now], for a train on Today (another day has no fix and reads the clock). */
    fun phase(departure: Departure, now: Instant): Phase {
        val leaves = departure.departureTime
        val clock = if (now >= leaves) Phase.Departed(Source.CLOCK) else Phase.Waiting
        if (!departure.isUsable) return clock
        if (departure.hasLeftOrigin && now >= leaves.plusSeconds(-DEPART_LEAD_SECONDS)) return Phase.Departed(Source.FEED)
        val fix = departure.originFix
        if (fix == null || !isFresh(fix, now)) return clock
        if (fix.metres <= RADIUS) {
            // Never departed while it stands there, whatever the clock says; Boarding only once the platform is posted.
            return if (departure.hasPostedPlatform) Phase.Boarding else Phase.Waiting
        }
        return if (now >= leaves) Phase.Departed(Source.MOVED) else Phase.Waiting
    }

    /** The train feed placed the train recently enough to go by: with a sighting nothing is guessed from the clock. */
    fun hasSighting(departure: Departure, now: Instant): Boolean = departure.originFix?.let { isFresh(it, now) } ?: false

    private fun isFresh(fix: OriginFix, now: Instant): Boolean = now.secondsSince(fix.reportedAt) <= FIX_MAX_AGE_SECONDS
}

val Departure.hasPostedPlatform: Boolean get() = trip.platform is Platform.Published

/** The train stands at the rider's station with its platform posted ([BoardingRule]). */
fun Departure.isBoarding(now: Instant): Boolean = BoardingRule.phase(this, now) == BoardingRule.Phase.Boarding

/** The train has left the rider's station ([BoardingRule]): it moved off, the feed says so, or its time came. */
fun Departure.hasLeft(now: Instant): Boolean = BoardingRule.phase(this, now).isDeparted
