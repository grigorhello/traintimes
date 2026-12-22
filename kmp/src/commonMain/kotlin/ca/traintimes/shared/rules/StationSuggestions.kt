package ca.traintimes.shared.rules

import ca.traintimes.shared.models.GoLineColor
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.StationNames

/** Same stations in the same direction: each direction is its own recent route (D48). */
fun Route.isSameDirection(other: Route): Boolean = from.id == other.from.id && to.id == other.to.id

/**
 * What the inline station picker lists under the route card (the iPhone's `RouteFormViewModel` lists, TT-161, D54,
 * TT-200, D83): Recent routes (Schedule only, before typing), Your stations (those of the recent routes), then All
 * stations, each filtered by the typed text. Once the other field holds a station, All stations gives way to a section
 * per line of that station, from Union outward, then Other stations. The station the field holds is never listed; the
 * other field's station is listed greyed and cannot be picked.
 */
class StationSuggestions(
    /** Every station, alphabetically. */
    private val stations: List<Station>,
    /** The routes opened last, newest first. */
    private val recents: List<Route>,
    /** The route on screen when the picker opens from Schedule; null on first use, which lists no Recent routes. */
    private val current: Route?,
    private val from: Station?,
    private val to: Station?,
    private val field: Field,
    query: String,
) {
    enum class Field { FROM, TO }

    /** One station row: its line context is `lines` ("Lakeshore West"), or "All lines" where `isAllLines`. */
    data class Row(
        val station: Station,
        val lines: List<String>,
        val isAllLines: Boolean,
        /** In one of the recent routes. */
        val isRecent: Boolean,
        /** The other field already holds this station: greyed, "Same as To", not pickable. */
        val isDisabled: Boolean,
    )

    /** The stations on one line of the other field's station, from Union outward. */
    data class LineSection(val line: Line, val rows: List<Row>)

    private val text = query.trim()
    private val recentIds: Set<String> = recents.flatMap { listOf(it.from.id, it.to.id) }.toSet()
    private val allLines: Set<String> = stations.flatMap { it.lines }.toSet()
    private val own: Station? = if (field == Field.FROM) from else to
    private val taken: Station? = if (field == Field.FROM) to else from

    /** The Recent group: up to three routes, newest first, without the one on screen; Schedule only, before typing. */
    val suggestedRoutes: List<Route> =
        if (current == null || text.isNotEmpty()) emptyList()
        else recents.filterNot { it.isSameDirection(current) }.take(SHOWN_RECENTS)

    /** Stations in the recent routes, alphabetically. */
    val yourStations: List<Row> = rows(stations.filter { it.id in recentIds })

    /** The other field's station with its lines from the station list (a saved route's station carries none). */
    private val other: Station? = taken?.let { held -> stations.firstOrNull { it.id == held.id } }

    val lineSections: List<LineSection> = other?.let { other ->
        GoLineColor.lines.filter { (_, name) -> name in other.lines }.mapNotNull { (id, name) ->
            val list = stations.filter { it.id != other.id && name in it.lines }
            val found = rows(fromUnionOutward(list, name))
            if (found.isEmpty()) null else LineSection(Line(id, name, null), found)
        }
    } ?: emptyList()

    /**
     * Every station alphabetically; when choosing To, Union comes first unless it is the From station. Once the other
     * field's station has line sections, only the stations on none of its lines (Other stations).
     */
    val allStations: List<Row> = run {
        val shared = other?.lines?.toSet().orEmpty()
        if (shared.isNotEmpty()) return@run rows(stations.filter { station -> station.lines.none { it in shared } })
        val list = stations.toMutableList()
        if (field == Field.TO && from?.id != UNION) {
            val index = list.indexOfFirst { it.id == UNION }
            if (index > 0) list.add(0, list.removeAt(index))
        }
        rows(list)
    }

    /** Nothing in the picker matches the typed text. */
    val hasNoMatch: Boolean =
        stations.isNotEmpty() && suggestedRoutes.isEmpty() && yourStations.isEmpty() && lineSections.isEmpty() && allStations.isEmpty()

    /** The first station the typed text finds, which the keyboard's Done picks; null with nothing typed. */
    val firstMatch: Station? =
        if (text.isEmpty()) null
        else (yourStations + lineSections.flatMap { it.rows } + allStations).firstOrNull { !it.isDisabled }?.station

    /** Whether picking `station` is allowed: the other field's station is not. */
    fun isTaken(station: Station): Boolean = station.id == taken?.id

    /** Filters by the typed text (a word prefix, case and accent insensitive), leaves out the field's own station. */
    private fun rows(list: List<Station>): List<Row> = list
        .filter { it.id != own?.id }
        .filter { text.isEmpty() || StationNames.matches(it.name, text) }
        .map { station ->
            Row(
                station = station,
                lines = station.lines,
                isAllLines = allLines.size > 1 && station.lines.toSet() == allLines,
                isRecent = station.id in recentIds,
                isDisabled = isTaken(station),
            )
        }

    /** Union first, then in the order the line's trains reach them: metres from the GTFS feed, else GO's network order. */
    private fun fromUnionOutward(list: List<Station>, line: String): List<Station> {
        val (union, rest) = list.partition { it.id == UNION }
        val distances = rest.map { it.distanceFromUnion[line] }
        if (distances.all { it != null }) return union + rest.zip(distances).sortedBy { it.second }.map { it.first }
        val places = rest.map { GoNetwork.placeFromUnion(it.id, line) }
        if (places.all { it != null }) return union + rest.zip(places).sortedBy { it.second }.map { it.first }
        return union + rest
    }

    companion object {
        /** Suggested first when choosing To: Union Station GO. */
        const val UNION = "UN"
        /** The Recent group's rows at most. */
        const val SHOWN_RECENTS = 3
    }
}
