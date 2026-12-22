package ca.traintimes.app.direction

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Settings › Testing › Demo place on the fixture route (TT-315's acceptance): Schedule's real model on the canvas's
 * Oakville to Union, the phone read as at one of its two stations.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DemoPlaceTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val analytics = RecordingAnalytics.install()

    @After
    fun tearDown() = Analytics.reset()

    private val clear = DirectionLook.Scene(isActive = true, isInFront = true)

    private fun TestScope.rig(place: String?): Pair<ca.traintimes.app.schedule.ScheduleViewModel, DirectionLook> {
        val repository = ScheduleFixtures.repository()
        val clock = ScheduleFixtures.clock()
        val model = ScheduleFixtures.model(repository, clock)
        val location = DemoPlaceLocation(NoDirectionLocation, repository, { model.state.value.route }, { place }, backgroundScope)
        val store = DirectionStore(null).apply { introSeen = true }
        val look = DirectionLook(model, location, repository, store, clock, scope = backgroundScope, playsSplash = false)
        model.choices = look
        analytics.events.clear()
        return model to look
    }

    @Test
    fun atUnionTheFixtureRouteTurnsToLeaveFromUnionWithTheArrowOnFrom() = runTest {
        val (model, look) = rig(place = "UN")
        assertTrue(look.isOn)
        val plays = model.state.value.turnPlay
        look.update(clear)
        runCurrent()
        val state = model.state.value
        assertEquals("UN", state.route?.from?.id)
        assertEquals("OA", state.route?.to?.id)
        assertTrue(state.marksFrom)
        assertEquals(plays + 1, state.turnPlay)
        advanceTimeBy(1_001)
        assertEquals(DirectionCapsule.Kind.Turned("Union"), look.capsule.shown.value?.kind)
        // No event for a turn by itself.
        assertTrue(analytics.events.isEmpty())
    }

    @Test
    fun atOakvilleNothingTurns() = runTest {
        val (model, look) = rig(place = "OA")
        look.update(clear)
        runCurrent()
        assertEquals("OA", model.state.value.route?.from?.id)
        assertFalse(model.state.value.marksFrom)
    }

    @Test
    fun withDemoPlaceOffAndNoLocationThereIsNoLook() = runTest {
        val (model, look) = rig(place = null)
        assertFalse(look.isOn)
        look.update(clear)
        runCurrent()
        assertEquals("OA", model.state.value.route?.from?.id)
    }

    @Test
    fun theSwapButtonBackFromATurnIsTheUndoAndCountsAuto() = runTest {
        val (model, look) = rig(place = "UN")
        look.update(clear)
        runCurrent()
        advanceTimeBy(1_001)
        analytics.events.clear()
        model.swap()
        runCurrent()
        assertEquals("OA", model.state.value.route?.from?.id)
        assertFalse(model.state.value.marksFrom)
        assertEquals(DirectionCapsule.Kind.Kept, look.capsule.shown.value?.kind)
        val swapped = analytics.events.single { it.name == "route_swapped" }
        assertEquals("on", swapped.properties["auto"])
        // The Undo hour holds the route: AUTO hides and the swap counts as held.
        assertEquals("held", look.swapAuto)
        assertFalse(look.showsMark.value)
    }
}
