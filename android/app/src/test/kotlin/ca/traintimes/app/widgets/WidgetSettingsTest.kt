package ca.traintimes.app.widgets

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.widgets.WidgetFile
import ca.traintimes.shared.widgets.WidgetKind
import ca.traintimes.shared.widgets.WidgetMode
import ca.traintimes.shared.widgets.WidgetSecondRoute
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Edit widget's choices, the minute alarm and `widgets_placed` (TT-309, D171). */
class WidgetSettingsTest {
    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun aWidgetKeepsItsChoicesAndForgetsThemWhenRemoved() {
        val configs = WidgetConfigs(MemoryPreferences())
        assertEquals(WidgetConfig(), configs.of(7))
        val config = WidgetConfig(WidgetMode.ROUTE, "OA", "UN", turnsAround = false, WidgetConfig.Also.ANOTHER, "UN", "AU")
        configs.save(7, config)
        assertEquals(config, configs.of(7))
        configs.delete(7)
        assertEquals(WidgetConfig(), configs.of(7))
    }

    @Test
    fun theSecondRouteIsForDeparturesAndTheLargeShowingARoute() {
        val config = WidgetConfig(WidgetMode.ROUTE, "OA", "UN")
        assertEquals(WidgetFile.RouteKey("OA", "UN"), config.route)
        assertEquals(WidgetSecondRoute.WayBack, config.second(WidgetKind.DEPARTURES))
        assertNull(config.second(WidgetKind.NEXT_TRAIN))
        assertNull(config.copy(show = WidgetMode.MY_TRAINS).second(WidgetKind.LARGE))
        assertNull(config.copy(also = WidgetConfig.Also.NOTHING).second(WidgetKind.LARGE))
        val other = config.copy(also = WidgetConfig.Also.ANOTHER, alsoFrom = "UN", alsoTo = "AU")
        assertEquals(WidgetSecondRoute.Other(WidgetFile.RouteKey("UN", "AU")), other.second(WidgetKind.LARGE))
        assertEquals(listOf("OA-UN", "UN-AU"), other.routes(WidgetKind.LARGE).map { "${it.from.id}-${it.to.id}" })
        assertTrue(WidgetConfig().routes(WidgetKind.LARGE).isEmpty())
    }

    @Test
    fun theAlarmRingsAtTheMinuteOrInStagesWithoutExactAlarms() {
        assertEquals(60_000L, WidgetUpdates.nextTrigger(0, 60_000, exact = true))
        // Inexact alarms may ring up to 75 % of their lead late: each stage still rings by the boundary.
        val stage = WidgetUpdates.nextTrigger(0, 60_000, exact = false)
        assertTrue(stage < 60_000 && stage + (stage * 0.75).toLong() <= 60_000)
        assertEquals(60_000L, WidgetUpdates.nextTrigger(55_000, 60_000, exact = false))
    }

    @Test
    fun widgetsPlacedGoesOncePerChangeOfCounts() {
        val recording = RecordingAnalytics.install()
        val placed = WidgetsPlacedCount(MemoryPreferences())
        val small = PlacedWidget(WidgetKind.NEXT_TRAIN, 1, WidgetConfig())
        val large = PlacedWidget(WidgetKind.LARGE, 2, WidgetConfig(WidgetMode.ROUTE, "OA", "UN"))
        placed.report(listOf(small, large))
        placed.report(listOf(small, large))
        assertEquals(1, recording.events.size)
        assertEquals(
            mapOf("next_train" to 1, "departures" to 0, "lock" to 0, "my_trains" to 1, "route" to 1, "large" to 1, "two_routes" to 1),
            recording.events.single().properties,
        )
        placed.report(listOf(small))
        assertEquals(2, recording.events.size)
    }
}
