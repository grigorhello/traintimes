package ca.traintimes.app.support

import ca.traintimes.app.autoride.AutoRideWatch
import ca.traintimes.app.wrongtrain.WrongTrainCheck
import ca.traintimes.app.wrongtrain.WrongTrainRaising
import ca.traintimes.app.wrongtrain.WrongTrainStore
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.onboard.LiveStopsAhead
import ca.traintimes.shared.onboard.LocationFix
import ca.traintimes.shared.onboard.LocationProviding
import ca.traintimes.shared.onboard.ReadPosition
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.onboard.TimetableTrip
import ca.traintimes.shared.onboard.TrainPositionHistory
import ca.traintimes.shared.onboard.WrongTrainCandidate
import ca.traintimes.shared.onboard.WrongTrainTimetable
import ca.traintimes.shared.onboard.WrongTrainWarning
import ca.traintimes.shared.realtime.TrainPosition
import kotlin.math.PI
import kotlin.math.cos
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

/**
 * The wrong train check's world (TT-317; the iPhone's `CheckRig` on `WrongWorld`): straight tracks along one latitude,
 * distances in metres east of the rider's station O. T runs east through O and the rider rides O to D, 8 km east; the
 * westbound leaves O 5 min before T, back towards W1. Fri Nov 27, L at 5:30 PM.
 */
object CheckWorld {
    val day = ServiceDay(2026, 11, 27)
    private const val LATITUDE = 43.60
    private const val LONGITUDE = -79.60
    private const val METRES_PER_DEGREE = 111_195.08

    fun at(x: Double, north: Double = 0.0): GeoPoint = GeoPoint(
        LATITUDE + north / METRES_PER_DEGREE,
        LONGITUDE + x / (METRES_PER_DEGREE * cos(LATITUDE * PI / 180)),
    )

    val east = TrackShape(listOf(at(-16_000.0), at(16_000.0)))
    val west = TrackShape(listOf(at(16_000.0), at(-16_000.0)))

    val departure: Instant = day.gtfsTime(17 * 3600 + 30 * 60)

    private fun station(id: String, x: Double) = Station(id = id, name = "$id GO", place = at(x))

    val line = listOf(station("W2", -8_000.0), station("W1", -4_000.0), station("O", 0.0), station("E1", 4_000.0), station("D", 8_000.0))

    fun plan(): RidePlan {
        val places = listOf(at(0.0), at(4_000.0), at(8_000.0))
        val stops = listOf("O" to 0.0, "E1" to 240.0, "D" to 480.0).map { (id, offset) ->
            RidePlan.Stop(Station(id = id, name = "$id GO"), departure.plusSeconds(offset), departure.plusSeconds(offset))
        }
        return RidePlan(stops, RidePlan.Track(east, east.distancesOf(places)))
    }

    val ride = Ride(TripKey(day, "T"), "O", "D")

    /** Schedule's alerted train, as the activity offers it to [WrongTrainCheck.consider]. */
    val candidate = AutoRideWatch.Candidate(
        Route(Station(id = "O", name = "O GO"), Station(id = "D", name = "D GO"), null),
        Trip(ride.tripKey, departure, departure.plusSeconds(480.0), Platform.Pending, emptyList()),
        departure,
        departure.plusSeconds(480.0),
    )

    /** The westbound: back along T's line, W1 next, leaving O [after] seconds after L. */
    fun westbound(after: Double = -300.0) =
        WrongTrainCandidate(TripKey(day, "WEST"), "LW", departure.plusSeconds(after), west, west.distancesOf(listOf(at(0.0)))[0], listOf("W1", "W2"))

    /** Metres from the start, [seconds] after [from]: standing, then 0.5 m/s² up to 25 m/s. */
    fun moving(seconds: Double, from: Double): Double {
        val t = seconds - from
        if (t <= 0) return 0.0
        return if (t <= 50) 0.25 * t * t else 625 + 25 * (t - 50)
    }
}

/** The location the check reads: allowed and precise unless set otherwise, with the updates it was asked for. */
class FakeCheckLocation(var precise: Boolean = true) : LocationProviding {
    override val isAuthorized = true
    override val canAsk = false
    override val isPrecise: Boolean get() = precise
    var onFix: ((LocationFix) -> Unit)? = null
    var starts = 0
    var stops = 0
    var restarts = 0
    val isUpdating: Boolean get() = onFix != null

    override suspend fun requestWhenInUse() = true

    override fun startUpdates(onFix: (LocationFix) -> Unit) {
        starts += 1
        this.onFix = onFix
    }

    override fun stopUpdates() {
        stops += 1
        onFix = null
    }

    override fun restartUpdates() {
        restarts += 1
    }
}

/** The presenter's side the check calls: each warning raised, and the warning still up until [answer]. */
class RecordingPresenter : WrongTrainRaising {
    val raised = mutableListOf<WrongTrainWarning>()
    var withdrawn = 0
    override var warning: WrongTrainWarning? = null

    override fun raise(warning: WrongTrainWarning, now: Instant, rate: Double): Job? {
        if (this.warning != null) return null
        raised += warning
        this.warning = warning
        return Job()
    }

    override fun withdraw() {
        withdrawn += 1
        warning = null
    }

    /** The rider answered: the warning went. */
    fun answer() {
        warning = null
    }
}

/** The check on [CheckWorld], its clock in seconds after L moved by hand. */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckRig(private val test: TestScope, candidates: List<WrongTrainCandidate> = listOf(CheckWorld.westbound())) {
    var now: Instant = CheckWorld.departure.plusSeconds(-600.0)
    val clock = AppClock { now }
    val location = FakeCheckLocation()
    val presenter = RecordingPresenter()
    val store = WrongTrainStore(null)
    var rideRuns = false
    var testing = false
    var autoRideOff = false
    val liveStops = mutableMapOf<String, LiveStopsAhead>()
    private val reports = mutableMapOf<String, MutableList<ReadPosition>>()
    private val world = CheckWorld

    private val timetable = object : WrongTrainTimetable {
        override suspend fun candidates(station: String, day: ServiceDay) = candidates

        override suspend fun trip(key: TripKey): TimetableTrip? {
            val ids = when (key.tripId) {
                "T" -> listOf("O", "E1", "D")
                "WEST" -> listOf("O", "W1", "W2")
                else -> return null
            }
            val stops = ids.map { id -> TimetableTrip.Stop(world.line.first { it.id == id }, world.departure, world.departure) }
            return TimetableTrip(key, "LW", stops, null)
        }

        override suspend fun stationsOnLine(lineId: String) = world.line
    }

    val check = WrongTrainCheck(
        presenter = presenter,
        location = location,
        timetable = timetable,
        liveStops = { liveStops[it.tripId] },
        positions = { _, _ -> history() },
        clock = clock,
        store = store,
        scope = test.backgroundScope,
        lookIntervalMs = null,
        plans = { world.plan() },
        rideRuns = { rideRuns },
        autoRideOff = { autoRideOff },
        isTesting = { testing },
    )

    fun time(seconds: Double): Instant = world.departure.plusSeconds(seconds)

    /** The live feed's stops ahead of trip [id], 5 min apart from L. */
    fun stops(id: String, list: List<String>) {
        liveStops[id] = LiveStopsAhead(list.mapIndexed { index, stop -> LiveStopsAhead.Stop(stop, time((index + 1) * 300.0)) }, isFresh = true)
    }

    /** The point [metres] from O along T's track ("T") or the westbound's, [north] metres off it. */
    fun point(id: String, metres: Double, north: Double = 0.0): GeoPoint {
        val shape = if (id == "WEST") world.west else world.east
        val along = shape.distancesOf(listOf(world.at(0.0)))[0]
        val point = shape.pointAt(along + metres)
        return GeoPoint(point.latitude + north / 111_195.08, point.longitude)
    }

    private fun history(): TrainPositionHistory {
        val timed = reports.mapValues { (_, list) -> list.filter { it.readAt <= now }.takeLast(4) }.filterValues { it.isNotEmpty() }
        return TrainPositionHistory(timed, timed.mapValues { it.value.last() })
    }

    /**
     * Plays the seconds [from] to [to] after L: a fix each second where [phone] gives one, each train's position reported
     * on the half minute and read 40 s later, and a look every 15 s. Stops once [until] holds after a look; returns its second.
     */
    suspend fun run(
        from: Int,
        to: Int,
        phone: (Double) -> GeoPoint?,
        trains: Map<String, (Double) -> GeoPoint?> = emptyMap(),
        until: () -> Boolean = { false },
    ): Int? {
        for (second in from..to) {
            val s = second.toDouble()
            now = time(s)
            phone(s)?.let { location.onFix?.invoke(LocationFix(it, 8.0)) }
            val reported = s - 40
            if (reported.toInt() % 30 == 0) {
                for ((id, place) in trains) {
                    place(reported)?.let { reports.getOrPut(id) { mutableListOf() } += ReadPosition(TrainPosition(it, time(reported), true), now) }
                }
            }
            if (second % 15 == 0) {
                check.look()
                test.runCurrent()
                if (until()) return second
            }
        }
        return null
    }
}
