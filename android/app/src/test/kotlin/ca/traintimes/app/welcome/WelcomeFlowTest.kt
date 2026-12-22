package ca.traintimes.app.welcome

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.app.AppModel
import ca.traintimes.app.app.TrainTimesApp
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.schedule.DismissedNotices
import ca.traintimes.app.schedule.ScheduleViewModel
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.FakeScheduleRepository
import ca.traintimes.app.support.MORNING
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.schedule.GoNetworkStations
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The first launch walked on the fixtures (TT-302's UI test, the iPhone's `FirstLaunchTests`): the welcome, a line, a
 * station, and Schedule with the route; the welcome's events and feels on the way; and "Search stations" (TT-303). At
 * rest, as the iPhone's fixture runs draw it.
 */
@RunWith(RobolectricTestRunner::class)
// The reference phone's size (a Pixel 9), so step 1's "Search stations" is on screen as there.
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class WelcomeFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val haptics = FakeHaptics()
    private val analytics = RecordingAnalytics.install()

    @After
    fun tearDown() = Analytics.reset()

    private fun launch(): AppModel {
        val app = AppModel(RouteStore(null), haptics)
        val schedule = ScheduleViewModel(app, FakeScheduleRepository(), GoNetworkStations, DismissedNotices(null), MORNING, haptics)
        compose.setContent {
            TrainTimesTheme {
                CompositionLocalProvider(LocalHaptics provides haptics, LocalPlaysLaunchMotion provides false) {
                    TrainTimesApp(app = app, welcome = WelcomeViewModel(MORNING, haptics), schedule = schedule, pace = LaunchPace(null), coldStart = true)
                }
            }
        }
        return app
    }

    @Test
    fun aLineThenAStationSetsTheFirstRoute() {
        val app = launch()

        compose.onNodeWithTag("welcome.title").assertIsDisplayed()
        compose.onNodeWithTag("welcome.choose").performClick()
        compose.onNodeWithText("Which GO line\nis yours?").assertIsDisplayed()
        compose.onNodeWithTag("welcome.line.LW").performClick()
        compose.onNodeWithTag("welcome.lineName").assertIsDisplayed()
        // Before noon: Union is the To station, the rider's own the From.
        compose.onNodeWithText("Your station").assertIsDisplayed()
        compose.onNodeWithTag("welcome.station.OA").performScrollTo().performClick()

        compose.onNodeWithTag("schedule.from").assertTextContains("Oakville GO")
        compose.onNodeWithTag("schedule.to").assertTextContains("Union Station GO")
        assertEquals("OA", app.route.value?.from?.id)

        assertEquals(listOf(AnalyticsScreen.WELCOME, AnalyticsScreen.SCHEDULE), analytics.screens)
        val routeSet = analytics.events.single { it.name == "route_set" }
        assertEquals(mapOf("from" to "OA", "to" to "UN", "is_first" to true, "line" to "LW"), routeSet.properties)
        // Tap on the button, Tick on the line, Rail joint as the route lands; the station's row is silent itself.
        assertEquals(
            listOf(HapticFeel.TAP to 0L, HapticFeel.TICK to 0L, HapticFeel.RAIL_JOINT to 260L),
            haptics.played,
        )
    }

    @Test
    fun theXGoesBackToTheLinesAndTheNameToTheWelcome() {
        launch()
        compose.onNodeWithTag("welcome.choose").performClick()
        compose.onNodeWithTag("welcome.line.KI").performClick()
        compose.onNodeWithTag("welcome.close").performClick()
        compose.onNodeWithTag("welcome.line.KI").assertIsDisplayed()
        compose.onNodeWithTag("welcome.home").performClick()
        compose.onNodeWithTag("welcome.choose").assertIsDisplayed()
        assertEquals(listOf(HapticFeel.TAP, HapticFeel.TICK, HapticFeel.TAP, HapticFeel.TAP), haptics.played.map { it.first })
    }

    @Test
    fun searchStationsTypesBothStationsThenShowTrains() {
        val app = launch()
        compose.onNodeWithTag("welcome.choose").performClick()
        compose.onNodeWithTag("welcome.search").performClick()
        compose.onNodeWithTag("route.title").assertIsDisplayed()

        compose.onNodeWithTag("route.from").performClick()
        compose.onNodeWithTag("stations.panel").assertIsDisplayed()
        compose.onNodeWithTag("route.from").performTextInput("oakv")
        compose.onNodeWithTag("route.from").performImeAction()
        // From picked with To empty moves on to To.
        compose.onNodeWithTag("route.to").performTextInput("union")
        compose.onNodeWithTag("route.to").performImeAction()
        compose.onNodeWithTag("route.showTrains").performClick()

        compose.onNodeWithTag("schedule.from").assertTextContains("Oakville GO")
        assertEquals("UN", app.route.value?.to?.id)
        assertEquals("LW", app.route.value?.line?.id)
        assertEquals(listOf(AnalyticsScreen.WELCOME, AnalyticsScreen.ROUTE_FORM, AnalyticsScreen.SCHEDULE), analytics.screens)
        assertEquals(true, analytics.events.single { it.name == "route_set" }.properties["is_first"])
    }

    @Test
    fun aNameInStepTwoOpensTheSearchWithUnionKept() {
        launch()
        compose.onNodeWithTag("welcome.choose").performClick()
        compose.onNodeWithTag("welcome.line.LW").performClick()
        compose.onNodeWithTag("welcome.from").performClick()
        compose.onNodeWithTag("stations.panel").assertIsDisplayed()
        compose.onNodeWithTag("route.to").assertTextContains("Union Station GO")
    }
}
