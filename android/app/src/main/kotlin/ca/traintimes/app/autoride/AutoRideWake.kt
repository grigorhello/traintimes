package ca.traintimes.app.autoride

import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.livecard.LiveDeparture
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.schedule.ScheduleRepository
import kotlin.math.abs
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** One of today's alerted trains as the app-closed tier sees it: the watch's candidate and the trip's plan with its track. */
data class AutoRideTrain(val candidate: AutoRideWatch.Candidate, val plan: RidePlan)

/** An alerted train's station, watched for the phone coming near it until [until] (the end of the train's window). */
data class WakeStation(val id: String, val place: GeoPoint, val until: Instant)

/**
 * Where "Also when the app is closed" gets its wakes on Android (TT-318, D179; the iPhone's `WakeLocationProviding`):
 * location allowed all the time, a geofence round each alerted train's station while its window is open, an alarm for the
 * next window, and the location foreground service that keeps the app up while a wake is looked at. `AndroidWakes` in the
 * app, a fake in tests.
 */
interface WakeLocating {
    /** Location is allowed all the time ("Allow all the time"). Reading it never asks. */
    val allowsBackground: Boolean

    /** Location is allowed while the app is in use. Reading it never asks. */
    val allowsWhenInUse: Boolean

    /** Android still shows its dialog for location while in use: never asked, or refused once. */
    val canAskWhenInUse: Boolean

    /**
     * Android can still ask for location all the time (its dialog on Android 10, the app's location page in Android's
     * Settings from Android 11): never asked, or refused once. After that only Android's Settings allows it.
     */
    val canAskBackground: Boolean

    suspend fun requestWhenInUse(): Boolean

    /** Asks Android for location all the time; true when it is allowed after. Only after the app's own explanation. */
    suspend fun requestBackground(): Boolean

    /** Geofences round these stations, each until its train's window ends; an empty list removes them all. */
    fun watchStations(stations: List<WakeStation>)

    /** Wakes the app at [at] to look again (an alarm, kept across a restart of the phone by the app); null cancels it. */
    fun wakeAt(at: Instant?)

    /** Keeps the app up while a wake is looked at: the location service with Ride starts by itself's notification. */
    fun hold()

    /** Lets the hold go, unless a watch or a ride has the location by now. */
    fun release()

    /**
     * These stations' geofences are registered again at the next look, though nothing changed: a geofence tells only when
     * the phone comes in, so one whose wake could not arm (the app on screen, a watch on another train) would stay quiet
     * while the phone stays inside.
     */
    fun forget(stationIds: Set<String>)
}

/**
 * "Also when the app is closed" (TT-243, D120; TT-318 on Android, D179): with the switch on and location allowed all the
 * time, the automatic ride's watch is armed with the app closed, when the phone comes within 1 km of an alerted train's
 * station while the train's window is open (a geofence Android watches, from L − 30 to L + 2 min, Android's stand-in for
 * the iPhone's significant-change wakes near the track), or when the server's card for an alerted train arrives with the
 * app in the background. A wake after an alerted train's window, with no watch for it, arms nothing and counts
 * `not_armed`. Today's alerted trains come from the stored rules and the timetable. One per app
 * (`TrainTimesApplication.autoRideWake`), null in builds without background location (D179).
 */
class AutoRideWake(
    private val location: WakeLocating,
    private val watch: AutoRideWatch,
    private val store: AutoRideStore,
    private val clock: AppClock,
    /** Today's alerted trains near a moment, with their plans. */
    private val trains: suspend (Instant) -> List<AutoRideTrain>,
    /** When the next alerted train's window opens after a moment, today or tomorrow; null when none is due. */
    private val nextWindow: suspend (Instant) -> Instant? = { null },
    /** Before a wake arms in a process Android started for it: the ride's and the watch's restore. */
    private val prepare: suspend () -> Unit = {},
    /** The app is on screen: its own arming runs there. */
    private val inFront: () -> Boolean = { false },
) {
    /** What a wake or a card led to (the iPhone's `AutoRideWake.Outcome`). */
    enum class Outcome {
        /** The watch armed. */
        ARMED,

        /** The switch is off, location is not allowed all the time, or Ride starts by itself is off. */
        OFF,

        /** The app is on screen, or a watch or a ride runs already. */
        BUSY,

        /** No alerted train in its window there, or a gate kept the one there from arming (`not_armed`). */
        NOTHING,

        /** At an alerted train's station after its window: `not_armed`. */
        LATE,
    }

    /** "Also when the app is closed" reads on: the rider's own "on", location all the time and Ride starts by itself on. */
    val isOn: Boolean get() = store.closed && !store.isOff && location.allowsBackground

    /** Location is allowed all the time (Settings' switch reads on only with it). */
    val allowsBackground: Boolean get() = location.allowsBackground

    /** Android can still ask for location all the time; otherwise only its Settings allows it. */
    val canAskBackground: Boolean get() = location.canAskBackground

    /** One refresh at a time, so one that read the trains before the switch went off cannot register after it. */
    private val refreshing = Mutex()

    /**
     * At every app start, on Android's alarm, after a restart of the phone, when My trains or the switch change, when the
     * app leaves the screen and when a watch ends: while it reads on, geofences round the stations of the alerted trains
     * whose window is open now (not the one watched now), and an alarm for the next window, or a minute before an open
     * station's geofence ends, so a delay posted meanwhile moves it; otherwise neither.
     */
    suspend fun refresh() = refreshing.withLock {
        if (!isOn) return@withLock clear()
        val now = clock.now()
        // Should Android end the process during the reads, this alarm tries again.
        location.wakeAt(now.plusSeconds(RETRY_SECONDS))
        val near = trains(now)
        val nextOpens = nextWindow(now)
        if (!isOn) return@withLock clear()
        val watched = watch.watching.value?.ride
        val open = near.filter {
            watch.isInWindow(it.candidate, now) && !store.wasWatched(it.candidate.ride) && it.candidate.ride != watched
        }
        val stations = open.mapNotNull { train ->
            val place = origin(train.plan) ?: return@mapNotNull null
            WakeStation(train.candidate.route.from.id, place, train.candidate.departure.plusSeconds(AutoRideWatch.ARM_TAIL_SECONDS))
        }.groupBy { it.id }.map { (_, stations) -> stations.maxBy { it.until } }
        location.watchStations(stations)
        val opens = near.map { it.candidate.departure.plusSeconds(-AutoRideWatch.ARM_LEAD_SECONDS) } +
            stations.map { it.until.plusSeconds(-FOLLOW_LEAD_SECONDS) }
        val next = opens.filter { it > now }.minOrNull() ?: nextOpens?.takeIf { it > now } ?: tomorrow(now)
        location.wakeAt(next)
    }

    private fun clear() {
        location.watchStations(emptyList())
        location.wakeAt(null)
    }

    /** The rider's "on", at once, before any ask: with location allowed all the time it reads on now. True when it does. */
    suspend fun switchOn(): Boolean {
        store.closed = true
        refresh()
        return isOn
    }

    /**
     * The rider's Continue on the app's explanation: location while in use first where Android never asked, then location
     * all the time where Android still asks. True when it reads on after.
     */
    suspend fun turnOn(): Boolean {
        store.closed = true
        if (!location.allowsBackground) {
            if (!location.allowsWhenInUse) {
                if (!location.canAskWhenInUse || !location.requestWhenInUse()) return false
            }
            if (!location.canAskBackground || !location.requestBackground()) return false
        }
        refresh()
        return isOn
    }

    /** Off: no geofences and no alarm. A watch already armed with the app closed stops at its next look. */
    suspend fun turnOff() {
        store.closed = false
        refresh()
    }

    /** The phone came within reach of these stations (Android's geofences). */
    suspend fun wake(stationIds: Set<String>): Outcome {
        if (!isOn) {
            refresh()
            return Outcome.OFF
        }
        if (inFront() || !watch.mayArm) return busy(stationIds)
        location.hold()
        try {
            prepare()
            val now = clock.now()
            val near = trains(now).filter { it.candidate.route.from.id in stationIds }
            if (!isOn) return Outcome.OFF
            if (inFront() || !watch.mayArm) return busy(stationIds)
            near.firstOrNull { watch.isInWindow(it.candidate, now) && !store.wasWatched(it.candidate.ride) }?.let { open ->
                return if (watch.armClosed(open.candidate, open.plan, AutoRideCheck.Armed.WAKE)) Outcome.ARMED else Outcome.NOTHING
            }
            val late = near.filter { isLate(it.candidate, now) }
            late.forEach { watch.missed(it.candidate.ride, AutoRideCheck.Armed.WAKE) }
            return if (late.isEmpty()) Outcome.NOTHING else Outcome.LATE
        } finally {
            location.release()
            refresh()
        }
    }

    /** The app's own arming runs, or a watch has another train: the stations are told again once the app or the watch goes. */
    private fun busy(stationIds: Set<String>): Outcome {
        location.forget(stationIds)
        return Outcome.BUSY
    }

    /** The server's card for [ride] arrived with the app in the background: it comes at L − 30, so the watch may run 40 min. */
    suspend fun cardArrived(ride: Ride): Outcome {
        if (!isOn) return Outcome.OFF
        if (inFront() || !watch.mayArm) return Outcome.BUSY
        location.hold()
        try {
            prepare()
            val now = clock.now()
            val train = trains(now).firstOrNull { it.candidate.ride == ride } ?: return Outcome.NOTHING
            if (!isOn || inFront() || !watch.mayArm) return Outcome.BUSY
            if (!watch.isInWindow(train.candidate, now)) return Outcome.NOTHING
            return if (watch.armClosed(train.candidate, train.plan, AutoRideCheck.Armed.CARD)) Outcome.ARMED else Outcome.NOTHING
        } finally {
            location.release()
        }
    }

    companion object {
        /** A geofence's reach round a station (the iPhone's `originReach`). */
        const val STATION_REACH_METRES = 1000f

        /** Trains leaving this close to a moment are today's alerted trains near it. */
        private const val NEAR_SECONDS = 90 * 60.0

        /** A refresh that did not finish is tried again this much later. */
        private const val RETRY_SECONDS = 15 * 60.0

        /** A look this long before an open station's geofence ends, so a delay posted meanwhile registers it again. */
        private const val FOLLOW_LEAD_SECONDS = 60.0

        /** A live read for a train's L waits this long, then the timetable's time stands (the look keeps to Android's time). */
        private const val LIVE_WAIT_MS = 5_000L

        /** The train's origin: its first stop's place, else where its track starts (the iPhone's `isNear`; the feed's plans carry no places). */
        fun origin(plan: RidePlan): GeoPoint? =
            plan.stops.firstOrNull()?.station?.place
                ?: plan.track?.let { track -> track.stopDistances.firstOrNull()?.let(track.shape::pointAt) }

        /** The train's window is over and its question has not ended: a wake now came too late for it. */
        fun isLate(candidate: AutoRideWatch.Candidate, now: Instant): Boolean {
            val endsAt = minOf(candidate.departure.plusSeconds(LiveDeparture.ASK_FOR_SECONDS), maxOf(candidate.arrival, candidate.departure))
            return now > candidate.departure.plusSeconds(AutoRideWatch.ARM_TAIL_SECONDS) && now < endsAt
        }

        /** With no alerted train today or tomorrow, it looks again at the start of the next service day. */
        private fun tomorrow(now: Instant): Instant = ServiceDay.containing(now).adding(1).date(hour = 3, minute = 5)

        /**
         * Today's alerted trains near [now] (the iPhone's `alertedTrains`): for each switched-on alert, the trips it covers on
         * today's service day between its stations, leaving within 90 min either side of [now], with L from fresh live
         * status when there is one, else the timetable, and the trip's plan; a trip with no plan is left out.
         */
        suspend fun alertedTrains(
            rules: List<AlertRule>,
            repository: ScheduleRepository,
            departures: AutoRideDepartureReading,
            plans: suspend (Ride) -> RidePlan?,
            now: Instant,
        ): List<AutoRideTrain> {
            val day = ServiceDay.containing(now)
            val trains = mutableListOf<AutoRideTrain>()
            for (rule in rules) {
                if (rule.paused) continue
                val route = rule.route
                val trips = runCatching { repository.trips(route, day) }.getOrNull() ?: continue
                for (trip in trips) {
                    if (!rule.covers(trip, route) || abs(trip.scheduledDeparture.epochSeconds - now.epochSeconds) > NEAR_SECONDS) continue
                    val ride = Ride(trip.key, route.from.id, route.to.id)
                    if (trains.any { it.candidate.ride == ride }) continue
                    val plan = plans(ride) ?: continue
                    val candidate = withTimeoutOrNull(LIVE_WAIT_MS) { departures.departure(trip, ride, now) }
                        ?.let { AutoRideWatch.Candidate.of(route, it) }
                        ?: AutoRideWatch.Candidate(route, trip, trip.scheduledDeparture, trip.scheduledArrival)
                    trains += AutoRideTrain(candidate, plan)
                }
            }
            return trains
        }

        /** When the next switched-on alert's train opens its window after [now], on today's or tomorrow's service day. */
        suspend fun nextWindow(rules: List<AlertRule>, repository: ScheduleRepository, now: Instant): Instant? {
            val today = ServiceDay.containing(now)
            var next: Instant? = null
            for (day in listOf(today, today.adding(1))) {
                for (rule in rules) {
                    if (rule.paused) continue
                    val route = rule.route
                    val trips = runCatching { repository.trips(route, day) }.getOrNull() ?: continue
                    for (trip in trips) {
                        if (!rule.covers(trip, route)) continue
                        val opens = trip.scheduledDeparture.plusSeconds(-AutoRideWatch.ARM_LEAD_SECONDS)
                        if (opens > now && (next == null || opens < next)) next = opens
                    }
                }
                if (next != null) return next
            }
            return next
        }
    }
}
