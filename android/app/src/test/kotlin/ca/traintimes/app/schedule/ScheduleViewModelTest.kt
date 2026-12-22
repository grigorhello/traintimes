package ca.traintimes.app.schedule

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.app.AppModel
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.FakeScheduleRepository
import ca.traintimes.app.support.MORNING
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.station
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.rules.StationSuggestions.Field
import ca.traintimes.shared.schedule.GoNetworkStations
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScheduleViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val haptics = FakeHaptics()
    private val analytics = RecordingAnalytics.install()
    private val lakeshoreWest = GoNetwork.line("LW")!!.line
    private val oakville = Route(station("OA"), GoNetwork.union, lakeshoreWest)
    private val today = ServiceDay(2026, 12, 22)

    @After
    fun tearDown() = Analytics.reset()

    private fun model(
        repository: FakeScheduleRepository = FakeScheduleRepository(),
        dismissed: DismissedNotices = DismissedNotices(null),
        clock: AppClock = MORNING,
        recents: RecentRoutes = RecentRoutes(null),
    ): Pair<AppModel, ScheduleViewModel> {
        val app = AppModel(RouteStore(null), haptics, recents)
        app.setFirstRoute(oakville)
        haptics.played.clear()
        analytics.events.clear()
        return app to ScheduleViewModel(app, repository, GoNetworkStations, dismissed, clock, haptics)
    }

    private fun notice(id: String, vararg stations: String, age: kotlin.time.Duration = 1.hours) =
        LineNotice(id, "Lakeshore West", "Notice $id", reportedAt = MORNING.now() - age, stations = stations.toSet())

    @Test
    fun theStripShowsSevenPastDaysThenTodayUpToTheTimetablesEnd() {
        val (_, model) = model(FakeScheduleRepository(lastDay = today.adding(3)))
        val state = model.state.value
        assertEquals(today, state.today)
        assertEquals((-7..3).map { today.adding(it) }, state.stripDays)
        assertEquals(listOf(-1, 0, 1), listOf(today.adding(-1), today, today.adding(1)).map(state::offset))
    }

    @Test
    fun withNoTimetableEndTheStripShowsFourteenDays() {
        val (_, model) = model()
        assertEquals(14, model.state.value.days.size)
        assertEquals(today, model.state.value.days.first())
    }

    @Test
    fun anotherDayTicksAndIsCountedTodayIsNot() {
        val (_, model) = model()
        model.dayTapped(today.adding(2))
        assertEquals(today.adding(2), model.state.value.selectedDay)
        assertFalse(model.state.value.isToday)
        model.dayTapped(today.adding(-1))
        model.dayTapped(today)
        assertTrue(model.state.value.isToday)
        assertEquals(listOf(2, -1), analytics.events.map { it.properties["offset"] })
        assertEquals(listOf("day_changed", "day_changed"), analytics.events.map { it.name })
        assertEquals(List(3) { HapticFeel.TICK to 0L }, haptics.played)
    }

    @Test
    fun midnightMovesARiderOnTodayToTheNewToday() {
        var now = MORNING.now()
        val (_, model) = model(clock = AppClock { now })
        now += 1.days
        model.rollOverIfNeeded()
        assertEquals(today.adding(1), model.state.value.today)
        assertEquals(today.adding(1), model.state.value.selectedDay)
    }

    @Test
    fun theSwapTurnsTheRouteWithTapAndIsCounted() {
        val (app, model) = model()
        model.swap()
        assertEquals(Route(GoNetwork.union, station("OA"), lakeshoreWest), app.route.value)
        assertEquals(Route(GoNetwork.union, station("OA"), lakeshoreWest), model.state.value.route)
        assertEquals(listOf("route_swapped"), analytics.events.map { it.name })
        assertEquals(listOf(HapticFeel.TAP to 310L), haptics.played)
    }

    @Test
    fun noticesShowOnceEachForTheRoutesStationsOnTodayOnly() {
        val repository = FakeScheduleRepository(
            notices = listOf(
                notice("a", "OA"),
                notice("b", "BU"),
                notice("c"),
                notice("d", "UN", age = 31.days),
                notice("e", "UN"),
            ),
        )
        val dismissed = DismissedNotices(null).apply { dismiss("e") }
        val (_, model) = model(repository, dismissed)
        assertEquals(listOf("a", "c"), model.state.value.shownNotices.map { it.id })

        model.select(today.adding(1))
        assertTrue(model.state.value.shownNotices.isEmpty())
        model.openNotices()
        assertFalse(model.state.value.noticesOpen)
    }

    @Test
    fun dismissingTheLastNoticeClosesTheSheet() {
        val dismissed = DismissedNotices(null)
        val (_, model) = model(FakeScheduleRepository(notices = listOf(notice("a", "OA"), notice("b"))), dismissed)
        model.openNotices()
        assertTrue(model.state.value.noticesOpen)
        assertEquals(listOf(AnalyticsScreen.LINE_NOTICES), analytics.screens)

        model.dismissNotice("a")
        assertTrue(model.state.value.noticesOpen)
        model.dismissNotice("b")
        assertFalse(model.state.value.noticesOpen)
        assertTrue(model.state.value.notices.isEmpty())
        assertTrue("a" in dismissed && "b" in dismissed)
    }

    @Test
    fun aPickedStationShowsTheRouteAtOnceWithItsLine() {
        val recents = RecentRoutes(null)
        val (app, model) = model(recents = recents)
        model.openPicker(Field.TO)
        val form = model.picker.value!!
        assertTrue(form.state.value.isPicking)
        assertEquals(Field.TO, form.state.value.field)

        model.pick(station("EX"))
        assertFalse(form.state.value.isPicking)
        assertEquals(Route(station("OA"), station("EX"), lakeshoreWest), app.route.value)
        val routeSet = analytics.events.single { it.name == "route_set" }
        assertEquals(mapOf("from" to "OA", "to" to "EX", "is_first" to false, "line" to "LW"), routeSet.properties)
        assertEquals("EX", recents.routes.first().to.id)
    }

    @Test
    fun theOtherStationCannotBePickedAndCancelKeepsTheRoute() {
        val (app, model) = model()
        model.openPicker(Field.FROM)
        model.pick(GoNetwork.union)
        assertTrue(model.picker.value!!.state.value.isPicking)
        model.closePicker()
        assertFalse(model.picker.value!!.state.value.isPicking)
        assertEquals(oakville, app.route.value)
        assertNull(analytics.events.firstOrNull { it.name == "route_set" })
    }

    @Test
    fun aRecentRouteShowsBothStations() {
        val recents = RecentRoutes(null)
        val (app, model) = model(recents = recents)
        val back = Route(GoNetwork.union, station("OA"), lakeshoreWest)
        model.openPicker(Field.FROM)
        model.choose(back)
        assertEquals(back, app.route.value)
        assertFalse(model.picker.value!!.state.value.isPicking)
    }
}
