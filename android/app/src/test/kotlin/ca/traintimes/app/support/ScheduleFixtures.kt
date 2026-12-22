package ca.traintimes.app.support

import ca.traintimes.app.HandoffFiles
import ca.traintimes.app.app.AppModel
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.schedule.DismissedNotices
import ca.traintimes.app.schedule.ScheduleViewModel
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.schedule.FixtureScheduleRepository
import ca.traintimes.shared.schedule.GoNetworkStations
import ca.traintimes.shared.schedule.ScheduleRepository
import java.io.IOException
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred

/** A clock the test moves by hand. */
class TestClock(var now: Instant) : AppClock {
    override fun now(): Instant = now

    fun advance(by: Duration) {
        now += by
    }
}

/**
 * The canvas's Schedule (`design/handoff/Fixtures.json`): Oakville to Union on Thursday 5 November 2026, at 7:21 AM,
 * the 7:32 next with platform 2, the 7:58 express, the 8:21 and the 8:50.
 */
object ScheduleFixtures {
    val json: String by lazy { HandoffFiles.fixtures.readText() }
    val lakeshoreWest: Line = GoNetwork.line("LW")!!.line
    val route = Route(station("OA"), GoNetwork.union, lakeshoreWest)
    val day: ServiceDay = ServiceDay(2026, 11, 5)

    fun repository(scenario: FixtureScheduleRepository.Scenario = FixtureScheduleRepository.Scenario.NORMAL) =
        FixtureScheduleRepository(json, scenario)

    /** Toronto wall time on the fixture day. */
    fun at(hour: Int, minute: Int, second: Int = 0): Instant {
        val instant = ZonedDateTime.of(2026, 11, 5, hour, minute, second, 0, ZoneId.of("America/Toronto")).toInstant()
        return Instant.fromEpochMilliseconds(instant.toEpochMilli())
    }

    fun clock(hour: Int = 7, minute: Int = 21) = TestClock(at(hour, minute))

    fun model(
        repository: ScheduleRepository,
        clock: AppClock,
        haptics: HapticPlaying = FakeHaptics(),
        playsArrival: Boolean = false,
        splashCovers: Boolean = false,
        recents: RecentRoutes? = null,
    ): ScheduleViewModel {
        val app = AppModel(RouteStore(null), haptics, recents ?: RecentRoutes(null)).apply { setFirstRoute(ScheduleFixtures.route) }
        return ScheduleViewModel(app, repository, GoNetworkStations, DismissedNotices(null), clock, haptics, playsArrival, splashCovers)
    }
}

/** A repository whose live status is rewritten at each read, for the moments the fixture's own 7:21 status does not show. */
class LiveOverride(
    private val base: ScheduleRepository,
    var live: (LiveSnapshot) -> LiveSnapshot,
) : ScheduleRepository by base {
    override suspend fun liveStatus(route: Route, day: ServiceDay): LiveSnapshot = live(base.liveStatus(route, day))
}

/** The first timetable cannot download until [works] is set. */
class FailingRepository(private val base: ScheduleRepository, var works: Boolean = false) : ScheduleRepository by base {
    override suspend fun trips(route: Route, day: ServiceDay): List<Trip> {
        if (!works) throw IOException("offline")
        return base.trips(route, day)
    }
}

/** The first timetable never arrives: "Loading timetable". */
class LoadingRepository : ScheduleRepository {
    private val never = CompletableDeferred<List<Trip>>()

    override suspend fun trips(route: Route, day: ServiceDay): List<Trip> = never.await()

    override suspend fun liveStatus(route: Route, day: ServiceDay) = LiveSnapshot.EMPTY

    override suspend fun lineNotices(line: Line): List<LineNotice> = emptyList()
}
