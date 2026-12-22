package ca.traintimes.app.feedback

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.shared.models.AppClock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** When the Feedback button asks (the iPhone's `FeedbackNudgeTests`, TT-228, D112, TT-252, D128). */
class FeedbackNudgeTest {
    private val preferences = MemoryPreferences()
    private val clock = ScheduleFixtures.clock()
    private lateinit var analytics: RecordingAnalytics

    @Before
    fun setUp() {
        analytics = RecordingAnalytics.install()
    }

    @After
    fun tearDown() = Analytics.reset()

    private fun nudge(playsByItself: Boolean = true) = FeedbackNudge(preferences, clock, playsByItself)

    private fun shown() = analytics.events.filter { it.name == "feedback_nudge_shown" }.map { it.properties["count"] to it.properties["reason"] }

    @Test
    fun itAsksAfterAStillMomentThenEveryTwoMinutes() {
        val nudge = nudge()
        val still = clock.now()
        assertEquals(still + 1500.milliseconds, nudge.nextPlay(still))
        clock.advance(1499.milliseconds)
        assertFalse(nudge.isDue(still))
        clock.advance(1.milliseconds)
        assertTrue(nudge.isDue(still))
        nudge.play()
        assertEquals(1, nudge.playRequest.value)
        assertEquals(clock.now() + 2.minutes, nudge.nextPlay(still))
        clock.advance(2.minutes)
        nudge.play()
        assertEquals(2, nudge.showings)
        assertEquals(listOf(1 to "open", 2 to "repeat"), shown())
    }

    @Test
    fun aTouchStartsTheWaitAgain() {
        val nudge = nudge()
        val started = clock.now()
        clock.advance(1.seconds)
        nudge.touched()
        assertEquals(clock.now(), nudge.stillSince(started))
        clock.advance(1.seconds)
        assertFalse(nudge.isDue(nudge.stillSince(started)))
        clock.advance(500.milliseconds)
        assertTrue(nudge.isDue(nudge.stillSince(started)))
    }

    @Test
    fun aReturnFromTheBackgroundIsANewOpen() {
        val nudge = nudge()
        nudge.play()
        nudge.wentToBackground()
        clock.advance(10.seconds)
        nudge.cameToForeground()
        val still = clock.now()
        assertEquals(still + 1500.milliseconds, nudge.nextPlay(still))
        nudge.play()
        assertEquals(listOf(1 to "open", 2 to "open"), shown())
    }

    @Test
    fun testingMakesItAskWhereItWouldNot() {
        val nudge = nudge(playsByItself = false)
        assertNull(nudge.nextPlay(clock.now()))
        nudge.playOnNextStill()
        assertTrue(nudge.isForced)
        assertEquals(clock.now() + 1500.milliseconds, nudge.nextPlay(clock.now()))
        nudge.play()
        assertFalse(nudge.isForced)
        assertEquals(listOf(1 to "testing"), shown())
    }

    @Test
    fun offScreenItNeverPlays() {
        Analytics.start(analytics)
        val nudge = nudge()
        nudge.play()
        assertEquals(0, nudge.playRequest.value)
        assertEquals(0, nudge.showings)
        Analytics.sceneChanged(onScreen = true)
        nudge.play()
        assertEquals(1, nudge.playRequest.value)
    }

    @Test
    fun theSheetSaysWhetherItOpenedJustAfterTheButtonAsked() {
        val nudge = nudge()
        nudge.sheetOpened(FeedbackOpenSource.SETTINGS)
        nudge.play()
        clock.advance(30.seconds)
        nudge.sheetOpened(FeedbackOpenSource.SCHEDULE)
        clock.advance(2.minutes)
        nudge.sheetOpened(FeedbackOpenSource.ALERTS_TAB)
        val opened = analytics.events.filter { it.name == "feedback_opened" }.map { it.properties }
        assertEquals(
            listOf(
                mapOf("source" to "settings", "after_nudge" to false, "nudges_seen" to 0),
                mapOf("source" to "schedule", "after_nudge" to true, "nudges_seen" to 1),
                mapOf("source" to "alerts_tab", "after_nudge" to false, "nudges_seen" to 1),
            ),
            opened,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun whileStillItPlaysOnTimeAndAgainTwoMinutesLater() = runTest {
        val start = ScheduleFixtures.at(7, 21)
        val nudge = FeedbackNudge(preferences, AppClock { start + testScheduler.currentTime.milliseconds }, playsByItself = true)
        val job = launch { nudge.playWhileStill() }
        advanceTimeBy(1_499)
        runCurrent()
        assertEquals(0, nudge.playRequest.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, nudge.playRequest.value)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(2, nudge.playRequest.value)
        job.cancel()
    }
}
