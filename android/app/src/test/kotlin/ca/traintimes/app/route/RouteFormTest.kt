package ca.traintimes.app.route

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.station
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.rules.StationSuggestions.Field
import ca.traintimes.shared.schedule.GoNetworkStations
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteFormTest {
    private val haptics = FakeHaptics()
    private val analytics = RecordingAnalytics.install()

    @After
    fun tearDown() = Analytics.reset()

    private fun form() = RouteForm(route = null, repository = GoNetworkStations, recents = RecentRoutes(null), haptics = haptics)

    @Test
    fun fromPickedFirstMovesOnToToThenShowTrainsGivesTheLine() = runTest {
        val form = form()
        form.loadStations()
        assertFalse(form.appliesAtOnce)
        form.open(Field.FROM)
        assertFalse(form.pick(station("MI")))
        assertEquals(Field.TO, form.state.value.field)
        assertTrue(form.state.value.isPicking)
        assertNull(form.route())

        // The From station cannot be picked again.
        assertFalse(form.pick(station("MI")))
        assertTrue(form.state.value.isPicking)

        form.setQuery("uni")
        assertFalse(form.pickFirstMatch())
        assertFalse(form.state.value.isPicking)
        assertEquals(Route(station("MI"), GoNetwork.union, GoNetwork.line("LW")!!.line), form.route())
    }

    @Test
    fun theSwapTradesTheStationsWithTapAndIsCounted() {
        val form = form()
        form.preset(GoNetwork.union, null)
        form.swap()
        assertNull(form.state.value.from)
        assertEquals(GoNetwork.union, form.state.value.to)
        assertEquals(listOf("route_swapped"), analytics.events.map { it.name })
        assertEquals(listOf(HapticFeel.TAP to 310L), haptics.played)
    }

    @Test
    fun theSameStationTwiceCannotShowTrains() {
        val form = form()
        form.preset(station("OA"), station("OA"))
        assertTrue(form.state.value.isSameStation)
        assertFalse(form.state.value.canShowTrains)
    }
}
