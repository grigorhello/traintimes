package ca.traintimes.app.ride

import android.content.SharedPreferences
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.onboard.LateRide
import ca.traintimes.shared.onboard.LateRideEntry
import ca.traintimes.shared.onboard.LateRideRule
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RideEndReason
import ca.traintimes.shared.onboard.RidePlan
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The money back reminder (the iPhone's `LateRides`, TT-289, D155; TT-314 on Android): a ride that ended at your stop
 * 15 min or more late is kept on the phone, newest only, and becomes due at the next arrival; Schedule then shows its strip
 * until claimed, the second Not now (3 days after the first) or GO's 30 days. The demo's late ride (Settings › Testing ›
 * Arrives late) is kept in memory only. [preferences] null keeps nothing on device (fixture runs and tests).
 */
class LateRides(
    private val preferences: SharedPreferences?,
    private val clock: AppClock,
    /** Settings › Testing › Arrives late: a demo ride counts. */
    private val demoCounts: () -> Boolean = { false },
) {
    data class State(
        val entry: LateRideEntry? = null,
        /** See how's sheet is up. */
        val sheetOpen: Boolean = false,
    )

    private val _state = MutableStateFlow(State(read()))
    val state: StateFlow<State> = _state.asStateFlow()
    private var reportedShown = false

    val now: Instant get() = clock.now()

    /** The late ride the strip shows now: due, not over, not paused, within GO's 30 days. */
    val shown: LateRide? get() = shown(_state.value)

    fun shown(state: State): LateRide? {
        val entry = state.entry ?: return null
        if (entry.isOver || entry.dueAt == null || isPastClaim(entry.ride)) return null
        val until = entry.pausedUntil
        if (until != null && clock.now() < until) return null
        return entry.ride
    }

    /** A ride ended: noted when it is a late ride, in the newest one's place, with its [line]. */
    fun rideEnded(ride: Ride, plan: RidePlan?, arrivedAt: Instant?, reason: RideEndReason?, isDemo: Boolean, line: Line?) {
        val late = LateRideRule.noted(ride, plan, arrivedAt, reason, isDemo, demoCounts(), clock.now()) ?: return
        save(LateRideEntry(late.copy(lineId = line?.id, lineName = line?.name)))
        Analytics.track(AnalyticsEvent.lateRideNoted(late.minutesLate, isDemo))
    }

    /** An arrival (a cold start, or back from the background): a late ride noted before it is due from now. */
    fun arrived() {
        dropIfOver()
        val entry = _state.value.entry
        if (entry != null && entry.dueAt == null && entry.ride.notedAt <= clock.now()) save(entry.copy(dueAt = clock.now()))
        reportedShown = false
    }

    /** The strip is on screen: `refund_strip_shown`, once per arrival, and only while the app is on screen (D154). */
    fun stripAppeared() {
        val ride = shown ?: return
        if (reportedShown || !Analytics.isOnScreen) return
        reportedShown = true
        Analytics.track(AnalyticsEvent.refundStripShown(ride.isDemo))
    }

    /** See how: the sheet. */
    fun seeHow() {
        val ride = shown ?: return
        Analytics.track(AnalyticsEvent.refundStripAnswered("see_how", ride.isDemo))
        _state.update { it.copy(sheetOpen = true) }
    }

    /** Not now: hidden for 3 days, then shown once more; the second one ends it. */
    fun notNow() {
        val entry = _state.value.entry ?: return
        if (shown == null) return
        Analytics.track(AnalyticsEvent.refundStripAnswered("not_now", entry.ride.isDemo))
        val notNows = entry.notNows + 1
        save(
            entry.copy(
                notNows = notNows,
                pausedUntil = clock.now().plusSeconds(LateRideRule.PAUSE_SECONDS),
                isOver = notNows >= LateRideRule.SHOWINGS,
            ),
        )
    }

    /** Claim on GO's site: the strip ends and the sheet closes; the view opens the link. */
    fun claimed() {
        val entry = _state.value.entry ?: return
        Analytics.track(AnalyticsEvent.refundClaimOpened(entry.ride.isDemo))
        _state.update { it.copy(sheetOpen = false) }
        save(entry.copy(isOver = true))
    }

    /** Copy trip details: the view has put them on the clipboard. */
    fun copied() {
        val entry = _state.value.entry ?: return
        Analytics.track(AnalyticsEvent.refundDetailsCopied(entry.ride.isDemo))
    }

    fun closeSheet() = _state.update { it.copy(sheetOpen = false) }

    private fun isPastClaim(ride: LateRide): Boolean = ServiceDay.calendarDayContaining(clock.now()) > ride.claimBy

    /** GO's 30 days are over: nothing of the ride stays on the phone. */
    private fun dropIfOver() {
        val entry = _state.value.entry ?: return
        if (!isPastClaim(entry.ride)) return
        _state.update { it.copy(entry = null, sheetOpen = false) }
        if (!entry.ride.isDemo) preferences?.edit()?.remove(KEY)?.apply()
    }

    /** The demo's late ride is never written, and never takes a real one's place on device. */
    private fun save(entry: LateRideEntry) {
        _state.update { it.copy(entry = entry) }
        if (!entry.ride.isDemo) preferences?.edit()?.putString(KEY, entry.encoded())?.apply()
    }

    private fun read(): LateRideEntry? = preferences?.getString(KEY, null)?.let(LateRideEntry::decoded)

    companion object {
        const val KEY = "lateRide"
    }
}
