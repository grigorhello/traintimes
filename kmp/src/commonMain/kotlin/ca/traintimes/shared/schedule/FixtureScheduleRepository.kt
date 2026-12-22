package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.LiveTripUpdate
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrainTag
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.TripStop
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Schedule on `design/handoff/Fixtures.json` (the iPhone's `FixtureScheduleRepository`, D20): the canvas's Oakville to
 * Union trains on Thursday 5 November 2026 at 7:21 AM, with the live status of a [Scenario]. Previews, screenshot tests
 * and UI tests read it; the app reads GO's feed. Only the fixture route has trips: the fixture day's, then the same
 * timetable with no live data on every later day but Sunday, where the route has no direct trains.
 */
class FixtureScheduleRepository(json: String, scenario: Scenario = Scenario.NORMAL) : ScheduleRepository, StationRepository {
    enum class Scenario {
        NORMAL,

        /** The 7:32 AM 9 min late, with a line notice. */
        DELAYED,

        /** The 7:32 AM cancelled. */
        CANCELLED,

        /** The last update 6:52 AM, and no connection since. */
        OFFLINE,

        /** A train every 30 min from 5:24 AM to 11:24 PM, 35 min rides, no live data: a long day to scroll (TT-159). */
        FULL_DAY,
    }

    /** The fixture day. */
    val serviceDay: ServiceDay

    /** The fixture's clock ("now" on the canvas). */
    val now: Instant

    /** The fixture route's two stations and line, by the fixture's names. */
    val route: Route

    private val allTrips: List<Trip>
    private val live: LiveSnapshot
    private val notices: List<LineNotice>

    /** The fixture line's stops from Oakville to Union, each with its minutes from Oakville (Trip details, TT-305). */
    private val lineStops: List<Pair<Station, Int>>

    init {
        val file = JSON.decodeFromString<FixtureFile>(json)
        val day = checkNotNull(ServiceDay.parse(file.serviceDate)) { file.serviceDate }
        fun at(time: String): Instant {
            val (hour, minute) = time.split(":").map { it.toInt() }
            return day.date(hour, minute)
        }
        val line = Line(file.route.line.id, file.route.line.name, file.route.line.color)
        route = Route(Station(file.route.from.id, file.route.from.name), Station(file.route.to.id, file.route.to.name), line)
        serviceDay = day
        now = at(file.now)
        // The stops' names from the file's station list, and their places, which only the fixture line's stops carry.
        lineStops = file.stops.map { stop ->
            val name = file.stations.firstOrNull { it.id == stop.id }?.name ?: stop.id
            val place = if (stop.lat != null && stop.lon != null) GeoPoint(stop.lat, stop.lon) else null
            Station(stop.id, name, place = place) to stop.minutes
        }
        val updatedAt = at(file.feedUpdatedAt)

        val trains = if (scenario == Scenario.FULL_DAY) fullDay(file.serviceDate) else file.trains
        val updates = mutableMapOf<String, LiveTripUpdate>()
        for (train in trains) {
            when (train.status) {
                "onTime" -> updates[train.tripId] = LiveTripUpdate(
                    expectedDeparture = at(train.expectedDeparture ?: train.scheduledDeparture),
                    expectedArrival = train.expectedArrival?.let(::at),
                    reportedAt = updatedAt,
                )
                "cancelled" -> updates[train.tripId] = LiveTripUpdate(isCancelled = true, reportedAt = at(train.reportedAt ?: file.feedUpdatedAt))
                // "scheduled": no live data for this trip.
            }
        }
        notices = when (scenario) {
            Scenario.DELAYED -> {
                val delayed = file.delayedScenario
                updates[delayed.tripId] = LiveTripUpdate(
                    expectedDeparture = at(delayed.expectedDeparture),
                    expectedArrival = at(delayed.expectedArrival),
                    delayMinutes = delayed.delayMinutes,
                    reportedAt = at(delayed.reportedAt),
                )
                val notice = delayed.lineNotice
                listOf(LineNotice(id = "${line.id}-${notice.reportedAt}", lineName = notice.line, text = notice.text, reportedAt = at(notice.reportedAt)))
            }
            Scenario.CANCELLED -> {
                val cancelled = file.cancelledScenario
                updates[cancelled.tripId] = LiveTripUpdate(isCancelled = true, reportedAt = at(cancelled.reportedAt))
                emptyList()
            }
            else -> emptyList()
        }
        allTrips = trains.map { train ->
            Trip(
                key = TripKey(day, train.tripId),
                scheduledDeparture = at(train.scheduledDeparture),
                scheduledArrival = at(train.scheduledArrival),
                platform = train.platform?.let { Platform.Published(it) } ?: Platform.Pending,
                tags = train.tags.orEmpty().mapNotNull { if (it == "express") TrainTag.EXPRESS else null },
            )
        }
        live = if (scenario == Scenario.OFFLINE) {
            LiveSnapshot(updatedAt = at(file.offlineScenario.lastUpdated), isOffline = true, updates = updates)
        } else {
            LiveSnapshot(updatedAt = updatedAt, updates = updates)
        }
    }

    override suspend fun trips(route: Route, day: ServiceDay): List<Trip> {
        if (!matches(route)) return emptyList()
        if (day == serviceDay) return allTrips
        if (day < serviceDay || day.weekday == 1) return emptyList()
        return allTrips.map { trip ->
            Trip(
                key = TripKey(day, trip.key.tripId),
                scheduledDeparture = day.date(ServiceDay.minutesIntoServiceDay(trip.scheduledDeparture)),
                scheduledArrival = day.date(ServiceDay.minutesIntoServiceDay(trip.scheduledArrival)),
                platform = trip.platform,
                tags = trip.tags,
            )
        }
    }

    override suspend fun liveStatus(route: Route, day: ServiceDay): LiveSnapshot =
        if (matches(route) && day == serviceDay) live else LiveSnapshot.EMPTY

    override suspend fun lineNotices(line: Line): List<LineNotice> = if (line.id == route.line?.id) notices else emptyList()

    /**
     * The trip's stops on the fixture line (the iPhone's `stops(for:on:)`): each at its share of the trip's run, rounded
     * to the minute; with a live arrival every stop carries the departure's delay and the last the arrival itself.
     */
    override suspend fun stops(trip: TripKey, route: Route): List<TripStop> {
        val found = trips(route, trip.serviceDay).firstOrNull { it.key == trip } ?: return emptyList()
        val total = lineStops.lastOrNull()?.second?.takeIf { it > 0 } ?: return emptyList()
        val ordered = if (route.from.id == lineStops.first().first.id) lineStops else lineStops.reversed().map { (station, minutes) -> station to total - minutes }
        val run = (found.scheduledArrival - found.scheduledDeparture).inWholeSeconds.toDouble()
        val update = if (trip.serviceDay == serviceDay) live.updates[trip.tripId] else null
        val delay = if (update?.expectedArrival == null) null else update.expectedDeparture?.let { it - found.scheduledDeparture }
        return ordered.mapIndexed { index, (station, minutes) ->
            val scheduled = found.scheduledDeparture + (run / 60 * minutes / total).roundToInt().minutes
            val isLast = index == ordered.lastIndex
            val expected = delay?.let { if (isLast) update?.expectedArrival else scheduled + it }
            TripStop(station = station, scheduled = scheduled, expected = expected)
        }
    }

    /**
     * The fixture line's stops with their places (the iPhone's fixture station list, TT-234): Automatic direction's look
     * reads the route's two places from it, so Settings › Testing › Demo place works on the fixture route (TT-315).
     */
    override suspend fun stations(): List<Station> = lineStops.map { it.first }

    override suspend fun route(from: Station, to: Station): Route = Route(from, to, route.line)

    private fun matches(route: Route) = route.from.id == this.route.from.id && route.to.id == this.route.to.id

    private fun fullDay(serviceDate: String): List<TrainDto> {
        fun clock(minute: Int) = "${(minute / 60).toString().padStart(2, '0')}:${(minute % 60).toString().padStart(2, '0')}"
        return (5 * 60 + 24..23 * 60 + 24 step 30).map { minute ->
            TrainDto(
                tripId = "LW-${clock(minute).replace(":", "")}-${serviceDate.replace("-", "")}",
                scheduledDeparture = clock(minute),
                scheduledArrival = clock(minute + 35),
                status = "scheduled",
            )
        }
    }

    // The shape of Fixtures.json: feed and JSON types stay private to the repository.

    @Serializable
    private data class FixtureFile(
        val route: RouteDto,
        val serviceDate: String,
        val now: String,
        val feedUpdatedAt: String,
        val trains: List<TrainDto>,
        val stops: List<StopDto> = emptyList(),
        val stations: List<StationDto> = emptyList(),
        val delayedScenario: DelayedDto,
        val cancelledScenario: CancelledDto,
        val offlineScenario: OfflineDto,
    )

    @Serializable
    private data class StationDto(val id: String, val name: String)

    @Serializable
    private data class StopDto(val id: String, val minutes: Int, val lat: Double? = null, val lon: Double? = null)

    @Serializable
    private data class LineDto(val id: String, val name: String, val color: String? = null)

    @Serializable
    private data class RouteDto(val from: StationDto, val to: StationDto, val line: LineDto)

    @Serializable
    private data class TrainDto(
        val tripId: String,
        val scheduledDeparture: String,
        val scheduledArrival: String,
        val expectedDeparture: String? = null,
        val expectedArrival: String? = null,
        val status: String,
        val platform: String? = null,
        val tags: List<String>? = null,
        val reportedAt: String? = null,
    )

    @Serializable
    private data class NoticeDto(val line: String, val text: String, val reportedAt: String)

    @Serializable
    private data class DelayedDto(
        val tripId: String,
        val expectedDeparture: String,
        val expectedArrival: String,
        val delayMinutes: Int,
        val reportedAt: String,
        val lineNotice: NoticeDto,
    )

    @Serializable
    private data class CancelledDto(val tripId: String, val reportedAt: String)

    @Serializable
    private data class OfflineDto(val lastUpdated: String)

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
