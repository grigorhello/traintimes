package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.LiveTripUpdate
import ca.traintimes.shared.models.OriginFix
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.TripStop
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.realtime.GtfsRealtimeStore
import ca.traintimes.shared.realtime.PlatformStore
import ca.traintimes.shared.realtime.TrainPositionProviding
import ca.traintimes.shared.realtime.applied
import ca.traintimes.shared.realtime.hasLeft
import ca.traintimes.shared.realtime.lineNotice
import ca.traintimes.shared.realtime.live
import ca.traintimes.shared.realtime.tripUpdates
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * The schedule from GO Transit's published GTFS feed (TT-130, D35), with live status from its GTFS-realtime TripUpdates
 * feed (TT-131, D36) and line notices from its Alerts feed (TT-132, D37). With no live feeds every trip is Scheduled and
 * there are no notices. Neither feed carries platforms; those come from GO's departures board for the route's origin
 * (TT-225). GO's train feed says which trains stand at the origin (TT-233, D114). The iPhone's `GTFSScheduleRepository`.
 */
class GtfsScheduleRepository(
    val store: GtfsFeedStore,
    val live: GtfsRealtimeStore? = null,
    val alerts: GtfsRealtimeStore? = null,
    val platforms: PlatformStore? = null,
    /** GO's train positions, for the trains at the route's origin (TT-233); null without them, and every train then leaves by the clock. */
    val trains: TrainPositionProviding? = null,
    /** Decides which notices are active, and which trains are near enough to their time to look up. */
    val clock: AppClock = SystemClock,
) : ScheduleRepository, StationRepository {
    override suspend fun trips(route: Route, day: ServiceDay): List<Trip> =
        store.timetable().trips(route.from.id, route.to.id, day)

    /**
     * The feed's word on the route's trains that day. Its age is the producer's timestamp, never the time it was fetched,
     * so a feed that stopped updating turns stale (D13). A failed fetch keeps the last good feed, as offline. The origin's
     * platforms come with it (TT-225), fetched alongside; a board that fails leaves the dash. The pill waits (D55) only at a
     * station whose board posts platforms. For the trains near their time it also says how far GO's train feed places each
     * from the origin station, and which have dropped the origin from their update (TT-233, D114).
     */
    override suspend fun liveStatus(route: Route, day: ServiceDay): LiveSnapshot = coroutineScope {
        val live = live ?: return@coroutineScope LiveSnapshot.EMPTY
        val origin = route.from.id
        val fetchedBoard = async { platforms?.board(origin) }
        val result = live.latest()
        val board = fetchedBoard.await()
        val feed = result.feed
        val fetchedAt = result.fetchedAt
        if (feed == null || fetchedAt == null) return@coroutineScope LiveSnapshot(updatedAt = null, isOffline = result.isOffline)
        val updatedAt = minOf(feed.timestamp ?: fetchedAt, fetchedAt)
        val updates = feed.tripUpdates(day)
        val liveUpdates = mutableMapOf<String, LiveTripUpdate>()
        val posted = mutableMapOf<String, String>()
        val fixes = mutableMapOf<String, OriginFix>()
        val left = mutableSetOf<String>()
        val timetable = store.timetable()
        // The saved route's stations carry no place; the timetable's do.
        val place = timetable.stations.firstOrNull { it.id == origin }?.place
        val now = clock.now()
        for (call in timetable.directCalls(route.from.id, route.to.id, day)) {
            val update = updates[call.tripId]
            update?.live(call, updatedAt)?.let { liveUpdates[call.tripId] = it }
            board?.platform(call.tripId)?.let { posted[call.tripId] = it }
            if (update?.hasLeft(call) == true) left += call.tripId
            val untilDeparture = call.departures[call.from].secondsSince(now)
            // Offline the fixes are dropped anyway (`Departure.resolve`), so the train feed is not read: on a dead
            // connection its timeout would hold Offline back as long again.
            val trains = trains
            if (result.isOffline || trains == null || place == null) continue
            if (untilDeparture > SIGHTING_LEAD_SECONDS || untilDeparture < -SIGHTING_TAIL_SECONDS) continue
            val position = trains.position(TripKey(day, call.tripId)) ?: continue
            fixes[call.tripId] = OriginFix(TrackShape.distance(position.coordinate, place), position.reportedAt)
        }
        LiveSnapshot(
            updatedAt = updatedAt,
            isOffline = result.isOffline,
            hasPlatformSource = board?.platforms?.isNotEmpty() == true,
            updates = liveUpdates,
            platforms = posted,
            originFixes = fixes,
            leftOrigin = left,
        )
    }

    /** The Alerts feed's notices for the line that are active now (D37). A failed fetch keeps the last good feed's. */
    override suspend fun lineNotices(line: Line): List<LineNotice> {
        val alerts = alerts ?: return emptyList()
        val result = alerts.latest()
        val feed = result.feed ?: return emptyList()
        val fetchedAt = result.fetchedAt ?: return emptyList()
        val routeCodes = store.timetable().routeCodes(line.id)
        val feedTime = minOf(feed.timestamp ?: fetchedAt, fetchedAt)
        val now = clock.now()
        return feed.alerts.mapNotNull { it.lineNotice(line, routeCodes, now, feedTime) }
    }

    /** The trip's stops with the live feed's estimate and skipped flag at each, where it gives them (D32). */
    override suspend fun stops(trip: TripKey, route: Route): List<TripStop> {
        val stops = store.timetable().stops(trip.tripId, route.from.id, route.to.id, trip.serviceDay)
        val feed = live?.latest()?.feed ?: return stops
        val update = feed.tripUpdates(trip.serviceDay)[trip.tripId] ?: return stops
        return update.applied(stops)
    }

    override suspend fun lastServiceDay(): ServiceDay? = store.timetable().lastServiceDay

    override suspend fun stations(): List<Station> = store.timetable().stations

    override suspend fun route(from: Station, to: Station): Route =
        Route(from, to, store.timetable().line(from.id, to.id))

    companion object {
        /**
         * A train is looked up in GO's train feed from this long before its scheduled departure (Union's trains stand at
         * the platform up to half an hour before they leave) until this long after it (a late train).
         */
        const val SIGHTING_LEAD_SECONDS = 45 * 60.0
        const val SIGHTING_TAIL_SECONDS = 90 * 60.0
    }
}
