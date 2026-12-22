package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.LiveTripUpdate
import ca.traintimes.shared.models.OriginFix
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.TripStop
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Settings › Testing › Live data (the iPhone's `MockLive`, TT-195, D75), for test builds: a made-up live feed on the
 * real timetable, through the same repository path as the real feed ([DemoScheduleRepository]), so Schedule and Trip
 * details read it like live data. [key] is what the setting stores, as on the iPhone.
 */
enum class MockLive(val key: String) {
    /** The real feed. */
    OFF("off"),

    /** Every train live and on time, data fresh. */
    ON_TIME("onTime"),

    /** One of every state on the next trains: late 4 min, cancelled, on time, late 22 min, skips your stop; platforms and a notice. */
    MIXED("mixed"),

    /** The next train's delay changes each minute (on time, 3, 6, 9 min, then over). */
    CHANGING("changing"),

    /** The next train late, reported 8 min ago: past the 3 min threshold, so cards fall back to Scheduled. */
    STALE("stale"),

    /** Boarding at the platform (TT-233, D114): the next train stands at its platform until 1 min past its time. */
    BOARDING("boarding");

    companion object {
        /** The stored setting's name, as on the iPhone. */
        const val SETTING = "settings.mockLive"

        fun of(key: String?): MockLive = entries.firstOrNull { it.key == key } ?: OFF
    }
}

/** The made-up feeds behind [MockLive], worked out from the timetable and the clock on each call (the iPhone's `MockLiveFeed`). */
object MockLiveFeed {
    /** Mixed: what the next trains get, in order; later trains run on time. */
    sealed interface Step {
        data class Late(val minutes: Int) : Step
        data object Cancelled : Step
        data object OnTime : Step
        data object SkipsStop : Step
    }

    val mixedSteps: List<Step> = listOf(Step.Late(4), Step.Cancelled, Step.OnTime, Step.Late(22), Step.SkipsStop)

    /** Changing: the next train's delay in minutes, one value per minute of the clock. */
    val changingDelays = listOf(0, 3, 6, 9)

    /** Stale: how long ago the data was reported, and the next train's delay in it. */
    const val STALE_AGE_MINUTES = 8
    const val STALE_DELAY_MINUTES = 5

    /** Board: the next train stands this far from the station (inside `BoardingRule.RADIUS`) until this long past its time. */
    const val BOARDING_METRES = 120.0
    const val BOARDING_HOLD_SECONDS = 60

    /** Board: a train that has moved off is placed this far away (outside the radius) for this long; then nothing is said. */
    const val MOVED_METRES = 900.0
    const val MOVED_FOR_MINUTES = 10

    /** The live snapshot for [mode] (never [MockLive.OFF]) on [trips] at [now]. */
    fun snapshot(mode: MockLive, trips: List<Trip>, now: Instant): LiveSnapshot {
        val sorted = trips.sortedBy { it.scheduledDeparture }
        val reportedAt = if (mode == MockLive.STALE) now - STALE_AGE_MINUTES.minutes else now
        val updates = sorted.associate { it.key.tripId to onTime(it, reportedAt) }.toMutableMap()
        val fixes = mutableMapOf<String, OriginFix>()

        when (mode) {
            MockLive.OFF, MockLive.ON_TIME -> Unit
            MockLive.MIXED -> {
                // A late train has not left until its late time, so the first one stays "next" until then.
                val upcoming = sorted.filter { it.scheduledDeparture + 4.minutes >= now }
                upcoming.zip(mixedSteps).forEach { (trip, step) ->
                    when (step) {
                        is Step.Late -> updates[trip.key.tripId] = late(trip, step.minutes, now)
                        Step.Cancelled -> updates[trip.key.tripId] = LiveTripUpdate(isCancelled = true, reportedAt = now)
                        Step.OnTime -> Unit
                        Step.SkipsStop -> updates[trip.key.tripId] = LiveTripUpdate(isStopSkipped = true, reportedAt = now)
                    }
                }
            }
            MockLive.CHANGING -> {
                val minutes = changingDelays[((now.epochSeconds / 60) % changingDelays.size).toInt()]
                sorted.firstOrNull { it.scheduledDeparture + minutes.minutes >= now }?.let {
                    updates[it.key.tripId] = late(it, minutes, now)
                }
            }
            MockLive.STALE -> sorted.firstOrNull { it.scheduledDeparture + STALE_DELAY_MINUTES.minutes >= now }?.let {
                updates[it.key.tripId] = late(it, STALE_DELAY_MINUTES, reportedAt)
            }
            MockLive.BOARDING -> {
                // A train's minute at the platform past its time is over: it has moved off, placed away for 10 min.
                for (trip in sorted) {
                    val movedAt = trip.scheduledDeparture + BOARDING_HOLD_SECONDS.seconds
                    if (movedAt <= now && now - movedAt <= MOVED_FOR_MINUTES.minutes) {
                        fixes[trip.key.tripId] = OriginFix(metres = MOVED_METRES, reportedAt = now)
                    }
                }
                // The next train is the first one still there: it stands at its platform, however far off its time is.
                sorted.firstOrNull { it.scheduledDeparture + BOARDING_HOLD_SECONDS.seconds > now }?.let {
                    fixes[it.key.tripId] = OriginFix(metres = BOARDING_METRES, reportedAt = now)
                }
            }
        }
        return LiveSnapshot(updatedAt = reportedAt, updates = updates, originFixes = fixes)
    }

    /** Mixed and Board post a platform on every train, from 3 to 6 in turn (a train boards only with its platform posted). */
    fun withPlatforms(trips: List<Trip>): List<Trip> =
        trips.sortedBy { it.scheduledDeparture }.mapIndexed { index, trip -> trip.copy(platform = Platform.Published("${3 + index % 4}")) }

    /** Trip details' stops with the update's delay on each, so the stop list reads like a live trip. */
    fun stops(stops: List<TripStop>, trip: TripKey, live: LiveSnapshot): List<TripStop> {
        val update = live.updates[trip.tripId] ?: return stops
        if (update.isCancelled || update.isStopSkipped) return stops
        val delay = (update.delayMinutes ?: 0).minutes
        return stops.map { it.copy(expected = it.scheduled + delay) }
    }

    private fun onTime(trip: Trip, reportedAt: Instant) =
        LiveTripUpdate(expectedDeparture = trip.scheduledDeparture, expectedArrival = trip.scheduledArrival, reportedAt = reportedAt)

    private fun late(trip: Trip, minutes: Int, reportedAt: Instant) = LiveTripUpdate(
        expectedDeparture = trip.scheduledDeparture + minutes.minutes,
        expectedArrival = trip.scheduledArrival + minutes.minutes,
        delayMinutes = minutes,
        reportedAt = reportedAt,
    )
}
