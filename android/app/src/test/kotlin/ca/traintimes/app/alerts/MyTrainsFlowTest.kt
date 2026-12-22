package ca.traintimes.app.alerts

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.app.AppModel
import ca.traintimes.app.app.Tab
import ca.traintimes.app.app.TrainTimesApp
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.schedule.DismissedNotices
import ca.traintimes.app.schedule.ScheduleViewModel
import ca.traintimes.app.support.AlertFixtures
import ca.traintimes.app.support.FakeAlertServer
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.FakePermissions
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.welcome.LaunchPace
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.app.welcome.WelcomeViewModel
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.schedule.GoNetworkStations
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * My trains walked on the fixtures (the iPhone's `AlertBellTests` and `AlertsTabTests`): the 7:32's bell on Schedule
 * keeps it with Rail joint and the capsule, the My trains tab lists it, and See trains goes back to Schedule.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class MyTrainsFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val haptics = FakeHaptics()
    private val analytics = RecordingAnalytics.install()
    private val server = FakeAlertServer()
    private val trip = AlertFixtures.trip("0732")

    @After
    fun tearDown() = Analytics.reset()

    private fun launch(): Pair<AppModel, AlertsViewModel> {
        val clock = ScheduleFixtures.clock()
        val repository = ScheduleFixtures.repository()
        val app = AppModel(RouteStore(null), haptics, RecentRoutes(null)).apply { setFirstRoute(ScheduleFixtures.route) }
        val schedule = ScheduleViewModel(app, repository, GoNetworkStations, DismissedNotices(null), clock, haptics)
        val scope = MainScope()
        val rules = AlertFixtures.rules(scope, server, FakePermissions())
        val alerts = AlertFixtures.tab(rules, AlertFixtures.bells(rules, scope, haptics), clock, repository, haptics)
        compose.setContent {
            TrainTimesTheme {
                CompositionLocalProvider(LocalHaptics provides haptics, LocalPlaysLaunchMotion provides false) {
                    TrainTimesApp(
                        app = app,
                        welcome = WelcomeViewModel(clock, haptics),
                        schedule = schedule,
                        pace = LaunchPace(null),
                        coldStart = false,
                        alerts = alerts,
                    )
                }
            }
        }
        return app to alerts
    }

    @Test
    fun aBellKeepsTheTrainAndMyTrainsListsIt() {
        val (app, alerts) = launch()
        compose.onNodeWithTag("schedule.bell.${trip.key.tripId}").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("alert.capsule").assertIsDisplayed()
        assertEquals(AlertRule.Kind.THIS_TRIP, server.saved.single().kind)
        assertTrue(alerts.rules.isAlerted(trip, AlertFixtures.route))
        assertEquals(HapticFeel.RAIL_JOINT, haptics.played.last().first)

        compose.onNodeWithTag("tab.alerts").performClick()
        compose.onNodeWithTag("alerts.card.${trip.key.tripId}").assertIsDisplayed()
        assertEquals(Tab.ALERTS, app.tab.value)

        compose.onNodeWithTag("alerts.seeTrains").performClick()
        compose.onNodeWithTag("schedule.from").assertIsDisplayed()
        assertEquals(Tab.SCHEDULE, app.tab.value)
        assertEquals(listOf(AnalyticsScreen.SCHEDULE, AnalyticsScreen.ALERTS, AnalyticsScreen.SCHEDULE), analytics.screens)
        assertTrue(analytics.events.any { it.name == "alert_shown_in_schedule" })
    }

    @Test
    fun schedulesTabTappedAgainGoesBackToNow() {
        launch()
        compose.onNodeWithTag("tab.schedule").performClick()
        assertEquals("tab", analytics.events.single { it.name == "back_to_now" }.properties["source"])
        assertEquals(HapticFeel.TICK, haptics.played.last().first)
    }
}
