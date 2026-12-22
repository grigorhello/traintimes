package ca.traintimes.shared.models

import ca.traintimes.shared.support.Samples
import ca.traintimes.shared.support.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GoNetworkTest {
    /** The iPhone's `GONetwork.swift`, read as text: every line's stations, as (id, name) tuples, in order. */
    private val iPhoneStops: Map<String, List<Pair<String, String>>> by lazy {
        val source = Samples.bytes("Sources/Core/Route/GONetwork.swift").decodeToString()
        val section = Regex("""^\s*"(\w+)": \[\n(.*?)^\s*],""", setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL))
        val tuple = Regex("""\("(\w+)", "([^"]+)"\)""")
        section.findAll(source).associate { match ->
            match.groupValues[1] to tuple.findAll(match.groupValues[2]).map { it.groupValues[1] to it.groupValues[2] }.toList()
        }
    }

    @Test
    fun theStationsAreTheIPhones() {
        assertEquals(7, iPhoneStops.size)
        for (line in GoNetwork.lines) {
            assertEquals(iPhoneStops[line.id], line.stations.map { it.id to it.name }, line.id)
        }
    }

    @Test
    fun theLinesRunWestToEastRoundUnion() {
        assertEquals(listOf("LW", "MI", "KI", "BR", "RH", "ST", "LE"), GoNetwork.lines.map { it.id })
        assertEquals("Lakeshore West", GoNetwork.line("LW")?.line?.name)
        assertNull(GoNetwork.line("XX"))
        assertEquals("UN", GoNetwork.union.id)
        assertEquals(7, GoNetwork.union.lines.size)
    }

    @Test
    fun beforeNoonTheFirstRouteRunsToUnion() {
        val day = ServiceDay(2026, 12, 22)
        val oakville = GoNetwork.line("LW")!!.stations.first { it.id == "OA" }
        val line = GoNetwork.line("LW")!!.line

        val morning = GoNetwork.firstRoute(oakville, line, day.at(11, 59))
        assertFalse(GoNetwork.unionIsFirst(day.at(11, 59)))
        assertEquals("OA", morning.from.id)
        assertEquals("UN", morning.to.id)
        assertEquals("LW", morning.line?.id)

        val noon = GoNetwork.firstRoute(oakville, line, day.at(12, 0))
        assertTrue(GoNetwork.unionIsFirst(day.at(12, 0)))
        assertEquals("UN", noon.from.id)
        assertEquals("OA", noon.to.id)
    }

    /** The iPhone's `RideExpressTests`, case for case (TT-232; Trip details' skips, TT-305). */
    @Test
    fun theLinesOrderGivesTheStationsBetweenTwoStops() {
        fun between(vararg stops: String, line: String = "LW") = GoNetwork.stationsBetween(stops.toList(), line)?.map { stretch -> stretch.map { it.id } }
        assertEquals(listOf(listOf("EX", "MI", "LO", "PO")), between("UN", "CL"))
        assertEquals(listOf(listOf("PO", "LO", "MI", "EX")), between("CL", "UN"), "Towards Union: in the order the train passes them")
        assertEquals(listOf(listOf("EX"), listOf("LO", "PO")), between("UN", "MI", "CL"))
        assertEquals(listOf(emptyList()), between("EX", "MI"), "Neighbours")
        assertNull(between("UN", "CL", line = "XX"), "A line the app does not know")
        assertNull(between("UN", "ZZ"), "A stop that is not on the line")
        assertNull(between("UN", "CL", "MI"), "Stops that do not run one way along it")
    }

    @Test
    fun goColoursAndTheDarkMix() {
        val lakeshoreWest = Line("LW", "Lakeshore West", "#000000")
        assertEquals(0x8B1A31, GoLineColor.rgb(lakeshoreWest))
        assertEquals(0x123456, GoLineColor.rgb(Line("ZZ", "Other", "#123456")))
        assertNull(GoLineColor.rgb(Line("ZZ", "Other", null)))
        // 42 % toward white, channel by channel, as the iPhone's `color(for:towardWhite:)`.
        assertEquals(0xBC7A88, GoLineColor.rgb(lakeshoreWest, towardWhite = 0.42))
        assertEquals(0x8B1A31, GoLineColor.rgb(lakeshoreWest, towardWhite = 0.0))
    }
}
