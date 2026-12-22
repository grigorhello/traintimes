package ca.traintimes.app.support

import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.onboard.ArrivalWish
import ca.traintimes.shared.onboard.DemoRide
import ca.traintimes.shared.onboard.LateRide
import ca.traintimes.shared.onboard.LateRideRule
import ca.traintimes.shared.onboard.LocationFix
import ca.traintimes.shared.onboard.RideDetails
import ca.traintimes.shared.onboard.RideEndReason
import ca.traintimes.shared.onboard.RideStrip
import ca.traintimes.shared.onboard.shifted
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking

/**
 * The demo ride (TT-314) at a moment, for the ride screen's screenshots and tests: the demo's 5:13 PM from Union to
 * Clarkson driven on a hand-moved clock with the train's own fixes, 18 min 45 s behind with [late].
 */
object RideFixtures {
    val day = ServiceDay(2026, 12, 22)
    val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)

    /** Toronto's [hour]:[minute] on the demo's day. */
    fun at(hour: Int, minute: Int, second: Int = 0): Instant = day.gtfsTime(hour * 3600 + minute * 60 + second)

    class Moment(val details: RideDetails, val strip: RideStrip?)

    /** The ride as it stands at [moment] (from 5:32 PM, or 5:50:45 PM late), with [wish] once it is due. */
    fun moment(moment: Instant, late: Boolean = false, wish: String? = null, undoable: Boolean = false): Moment = runBlocking {
        val lateBy = if (late) DemoRide.LATE_BY_SECONDS else 0.0
        val clock = TestClock(at(17, 32).plusSeconds(lateBy))
        val engine = DemoRide.engine(day, clock, scope = null, tickIntervalMs = null, fixIntervalMs = null, lateBySeconds = lateBy)
        check(engine.start(DemoRide.ride(day)))
        val plan = DemoRide.plan(day).shifted(lateBy)
        while (clock.now < moment) {
            clock.now = minOf(moment, clock.now.plusSeconds(10.0))
            engine.receive(LocationFix(requireNotNull(plan.track).shape.pointAt(plan.scheduledAlong(clock.now)), horizontalAccuracy = 5.0))
            engine.update()
        }
        val state = engine.state!!
        val ridePlan = engine.plan!!
        val shown = wish?.let { ArrivalWish(it, ArrivalWish.period(clock.now)) }
        Moment(RideDetails.of(ridePlan, state, clock.now, formatter, shown, undoable)!!, RideStrip.of(ridePlan, state, clock.now, formatter))
    }

    /** The demo's late ride, noted for the money back strip. */
    fun lateRide(): LateRide {
        val plan = DemoRide.plan(day)
        val arrived = plan.stops.last().arrival.plusSeconds(DemoRide.LATE_BY_SECONDS)
        val line = DemoRide.route.line
        return LateRideRule.noted(DemoRide.ride(day), plan, arrived, RideEndReason.ARRIVED, true, true, arrived)!!
            .copy(lineId = line?.id, lineName = line?.name)
    }
}
