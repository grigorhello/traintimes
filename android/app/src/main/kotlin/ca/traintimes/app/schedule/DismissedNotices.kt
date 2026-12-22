package ca.traintimes.app.schedule

import android.content.SharedPreferences

/**
 * Line notice ids the rider dismissed (the iPhone's `DismissedNotices`, TT-132): hidden until a notice with a new id
 * arrives, after a relaunch too. The newest 50 are kept. In memory where it is given no preferences.
 */
class DismissedNotices(private val preferences: SharedPreferences?) {
    private var ids: List<String> = preferences?.getString(KEY, null)?.split("\n")?.filter { it.isNotEmpty() }.orEmpty()

    operator fun contains(id: String): Boolean = id in ids

    fun dismiss(id: String) {
        if (id in ids) return
        ids = (ids + id).takeLast(LIMIT)
        preferences?.edit()?.putString(KEY, ids.joinToString("\n"))?.apply()
    }

    private companion object {
        const val KEY = "notices.dismissed"
        const val LIMIT = 50
    }
}
