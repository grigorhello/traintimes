package ca.traintimes.shared.feedback

import ca.traintimes.shared.alerts.AlertServerException
import ca.traintimes.shared.alerts.HttpReply
import ca.traintimes.shared.alerts.HttpSend
import ca.traintimes.shared.feedback.FeedbackKind
import ca.traintimes.shared.feedback.FeedbackMessage
import ca.traintimes.shared.feedback.HttpFeedbackSender
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** The feedback message as the alert server's `POST /v1/feedback` takes it (TT-307; the iPhone's `FeedbackTests`). */
class FeedbackTest {
    private val message = FeedbackMessage(FeedbackKind.QUESTION, "Is the 7:32 express?", null, "1.0 (1)", "Google Pixel 9", "Android 16")

    @Test
    fun postsTheServersFieldsWithNoEmptyEmail() = runTest {
        val sent = mutableListOf<Triple<String, String, String?>>()
        val sender = HttpFeedbackSender(HttpSend { method, url, body -> sent += Triple(method, url, body); HttpReply(204, "") })
        sender.send(message)
        assertEquals("POST", sent.single().first)
        assertEquals("https://alerts.traintimes.ca/v1/feedback", sent.single().second)
        assertEquals(
            """{"kind":"question","message":"Is the 7:32 express?","appVersion":"1.0 (1)","device":"Google Pixel 9","osVersion":"Android 16"}""",
            sent.single().third,
        )
        assertTrue(HttpFeedbackSender.body(message.copy(email = "a@b.ca")).contains(""""email":"a@b.ca""""))
    }

    @Test
    fun aRefusalThrows() = runTest {
        val sender = HttpFeedbackSender(HttpSend { _, _, _ -> HttpReply(429, "busy") })
        assertFailsWith<AlertServerException.Status> { sender.send(message) }
    }

    @Test
    fun theEmailRule() {
        assertTrue(FeedbackMessage.isEmailValid(""))
        assertTrue(FeedbackMessage.isEmailValid(" rider@example.ca "))
        assertFalse(FeedbackMessage.isEmailValid("rider@example"))
        assertFalse(FeedbackMessage.isEmailValid("rider example@x.ca"))
        assertFalse(FeedbackMessage.isEmailValid("a@b@c.ca"))
        assertFalse(FeedbackMessage.isEmailValid("@example.ca"))
        assertFalse(FeedbackMessage.isEmailValid("rider@.ca"))
    }
}
