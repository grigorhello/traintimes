package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.rules.BoardingRule
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.resolve
import ca.traintimes.shared.schedule.FixtureScheduleRepository.Scenario
import ca.traintimes.shared.support.Samples
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Settings › Testing › Live data on Android (TT-307; the iPhone's `MockLiveTests`, TT-195, D75), on the full fixture day. */
class MockLiveTest {
    private val base = FixtureScheduleRepository(Samples.bytes("design/handoff/Fixtures.json").decodeToString(), Scenario.FULL_DAY)
    private val day = base.serviceDay
    private val trips = kotlinx.coroutines.runBlocking { base.trips(base.route, day) }

    private fun resolved(mode: MockLive, hour: Int, minute: Int, second: Int = 0): List<Departure> {
        val now = day.at(hour, minute, second)
        val live = MockLiveFeed.snapshot(mode, trips, now)
        val shown = if (mode == MockLive.MIXED || mode == MockLive.BOARDING) MockLiveFeed.withPlatforms(trips) else trips
        return Departure.resolve(shown, live, Freshness.of(live, now), isToday = true)
    }

    @Test
    fun onTimeIsLiveAndEveryTrainOnTime() {
        val now = day.at(7, 0)
        val live = MockLiveFeed.snapshot(MockLive.ON_TIME, trips, now)
        assertEquals(Freshness.Live(now), Freshness.of(live, now))
        assertTrue(resolved(MockLive.ON_TIME, 7, 0).all { it.status == TrainStatus.OnTime })
    }

    @Test
    fun mixedGivesOneOfEachStateToTheNextTrains() {
        val upcoming = resolved(MockLive.MIXED, 7, 0).filter { it.trip.scheduledDeparture >= day.at(7, 0) }
        val statuses = upcoming.take(6).map { it.status }
        assertEquals(4, (statuses[0] as TrainStatus.Delayed).minutes)
        assertIs<TrainStatus.Cancelled>(statuses[1])
        assertEquals(TrainStatus.OnTime, statuses[2])
        assertEquals(22, (statuses[3] as TrainStatus.Delayed).minutes)
        assertEquals(TrainStatus.StopSkipped, statuses[4])
        assertEquals(TrainStatus.OnTime, statuses[5])
        assertEquals(listOf("3", "4", "5", "6", "3"), MockLiveFeed.withPlatforms(trips).take(5).map { (it.platform as Platform.Published).name })
    }

    @Test
    fun changingMovesTheNextTrainsDelayEachMinute() {
        // One train late at a time, by 0, 3, 6 or 9 min as the minutes go round.
        val delays = (0 until 4).map { minute ->
            val updates = MockLiveFeed.snapshot(MockLive.CHANGING, trips, day.at(7, minute)).updates.values
            assertTrue(updates.count { (it.delayMinutes ?: 0) > 0 } <= 1)
            updates.maxOf { it.delayMinutes ?: 0 }
        }
        assertEquals(setOf(0, 3, 6, 9), delays.toSet())
    }

    @Test
    fun staleIsReportedEightMinutesAgo() {
        val now = day.at(7, 0)
        val live = MockLiveFeed.snapshot(MockLive.STALE, trips, now)
        assertEquals(Freshness.Stale(day.at(6, 52)), Freshness.of(live, now))
    }

    @Test
    fun boardStandsAtThePlatformUntilAMinutePastItsTimeThenMoves() {
        val train = trips.first { it.scheduledDeparture >= day.at(7, 0) }
        val at = train.scheduledDeparture
        fun phase(seconds: Int): BoardingRule.Phase {
            val now = at + kotlin.time.Duration.parse("${seconds}s")
            val live = MockLiveFeed.snapshot(MockLive.BOARDING, trips, now)
            val departure = Departure.resolve(MockLiveFeed.withPlatforms(trips), live, Freshness.of(live, now), isToday = true).first { it.id == train.key }
            return BoardingRule.phase(departure, now)
        }
        assertEquals(BoardingRule.Phase.Boarding, phase(-120))
        assertEquals(BoardingRule.Phase.Boarding, phase(30))
        assertEquals(BoardingRule.Phase.Departed(BoardingRule.Source.MOVED), phase(90))
    }

    @Test
    fun theDemoRepositoryReadsLiveDataOnlyWhileDemoTrainsIsOff() = runTest {
        val clock = TestClock(day.at(7, 0))
        var mode = DemoTrains.OFF
        val demo = DemoScheduleRepository(base, clock, { mode }, mockLive = { MockLive.MIXED })
        val live = demo.liveStatus(base.route, day)
        assertTrue(live.updates.values.any { it.isCancelled })
        assertTrue(demo.trips(base.route, day).all { it.platform is Platform.Published })
        assertEquals(1, demo.lineNotices(base.route.line!!).size)
        mode = DemoTrains.OFFLINE
        assertTrue(demo.liveStatus(base.route, day).isOffline)
    }
}
