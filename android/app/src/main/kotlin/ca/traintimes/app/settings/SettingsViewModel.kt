package ca.traintimes.app.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ca.traintimes.app.alerts.AlertRules
import ca.traintimes.app.alerts.NotificationPermission
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.app.TestingSettings
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.app.feedback.FeedbackNudge
import ca.traintimes.app.livecard.LockCardSwitch
import ca.traintimes.app.rating.RatingPrompt
import ca.traintimes.app.schedule.FirstTrainStrip
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GoTime
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.schedule.DemoTrains
import ca.traintimes.shared.schedule.MockLive
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** A page outside the app that Settings opens, under its `settings_link_opened` name. */
enum class SettingsLink(val key: String) {
    RATE("rate"),
    PRIVACY("privacy"),
    SCHEDULE_DATA("schedule_data"),
    /** The app's notification settings in Android's Settings (the iPhone's `ios_notifications`). */
    NOTIFICATIONS("android_notifications"),
}

/** Settings › Testing › Mock time's quick choices, on the chosen date (the iPhone's `MockTimePreset`). */
enum class MockTimePreset(val hour: Int, val minute: Int, val tag: String) {
    EARLY(5, 0, "settings.mockTime.early"),
    LATE(23, 45, "settings.mockTime.late"),
    DAY_CHANGE(23, 58, "settings.mockTime.dayChange"),
}

/**
 * The Settings tab (the iPhone's `SettingsViewModel`, TT-105, D48, redesigned by TT-262, D134), as far as Android has
 * come (TT-307): Notifications, Send feedback, the foot's links, and Settings › Testing (Demo trains, Live data, Mock
 * time, the Haptics page and the Feedback animation) in debug builds only. Of the four features' rows only the Lock
 * Screen card's so far (TT-310, D172: [lockCard], with its page); each other comes with its ticket.
 */
class SettingsViewModel(
    private val rules: AlertRules,
    /** Settings › Testing; never shown when not [TestingSettings.enabled], as in a release build. */
    private val testing: TestingSettings,
    private val nudge: FeedbackNudge,
    private val haptics: HapticPlaying,
    /** The app's clock, Mock time in it: Mock time starts from the moment the app shows. */
    private val clock: AppClock,
    /** "1.0" and "1", for the foot. */
    val version: String,
    val build: String,
    /** The real clock, for when Mock time was set. */
    private val realClock: AppClock = SystemClock,
    /** The Lock Screen card's switch (TT-310); null shows no row. */
    private val lockCard: LockCardSwitch? = null,
    /** Settings › Testing's demo departure card (TT-310); null shows no row. */
    private val demoCard: (suspend () -> Unit)? = null,
    /** Settings › Testing › First train strip (TT-311); null shows no row. */
    private val firstTrain: FirstTrainStrip? = null,
    /** Settings › Testing › Rating prompt (TT-311); null shows no row. */
    private val rating: RatingPrompt? = null,
    /** Settings › Testing › Demo ride (TT-314): plays the demo ride over Schedule; null shows no rows. */
    private val demoRide: (() -> Unit)? = null,
) : ViewModel() {
    enum class Page { MAIN, TESTING, HAPTICS, LOCK_CARD }

    data class State(
        val page: Page = Page.MAIN,
        val permission: NotificationPermission = NotificationPermission.NOT_ASKED,
        /** Switched-on alerts that cannot reach the rider while notifications are off. */
        val switchedOn: Int = 0,
        val showsTesting: Boolean = false,
        val demoTrains: DemoTrains = DemoTrains.OFF,
        val mockLive: MockLive = MockLive.OFF,
        /** The moment Mock time pretends it was when chosen; null while it is off. */
        val mockTimeStart: Instant? = null,
        /** The Feedback animation plays on the next still Schedule. */
        val nudgeQueued: Boolean = false,
        /** The Lock Screen card is on (D136); null where the app has no card. */
        val lockCardOn: Boolean? = null,
        val hasDemoCard: Boolean = false,
        /** The first train strip shows on the next ready Schedule; null without the row. */
        val firstTrainQueued: Boolean? = null,
        /** The rating prompt asks on the next still Schedule; null without the row. */
        val ratingQueued: Boolean? = null,
        /** Demo ride › Arrives late is on (D155); null without the Demo ride rows. */
        val demoLate: Boolean? = null,
    ) {
        /** The My trains card on the page: notifications off and a switched-on alert they cannot reach (D58). */
        val warnsNotificationsOff: Boolean get() = permission == NotificationPermission.OFF && switchedOn > 0

        /** Anything on the Testing page is on: the row turns amber and Reset appears. */
        val isTestingActive: Boolean get() = demoTrains != DemoTrains.OFF || mockLive != MockLive.OFF || mockTimeStart != null
    }

    private val _state = MutableStateFlow(read(State()))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            rules.snapshot.collect { snapshot ->
                val today = ServiceDay.containing(clock.now())
                _state.update {
                    it.copy(permission = snapshot.permission ?: NotificationPermission.NOT_ASKED, switchedOn = snapshot.switchedOnCount(today))
                }
            }
        }
    }

    fun open(page: Page) = _state.update { it.copy(page = page) }

    /** The back button or Android's back: Haptics to Testing, Testing and the Lock Screen card's page to the main page. */
    fun back() {
        if (_state.value.page == Page.LOCK_CARD) closeLockCard()
        _state.update { it.copy(page = if (it.page == Page.HAPTICS) Page.TESTING else Page.MAIN) }
    }

    // The Lock Screen card (TT-264, D136; TT-310 on Android): its row opens its page, whose button turns it on or off.

    private var lockCardOpenedAt: Instant? = null
    private var lockCardOutcome: String? = null

    /** The row: the page, counted as `feature_intro_opened` from the row. */
    fun openLockCard() {
        lockCardOpenedAt = realClock.now()
        lockCardOutcome = null
        Analytics.track(AnalyticsEvent.featureIntroOpened(LOCK_CARD, source = "row"))
        open(Page.LOCK_CARD)
    }

    /**
     * Turn on or Turn off: Rail joint on, Tap off (D134); off takes every card away at once, and the server hears it with
     * the registration (`liveActivities`).
     */
    fun tapLockCard() {
        val lockCard = lockCard ?: return
        val on = lockCard.isOff
        lockCard.setOff(!on)
        rules.lockCardChanged()
        haptics.play(if (on) HapticMoment.FEATURE_ON else HapticMoment.FEATURE_OFF)
        Analytics.track(AnalyticsEvent.settingChanged("live_activity", on, fromIntro = true))
        lockCardOutcome = if (on) "turned_on" else "turned_off"
        _state.update(::read)
    }

    /** The page went: `feature_intro_closed`, once per visit. */
    fun closeLockCard() {
        val opened = lockCardOpenedAt ?: return
        lockCardOpenedAt = null
        val seconds = (realClock.now() - opened).inWholeSeconds.toInt()
        Analytics.track(AnalyticsEvent.featureIntroClosed(LOCK_CARD, seconds, lockCardOutcome ?: "back"))
    }

    /** Settings › Testing › Demo departure card: its four moments, a few seconds each. */
    fun playDemoCard() {
        val demoCard = demoCard ?: return
        viewModelScope.launch { demoCard() }
    }

    /** Settings › Testing › Demo ride: the demo ride plays over Schedule. */
    fun playDemoRide() {
        demoRide?.invoke()
    }

    /** Demo ride › Arrives late: the next demo ride reaches Clarkson 18 min late (D155). */
    fun toggleDemoLate() {
        testing.setDemoLate(!testing.demoLate())
        _state.update(::read)
    }

    /** The tab came on screen again: the permission may have changed in Android's Settings. */
    fun appeared() {
        rules.refreshPermission()
        _state.update(::read)
    }

    /**
     * The Notifications row: Android's dialog while the app has never asked (through the alert rules, D41, D57), with Done
     * when it is newly allowed; otherwise the app's notification settings in Android's Settings, through [openSettings].
     */
    fun notificationsTapped(openSettings: () -> Unit) {
        if (_state.value.permission == NotificationPermission.NOT_ASKED) {
            viewModelScope.launch {
                rules.requestPermission()
                if (rules.snapshot.value.permission == NotificationPermission.ALLOWED) haptics.play(HapticMoment.CONFIRMED)
            }
        } else {
            linkOpened(SettingsLink.NOTIFICATIONS)
            openSettings()
        }
    }

    /** One of Settings' links outside the app was opened (`settings_link_opened`). */
    fun linkOpened(link: SettingsLink) = Analytics.track(AnalyticsEvent.settingsLinkOpened(link.key))

    // Testing (TT-158, TT-195, D51, D75): each choice is stored at once; Schedule reads it on its next call.

    /** Delays, Offline and Platform make their own live status, so Live data goes off with them (TT-195). */
    fun setDemoTrains(mode: DemoTrains) {
        testing.setDemoTrains(mode)
        if (mode != DemoTrains.OFF) testing.setMockLive(MockLive.OFF)
        _state.update(::read)
    }

    fun setMockLive(mode: MockLive) {
        testing.setMockLive(mode)
        if (mode != MockLive.OFF) testing.setDemoTrains(DemoTrains.OFF)
        _state.update(::read)
    }

    /** Off pretends nothing; On starts from the app's current time. */
    fun setMockTime(on: Boolean) {
        testing.setMockTime(if (on) clock.now() else null, realClock.now())
        _state.update(::read)
    }

    /** The date or time stepped by [by] from the chosen moment. */
    fun stepMockTime(by: Duration) {
        val start = _state.value.mockTimeStart ?: return
        testing.setMockTime(start + by, realClock.now())
        _state.update(::read)
    }

    /** A quick choice: the chosen date at the preset's time, Toronto time; always a fresh choice, so Midnight replays. */
    fun chooseMockTime(preset: MockTimePreset) {
        val start = _state.value.mockTimeStart ?: clock.now()
        val date = start.toLocalDateTime(GoTime.zone).date
        val moment = LocalDateTime(date, LocalTime(preset.hour, preset.minute)).toInstant(GoTime.zone, TransitionHandler.USE_OFFSET_BEFORE)
        testing.setMockTime(moment, realClock.now())
        _state.update(::read)
    }

    /** Settings › Testing › Feedback animation: the button asks on the next still Schedule. */
    fun playFeedbackNudge() {
        nudge.playOnNextStill()
        _state.update(::read)
    }

    /** Settings › Testing › First train strip: it shows on the next ready Schedule whatever the rule says. */
    fun showFirstTrainStrip() {
        firstTrain?.showForTesting()
        _state.update(::read)
    }

    /** Settings › Testing › Rating prompt: Play's prompt is asked for on the next still Schedule (Play shows it only in an app it installed). */
    fun askForRating() {
        rating?.askOnNextStill()
        _state.update(::read)
    }

    /** Reset: Demo trains, Live data and Mock time off. */
    fun resetTesting() {
        testing.setDemoTrains(DemoTrains.OFF)
        testing.setMockLive(MockLive.OFF)
        testing.setMockTime(null)
        _state.update(::read)
    }

    private fun read(state: State) = state.copy(
        showsTesting = testing.enabled,
        demoTrains = testing.demoTrains(),
        mockLive = testing.mockLive(),
        mockTimeStart = testing.mockTime()?.start,
        nudgeQueued = nudge.isForced,
        lockCardOn = lockCard?.let { !it.isOff },
        hasDemoCard = demoCard != null && testing.enabled,
        firstTrainQueued = firstTrain?.state?.value?.forced,
        ratingQueued = rating?.isForced,
        demoLate = if (demoRide != null && testing.enabled) testing.demoLate() else null,
    )

    companion object {
        /** The Lock Screen card's name in `feature_intro_*` (TT-264). */
        const val LOCK_CARD = "lock_card"
        const val PRIVACY_URL = "https://traintimes.ca/privacy"
        const val DATA_URL = "https://traintimes.ca/data"
        /** The app's Play listing: the Play Store app, else the web page. */
        const val RATE_MARKET = "market://details?id=ca.traintimes.app"
        const val RATE_WEB = "https://play.google.com/store/apps/details?id=ca.traintimes.app"
    }
}
