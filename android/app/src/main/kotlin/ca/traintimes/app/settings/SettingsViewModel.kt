package ca.traintimes.app.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ca.traintimes.app.alerts.AlertRules
import ca.traintimes.app.alerts.NotificationPermission
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.app.TestingSettings
import ca.traintimes.app.autoride.AutoRideStore
import ca.traintimes.app.autoride.AutoRideStrip
import ca.traintimes.app.autoride.AutoRideWake
import ca.traintimes.app.wrongtrain.WrongTrainCheckResult
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.app.direction.DemoPlace
import ca.traintimes.app.direction.DirectionLocating
import ca.traintimes.app.direction.DirectionLook
import ca.traintimes.app.direction.DirectionPermission
import ca.traintimes.app.direction.DirectionStore
import ca.traintimes.app.direction.readsOn
import ca.traintimes.app.feedback.FeedbackNudge
import ca.traintimes.app.livecard.LockCardSwitch
import ca.traintimes.app.rating.RatingPrompt
import ca.traintimes.app.schedule.FirstTrainStrip
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GoTime
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.DemoAutoRide
import ca.traintimes.shared.schedule.DemoTrains
import ca.traintimes.shared.schedule.MockLive
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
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
    /** Nearest station first (TT-315, D116): the look's reader, with Demo place over it; null shows no row. */
    private val direction: DirectionLocating? = null,
    private val directionStore: DirectionStore? = null,
    /** The look, for Last look, First-turn intro and the sheet that goes when the setting turns off. */
    private val look: DirectionLook? = null,
    /** Schedule's route: Demo place's two stations. */
    private val route: () -> Route? = { null },
    /** Opens the app's page in Android's Settings, where location and Precise Location are allowed. */
    private val openAppSettings: () -> Unit = {},
    /** Ride starts by itself (TT-316, D177): its store, with [direction] for the location it needs; null shows no row. */
    private val autoRideStore: AutoRideStore? = null,
    /** Its one-time strip, looked at again when the setting changes. */
    private val autoRideStrip: AutoRideStrip? = null,
    /** Settings › Testing › Automatic ride's Play (the demo watch); null shows no rows. */
    private val demoAutoRide: ((DemoAutoRide) -> Unit)? = null,
    /** Settings › Testing › Last check: the demo watch's, else the app's. */
    private val lastChecks: Flow<AutoRideCheck?>? = null,
    /** Settings › Testing › Last wrong train check (TT-317): the app's check; null shows no row. */
    private val lastWrongChecks: Flow<WrongTrainCheckResult?>? = null,
    /** "Also when the app is closed" (TT-318, D179); null shows no switch, as in a build without background location. */
    private val autoRideWake: AutoRideWake? = null,
) : ViewModel() {
    enum class Page { MAIN, TESTING, HAPTICS, LOCK_CARD, NEAREST_STATION, AUTO_RIDE }

    /** A location feature's row (the iPhone's `FeatureState`): On, Off, or allowed by the rider but not by Android. */
    enum class FeatureState { ON, OFF, NEEDS_LOCATION }

    /** Nearest station first's quiet line: where the location stays, or what Android still has to allow. */
    enum class NearestLine { STAYS, NEEDS_LOCATION, NEEDS_PRECISE }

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
        /** Demo ride › Wrong train is on (TT-317, D127); null without the Demo ride rows. */
        val demoWrongTrain: Boolean? = null,
        /** Settings › Testing › Last wrong train check shows. */
        val hasWrongCheck: Boolean = false,
        /** How the last wrong train check ended; null before one did. */
        val lastWrong: WrongTrainCheckResult? = null,
        /** Nearest station first (TT-315); null without the row. */
        val nearestStation: FeatureState? = null,
        val nearestLine: NearestLine = NearestLine.STAYS,
        /** Settings › Testing › Demo place: the station the phone reads as at, of [demoPlaces]; null is Off. */
        val demoPlace: String? = null,
        /** Schedule's two stations, Demo place's choices; empty without a route or the row. */
        val demoPlaces: List<Station> = emptyList(),
        /** Settings › Testing › Last look; null without the look. */
        val lastLook: DirectionLook.LastLook? = null,
        val hasLook: Boolean = false,
        /** Settings › Testing › First-turn intro: the next turn by itself brings the sheet; null without the look. */
        val firstTurnIntroQueued: Boolean? = null,
        /** Ride starts by itself (TT-316); null without the row. */
        val autoRide: FeatureState? = null,
        val autoRideLine: NearestLine = NearestLine.STAYS,
        /** Two Not on it turned it off: its page says so. */
        val autoRideTurnedOff: Boolean = false,
        /** "Also when the app is closed" reads on; null hides the switch (no wakes, or Ride starts by itself off). */
        val autoRideClosed: Boolean? = null,
        /** The app's explanation before Android's ask for location all the time shows (Google Play's prominent disclosure). */
        val closedExplains: Boolean = false,
        /** Settings › Testing › Automatic ride's mode; null without the rows. */
        val demoAutoRide: DemoAutoRide? = null,
        /** Settings › Testing › Last check: how the last watch ended; null before one did. */
        val lastCheck: AutoRideCheck? = null,
    ) {
        /** The My trains card on the page: notifications off and a switched-on alert they cannot reach (D58). */
        val warnsNotificationsOff: Boolean get() = permission == NotificationPermission.OFF && switchedOn > 0

        /** Anything on the Testing page is on: the row turns amber and Reset appears. */
        val isTestingActive: Boolean
            get() = demoTrains != DemoTrains.OFF || mockLive != MockLive.OFF || mockTimeStart != null || demoPlace != null ||
                (demoAutoRide != null && demoAutoRide != DemoAutoRide.OFF)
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
        // Last check moves on its own (the demo plays in seconds).
        lastChecks?.let { checks -> viewModelScope.launch { checks.collect { check -> _state.update { it.copy(lastCheck = check) } } } }
        lastWrongChecks?.let { checks -> viewModelScope.launch { checks.collect { check -> _state.update { it.copy(lastWrong = check) } } } }
    }

    fun open(page: Page) = _state.update { it.copy(page = page) }

    /** The back button or Android's back: Haptics to Testing, Testing and the Lock Screen card's page to the main page. */
    fun back() {
        if (_state.value.page == Page.LOCK_CARD) closeLockCard()
        if (_state.value.page == Page.NEAREST_STATION) closeNearestStation()
        if (_state.value.page == Page.AUTO_RIDE) closeAutoRide()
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

    // Nearest station first (TT-234, TT-262, D116, D134; TT-315 on Android): its row opens its page, whose button turns it
    // on or off with the same rules as the iPhone's switch.

    private var nearestOpenedAt: Instant? = null
    private var nearestOutcome: String? = null

    /** The row: the page, counted as `feature_intro_opened` from the row. */
    fun openNearestStation() {
        nearestOpenedAt = realClock.now()
        nearestOutcome = null
        Analytics.track(AnalyticsEvent.featureIntroOpened(NEAREST_STATION, source = "row"))
        _state.update { read(it).copy(page = Page.NEAREST_STATION) }
    }

    /**
     * Turn on or Turn off (the iPhone's `turn(.nearestStation, on:)` over `tapAutoDirection(_:)`). Off stores the "off".
     * On clears it, then: location never asked shows Android's dialog at once; refused, or Precise Location off, opens the
     * app's page in Android's Settings and the setting stays off. Rail joint when it turned on, Tap off, Warning when
     * Android kept it off. `setting_changed` only when the tap left it changed.
     */
    fun tapNearestStation() {
        val location = direction ?: return
        val store = directionStore ?: return
        val was = location.readsOn(store)
        val on = !was
        if (on) {
            store.isOff = false
            when (location.permission) {
                DirectionPermission.NOT_ASKED -> {
                    viewModelScope.launch {
                        location.requestWhenInUse()
                        nearestSettled(was, on)
                    }
                    return
                }
                DirectionPermission.REFUSED -> openAppSettings()
                DirectionPermission.ALLOWED -> if (!location.isPrecise) openAppSettings()
                DirectionPermission.UNAVAILABLE -> Unit
            }
        } else {
            store.isOff = true
            look?.turnedOffInSettings()
        }
        nearestSettled(was, on)
    }

    private fun nearestSettled(was: Boolean, on: Boolean) {
        val location = direction ?: return
        val store = directionStore ?: return
        val isOn = location.readsOn(store)
        haptics.play(
            when {
                isOn && !was -> HapticMoment.FEATURE_ON
                on && !isOn -> HapticMoment.FEATURE_REFUSED
                else -> HapticMoment.FEATURE_OFF
            },
        )
        if (isOn != was) {
            Analytics.track(AnalyticsEvent.settingChanged("auto_direction", isOn, fromIntro = true))
            nearestOutcome = if (isOn) "turned_on" else "turned_off"
        }
        look?.settingChanged()
        _state.update(::read)
    }

    /** The page went: `feature_intro_closed`, once per visit. */
    fun closeNearestStation() {
        val opened = nearestOpenedAt ?: return
        nearestOpenedAt = null
        val seconds = (realClock.now() - opened).inWholeSeconds.toInt()
        Analytics.track(AnalyticsEvent.featureIntroClosed(NEAREST_STATION, seconds, nearestOutcome ?: "back", stepsSeen = 3))
    }

    // Ride starts by itself (TT-242, TT-243, TT-262, D120, D134; TT-316 on Android, D177): its row opens its page, whose
    // button turns it on or off with the same rules as Nearest station first's.

    private var autoRideOpenedAt: Instant? = null
    private var autoRideOutcome: String? = null

    /** A Testing demo mode is set: Ride starts by itself reads on without location (the demo phone has it). */
    private val demoAutoRideOn: Boolean get() = demoAutoRide != null && testing.demoAutoRide() != DemoAutoRide.OFF

    /** Ride starts by itself reads on: location with Precise Location, or a demo mode, and not turned off. */
    private fun autoRideReadsOn(): Boolean {
        val location = direction ?: return false
        val store = autoRideStore ?: return false
        val allowed = location.permission == DirectionPermission.ALLOWED && location.isPrecise
        return (demoAutoRideOn || allowed) && !store.isOff
    }

    /** The row: the page, counted as `feature_intro_opened` from the row. */
    fun openAutoRide() {
        autoRideOpenedAt = realClock.now()
        autoRideOutcome = null
        Analytics.track(AnalyticsEvent.featureIntroOpened(AUTO_RIDE, source = "row"))
        _state.update { read(it).copy(page = Page.AUTO_RIDE) }
    }

    /**
     * Turn on or Turn off (the iPhone's `tapAutoRide(_:)`): on clears the "off" and the note of two Not on it, then asks
     * Android for location as Nearest station first does (never with a demo mode set); off stores the "off" and answers a
     * due one-time strip. Rail joint on, Tap off, Warning when Android kept it off; `setting_changed` only on a change.
     */
    fun tapAutoRide() {
        val location = direction ?: return
        val store = autoRideStore ?: return
        val was = autoRideReadsOn()
        val on = !was
        if (on) {
            store.turnOn()
            if (!demoAutoRideOn) {
                when (location.permission) {
                    DirectionPermission.NOT_ASKED -> {
                        viewModelScope.launch {
                            location.requestWhenInUse()
                            autoRideSettled(was, on)
                        }
                        return
                    }
                    DirectionPermission.REFUSED -> openAppSettings()
                    DirectionPermission.ALLOWED -> if (!location.isPrecise) openAppSettings()
                    DirectionPermission.UNAVAILABLE -> Unit
                }
            }
        } else {
            store.isOff = true
            if (store.stripDue) store.stripAnswered = true
        }
        autoRideSettled(was, on)
    }

    private fun autoRideSettled(was: Boolean, on: Boolean) {
        val isOn = autoRideReadsOn()
        haptics.play(
            when {
                isOn && !was -> HapticMoment.FEATURE_ON
                on && !isOn -> HapticMoment.FEATURE_REFUSED
                else -> HapticMoment.FEATURE_OFF
            },
        )
        if (isOn != was) {
            Analytics.track(AnalyticsEvent.settingChanged("auto_ride", isOn, fromIntro = true))
            autoRideOutcome = if (isOn) "turned_on" else "turned_off"
        }
        autoRideStrip?.refresh()
        // The wakes follow it: none while it is off (TT-318).
        autoRideWake?.let { wake -> viewModelScope.launch { wake.refresh() } }
        _state.update(::read)
    }

    /**
     * "Also when the app is closed" (the iPhone's `tapAutoRideClosed(_:)`, TT-243; TT-318, D179): on keeps the rider's "on"
     * at once, and with location not allowed all the time the app's explanation shows before Android is asked (Google
     * Play's rule), the switch staying off meanwhile. Off stops the wakes. The switch plays its own Click.
     */
    fun tapAutoRideClosed(on: Boolean) {
        val wake = autoRideWake ?: return
        val was = wake.isOn
        if (on == was) return
        viewModelScope.launch {
            if (on) {
                if (!wake.switchOn()) {
                    _state.update { it.copy(closedExplains = true) }
                    return@launch
                }
            } else {
                wake.turnOff()
            }
            autoRideClosedSettled(was)
        }
    }

    /** The explanation's Continue: Android's ask where it still asks, else the app's location page in Android's Settings. */
    fun continueAutoRideClosed() {
        val wake = autoRideWake ?: return
        // Once: a second tap while the sheet slides away does nothing.
        if (!_state.value.closedExplains) return
        _state.update { it.copy(closedExplains = false) }
        viewModelScope.launch {
            if (wake.canAskBackground) wake.turnOn() else openAppSettings()
            autoRideClosedSettled(was = false)
        }
    }

    /** Not now, a swipe down or a tap outside the explanation: the rider's "on" goes, and the switch stays off. */
    fun dismissAutoRideClosed() {
        val wake = autoRideWake ?: return
        if (!_state.value.closedExplains) return
        _state.update { it.copy(closedExplains = false) }
        viewModelScope.launch {
            wake.turnOff()
            _state.update(::read)
        }
    }

    private fun autoRideClosedSettled(was: Boolean) {
        val isOn = autoRideWake?.isOn ?: false
        if (isOn != was) Analytics.track(AnalyticsEvent.settingChanged(AUTO_RIDE_CLOSED, isOn, fromIntro = true))
        _state.update(::read)
    }

    /** The page went: `feature_intro_closed`, once per visit. */
    fun closeAutoRide() {
        val opened = autoRideOpenedAt ?: return
        autoRideOpenedAt = null
        val seconds = (realClock.now() - opened).inWholeSeconds.toInt()
        Analytics.track(AnalyticsEvent.featureIntroClosed(AUTO_RIDE, seconds, autoRideOutcome ?: "back", stepsSeen = 3))
    }

    /** Settings › Testing › Automatic ride: what the demo phone does; Off stops a demo watch. */
    fun setDemoAutoRide(mode: DemoAutoRide) {
        testing.setDemoAutoRide(mode)
        if (mode == DemoAutoRide.OFF) demoAutoRide?.invoke(DemoAutoRide.OFF)
        autoRideStrip?.refresh()
        _state.update(::read)
    }

    /** Settings › Testing › Automatic ride's Play: the demo train from 5:14 PM, watched on the chosen phone. */
    fun playDemoAutoRide() {
        demoAutoRide?.invoke(testing.demoAutoRide())
        _state.update(::read)
    }

    /** Settings › Testing › Demo place: the phone reads as at one of the route's two stations; null for the real place. */
    fun setDemoPlace(stationId: String?) {
        testing.setDemoPlace(stationId)
        look?.settingChanged()
        _state.update(::read)
    }

    /** Settings › Testing › First-turn intro: the next turn by itself brings the sheet, seen or not. */
    fun showFirstTurnIntro() {
        look?.showIntroNext()
        _state.update(::read)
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

    /** Demo ride › Wrong train: the next demo ride leaves Union at 5:13 PM and warns 10 s in (TT-317, D127). */
    fun toggleDemoWrongTrain() {
        testing.setDemoWrongTrain(!testing.demoWrongTrain())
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

    /** Reset: Demo trains, Live data, Mock time and Demo place off. */
    fun resetTesting() {
        testing.setDemoTrains(DemoTrains.OFF)
        testing.setMockLive(MockLive.OFF)
        testing.setMockTime(null)
        testing.setDemoPlace(null)
        if (testing.demoAutoRide() != DemoAutoRide.OFF) {
            testing.setDemoAutoRide(DemoAutoRide.OFF)
            demoAutoRide?.invoke(DemoAutoRide.OFF)
        }
        look?.settingChanged()
        autoRideStrip?.refresh()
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
        demoWrongTrain = if (demoRide != null && testing.enabled) testing.demoWrongTrain() else null,
        hasWrongCheck = lastWrongChecks != null && testing.enabled,
        nearestStation = nearestState(),
        nearestLine = nearestLine(),
        demoPlace = route().let { DemoPlace.station(it, testing.demoPlace()) },
        demoPlaces = route()?.takeIf { direction != null && testing.enabled }?.let { listOf(it.from, it.to) } ?: emptyList(),
        lastLook = look?.lastLook,
        hasLook = look != null && testing.enabled,
        firstTurnIntroQueued = look?.takeIf { testing.enabled }?.introQueued,
        autoRide = autoRideState(),
        autoRideLine = if (demoAutoRideOn || autoRideState() == FeatureState.ON) NearestLine.STAYS else locationBlock() ?: NearestLine.STAYS,
        autoRideTurnedOff = autoRideStore?.let { it.isOff && it.turnedOffAt != null } ?: false,
        autoRideClosed = autoRideWake?.takeIf { autoRideReadsOn() }?.isOn,
        demoAutoRide = if (demoAutoRide != null && testing.enabled) testing.demoAutoRide() else null,
    )

    private fun autoRideState(): FeatureState? {
        val store = autoRideStore ?: return null
        direction ?: return null
        if (autoRideReadsOn()) return FeatureState.ON
        if (!demoAutoRideOn && locationBlock() != null && !store.isOff) return FeatureState.NEEDS_LOCATION
        return FeatureState.OFF
    }

    /** Android still has to allow something: location refused, or allowed without Precise Location. */
    private fun locationBlock(): NearestLine? {
        val location = direction ?: return null
        return when (location.permission) {
            DirectionPermission.REFUSED -> NearestLine.NEEDS_LOCATION
            DirectionPermission.ALLOWED -> if (location.isPrecise) null else NearestLine.NEEDS_PRECISE
            DirectionPermission.NOT_ASKED, DirectionPermission.UNAVAILABLE -> null
        }
    }

    private fun nearestState(): FeatureState? {
        val location = direction ?: return null
        val store = directionStore ?: return null
        if (location.readsOn(store)) return FeatureState.ON
        if (locationBlock() != null && !store.isOff) return FeatureState.NEEDS_LOCATION
        return FeatureState.OFF
    }

    private fun nearestLine(): NearestLine = if (nearestState() != FeatureState.ON) locationBlock() ?: NearestLine.STAYS else NearestLine.STAYS

    companion object {
        /** The Lock Screen card's name in `feature_intro_*` (TT-264). */
        const val LOCK_CARD = "lock_card"
        /** Nearest station first's name in `feature_intro_*` (TT-262). */
        const val NEAREST_STATION = DirectionLook.NEAREST_STATION

        /** Ride starts by itself's feature name in `feature_intro_*` (the iPhone's `IntroFeature.autoRide`). */
        const val AUTO_RIDE = "auto_ride"

        /** "Also when the app is closed" in `setting_changed` (the iPhone's). */
        const val AUTO_RIDE_CLOSED = "auto_ride_closed"
        const val PRIVACY_URL = "https://traintimes.ca/privacy"
        const val DATA_URL = "https://traintimes.ca/data"
        /** The app's Play listing: the Play Store app, else the web page. */
        const val RATE_MARKET = "market://details?id=ca.traintimes.app"
        const val RATE_WEB = "https://play.google.com/store/apps/details?id=ca.traintimes.app"
    }
}
