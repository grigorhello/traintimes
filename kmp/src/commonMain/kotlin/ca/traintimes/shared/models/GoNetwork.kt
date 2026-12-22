package ca.traintimes.shared.models

import kotlin.time.Instant

/**
 * GO's seven rail lines and their stations, shipped in the app (the iPhone's `GONetwork`, TT-206): the first launch lists
 * a line's stations at once, with the timetable not downloaded yet. Ids and names are the GO GTFS feed's (Nov 4, 2026);
 * each line runs from Union outward in the order its trains call. `GoNetworkTest` reads the iPhone's Swift file and
 * fails when the two lists differ.
 */
object GoNetwork {
    /** A line with its stations from Union outward; Union itself is not listed. */
    data class LineStations(val line: Line, val stations: List<Station>) {
        val id: String get() = line.id
    }

    /** Station id and name by line id, from Union outward. Declared first: [lines] reads it as the object starts. */
    private val stops: Map<String, List<Pair<String, String>>> = mapOf(
        "LW" to listOf(
            "EX" to "Exhibition GO",
            "MI" to "Mimico GO",
            "LO" to "Long Branch GO",
            "PO" to "Port Credit GO",
            "CL" to "Clarkson GO",
            "OA" to "Oakville GO",
            "BO" to "Bronte GO",
            "AP" to "Appleby GO",
            "BU" to "Burlington GO",
            "AL" to "Aldershot GO",
            "WR" to "West Harbour GO",
            "HA" to "Hamilton GO Centre",
            "CF" to "Confederation GO",
            "SCTH" to "St. Catharines GO",
            "NI" to "Niagara Falls GO",
        ),
        "MI" to listOf(
            "KP" to "Kipling GO",
            "DI" to "Dixie GO",
            "CO" to "Cooksville GO",
            "ER" to "Erindale GO",
            "SR" to "Streetsville GO",
            "ME" to "Meadowvale GO",
            "LS" to "Lisgar GO",
            "ML" to "Milton GO",
        ),
        "KI" to listOf(
            "BL" to "Bloor GO",
            "MD" to "Mount Dennis GO",
            "WE" to "Weston GO",
            "ET" to "Etobicoke North GO",
            "MA" to "Malton GO",
            "BE" to "Bramalea GO",
            "BR" to "Brampton Innovation District GO",
            "MO" to "Mount Pleasant GO",
            "GE" to "Georgetown GO",
            "AC" to "Acton GO",
            "GL" to "Guelph Central GO",
            "KI" to "Kitchener GO",
            "SF" to "Stratford GO",
        ),
        "BR" to listOf(
            "DW" to "Downsview Park GO",
            "RU" to "Rutherford GO",
            "MP" to "Maple GO",
            "KC" to "King City GO",
            "AU" to "Aurora GO",
            "NE" to "Newmarket GO",
            "EA" to "East Gwillimbury GO",
            "BD" to "Bradford GO",
            "BA" to "Barrie South GO",
            "AD" to "Allandale Waterfront GO",
        ),
        "RH" to listOf(
            "OR" to "Oriole GO",
            "OL" to "Old Cummer GO",
            "LA" to "Langstaff GO",
            "RI" to "Richmond Hill GO",
            "GO" to "Gormley GO",
            "BM" to "Bloomington GO",
        ),
        "ST" to listOf(
            "KE" to "Kennedy GO",
            "AG" to "Agincourt GO",
            "MK" to "Milliken GO",
            "UI" to "Unionville GO",
            "CE" to "Centennial GO",
            "MR" to "Markham GO",
            "MJ" to "Mount Joy GO",
            "ST" to "Stouffville GO",
            "LI" to "Old Elm GO",
        ),
        "LE" to listOf(
            "DA" to "Danforth GO",
            "SC" to "Scarborough GO",
            "EG" to "Eglinton GO",
            "GU" to "Guildwood GO",
            "RO" to "Rouge Hill GO",
            "PIN" to "Pickering GO",
            "AJ" to "Ajax GO",
            "WH" to "Whitby GO",
            "OS" to "Durham College Oshawa GO",
        ),
    )

    /** Union Station GO, where every line meets. */
    val union = Station(id = "UN", name = "Union Station GO", lines = GoLineColor.lines.map { it.second })

    /** The seven lines in GO's map order round Union, west to east ([GoLineColor.lines]): LW, MI, KI, BR, RH, ST, LE. */
    val lines: List<LineStations> = GoLineColor.lines.map { (id, name) ->
        LineStations(
            line = Line(id = id, name = name, colorHex = null),
            stations = stops.getValue(id).map { (stationId, stationName) ->
                Station(id = stationId, name = stationName, lines = listOf(name))
            },
        )
    }

    fun line(id: String): LineStations? = lines.firstOrNull { it.id == id }

    /**
     * Every station, Union included, alphabetically, each with the lines that serve it: the station picker's list on
     * Android, which needs no timetable (TT-303, D166). Only Union is on more than one line.
     */
    val stations: List<Station> by lazy { (listOf(union) + lines.flatMap { it.stations }).sortedBy { it.name } }

    /** The line whose trains call at both stations, the first in GO's map order; null when none does. */
    fun lineServing(a: String, b: String): Line? = lines.firstOrNull { entry ->
        listOf(a, b).all { id -> id == union.id || entry.stations.any { it.id == id } }
    }?.line

    /** A station's place on the line counted from Union outward: Union 0, the first station out 1; null off the line. */
    fun placeFromUnion(stationId: String, lineName: String): Int? {
        if (stationId == union.id) return 0
        val entry = lines.firstOrNull { it.line.name == lineName } ?: return null
        val index = entry.stations.indexOfFirst { it.id == stationId }
        return if (index < 0) null else index + 1
    }

    /**
     * The stations of line [lineId] between each stop of [stops] (station ids, in the order the train calls) and the next
     * one, in the order the train passes them: one list per stretch, empty where the two are neighbours (the iPhone's
     * `GONetwork.stationsBetween`, TT-232, D111). Null when the order is not known: the line is not in the app, a stop is
     * not on it, or the stops do not run one way along it.
     */
    fun stationsBetween(stops: List<String>, lineId: String): List<List<Station>>? {
        if (stops.size < 2) return null
        val line = line(lineId) ?: return null
        val order = listOf(union) + line.stations
        val indices = stops.map { stop -> order.indexOfFirst { it.id == stop } }
        if (indices.any { it < 0 }) return null
        val pairs = indices.zipWithNext()
        val ascends = indices[1] > indices[0]
        if (!pairs.all { (from, to) -> if (ascends) to > from else to < from }) return null
        return pairs.map { (from, to) ->
            if (ascends) order.subList(from + 1, to) else order.subList(to + 1, from).reversed()
        }
    }

    /** Before 12 PM in Toronto the first route runs from your station to Union, from noon on from Union to it (D94). */
    fun unionIsFirst(now: Instant): Boolean = !ServiceDay.isBeforeNoon(now)

    /** The first route: Union and `station` on `line`, in the direction of the hour. */
    fun firstRoute(station: Station, line: Line, now: Instant): Route =
        if (unionIsFirst(now)) Route(from = union, to = station, line = line) else Route(from = station, to = union, line = line)
}

/**
 * GO Transit's own line colours (D49), keyed by line id: riders know the lines by them, and the feed's `route_color`
 * differs. A line it does not list uses the feed's colour. Colours are 0xRRGGBB; the app turns them into its own colour
 * type.
 */
object GoLineColor {
    val rgb: Map<String, Int> = mapOf(
        "LW" to 0x8B1A31,  // Lakeshore West
        "LE" to 0xEA3624,  // Lakeshore East
        "MI" to 0xE6853E,  // Milton
        "KI" to 0x3A8346,  // Kitchener
        "RH" to 0x4397C3,  // Richmond Hill
        "BR" to 0x143664,  // Barrie
        "ST" to 0x724715,  // Stouffville
    )

    /** GO's lines, clockwise round Union as on GO's own map (TT-200, D83). */
    val lines: List<Pair<String, String>> = listOf(
        "LW" to "Lakeshore West", "MI" to "Milton", "KI" to "Kitchener", "BR" to "Barrie",
        "RH" to "Richmond Hill", "ST" to "Stouffville", "LE" to "Lakeshore East",
    )

    /** The line's colour as 0xRRGGBB: GO's, else the feed's, else null (the app draws ink-secondary). */
    fun rgb(line: Line): Int? = rgb[line.id] ?: line.colorHex?.let(::parseHex)

    /**
     * The line's colour mixed toward white by `amount` (0 to 1, in sRGB like CSS `color-mix`): the first launch's lines
     * and rails in dark mode take 42 % (TT-206).
     */
    fun rgb(line: Line, towardWhite: Double): Int? {
        val value = rgb(line) ?: return null
        if (towardWhite <= 0) return value
        fun mix(shift: Int): Int {
            val channel = ((value shr shift) and 0xFF) / 255.0
            return kotlin.math.round((channel + (1 - channel) * towardWhite) * 255).toInt() shl shift
        }
        return mix(16) or mix(8) or mix(0)
    }

    private fun parseHex(hex: String): Int? {
        val digits = hex.removePrefix("#")
        return if (digits.length == 6) digits.toIntOrNull(16) else null
    }
}
