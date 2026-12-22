package ca.traintimes.shared.support

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.onboard.LiveStopsAhead
import ca.traintimes.shared.onboard.LocationFix
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.onboard.WrongTrainCandidate
import ca.traintimes.shared.onboard.WrongTrainRule
import ca.traintimes.shared.realtime.TrainPosition
import kotlin.math.PI
import kotlin.math.cos
import kotlin.time.Instant

/**
 * The wrong train rule's world (TT-251, D127): straight tracks along one latitude, distances in metres east of the rider's
 * station O. T runs east from 16 km west of O to 16 km east of it and the rider rides O to D (8 km east); W1 is the station
 * behind O on T's line. Fri Nov 27, L at 5:30 PM. The iPhone's `WrongWorld`.
 */
object WrongWorld {
    val friday = OnBoardFixtures.friday
    const val LATITUDE = 43.60
    const val LONGITUDE = -79.60
    private const val METRES_PER_DEGREE = 111_195.08

    /** The point [x] metres east of O and [north] metres north of its line. */
    fun at(x: Double, north: Double = 0.0): GeoPoint = GeoPoint(
        LATITUDE + north / METRES_PER_DEGREE,
        LONGITUDE + x / (METRES_PER_DEGREE * cos(LATITUDE * PI / 180)),
    )

    /** T's track, eastbound through O: O is 16 km along it. */
    val east = TrackShape(listOf(at(-16_000.0), at(16_000.0)))

    /** The other way through O: O is 16 km along it. */
    val west = TrackShape(listOf(at(16_000.0), at(-16_000.0)))

    /** Eastbound from O itself, as a train leaving Union: O is at its start. */
    val fromOrigin = TrackShape(listOf(at(0.0), at(16_000.0)))

    /** Another line: T's track to 800 m past O, then north. */
    val fork = TrackShape(listOf(at(-16_000.0), at(800.0), at(800.0, north = 8_000.0)))

    val departure: Instant = friday.date(17, 30)

    fun station(id: String, x: Double, north: Double = 0.0) = Station(id = id, name = id, place = at(x, north))

    /** T's line's stations, west to east. */
    val line = listOf(
        station("W2", -8_000.0), station("W1", -4_000.0), station("O", 0.0), station("E1", 4_000.0), station("D", 8_000.0),
        station("E3", 12_000.0),
    )

    /** T's plan from [origin] (O, or UN for the covered station at the same place) to D, on [shape]. */
    fun plan(origin: String = "O", shape: TrackShape = east): RidePlan {
        val places = listOf(at(0.0), at(4_000.0), at(8_000.0))
        val stops = listOf(origin to 0.0, "E1" to 240.0, "D" to 480.0).map { (id, offset) ->
            RidePlan.Stop(Station(id = id, name = id), departure.plusSeconds(offset), departure.plusSeconds(offset))
        }
        return RidePlan(stops, RidePlan.Track(shape, shape.distancesOf(places)))
    }

    fun ride(origin: String = "O") = Ride(TripKey(friday, "T"), origin, "D")

    /** A train leaving O [after] seconds after L on [shape], calling at [stops] after O. */
    fun candidate(id: String, after: Double, shape: TrackShape, stops: List<String>) = WrongTrainCandidate(
        TripKey(friday, id), "LW", departure.plusSeconds(after), shape, shape.distancesOf(listOf(at(0.0)))[0], stops,
    )

    /** The westbound train: back along T's line, W1 next. */
    fun westbound(id: String = "WEST", after: Double = -300.0) = candidate(id, after, west, listOf("W1", "W2"))

    /** The express: T's track, not stopping at E1 or D. */
    fun express(id: String = "EXPRESS", after: Double = -120.0, shape: TrackShape = east) = candidate(id, after, shape, listOf("E3"))

    /** Another line, parting from T's track 800 m past O. */
    fun otherLine(id: String = "OTHER", after: Double = 60.0) = candidate(id, after, fork, listOf("N1"))

    /** Metres from the start, [seconds] after [from]: standing, then 0.5 m/s² up to 25 m/s. */
    fun moving(seconds: Double, from: Double): Double {
        val t = seconds - from
        if (t <= 0) return 0.0
        return if (t <= 50) 0.25 * t * t else 625 + 25 * (t - 50)
    }
}

/** The wrong train rule with a clock in seconds after L. The iPhone's `WrongRig`. */
class WrongRig(
    origin: String = "O",
    tie: WrongTrainRule.Tie = WrongTrainRule.Tie.ALERT,
    shape: TrackShape = WrongWorld.east,
    candidates: List<WrongTrainCandidate>,
) {
    val plan: RidePlan = WrongWorld.plan(origin, shape)
    val rule: WrongTrainRule = requireNotNull(
        WrongTrainRule.of(plan, WrongWorld.ride(origin), tie, WrongWorld.line, reportsStationary = true),
    )
    val candidates: Map<String, WrongTrainCandidate> = candidates.associateBy { it.trip.tripId }
    var departure: Instant = WrongWorld.departure

    init {
        rule.setCandidates(candidates)
    }

    fun time(seconds: Double): Instant = WrongWorld.departure.plusSeconds(seconds)

    /** The point [metres] from O along trip [id]'s track (T's for "T"), [north] metres north of it. */
    fun point(id: String, metres: Double, north: Double = 0.0): GeoPoint {
        val candidate = candidates[id]
        val track = requireNotNull(plan.track)
        val shape = candidate?.shape ?: track.shape
        val along = candidate?.originAlong ?: track.stopDistances[0]
        val point = shape.pointAt(along + metres)
        return GeoPoint(point.latitude + north / 111_195.08, point.longitude)
    }

    fun phone(seconds: Double, at: GeoPoint, accuracy: Double = 8.0, stationary: Boolean = false) {
        rule.observe(LocationFix(at, accuracy, stationary, 0.0), time(seconds))
    }

    /** GO's position of trip [id] reported at [seconds], read [lag] later. */
    fun train(id: String, seconds: Double, at: GeoPoint, lag: Double = 40.0, timed: Boolean = true) {
        rule.observe(TrainPosition(at, time(seconds), timed), id, time(seconds + lag))
    }

    /** The live feed's stops ahead for trip [id]. */
    fun stops(id: String, list: List<String>, fresh: Boolean = true, cancelled: Boolean = false, skipped: Set<String> = emptySet()) {
        val stops = list.mapIndexed { index, stop -> LiveStopsAhead.Stop(stop, WrongWorld.departure.plusSeconds((index + 1) * 300.0)) }
        rule.setStops(LiveStopsAhead(stops, skipped, cancelled, fresh), id)
    }

    fun verdict(seconds: Double): WrongTrainRule.Verdict = rule.verdict(WrongTrainRule.Moment(time(seconds), departure))

    /**
     * Plays the seconds [from] to [to]: a fix each second where [phone] gives one, each train's position every 30 s (reported
     * on the half minute after L, read 40 s later, or [lag]) where [trains] gives one, and a verdict each second. Returns the
     * first verdict [stopAt] accepts, and its second.
     */
    fun run(
        from: Int,
        to: Int,
        phone: (Double) -> GeoPoint?,
        trains: Map<String, (Double) -> GeoPoint?> = emptyMap(),
        lag: Double = 40.0,
        timed: Boolean = true,
        accuracy: (Double) -> Double = { 8.0 },
        stationary: (Double) -> Boolean = { false },
        stopAt: (WrongTrainRule.Verdict) -> Boolean = { it is WrongTrainRule.Verdict.Wrong },
    ): Pair<WrongTrainRule.Verdict, Int>? {
        for (second in from..to) {
            val s = second.toDouble()
            phone(s)?.let { phone(s, it, accuracy(s), stationary(s)) }
            val reported = s - lag
            if (reported.toInt() % 30 == 0) {
                for ((id, place) in trains.entries.sortedBy { it.key }) {
                    place(reported)?.let { train(id, reported, it, lag, timed) }
                }
            }
            val verdict = verdict(s)
            if (stopAt(verdict)) return verdict to second
        }
        return null
    }
}
