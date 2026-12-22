package ca.traintimes.app.app

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppModelTest {
    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun theFirstRouteIsSavedCountedAndAnsweredWithRailJoint() {
        val recording = RecordingAnalytics.install()
        val haptics = FakeHaptics()
        val store = RouteStore(null)
        val model = AppModel(store, haptics)
        assertNull(model.route.value)

        val line = GoNetwork.line("LW")!!
        val route = Route(line.stations.first { it.id == "OA" }, GoNetwork.union, line.line)
        model.setFirstRoute(route)

        assertEquals(route, model.route.value)
        assertEquals(route, store.load())
        assertEquals(listOf("route_set"), recording.events.map { it.name })
        assertEquals(true, recording.events.single().properties["is_first"])
        // Rail joint 260 ms after the tap, as the first trains land (D100).
        assertEquals(listOf(HapticFeel.RAIL_JOINT to 260L), haptics.played)

        // Only the first.
        model.setFirstRoute(route.copy(to = line.stations.first()))
        assertEquals(route, model.route.value)
        assertEquals(1, recording.events.size)
    }
}
