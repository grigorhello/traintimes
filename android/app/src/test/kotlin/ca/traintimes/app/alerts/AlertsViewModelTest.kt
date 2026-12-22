package ca.traintimes.app.alerts

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.support.AlertFixtures
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.support.TripDetailsFixtures
import ca.traintimes.shared.alerts.AlertRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The My trains tab (the iPhone's `AlertsViewModelTests`, D129, D133). */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val analytics = RecordingAnalytics.install()
    private val haptics = FakeHaptics()
    private val route = AlertFixtures.route

    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun anEmptyTabSuggestsTheNextThreeTrainsOfSchedulesRoute() = runTest {
        val rules = AlertFixtures.rules(backgroundScope)
        val tab = AlertFixtures.tab(rules, AlertFixtures.bells(rules, backgroundScope))
        tab.load()
        val state = tab.state.value
        assertTrue(state.isEmpty)
        assertEquals(listOf("0732", "0758", "0821").map(TripDetailsFixtures::key), state.suggestions?.departures?.map { it.id })
    }

    @Test
    fun eachAlertShowsItsNextTrainUnderItsRoute() = runTest {
        val rules = AlertFixtures.rules(backgroundScope)
        rules.commit(AlertRule.of("once", AlertRule.Kind.THIS_TRIP, AlertFixtures.trip("0821"), route))
        rules.commit(AlertRule.of("usual", AlertRule.Kind.REPEATING, AlertFixtures.trip("0732"), route, weekdays = listOf(4, 5)))
        val tab = AlertFixtures.tab(rules, AlertFixtures.bells(rules, backgroundScope), clock = ScheduleFixtures.clock(7, 40))
        tab.load()
        val section = tab.state.value.sections.single()
        assertEquals(route.from.id, section.route.from.id)
        val days = section.items.associate { it.id to (it.body as AlertsViewModel.Body.Train).day }
        assertEquals(ScheduleFixtures.day, days["once"])
        assertEquals("today's 7:32 has left: Friday's", ScheduleFixtures.day.adding(1), days["usual"])
        assertNull(tab.state.value.suggestions)
    }

    @Test
    fun seeTrainsLandsOnTheAlertsRouteAndDay() = runTest {
        val rules = AlertFixtures.rules(backgroundScope)
        rules.commit(AlertRule.of("once", AlertRule.Kind.THIS_TRIP, AlertFixtures.trip("0821"), route))
        val tab = AlertFixtures.tab(rules, AlertFixtures.bells(rules, backgroundScope), haptics = haptics)
        tab.load()
        val jump = tab.seeTrains(tab.state.value.sections.single().items.single())
        assertEquals(AlertsViewModel.Jump(route, ScheduleFixtures.day, TripDetailsFixtures.key("0821")), jump)
        assertEquals(listOf(HapticFeel.TICK), haptics.played.map { it.first })
        val event = analytics.events.last()
        assertEquals("alert_shown_in_schedule", event.name)
        assertEquals(mapOf("is_today" to true, "route_changed" to false, "is_on" to true), event.properties)
    }

    @Test
    fun aCardOpensTripDetailsWithItsAlert() = runTest {
        val rules = AlertFixtures.rules(backgroundScope)
        rules.commit(AlertRule.of("once", AlertRule.Kind.THIS_TRIP, AlertFixtures.trip("0821"), route))
        val tab = AlertFixtures.tab(rules, AlertFixtures.bells(rules, backgroundScope))
        tab.load()
        tab.open(tab.state.value.sections.single().items.single())
        assertEquals(AlertsViewModel.Opened(TripDetailsFixtures.key("0821"), route, "once"), tab.state.value.opened)
        assertEquals("alerts", analytics.events.last().properties["source"])
        tab.closeTrip()
        assertEquals(listOf(AnalyticsScreen.TRIP_DETAILS, AnalyticsScreen.ALERTS), analytics.screens)
    }

    @Test
    fun theBellSwitchesTheAlertOffAndOnKeepingIt() = runTest {
        val rules = AlertFixtures.rules(backgroundScope)
        rules.commit(AlertRule.of("usual", AlertRule.Kind.REPEATING, AlertFixtures.trip("0821"), route, weekdays = listOf(4)))
        val tab = AlertFixtures.tab(rules, AlertFixtures.bells(rules, backgroundScope, haptics))
        tab.load()
        tab.tapBell(tab.state.value.sections.single().items.single())
        runCurrent()
        assertTrue(rules.rules.single().paused)
        tab.load()
        tab.tapBell(tab.state.value.sections.single().items.single())
        runCurrent()
        assertEquals(false, rules.rules.single().paused)
        assertEquals(listOf(HapticFeel.TAP, HapticFeel.RAIL_JOINT), haptics.played.map { it.first })
    }

    @Test
    fun aOneDayAlertWhoseTrainHasLongLeftIsHiddenNotDeleted() = runTest {
        val rules = AlertFixtures.rules(backgroundScope)
        rules.commit(AlertRule.of("once", AlertRule.Kind.THIS_TRIP, AlertFixtures.trip("0732"), route))
        val tab = AlertFixtures.tab(rules, AlertFixtures.bells(rules, backgroundScope), clock = ScheduleFixtures.clock(9, 40))
        tab.load()
        assertTrue(tab.state.value.isEmpty)
        assertEquals(1, rules.rules.size)
    }
}
