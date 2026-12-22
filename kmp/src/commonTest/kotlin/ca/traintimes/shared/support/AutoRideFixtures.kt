package ca.traintimes.shared.support

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.onboard.AutoRideRule
import ca.traintimes.shared.onboard.LocationFix
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.onboard.RivalTrain
import ca.traintimes.shared.realtime.TrainPosition
import kotlin.time.Instant

/**
 * Automatic ride test values (TT-242): the On board tests' train ([OnBoardFixtures], Union to Clarkson at 11:17 AM on the
 * synthetic track), a phone that leaves with it, and GO's positions of it. The iPhone's `AutoRideFixtures`.
 */
object AutoRideFixtures {
    /** L: the train's departure from Union. */
    fun departure(plan: RidePlan): Instant = plan.stops[0].departure

    /** The phone on the train, [seconds] after L: at the station until 10 s, then 0.5 m/s² up to 25 m/s. */
    fun boarding(seconds: Double, moves: Double = 10.0): Double {
        val t = seconds - moves
        if (t <= 0) return 0.0
        val cruise = 50.0
        return if (t <= cruise) 0.25 * t * t else 625 + 25 * (t - cruise)
    }

    /** A point [along] metres past the plan's origin on its track, [north] metres north of it. */
    fun point(plan: RidePlan, along: Double, north: Double = 0.0): GeoPoint {
        val track = requireNotNull(plan.track)
        val point = track.shape.pointAt(track.stopDistances[0] + along)
        return GeoPoint(point.latitude + north / 111_195.08, point.longitude)
    }

    /** A train leaving Union a minute after this one, on [shape] (this trip's track unless given). */
    fun rival(plan: RidePlan, id: String = "RIVAL", after: Double = 60.0, shape: TrackShape? = null): RivalTrain {
        val track = requireNotNull(plan.track)
        return RivalTrain(
            TripKey(OnBoardFixtures.friday, id), departure(plan).plusSeconds(after), shape ?: track.shape,
            if (shape == null) track.stopDistances[0] else 0.0,
        )
    }

    /** A track that leaves this one [after] metres past Union and turns north. */
    fun parting(plan: RidePlan, after: Double): TrackShape {
        val start = point(plan, 0.0)
        val fork = point(plan, after)
        return TrackShape(listOf(start, fork, GeoPoint(fork.latitude + 5000 / 111_195.08, fork.longitude)))
    }
}

/** A phone fix in a [RuleRig] run. */
data class PhoneFix(val along: Double, val north: Double = 0.0, val stationary: Boolean = false)

/** The rule with a clock in seconds after L: fixes, positions and verdicts. The iPhone's `RuleRig`. */
class RuleRig(origin: String = "EX", armedLate: Boolean = false, reportsStationary: Boolean = true) {
    val plan: RidePlan = OnBoardFixtures.plan()
    val rule: AutoRideRule = requireNotNull(AutoRideRule.of(plan, origin, armedLate, reportsStationary))
    val departure: Instant = AutoRideFixtures.departure(plan)
    var arrival: Instant = plan.stops.last().arrival
    var leftAt: Instant? = null
    var answered = false

    fun time(seconds: Double): Instant = departure.plusSeconds(seconds)

    fun phone(seconds: Double, along: Double, north: Double = 0.0, accuracy: Double = 8.0, stationary: Boolean = false, age: Double = 0.0) {
        val fix = LocationFix(AutoRideFixtures.point(plan, along, north), accuracy, stationary, age)
        rule.observe(fix, time(seconds + age))
    }

    /** GO's position reported at [seconds], read [lag] later. */
    fun train(seconds: Double, along: Double, lag: Double = 40.0, vehicleTime: Boolean = true) {
        rule.observe(TrainPosition(AutoRideFixtures.point(plan, along), time(seconds), vehicleTime), time(seconds + lag))
    }

    fun rival(id: String, seconds: Double, along: Double, north: Double = 0.0, lag: Double = 40.0) {
        rule.observe(TrainPosition(AutoRideFixtures.point(plan, along, north), time(seconds)), id, time(seconds + lag))
    }

    fun verdict(seconds: Double): AutoRideRule.Verdict =
        rule.verdict(AutoRideRule.Moment(time(seconds), departure, leftAt, arrival, answered))

    /**
     * Plays the seconds [from] to [to]: a fix each second where [phone] gives one, GO's position of the train every 30 s
     * (reported on the half minute after L, read 40 s later) where [train] gives one, leftAt at [left] s, and a verdict each
     * second. Returns the first verdict that is not waiting, and its second.
     */
    fun run(
        from: Int,
        to: Int,
        left: Double? = 60.0,
        phone: (Double) -> PhoneFix? = { PhoneFix(AutoRideFixtures.boarding(it)) },
        train: ((Double) -> Double?)? = { AutoRideFixtures.boarding(it) },
        stopAt: (AutoRideRule.Verdict) -> Boolean = { it != AutoRideRule.Verdict.Waiting },
    ): Pair<AutoRideRule.Verdict, Int>? {
        for (second in from..to) {
            val s = second.toDouble()
            if (left != null && s >= left) leftAt = time(left)
            phone(s)?.let { phone(s, it.along, it.north, stationary = it.stationary) }
            val reported = s - 40
            if (train != null && reported >= -600 && reported.toInt() % 30 == 0) train(reported)?.let { train(reported, it) }
            val verdict = verdict(s)
            if (stopAt(verdict)) return verdict to second
        }
        return null
    }
}
