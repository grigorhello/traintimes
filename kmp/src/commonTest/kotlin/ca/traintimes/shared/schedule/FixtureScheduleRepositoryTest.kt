package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.TrainTag
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.schedule.FixtureScheduleRepository.Scenario
import ca.traintimes.shared.support.Samples
import ca.traintimes.shared.support.TestClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** The iPhone's fixtures read by Android's previews and tests (TT-304), and Demo trains and Mock time over a repository. */
class FixtureScheduleRepositoryTest {
    private val json = Samples.bytes("design/handoff/Fixtures.json").decodeToString()

    private fun fixtures(scenario: Scenario = Scenario.NORMAL) = FixtureScheduleRepository(json, scenario)

    @Test
    fun theCanvasTrainsWithTheirStatus() = runTest {
        val repository = fixtures()
        val trips = repository.trips(repository.route, repository.serviceDay)
        assertEquals(listOf("LW-0732-20261105", "LW-0758-20261105", "LW-0821-20261105", "LW-0850-20261105"), trips.map { it.key.tripId })
        assertEquals(Platform.Published("2"), trips[0].platform)
        assertEquals(listOf(TrainTag.EXPRESS), trips[1].tags)
        assertEquals(ServiceDay(2026, 11, 5).date(7, 21), repository.now)
        val live = repository.liveStatus(repository.route, repository.serviceDay)
        assertEquals(setOf("LW-0732-20261105", "LW-0758-20261105"), live.updates.keys)
    }

    @Test
    fun scenariosChangeTheLiveStatus() = runTest {
        val delayed = fixtures(Scenario.DELAYED)
        val update = delayed.liveStatus(delayed.route, delayed.serviceDay).updates.getValue("LW-0732-20261105")
        assertEquals(9, update.delayMinutes)
        assertEquals(1, delayed.lineNotices(delayed.route.line!!).size)
        val cancelled = fixtures(Scenario.CANCELLED)
        assertTrue(cancelled.liveStatus(cancelled.route, cancelled.serviceDay).updates.getValue("LW-0732-20261105").isCancelled)
        val offline = fixtures(Scenario.OFFLINE)
        assertTrue(offline.liveStatus(offline.route, offline.serviceDay).isOffline)
    }

    @Test
    fun theFullDayRunsEveryHalfHourWithNoLiveData() = runTest {
        val repository = fixtures(Scenario.FULL_DAY)
        val trips = repository.trips(repository.route, repository.serviceDay)
        assertEquals(37, trips.size)
        assertEquals("LW-0524-20261105", trips.first().key.tripId)
        assertEquals(ServiceDay(2026, 11, 5).date(23, 59), trips.last().scheduledArrival)
        assertTrue(repository.liveStatus(repository.route, repository.serviceDay).updates.isEmpty())
    }

    /** The iPhone's fixture stops (TT-305): each stop at its share of the run, the live delay on every stop once late. */
    @Test
    fun theTripsStopsWithTheirTimesAndPlaces() = runTest {
        val repository = fixtures()
        val day = repository.serviceDay
        val key = TripKey(day, "LW-0732-20261105")
        val stops = repository.stops(key, repository.route)
        assertEquals(listOf("OA", "CL", "PO", "LO", "MO", "EX", "UN"), stops.map { it.id })
        assertEquals(listOf("Oakville GO", "Clarkson GO"), stops.take(2).map { it.station.name })
        assertEquals(listOf(day.date(7, 32), day.date(7, 40), day.date(7, 46), day.date(7, 52), day.date(7, 57), day.date(8, 4), day.date(8, 12)), stops.map { it.scheduled })
        assertTrue(stops.all { it.expected == null }, "On time with no live arrival: the timetable's times")
        assertEquals(GeoPoint(43.455594, -79.682242), stops.first().station.place)

        val delayed = fixtures(Scenario.DELAYED).stops(key, repository.route)
        assertEquals(day.date(7, 41), delayed.first().expected)
        assertEquals(day.date(7, 49), delayed[1].expected)
        assertEquals(day.date(8, 21), delayed.last().expected)

        val reversed = Route(repository.route.to, repository.route.from, repository.route.line)
        assertTrue(repository.stops(key, reversed).isEmpty(), "No such trip from Union")
        assertTrue(repository.stops(TripKey(day, "LW-9999"), repository.route).isEmpty())
    }

    @Test
    fun laterDaysButSundayRepeatTheTimetable() = runTest {
        val repository = fixtures()
        val friday = repository.trips(repository.route, ServiceDay(2026, 11, 6))
        assertEquals(ServiceDay(2026, 11, 6).date(7, 32), friday.first().scheduledDeparture)
        assertTrue(repository.trips(repository.route, ServiceDay(2026, 11, 8)).isEmpty())
        assertTrue(repository.trips(repository.route, ServiceDay(2026, 11, 4)).isEmpty())
        assertEquals(LiveSnapshot.EMPTY, repository.liveStatus(repository.route, ServiceDay(2026, 11, 6)))
    }

    @Test
    fun demoDelaysMakeTheNextTrainLateAndTheOneAfterCancelled() = runTest {
        val base = fixtures()
        val clock = TestClock(base.now)
        val demo = DemoScheduleRepository(base, clock, { DemoTrains.DELAYS })
        val updates = demo.liveStatus(base.route, base.serviceDay).updates
        assertEquals(9, updates.getValue("LW-0732-20261105").delayMinutes)
        assertTrue(updates.getValue("LW-0758-20261105").isCancelled)
        assertNull(updates.getValue("LW-0821-20261105").delayMinutes)
        assertEquals(1, demo.lineNotices(base.route.line!!).size)
    }

    @Test
    fun demoOfflineAndAwaitingPlatform() = runTest {
        val base = fixtures()
        val clock = TestClock(base.now)
        val offline = DemoScheduleRepository(base, clock, { DemoTrains.OFFLINE }).liveStatus(base.route, base.serviceDay)
        assertTrue(offline.isOffline)
        assertEquals(base.now.epochSeconds - 20 * 60, offline.updatedAt!!.epochSeconds)
        val waiting = DemoScheduleRepository(base, clock, { DemoTrains.AWAITING_PLATFORM })
        val trips = waiting.trips(base.route, base.serviceDay)
        assertTrue(trips.all { it.platform == Platform.Pending })
        assertTrue(waiting.liveStatus(base.route, base.serviceDay).hasPlatformSource)
    }

    @Test
    fun mockTimeRunsOnFromItsStartAndDropsTheRealLiveStatus() = runTest {
        val base = fixtures()
        val real = TestClock(base.now)
        val start = ServiceDay(2026, 11, 5).date(14, 10)
        var setting: MockTimeSetting? = MockTimeSetting(start, real.now())
        val clock = MockTimeClock(real, { setting })
        real.advance(minutes = 3)
        assertEquals(start.epochSeconds + 180, clock.now().epochSeconds)
        setting = null
        assertEquals(real.now(), clock.now())
        val demo = DemoScheduleRepository(base, clock, { DemoTrains.OFF }, isMockTime = { true })
        assertEquals(LiveSnapshot.EMPTY, demo.liveStatus(base.route, base.serviceDay))
    }
}
