package ca.traintimes.app.alerts

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.support.AlertFixtures
import ca.traintimes.app.support.FakeAlertServer
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.FakePermissions
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.alerts.AlertServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bell and its capsule (the iPhone's `AlertBellModelTests`, D71, D72, D95, D157). */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertBellModelTest {
    private val analytics = RecordingAnalytics.install()
    private val haptics = FakeHaptics()
    private val server = FakeAlertServer()
    private val permissions = FakePermissions()
    private val route = AlertFixtures.route
    private val trip = AlertFixtures.trip("0732")

    @After
    fun tearDown() = Analytics.reset()

    private fun TestScope.bells(scope: CoroutineScope = backgroundScope): AlertBellModel =
        AlertFixtures.bells(AlertFixtures.rules(scope, server, permissions), scope, haptics)

    private val feels get() = haptics.played.map { it.first }

    @Test
    fun aTapTurnsTheTrainOnWithRailJointAndOffersRepeat() = runTest {
        val bells = bells()
        bells.tapNow(trip, route)
        assertEquals(BellFace.ON, bells.bell(trip, route))
        assertEquals(AlertRule.Kind.THIS_TRIP, server.saved.single().kind)
        assertEquals(listOf(HapticFeel.RAIL_JOINT), feels)
        val capsule = bells.state.value.capsule!!
        assertEquals(AlertBellModel.Kind.On, capsule.kind)
        assertTrue(capsule.hasAction)
        assertEquals(1, bells.state.value.enabledCount)
    }

    @Test
    fun aSecondTapTurnsItOffAndUndoBringsItBack() = runTest {
        val bells = bells()
        bells.tapNow(trip, route)
        bells.tapNow(trip, route)
        runCurrent()
        assertEquals(BellFace.OFF, bells.bell(trip, route))
        assertEquals(AlertBellModel.Kind.Off, bells.state.value.capsule?.kind)
        assertEquals(listOf(HapticFeel.RAIL_JOINT, HapticFeel.TAP), feels)
        assertEquals(1, server.deleted.size)
        assertEquals("bell", analytics.events.first { it.name == "alert_removed" }.properties["source"])
        bells.undo().join()
        assertEquals(BellFace.ON, bells.bell(trip, route))
    }

    @Test
    fun repeatGrowsIntoTheDayPanelAndEachDayIsSaved() = runTest {
        val bells = bells()
        bells.tapNow(trip, route)
        bells.repeatTapped()
        runCurrent()
        assertEquals(listOf(1, 2, 3, 4, 5), bells.state.value.capsule?.panelDays)
        assertEquals(listOf(1, 2, 3, 4, 5), bells.rules.rules.single().weekdays)
        bells.toggleDay(5)
        runCurrent()
        assertEquals(listOf(1, 2, 3, 4), bells.rules.rules.single().weekdays)
        assertEquals(HapticFeel.TICK, feels.last())
        bells.closePanel()
        assertNull(bells.state.value.capsule)
    }

    @Test
    fun theFirstTapAsksAndroidAndAYesTurnsTheTrainOn() = runTest {
        permissions.current = NotificationPermission.NOT_ASKED
        val bells = bells()
        bells.tapNow(trip, route)
        assertEquals(1, permissions.asked)
        assertEquals(BellFace.ON, bells.bell(trip, route))
        assertEquals("allowed", analytics.events.first { it.name == "notification_permission" }.properties["result"])
    }

    @Test
    fun theRidersOwnNoShakesTheBellAndShowsTurnOn() = runTest {
        permissions.current = NotificationPermission.NOT_ASKED
        permissions.answer = NotificationPermission.OFF
        val bells = bells()
        bells.tapNow(trip, route)
        assertTrue(server.saved.isEmpty())
        assertEquals(BellFace.OFF, bells.bell(trip, route))
        assertEquals(AlertBellModel.Kind.NotificationsOff, bells.state.value.capsule?.kind)
        assertEquals(1, bells.state.value.shakes[trip.key])
        assertEquals(listOf(HapticFeel.WARNING), feels)
        assertNull(bells.state.value.sheet)
    }

    @Test
    fun notificationsOffFromBeforeRaisesTheSheetAndTheBellTurnsOnBackFromSettings() = runTest {
        permissions.current = NotificationPermission.OFF
        val bells = bells()
        bells.tapNow(trip, route)
        assertTrue(server.saved.isEmpty())
        val sheet = bells.state.value.sheet!!
        assertEquals(false, sheet.unanswered)
        bells.closeNotificationsSheet(NotificationsSheetAnswer.SETTINGS, NotificationsSheetSource.SCHEDULE)
        assertNull(bells.state.value.sheet)
        assertEquals("settings", analytics.events.last().properties["answer"])
        permissions.current = NotificationPermission.ALLOWED
        bells.cameBack().join()
        assertEquals(BellFace.ON, bells.bell(trip, route))
    }

    @Test
    fun aFailedSaveKeepsNothingAndTryAgainTurnsItOn() = runTest {
        server.fails = true
        val bells = bells()
        bells.tapNow(trip, route)
        assertTrue(bells.rules.rules.isEmpty())
        assertEquals(AlertBellModel.Kind.Failed(AlertBellModel.Failure.TURN_ON), bells.state.value.capsule?.kind)
        assertEquals(listOf(HapticFeel.FAIL), feels)
        server.fails = false
        bells.tryAgain().join()
        assertEquals(BellFace.ON, bells.bell(trip, route))
    }

    @Test
    fun aSlowSavePlaysTheWaitTap() = runTest {
        val slow = object : AlertServer by server {
            override suspend fun save(rule: AlertRule, installation: String) {
                delay(400)
                server.save(rule, installation)
            }
        }
        val bells = AlertFixtures.bells(AlertRules(slow, { AlertFixtures.TOKEN }, permissions, backgroundScope), backgroundScope, haptics)
        bells.tapNow(trip, route)
        assertEquals(listOf(HapticFeel.WAIT, HapticFeel.RAIL_JOINT), feels)
    }

    @Test
    fun removeDropsTheAlertWithUndo() = runTest {
        val bells = bells()
        bells.tapNow(trip, route)
        val rule = bells.rules.rules.single()
        bells.remove(rule, trip, route)
        runCurrent()
        assertTrue(bells.rules.rules.isEmpty())
        assertEquals(AlertBellModel.Kind.Removed, bells.state.value.capsule?.kind)
        assertEquals(HapticFeel.DROP, feels.last())
        bells.undo().join()
        assertEquals(listOf(rule.id), bells.rules.rules.map { it.id })
    }
}
