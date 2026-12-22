package ca.traintimes.app.route

import android.content.SharedPreferences
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.rules.isSameDirection

/**
 * The routes opened last, newest first (the iPhone's `RecentRoutes`, D48): the picker's Recent group and Your stations.
 * Each direction is its own route; the newest four are kept, three shown. In memory where it is given no preferences.
 */
class RecentRoutes(private val preferences: SharedPreferences?) {
    var routes: List<Route> = load()
        private set

    /** Puts the route first, dropping an older copy of the same direction. */
    fun record(route: Route) {
        if (routes.firstOrNull()?.isSameDirection(route) == true) return
        routes = (listOf(route) + routes.filterNot { it.isSameDirection(route) }).take(LIMIT)
        preferences?.edit()?.putString(KEY, routes.joinToString("\n", transform = ::encode))?.apply()
    }

    private fun load(): List<Route> =
        preferences?.getString(KEY, null).orEmpty().lines().mapNotNull(::decode).take(LIMIT)

    private fun encode(route: Route): String = listOf(
        route.from.id, route.from.name, route.to.id, route.to.name, route.line?.id.orEmpty(), route.line?.name.orEmpty(),
    ).joinToString("\t")

    private fun decode(text: String): Route? {
        val parts = text.split("\t")
        if (parts.size != 6 || parts[0].isEmpty() || parts[2].isEmpty()) return null
        val line = if (parts[4].isEmpty()) null else Line(parts[4], parts[5], null)
        return Route(Station(parts[0], parts[1]), Station(parts[2], parts[3]), line)
    }

    companion object {
        const val KEY = "route.recent"
        const val LIMIT = 4
    }
}
