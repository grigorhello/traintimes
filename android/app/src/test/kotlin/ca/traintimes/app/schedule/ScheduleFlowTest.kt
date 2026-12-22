package ca.traintimes.app.schedule

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.app.AppModel
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.FakeScheduleRepository
import ca.traintimes.app.support.MORNING
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.station
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.schedule.GoNetworkStations
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Schedule's header walked (TT-303's UI test): pick a station in the picker, swap the route, change the day. */
@RunWith(RobolectricTestRunner::class)
// The reference phone's size (a Pixel 9), so step 1's "Search stations" is on screen as there.
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class ScheduleFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val haptics = FakeHaptics()
    private val analytics = RecordingAnalytics.install()

    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun pickARouteSwapItAndChangeTheDay() {
        val lakeshoreWest = GoNetwork.line("LW")!!.line
        val app = AppModel(RouteStore(null), haptics).apply { setFirstRoute(Route(station("OA"), GoNetwork.union, lakeshoreWest)) }
        val model = ScheduleViewModel(app, FakeScheduleRepository(), GoNetworkStations, DismissedNotices(null), MORNING, haptics)
        haptics.played.clear()
        analytics.events.clear()
        compose.setContent {
            TrainTimesTheme {
                CompositionLocalProvider(LocalHaptics provides haptics, LocalPlaysLaunchMotion provides false) {
                    ScheduleScreen(model, now = { MORNING.now() })
                }
            }
        }

        // The To row opens the picker on To; a search and the keyboard's Search pick Port Credit.
        compose.onNodeWithTag("schedule.to").performClick()
        compose.onNodeWithTag("stations.panel").assertIsDisplayed()
        compose.onNodeWithTag("schedule.to").performTextInput("port")
        compose.onNodeWithTag("schedule.to").performImeAction()
        compose.waitUntil(5_000) { app.route.value?.to?.id == "PO" }
        compose.onNodeWithTag("schedule.to").assertTextContains("Port Credit GO")

        compose.onNodeWithTag("schedule.swap").performClick()
        compose.onNodeWithTag("schedule.from").assertTextContains("Port Credit GO")
        assertEquals("OA", app.route.value?.to?.id)

        compose.onNodeWithTag("schedule.day.1").performClick()
        compose.waitForIdle()
        assertEquals(1, model.state.value.offset(model.state.value.selectedDay))

        assertEquals(listOf("route_set", "route_swapped", "day_changed"), analytics.events.map { it.name })
        assertEquals(mapOf("from" to "OA", "to" to "PO", "is_first" to false, "line" to "LW"), analytics.events[0].properties)
        // Tap as the row opens the picker, the swap's Tap as its names land, Tick on the day.
        assertEquals(
            listOf(HapticFeel.TAP to 0L, HapticFeel.TAP to 310L, HapticFeel.TICK to 0L),
            haptics.played,
        )
    }
}
