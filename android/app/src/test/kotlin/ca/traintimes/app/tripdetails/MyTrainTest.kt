package ca.traintimes.app.tripdetails

import ca.traintimes.app.alerts.AlertBellModel
import ca.traintimes.app.alerts.AlertRules
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.support.AlertFixtures
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.support.TripDetailsFixtures
import ca.traintimes.shared.alerts.AlertRule
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trip details' My trains (the iPhone's `TripDetailsMyTrainTests`, TT-274, D142): Add, the My train sheet, Remove. */
@OptIn(ExperimentalCoroutinesApi::class)
class MyTrainTest {
    private val analytics = RecordingAnalytics.install()
    private val haptics = FakeHaptics()

    @After
    fun tearDown() = Analytics.reset()

    private fun TestScope.page(time: String = "0821", clock: Int = 7, minute: Int = 21, alertId: String? = null): Pair<TripDetailsViewModel, AlertBellModel> {
        val rules = AlertFixtures.rules(backgroundScope)
        val bells = AlertFixtures.bells(rules, backgroundScope, haptics)
        return TripDetailsFixtures.model(
            key = TripDetailsFixtures.key(time),
            clock = ScheduleFixtures.clock(clock, minute),
            haptics = haptics,
            bells = bells,
            alertId = alertId,
        ) to bells
    }

    private fun TripDetailsViewModel.control(bells: AlertBellModel) = myTrainControl(state.value, bells.rules.snapshot.value, bells.state.value)

    @Test
    fun addKeepsTheTrainAndOpensTheMyTrainSheet() = runTest {
        val (page, bells) = page()
        assertEquals(TripDetailsViewModel.MyTrainControl.Add, page.control(bells))
        page.addToMyTrains()
        runCurrent()
        val saved = page.control(bells) as TripDetailsViewModel.MyTrainControl.Saved
        assertEquals(AlertRule.Kind.THIS_TRIP, saved.rule.kind)
        assertFalse(saved.isOff)
        assertTrue(page.state.value.myTrainOpen)
        assertEquals(HapticFeel.RAIL_JOINT, haptics.played.last().first)
        val opened = analytics.events.last()
        assertEquals("my_train_sheet_opened", opened.name)
        assertEquals(mapOf("source" to "add", "form" to "button", "repeats" to false), opened.properties)
    }

    @Test
    fun aDayCircleMakesItARepeatAlert() = runTest {
        val (page, bells) = page()
        page.addToMyTrains()
        runCurrent()
        page.tapMyTrainDay(5)
        runCurrent()
        val saved = page.control(bells) as TripDetailsViewModel.MyTrainControl.Saved
        assertEquals(listOf(4, 5), saved.days)
        assertEquals(AlertRule.Kind.REPEATING, bells.rules.rules.single().kind)
    }

    @Test
    fun removeTakesItOutWithUndoInThePage() = runTest {
        val (page, bells) = page()
        page.addToMyTrains()
        runCurrent()
        page.removeAlert()
        runCurrent()
        assertTrue(bells.rules.rules.isEmpty())
        assertFalse(page.state.value.myTrainOpen)
        val capsule = bells.state.value.capsule!!
        assertEquals(AlertBellModel.Kind.Removed, capsule.kind)
        assertTrue(capsule.showsInTripDetails)
        assertEquals("trip_details", analytics.events.last { it.name == "alert_removed" }.properties["source"])
    }

    @Test
    fun aSwitchedOffTrainTurnsOnFromTheSheet() = runTest {
        val (page, bells) = page()
        page.addToMyTrains()
        runCurrent()
        val rule = bells.rules.rules.single()
        bells.rules.commit(rule.copy(paused = true))
        assertTrue((page.control(bells) as TripDetailsViewModel.MyTrainControl.Saved).isOff)
        page.turnMyTrainOn()
        runCurrent()
        assertFalse(bells.rules.rules.single().paused)
    }

    @Test
    fun noButtonOnceATrainNotInMyTrainsHasLeft() = runTest {
        val (page, bells) = page(time = "0732", clock = 7, minute = 40)
        assertNull(page.control(bells))
    }

    @Test
    fun withoutBellsThePageHasNoMyTrains() {
        val page = TripDetailsFixtures.model()
        assertNull(page.myTrainControl(page.state.value, AlertRules.Snapshot(), AlertBellModel.State()))
    }
}
