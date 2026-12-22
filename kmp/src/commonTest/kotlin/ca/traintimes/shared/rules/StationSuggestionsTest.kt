package ca.traintimes.shared.rules

import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.rules.StationSuggestions.Field
import ca.traintimes.shared.schedule.GoNetworkStations
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The iPhone's `RouteFormViewModelTests` list cases, on GO's network shipped in the app (TT-303, D166). */
class StationSuggestionsTest {
    private val stations = GoNetwork.stations
    private val union = GoNetwork.union
    private val oakville = stations.first { it.id == "OA" }

    private fun lists(
        field: Field,
        from: Station? = null,
        to: Station? = null,
        query: String = "",
        recents: List<Route> = emptyList(),
        current: Route? = null,
    ) = StationSuggestions(stations, recents, current, from, to, field, query)

    @Test
    fun typingFindsAWordPrefix() {
        assertEquals(listOf("Oakville GO"), lists(Field.FROM, query = "oak").allStations.map { it.station.name })
        assertEquals(listOf("Oakville GO"), lists(Field.FROM, query = "  OAK ").allStations.map { it.station.name })
        val none = lists(Field.FROM, query = "zzz")
        assertTrue(none.allStations.isEmpty())
        assertTrue(none.hasNoMatch)
    }

    @Test
    fun allStationsAreAlphabeticalWithLineContext() {
        val rows = lists(Field.FROM).allStations
        assertEquals(listOf("Acton GO", "Agincourt GO", "Ajax GO"), rows.take(3).map { it.station.name })
        assertEquals(listOf("Kitchener"), rows.first().lines)
        assertTrue(rows.first { it.station.id == "UN" }.isAllLines)
        assertFalse(rows.first().isAllLines)
        assertEquals(stations.size, rows.size)
    }

    @Test
    fun unionComesFirstWhenChoosingTo() {
        assertEquals("UN", lists(Field.TO).allStations.first().station.id)
        val fromUnion = lists(Field.TO, from = union)
        assertTrue(fromUnion.allStations.none { it.station.id == "UN" } && fromUnion.lineSections.flatMap { it.rows }.none { it.station.id == "UN" })
    }

    @Test
    fun sameLineStationsComeFirstFromUnionOutward() {
        val choosing = lists(Field.TO, from = oakville)
        assertEquals(listOf("LW"), choosing.lineSections.map { it.line.id })
        val ids = choosing.lineSections.first().rows.map { it.station.id }
        assertEquals(listOf("UN", "EX", "MI", "LO", "PO", "CL", "BO"), ids.take(7))
        assertFalse("OA" in ids)
        val others = choosing.allStations
        assertTrue(others.none { "Lakeshore West" in it.station.lines })
        assertEquals(stations.size - 1, ids.size + others.size)
    }

    @Test
    fun aSavedRoutesStationTakesItsLinesFromTheList() {
        val saved = Route(Station("OA", "Oakville"), Station("UN", "Union"), null)
        val choosingFrom = lists(Field.FROM, saved.from, saved.to)
        assertEquals(listOf("LW", "MI", "KI", "BR", "RH", "ST", "LE"), choosingFrom.lineSections.map { it.line.id })
        assertTrue(choosingFrom.allStations.isEmpty())
        assertEquals(listOf("LW"), lists(Field.TO, saved.from, saved.to).lineSections.map { it.line.id })
    }

    @Test
    fun searchRanksSameLineMatchesFirst() {
        val choosing = lists(Field.TO, from = oakville, query = "b")
        assertEquals(listOf("Long Branch GO", "Bronte GO", "Burlington GO"), choosing.lineSections.first().rows.map { it.station.name })
        assertTrue(choosing.allStations.any { it.station.name == "Bramalea GO" })
        assertEquals("Long Branch GO", choosing.firstMatch?.name)
    }

    @Test
    fun otherFieldsStationIsGreyedAndCannotBePicked() {
        val route = Route(oakville, union, null)
        val choosing = lists(Field.FROM, oakville, union, recents = listOf(route), current = route)
        val row = choosing.yourStations.first { it.station.id == "UN" }
        assertTrue(row.isDisabled)
        assertTrue(choosing.isTaken(union))
        assertFalse(choosing.yourStations.any { it.station.id == "OA" }, "the field's own station is not listed")
    }

    @Test
    fun recentIsScheduleOnlyAndHidesWhileTyping() {
        val shown = Route(oakville, union, null)
        val back = Route(union, oakville, null)
        val other = Route(union, stations.first { it.id == "BU" }, null)
        val recents = listOf(shown, back, other)
        assertEquals(listOf(back, other), lists(Field.FROM, oakville, union, recents = recents, current = shown).suggestedRoutes)
        assertTrue(lists(Field.FROM, oakville, union, query = "o", recents = recents, current = shown).suggestedRoutes.isEmpty())
        assertTrue(lists(Field.FROM, recents = recents).suggestedRoutes.isEmpty(), "first use lists no Recent routes")
        assertEquals(
            listOf("Burlington GO", "Oakville GO", "Union Station GO"),
            lists(Field.FROM, recents = recents).yourStations.map { it.station.name },
        )
    }

    @Test
    fun firstMatchSkipsNothingTyped() {
        assertNull(lists(Field.FROM).firstMatch)
    }

    @Test
    fun aRouteGetsTheLineServingBoth() = runTest {
        val route = GoNetworkStations.route(Station("OA", "Oakville GO"), Station("UN", "Union Station GO"))
        assertEquals(Line("LW", "Lakeshore West", null), route.line)
        assertEquals(listOf("Lakeshore West"), route.from.lines)
        assertNull(GoNetworkStations.route(oakville, stations.first { it.id == "ML" }).line)
        assertEquals("MI", GoNetworkStations.route(union, stations.first { it.id == "ML" }).line?.id)
    }
}
