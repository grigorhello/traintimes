package ca.traintimes.shared.widgets

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey

/**
 * The widgets' links (the iPhone's `WidgetLink`, TT-182): a train as `traintimes://trip?…`, a route as
 * `traintimes://route?…` and My trains as `traintimes://alerts`, with the notification payload's keys (D39). A widget
 * tags each with its name and Show ([tagged]), so the app counts the tap (`widget_opened`).
 */
object WidgetLink {
    const val SCHEME = "traintimes"

    /** Where a link goes. */
    sealed interface Target {
        /** Trip details for the train, on the route it was shown on. */
        data class Trip(val key: TripKey, val originId: String, val destinationId: String) : Target

        /** Schedule on the route at Now; with no route, the Schedule tab. */
        data class Route(val route: WidgetFile.RouteKey?) : Target

        /** The My trains tab. */
        data object Alerts : Target
    }

    fun trip(key: TripKey, route: WidgetFile.RouteKey): String = url(
        "trip",
        mapOf("tripId" to key.tripId, "serviceDate" to key.serviceDay.gtfsDate, "originId" to route.fromId, "destinationId" to route.toId),
    )

    fun route(route: WidgetFile.RouteKey?): String =
        url("route", route?.let { mapOf("originId" to it.fromId, "destinationId" to it.toId) } ?: emptyMap())

    fun alerts(): String = url("alerts", emptyMap())

    /** The link as a widget opens it: `source=widget`, the widget's name and its Show beside its own items. */
    fun tagged(link: String, widget: WidgetKind, mode: WidgetMode): String {
        val (host, items) = parse(link) ?: return link
        val kept = items.filterKeys { it !in setOf("source", "widget", "mode") }
        return url(host, kept + mapOf("source" to "widget", "widget" to widget.key, "mode" to mode.key))
    }

    /** Where a link goes; null for anything that is not one of these links. */
    fun target(link: String): Target? {
        val (host, items) = parse(link) ?: return null
        return when (host) {
            "trip" -> {
                val tripId = items["tripId"]?.takeIf { it.isNotEmpty() } ?: return null
                val day = items["serviceDate"]?.takeIf { it.length == 8 }?.toIntOrNull()?.let(ServiceDay::fromDateKey) ?: return null
                val origin = items["originId"]?.takeIf { it.isNotEmpty() } ?: return null
                val destination = items["destinationId"]?.takeIf { it.isNotEmpty() } ?: return null
                Target.Trip(TripKey(day, tripId), origin, destination)
            }
            "route" -> {
                val origin = items["originId"]
                val destination = items["destinationId"]
                Target.Route(
                    if (!origin.isNullOrEmpty() && !destination.isNullOrEmpty()) WidgetFile.RouteKey(origin, destination) else null,
                )
            }
            "alerts" -> Target.Alerts
            else -> null
        }
    }

    /** The widget a link was tapped on; null for every other link. */
    fun widget(link: String): WidgetKind? {
        val items = parse(link)?.second ?: return null
        if (items["source"] != "widget") return null
        return WidgetKind.of(items["widget"])
    }

    /** The Show of the widget a link was tapped on, `route` when it says none; null for every other link. */
    fun mode(link: String): WidgetMode? {
        widget(link) ?: return null
        return WidgetMode.of(parse(link)?.second?.get("mode")) ?: WidgetMode.ROUTE
    }

    private fun url(host: String, items: Map<String, String>): String {
        if (items.isEmpty()) return "$SCHEME://$host"
        val query = items.entries.sortedBy { it.key }.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        return "$SCHEME://$host?$query"
    }

    private fun parse(link: String): Pair<String, Map<String, String>>? {
        val prefix = "$SCHEME://"
        if (!link.startsWith(prefix)) return null
        val rest = link.removePrefix(prefix)
        val host = rest.substringBefore('?')
        val query = rest.substringAfter('?', "")
        val items = query.split('&').filter { it.isNotEmpty() }.associate { pair ->
            decode(pair.substringBefore('=')) to decode(pair.substringAfter('=', ""))
        }
        return host to items
    }

    private const val SAFE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    private fun encode(text: String): String = buildString {
        for (byte in text.encodeToByteArray()) {
            val char = byte.toInt().toChar()
            if (byte >= 0 && char in SAFE) append(char) else append('%').append((byte.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
        }
    }

    private fun decode(text: String): String {
        val bytes = ArrayList<Byte>(text.length)
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (char == '%' && index + 2 < text.length) {
                val value = text.substring(index + 1, index + 3).toIntOrNull(16)
                if (value != null) {
                    bytes.add(value.toByte())
                    index += 3
                    continue
                }
            }
            char.toString().encodeToByteArray().forEach(bytes::add)
            index += 1
        }
        return bytes.toByteArray().decodeToString()
    }
}
