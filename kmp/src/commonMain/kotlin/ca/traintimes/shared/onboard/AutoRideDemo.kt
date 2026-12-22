package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.LiveTripUpdate
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.realtime.TrainPosition
import ca.traintimes.shared.realtime.TrainPositionProviding
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.resolve
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The demo ride's train before it leaves (the iPhone's `DemoDeparture`, TT-177, D69): the 5:13 PM Lakeshore West train
 * from Union to Clarkson, Platform 7 posted at 5:03 and 3 min late from 5:04, so it leaves at 5:16 PM, on a clock of its
 * own ten times as fast. Android plays it for Settings › Testing › Automatic ride only (TT-316, D177), from 5:14 PM, once
 * per Play: it has no Depart demo to watch while it waits, so the train leaves 12 s after Play.
 */
object DemoDeparture {
    /** Seconds into the service day, as GTFS counts them. */
    const val START_SECONDS = 17 * 3600 + 14 * 60
    const val PLATFORM_SECONDS = 17 * 3600 + 3 * 60
    const val DELAY_SECONDS = 17 * 3600 + 4 * 60
    const val DEPARTURE_SECONDS = 17 * 3600 + 13 * 60
    const val ARRIVAL_SECONDS = 17 * 3600 + 43 * 60
    const val DELAY_MINUTES = 3
    const val PLATFORM = "7"

    /** The demo clock runs this many times as fast as the real one. */
    const val SPEED = 10.0

    /** One play on [day], read against [clock]. */
    class Session(val day: ServiceDay, val clock: AppClock) {
        val key: TripKey get() = TripKey(day, DemoRide.TRIP_ID)
        val route: Route get() = DemoRide.route
        val now: Instant get() = clock.now()

        /** The demo train at [now]: its platform once posted. */
        fun trip(now: Instant): Trip = Trip(
            key = key,
            scheduledDeparture = day.gtfsTime(DEPARTURE_SECONDS),
            scheduledArrival = day.gtfsTime(ARRIVAL_SECONDS),
            platform = if (now >= day.gtfsTime(PLATFORM_SECONDS)) Platform.Published(PLATFORM) else Platform.Pending,
            tags = emptyList(),
        )

        /** Fresh live data from a feed that posts platforms: on time, then 3 min late. */
        fun live(now: Instant): LiveSnapshot {
            val delay = delay(now)
            val update = LiveTripUpdate(
                expectedDeparture = day.gtfsTime(DEPARTURE_SECONDS).plusSeconds(delay),
                expectedArrival = day.gtfsTime(ARRIVAL_SECONDS).plusSeconds(delay),
                delayMinutes = (delay / 60).toInt(),
                reportedAt = now,
            )
            return LiveSnapshot(updatedAt = now, hasPlatformSource = true, updates = mapOf(DemoRide.TRIP_ID to update))
        }

        /** The demo train resolved at [now], as the timeline would resolve it. */
        fun departure(now: Instant): Departure? {
            val live = live(now)
            return Departure.resolve(listOf(trip(now)), live, Freshness.of(live, now), isToday = true).firstOrNull()
        }

        private fun delay(now: Instant): Double = if (now >= day.gtfsTime(DELAY_SECONDS)) DELAY_MINUTES * 60.0 else 0.0
    }

    /** One play from [realStart] on [real]: today, from 5:14 PM, ten times as fast. */
    fun session(realStart: Instant, real: AppClock): Session {
        val day = ServiceDay.calendarDayContaining(realStart)
        return Session(day, DemoRideClock(day.gtfsTime(START_SECONDS), realStart, SPEED, real))
    }
}

/** Settings › Testing › Automatic ride (TT-242, D120; TT-316 on Android): what the demo phone does when the train leaves. */
enum class DemoAutoRide(val key: String) {
    OFF("off"),
    /** The phone leaves Union with the train: the ride starts by itself. */
    BOARDS("boards"),
    /** The phone stays at Union: no ride starts. */
    STAYS("stays"),
    /** No train positions: no ride starts, and after 3 min it cannot tell. */
    NO_FEED("noFeed"),
    ;

    companion object {
        /** Stored under the iPhone's name. */
        const val SETTING = "settings.demoAutoRide"

        fun of(key: String?): DemoAutoRide = entries.firstOrNull { it.key == key } ?: OFF
    }
}

/**
 * The automatic ride's demo (the iPhone's `AutoRideDemo`, TT-242, D120): the demo train as the watch sees it, its phone and
 * GO's positions of it. The app's watch looks every 15 s and the phone gives a fix each second or two; on the demo's 10x
 * clock the watch looks every 1.5 s and the phone every 200 ms.
 */
object AutoRideDemo {
    const val LOOK_INTERVAL_MS = 1_500L
    const val FIX_INTERVAL_MS = 200L

    /** The demo ride's stops and track, 3 min late, as the demo departure runs from 5:04 PM (it leaves Union at 5:16). */
    fun plan(day: ServiceDay): RidePlan = DemoRide.plan(day).shifted(DemoDeparture.DELAY_MINUTES * 60.0)
}

/** The demo train where GO's train feed would place it: on its timetable, by the demo clock (the iPhone's `DemoTrainPositions`). */
class DemoTrainPositions(private val plan: RidePlan, private val clock: AppClock) : TrainPositionProviding {
    override suspend fun position(of: TripKey): TrainPosition? {
        if (of.tripId != DemoRide.TRIP_ID) return null
        val track = plan.track ?: return null
        val now = clock.now()
        return TrainPosition(track.shape.pointAt(plan.scheduledAlong(now)), reportedAt = now)
    }
}

/** No train positions: the demo's No feed. */
object NoTrainPositions : TrainPositionProviding {
    override suspend fun position(of: TripKey): TrainPosition? = null
}

/**
 * The demo phone (the iPhone's `DemoAutoRideLocation`). Boards and No feed: no fix while the train stands under Union's
 * shed (the first [AutoRideRule.LEAVE_ALONG] metres), then a fix on the track where the train is by the demo's clock, as a
 * phone on board would see it; Stays: a stationary fix at Union's platform. Allowed with Precise Location from the start,
 * so it never asks. [intervalMs] null runs no timer: tests send each fix with [tick].
 */
class DemoAutoRideLocation(
    session: DemoDeparture.Session,
    private val mode: DemoAutoRide,
    private val scope: CoroutineScope?,
    private val intervalMs: Long? = AutoRideDemo.FIX_INTERVAL_MS,
) : LocationProviding {
    private val plan = AutoRideDemo.plan(session.day)
    private val clock = session.clock
    private var updates: Job? = null
    private var onFix: ((LocationFix) -> Unit)? = null

    override val isAuthorized: Boolean get() = true
    override val canAsk: Boolean get() = false
    override val isPrecise: Boolean get() = true

    /** Its watch is listening (tests). */
    val isUpdating: Boolean get() = onFix != null

    override suspend fun requestWhenInUse(): Boolean = true

    override fun startUpdates(onFix: (LocationFix) -> Unit) {
        stopUpdates()
        this.onFix = onFix
        tick()
        val interval = intervalMs ?: return
        updates = scope?.launch {
            while (isActive) {
                delay(interval)
                tick()
            }
        }
    }

    override fun stopUpdates() {
        updates?.cancel()
        updates = null
        onFix = null
    }

    /** Sends the fix at the demo clock's moment, if there is one. */
    fun tick() {
        fix()?.let { onFix?.invoke(it) }
    }

    /** The fix at the demo clock's moment; null while a phone on board is still under the shed. */
    fun fix(): LocationFix? {
        val track = plan.track ?: return null
        val origin = track.stopDistances.first()
        return when (mode) {
            DemoAutoRide.STAYS -> LocationFix(track.shape.pointAt(origin), horizontalAccuracy = 8.0, isStationary = true)
            DemoAutoRide.BOARDS, DemoAutoRide.NO_FEED -> {
                val along = plan.scheduledAlong(clock.now())
                if (along - origin < AutoRideRule.LEAVE_ALONG) null else LocationFix(track.shape.pointAt(along), horizontalAccuracy = 8.0)
            }
            DemoAutoRide.OFF -> null
        }
    }
}

/** The demo ride that a start hands over to: on the demo departure's day, from its moment, at the demo ride's 6x. */
fun DemoRide.handOffClock(session: DemoDeparture.Session, realStart: Instant, real: AppClock): DemoRideClock =
    DemoRideClock(session.now, realStart, SPEED, real)
