package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.LiveTripUpdate
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.TripStop
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Settings › Testing › Demo trains (the iPhone's `DemoTrains`, D49, TT-162), for test builds: made-up live status on
 * the real timetable, so delays, cancellations, offline and a platform still to come can be checked without waiting for
 * them. Settings › Testing sets it (TT-307); Schedule reads it on every load (TT-304).
 */
enum class DemoTrains(val key: String) {
    OFF("off"),

    /** The next train 9 min late, the one after it cancelled, the rest on time, plus a line notice. */
    DELAYS("delays"),

    /** The saved timetable as if there were no connection, last updated 20 min ago. */
    OFFLINE("offline"),

    /** The next train leaves in 8 min and its platform is not posted yet, on a feed that posts platforms (TT-162, D55). */
    AWAITING_PLATFORM("awaitingPlatform");

    companion object {
        /** The stored setting's name, as on the iPhone. */
        const val SETTING = "settings.demoTrains"

        fun of(key: String?): DemoTrains = entries.firstOrNull { it.key == key } ?: OFF
    }
}

/**
 * Settings › Testing › Mock time (the iPhone's `MockTimeSetting`, TT-158, D51): the app pretends it is [start] and runs
 * on from there by the real time since [setAt].
 */
data class MockTimeSetting(val start: Instant, val setAt: Instant) {
    fun now(real: Instant): Instant = start + maxOf(real - setAt, kotlin.time.Duration.ZERO)

    companion object {
        /** The stored setting's names, seconds since 1970, as on the iPhone. */
        const val START = "settings.mockTime"
        const val SET_AT = "settings.mockTimeSetAt"
    }
}

/** The clock with Mock time applied: [base] while it is off, read on each call so a change applies at once. */
class MockTimeClock(
    private val base: AppClock,
    private val setting: () -> MockTimeSetting?,
    private val real: AppClock = base,
) : AppClock {
    override fun now(): Instant = setting()?.now(real.now()) ?: base.now()
}

/**
 * Demo trains around the real repository (the iPhone's `DemoScheduleRepository`): it changes live status and line
 * notices only, and with the setting off everything passes through. [mode], [isMockTime] and [mockLive] are read on
 * each call. With Mock time on, the real live status belongs to the real clock, so there is none. Live data
 * ([MockLive], TT-307) is a made-up feed used while Demo trains is off; Delays, Offline and Platform win over it.
 */
class DemoScheduleRepository(
    private val base: ScheduleRepository,
    private val clock: AppClock,
    private val mode: () -> DemoTrains,
    private val isMockTime: () -> Boolean = { false },
    private val mockLive: () -> MockLive = { MockLive.OFF },
) : ScheduleRepository {
    /** The made-up feed that applies now, or null for the real one. */
    private val activeMockLive: MockLive?
        get() = if (mode() == DemoTrains.OFF) mockLive().takeIf { it != MockLive.OFF } else null

    override suspend fun trips(route: Route, day: ServiceDay): List<Trip> {
        val trips = base.trips(route, day)
        // Live data › Mixed and Board post a platform on every train; Board's next train needs one to read Boarding.
        val feed = activeMockLive
        if (feed == MockLive.MIXED || feed == MockLive.BOARDING) return MockLiveFeed.withPlatforms(trips)
        return if (mode() == DemoTrains.AWAITING_PLATFORM) awaitingPlatform(trips, day) else trips
    }

    /** No train has a platform, and today's next one still to leave moves to 8 min from now when it is later than that. */
    private fun awaitingPlatform(trips: List<Trip>, day: ServiceDay): List<Trip> {
        val now = clock.now()
        val pending = trips.map { it.copy(platform = Platform.Pending) }
        val leaving = now + AWAITING_PLATFORM_MINUTES.minutes
        val next = pending.withIndex().filter { it.value.scheduledDeparture >= now }.minByOrNull { it.value.scheduledDeparture }
        if (day != ServiceDay.calendarDayContaining(now) || next == null || next.value.scheduledDeparture <= leaving) return pending
        val shift = leaving - next.value.scheduledDeparture
        return pending.toMutableList().apply {
            this[next.index] = next.value.copy(scheduledDeparture = leaving, scheduledArrival = next.value.scheduledArrival + shift)
        }
    }

    override suspend fun liveStatus(route: Route, day: ServiceDay): LiveSnapshot {
        val now = clock.now()
        activeMockLive?.let { return MockLiveFeed.snapshot(it, base.trips(route, day), now) }
        return when (mode()) {
            DemoTrains.OFF -> if (isMockTime()) LiveSnapshot.EMPTY else base.liveStatus(route, day)
            DemoTrains.OFFLINE -> LiveSnapshot(updatedAt = now - OFFLINE_LAST_UPDATED_MINUTES.minutes, isOffline = true)
            DemoTrains.AWAITING_PLATFORM -> LiveSnapshot(
                updatedAt = now,
                hasPlatformSource = true,
                updates = trips(route, day).associate { it.key.tripId to LiveTripUpdate(reportedAt = now) },
            )
            DemoTrains.DELAYS -> {
                val trips = base.trips(route, day).sortedBy { it.scheduledDeparture }
                val delay = DELAY_MINUTES.minutes
                // A late train has not left until its late time, so it stays the late one until then.
                val upcoming = trips.filter { it.scheduledDeparture + delay >= now }
                val updates = trips.associate { it.key.tripId to LiveTripUpdate(expectedDeparture = it.scheduledDeparture, reportedAt = now) }
                    .toMutableMap()
                upcoming.getOrNull(0)?.let {
                    updates[it.key.tripId] = LiveTripUpdate(
                        expectedDeparture = it.scheduledDeparture + delay,
                        expectedArrival = it.scheduledArrival + delay,
                        delayMinutes = DELAY_MINUTES,
                        reportedAt = now,
                    )
                }
                upcoming.getOrNull(1)?.let { updates[it.key.tripId] = LiveTripUpdate(isCancelled = true, reportedAt = now) }
                LiveSnapshot(updatedAt = now, updates = updates)
            }
        }
    }

    override suspend fun lineNotices(line: Line): List<LineNotice> {
        if (mode() != DemoTrains.DELAYS && activeMockLive != MockLive.MIXED) return base.lineNotices(line)
        val now = clock.now()
        // A new id each hour, so a dismissed demo notice comes back for the next test.
        val hour = now.epochSeconds / 3600
        return listOf(LineNotice(id = "demo-${line.id}-$hour", lineName = line.name, text = DEMO_NOTICE, reportedAt = now))
    }

    override suspend fun stops(trip: TripKey, route: Route): List<TripStop> {
        val stops = base.stops(trip, route)
        if (activeMockLive == null) return stops
        return MockLiveFeed.stops(stops, trip, liveStatus(route, trip.serviceDay))
    }

    override suspend fun lastServiceDay(): ServiceDay? = base.lastServiceDay()

    companion object {
        const val DELAY_MINUTES = 9
        const val AWAITING_PLATFORM_MINUTES = 8
        const val OFFLINE_LAST_UPDATED_MINUTES = 20
        const val DEMO_NOTICE = "Delays of up to 15 min near Port Credit"
    }
}
