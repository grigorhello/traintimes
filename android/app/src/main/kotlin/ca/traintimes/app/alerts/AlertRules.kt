package ca.traintimes.app.alerts

import android.content.SharedPreferences
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.shared.alerts.ActivityReport
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.alerts.AlertRuleState
import ca.traintimes.shared.alerts.AlertRuleStatus
import ca.traintimes.shared.alerts.AlertServer
import ca.traintimes.shared.alerts.AlertServerException
import ca.traintimes.shared.alerts.HttpAlertServer
import ca.traintimes.shared.alerts.InstallationRegistration
import ca.traintimes.shared.alerts.StoredRule
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Trip
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Android's notification permission as the bell reads it (the iPhone's `NotificationPermission`, D72, D164 (h)). */
enum class NotificationPermission {
    ALLOWED,
    OFF,
    /** Android will still show its dialog (13 and later, not yet answered twice). */
    NOT_ASKED,
}

/** What the phone says about notifications, and its one ask (`AndroidNotificationPermissions`; a fake in tests). */
interface NotificationPermissions {
    fun current(): NotificationPermission

    /** Shows Android's dialog and returns the rider's answer; where it cannot show, the current state. */
    suspend fun ask(): NotificationPermission
}

/** The phone's push token (FCM's, `FirebasePush`); throws while the phone has none. */
fun interface PushTokens {
    suspend fun token(): String
}

/**
 * My trains (the iPhone's `AlertRules`, TT-141, D40, D70): every alert kept on the phone (`alerts.rules`, read once at
 * launch) and saved on the alert server after registering the phone's FCM token with `platform: android` (D162). One
 * instance for the app (`TrainTimesApplication`), shared by the bells, Trip details and the My trains tab. Main thread.
 * [snapshot] is what screens read; `state(of:)` is the only source for On.
 *
 * [cardsOn] is Settings' Lock Screen card switch (TT-310, D172): where the app draws the departure card it is set, and
 * the registration then carries `startToken` (the FCM token) and `liveActivities`, so the server starts the card; null
 * leaves both out (no card).
 */
class AlertRules(
    private val server: AlertServer,
    private val push: PushTokens,
    private val permissions: NotificationPermissions,
    private val scope: CoroutineScope,
    private val preferences: SharedPreferences? = null,
    private val usesTwentyFourHour: () -> Boolean = { false },
    private val cardsOn: (() -> Boolean)? = null,
) {
    /** The rules, their states and the phone's permission, as one value the screens collect. */
    data class Snapshot(
        val rules: List<AlertRule> = emptyList(),
        val states: Map<String, AlertRuleState> = emptyMap(),
        val noTrainDates: Map<String, String> = emptyMap(),
        val permission: NotificationPermission? = null,
    ) {
        fun state(rule: AlertRule): AlertRuleState {
            val state = states[rule.id] ?: AlertRuleState.COULD_NOT_SAVE
            if (state == AlertRuleState.ON && permission != null && permission != NotificationPermission.ALLOWED) return AlertRuleState.NOTIFICATIONS_OFF
            return state
        }

        /** One alert per train card (D70): the one that covers [trip] on its day, a working one first, Repeat first. */
        fun alert(trip: Trip, route: Route): AlertRule? = rules.filter { it.covers(trip, route) }.minWithOrNull(compareBy({ rank(it).first }, { rank(it).second }))

        fun usualAlert(trip: Trip, route: Route): AlertRule? = rules.firstOrNull { it.isUsualTrain(trip, route) }

        /** Switched on and On: the strip and Live mode follow it. */
        fun isWatched(trip: Trip, route: Route): Boolean = alert(trip, route)?.let { !it.paused && state(it) == AlertRuleState.ON } ?: false

        /** Switched on, whatever its state. */
        fun isAlerted(trip: Trip, route: Route): Boolean = alert(trip, route)?.let { !it.paused } ?: false

        fun switchedOnCount(today: ServiceDay): Int = rules.count { !it.paused && it.isCurrent(today) }

        fun hasNoMatchingTrain(rule: AlertRule, day: ServiceDay): Boolean = noTrainDates[rule.id] == day.gtfsDate

        /** The alert a candidate is saved as: a one-trip alert for the same train, or a Repeat for the same usual train. */
        fun matching(candidate: AlertRule): AlertRule? {
            val oneDay = rules.firstOrNull { it.kind == AlertRule.Kind.THIS_TRIP && it.coversTrainOf(candidate) }
            if (candidate.kind != AlertRule.Kind.REPEATING) return oneDay
            return rules.firstOrNull { it.kind == AlertRule.Kind.REPEATING && it.isSameUsualTrain(candidate) } ?: oneDay
        }

        private fun rank(rule: AlertRule): Pair<Int, Int> {
            val works = !rule.paused && states[rule.id] == AlertRuleState.ON
            return (if (works) 0 else if (rule.paused) 2 else 1) to (if (rule.kind == AlertRule.Kind.REPEATING) 0 else 1)
        }
    }

    private val _snapshot: MutableStateFlow<Snapshot>
    val snapshot: StateFlow<Snapshot>

    val rules: List<AlertRule> get() = _snapshot.value.rules
    val permission: NotificationPermission? get() = _snapshot.value.permission

    /** The phone as the server knows it, a lowercase UUID kept for good (`alerts.installation`). */
    val installation: String

    private var registered: InstallationRegistration? = null
    private val inFlight = mutableSetOf<String>()
    private val pendingDeletes: MutableList<String>
    private val pendingSaves: MutableList<String>

    init {
        installation = preferences?.getString(INSTALLATION_KEY, null) ?: newId()
        preferences?.edit()?.putString(INSTALLATION_KEY, installation)?.apply()
        pendingDeletes = readList(PENDING_DELETES_KEY)
        pendingSaves = readList(PENDING_SAVES_KEY)
        val stored = preferences?.getString(RULES_KEY, null)?.let(HttpAlertServer::decodeStored).orEmpty()
        _snapshot = MutableStateFlow(
            Snapshot(
                rules = stored.map { it.rule },
                // A save the app was killed in the middle of could not be confirmed.
                states = stored.associate { it.rule.id to if (it.state == AlertRuleState.SETTING_UP) AlertRuleState.COULD_NOT_SAVE else it.state },
            ),
        )
        snapshot = _snapshot.asStateFlow()
        mergeDoubles()
    }

    fun state(rule: AlertRule): AlertRuleState = _snapshot.value.state(rule)
    fun alert(trip: Trip, route: Route): AlertRule? = _snapshot.value.alert(trip, route)
    fun usualAlert(trip: Trip, route: Route): AlertRule? = _snapshot.value.usualAlert(trip, route)
    fun isAlerted(trip: Trip, route: Route): Boolean = _snapshot.value.isAlerted(trip, route)

    /** A new alert's id. */
    fun newId(): String = UUID.randomUUID().toString().lowercase()

    // Permission (D72, D164 (h))

    fun refreshPermission() {
        val current = permissions.current()
        if (current != permission) _snapshot.update { it.copy(permission = current) }
    }

    /**
     * Asks Android once, only after the rider's own tap (D79): its dialog while it still shows it, counted as
     * `notification_permission`. Returns the rider's answer.
     */
    suspend fun requestPermission(): NotificationPermission {
        if (permissions.current() != NotificationPermission.NOT_ASKED) {
            refreshPermission()
            return permission ?: NotificationPermission.OFF
        }
        val answer = permissions.ask()
        refreshPermission()
        Analytics.track(AnalyticsEvent.notificationPermission(answer))
        return answer
    }

    // Saving

    /** Saves a rule (new or changed) on the phone and the server. A second save of a rule in flight sends nothing. */
    suspend fun save(candidate: AlertRule) {
        val rule = candidate.copy(id = storedId(candidate))
        if (rule.id in inFlight) return
        inFlight += rule.id
        try {
            send(rule)
        } finally {
            inFlight -= rule.id
        }
        if (mergeDoubles()) retryPendingDeletes()
    }

    /**
     * Saves and keeps nothing half done (D71): a new alert the server cannot take is removed, a change goes back.
     * True when kept; `alert_saved` then.
     */
    suspend fun commit(candidate: AlertRule): Boolean {
        val id = storedId(candidate)
        val previous = rules.firstOrNull { it.id == id }
        val previousState = _snapshot.value.states[id]
        if (previous == null) pendingDeletes.remove(id)
        save(candidate)
        if (!contains(id) || _snapshot.value.states[id] != AlertRuleState.COULD_NOT_SAVE || id in inFlight) {
            rules.firstOrNull { it.id == id }?.let { Analytics.track(AnalyticsEvent.alertSaved(it, isNew = previous == null)) }
            return true
        }
        if (previous != null) {
            _snapshot.update { snapshot ->
                snapshot.copy(
                    rules = snapshot.rules.map { if (it.id == id) previous else it },
                    states = snapshot.states + (id to (previousState ?: AlertRuleState.COULD_NOT_SAVE)),
                )
            }
            if (id !in pendingSaves) pendingSaves += id
        } else {
            _snapshot.update { snapshot -> snapshot.copy(rules = snapshot.rules.filter { it.id != id }, states = snapshot.states - id) }
            pendingDeletes += id
        }
        persist()
        return false
    }

    private fun storedId(candidate: AlertRule): String {
        if (contains(candidate.id)) return candidate.id
        return _snapshot.value.matching(candidate)?.id ?: candidate.id
    }

    private suspend fun send(rule: AlertRule) {
        upsert(rule, AlertRuleState.SETTING_UP)
        refreshPermission()
        retryPendingDeletes()
        retryPendingSaves()
        try {
            registerIfNeeded()
            try {
                server.save(rule, installation)
            } catch (_: AlertServerException.UnknownInstallation) {
                registered = null
                registerIfNeeded()
                server.save(rule, installation)
            }
            if (!contains(rule.id)) {
                ignoringFailure { server.delete(rule.id, installation) }
                return
            }
            pendingSaves.remove(rule.id)
            set(AlertRuleState.ON, rule.id)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            if (contains(rule.id)) set(AlertRuleState.COULD_NOT_SAVE, rule.id)
        }
    }

    /** On each return to the app: the permission, what failed before, and the server's states (Review needed). */
    suspend fun refresh() {
        refreshPermission()
        retryPendingDeletes()
        retryPendingSaves()
        if (rules.isEmpty()) return
        val statuses: List<AlertRuleStatus> = try {
            server.rules(installation)
        } catch (error: CancellationException) {
            throw error
        } catch (_: AlertServerException.UnknownInstallation) {
            registered = null
            for (rule in rules) if (contains(rule.id) && rule.id !in inFlight) save(rule)
            return
        } catch (_: Exception) {
            return
        }
        val dates = _snapshot.value.noTrainDates.toMutableMap()
        for (status in statuses) {
            if (!contains(status.id) || status.id in inFlight || _snapshot.value.states[status.id] == AlertRuleState.COULD_NOT_SAVE) continue
            val state = if (status.state == AlertRuleStatus.State.REVIEW_NEEDED) AlertRuleState.REVIEW_NEEDED else AlertRuleState.ON
            if (_snapshot.value.states[status.id] != state) set(state, status.id)
            status.noMatchingTrainOn?.let { dates[status.id] = it } ?: dates.remove(status.id)
        }
        if (dates != _snapshot.value.noTrainDates) _snapshot.update { it.copy(noTrainDates = dates) }
        ignoringFailure { registerIfNeeded() }
    }

    /** The phone's FCM token changed (`TrainTimesMessagingService.onNewToken`): registered again while it has alerts. */
    fun tokenChanged() {
        if (rules.isEmpty()) return
        scope.launch { ignoringFailure { registerIfNeeded() } }
    }

    /** The Lock Screen card was switched on or off (D136): the server hears it with the registration, while it has alerts. */
    fun lockCardChanged() {
        if (rules.isEmpty()) return
        scope.launch { ignoringFailure { registerIfNeeded() } }
    }

    /**
     * A departure card's report (the iPhone's `AlertRules.report`, TT-178): registered first when the server lost the
     * phone. A failure is let go: the card keeps away pushes for a train it closed by itself.
     */
    fun report(activity: ActivityReport) {
        scope.launch { reportNow(activity) }
    }

    /** [report], awaited: true once the server has it (the automatic ride's hold and its outcome, TT-316, D177). */
    suspend fun reportNow(activity: ActivityReport): Boolean {
        var sent = false
        ignoringFailure {
            try {
                server.reportActivity(activity, installation)
            } catch (_: AlertServerException.UnknownInstallation) {
                registered = null
                registerIfNeeded()
                server.reportActivity(activity, installation)
            }
            sent = true
        }
        return sent
    }

    /** Undo after a removal: the rule back in its place, then saved. */
    suspend fun restore(rule: AlertRule, index: Int) {
        if (!contains(rule.id)) {
            _snapshot.update { snapshot ->
                snapshot.copy(rules = snapshot.rules.toMutableList().apply { add(index.coerceIn(0, size), rule) })
            }
            pendingDeletes.remove(rule.id)
        }
        save(rule)
    }

    suspend fun delete(id: String) {
        removeOnDevice(id)
        deleteOnServer(id)
    }

    /** Removed on the phone at once; the server's delete runs on and is retried later if it fails. */
    fun deleteInBackground(id: String): Job {
        removeOnDevice(id)
        return scope.launch { deleteOnServer(id) }
    }

    private fun removeOnDevice(id: String) {
        pendingSaves.remove(id)
        _snapshot.update { snapshot ->
            snapshot.copy(rules = snapshot.rules.filter { it.id != id }, states = snapshot.states - id, noTrainDates = snapshot.noTrainDates - id)
        }
        persist()
    }

    private suspend fun deleteOnServer(id: String) {
        try {
            server.delete(id, installation)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            pendingDeletes += id
            persist()
        }
    }

    private fun contains(id: String): Boolean = rules.any { it.id == id }

    /** One-trip alerts a working Repeat alert covers are dropped (D70), on the phone and later on the server. */
    private fun mergeDoubles(): Boolean {
        val snapshot = _snapshot.value
        val covering = snapshot.rules.filter { it.kind == AlertRule.Kind.REPEATING && !it.paused && snapshot.states[it.id] == AlertRuleState.ON }
        val doubles = snapshot.rules.filter { rule ->
            rule.kind == AlertRule.Kind.THIS_TRIP && rule.id !in inFlight && covering.any { it.coversTrainOf(rule) }
        }
        if (doubles.isEmpty()) return false
        val ids = doubles.map { it.id }.toSet()
        _snapshot.update { it.copy(rules = it.rules.filter { rule -> rule.id !in ids }, states = it.states - ids, noTrainDates = it.noTrainDates - ids) }
        pendingDeletes += ids
        persist()
        return true
    }

    private fun upsert(rule: AlertRule, state: AlertRuleState) {
        _snapshot.update { snapshot ->
            val index = snapshot.rules.indexOfFirst { it.id == rule.id }
            val rules = if (index >= 0) snapshot.rules.toMutableList().apply { set(index, rule) } else listOf(rule) + snapshot.rules
            snapshot.copy(rules = rules, states = snapshot.states + (rule.id to state))
        }
        persist()
    }

    private fun set(state: AlertRuleState, id: String) {
        _snapshot.update { it.copy(states = it.states + (id to state)) }
        persist()
    }

    private suspend fun registerIfNeeded() {
        val token = push.token()
        val cards = cardsOn?.invoke()
        val registration = InstallationRegistration(
            deviceToken = token,
            timeFormat = if (usesTwentyFourHour()) "24h" else "12h",
            startToken = cards?.let { token },
            liveActivities = cards,
        )
        if (registration == registered) return
        server.register(registration, installation)
        registered = registration
    }

    private suspend fun retryPendingDeletes() {
        for (id in pendingDeletes.toList()) {
            try {
                server.delete(id, installation)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return
            }
            pendingDeletes.remove(id)
            persist()
        }
    }

    private suspend fun retryPendingSaves() {
        for (id in pendingSaves.toList()) {
            val rule = rules.firstOrNull { it.id == id }
            if (rule == null) {
                pendingSaves.remove(id)
                persist()
                continue
            }
            if (id in inFlight) continue
            try {
                server.save(rule, installation)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return
            }
            if (!contains(id)) {
                ignoringFailure { server.delete(id, installation) }
                continue
            }
            if (rules.firstOrNull { it.id == id } != rule || id in inFlight) continue
            pendingSaves.remove(id)
            persist()
        }
    }

    private fun persist() {
        val preferences = preferences ?: return
        val snapshot = _snapshot.value
        val stored = snapshot.rules.map { StoredRule(it, snapshot.states[it.id] ?: AlertRuleState.COULD_NOT_SAVE) }
        preferences.edit()
            .putString(RULES_KEY, HttpAlertServer.encodeStored(stored))
            .putString(PENDING_DELETES_KEY, HttpAlertServer.encodeIds(pendingDeletes.distinct()))
            .putString(PENDING_SAVES_KEY, HttpAlertServer.encodeIds(pendingSaves.distinct()))
            .apply()
    }

    private fun readList(key: String): MutableList<String> =
        preferences?.getString(key, null)?.let { HttpAlertServer.decodeIds(it) }.orEmpty().toMutableList()

    companion object {
        const val RULES_KEY = "alerts.rules"
        const val INSTALLATION_KEY = "alerts.installation"
        const val PENDING_DELETES_KEY = "alerts.pendingDeletes"
        const val PENDING_SAVES_KEY = "alerts.pendingSaves"
    }
}

/** Runs [block] and lets a failure go (a later pass tries again); a cancellation still ends the work. */
private inline fun ignoringFailure(block: () -> Unit) {
    try {
        block()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
    }
}
