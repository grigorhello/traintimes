package ca.traintimes.app.feedback

import android.content.Context
import android.os.Build
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.shared.feedback.FeedbackKind
import ca.traintimes.shared.feedback.FeedbackMessage
import ca.traintimes.shared.feedback.FeedbackSending
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The app version ("1.0 (1)"), the phone's model and the Android version, attached to every message. */
data class FeedbackContext(val appVersion: String, val device: String, val osVersion: String) {
    companion object {
        fun of(context: Context): FeedbackContext {
            val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            val version = info?.versionName.orEmpty()
            val build = info?.longVersionCode?.toString().orEmpty()
            return FeedbackContext(
                appVersion = (if (build.isEmpty()) version else "$version ($build)").take(40),
                device = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(40),
                osVersion = "Android ${Build.VERSION.RELEASE}".take(20),
            )
        }
    }
}

/**
 * The feedback sheet (the iPhone's `FeedbackViewModel`, TT-202, D85): Feedback or Question, the message, an optional
 * reply email, then Send. The app version, the phone's model and the Android version go with it, nothing else. One per
 * sheet.
 */
class FeedbackViewModel(
    private val sender: FeedbackSending,
    private val context: FeedbackContext,
    /** Done when it arrived, Fail when it could not send (D100). */
    private val haptics: HapticPlaying,
) {
    enum class Phase { EDITING, SENDING, SENT, FAILED }

    data class State(
        val kind: FeedbackKind = FeedbackKind.FEEDBACK,
        val message: String = "",
        val email: String = "",
        val phase: Phase = Phase.EDITING,
    ) {
        val isEmailValid: Boolean get() = FeedbackMessage.isEmailValid(email)

        val canSend: Boolean get() = message.isNotBlank() && isEmailValid && (phase == Phase.EDITING || phase == Phase.FAILED)

        /** Whether the thanks says a reply will come: a question with an email. */
        val expectsReply: Boolean get() = kind == FeedbackKind.QUESTION && email.isNotBlank()
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun setKind(kind: FeedbackKind) = _state.update { it.copy(kind = kind) }

    /** Capped at [FeedbackMessage.MAX_LENGTH] characters, as the server takes it. */
    fun setMessage(message: String) = _state.update { it.copy(message = message.take(FeedbackMessage.MAX_LENGTH)) }

    fun setEmail(email: String) = _state.update { it.copy(email = email) }

    suspend fun send() {
        val current = _state.value
        if (!current.canSend) return
        _state.update { it.copy(phase = Phase.SENDING) }
        val email = current.email.trim()
        val outgoing = FeedbackMessage(
            kind = current.kind,
            message = current.message.trim(),
            email = email.ifEmpty { null },
            appVersion = context.appVersion,
            device = context.device,
            osVersion = context.osVersion,
        )
        try {
            sender.send(outgoing)
            _state.update { it.copy(phase = Phase.SENT) }
            haptics.play(HapticMoment.CONFIRMED)
            Analytics.track(AnalyticsEvent.feedbackSent(outgoing.kind.key, withEmail = outgoing.email != null))
        } catch (cancelled: CancellationException) {
            _state.update { it.copy(phase = Phase.EDITING) }
            throw cancelled
        } catch (_: Exception) {
            _state.update { it.copy(phase = Phase.FAILED) }
            haptics.play(HapticFeel.FAIL)
        }
    }

    companion object {
        const val SUPPORT_EMAIL = "support@traintimes.ca"
    }
}
