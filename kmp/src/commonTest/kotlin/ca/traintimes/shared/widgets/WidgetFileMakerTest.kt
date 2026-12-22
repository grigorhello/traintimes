package ca.traintimes.shared.widgets

import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.schedule.FixtureScheduleRepository
import ca.traintimes.shared.support.Samples
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The widget file the Android app writes (TT-309, the iPhone's `WidgetFileWriter` contents, D107, D131). */
class WidgetFileMakerTest {
    private val repository = FixtureScheduleRepository(Samples.bytes("design/handoff/Fixtures.json").decodeToString())

    private fun saved(paused: Boolean = false): AlertRule {
        val route = repository.route
        return AlertRule(
            id = "a",
            kind = AlertRule.Kind.REPEATING,
            tripId = "LW-0758-20261105",
            serviceDate = repository.serviceDay.gtfsDate,
            line = route.line?.id ?: "",
            scheduledDeparture = repository.serviceDay.date(7, 58),
            origin = AlertRule.Stop(route.from.id, route.from.name),
            destination = AlertRule.Stop(route.to.id, route.to.name),
            weekdays = listOf(5, 1, 2, 3, 4),
            paused = paused,
        )
    }

    @Test
    fun writesTheOpenRouteBothWaysWithItsSavedTrain() = runTest {
        val rule = saved()
        val file = WidgetFileMaker.make(repository, repository.now, repository.route, emptyList(), listOf(rule)) { trip, route ->
            rule.takeIf { it.covers(trip, route) }
        }
        val day = repository.serviceDay
        assertEquals(day, file.firstDay)
        assertEquals(day.adding(WidgetFileMaker.DAYS - 1), file.lastDay)
        assertEquals(1, file.routes.size)
        val timetable = file.routes.single()
        assertEquals(repository.route.from.id, timetable.from.id)
        assertTrue(timetable.outbound.isNotEmpty())
        // The fixture is one way only: the way back is written, empty.
        assertTrue(timetable.inbound.isEmpty())
        val alerted = timetable.outbound.filter { it.isAlerted }
        assertTrue(alerted.isNotEmpty())
        assertTrue(alerted.all { it.alertId == "a" && it.departure.toString().contains("T12:58") })
        // Before noon the open route is written as it shows.
        assertEquals(WidgetFile.RouteKey(repository.route.from.id, repository.route.to.id), file.openRoute)
        assertEquals(listOf(WidgetFile.SavedDays("a", listOf(1, 2, 3, 4, 5), words = "Mon to Fri")), file.alerts)
        assertEquals(file, WidgetFile.decode(file.encoded()))
    }

    @Test
    fun afterNoonTheOpenRouteIsWrittenTheOtherWayAndAPausedAlertIsLeftOut() = runTest {
        val rule = saved(paused = true)
        val file = WidgetFileMaker.make(repository, repository.serviceDay.date(13, 0), repository.route, emptyList(), listOf(rule)) { _, _ -> null }
        assertEquals(WidgetFile.RouteKey(repository.route.to.id, repository.route.from.id), file.openRoute)
        assertTrue(file.alerts.isEmpty())
        assertTrue(file.routes.single().outbound.none { it.isAlerted })
    }

    @Test
    fun theRidersOwnMorningWayWinsSoATurnNeverFlipsTheWidgets() = runTest {
        val way = WidgetFile.RouteKey(repository.route.from.id, repository.route.to.id)
        val turned = repository.route.copy(from = repository.route.to, to = repository.route.from)
        val file = WidgetFileMaker.make(repository, repository.now, turned, emptyList(), emptyList(), morningWay = way) { _, _ -> null }
        assertEquals(way, file.openRoute)
    }

    @Test
    fun withNoRouteTheFileHoldsNoTimetable() = runTest {
        val file = WidgetFileMaker.make(repository, repository.now, null, emptyList(), emptyList()) { _, _ -> null }
        assertNull(file.openRoute)
        assertTrue(file.routes.isEmpty())
        assertEquals(ServiceDay.containing(repository.now), file.firstDay)
    }
}
