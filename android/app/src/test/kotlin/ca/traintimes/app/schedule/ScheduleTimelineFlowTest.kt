package ca.traintimes.app.schedule

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.support.TestClock
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.schedule.DemoScheduleRepository
import ca.traintimes.shared.schedule.DemoTrains
import ca.traintimes.shared.schedule.FixtureScheduleRepository
import ca.traintimes.shared.schedule.MockTimeClock
import ca.traintimes.shared.schedule.MockTimeSetting
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Schedule's timeline walked on the full-day fixture with Mock time (TT-304's UI test): a train every 30 min from 5:24 AM,
 * Mock time at 2:05 PM. It opens at Now with the 2:24 next and the morning's trains stepped up above, a card's tap opens
 * its trip with a Tap, another day starts at its first train, Today goes back to Now, and Mock time runs on until the
 * 2:24 leaves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class ScheduleTimelineFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val haptics = FakeHaptics()
    private val analytics = RecordingAnalytics.install()

    @After
    fun tearDown() = Analytics.reset()

    private fun tag(time: String) = "schedule.card.LW-$time-20261105"

    @Test
    fun fullDayWithMockTime() {
        // The phone's real clock is a day later; Mock time runs on from 2:05 PM on the fixture day, as Settings sets it.
        val real = TestClock(Instant.fromEpochSeconds(ScheduleFixtures.at(9, 0).epochSeconds + 86_400))
        val setting = MockTimeSetting(start = ScheduleFixtures.at(14, 5), setAt = real.now)
        val clock = MockTimeClock(real, setting = { setting })
        val full = FixtureScheduleRepository(ScheduleFixtures.json, FixtureScheduleRepository.Scenario.FULL_DAY)
        val repository = DemoScheduleRepository(full, clock, mode = { DemoTrains.OFF }, isMockTime = { true })
        val model = ScheduleFixtures.model(repository, clock, haptics)
        haptics.played.clear()
        analytics.events.clear()
        compose.setContent {
            TrainTimesTheme {
                CompositionLocalProvider(LocalHaptics provides haptics, LocalPlaysLaunchMotion provides false) {
                    ScheduleScreen(model, now = { ScheduleFixtures.at(14, 5) })
                }
            }
        }
        compose.waitForIdle()

        // At Now: the 2:24 is next, the morning has left.
        compose.onNodeWithTag(tag("1424")).assertIsDisplayed()
        compose.onNodeWithTag(tag("0524")).assertIsNotDisplayed()
        val state = model.state.value
        assertEquals(TripKey(ScheduleFixtures.day, "LW-1424-20261105"), state.nextDepartureId)
        assertEquals(18, state.cards(TimeFormatter(TimeFormat.TWELVE_HOUR)).count { it.isDeparted })

        compose.onNodeWithTag(tag("1424")).performClick()
        assertEquals(listOf(HapticFeel.TAP), haptics.played.map { it.first })
        assertEquals(listOf(AnalyticsEvent.tripOpened("schedule", isToday = true)), analytics.events)

        // Friday opens at its first train; Today goes back to Now.
        compose.onNodeWithTag("schedule.day.1").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(tag("0524")).assertIsDisplayed()
        compose.onNodeWithTag("schedule.day.0").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(tag("1424")).assertIsDisplayed()

        // Mock time runs on: at 2:24 the train leaves on the minute and steps up.
        real.advance(19.minutes)
        model.tick()
        val cue = model.state.value.cues.departure
        assertTrue(TripKey(ScheduleFixtures.day, "LW-1424-20261105") in cue.departing)
        assertEquals(AnalyticsEvent.trainDeparted("clock", 0), analytics.events.last { it.name == "train_departed" })
    }
}
