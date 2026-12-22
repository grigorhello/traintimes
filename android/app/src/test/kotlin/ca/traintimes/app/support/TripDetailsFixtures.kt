package ca.traintimes.app.support

import ca.traintimes.app.ride.OnBoard
import ca.traintimes.app.alerts.AlertBellModel
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.schedule.BoardingShown
import ca.traintimes.app.share.TrainSharing
import ca.traintimes.app.tripdetails.MapsOpening
import ca.traintimes.app.tripdetails.TripDetailsViewModel
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.LiveTripUpdate
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TrainTag
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.TripStop
import ca.traintimes.shared.schedule.ScheduleRepository
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.runBlocking

/** Records the directions asked for. */
/** The share sheet in tests: what each share sent. */
class FakeSharing : TrainSharing {
    data class Shared(val text: String, val url: String, val surface: String)

    val shared = mutableListOf<Shared>()

    override fun share(text: String, url: String, surface: String) {
        shared += Shared(text, url, surface)
    }
}

class FakeMaps : MapsOpening {
    val opened = mutableListOf<Pair<String, GeoPoint>>()

    override fun openDirections(name: String, place: GeoPoint) {
        opened += name to place
    }
}

/**
 * Trip details on the canvas's fixture (Oakville to Union, 5 November 2026) and on an express (the iPhone's
 * `expressFixture`): Clarkson 8:21 to Union 8:47 with one stop at Port Credit, so it skips Long Branch, Mimico and
 * Exhibition, with no bikes and no step-free access at Port Credit; [late] makes it 9 min late.
 */
object TripDetailsFixtures {
    fun key(time: String) = TripKey(ScheduleFixtures.day, "LW-$time-20261105")

    fun model(
        key: TripKey = key("0732"),
        repository: ScheduleRepository = ScheduleFixtures.repository(),
        clock: AppClock = ScheduleFixtures.clock(),
        route: Route = ScheduleFixtures.route,
        haptics: HapticPlaying = FakeHaptics(),
        maps: MapsOpening = FakeMaps(),
        boardingShown: BoardingShown = BoardingShown(),
        bells: AlertBellModel? = null,
        alertId: String? = null,
        sharing: TrainSharing? = null,
        onBoard: OnBoard? = null,
    ) = TripDetailsViewModel(key, route, repository, clock, haptics, maps, boardingShown, bells, alertId, sharing, onBoard).also { runBlocking { it.load() } }

    val expressKey = TripKey(ScheduleFixtures.day, "LW-0821-EXPRESS")
    val expressRoute = Route(station("CL"), GoNetwork.union, ScheduleFixtures.lakeshoreWest)

    fun express(clock: AppClock = ScheduleFixtures.clock(8, 10), late: Boolean = false, haptics: HapticPlaying = FakeHaptics()) =
        model(expressKey, ExpressRepository(late, clock), clock, expressRoute, haptics)

    /** The express alone on Clarkson to Union, its stops from the line's own stations. */
    class ExpressRepository(private val late: Boolean, private val clock: AppClock) : ScheduleRepository {
        private val leaves = ScheduleFixtures.at(8, 21)
        private val trip = Trip(expressKey, leaves, leaves + 26.minutes, Platform.Published("4"), listOf(TrainTag.EXPRESS), Trip.Bikes.NOT_ALLOWED)
        private val delay = if (late) 9.minutes else 0.minutes

        override suspend fun trips(route: Route, day: ServiceDay): List<Trip> = listOf(trip)

        override suspend fun liveStatus(route: Route, day: ServiceDay) = LiveSnapshot(
            updatedAt = clock.now(),
            hasPlatformSource = true,
            updates = mapOf(
                expressKey.tripId to LiveTripUpdate(
                    expectedDeparture = leaves + delay,
                    expectedArrival = leaves + 26.minutes + delay,
                    reportedAt = clock.now(),
                ),
            ),
            platforms = mapOf(expressKey.tripId to "4"),
        )

        override suspend fun lineNotices(line: Line): List<LineNotice> = emptyList()

        override suspend fun stops(trip: TripKey, route: Route) = listOf(
            TripStop(station("CL").copy(place = GeoPoint(43.513, -79.636), isStepFree = true), leaves, leaves + delay),
            TripStop(station("PO").copy(isStepFree = false), leaves + 5.minutes, leaves + 5.minutes + delay),
            TripStop(GoNetwork.union.copy(isStepFree = true), leaves + 26.minutes, leaves + 26.minutes + delay),
        )
    }
}
