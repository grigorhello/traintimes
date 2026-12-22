package ca.traintimes.app.alerts

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.support.AlertFixtures
import ca.traintimes.app.support.FakeAlertServer
import ca.traintimes.app.support.FakePermissions
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.alerts.AlertRuleState
import ca.traintimes.shared.alerts.AlertRuleStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** My trains' store (the iPhone's `AlertRulesTests`): saved through the server, nothing half kept, kept on the phone. */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertRulesTest {
    private val analytics = RecordingAnalytics.install()
    private val route = AlertFixtures.route
    private val trip = AlertFixtures.trip("0732")

    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun aSaveRegistersThePhoneAsAndroidThenSavesTheRule() = runTest {
        val server = FakeAlertServer()
        val rules = AlertFixtures.rules(backgroundScope, server)
        val rule = AlertRule.of(rules.newId(), AlertRule.Kind.THIS_TRIP, trip, route)
        assertTrue(rules.commit(rule))
        assertEquals("android", server.registrations.single().platform)
        assertEquals(AlertFixtures.TOKEN, server.registrations.single().deviceToken)
        assertEquals(listOf(rule), server.saved)
        assertEquals(AlertRuleState.ON, rules.state(rule))
        assertTrue(rules.isAlerted(trip, route))
        assertEquals("alert_saved", analytics.events.single().name)
        assertEquals(true, analytics.events.single().properties["is_new"])
    }

    @Test
    fun theDepartureCardRegistersTheStartTokenAndTheLockScreenCardSwitch() = runTest {
        val server = FakeAlertServer()
        var cardsOn = true
        val rules = AlertRules(server, { AlertFixtures.TOKEN }, FakePermissions(), backgroundScope, cardsOn = { cardsOn })
        // No alerts: nothing to tell the server.
        rules.lockCardChanged()
        runCurrent()
        assertTrue(server.registrations.isEmpty())
        rules.commit(AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip, route))
        assertEquals(AlertFixtures.TOKEN, server.registrations.single().startToken)
        assertEquals(true, server.registrations.single().liveActivities)
        cardsOn = false
        rules.lockCardChanged()
        runCurrent()
        assertEquals(false, server.registrations.last().liveActivities)
        // A card's report, registered again when the server lost the phone.
        rules.report(ca.traintimes.shared.alerts.ActivityReport("t", "20261105", "OA", "UN", removed = true))
        runCurrent()
        assertEquals(true, server.reports.single().removed)
        // Without a card the registration says nothing of either.
        val plain = FakeAlertServer()
        AlertFixtures.rules(backgroundScope, plain).commit(AlertRule.of("b", AlertRule.Kind.THIS_TRIP, trip, route))
        assertNull(plain.registrations.single().startToken)
        assertNull(plain.registrations.single().liveActivities)
    }

    @Test
    fun aNewAlertTheServerCannotTakeIsNotKept() = runTest {
        val server = FakeAlertServer().apply { fails = true }
        val rules = AlertFixtures.rules(backgroundScope, server)
        assertFalse(rules.commit(AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip, route)))
        assertTrue(rules.rules.isEmpty())
        assertTrue(analytics.events.isEmpty())
    }

    @Test
    fun aChangeTheServerCannotTakeGoesBack() = runTest {
        val server = FakeAlertServer()
        val rules = AlertFixtures.rules(backgroundScope, server)
        val rule = AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip, route)
        rules.commit(rule)
        server.fails = true
        assertFalse(rules.commit(rule.copy(paused = true)))
        assertEquals(listOf(rule), rules.rules)
        assertEquals(AlertRuleState.ON, rules.state(rules.rules.single()))
    }

    @Test
    fun anInstallationTheServerLostRegistersAgain() = runTest {
        val server = FakeAlertServer()
        val rules = AlertFixtures.rules(backgroundScope, server)
        rules.commit(AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip, route))
        server.forgetsInstallation = true
        assertTrue(rules.commit(AlertRule.of("b", AlertRule.Kind.THIS_TRIP, AlertFixtures.trip("0821"), route)))
        assertEquals(2, server.registrations.size)
        assertEquals(listOf("a", "b"), server.saved.map { it.id })
    }

    @Test
    fun aRepeatAlertTakesTheOneDayAlertOfItsTrainsPlace() = runTest {
        val server = FakeAlertServer()
        val rules = AlertFixtures.rules(backgroundScope, server)
        rules.commit(AlertRule.of("once", AlertRule.Kind.THIS_TRIP, trip, route))
        rules.commit(AlertRule.of("usual", AlertRule.Kind.REPEATING, trip, route, weekdays = listOf(1, 2, 3, 4, 5)))
        assertEquals("saved under the alert that covers the train", listOf("once"), rules.rules.map { it.id })
        assertEquals(AlertRule.Kind.REPEATING, rules.rules.single().kind)
    }

    @Test
    fun notificationsOffMakesAnOnAlertCrossed() = runTest {
        val permissions = FakePermissions()
        val rules = AlertFixtures.rules(backgroundScope, permissions = permissions)
        val rule = AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip, route)
        rules.commit(rule)
        permissions.current = NotificationPermission.OFF
        rules.refreshPermission()
        assertEquals(AlertRuleState.NOTIFICATIONS_OFF, rules.state(rule))
    }

    @Test
    fun theAskIsCountedOnceAndOnlyWhileAndroidStillAsks() = runTest {
        val permissions = FakePermissions(current = NotificationPermission.NOT_ASKED, answer = NotificationPermission.OFF)
        val rules = AlertFixtures.rules(backgroundScope, permissions = permissions)
        assertEquals(NotificationPermission.OFF, rules.requestPermission())
        assertEquals(NotificationPermission.OFF, rules.requestPermission())
        assertEquals(1, permissions.asked)
        assertEquals(listOf("notification_permission"), analytics.events.map { it.name })
        assertEquals("denied", analytics.events.single().properties["result"])
    }

    @Test
    fun theServersStatesAndAFailedDeleteComeBackOnRefresh() = runTest {
        val server = FakeAlertServer()
        val rules = AlertFixtures.rules(backgroundScope, server)
        rules.commit(AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip, route))
        rules.commit(AlertRule.of("b", AlertRule.Kind.THIS_TRIP, AlertFixtures.trip("0821"), route))
        server.fails = true
        rules.deleteInBackground("b")
        runCurrent()
        assertTrue(server.deleted.isEmpty())
        server.fails = false
        server.statuses = listOf(AlertRuleStatus("a", AlertRuleStatus.State.REVIEW_NEEDED))
        rules.refresh()
        assertEquals(listOf("b"), server.deleted)
        assertEquals(AlertRuleState.REVIEW_NEEDED, rules.state(rules.rules.single()))
    }

    @Test
    fun theRulesAndTheInstallationAreKeptOnThePhone() = runTest {
        val preferences = MemoryPreferences()
        val first = AlertFixtures.rules(backgroundScope, preferences = preferences)
        val rule = AlertRule.of("a", AlertRule.Kind.REPEATING, trip, route, weekdays = listOf(4))
        first.commit(rule)
        val again = AlertFixtures.rules(backgroundScope, preferences = preferences)
        assertEquals(first.installation, again.installation)
        assertEquals(listOf(rule), again.rules)
        assertEquals(AlertRuleState.ON, again.state(rule))
        assertNull(again.permission)
    }
}
