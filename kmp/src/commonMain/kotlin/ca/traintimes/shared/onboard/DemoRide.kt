package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Settings › Testing's demo ride (the iPhone's `DemoRide`, TT-172, D63): the 5:13 PM Lakeshore West train from Union to
 * Clarkson, so the ride's moments (riding, at a station, your stop next, arriving, at your stop) can be checked with no
 * train. It plays from 5:32 PM, six times as fast, on a ride engine of its own with a clock of its own and a location that
 * keeps to the timetable; it keeps nothing on the phone and leaves the app's engine alone. Arrives late (TT-289, D155)
 * runs it 18 min 45 s behind its timetable, so it reaches Clarkson 18 min late by the ride's own measure.
 */
object DemoRide {
    const val TRIP_ID = "DEMO-LW-1713"
    val line = Line(id = "LW", name = "Lakeshore West", colorHex = null)

    /** The demo clock starts here, seconds into the service day as GTFS counts them (5:32 PM). */
    const val START_SECONDS = 17 * 3600 + 32 * 60

    /** The demo clock runs this many times as fast as the real one: the 11 minutes take under 2. */
    const val SPEED = 6.0

    /** How long the train stands at each station between the two ends. */
    const val DWELL_SECONDS = 40.0

    /** Settings › Testing › Arrives late, stored as on the iPhone ("on"). */
    const val LATE_SETTING = "settings.demoLate"

    /** Arrives late: the train runs this far behind its timetable. */
    const val LATE_BY_SECONDS = 18 * 60 + 45.0

    /** Settings › Testing › Wrong train (TT-250, D127; TT-317), stored as on the iPhone ("on"). */
    const val WRONG_TRAIN_SETTING = "settings.demoWrongTrain"

    /** With Wrong train on the ride starts here: Union, as the train leaves (5:13 PM). */
    const val WRONG_TRAIN_START_SECONDS = 17 * 3600 + 13 * 60

    /** How long into the ride, in real time, the warning comes. */
    const val WRONG_TRAIN_DELAY_MS = 10_000L

    /** The train the demo rider is really in calls next at Oakville at 5:35 PM; the warning runs out at 5:37 PM. */
    val wrongTrainNextStop = Station("OA", "Oakville GO")
    const val WRONG_TRAIN_NEXT_SECONDS = 17 * 3600 + 35 * 60
    const val WRONG_TRAIN_EXPIRY_SECONDS = 17 * 3600 + 37 * 60

    /** The demo's warning for its ride: skips its stop, on the feed's word, from "I'm on board". */
    fun wrongTrainWarning(ride: Ride): WrongTrainWarning {
        val day = ride.tripKey.serviceDay
        return WrongTrainWarning(
            ride = ride,
            reason = WrongTrainReason.SKIPS_STOP,
            evidence = WrongTrainEvidence.FEED,
            source = WrongTrainSource.ON_BOARD,
            stopName = RideDetails.shortName(route.to.name),
            originId = ride.originId,
            nextStopId = wrongTrainNextStop.id,
            nextStopName = RideDetails.shortName(wrongTrainNextStop.name),
            nextStopTime = day.gtfsTime(WRONG_TRAIN_NEXT_SECONDS),
            expires = day.gtfsTime(WRONG_TRAIN_EXPIRY_SECONDS),
            secondsAfter = 0,
            isDemo = true,
        )
    }

    private class Call(val station: Station, val minute: Int)

    private val calls = listOf(
        Call(Station("UN", "Union Station GO", place = GeoPoint(43.645195, -79.380600)), 13),
        Call(Station("EX", "Exhibition GO", place = GeoPoint(43.635549, -79.418927)), 19),
        Call(Station("MI", "Mimico GO", place = GeoPoint(43.616411, -79.497762)), 25),
        Call(Station("LO", "Long Branch GO", place = GeoPoint(43.591317, -79.546149)), 30),
        Call(Station("PO", "Port Credit GO", place = GeoPoint(43.555999, -79.586881)), 36),
        Call(Station("CL", "Clarkson GO", place = GeoPoint(43.513127, -79.633206)), 43),
    )

    /** A bend between each pair of stations, so the track is not a straight line. */
    private val bends = listOf(
        GeoPoint(43.641500, -79.399000),
        GeoPoint(43.627500, -79.458000),
        GeoPoint(43.604500, -79.522500),
        GeoPoint(43.574000, -79.567000),
        GeoPoint(43.535000, -79.611000),
    )

    /** Union to Clarkson on Lakeshore West: the sheet's header and the ride's two ends. */
    val route: Route get() = Route(calls.first().station, calls.last().station, line)

    fun ride(day: ServiceDay): Ride = Ride(TripKey(day, TRIP_ID), route.from.id, route.to.id)

    /** The six stops with their times on [day], and the track through them. */
    fun plan(day: ServiceDay): RidePlan {
        val last = calls.lastIndex
        val stops = calls.mapIndexed { index, call ->
            val arrival = day.gtfsTime(17 * 3600 + call.minute * 60)
            val stands = if (index == 0 || index == last) 0.0 else DWELL_SECONDS
            RidePlan.Stop(call.station, arrival, arrival.plusSeconds(stands))
        }
        val shape = shape
        return RidePlan(stops, RidePlan.Track(shape, shape.distancesOf(calls.map { it.station.place!! })))
    }

    /** The demo track: through the six stations, with a bend between each pair. */
    private val shape: TrackShape
        get() {
            val points = mutableListOf<GeoPoint>()
            calls.forEachIndexed { index, call ->
                points += call.station.place!!
                if (index < bends.size) points += bends[index]
            }
            return TrackShape(points)
        }

    /**
     * The demo's engine on [day], read against [clock]. [fixIntervalMs] null sends one fix, at the start (tests);
     * [lateBySeconds]: the phone follows a train that far behind its timetable, which the ride measures as late.
     */
    fun engine(
        day: ServiceDay,
        clock: AppClock,
        scope: CoroutineScope?,
        tickIntervalMs: Long? = 1000,
        fixIntervalMs: Long? = 1000,
        lateBySeconds: Double = 0.0,
    ): RideEngine {
        val plan = plan(day)
        return RideEngine(
            data = DemoRideData(plan),
            location = DemoLocation(plan.shifted(lateBySeconds), clock, scope, fixIntervalMs),
            clock = clock,
            store = null,
            scope = scope,
            tickIntervalMs = tickIntervalMs,
        )
    }

    /**
     * The demo's clock from [realStart]: today's 5:32 PM (5:13 PM with [wrongTrain]), or that place on the track
     * [LATE_BY_SECONDS] later when [late], running [SPEED] times as fast.
     */
    fun clock(realStart: Instant, late: Boolean, real: AppClock, wrongTrain: Boolean = false): DemoRideClock {
        val day = ServiceDay.calendarDayContaining(realStart)
        val behind = if (late) LATE_BY_SECONDS else 0.0
        val start = if (wrongTrain) WRONG_TRAIN_START_SECONDS else START_SECONDS
        return DemoRideClock(day.gtfsTime(start).plusSeconds(behind), realStart, SPEED, real)
    }
}

/** The same stops and track, every time [seconds] later: where a train that far behind its timetable is. */
fun RidePlan.shifted(seconds: Double): RidePlan {
    if (seconds == 0.0) return this
    return copy(stops = stops.map { it.copy(arrival = it.arrival.plusSeconds(seconds), departure = it.departure.plusSeconds(seconds)) })
}

/** The demo ride's clock: [start] when the demo starts, running [speed] times as fast as [real] from [realStart]. */
class DemoRideClock(val start: Instant, private val realStart: Instant, private val speed: Double, private val real: AppClock) : AppClock {
    override fun now(): Instant = start.plusSeconds(maxOf(0.0, real.now().secondsSince(realStart)) * speed)

    /** How many seconds of the demo pass in one real second. */
    val rate: Double get() = speed
}

/** The schedule side of the demo ride: its one plan, on time. */
class DemoRideData(private val plan: RidePlan) : RideDataProviding {
    override suspend fun ridePlan(ride: Ride): RidePlan? = plan.takeIf { ride.tripId == DemoRide.TRIP_ID }

    override suspend fun rideStatus(ride: Ride): RideStatus = RideStatus.NONE
}

/**
 * The demo ride's location: a fix on the track where the demo train is by its clock, at once and then each [intervalMs].
 * Allowed from the start, so the demo never shows the system's dialog.
 */
class DemoLocation(
    private val plan: RidePlan,
    private val clock: AppClock,
    private val scope: CoroutineScope?,
    private val intervalMs: Long?,
) : LocationProviding {
    private var updates: Job? = null

    override val isAuthorized: Boolean get() = true
    override val canAsk: Boolean get() = false
    override val isPrecise: Boolean get() = true

    override suspend fun requestWhenInUse(): Boolean = true

    override fun startUpdates(onFix: (LocationFix) -> Unit) {
        stopUpdates()
        onFix(fix())
        val interval = intervalMs ?: return
        updates = scope?.launch {
            while (isActive) {
                delay(interval)
                onFix(fix())
            }
        }
    }

    override fun stopUpdates() {
        updates?.cancel()
        updates = null
    }

    private fun fix(): LocationFix {
        val point = plan.track?.shape?.pointAt(plan.scheduledAlong(clock.now())) ?: GeoPoint(0.0, 0.0)
        return LocationFix(point, horizontalAccuracy = 5.0)
    }
}
