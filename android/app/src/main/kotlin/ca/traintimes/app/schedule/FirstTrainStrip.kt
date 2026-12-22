package ca.traintimes.app.schedule

import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import ca.traintimes.app.analytics.Analytics
import androidx.compose.runtime.staticCompositionLocalOf
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.ServiceDay
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The first train strip (the iPhone's `FirstTrainStrip`, TT-288, D159; TT-311 on Android): a new rider sees their trains
 * first, then one strip under Schedule's day strip, "Got a usual train?", leads to the first saved train, which puts the
 * countdown and the platform on the Lock Screen. It shows once Schedule's cards have arrived on Today
 * ([State.scheduleReady]), on at most [DAYS] different days, until the first train is saved or "Not now"; never for an
 * install that already has a train in My trains. "Show me" opens the sheet and does not answer the strip; the sheet's
 * "Pick my train" bumps [State.pickRequest], and Schedule goes back to Now and points at the next train's bell. One per app.
 */
class FirstTrainStrip(
    private val preferences: SharedPreferences,
    private val clock: AppClock,
    /** False never shows it (screenshots of Schedule alone). */
    private val shows: Boolean = true,
) {
    /** What is kept on device. */
    data class Kept(
        /** Saved a first train, or "Not now": the strip never shows again. */
        val isAnswered: Boolean = false,
        /** The calendar days the strip was on screen ("2026-12-20"), at most [DAYS]. */
        val days: Set<String> = emptySet(),
        /** `first_train_strip_shown` went (once per install). */
        val reportedShown: Boolean = false,
        /** `first_train_strip_answered` `show_me` went (the first tap only). */
        val reportedShowMe: Boolean = false,
    )

    data class State(
        val kept: Kept,
        /** Schedule shows its cards on Today, its arrival over: set by Schedule. */
        val scheduleReady: Boolean = false,
        /** Settings › Testing › First train strip: shown on the next ready Schedule whatever the rule says. */
        val forced: Boolean = false,
        /** "Show me"'s sheet is up. */
        val introOpen: Boolean = false,
        /** Bumped by "Pick my train": Schedule goes back to Now and the next train's bell pops. */
        val pickRequest: Int = 0,
    )

    private val _state = MutableStateFlow(State(read()))
    val state: StateFlow<State> = _state.asStateFlow()
    private var introOpenedAt: Instant? = null
    private var introOutcome = "dismissed"

    /** In Schedule's strip slot: Schedule ready on Today, not answered, no train in My trains ([hasTrain]), on one of its days. */
    fun isShown(hasTrain: Boolean, state: State = _state.value): Boolean {
        if (!shows || !state.scheduleReady) return false
        if (state.forced) return true
        if (state.kept.isAnswered || hasTrain) return false
        return state.kept.days.size < DAYS || today() in state.kept.days
    }

    /** Schedule's cards are in on Today with the arrival over (or it showed another day, or nothing yet). */
    fun setScheduleReady(ready: Boolean) = _state.update { it.copy(scheduleReady = ready) }

    // The strip

    /**
     * The strip is on screen: today counts as one of its days, and `first_train_strip_shown` goes once per install. Only
     * while the app is on screen (D154), so a strip nobody saw counts when seen.
     */
    fun stripAppeared(hasTrain: Boolean) {
        val state = _state.value
        if (!isShown(hasTrain, state) || state.forced || !Analytics.isOnScreen) return
        var kept = state.kept
        kept = kept.copy(days = kept.days + today())
        if (!kept.reportedShown) {
            kept = kept.copy(reportedShown = true)
            Analytics.track(AnalyticsEvent.firstTrainStripShown())
        }
        save(kept)
    }

    /** "Show me" (its Tap played): the sheet. The strip stays until a save, "Not now" or its days, so it can open again. */
    fun showMe() {
        val state = _state.value
        if (!state.forced && !state.kept.reportedShowMe) {
            save(state.kept.copy(reportedShowMe = true))
            Analytics.track(AnalyticsEvent.firstTrainStripAnswered("show_me"))
        }
        introOpenedAt = clock.now()
        introOutcome = "dismissed"
        Analytics.track(AnalyticsEvent.featureIntroOpened(LOCK_CARD, source = "first_train"))
        _state.update { it.copy(introOpen = true) }
    }

    /** "Not now" (its Tap played): the strip goes for good; a forced one only goes. */
    fun notNow() {
        val state = _state.value
        if (state.forced) return _state.update { it.copy(forced = false) }
        if (state.kept.isAnswered) return
        save(state.kept.copy(isAnswered = true))
        Analytics.track(AnalyticsEvent.firstTrainStripAnswered("not_now"))
    }

    /**
     * A train in My trains was kept by the server (at launch and on each change): the strip goes for good, answered
     * `saved` if it had shown. An install that already had one when this came is answered with nothing sent.
     */
    fun trainKept() {
        val kept = _state.value.kept
        if (kept.isAnswered) return
        save(kept.copy(isAnswered = true))
        if (kept.days.isNotEmpty()) Analytics.track(AnalyticsEvent.firstTrainStripAnswered("saved"))
    }

    /** My trains changed: a forced strip goes. */
    fun alertsChanged() = _state.update { it.copy(forced = false) }

    // The sheet

    /**
     * "Pick my train" (its own Tap): the sheet closes, `feature_intro_closed` says `pick_my_train`, and Schedule goes back
     * to Now and points at the next train's bell.
     */
    fun pickMyTrain() {
        if (!_state.value.introOpen) return
        introOutcome = "pick_my_train"
        closeIntro()
        _state.update { it.copy(pickRequest = it.pickRequest + 1) }
    }

    /** The sheet went (Android's back, a swipe down, a tap above it): Schedule stays as it was. */
    fun closeIntro() {
        val opened = introOpenedAt ?: return
        introOpenedAt = null
        val seconds = (clock.now() - opened).inWholeSeconds.toInt()
        Analytics.track(AnalyticsEvent.featureIntroClosed(LOCK_CARD, seconds, introOutcome))
        _state.update { it.copy(introOpen = false) }
    }

    // Testing

    /** Settings › Testing › First train strip: nothing of it is kept or counted. */
    fun showForTesting() = _state.update { it.copy(forced = true) }

    private fun today(): String = ServiceDay.calendarDayContaining(clock.now()).toString()

    private fun read() = Kept(
        isAnswered = preferences.getBoolean(KEY_ANSWERED, false),
        days = preferences.getStringSet(KEY_DAYS, null).orEmpty(),
        reportedShown = preferences.getBoolean(KEY_SHOWN, false),
        reportedShowMe = preferences.getBoolean(KEY_SHOW_ME, false),
    )

    private fun save(kept: Kept) {
        preferences.edit()
            .putBoolean(KEY_ANSWERED, kept.isAnswered)
            .putStringSet(KEY_DAYS, kept.days)
            .putBoolean(KEY_SHOWN, kept.reportedShown)
            .putBoolean(KEY_SHOW_ME, kept.reportedShowMe)
            .apply()
        _state.update { it.copy(kept = kept) }
    }

    companion object {
        /** On at most this many different days. */
        const val DAYS = 5

        /** After "Pick my train" the next train's bell pops this long after the sheet starts to go. */
        const val HINT_DELAY_MS = 400L

        /** The sheet is the Lock Screen card's intro (`feature_intro_*`, source `first_train`). */
        const val LOCK_CARD = "lock_card"

        const val KEY_ANSWERED = "firstTrain.answered"
        const val KEY_DAYS = "firstTrain.days"
        const val KEY_SHOWN = "firstTrain.reportedShown"
        const val KEY_SHOW_ME = "firstTrain.reportedShowMe"
    }
}

/** The first train strip, one per app (the iPhone's `\.firstTrainStrip`); null in screenshots of Schedule alone. */
val LocalFirstTrainStrip = staticCompositionLocalOf<FirstTrainStrip?> { null }
