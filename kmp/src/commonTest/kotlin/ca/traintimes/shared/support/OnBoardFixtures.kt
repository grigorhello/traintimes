package ca.traintimes.shared.support

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.onboard.LocationFix
import ca.traintimes.shared.onboard.LocationProviding
import ca.traintimes.shared.onboard.RideDataProviding
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.onboard.RideStatus
import ca.traintimes.shared.onboard.RivalTrain
import ca.traintimes.shared.onboard.RivalTrainsProviding
import ca.traintimes.shared.realtime.TrainPosition
import ca.traintimes.shared.realtime.TrainPositionProviding
import ca.traintimes.shared.schedule.GtfsFeed
import ca.traintimes.shared.schedule.GtfsTimetable
import ca.traintimes.shared.schedule.ZipArchive
import kotlin.math.max
import kotlin.time.Instant

/**
 * The On board tests' ride (TT-171): the 11:17 AM Lakeshore West train from Union on Fri Nov 27 (`20261127-LW-1015`, shape
 * UNAL) to Clarkson, from the November sample feed. The sample has no shapes.txt, so its track is a synthetic one drawn
 * through the line's stations. The iPhone's `OnBoardFixtures`.
 */
object OnBoardFixtures {
    val friday = ServiceDay(2026, 11, 27)
    val ride = Ride(TripKey(friday, "20261127-LW-1015"), "UN", "CL")

    /** Union, Exhibition, Mimico, Long Branch, Port Credit, Clarkson and Oakville, with a bend between each pair. */
    const val SHAPES = """shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence,shape_dist_traveled
UNAL,43.645195,-79.380600,1,
UNAL,43.641500,-79.399000,2,
UNAL,43.635549,-79.418927,3,
UNAL,43.627500,-79.458000,4,
UNAL,43.616411,-79.497762,5,
UNAL,43.604500,-79.522500,6,
UNAL,43.591317,-79.546149,7,
UNAL,43.574000,-79.567000,8,
UNAL,43.555999,-79.586881,9,
UNAL,43.535000,-79.611000,10,
UNAL,43.513127,-79.633206,11,
UNAL,43.455594,-79.682242,12,
"""

    val timetable: GtfsTimetable by lazy {
        val archive = ZipArchive(Samples.gtfsZip())
        GtfsTimetable(GtfsFeed.import(Instant.fromEpochSeconds(0)) { name -> if (name == "shapes.txt") SHAPES.encodeToByteArray() else archive.data(name) })
    }

    fun plan(): RidePlan = requireNotNull(timetable.ridePlan(ride))

    /** 11:17 AM, Toronto, as GTFS writes it. */
    fun time(hours: Int, minutes: Int, seconds: Int = 0): Instant = friday.gtfsTime(hours * 3600 + minutes * 60 + seconds)

    /** Where a train on time is at [time]: at each station from 20 s before its time to 20 s after, and at an even speed between. */
    fun along(time: Instant, plan: RidePlan): Double {
        val distances = requireNotNull(plan.track).stopDistances
        val stops = plan.stops
        for (index in stops.indices) {
            val reaches = if (index == 0) Instant.DISTANT_PAST else stops[index].arrival.plusSeconds(-20.0)
            if (time < reaches) {
                val leaves = stops[index - 1].departure.plusSeconds(20.0)
                val fraction = time.secondsSince(leaves) / reaches.secondsSince(leaves)
                return distances[index - 1] + (distances[index] - distances[index - 1]) * max(0.0, fraction)
            }
            if (index == stops.size - 1 || time <= stops[index].departure.plusSeconds(20.0)) return distances[index]
        }
        return distances[stops.size - 1]
    }

    /** A phone fix on the track at that distance, or [north] metres off it. */
    fun fix(along: Double, plan: RidePlan, north: Double = 0.0, stationary: Boolean = false): LocationFix {
        val point = requireNotNull(plan.track).shape.pointAt(along)
        return LocationFix(GeoPoint(point.latitude + north / 111_195.08, point.longitude), 8.0, isStationary = stationary)
    }
}

/** The phone's location in ride tests: counts the permission requests, and sends the fixes a test gives it. */
class FakeLocation(authorized: Boolean = false) : LocationProviding {
    override var isAuthorized: Boolean = authorized

    /** Precise Location (TT-242): on unless a test turns it off. */
    override var isPrecise = true

    /** What the rider answers to the When In Use prompt. */
    var answer = true
    var requests = 0
        private set
    var isUpdating = false
        private set

    /** How many sessions were started: a start while updates run swaps the callback and keeps the session (TT-242). */
    var sessionsStarted = 0
        private set
    private var onFix: ((LocationFix) -> Unit)? = null

    /** Unanswered until the first request, unless the test starts with location allowed. */
    override val canAsk: Boolean get() = !isAuthorized && requests == 0

    override suspend fun requestWhenInUse(): Boolean {
        requests += 1
        isAuthorized = answer
        return answer
    }

    override fun startUpdates(onFix: (LocationFix) -> Unit) {
        if (!isUpdating) sessionsStarted += 1
        isUpdating = true
        this.onFix = onFix
    }

    override fun stopUpdates() {
        isUpdating = false
        onFix = null
    }

    /** The wrong train check's restarts on paused fixes (TT-251). */
    var restarts = 0
        private set

    override fun restartUpdates() {
        if (isUpdating) restarts += 1
    }

    fun send(fix: LocationFix) {
        onFix?.invoke(fix)
    }
}

/** The schedule side of a ride in tests: one plan, and a live status a test can change. */
class FakeRideData(val plan: RidePlan?) : RideDataProviding {
    var status = RideStatus.NONE

    override suspend fun ridePlan(ride: Ride): RidePlan? = plan

    override suspend fun rideStatus(ride: Ride): RideStatus = status
}

/** The train feed in tests: one position for every trip. */
class FakeTrainPositions : TrainPositionProviding {
    var position: TrainPosition? = null

    override suspend fun position(of: TripKey): TrainPosition? = position
}

/** The train feed in automatic ride tests (TT-242): a position per trip id, which a test moves. */
class FakeTripPositions : TrainPositionProviding {
    private val positions = mutableMapOf<String, TrainPosition?>()
    var reads = 0
        private set

    fun set(value: TrainPosition?, tripId: String) {
        positions[tripId] = value
    }

    override suspend fun position(of: TripKey): TrainPosition? {
        reads += 1
        return positions[of.tripId]
    }
}

/** Other trains leaving the rider's station in automatic ride tests (TT-242). */
class FakeRivalTrains : RivalTrainsProviding {
    var trains: List<RivalTrain> = emptyList()

    override suspend fun rivals(ride: Ride, departure: Instant): List<RivalTrain> = trains
}
