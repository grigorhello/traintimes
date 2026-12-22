package ca.traintimes.app.widgets

import android.content.SharedPreferences
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.widgets.WidgetFile
import ca.traintimes.shared.widgets.WidgetKind
import ca.traintimes.shared.widgets.WidgetMode
import ca.traintimes.shared.widgets.WidgetSecondRoute

/**
 * One placed widget's choices in Edit widget (the iPhone's `TrainWidgetIntent`, TT-183, D113; TT-257, D131; TT-258,
 * D132): Show (My trains by default), From and To (none: the app's open route), Turn around at 12 PM (on), and for
 * Departures and the large one Also show (the way back by default) with its own From and To.
 */
data class WidgetConfig(
    val show: WidgetMode = WidgetMode.MY_TRAINS,
    val from: String? = null,
    val to: String? = null,
    val turnsAround: Boolean = true,
    val also: Also = Also.WAY_BACK,
    val alsoFrom: String? = null,
    val alsoTo: String? = null,
) {
    enum class Also(val key: String) { WAY_BACK("way_back"), ANOTHER("another"), NOTHING("nothing") }

    /** The widget's own route; null shows the open route. */
    val route: WidgetFile.RouteKey?
        get() = if (from != null && to != null && from != to) WidgetFile.RouteKey(from, to) else null

    /** The second route for [kind] (Departures and the large only, as on the iPhone), only while the widget shows a route. */
    fun second(kind: WidgetKind): WidgetSecondRoute? {
        if (kind == WidgetKind.NEXT_TRAIN || show != WidgetMode.ROUTE) return null
        return when (also) {
            Also.WAY_BACK -> WidgetSecondRoute.WayBack
            Also.NOTHING -> null
            Also.ANOTHER -> if (alsoFrom != null && alsoTo != null && alsoFrom != alsoTo) {
                WidgetSecondRoute.Other(WidgetFile.RouteKey(alsoFrom, alsoTo))
            } else {
                null
            }
        }
    }

    /** The routes the widget file must hold for this widget, as the app's routes. */
    fun routes(kind: WidgetKind): List<Route> {
        if (show != WidgetMode.ROUTE) return emptyList()
        val second = (second(kind) as? WidgetSecondRoute.Other)?.route
        return listOfNotNull(route, second).mapNotNull { routeOf(it.fromId, it.toId) }
    }

    companion object {
        /** A route between two stations of GO's network, with the line that serves both. */
        fun routeOf(fromId: String, toId: String): Route? {
            val from = GoNetwork.stations.firstOrNull { it.id == fromId } ?: return null
            val to = GoNetwork.stations.firstOrNull { it.id == toId } ?: return null
            return Route(from, to, GoNetwork.lineServing(fromId, toId))
        }
    }
}

/** Each placed widget's [WidgetConfig], kept by its app widget id in the app's preferences. */
class WidgetConfigs(private val preferences: SharedPreferences) {
    /** Whether Edit widget has saved this widget's choices; a widget placed and not set up shows the defaults. */
    fun isSaved(id: Int): Boolean = preferences.contains("widget.$id.show")

    fun of(id: Int): WidgetConfig {
        val prefix = "widget.$id."
        if (!isSaved(id)) return WidgetConfig()
        return WidgetConfig(
            show = WidgetMode.of(preferences.getString("${prefix}show", null)) ?: WidgetMode.MY_TRAINS,
            from = preferences.getString("${prefix}from", null),
            to = preferences.getString("${prefix}to", null),
            turnsAround = preferences.getBoolean("${prefix}turnsAround", true),
            also = WidgetConfig.Also.entries.firstOrNull { it.key == preferences.getString("${prefix}also", null) } ?: WidgetConfig.Also.WAY_BACK,
            alsoFrom = preferences.getString("${prefix}alsoFrom", null),
            alsoTo = preferences.getString("${prefix}alsoTo", null),
        )
    }

    fun save(id: Int, config: WidgetConfig) {
        val prefix = "widget.$id."
        preferences.edit()
            .putString("${prefix}show", config.show.key)
            .putString("${prefix}from", config.from)
            .putString("${prefix}to", config.to)
            .putBoolean("${prefix}turnsAround", config.turnsAround)
            .putString("${prefix}also", config.also.key)
            .putString("${prefix}alsoFrom", config.alsoFrom)
            .putString("${prefix}alsoTo", config.alsoTo)
            .apply()
    }

    fun delete(id: Int) {
        val prefix = "widget.$id."
        val editor = preferences.edit()
        preferences.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove)
        editor.apply()
    }
}
