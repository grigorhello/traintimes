package ca.traintimes.app.route

import android.content.SharedPreferences
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station

/**
 * The saved route (the iPhone's route store, D11): its stations and line by id and name, kept on the phone and opened
 * next time. In memory where it is given no preferences (previews, tests).
 */
class RouteStore(private val preferences: SharedPreferences?) {
    private var memory: Route? = null

    fun load(): Route? {
        val preferences = preferences ?: return memory
        val fromId = preferences.getString(FROM_ID, null) ?: return null
        val toId = preferences.getString(TO_ID, null) ?: return null
        val lineId = preferences.getString(LINE_ID, null)
        return Route(
            from = Station(fromId, preferences.getString(FROM_NAME, null).orEmpty()),
            to = Station(toId, preferences.getString(TO_NAME, null).orEmpty()),
            line = lineId?.let { Line(it, preferences.getString(LINE_NAME, null).orEmpty(), null) },
        )
    }

    fun save(route: Route) {
        memory = route
        val preferences = preferences ?: return
        preferences.edit()
            .putString(FROM_ID, route.from.id)
            .putString(FROM_NAME, route.from.name)
            .putString(TO_ID, route.to.id)
            .putString(TO_NAME, route.to.name)
            .putString(LINE_ID, route.line?.id)
            .putString(LINE_NAME, route.line?.name)
            .apply()
    }

    private companion object {
        const val FROM_ID = "route.from.id"
        const val FROM_NAME = "route.from.name"
        const val TO_ID = "route.to.id"
        const val TO_NAME = "route.to.name"
        const val LINE_ID = "route.line.id"
        const val LINE_NAME = "route.line.name"
    }
}
