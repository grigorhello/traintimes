package ca.traintimes.app.welcome

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.MORNING
import ca.traintimes.app.support.RecordingAnalytics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The first launch walked on the fixtures (TT-302's UI test, the iPhone's `FirstLaunchTests`): the welcome, a line, a
 * station, and Schedule's place with the route; the welcome's events and feels on the way. At rest, as the iPhone's
 * fixture runs draw it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WelcomeFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val haptics = FakeHaptics()
    private val analytics = RecordingAnalytics.install()

    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun aLineThenAStationSetsTheFirstRoute() {
        val app = AppModel(RouteStore(null), haptics)
        compose.setContent {
            TrainTimesTheme {
                CompositionLocalProvider(LocalHaptics provides haptics, LocalPlaysLaunchMotion provides false) {
                    TrainTimesApp(app = app, welcome = WelcomeViewModel(MORNING, haptics), pace = LaunchPace(null), coldStart = true)
                }
            }
        }

        compose.onNodeWithTag("welcome.title").assertIsDisplayed()
        compose.onNodeWithTag("welcome.choose").performClick()
        compose.onNodeWithText("Which GO line\nis yours?").assertIsDisplayed()
        compose.onNodeWithTag("welcome.line.LW").performClick()
        compose.onNodeWithTag("welcome.lineName").assertIsDisplayed()
        // Before noon: Union is the To station, the rider's own the From.
        compose.onNodeWithText("Your station").assertIsDisplayed()
        compose.onNodeWithTag("welcome.station.OA").performScrollTo().performClick()

        compose.onNodeWithTag("schedule.route").assertIsDisplayed()
        compose.onNodeWithText("Oakville GO to Union Station GO").assertIsDisplayed()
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
        val app = AppModel(RouteStore(null), haptics)
        compose.setContent {
            TrainTimesTheme {
                CompositionLocalProvider(LocalHaptics provides haptics, LocalPlaysLaunchMotion provides false) {
                    TrainTimesApp(app = app, welcome = WelcomeViewModel(MORNING, haptics), pace = LaunchPace(null), coldStart = true)
                }
            }
        }
        compose.onNodeWithTag("welcome.choose").performClick()
        compose.onNodeWithTag("welcome.line.KI").performClick()
        compose.onNodeWithTag("welcome.close").performClick()
        compose.onNodeWithTag("welcome.line.KI").assertIsDisplayed()
        compose.onNodeWithTag("welcome.home").performClick()
        compose.onNodeWithTag("welcome.choose").assertIsDisplayed()
        assertEquals(listOf(HapticFeel.TAP, HapticFeel.TICK, HapticFeel.TAP, HapticFeel.TAP), haptics.played.map { it.first })
    }
}
