package ca.traintimes.shared.feedback

import ca.traintimes.shared.alerts.AlertServerException
import ca.traintimes.shared.alerts.HttpSend
import ca.traintimes.shared.realtime.Relay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What a rider sends from the feedback sheet (the iPhone's `FeedbackKind`, TT-202, D85). */
@Serializable
enum class FeedbackKind(val key: String) {
    @SerialName("feedback") FEEDBACK("feedback"),
    @SerialName("question") QUESTION("question"),
}

/**
 * One message, as `POST /v1/feedback` takes it (the iPhone's `FeedbackMessage`). Nothing personal beyond the optional
 * reply email: the app version, the phone's model and the Android version come along so a report can be matched to a
 * build.
 */
@Serializable
data class FeedbackMessage(
    val kind: FeedbackKind,
    val message: String,
    val email: String? = null,
    val appVersion: String,
    val device: String,
    val osVersion: String,
) {
    companion object {
        /** The server's cap on a message. */
        const val MAX_LENGTH = 2000

        /** Empty, or something that looks like an address: one @, a dot after it, no spaces (the iPhone's rule). */
        fun isEmailValid(email: String): Boolean {
            val trimmed = email.trim()
            if (trimmed.isEmpty()) return true
            val parts = trimmed.split("@")
            return trimmed.length <= 200 && parts.size == 2 && parts[0].isNotEmpty() && parts[1].contains('.') &&
                !parts[1].startsWith('.') && !parts[1].endsWith('.') && !trimmed.contains(' ')
        }
    }
}

/** Where a message goes: the alert server in the app, a fake in tests. */
fun interface FeedbackSending {
    /** Throws when the server did not take it. */
    suspend fun send(message: FeedbackMessage)
}

/** The alert server at alerts.traintimes.ca (D38), which stores the message in its database (the iPhone's `HTTPFeedbackSender`). */
class HttpFeedbackSender(private val http: HttpSend, private val base: String = Relay.PRODUCTION) : FeedbackSending {
    override suspend fun send(message: FeedbackMessage) {
        val reply = http.send("POST", "$base/v1/feedback", body(message))
        if (reply.status !in 200..299) throw AlertServerException.Status(reply.status)
    }

    companion object {
        private val json = Json { explicitNulls = false }

        /** The JSON body `send` posts; tests check it against the server's API. */
        fun body(message: FeedbackMessage): String = json.encodeToString(FeedbackMessage.serializer(), message)
    }
}
