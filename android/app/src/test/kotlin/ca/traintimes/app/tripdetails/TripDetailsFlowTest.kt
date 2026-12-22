package ca.traintimes.app.tripdetails

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.schedule.ScheduleScreen
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.FakeMaps
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Trip details walked from Schedule (TT-305's UI test): a card's tap opens the 7:32's sheet, the fold opens the stops
 * between with a Tick, Directions opens the maps app with a Tap, and close takes the sheet away with a Tap.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class TripDetailsFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val haptics = FakeHaptics()
    private val maps = FakeMaps()
    private val analytics = RecordingAnalytics.install()

    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun aCardOpensItsTripAndCloseTakesItAway() {
        val clock = ScheduleFixtures.clock()
        val repository = ScheduleFixtures.repository()
        val model = ScheduleFixtures.model(repository, clock, haptics)
        haptics.played.clear()
        compose.setContent {
            TrainTimesTheme {
                CompositionLocalProvider(LocalHaptics provides haptics, LocalPlaysLaunchMotion provides false) {
                    ScheduleScreen(
                        model,
                        now = { ScheduleFixtures.at(7, 21) },
                        tripDetails = { key, route -> TripDetailsViewModel(key, route, repository, clock, haptics, maps, model.boardingShown) },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("schedule.card.LW-0732-20261105").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("trip.title").assertIsDisplayed()
        compose.onNodeWithTag("trip.departure").assertIsDisplayed()
        assertEquals(AnalyticsScreen.TRIP_DETAILS, analytics.screens.last())

        // Folded, Port Credit is one of the stops between; the fold opens them with a Tick.
        haptics.played.clear()
        compose.onNodeWithTag("trip.stopsBetween").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("trip.stop.PO").assertIsDisplayed()
        assertEquals(listOf(HapticFeel.TICK), haptics.played.map { it.first })
        assertEquals("trip_stops_toggled", analytics.events.last().name)

        haptics.played.clear()
        compose.onNodeWithTag("trip.directions").performClick()
        assertEquals("Oakville GO", maps.opened.single().first)
        assertEquals(listOf(HapticFeel.TAP), haptics.played.map { it.first })

        haptics.played.clear()
        compose.onNodeWithTag("trip.close").performClick()
        compose.waitForIdle()
        assertNull(model.state.value.openedTrip)
        assertEquals(listOf(HapticFeel.TAP), haptics.played.map { it.first })
        assertEquals(AnalyticsScreen.SCHEDULE, analytics.screens.last())
    }
}
