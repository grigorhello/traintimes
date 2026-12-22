package ca.traintimes.shared.onboard

import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/**
 * TT-317: the wrong train warning's words (the iPhone's `WrongTrainWarning` and `WrongTrainDisplay`, D127) and the demo's
 * warning: the 5:13 PM from Union to Clarkson, in a train that does not stop at Clarkson, next stop Oakville at 5:35 PM.
 */
class WrongTrainWarningTest {
    private val day = ServiceDay(2026, 12, 22)
    private val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)

    @Test
    fun theDemoWarningSaysWhyAndWhere() {
        val warning = DemoRide.wrongTrainWarning(DemoRide.ride(day))
        assertEquals(WrongTrainReason.SKIPS_STOP, warning.reason)
        assertEquals(WrongTrainSource.ON_BOARD, warning.source)
        assertEquals(true, warning.isDemo)
        assertEquals("OA", warning.nextStopId)
        assertEquals("UN", warning.originId)
        assertEquals(day.at(17, 37), warning.expires)
        assertEquals("Wrong train?", warning.title)
        assertEquals("Doesn’t stop at Clarkson", warning.reasonLine)
        assertEquals("Next stop Oakville · 5:35 PM", warning.nextLine(formatter))
        assertEquals("Trains from Oakville", warning.trainsTitle)
        assertEquals("Doesn’t stop at Clarkson. Next stop Oakville, 5:35 PM.", warning.notificationBody(formatter))
        assertEquals(
            WrongTrainDisplay("Doesn’t stop at Clarkson", "Next stop Oakville · 5:35 PM", "Oakville", "Trains from Oakville"),
            WrongTrainDisplay.of(warning, formatter),
        )
    }

    @Test
    fun theWrongWayAndNoTimeReadAsTheIPhonesDo() {
        val warning = DemoRide.wrongTrainWarning(DemoRide.ride(day)).copy(reason = WrongTrainReason.WRONG_WAY, nextStopTime = null)
        assertEquals("Going away from Clarkson", warning.reasonLine)
        assertEquals("Next station Oakville", warning.nextLine(formatter))
        assertEquals("Going away from Clarkson. Next station Oakville.", warning.notificationBody(formatter))
    }

    @Test
    fun theWrongTrainDemoStartsAt513() {
        val real = TestClock(Instant.parse("2026-12-22T15:00:00Z"))
        assertEquals(day.at(17, 13), DemoRide.clock(real.now(), late = false, real = real, wrongTrain = true).now())
    }

    @Test
    fun theRideScreenHidesTheBoltUnderAWarning() = runTest {
        val clock = TestClock(day.at(17, 20))
        val engine = DemoRide.engine(day, clock, scope = null, tickIntervalMs = null, fixIntervalMs = null, lateBySeconds = 0.0)
        check(engine.start(DemoRide.ride(day)))
        engine.update()
        val express = RideDetails.of(engine.plan!!, engine.state!!, clock.now(), formatter, null, false)!!.copy(isExpress = true)
        assertNull(express.wrongTrain)
        assertEquals(true, express.showsBolt)
        val display = WrongTrainDisplay.of(DemoRide.wrongTrainWarning(DemoRide.ride(day)), formatter)
        assertEquals(false, express.copy(wrongTrain = display).showsBolt)
    }
}
