package ca.traintimes.app.feedback

import android.content.SharedPreferences
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.shared.models.AppClock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive

/** Where the feedback sheet was opened (the iPhone's `FeedbackOpenSource`, TT-228, TT-252). */
enum class FeedbackOpenSource(val key: String) {
    /** Schedule's Feedback button. */
    SCHEDULE("schedule"),
    /** Settings › Send feedback. */
    SETTINGS("settings"),
    /** The Feedback button on the My trains title. */
    ALERTS_TAB("alerts_tab"),
    /** The Feedback button on the Settings title. */
    SETTINGS_TAB("settings_tab"),
}

/** Why the button played, for `feedback_nudge_shown` (TT-252). */
enum class FeedbackNudgeReason(val key: String) { OPEN("open"), REPEAT("repeat"), TESTING("testing") }

/**
 * When the Feedback button asks (the iPhone's `FeedbackNudge`, TT-228, D112, revised by TT-252, D128): the bubble draws a
 * question mark and goes back, so riders notice it. One per app. It plays on every app open (a cold start or any return
 * to the foreground) once the screen has been still for [STILLNESS_MS], then again every [REPEAT_EVERY_MS] while it stays
 * still, counted from the last play. Settings › Testing › Feedback animation ([playOnNextStill]) makes it play on the next
 * still screen where it would not play by itself.
 */
class FeedbackNudge(
    private val preferences: SharedPreferences,
    private val clock: AppClock,
    /** False in previews and tests: it then plays only when forced. */
    private val playsByItself: Boolean,
) {
    private val _playRequest = MutableStateFlow(0)
    /** Bumped each time the button should play; the button plays on each change. */
    val playRequest: StateFlow<Int> = _playRequest.asStateFlow()

    private var playedThisOpen = false
    private var playedAt: Instant? = null
    private var isAway = false
    /** The last touch on the screen: the wait counts from it. Read by nothing on screen, so a drag never redraws. */
    private var touchedAt: Instant? = null

    /** Times it has played on this install. */
    val showings: Int get() = preferences.getInt(KEY_COUNT, 0)

    /** Settings › Testing asked for it on the next still screen. */
    val isForced: Boolean get() = preferences.getBoolean(KEY_FORCED, false)

    /**
     * When the button plays if the screen stays still from [stillSince] on; null when it does not play at all. The first
     * play of an app open, and a forced one, come [STILLNESS_MS] after the screen became still; later ones
     * [REPEAT_EVERY_MS] after the last play, and never sooner than [STILLNESS_MS] after the screen became still.
     */
    fun nextPlay(stillSince: Instant): Instant? {
        val settled = stillSince + STILLNESS_MS.milliseconds
        if (isForced) return settled
        if (!playsByItself) return null
        val last = playedAt
        if (!playedThisOpen || last == null) return settled
        return maxOf(settled, last + REPEAT_EVERY_MS.milliseconds)
    }

    /** Whether a screen still since [stillSince] should play now. */
    fun isDue(stillSince: Instant): Boolean = nextPlay(stillSince)?.let { it <= clock.now() } ?: false

    /**
     * Plays whenever due for as long as the caller's coroutine lives, from now as the moment the screen became still:
     * Schedule, or the My trains or Settings tab with nothing over it. Cancel it when the screen stops being still.
     */
    suspend fun playWhileStill() {
        val started = clock.now()
        while (currentCoroutineContext().isActive) {
            val since = stillSince(started)
            val at = nextPlay(since) ?: return
            val wait = at - clock.now()
            if (wait.isPositive()) delay(wait)
            if (!isDue(stillSince(started))) continue
            // Off screen nothing plays (TT-285): look again a moment later, never at once, so the loop never spins.
            if (!Analytics.isOnScreen) {
                delay(STILLNESS_MS)
                continue
            }
            play()
        }
    }

    /** The wait ran out on a still screen: the button plays. Only a showing on screen counts (TT-285). */
    fun play() {
        if (!Analytics.isOnScreen) return
        val reason = when {
            isForced -> FeedbackNudgeReason.TESTING
            playedThisOpen -> FeedbackNudgeReason.REPEAT
            else -> FeedbackNudgeReason.OPEN
        }
        val count = showings + 1
        preferences.edit().remove(KEY_FORCED).putInt(KEY_COUNT, count).apply()
        playedThisOpen = true
        playedAt = clock.now()
        _playRequest.value += 1
        Analytics.track(AnalyticsEvent.feedbackNudgeShown(count, reason.key))
    }

    /** The feedback sheet opened, from [source]. */
    fun sheetOpened(source: FeedbackOpenSource) {
        val afterNudge = playedAt?.let { clock.now() - it <= AFTER_NUDGE_WINDOW_MS.milliseconds } ?: false
        Analytics.track(AnalyticsEvent.feedbackOpened(source.key, afterNudge, showings))
    }

    /** A touch on the screen: the wait starts again from now, with nothing redrawn (TT-293, D156). */
    fun touched() {
        touchedAt = clock.now()
    }

    /** When a screen still from [started] became still: the last touch, if one came after. */
    fun stillSince(started: Instant): Instant = touchedAt?.let { maxOf(started, it) } ?: started

    /** Settings › Testing › Feedback animation: it plays on the next still Schedule. */
    fun playOnNextStill() {
        preferences.edit().putBoolean(KEY_FORCED, true).apply()
    }

    fun wentToBackground() {
        isAway = true
    }

    /** Back from the background is a new app open: the button plays again once the screen is still. */
    fun cameToForeground() {
        if (!isAway) return
        isAway = false
        playedThisOpen = false
    }

    companion object {
        /** How long a screen is still before the button plays; a touch or anything over it starts the wait again. */
        const val STILLNESS_MS = 1_500L
        /** Again this long after the last play, on a still screen (Grigor, 2026-11-27: "every 2 minutes"). */
        const val REPEAT_EVERY_MS = 120_000L
        /** A sheet opened this soon after the animation started counts as `after_nudge`. */
        const val AFTER_NUDGE_WINDOW_MS = 60_000L

        const val KEY_COUNT = "feedback.nudge.count"
        const val KEY_FORCED = "feedback.nudge.forced"
    }
}
