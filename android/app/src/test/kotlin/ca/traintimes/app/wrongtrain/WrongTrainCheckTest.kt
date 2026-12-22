package ca.traintimes.app.wrongtrain

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.support.CheckRig
import ca.traintimes.app.support.CheckWorld
import ca.traintimes.app.support.FakeCheckLocation
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.RidePhase
import ca.traintimes.shared.onboard.RideStartSource
import ca.traintimes.shared.onboard.WrongTrainReason
import ca.traintimes.shared.onboard.WrongTrainSource
import kotlin.math.max
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TT-317: the wrong train check on Android (the iPhone's `WrongTrainCheckTests`, TT-251, D127) on [CheckWorld]: it opens for
 * an alerted train, a ride started by a tap or the watch, warns once the phone leaves O with another train, closes with the
 * rider's own train, on walking away or with the ride, and reports `wrong_train_checked` once a train and day.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WrongTrainCheckTest {
    @After
    fun tearDown() = Analytics.reset()

    private val world = CheckWorld

    /** T comes 6 km late from the west, at 25 m/s. */
    private fun lateT(rig: CheckRig): (Double) -> GeoPoint = { rig.point("T", -6_000 - 25 * max(0.0, -it)) }

    @Test
    fun anAlertedTrainWarnsTheWrongWayAndClosesOnceAnswered() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = CheckRig(this)
        rig.stops("WEST", listOf("W1", "W2"))
        rig.check.consider(listOf(world.candidate))
        runCurrent()
        assertEquals(world.ride, rig.check.checked)
        assertEquals(WrongTrainSource.ALERT, rig.check.source)
        // With no ride and no watch the check runs the updates itself.
        assertEquals(1, rig.location.starts)
        val phone = { s: Double -> rig.point("WEST", world.moving(s, -300.0)) }
        val second = rig.run(-600, 0, phone, mapOf("WEST" to phone, "T" to lateT(rig)), until = { rig.presenter.raised.isNotEmpty() })
        assertNotNull("no warning", second)
        val warning = rig.presenter.raised.single()
        assertEquals(WrongTrainReason.WRONG_WAY, warning.reason)
        assertEquals(WrongTrainSource.ALERT, warning.source)
        assertEquals("W1", warning.nextStopId)
        assertEquals("W1", warning.nextStopName)
        assertEquals("D", warning.stopName)
        assertEquals("O", warning.originId)
        assertFalse(warning.isDemo)
        assertTrue(rig.check.hasWarned(world.ride))
        assertTrue(rig.check.holdsLeftTheLine(world.ride))
        // The rider answers; the next look closes the check as warned, once.
        rig.presenter.answer()
        rig.check.look()
        assertNull(rig.check.checked)
        val result = requireNotNull(rig.check.lastCheck.value)
        assertEquals(WrongTrainCheckResult.Outcome.WARNED, result.outcome)
        assertEquals(WrongTrainReason.WRONG_WAY, result.reason)
        val checked = analytics.events.single { it.name == "wrong_train_checked" }.properties
        assertEquals("warned", checked["outcome"])
        assertEquals("alert", checked["source"])
        assertTrue(checked.containsKey("seconds"))
        assertFalse(rig.location.isUpdating)
    }

    @Test
    fun walkingAwayFromTheStationClosesItAsStayed() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = CheckRig(this)
        rig.check.consider(listOf(world.candidate))
        runCurrent()
        // At O, then walking north off every track at 1.5 m/s.
        rig.run(-600, 0, { s -> world.at(0.0, north = 1.5 * max(0.0, s + 400)) }, until = { rig.check.checked == null })
        assertNull(rig.check.checked)
        assertTrue(rig.presenter.raised.isEmpty())
        val result = requireNotNull(rig.check.lastCheck.value)
        assertEquals(WrongTrainCheckResult.Outcome.STAYED, result.outcome)
        assertEquals(WrongTrainCheckResult.Why.WALKED_AWAY, result.why)
        assertEquals("stayed", analytics.events.single { it.name == "wrong_train_checked" }.properties["outcome"])
        assertEquals(1, rig.location.stops)
    }

    @Test
    fun theGatesKeepItClosed() = runTest {
        val rig = CheckRig(this)
        rig.location.precise = false
        rig.check.consider(listOf(world.candidate))
        assertNull(rig.check.checked)
        // "I’m fine" about this train today keeps it closed too, 30 s later.
        rig.location.precise = true
        rig.store.storeFine(world.ride)
        rig.now = rig.time(-570.0)
        rig.check.consider(listOf(world.candidate))
        assertNull(rig.check.checked)
        // So do a demo or Mock time, and Ride starts by itself turned off, for an alert with no ride.
        val other = CheckRig(this)
        other.testing = true
        other.check.consider(listOf(world.candidate))
        assertNull(other.check.checked)
        val off = CheckRig(this)
        off.autoRideOff = true
        off.check.consider(listOf(world.candidate))
        assertNull(off.check.checked)
        // Outside L − 30 to L + 30 min nothing opens.
        val early = CheckRig(this)
        early.now = early.time(-31 * 60.0)
        early.check.consider(listOf(world.candidate))
        assertNull(early.check.checked)
    }

    @Test
    fun aRideStartedByATapOpensItAndItsEndClosesIt() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = CheckRig(this)
        rig.rideRuns = true
        rig.check.rideUpdated(world.ride, RideStartSource.ON_BOARD, world.plan(), RidePhase.AT_STATION)
        runCurrent()
        assertEquals(WrongTrainSource.ON_BOARD, rig.check.source)
        // The ride's engine has the updates; the check feeds on its fixes.
        assertEquals(0, rig.location.starts)
        rig.check.rideEnded(world.ride)
        assertNull(rig.check.checked)
        assertEquals(WrongTrainCheckResult.Why.RIDE_ENDED, rig.check.lastCheck.value?.why)
        assertEquals("on_board", analytics.events.single { it.name == "wrong_train_checked" }.properties["source"])
    }

    @Test
    fun aRideThatStartedByItselfOpensNothing() = runTest {
        val rig = CheckRig(this)
        rig.rideRuns = true
        rig.check.rideUpdated(world.ride, RideStartSource.AUTO, world.plan(), RidePhase.AT_STATION)
        runCurrent()
        assertNull(rig.check.checked)
    }

    @Test
    fun theWatchOpensItAndItsStartClosesItWithTheTrain() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = CheckRig(this)
        val watchLocation = FakeCheckLocation()
        rig.check.watchArmed(world.ride, world.plan(), world.departure, watchLocation)
        runCurrent()
        assertEquals(WrongTrainSource.ALERT, rig.check.source)
        assertTrue(rig.check.keepsLocation)
        // The watch reads the location; the check runs none of its own.
        assertEquals(0, rig.location.starts)
        assertEquals(0, watchLocation.starts)
        rig.check.watchEnded(world.ride, AutoRideCheck.Outcome.STARTED)
        assertNull(rig.check.checked)
        assertFalse(rig.check.keepsLocation)
        assertEquals(WrongTrainCheckResult.Outcome.WITH_TRAIN, rig.check.lastCheck.value?.outcome)
        assertEquals("with_train", analytics.events.single { it.name == "wrong_train_checked" }.properties["outcome"])
        // Once a train and day: a second check on it reports nothing.
        assertTrue(rig.store.wasChecked(world.ride))
    }

    @Test
    fun aWatchThatStaysNotOnBoardHandsTheLocationToTheCheck() = runTest {
        val rig = CheckRig(this)
        val watchLocation = FakeCheckLocation()
        rig.check.watchArmed(world.ride, world.plan(), world.departure, watchLocation)
        runCurrent()
        rig.check.watchEnded(world.ride, AutoRideCheck.Outcome.NOT_ON_BOARD)
        assertEquals(world.ride, rig.check.checked)
        assertEquals(1, watchLocation.starts)
        assertTrue(watchLocation.isUpdating)
    }
}
