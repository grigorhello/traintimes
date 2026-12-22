package ca.traintimes.app.alerts

import ca.traintimes.app.R
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.shared.alerts.AlertDays
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.alerts.AlertRuleState
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The bell's faces (the iPhone's `BellFace`, TT-190). */
enum class BellFace {
    /** Outline in ink-secondary: no alert for this train on this day, or it is switched off. */
    OFF,
    /** The outline in accent held at 1.12 while Android asks, after the first bell tap ever. */
    ASKING,
    /** The filled bell at half strength while the alert is saved. */
    WAITING,
    ON,
    /** The bell with a slash: an alert covers the train but notifications are off. */
    CROSSED,
}

/** Where the notifications-off sheet was answered (`notifications_sheet_answered`). */
enum class NotificationsSheetSource(val id: String) { SCHEDULE("schedule"), ALERTS_TAB("alerts_tab"), TRIP_DETAILS("trip_details") }

enum class NotificationsSheetAnswer(val id: String) { SETTINGS("settings"), NOT_NOW("not_now"), DISMISSED("dismissed") }

/**
 * The bells' model (the iPhone's `AlertBellModel`, TT-190, TT-191, D71, D72, D157): a bell tap saves through
 * [AlertRules.commit] and shows its result as the capsule (In My trains with Repeat, Removed with Undo, Couldn't … with
 * Try again, Notifications are off with Turn on); Repeat grows it into the day panel, whose tiles save one change at a
 * time. Permission is asked only on the rider's own tap (D72, D164 (h)). The feels: Rail joint when On lands, the soft
 * wait tap if the save is not back in 150 ms, Tap off, Warning refused, Fail failed (D95). Main thread; work runs on
 * [scope], so a sheet that closes never cuts a save short.
 */
class AlertBellModel(
    val rules: AlertRules,
    private val haptics: HapticPlaying,
    private val scope: CoroutineScope,
    private val actionMs: Long = 5_000,
    private val plainMs: Long = 2_500,
    private val refusalDelayMs: Long = 120,
    private val slowSaveAfterMs: Long = 150,
) {
    data class Capsule(
        val id: Int,
        val kind: Kind,
        val trip: Trip?,
        val route: Route?,
        val repeats: List<Int> = emptyList(),
        val panelDays: List<Int>? = null,
    ) {
        val isPanelOpen: Boolean get() = panelDays != null

        val hasAction: Boolean
            get() = when (kind) {
                Kind.On -> repeats.isEmpty()
                else -> true
            }

        /** What Trip details shows of Schedule's capsule kinds (TT-192); its own Remove's Undo too (TT-254). */
        val showsInTripDetails: Boolean
            get() = when (kind) {
                is Kind.Failed, Kind.NotificationsOff, Kind.Removed -> true
                Kind.On -> isPanelOpen
                Kind.Off -> false
            }

        /** The action pill's words, or null. */
        val actionText: Int?
            get() = if (!hasAction) null else when (kind) {
                Kind.On -> R.string.alert_repeat
                Kind.Off, Kind.Removed -> R.string.button_undo
                is Kind.Failed -> R.string.button_try_again
                Kind.NotificationsOff -> R.string.capsule_turn_on
            }

        /** The action pill's feel: none where its action plays its own (Undo, Try again). */
        val actionFeel: HapticMoment?
            get() = when (kind) {
                Kind.Off, Kind.Removed, is Kind.Failed -> null
                Kind.On, Kind.NotificationsOff -> HapticMoment.PRESS
            }
    }

    sealed interface Kind {
        data object On : Kind
        data object Off : Kind
        data class Failed(val failure: Failure) : Kind
        data object NotificationsOff : Kind
        data object Removed : Kind
    }

    enum class Failure { TURN_ON, CHANGE_DAYS, TURN_OFF }

    data class NotificationsSheet(val id: Int, val trip: Trip, val route: Route, val unanswered: Boolean)

    data class State(
        val capsule: Capsule? = null,
        val sheet: NotificationsSheet? = null,
        val asking: TripKey? = null,
        val saving: TripKey? = null,
        val shakes: Map<TripKey, Int> = emptyMap(),
        /** Days asked for and not saved yet (the panel and the My train sheet show them at once). */
        val wanted: WantedDays? = null,
        /** A switch turned and not saved yet. */
        val switching: Pair<String, Boolean>? = null,
        /** Each Rail joint the bell played: the pop. */
        val enabledCount: Int = 0,
    )

    data class WantedDays(val ruleId: String, val days: List<Int>, val trip: Trip, val route: Route)

    private sealed interface Retry {
        data class TurnOn(val trip: Trip, val route: Route) : Retry
        data class TurnOff(val trip: Trip, val route: Route) : Retry
        data class ChangeDays(val days: List<Int>, val ruleId: String, val trip: Trip, val route: Route) : Retry
        data class SetSwitch(val isOn: Boolean, val ruleId: String, val trip: Trip, val route: Route) : Retry
        data class Restore(val rule: AlertRule) : Retry
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val busy = mutableSetOf<TripKey>()
    private var capsuleCount = 0
    private var sheetCount = 0
    private var hideJob: Job? = null
    private var undoRule: AlertRule? = null
    private var retry: Retry? = null
    private var panelRuleId: String? = null
    private var daySaving: Job? = null
    private var switchSaving: Job? = null
    private var offJob: Job? = null
    private var turnsOnWhenBack: Pair<Trip, Route>? = null

    /** The bell a card shows for [trip] on [route]. */
    fun bell(trip: Trip, route: Route, snapshot: AlertRules.Snapshot = rules.snapshot.value, state: State = _state.value): BellFace {
        if (state.asking == trip.key) return BellFace.ASKING
        if (state.saving == trip.key) return BellFace.WAITING
        val rule = snapshot.alert(trip, route)?.takeIf { !it.paused } ?: return BellFace.OFF
        return when (snapshot.state(rule)) {
            AlertRuleState.ON -> BellFace.ON
            AlertRuleState.SETTING_UP -> if (state.wanted?.ruleId == rule.id) BellFace.ON else BellFace.WAITING
            AlertRuleState.NOTIFICATIONS_OFF -> BellFace.CROSSED
            AlertRuleState.COULD_NOT_SAVE, AlertRuleState.REVIEW_NEEDED -> BellFace.OFF
        }
    }

    /** A model for Trip details' own capsule, on the same rules. */
    fun sibling() = AlertBellModel(rules, haptics, scope, actionMs, plainMs, refusalDelayMs, slowSaveAfterMs)

    // The bell

    /** A bell tapped: on when off (asking first if need be), off when on. */
    fun tap(trip: Trip, route: Route): Job = scope.launch { tapNow(trip, route) }

    suspend fun tapNow(trip: Trip, route: Route) {
        if (trip.key in busy) return
        busy += trip.key
        try {
            closePanel()
            val days = daySaving
            if (days != null && rules.alert(trip, route)?.id == _state.value.wanted?.ruleId) days.join()
            val existing = rules.alert(trip, route)
            if (existing != null) {
                when (rules.state(existing)) {
                    AlertRuleState.SETTING_UP -> return
                    AlertRuleState.ON -> if (!existing.paused) return turnOff(existing, trip, route)
                    else -> Unit
                }
            }
            if (!mayAlert(trip, route)) return
            val rule = (rules.alert(trip, route) ?: newAlert(trip, route)).copy(paused = false)
            turnOn(rule, trip, route)
        } finally {
            busy -= trip.key
        }
    }

    /**
     * The permission rule (D72, D157, D164 (h)): Android's dialog while it still shows it, the bell held meanwhile;
     * right after the rider's own No the capsule, any other refusal the notifications-off sheet.
     */
    suspend fun mayAlert(trip: Trip, route: Route): Boolean {
        rules.refreshPermission()
        var answer: NotificationPermission? = null
        if (rules.permission == NotificationPermission.NOT_ASKED) {
            _state.update { it.copy(asking = trip.key) }
            answer = rules.requestPermission()
            _state.update { it.copy(asking = null) }
        }
        if (rules.permission == NotificationPermission.ALLOWED) return true
        if (answer == NotificationPermission.OFF) {
            refuse(Kind.NotificationsOff, trip, route)
        } else {
            showSheet(trip, route, unanswered = answer == NotificationPermission.NOT_ASKED)
        }
        return false
    }

    fun closeNotificationsSheet(answer: NotificationsSheetAnswer, source: NotificationsSheetSource) {
        val sheet = _state.value.sheet ?: return
        _state.update { it.copy(sheet = null) }
        if (answer == NotificationsSheetAnswer.SETTINGS) turnsOnWhenBack = sheet.trip to sheet.route
        Analytics.track(AnalyticsEvent.notificationsSheetAnswered(answer.id, source.id, sheet.unanswered))
    }

    /** The capsule's Turn on: Android's notification settings open, and the bell turns on when the rider comes back. */
    fun turnOnInSettings() {
        val capsule = _state.value.capsule ?: return
        if (capsule.kind != Kind.NotificationsOff) return
        if (capsule.trip != null && capsule.route != null) turnsOnWhenBack = capsule.trip to capsule.route
        dismissCapsule()
    }

    /** Every return to the app: a bell left for Settings turns on once notifications are allowed. */
    fun cameBack(): Job = scope.launch {
        val back = turnsOnWhenBack ?: return@launch
        turnsOnWhenBack = null
        rules.refreshPermission()
        if (rules.permission != NotificationPermission.ALLOWED || bell(back.first, back.second) != BellFace.OFF) return@launch
        tapNow(back.first, back.second)
    }

    // The capsule and its day panel

    /** Repeat on the capsule: it grows into the day panel, the train's usual days lit and saved. */
    fun repeatTapped() {
        val capsule = _state.value.capsule ?: return
        val trip = capsule.trip ?: return
        val route = capsule.route ?: return
        if (capsule.kind != Kind.On || capsule.repeats.isNotEmpty() || capsule.isPanelOpen) return
        val rule = rules.alert(trip, route)?.takeIf { it.kind == AlertRule.Kind.THIS_TRIP } ?: return
        hideJob?.cancel()
        val days = AlertDays.repeatDays(trip.key.serviceDay)
        _state.update { it.copy(capsule = capsule.copy(panelDays = days)) }
        panelRuleId = rule.id
        want(days, rule.id, trip, route)
    }

    /** A day tile: Tick, and the change saved after the one in flight. */
    fun toggleDay(day: Int) {
        val capsule = _state.value.capsule ?: return
        val days = capsule.panelDays ?: return
        val trip = capsule.trip ?: return
        val route = capsule.route ?: return
        val ruleId = panelRuleId ?: return
        haptics.play(HapticMoment.DAY)
        val next = if (day in days) days - day else (days + day).sorted()
        _state.update { it.copy(capsule = capsule.copy(panelDays = next)) }
        want(next, ruleId, trip, route)
    }

    fun closePanel() {
        if (_state.value.capsule?.isPanelOpen == true) dismissCapsule()
    }

    /** The capsule's Undo: a removed alert comes back, a turned-off one turns on again. */
    fun undo(): Job = scope.launch {
        val capsule = _state.value.capsule ?: return@launch
        if (capsule.kind == Kind.Removed) return@launch undoRemove()
        val rule = undoRule ?: return@launch
        val trip = capsule.trip ?: return@launch
        val route = capsule.route ?: return@launch
        if (capsule.kind != Kind.Off || trip.key in busy) return@launch
        undoRule = null
        busy += trip.key
        try {
            offJob?.join()
            turnOn(rule.copy(paused = false), trip, route)
        } finally {
            busy -= trip.key
        }
    }

    fun tryAgain(): Job = scope.launch {
        val retry = retry ?: return@launch
        this@AlertBellModel.retry = null
        when (retry) {
            is Retry.TurnOn -> if (isWorking(retry.trip, retry.route)) dismissCapsule() else tapNow(retry.trip, retry.route)
            is Retry.TurnOff -> if (!isWorking(retry.trip, retry.route)) dismissCapsule() else tapNow(retry.trip, retry.route)
            is Retry.SetSwitch -> {
                dismissCapsule()
                setSwitchNow(retry.isOn, retry.ruleId, retry.trip, retry.route, null)
            }
            is Retry.Restore -> {
                dismissCapsule()
                restore(retry.rule)
            }
            is Retry.ChangeDays -> {
                hideJob?.cancel()
                val shown = _state.value.capsule?.id
                want(retry.days, retry.ruleId, retry.trip, retry.route)
                daySaving?.join()
                if (_state.value.capsule?.id != shown) return@launch
                val rule = rules.rules.firstOrNull { it.id == retry.ruleId }
                if (rule == null || !has(rule, retry.days, retry.trip)) return@launch dismissCapsule()
                show(Kind.On, retry.trip, retry.route, repeats = if (rule.kind == AlertRule.Kind.REPEATING) rule.weekdays else emptyList())
            }
        }
    }

    fun dismissCapsule() {
        hideJob?.cancel()
        _state.update { it.copy(capsule = null) }
        undoRule = null
        retry = null
        panelRuleId = null
    }

    // The My train sheet (TT-274, D142)

    fun isSwitchedOn(rule: AlertRule): Boolean {
        val switching = _state.value.switching
        if (switching != null && switching.first == rule.id) return switching.second
        return !rule.paused
    }

    fun pendingDays(ruleId: String): List<Int>? = _state.value.wanted?.takeIf { it.ruleId == ruleId }?.days

    /** The sheet's Turn on (or off), saved through the same commit; [feel] plays once kept. */
    fun setSwitch(isOn: Boolean, ruleId: String, trip: Trip, route: Route, feel: HapticFeel? = null): Job =
        scope.launch { setSwitchNow(isOn, ruleId, trip, route, feel) }

    private suspend fun setSwitchNow(isOn: Boolean, ruleId: String, trip: Trip, route: Route, feel: HapticFeel?) {
        val rule = rules.rules.firstOrNull { it.id == ruleId } ?: return
        if (isSwitchedOn(rule) == isOn || trip.key in busy) return
        if (rules.permission == NotificationPermission.OFF) return refuse(Kind.NotificationsOff, trip, route)
        busy += trip.key
        try {
            _state.update { it.copy(switching = ruleId to isOn) }
            if (_state.value.wanted?.ruleId == ruleId) daySaving?.join()
            if (isOn && !mayAlert(trip, route)) {
                _state.update { it.copy(switching = null) }
                return
            }
            val current = rules.rules.firstOrNull { it.id == ruleId }
            if (current == null) {
                _state.update { it.copy(switching = null) }
                return
            }
            val change = current.copy(paused = !isOn)
            var saved = false
            val save = scope.launch { saved = rules.commit(change) }
            switchSaving = save
            save.join()
            switchSaving = null
            _state.update { it.copy(switching = null) }
            if (!saved) {
                haptics.play(HapticFeel.FAIL)
                show(Kind.Failed(if (isOn) Failure.TURN_ON else Failure.TURN_OFF), trip, route, retry = Retry.SetSwitch(isOn, ruleId, trip, route))
                return
            }
            if (isOn && rules.state(change) == AlertRuleState.NOTIFICATIONS_OFF) return refuse(Kind.NotificationsOff, trip, route)
            feel?.let { haptics.play(it) }
        } finally {
            busy -= trip.key
        }
    }

    /** A day circle on the My train sheet: lit or unlit by D142's one-day rule, Tick, saved in turn. */
    fun tapDay(day: Int, ruleId: String, trip: Trip, route: Route) {
        val rule = rules.rules.firstOrNull { it.id == ruleId } ?: return
        val shown = pendingDays(ruleId) ?: if (rule.kind == AlertRule.Kind.REPEATING) rule.weekdays else emptyList()
        val ownDay = (rule.trip ?: trip.key).serviceDay.isoWeekday
        val days = AlertDays.toggled(day, shown, ownDay)
        if (days == shown.sorted()) return
        haptics.play(HapticMoment.DAY)
        want(days, ruleId, trip, route)
    }

    /** Trip details' Remove from My trains: Drop, `alert_removed`, and the Removed capsule with Undo. */
    fun remove(rule: AlertRule, trip: Trip?, route: Route?) {
        hideJob?.cancel()
        if (_state.value.wanted?.ruleId == rule.id) _state.update { it.copy(wanted = null) }
        offJob = rules.deleteInBackground(rule.id)
        haptics.play(HapticMoment.REMOVE)
        Analytics.track(AnalyticsEvent.alertRemoved("trip_details"))
        show(Kind.Removed, trip, route, undo = rule)
    }

    // Saving

    private suspend fun undoRemove() {
        val rule = undoRule ?: return
        haptics.play(HapticMoment.UNDO)
        dismissCapsule()
        offJob?.join()
        restore(rule)
    }

    private suspend fun restore(rule: AlertRule) {
        if (rules.commit(rule)) return
        haptics.play(HapticFeel.FAIL)
        show(Kind.Failed(Failure.TURN_ON), null, null, retry = Retry.Restore(rule))
    }

    /** A Repeat alert's usual train gains this day; else a new one-trip alert. */
    private fun newAlert(trip: Trip, route: Route): AlertRule {
        val usual = rules.usualAlert(trip, route) ?: return AlertRule.of(rules.newId(), AlertRule.Kind.THIS_TRIP, trip, route)
        return usual.copy(weekdays = (usual.weekdays + trip.key.serviceDay.isoWeekday).toSortedSet().toList())
    }

    private suspend fun turnOn(rule: AlertRule, trip: Trip, route: Route) {
        hideJob?.cancel()
        _state.update { it.copy(saving = trip.key) }
        // The soft wait tap if the save is not back in 150 ms (D95).
        val wait = scope.launch {
            delay(slowSaveAfterMs)
            haptics.play(HapticFeel.WAIT)
        }
        val committed = rules.commit(rule)
        wait.cancel()
        _state.update { it.copy(saving = null) }
        if (!committed) return refuse(Kind.Failed(Failure.TURN_ON), trip, route, Retry.TurnOn(trip, route))
        val saved = rules.alert(trip, route)?.takeIf { !it.paused }
        if (saved != null && rules.state(saved) == AlertRuleState.NOTIFICATIONS_OFF) return refuse(Kind.NotificationsOff, trip, route)
        if (saved == null || rules.state(saved) != AlertRuleState.ON) {
            _state.value.capsule?.let(::scheduleHide)
            return
        }
        _state.update { it.copy(enabledCount = it.enabledCount + 1) }
        haptics.play(HapticFeel.RAIL_JOINT)
        show(Kind.On, trip, route, repeats = if (saved.kind == AlertRule.Kind.REPEATING) saved.weekdays else emptyList())
    }

    private suspend fun turnOff(rule: AlertRule, trip: Trip, route: Route) {
        hideJob?.cancel()
        when (rule.kind) {
            AlertRule.Kind.THIS_TRIP -> {
                offJob = rules.deleteInBackground(rule.id)
                haptics.play(HapticFeel.TAP)
                Analytics.track(AnalyticsEvent.alertRemoved("bell"))
                show(Kind.Off, trip, route, undo = rule)
            }
            AlertRule.Kind.REPEATING -> if (rules.commit(rule.copy(paused = true))) {
                haptics.play(HapticFeel.TAP)
                show(Kind.Off, trip, route, repeats = rule.weekdays, undo = rule)
            } else {
                haptics.play(HapticFeel.FAIL)
                show(Kind.Failed(Failure.TURN_OFF), trip, route, retry = Retry.TurnOff(trip, route))
            }
        }
    }

    private fun isWorking(trip: Trip, route: Route): Boolean =
        rules.alert(trip, route)?.let { !it.paused && rules.state(it) == AlertRuleState.ON } ?: false

    private suspend fun refuse(kind: Kind, trip: Trip, route: Route, retry: Retry? = null) {
        shake(trip)
        haptics.play(if (kind is Kind.Failed) HapticFeel.FAIL else HapticFeel.WARNING)
        dismissCapsule()
        if (refusalDelayMs > 0) delay(refusalDelayMs)
        show(kind, trip, route, retry = retry)
    }

    private suspend fun showSheet(trip: Trip, route: Route, unanswered: Boolean) {
        shake(trip)
        haptics.play(HapticFeel.WARNING)
        dismissCapsule()
        if (refusalDelayMs > 0) delay(refusalDelayMs)
        sheetCount += 1
        _state.update { it.copy(sheet = NotificationsSheet(sheetCount, trip, route, unanswered)) }
    }

    private fun shake(trip: Trip) = _state.update { it.copy(shakes = it.shakes + (trip.key to (it.shakes[trip.key] ?: 0) + 1)) }

    private fun want(days: List<Int>, ruleId: String, trip: Trip, route: Route) {
        _state.update { it.copy(wanted = WantedDays(ruleId, days, trip, route)) }
        if (daySaving != null) return
        daySaving = scope.launch {
            try {
                saveWantedDays()
            } finally {
                daySaving = null
            }
        }
    }

    private suspend fun saveWantedDays() {
        while (true) {
            val asked = _state.value.wanted ?: break
            switchSaving?.join()
            val rule = rules.rules.firstOrNull { it.id == asked.ruleId }
            if (rule == null || has(rule, asked.days, asked.trip)) break
            val kind = if (asked.days.isEmpty()) AlertRule.Kind.THIS_TRIP else AlertRule.Kind.REPEATING
            val candidate = AlertRule.of(rule.id, kind, asked.trip, asked.route, asked.days, rule.paused)
            if (!rules.commit(candidate)) {
                val latest = _state.value.wanted ?: asked
                _state.update { it.copy(wanted = null) }
                if (latest.ruleId != asked.ruleId) {
                    _state.update { it.copy(wanted = latest) }
                    continue
                }
                val saved = rules.rules.firstOrNull { it.id == latest.ruleId }
                if (saved != null && has(saved, latest.days, latest.trip)) return
                haptics.play(HapticFeel.FAIL)
                show(Kind.Failed(Failure.CHANGE_DAYS), latest.trip, latest.route, retry = Retry.ChangeDays(latest.days, latest.ruleId, latest.trip, latest.route))
                return
            }
            if (_state.value.wanted == asked) break
        }
        _state.update { it.copy(wanted = null) }
    }

    private fun has(rule: AlertRule, days: List<Int>, trip: Trip): Boolean =
        if (days.isEmpty()) rule.kind == AlertRule.Kind.THIS_TRIP && rule.trip == trip.key else rule.kind == AlertRule.Kind.REPEATING && rule.weekdays == days.sorted()

    private fun show(kind: Kind, trip: Trip?, route: Route?, repeats: List<Int> = emptyList(), undo: AlertRule? = null, retry: Retry? = null) {
        capsuleCount += 1
        val next = Capsule(capsuleCount, kind, trip, route, repeats)
        _state.update { it.copy(capsule = next) }
        undoRule = undo
        this.retry = retry
        panelRuleId = null
        scheduleHide(next)
    }

    private fun scheduleHide(capsule: Capsule) {
        hideJob?.cancel()
        val duration = if (capsule.hasAction) actionMs else plainMs
        hideJob = scope.launch {
            delay(duration)
            val shown = _state.value.capsule
            if (shown != null && shown.id == capsule.id && !shown.isPanelOpen) dismissCapsule()
        }
    }
}
