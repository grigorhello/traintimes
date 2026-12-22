package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.GoNetwork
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
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.onboard.AutoRideRule
import ca.traintimes.shared.onboard.LiveStopsAhead
import ca.traintimes.shared.onboard.LiveStopsProviding
import ca.traintimes.shared.onboard.RideDataProviding
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.onboard.RideStatus
import ca.traintimes.shared.onboard.RivalTrain
import ca.traintimes.shared.onboard.RivalTrainsProviding
import ca.traintimes.shared.onboard.TimetableTrip
import ca.traintimes.shared.onboard.WrongTrainCandidate
import ca.traintimes.shared.onboard.WrongTrainTimetable
import ca.traintimes.shared.realtime.GtfsRealtimeFeed
import ca.traintimes.shared.realtime.GtfsRealtimeStore
import ca.traintimes.shared.realtime.PlatformStore
import ca.traintimes.shared.realtime.TrainPositionProviding
import ca.traintimes.shared.realtime.applied
import ca.traintimes.shared.realtime.hasLeft
import ca.traintimes.shared.realtime.lineNotice
import ca.traintimes.shared.realtime.live
import ca.traintimes.shared.realtime.orNull
import ca.traintimes.shared.rules.DirectionRule
import ca.traintimes.shared.realtime.tripUpdates
import ca.traintimes.shared.rules.Freshness
import kotlin.math.abs
import kotlin.time.Instant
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
) : ScheduleRepository, StationRepository, RideDataProviding, RivalTrainsProviding, WrongTrainTimetable, LiveStopsProviding {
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

    /** The track between [route]'s two stations, for Automatic direction's train check (TT-234, TT-315); null with none. */
    suspend fun directionTrack(route: Route, day: ServiceDay): DirectionRule.Track? =
        orNull { store.timetable().directionTrack(route.from.id, route.to.id, day) }

    // Ride data (TT-313): the iPhone's `RideDataProviding`, `RivalTrainsProviding`, `WrongTrainTimetable` and
    // `LiveStopsProviding` on its repository.

    override suspend fun ridePlan(ride: Ride): RidePlan? = store.timetable().ridePlan(ride)

    /**
     * The trip's word in the TripUpdates feed (D36): cancelled, or late by your stop's own estimate, else by the last
     * estimate before it, which carries on down the line as GTFS-realtime defines, else by the trip-wide delay.
     */
    override suspend fun rideStatus(ride: Ride): RideStatus {
        val day = ServiceDay.fromDateKey(ride.serviceDate)
        val feed = live?.latest()?.feed ?: return RideStatus.NONE
        val update = feed.tripUpdates(day)[ride.tripId] ?: return RideStatus.NONE
        if (update.isCancelled) return RideStatus(isCancelled = true)
        val stops = orEmpty { store.timetable().stops(ride.tripId, ride.originId, ride.destinationId, day) }
        val estimated = update.applied(stops).asReversed().firstNotNullOfOrNull { stop ->
            stop.expected?.secondsSince(stop.scheduled)
        }
        return RideStatus(delay = estimated ?: update.delay?.toDouble())
    }

    /**
     * The other rail trips with a track leaving the ride's origin on its service day within
     * [AutoRideRule.RIVAL_WINDOW_SECONDS] of [departure] (TT-242, D120), each at the TripUpdates feed's expected departure
     * there while the feed is fresh, else at its scheduled one (offline, stale, or no live store), as Schedule's cards
     * read it. A trip the feed cancels or that skips the station stands beside no one there, so it is left out.
     */
    override suspend fun rivals(ride: Ride, departure: Instant): List<RivalTrain> {
        val timetable = orNull { store.timetable() } ?: return emptyList()
        val day = ServiceDay.fromDateKey(ride.serviceDate)
        val updates = liveDepartures(ride.originId, day, timetable)
        return timetable.departures(ride.originId, day).mapNotNull { train ->
            if (train.trip.tripId == ride.tripId) return@mapNotNull null
            val shape = train.shape ?: return@mapNotNull null
            val along = train.along ?: return@mapNotNull null
            val update = updates[train.trip.tripId]
            if (update?.isCancelled == true || update?.isStopSkipped == true) return@mapNotNull null
            val leaves = update?.expectedDeparture ?: train.departure
            if (abs(leaves.secondsSince(departure)) > AutoRideRule.RIVAL_WINDOW_SECONDS) return@mapNotNull null
            RivalTrain(train.trip, leaves, shape, along)
        }
    }

    /**
     * The feed's word on each trip leaving the station that day, by trip id, read as [liveStatus] reads a route's origin;
     * the expected departure only while the feed is fresh. Empty with no feed.
     */
    private suspend fun liveDepartures(station: String, day: ServiceDay, timetable: GtfsTimetable): Map<String, LiveTripUpdate> {
        val live = live ?: return emptyMap()
        val result = live.latest()
        val feed = result.feed ?: return emptyMap()
        val fetchedAt = result.fetchedAt ?: return emptyMap()
        val updatedAt = minOf(feed.timestamp ?: fetchedAt, fetchedAt)
        val isFresh = Freshness.of(LiveSnapshot(updatedAt = updatedAt, isOffline = result.isOffline), clock.now()).isLive
        val updates = feed.tripUpdates(day)
        val departures = mutableMapOf<String, LiveTripUpdate>()
        for (call in timetable.departureCalls(station, day)) {
            val update = updates[call.tripId]?.live(call, updatedAt) ?: continue
            departures[call.tripId] = if (isFresh) update else update.copy(expectedDeparture = null)
        }
        return departures
    }

    /** The trains a rider at [station] may take by mistake (TT-251, D127): [GtfsTimetable.candidates]. */
    override suspend fun candidates(station: String, day: ServiceDay): List<WrongTrainCandidate> =
        orEmpty { store.timetable().candidates(station, day) }

    override suspend fun trip(key: TripKey): TimetableTrip? =
        orNull { store.timetable().trip(key.tripId, key.serviceDay) }

    /** The line's stations in `GoNetwork`'s order, Union first, with the timetable's places. */
    override suspend fun stationsOnLine(lineId: String): List<Station> {
        val line = GoNetwork.line(lineId) ?: return emptyList()
        val timetable = orNull { store.timetable() } ?: return emptyList()
        val places = mutableMapOf<String, GeoPoint?>()
        for (station in timetable.stations) if (station.id !in places) places[station.id] = station.place
        return (listOf(GoNetwork.union) + line.stations).map { it.copy(place = places[it.id]) }
    }

    /**
     * The stops the TripUpdates feed still lists for the trip (D89), skipped ones apart, each at the feed's expected time
     * (its time, else its delay on the timetable's), read as [liveStatus] reads a route: fresh while the feed is under
     * 3 min old. Null with no feed or no update for the trip. No other API tells "left" from "no data" for any trip.
     */
    override suspend fun stopsAhead(trip: TripKey): LiveStopsAhead? {
        val live = live ?: return null
        val result = live.latest()
        val feed = result.feed ?: return null
        val fetchedAt = result.fetchedAt ?: return null
        val update = feed.tripUpdates(trip.serviceDay)[trip.tripId] ?: return null
        val updatedAt = minOf(feed.timestamp ?: fetchedAt, fetchedAt)
        val isFresh = Freshness.of(LiveSnapshot(updatedAt = updatedAt, isOffline = result.isOffline), clock.now()).isLive
        val scheduled = trip(trip)?.stops.orEmpty()
        val stops = mutableListOf<LiveStopsAhead.Stop>()
        val skipped = mutableSetOf<String>()
        for (stop in update.stopTimeUpdates) {
            val id = stop.stopId ?: continue
            if (stop.relationship == GtfsRealtimeFeed.StopTimeUpdate.Relationship.SKIPPED) {
                skipped += id
                continue
            }
            val timetable = scheduled.firstOrNull { it.station.id == id }
            val time = expected(stop.departure, timetable?.departure) ?: expected(stop.arrival, timetable?.arrival)
            stops += LiveStopsAhead.Stop(id, time)
        }
        return LiveStopsAhead(stops = stops, skipped = skipped, isCancelled = update.isCancelled, isFresh = isFresh)
    }

    private suspend fun <T> orEmpty(read: suspend () -> List<T>): List<T> = orNull { read() }.orEmpty()

    companion object {
        /** An event's time, else its delay on the scheduled time. */
        private fun expected(event: GtfsRealtimeFeed.Event?, scheduled: Instant?): Instant? {
            if (event == null) return null
            event.time?.let { return it }
            val delay = event.delay ?: return null
            return scheduled?.plusSeconds(delay.toDouble())
        }

        /**
         * A train is looked up in GO's train feed from this long before its scheduled departure (Union's trains stand at
         * the platform up to half an hour before they leave) until this long after it (a late train).
         */
        const val SIGHTING_LEAD_SECONDS = 45 * 60.0
        const val SIGHTING_TAIL_SECONDS = 90 * 60.0
    }
}
