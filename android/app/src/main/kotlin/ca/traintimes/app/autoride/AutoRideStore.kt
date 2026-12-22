package ca.traintimes.app.autoride

import android.content.SharedPreferences
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.AutoRidePending
import ca.traintimes.shared.onboard.AutoRideWatched
import ca.traintimes.shared.onboard.Ride
import kotlin.time.Instant

/**
 * The automatic ride as kept on device (the iPhone's `AutoRideStore`, TT-242, TT-243, D120; TT-316 on Android), under the
 * iPhone's keys: the train being watched (`autoRide.watch`), today's checked trains (`autoRide.checked`, so
 * `auto_ride_checked` goes once per train and day), the reports ended watches still owe the server (`autoRide.pending`),
 * the rider's "off" (`autoRide.off`), "Also when the app is closed" (`autoRide.closed`, TT-318), the Not on it taps (`autoRide.notOnIt`) and when two of them turned it off
 * (`autoRide.turnedOffAt`), and the one-time strip (`autoRide.stripDue`, `autoRide.stripAnswered`). No place and no fix.
 * [preferences] null keeps nothing (the demo).
 */
class AutoRideStore(private val preferences: SharedPreferences?) {
    /** The rider turned Ride starts by itself off, or two Not on it did: only the "off" is stored. */
    var isOff: Boolean
        get() = preferences?.getBoolean(OFF_KEY, false) ?: false
        set(value) = flag(OFF_KEY, value)

    /**
     * The rider turned "Also when the app is closed" on (TT-318, `autoRide.closed`); it reads on only with location allowed
     * all the time ([AutoRideWake.isOn]).
     */
    var closed: Boolean
        get() = preferences?.getBoolean(CLOSED_KEY, false) ?: false
        set(value) = flag(CLOSED_KEY, value)

    /** When two Not on it turned it off; null once it is turned on again. Settings says so meanwhile. */
    var turnedOffAt: Instant?
        get() = preferences?.takeIf { it.contains(TURNED_OFF_KEY) }?.getLong(TURNED_OFF_KEY, 0)?.let(Instant::fromEpochSeconds)
        set(value) {
            val editor = preferences?.edit() ?: return
            if (value == null) editor.remove(TURNED_OFF_KEY) else editor.putLong(TURNED_OFF_KEY, value.epochSeconds)
            editor.apply()
        }

    /** The one-time strip is due: a ride started by itself (the demo's too). */
    var stripDue: Boolean
        get() = preferences?.getBoolean(STRIP_DUE_KEY, false) ?: false
        set(value) = flag(STRIP_DUE_KEY, value)

    /** The one-time strip was answered, OK or Turn off. */
    var stripAnswered: Boolean
        get() = preferences?.getBoolean(STRIP_ANSWERED_KEY, false) ?: false
        set(value) = flag(STRIP_ANSWERED_KEY, value)

    /** When each Not on it of the last 14 days was tapped, in seconds since 1970. */
    private val notOnIts: List<Long>
        get() = preferences?.getString(NOT_ON_IT_KEY, null)?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()

    /**
     * A Not on it on a real ride: counted, and the second within 14 days turns Ride starts by itself off (the "off" and
     * when), with no `setting_changed`. True when it turned it off.
     */
    fun recordNotOnIt(now: Instant): Boolean {
        val recent = notOnIts.filter { now.secondsSince(Instant.fromEpochSeconds(it)) < NOT_ON_IT_WINDOW_SECONDS } + now.epochSeconds
        val editor = preferences?.edit() ?: return false
        if (recent.size < NOT_ON_IT_LIMIT) {
            editor.putString(NOT_ON_IT_KEY, recent.joinToString(",")).apply()
            return false
        }
        editor.remove(NOT_ON_IT_KEY).apply()
        isOff = true
        turnedOffAt = now
        return true
    }

    /** Turned on again by the rider: the "off", the note's reason and the Not on it count go. */
    fun turnOn() {
        isOff = false
        turnedOffAt = null
        preferences?.edit()?.remove(NOT_ON_IT_KEY)?.apply()
    }

    var saved: AutoRideWatched?
        get() = AutoRideWatched.decoded(preferences?.getString(WATCH_KEY, null))
        set(value) {
            val editor = preferences?.edit() ?: return
            if (value == null) editor.remove(WATCH_KEY) else editor.putString(WATCH_KEY, value.encoded())
            editor.apply()
        }

    var pending: List<AutoRidePending>
        get() = AutoRidePending.decoded(preferences?.getString(PENDING_KEY, null))
        set(value) {
            val editor = preferences?.edit() ?: return
            if (value.isEmpty()) editor.remove(PENDING_KEY) else editor.putString(PENDING_KEY, AutoRidePending.encoded(value))
            editor.apply()
        }

    /** A watch on this train finished today (not a `not_armed`). */
    fun wasWatched(ride: Ride): Boolean {
        val outcome = checked()[key(ride)] ?: return false
        return outcome != AutoRideCheck.Outcome.NOT_ARMED.value
    }

    /**
     * Records the train's outcome; true when it is the first for that train today, when its event goes. A watch that arms
     * after a `not_armed` is recorded too, so it is not watched again, and sends no second event.
     */
    fun check(ride: Ride, outcome: AutoRideCheck.Outcome): Boolean {
        val all = checked()
        val key = key(ride)
        val isFirst = key !in all
        // Only today's trains are kept.
        val kept = all.filterKeys { it.startsWith("${ride.serviceDate}|") } + (key to outcome.value)
        preferences?.edit()?.putString(CHECKED_KEY, kept.entries.joinToString(";") { "${it.key}=${it.value}" })?.apply()
        return isFirst
    }

    private fun checked(): Map<String, String> =
        preferences?.getString(CHECKED_KEY, null)?.split(';')?.mapNotNull { entry ->
            val parts = entry.split('=', limit = 2)
            if (parts.size == 2) parts[0] to parts[1] else null
        }?.toMap().orEmpty()

    private fun flag(key: String, value: Boolean) {
        val editor = preferences?.edit() ?: return
        if (value) editor.putBoolean(key, true) else editor.remove(key)
        editor.apply()
    }

    companion object {
        const val WATCH_KEY = "autoRide.watch"
        const val CHECKED_KEY = "autoRide.checked"
        const val PENDING_KEY = "autoRide.pending"
        const val OFF_KEY = "autoRide.off"
        const val CLOSED_KEY = "autoRide.closed"
        const val NOT_ON_IT_KEY = "autoRide.notOnIt"
        const val TURNED_OFF_KEY = "autoRide.turnedOffAt"
        const val STRIP_DUE_KEY = "autoRide.stripDue"
        const val STRIP_ANSWERED_KEY = "autoRide.stripAnswered"

        /** Two Not on it within 14 days turn Ride starts by itself off (TT-243). */
        const val NOT_ON_IT_LIMIT = 2
        const val NOT_ON_IT_WINDOW_SECONDS = 14 * 24 * 3600.0

        private fun key(ride: Ride) = "${ride.serviceDate}|${ride.tripId}|${ride.originId}"
    }
}

/**
 * The trains declined today (the iPhone's `DetectionStore.silence`, `detect.silenced`): the departure card's No, Not on it,
 * the undo by itself and the wrong train's ending. The automatic ride's watch arms nothing for such a train that day.
 */
class DeclinedTrains(private val preferences: SharedPreferences?) {
    private val memory = mutableSetOf<String>()

    fun decline(key: TripKey, today: ServiceDay) {
        val kept = (ids() + id(key)).filter { it.startsWith("${today.dateKey}|") }.toSet()
        if (preferences == null) {
            memory.clear()
            memory += kept
        } else {
            preferences.edit().putString(KEY, kept.joinToString(",")).apply()
        }
    }

    fun isDeclined(key: TripKey): Boolean = id(key) in ids()

    private fun ids(): Set<String> =
        preferences?.getString(KEY, null)?.split(',')?.filter { it.isNotEmpty() }?.toSet() ?: memory.toSet()

    private fun id(key: TripKey) = "${key.serviceDay.dateKey}|${key.tripId}"

    companion object {
        const val KEY = "detect.silenced"
    }
}
