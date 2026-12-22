package ca.traintimes.shared.onboard

import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/**
 * TT-314: the demo ride, the ride screen's display model and the Android ride card, on the demo's 5:13 PM train from
 * Union to Clarkson. The demo plays end to end on a hand-moved clock: riding, your stop next, arriving, at your stop, then
 * the end 2 min after it; with Arrives late it ends 18 min late and is noted for the money back strip.
 */
class DemoRideTest {
    private val day = ServiceDay(2026, 12, 22)
    private val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)

    @Test
    fun thePlanRunsUnionToClarksonWithItsDwells() {
        val plan = DemoRide.plan(day)
        assertEquals(listOf("UN", "EX", "MI", "LO", "PO", "CL"), plan.stops.map { it.station.id })
        assertEquals(day.at(17, 13), plan.stops.first().departure)
        assertEquals(day.at(17, 43), plan.stops.last().arrival)
        assertEquals(40.0, plan.stops[1].departure.secondsSince(plan.stops[1].arrival))
        assertEquals(6, assertNotNull(plan.track).stopDistances.size)
    }

    @Test
    fun theClockStartsAt532AndRunsSixTimesAsFast() {
        val real = TestClock(Instant.parse("2026-12-22T15:00:00Z"))
        val clock = DemoRide.clock(real.now(), late = false, real = real)
        assertEquals(day.at(17, 32), clock.now())
        real.advance(seconds = 10.0)
        assertEquals(day.at(17, 33), clock.now())
        val late = DemoRide.clock(real.now(), late = true, real = real)
        assertEquals(day.at(17, 50, 45), late.now())
    }

    @Test
    fun theDemoPlaysEndToEnd() = runTest {
        val (engine, clock, plan) = demo(lateBy = 0.0)
        assertTrue(engine.start(DemoRide.ride(day)))
        val phases = mutableListOf(assertNotNull(engine.state).phase)
        var moment = day.at(17, 32)
        while (moment < day.at(17, 47)) {
            moment = moment.plusSeconds(10.0)
            clock.set(moment)
            send(engine, plan, moment)
            engine.update()
            val phase = assertNotNull(engine.state).phase
            if (phase != phases.last()) phases += phase
        }
        assertEquals(
            listOf(RidePhase.RIDING, RidePhase.AT_STATION, RidePhase.YOUR_STOP_NEXT, RidePhase.ARRIVING, RidePhase.AT_YOUR_STOP, RidePhase.ENDED),
            phases,
        )
        assertEquals(RideEndReason.ARRIVED, engine.state?.endReason)
        assertNotNull(engine.arrivedAt)
    }

    @Test
    fun arrivesLateIsNotedForTheMoneyBackStrip() = runTest {
        val (engine, clock, plan) = demo(lateBy = DemoRide.LATE_BY_SECONDS)
        var ended: RideEnding? = null
        engine.onEnded = { ended = it }
        assertTrue(engine.start(DemoRide.ride(day)))
        val shifted = plan.shifted(DemoRide.LATE_BY_SECONDS)
        var moment = day.at(17, 50, 45)
        while (engine.state?.phase != RidePhase.ENDED && moment < day.at(18, 10)) {
            moment = moment.plusSeconds(10.0)
            clock.set(moment)
            send(engine, shifted, moment)
            engine.update()
        }
        assertEquals(RideEndReason.ARRIVED, ended?.reason)
        val late = LateRideRule.noted(
            DemoRide.ride(day), engine.plan, engine.arrivedAt, RideEndReason.ARRIVED, isDemo = true, demoCounts = true, now = moment,
        )
        assertEquals(18, assertNotNull(late).minutesLate)
        val strip = RefundStrip.of(late, moment, formatter)
        assertEquals("Arrived 18 min late", strip.title)
        assertEquals("GO may refund your 5:13 PM trip today.", strip.line)
        val sheet = RefundSheet.of(late.copy(lineName = "Lakeshore West"), formatter)
        assertEquals("Union to Clarkson", sheet.route)
        assertEquals("18 min late", sheet.late)
        assertEquals("GO train, Lakeshore West", sheet.copyText.lines().first())
        assertEquals("Arrived 6:01 PM, 18 min late", sheet.copyText.lines().last())
        assertEquals(sheet, RefundSheet.of(assertNotNull(LateRideEntry.decoded(LateRideEntry(late.copy(lineName = "Lakeshore West")).encoded())).ride, formatter))
    }

    @Test
    fun theScreenNamesYourStopAndCountsDown() {
        val plan = DemoRide.plan(day)
        val riding = RideDetails.of(plan, state(RidePhase.RIDING, next = "MI", arrival = day.at(17, 43)), day.at(17, 22), formatter)!!
        assertEquals("Clarkson in", riding.kicker)
        assertEquals("21 min", riding.countdown)
        assertEquals("You’re on the 5:13 PM", riding.onTrain)
        assertNull(riding.late)
        assertEquals(RideDetails.Button.END, riding.button)
        val position = assertNotNull(riding.trainPosition)
        assertTrue(position > 1.0 && position < 2.0)

        val next = RideDetails.of(plan, state(RidePhase.YOUR_STOP_NEXT, next = "CL", arrival = day.at(17, 48)), day.at(17, 40), formatter)!!
        assertEquals("Clarkson is next", next.kicker)
        assertEquals("5 min late", next.late)
        assertEquals("5:43 PM", next.stops.last().scheduled)
        assertEquals("5:48 PM", next.stops.last().time)
        assertTrue(next.isClose && next.softensLastStretch)

        val there = RideDetails.of(plan, state(RidePhase.AT_YOUR_STOP, next = null, arrival = day.at(17, 43)), day.at(17, 43), formatter, wish = ArrivalWish("goodEvening", ArrivalWish.Period.EVENING))!!
        assertEquals("This is Clarkson", there.kicker)
        assertEquals("Now", there.countdown)
        assertEquals("goodEvening", there.wish?.id)
        assertEquals(RideDetails.Button.DONE, there.button)
        assertNull(there.trainPosition)
    }

    @Test
    fun aLongRideFoldsSoYourStopFits() {
        val stops = (0 until 12).map { index ->
            RideDetails.Stop("S$index", index, "S$index", null, index == 0, index == 11, index <= 2, index == 3, false)
        }
        val rows = RideDetails.rows(stops, passed = 2)
        assertTrue(rows.any { it is RideDetails.Row.Fold })
        assertEquals("S11", (rows.last() as RideDetails.Row.StopRow).stop.id)
        assertEquals(7, RideDetails.rows(stops.take(7), passed = 2).size)
    }

    @Test
    fun theCardSaysTheMinutesAndTheArrival() {
        val plan = DemoRide.plan(day)
        val riding = RideCardContent.of(plan, state(RidePhase.RIDING, next = "MI", arrival = day.at(17, 43)), day.at(17, 22), formatter)!!
        assertEquals("Clarkson in 21 min", riding.title)
        assertEquals("Arrives 5:43 PM", riding.text)
        assertEquals("21min", riding.chip)
        assertEquals(6, riding.points)
        assertTrue(riding.progress > 1.0 && riding.progress < 2.0)

        val arriving = RideCardContent.of(plan, state(RidePhase.ARRIVING, next = "CL", arrival = day.at(17, 48)), day.at(17, 47), formatter)!!
        assertEquals("Arriving at Clarkson · 1 min", arriving.title)
        assertEquals("Arrives 5:48 PM · 5 min late", arriving.text)

        val there = RideCardContent.of(plan, state(RidePhase.AT_YOUR_STOP, next = null, arrival = day.at(17, 43)), day.at(17, 43), formatter, wish = "Good evening")!!
        assertEquals("Good evening", there.title)
        assertEquals("", there.text)
        assertEquals(5.0, there.progress)
        assertTrue(there.isComplete)
    }

    private data class Demo(val engine: RideEngine, val clock: TestClock, val plan: RidePlan)

    private fun demo(lateBy: Double): Demo {
        val clock = TestClock(day.at(17, 32).plusSeconds(lateBy))
        val engine = DemoRide.engine(day, clock, scope = null, tickIntervalMs = null, fixIntervalMs = null, lateBySeconds = lateBy)
        return Demo(engine, clock, DemoRide.plan(day))
    }

    /** The fix of the demo train at [moment] on [plan]'s timetable. */
    private fun send(engine: RideEngine, plan: RidePlan, moment: Instant) {
        val point = plan.track!!.shape.pointAt(plan.scheduledAlong(moment))
        engine.receive(LocationFix(point, horizontalAccuracy = 5.0))
    }

    private fun state(phase: RidePhase, next: String?, arrival: Instant): RideState {
        val plan = DemoRide.plan(day)
        val nextStop = next?.let { id -> plan.stops.first { it.station.id == id }.station }
        return RideState(
            phase = phase,
            currentStop = if (phase == RidePhase.AT_YOUR_STOP) plan.stops.last().station else null,
            nextStop = nextStop,
            stopsLeft = 0,
            minutesToYourStop = 0,
            expectedArrival = arrival,
            source = RidePositionSource.PHONE,
            lastUpdate = null,
        )
    }
}
