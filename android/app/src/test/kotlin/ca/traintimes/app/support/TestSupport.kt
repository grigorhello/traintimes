package ca.traintimes.app.support

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.analytics.AnalyticsTracking
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.schedule.ScheduleRepository
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Records the feels played, with their delays (the iPhone's `FakeHaptics`). */
class FakeHaptics : HapticPlaying {
    val played = mutableListOf<Pair<HapticFeel, Long>>()

    override fun play(feel: HapticFeel, afterMs: Long) {
        played += feel to afterMs
    }
}

/** Records the events and screens sent (the iPhone's `RecordingAnalytics`); install it and reset in tear-down. */
class RecordingAnalytics : AnalyticsTracking {
    val events = mutableListOf<AnalyticsEvent>()
    val screens = mutableListOf<AnalyticsScreen>()

    override fun track(event: AnalyticsEvent) {
        events += event
    }

    override fun screen(screen: AnalyticsScreen) {
        screens += screen
    }

    companion object {
        fun install(): RecordingAnalytics = RecordingAnalytics().also { Analytics.tracker = it }
    }
}

/** A clock fixed on a Toronto wall time. */
fun torontoClock(year: Int, month: Int, day: Int, hour: Int, minute: Int): AppClock {
    val instant = ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneId.of("America/Toronto")).toInstant()
    return AppClock { Instant.fromEpochMilliseconds(instant.toEpochMilli()) }
}

/** Tuesday 22 December 2026, 7:40 AM in Toronto: before noon, so the first route runs to Union. */
val MORNING = torontoClock(2026, 12, 22, 7, 40)

/** The same day at 5 PM: from Union. */
val EVENING = torontoClock(2026, 12, 22, 17, 0)

/** Runs view models' `viewModelScope` on an unconfined test dispatcher, so their work is done when a call returns. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(UnconfinedTestDispatcher())

    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** A schedule with no trains: the header's notices and last day only (Schedule's timeline is TT-304). */
class FakeScheduleRepository(
    var notices: List<LineNotice> = emptyList(),
    var lastDay: ServiceDay? = null,
) : ScheduleRepository {
    override suspend fun trips(route: Route, day: ServiceDay): List<Trip> = emptyList()

    override suspend fun liveStatus(route: Route, day: ServiceDay): LiveSnapshot = LiveSnapshot(updatedAt = null)

    override suspend fun lineNotices(line: Line): List<LineNotice> = notices

    override suspend fun lastServiceDay(): ServiceDay? = lastDay
}

/** A GO station by id, from the network the app ships. */
fun station(id: String): Station = GoNetwork.stations.first { it.id == id }
