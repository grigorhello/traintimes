package ca.traintimes.app.schedule

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.TestClock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first train strip (the iPhone's `FirstTrainStripTests`, TT-288, D159): shown once Schedule's cards are in on Today,
 * on at most 5 days, until the first train is saved or "Not now"; never with a train in My trains; its sheet and events.
 */
class FirstTrainStripTest {
    private val analytics = RecordingAnalytics.install()

    /** Sunday Dec 20, 2026, 9:00 AM in Toronto. */
    private val morning = Instant.fromEpochSeconds(1_797_775_200)

    @After
    fun tearDown() = Analytics.reset()

    private fun strip(preferences: MemoryPreferences = MemoryPreferences(), clock: TestClock = TestClock(morning), ready: Boolean = true) =
        FirstTrainStrip(preferences, clock).also { it.setScheduleReady(ready) }

    private fun FirstTrainStrip.shown(hasTrain: Boolean = false) = isShown(hasTrain)

    private fun answered(answer: String) = AnalyticsEvent.firstTrainStripAnswered(answer)

    @Test
    fun showsOnceScheduleIsReady() {
        val strip = strip(ready = false)
        assertFalse("Not before the first cards are in", strip.shown())
        strip.setScheduleReady(true)
        assertTrue(strip.shown())
    }

    @Test
    fun neverWithATrainInMyTrains() {
        assertFalse(strip().shown(hasTrain = true))
    }

    @Test
    fun shownCountsOncePerInstall() {
        val preferences = MemoryPreferences()
        val first = strip(preferences)
        first.stripAppeared(hasTrain = false)
        first.stripAppeared(hasTrain = false)
        strip(preferences).stripAppeared(hasTrain = false)
        assertEquals(listOf(AnalyticsEvent.firstTrainStripShown()), analytics.events)
    }

    @Test
    fun onFiveDaysAtMost() {
        val preferences = MemoryPreferences()
        val clock = TestClock(morning)
        repeat(5) {
            val strip = strip(preferences, clock)
            assertTrue(strip.shown())
            strip.stripAppeared(hasTrain = false)
            strip.stripAppeared(hasTrain = false)
            clock.advance(1.days)
        }
        assertFalse("Not on a sixth day", strip(preferences, clock).shown())
        clock.advance((-1).days)
        assertTrue("Still on the fifth day", strip(preferences, clock).shown())
    }

    @Test
    fun showMeKeepsTheStripAndCountsTheFirstTapOnly() {
        val strip = strip()
        strip.showMe()
        assertTrue(strip.state.value.introOpen)
        strip.closeIntro()
        assertFalse(strip.state.value.introOpen)
        strip.showMe()
        assertTrue("Show me does not answer the strip", strip.shown())
        assertEquals(listOf(answered("show_me")), analytics.events.filter { it.name == "first_train_strip_answered" })
    }

    @Test
    fun notNowClosesItForGood() {
        val preferences = MemoryPreferences()
        val strip = strip(preferences)
        strip.notNow()
        assertFalse(strip.shown())
        assertEquals(listOf(answered("not_now")), analytics.events)
        assertFalse("Not again after a relaunch", strip(preferences).shown())
    }

    @Test
    fun aKeptTrainAnswersItSaved() {
        val strip = strip()
        strip.stripAppeared(hasTrain = false)
        strip.trainKept()
        strip.trainKept()
        assertFalse(strip.shown())
        assertEquals(listOf(AnalyticsEvent.firstTrainStripShown(), answered("saved")), analytics.events)
    }

    /** An install that already has a train never saw the strip: it is answered with nothing sent. */
    @Test
    fun aTrainBeforeTheStripSendsNothing() {
        val strip = strip()
        strip.trainKept()
        assertFalse(strip.shown())
        assertTrue(analytics.events.isEmpty())
    }

    @Test
    fun pickMyTrainClosesTheSheetAndPointsAtTheBell() {
        val strip = strip()
        strip.showMe()
        val before = analytics.events.size
        strip.pickMyTrain()
        assertFalse(strip.state.value.introOpen)
        assertEquals(1, strip.state.value.pickRequest)
        assertTrue("The strip stays until a train is saved", strip.shown())
        assertEquals(
            listOf(AnalyticsEvent.featureIntroClosed("lock_card", seconds = 0, outcome = "pick_my_train")),
            analytics.events.drop(before),
        )
    }

    @Test
    fun theSheetCountsAsAFirstTrainVisit() {
        val strip = strip()
        val before = analytics.events.size + 1
        strip.showMe()
        strip.closeIntro()
        assertEquals("A swipe down leaves Schedule as it was", 0, strip.state.value.pickRequest)
        assertEquals(
            listOf(
                AnalyticsEvent.featureIntroOpened("lock_card", source = "first_train"),
                AnalyticsEvent.featureIntroClosed("lock_card", seconds = 0, outcome = "dismissed"),
            ),
            analytics.events.drop(before),
        )
    }

    @Test
    fun testingShowsItWhateverTheRuleSaysAndCountsNothing() {
        val strip = strip()
        strip.showForTesting()
        assertTrue(strip.isShown(hasTrain = true))
        strip.stripAppeared(hasTrain = true)
        strip.notNow()
        assertFalse(strip.isShown(hasTrain = true))
        assertTrue(analytics.events.isEmpty())
        assertFalse("Nothing of the forced strip is kept", strip.state.value.kept.isAnswered)
    }

    @Test
    fun aChangeToMyTrainsTakesAForcedStripAway() {
        val strip = strip()
        strip.showForTesting()
        strip.alertsChanged()
        assertFalse(strip.isShown(hasTrain = true))
    }

    @Test
    fun noneWhereItDoesNotShow() {
        val strip = FirstTrainStrip(MemoryPreferences(), TestClock(morning), shows = false).also { it.setScheduleReady(true) }
        assertFalse(strip.isShown(hasTrain = false))
    }
}
