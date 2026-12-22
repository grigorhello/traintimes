package ca.traintimes.app.tripdetails

import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.ride.OnBoard
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.support.TripDetailsFixtures
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.onboard.DemoLocation
import ca.traintimes.shared.onboard.DemoRide
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RideDataProviding
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.onboard.RideStatus
import ca.traintimes.shared.onboard.RideEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * "I'm on board" on Trip details (TT-314, D63): today's train from 20 min before it leaves until it reaches your stop,
 * only where a ride can start and not on the train already ridden; the tap plays Rail joint.
 */
class OnBoardButtonTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun onBoard(clock: AppClock): OnBoard {
        val plan = DemoRide.plan(ScheduleFixtures.day)
        // The demo's plan for any train: enough for a ride to start on the fixture's.
        val data = object : RideDataProviding {
            override suspend fun ridePlan(ride: Ride): RidePlan = plan

            override suspend fun rideStatus(ride: Ride): RideStatus = RideStatus.NONE
        }
        val engine = RideEngine(data, DemoLocation(plan, clock, null, null), clock = clock, store = null, tickIntervalMs = null)
        return OnBoard(app = engine, clock = clock, scope = scope, tickMs = null)
    }

    @Test
    fun showsFromTwentyMinutesBeforeUntilYourStop() {
        // The 7:32 AM from Oakville reaches Union at 8:12 AM.
        for ((hour, minute, shows) in listOf(Triple(7, 11, false), Triple(7, 12, true), Triple(7, 40, true), Triple(8, 12, false))) {
            val clock = ScheduleFixtures.clock(hour, minute)
            val model = TripDetailsFixtures.model(clock = clock, onBoard = onBoard(clock))
            assertEquals("$hour:$minute", shows, model.showsOnBoard(model.state.value, riding = null))
        }
    }

    @Test
    fun hiddenWithoutARideOrOnTheRiddenTrain() {
        val clock = ScheduleFixtures.clock(7, 21)
        assertFalse(TripDetailsFixtures.model(clock = clock).let { it.showsOnBoard(it.state.value, riding = null) })
        val model = TripDetailsFixtures.model(clock = clock, onBoard = onBoard(clock))
        assertFalse(model.showsOnBoard(model.state.value, riding = model.key))
    }

    @Test
    fun theTapPlaysRailJointAndStartsTheRide() {
        val clock = ScheduleFixtures.clock(7, 21)
        val haptics = FakeHaptics()
        val model = TripDetailsFixtures.model(clock = clock, haptics = haptics, onBoard = onBoard(clock))
        model.onBoardTapped()
        assertEquals(listOf(HapticFeel.RAIL_JOINT), haptics.played.map { it.first })
        assertTrue(model.onBoard!!.isRiding(model.key))
    }
}
