package ca.traintimes.app.direction

import android.content.SharedPreferences
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.rules.DirectionRule
import ca.traintimes.shared.widgets.WidgetFile
import kotlin.time.Instant

/**
 * What Automatic direction keeps on the phone (the iPhone's `DirectionStore`, TT-234, D116; TT-315 on Android), under the
 * iPhone's keys: the rider's "off", when the app was last in view, a route chosen by hand, the Undo hour, the widgets'
 * morning way, whether the first turn's sheet was seen, the app's turns up to 8 and AUTO earned. No place and no reading.
 * Times are milliseconds since 1970. With no [preferences] it keeps everything in memory (tests).
 */
class DirectionStore(private val preferences: SharedPreferences?) {
    private val memory = mutableMapOf<String, Any>()

    /** AUTO earned in this run, before the write lands. */
    private var markedNow = false

    /** The rider turned Nearest station first off. */
    var isOff: Boolean
        get() = bool(OFF)
        set(value) = put(OFF, if (value) true else null)

    /** The first turn's sheet showed (TT-265, D135): it never comes by itself again. */
    var introSeen: Boolean
        get() = bool(INTRO)
        set(value) = put(INTRO, if (value) true else null)

    /** The switch button's AUTO is earned: the first turn by itself, a ride's proof or a first Switch, or any counted turn. */
    val hasMark: Boolean get() = markedNow || bool(MARK) || turnsCounted > 0

    fun earnMark() {
        markedNow = true
        if (!bool(MARK)) put(MARK, true)
    }

    /** The app's turns by itself, up to [DirectionRule.CAPSULE_TURNS]: "Now from …" shows on those only. */
    val turnsCounted: Int get() = (value(TURNS) as? Int) ?: 0

    fun countTurn() {
        val counted = turnsCounted
        if (counted < DirectionRule.CAPSULE_TURNS) put(TURNS, counted + 1)
    }

    /** The app went out of view now: a choice by hand is kept until 10 min after this. */
    fun leftView(now: Instant) = put(IN_VIEW, now.toEpochMilliseconds())

    fun choseByHand(now: Instant) = put(BY_HAND, now.toEpochMilliseconds())

    /** A route chosen by hand (or by a train's link) holds: the app has not been out of view for more than 10 min since. */
    fun holdsChoice(now: Instant): Boolean {
        val chosen = value(BY_HAND) as? Long ?: return false
        val time = now.toEpochMilliseconds()
        val lastSeen = maxOf(chosen, value(IN_VIEW) as? Long ?: chosen)
        // A choice stored under a later clock (Mock time set ahead, then off) is let go.
        if (chosen - time > CLOCK_SLACK_MS || time - lastSeen > DirectionRule.HAND_HOLD_SECONDS * 1000) {
            put(BY_HAND, null)
            return false
        }
        return true
    }

    /** Undo: the route does not turn between these two stations for an hour, either way. */
    fun startUndoHour(route: Route, now: Instant) {
        val until = now.toEpochMilliseconds() + (DirectionRule.UNDO_HOLD_SECONDS * 1000).toLong()
        put(UNDO, "$until|${pair(route)}")
    }

    fun holdsUndo(route: Route, now: Instant): Boolean {
        val stored = value(UNDO) as? String ?: return false
        val until = stored.substringBefore('|').toLongOrNull() ?: return false
        val left = until - now.toEpochMilliseconds()
        return stored.substringAfter('|') == pair(route) && left > 0 && left <= DirectionRule.UNDO_HOLD_SECONDS * 1000 + CLOCK_SLACK_MS
    }

    /** The widgets' morning way (D107): set by the rider's own choices only, so a turn by itself never flips it. */
    val morningWay: WidgetFile.RouteKey?
        get() {
            val ids = (value(MORNING) as? String)?.split('|')?.takeIf { it.size == 2 } ?: return null
            return WidgetFile.RouteKey(ids[0], ids[1])
        }

    fun setMorningWay(route: Route, now: Instant) {
        val key = WidgetFile.RouteKey(route.from.id, route.to.id)
        val way = if (ServiceDay.isBeforeNoon(now)) key else key.reversed
        put(MORNING, "${way.fromId}|${way.toId}")
    }

    private fun pair(route: Route) = listOf(route.from.id, route.to.id).sorted().joinToString("|")

    private fun bool(key: String) = value(key) as? Boolean ?: false

    private fun value(key: String): Any? {
        val preferences = preferences ?: return memory[key]
        return preferences.all[key]
    }

    private fun put(key: String, value: Any?) {
        val preferences = preferences
        if (preferences == null) {
            if (value == null) memory.remove(key) else memory[key] = value
            return
        }
        val editor = preferences.edit()
        when (value) {
            null -> editor.remove(key)
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            else -> editor.putString(key, value.toString())
        }
        editor.apply()
    }

    companion object {
        const val OFF = "direction.off"
        const val IN_VIEW = "direction.lastInView"
        const val BY_HAND = "direction.byHand"
        const val UNDO = "direction.undo"
        const val MORNING = "direction.morningWay"
        const val TURNS = "direction.turns"
        const val INTRO = "direction.introSeen"
        const val MARK = "direction.marked"

        /** A time stored this far ahead of the clock is a Mock time's, let go. */
        private const val CLOCK_SLACK_MS = 60_000L
    }
}
