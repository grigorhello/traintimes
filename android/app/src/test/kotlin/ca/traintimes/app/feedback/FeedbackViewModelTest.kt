package ca.traintimes.app.feedback

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.alerts.AlertServerException
import ca.traintimes.shared.feedback.FeedbackKind
import ca.traintimes.shared.feedback.FeedbackMessage
import ca.traintimes.shared.feedback.FeedbackSending
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The feedback sheet's model (the iPhone's `FeedbackViewModelTests`, TT-202, D85). */
class FeedbackViewModelTest {
    private class FakeSender : FeedbackSending {
        val sent = mutableListOf<FeedbackMessage>()
        var fails = false

        override suspend fun send(message: FeedbackMessage) {
            if (fails) throw AlertServerException.Status(503)
            sent += message
        }
    }

    private val sender = FakeSender()
    private val haptics = FakeHaptics()
    private val model = FeedbackViewModel(sender, FeedbackContext("1.0 (1)", "Google Pixel 9", "Android 16"), haptics)
    private lateinit var analytics: RecordingAnalytics

    @Before
    fun setUp() {
        analytics = RecordingAnalytics.install()
    }

    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun aQuestionGoesTrimmedWithTheAppAndPhoneAndSaysThanks() = runTest {
        model.setKind(FeedbackKind.QUESTION)
        model.setMessage("  Is the 7:32 express?  ")
        model.setEmail(" rider@example.ca ")
        assertTrue(model.state.value.canSend)
        assertTrue(model.state.value.expectsReply)
        model.send()
        assertEquals(
            FeedbackMessage(FeedbackKind.QUESTION, "Is the 7:32 express?", "rider@example.ca", "1.0 (1)", "Google Pixel 9", "Android 16"),
            sender.sent.single(),
        )
        assertEquals(FeedbackViewModel.Phase.SENT, model.state.value.phase)
        assertEquals(HapticFeel.DONE, haptics.played.single().first)
        val event = analytics.events.single()
        assertEquals("feedback_sent", event.name)
        assertEquals(mapOf("kind" to "question", "with_email" to true), event.properties)
    }

    @Test
    fun aFailureCanBeTriedAgain() = runTest {
        model.setMessage("The 8:21 was full")
        sender.fails = true
        model.send()
        assertEquals(FeedbackViewModel.Phase.FAILED, model.state.value.phase)
        assertEquals(HapticFeel.FAIL, haptics.played.single().first)
        assertTrue(analytics.events.isEmpty())
        assertTrue(model.state.value.canSend)
        sender.fails = false
        model.send()
        assertEquals(FeedbackViewModel.Phase.SENT, model.state.value.phase)
        assertEquals(null, sender.sent.single().email)
        assertEquals(mapOf("kind" to "feedback", "with_email" to false), analytics.events.single().properties)
    }

    @Test
    fun nothingGoesWithoutWordsOrWithABadEmail() = runTest {
        assertFalse(model.state.value.canSend)
        model.setMessage("   ")
        assertFalse(model.state.value.canSend)
        model.setMessage("Thanks")
        model.setEmail("rider@")
        assertFalse(model.state.value.canSend)
        model.send()
        assertTrue(sender.sent.isEmpty())
        model.setKind(FeedbackKind.FEEDBACK)
        model.setEmail("rider@example.ca")
        assertFalse(model.state.value.expectsReply)
    }

    @Test
    fun theMessageStopsAtTheServersLength() {
        model.setMessage("a".repeat(2_100))
        assertEquals(2_000, model.state.value.message.length)
    }
}
