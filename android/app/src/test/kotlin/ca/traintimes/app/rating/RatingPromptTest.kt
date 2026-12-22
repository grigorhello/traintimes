package ca.traintimes.app.rating

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.TestClock
import ca.traintimes.shared.feedback.FeedbackKind
import ca.traintimes.shared.feedback.FeedbackMessage
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.RatingMoment
import ca.traintimes.shared.rules.RatingScreen
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rating prompt's store (the iPhone's `RatingPromptTests`, TT-287, D153): days of use count once a day across a
 * relaunch, it asks once per version and once in 120 days, feedback quiets it, and Testing forces one uncounted.
 */
class RatingPromptTest {
    private val analytics = RecordingAnalytics.install()
    private val preferences = MemoryPreferences()

    /** Noon on Thursday, Nov 19, 2026, in Toronto. */
    private val start = Instant.fromEpochSeconds(1_795_107_600)
    private val clock = TestClock(start)

    @After
    fun tearDown() = Analytics.reset()

    private fun prompt(version: String = "1.0.1", asksByItself: Boolean = true) = RatingPrompt(preferences, clock, version, asksByItself)

    private fun screen(myTrains: List<TrainStatus> = listOf(TrainStatus.OnTime)) = RatingScreen(true, Freshness.Live(clock.now), myTrains)

    /** The app opened on [days] different days, from the background each time. */
    private fun use(prompt: RatingPrompt, days: Int) {
        repeat(days) { index ->
            if (index > 0) clock.advance(1.days)
            prompt.wentToBackground()
            prompt.opened()
        }
    }

    @Test
    fun daysOfUseCountOncePerDayAcrossARelaunch() {
        val first = prompt()
        first.opened()
        first.opened()
        clock.advance(60.minutes)
        first.opened()
        assertEquals(1, first.daysUsed)
        clock.advance(1.days)
        val relaunched = prompt()
        relaunched.opened()
        assertEquals(2, relaunched.daysUsed)
    }

    @Test
    fun asksOncePerVersionAcrossARelaunch() {
        val first = prompt()
        use(first, days = 3)
        assertEquals(RatingMoment.MY_TRAIN, first.ask(screen()))
        assertEquals(AnalyticsEvent.ratingPromptRequested("my_train", daysUsed = 3, rides = 0), analytics.events.last())
        assertNull(first.ask(screen()))

        // The same version never asks again; a new one waits out the 120 days.
        clock.advance(200.days)
        val sameVersion = prompt()
        sameVersion.opened()
        assertNull(sameVersion.ask(screen()))
        clock.now = start + 2.days + 30.days
        val newVersion = prompt(version = "1.1")
        newVersion.opened()
        assertFalse(newVersion.mayAsk)
        assertNull(newVersion.ask(screen()))
        clock.now = start + 2.days + 121.days
        val later = prompt(version = "1.1")
        later.opened()
        assertEquals(RatingMoment.MY_TRAIN, later.ask(screen()))
        assertEquals(2, analytics.events.count { it.name == "rating_prompt_requested" })
    }

    @Test
    fun neverWhileAMyTrainIsLate() {
        val prompt = prompt()
        use(prompt, days = 3)
        assertNull(prompt.ask(screen(listOf(TrainStatus.Delayed(6, clock.now)))))
        assertTrue(analytics.events.isEmpty())
    }

    @Test
    fun sentFeedbackQuietsItForFourteenDays() {
        val prompt = prompt()
        use(prompt, days = 3)
        runBlocking { RatingNotingFeedbackSender({}, prompt).send(message()) }
        clock.advance(13.days)
        assertFalse(prompt.mayAsk)
        clock.advance(2.days)
        assertTrue(prompt.mayAsk)
    }

    @Test
    fun feedbackThatFailedDoesNotCount() {
        val prompt = prompt()
        use(prompt, days = 3)
        val result = runCatching { runBlocking { RatingNotingFeedbackSender({ error("offline") }, prompt).send(message()) } }
        assertTrue(result.isFailure)
        assertTrue(prompt.mayAsk)
    }

    @Test
    fun testingAsksOnceWhateverTheRuleSaysAndIsNotCounted() {
        val prompt = prompt(asksByItself = false)
        prompt.askOnNextStill()
        assertTrue(prompt.mayAsk)
        assertEquals(RatingMoment.TESTING, prompt.ask(screen(emptyList())))
        assertEquals(AnalyticsEvent.ratingPromptRequested("testing", daysUsed = 0, rides = 0), analytics.events.single())
        assertFalse(prompt.isForced)
        assertNull("Not recorded as an ask", prompt.history.askedVersion)
        assertNull(prompt.ask(screen()))
    }

    private fun message() = FeedbackMessage(kind = FeedbackKind.FEEDBACK, message = "Hi", email = null, appVersion = "1.0.1", device = "Pixel 9", osVersion = "16")
}
