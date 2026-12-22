package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.TripStop
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.TrainTag
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.onboard.StationDeparture
import ca.traintimes.shared.onboard.TimetableTrip
import ca.traintimes.shared.onboard.WrongTrainCandidate
import ca.traintimes.shared.rules.DirectionRule
import kotlin.time.Instant

/**
 * What the app asks of an imported GTFS feed (TT-130): stations, the line between two of them, and the direct trains
 * between them on a service day, as domain types (the iPhone's `GTFSTimetable`). Ride plans, a station's departures and a
 * trip by id came with shared logic part 2 (TT-313).
 */
class GtfsTimetable(val feed: GtfsFeed) {
    /**
     * Every station a train calls at, alphabetically, with the names of its lines and its place (the picker orders a line
     * from Union outward by it, TT-200).
     */
    val stations: List<Station>

    /** The last service day with trains (the feed's validity window, Q6); the day strip stops there. */
    val lastServiceDay: ServiceDay?

    private val tripsByDate: Map<Int, List<Int>>
    private val stopIndex: Map<String, Int>
    private val tripIndex: Map<String, Int>

    init {
        val byDate = mutableMapOf<Int, MutableList<Int>>()
        val stationLines = List(feed.stops.size) { mutableSetOf<Int>() }
        feed.trips.forEachIndexed { index, trip ->
            for (date in feed.services[trip.service]) byDate.getOrPut(date) { mutableListOf() } += index
            for (stop in trip.stops) stationLines[stop] += trip.line
        }
        tripsByDate = byDate
        lastServiceDay = byDate.keys.maxOrNull()?.let { ServiceDay.fromDateKey(it) }
        val stopIds = mutableMapOf<String, Int>()
        feed.stops.forEachIndexed { index, stop -> if (stop.id !in stopIds) stopIds[stop.id] = index }
        stopIndex = stopIds
        val tripIds = mutableMapOf<String, Int>()
        feed.trips.forEachIndexed { index, trip -> if (trip.id !in tripIds) tripIds[trip.id] = index }
        tripIndex = tripIds
        val alongLine = distancesFromUnion(feed)
        stations = feed.stops.mapIndexed { index, stop ->
            Station(
                id = stop.id,
                name = stop.name,
                lines = stationLines[index].map { feed.lines[it].name }.sorted(),
                place = stop.place,
                distanceFromUnion = alongLine[index].orEmpty(),
            )
        }.sortedWith { a, b -> standardCompare(a.name, b.name) }
    }

    /** The route codes a service alert may name for a line (TT-132, D37): its routes' codes, and the line id itself. */
    fun routeCodes(ofLine: String): Set<String> {
        val routes = feed.lines.firstOrNull { it.id == ofLine }?.routeIds.orEmpty()
        return (routes.map { GtfsFeed.routeCode(it) } + ofLine).toSet()
    }

    /** The line with the most trains calling at both stations; null when no train calls at both (No direct connection). */
    fun line(between: String, and: String): Line? {
        val a = stopIndex[between] ?: return null
        val b = stopIndex[and] ?: return null
        val counts = mutableMapOf<Int, Int>()
        for (trip in feed.trips) {
            if (a in trip.stops && b in trip.stops) counts[trip.line] = (counts[trip.line] ?: 0) + 1
        }
        val best = counts.entries.maxWithOrNull(compareBy<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })
            ?: return null
        val line = feed.lines[best.key]
        return Line(id = line.id, name = line.name, colorHex = line.color)
    }

    /**
     * Direct trains from one station to another on a service day, stopping at both in that order, by departure.
     * Express (Q4, D35): the feed has no express flag, so a train is Express when it skips a station that more than half
     * of its line's trains between the two stations call at that day.
     */
    fun trips(from: String, to: String, on: ServiceDay): List<Trip> {
        val matches = calls(from, to, on)
        val usual = mutableMapOf<Int, Set<Int>>()
        for ((line, group) in matches.groupBy { feed.trips[it.trip].line }) {
            val counts = mutableMapOf<Int, Int>()
            for (match in group) {
                for (stop in feed.trips[match.trip].stops.subList(match.from + 1, match.to)) counts[stop] = (counts[stop] ?: 0) + 1
            }
            usual[line] = counts.filter { it.value * 2 > group.size }.keys
        }
        return matches
            .map { match ->
                val trip = feed.trips[match.trip]
                val between = trip.stops.subList(match.from + 1, match.to).toSet()
                Trip(
                    key = TripKey(on, trip.id),
                    scheduledDeparture = on.gtfsTime(trip.departures[match.from]),
                    scheduledArrival = on.gtfsTime(trip.arrivals[match.to]),
                    // Neither the static feed nor its TripUpdates carry platforms (D36).
                    platform = Platform.Pending,
                    tags = if (between.containsAll(usual[trip.line].orEmpty())) emptyList() else listOf(TrainTag.EXPRESS),
                    bikes = trip.bikesAllowed?.let { if (it) Trip.Bikes.ALLOWED else Trip.Bikes.NOT_ALLOWED },
                )
            }
            .sortedWith(compareBy({ it.scheduledDeparture }, { it.key.tripId }))
    }

    /** Every stop of one trip from the origin to the destination, with scheduled times (Trip details, TT-118). */
    fun stops(of: String, from: String, to: String, on: ServiceDay): List<TripStop> {
        val match = calls(from, to, on).firstOrNull { feed.trips[it.trip].id == of } ?: return emptyList()
        val trip = feed.trips[match.trip]
        return (match.from..match.to).map { position ->
            val stop = feed.stops[trip.stops[position]]
            val time = if (position == match.from) trip.departures[position] else trip.arrivals[position]
            TripStop(
                station = Station(id = stop.id, name = stop.name, place = stop.place, isStepFree = stop.isStepFree),
                scheduled = on.gtfsTime(time),
            )
        }
    }

    /** A direct trip's whole calling pattern with its scheduled times, which live estimates are matched against (TT-131). */
    class Call(
        val tripId: String,
        /** Stop ids in calling order. */
        val stops: List<String>,
        val arrivals: List<Instant>,
        val departures: List<Instant>,
        /** Where the route's origin and destination are in [stops]. */
        val from: Int,
        val to: Int,
    )

    /** The direct trains from one station to another on a service day, with every stop they call at. */
    fun directCalls(from: String, to: String, on: ServiceDay): List<Call> = calls(from, to, on).map { match ->
        val trip = feed.trips[match.trip]
        Call(
            tripId = trip.id,
            stops = trip.stops.map { feed.stops[it].id },
            arrivals = trip.arrivals.map { on.gtfsTime(it) },
            departures = trip.departures.map { on.gtfsTime(it) },
            from = match.from,
            to = match.to,
        )
    }

    /**
     * The ride's stops from the origin to your stop with their scheduled times, and each stop's place on the trip's track
     * when the feed has one (TT-171). Null when the trip does not run that day between those stations.
     */
    fun ridePlan(ride: Ride): RidePlan? {
        val day = ServiceDay.fromDateKey(ride.serviceDate)
        val match = calls(ride.originId, ride.destinationId, day).firstOrNull { feed.trips[it.trip].id == ride.tripId } ?: return null
        val trip = feed.trips[match.trip]
        val positions = (match.from..match.to).toList()
        val stops = positions.map { position ->
            val stop = feed.stops[trip.stops[position]]
            RidePlan.Stop(
                station = Station(id = stop.id, name = stop.name),
                arrival = day.gtfsTime(trip.arrivals[position]),
                departure = day.gtfsTime(trip.departures[position]),
            )
        }
        val places = positions.mapNotNull { feed.stops[trip.stops[it]].place }
        val track = shape(trip)?.takeIf { places.size == positions.size }?.let { RidePlan.Track(it, it.distancesOf(places)) }
        // The stations it passes without stopping, and the Schedule card's express tag for this stretch (TT-232, D111).
        val stationPlaces = mutableMapOf<String, GeoPoint>()
        for (stop in feed.stops) stop.place?.let { stationPlaces[stop.id] = it }
        val skipped = RidePlan.skipped(stops, track, feed.lines[trip.line].id, stationPlaces)
        val isExpress = trips(ride.originId, ride.destinationId, day)
            .firstOrNull { it.key.tripId == ride.tripId }?.tags?.contains(TrainTag.EXPRESS) ?: false
        return RidePlan(stops = stops, track = track, skipped = skipped, isExpress = isExpress)
    }

    /**
     * Every rail trip leaving a station on a service day, any line, by scheduled departure; trips that end there are left
     * out (TT-242, D120: `AutoRideRule`'s rivals, Y4). Each carries its track where the feed has one, and the station's
     * distance along it, placed as [ridePlan] places a ride's first stop, so the numbers agree with ride plans.
     */
    fun departures(station: String, day: ServiceDay): List<StationDeparture> {
        val place = stopIndex[station]?.let { feed.stops[it].place }
        // Many trips share a track: each is built and measured once.
        val tracks = mutableMapOf<Int, Pair<TrackShape, Double?>>()
        return leaving(station, day)
            .map { match ->
                val trip = feed.trips[match.trip]
                val track = trip.shape?.let { index ->
                    val shape = shape(trip) ?: return@let null
                    tracks.getOrPut(index) { shape to place?.let { shape.distancesOf(listOf(it)).first() } }
                }
                StationDeparture(
                    trip = TripKey(day, trip.id),
                    departure = day.gtfsTime(trip.departures[match.from]),
                    shape = track?.first,
                    along = track?.second,
                )
            }
            .sortedWith(compareBy({ it.departure }, { it.trip.tripId }))
    }

    /**
     * A trip by id on a service day (TT-251, D127): its stops in calling order with their scheduled times, its line, and its
     * track over all of its stops with each placed on it, as [ridePlan] places a ride's. Null when no trip has the id or it
     * does not run that day.
     */
    fun trip(id: String, day: ServiceDay): TimetableTrip? {
        val index = tripIndex[id] ?: return null
        if (tripsByDate[day.dateKey]?.contains(index) != true) return null
        val trip = feed.trips[index]
        val stops = trip.stops.indices.map { position ->
            val stop = feed.stops[trip.stops[position]]
            TimetableTrip.Stop(
                station = Station(id = stop.id, name = stop.name, place = stop.place),
                arrival = day.gtfsTime(trip.arrivals[position]),
                departure = day.gtfsTime(trip.departures[position]),
            )
        }
        val places = stops.mapNotNull { it.station.place }
        val track = shape(trip)?.takeIf { places.size == stops.size }?.let { RidePlan.Track(it, it.distancesOf(places)) }
        return TimetableTrip(TripKey(day, trip.id), feed.lines[trip.line].id, stops, track)
    }

    /**
     * The trains a rider at [station] may take by mistake (TT-251, D127): every rail trip leaving it that day with a track,
     * not ending there, with the station's place on its track (as [departures] places it) and its stops after it.
     */
    fun candidates(station: String, day: ServiceDay): List<WrongTrainCandidate> {
        val place = stopIndex[station]?.let { feed.stops[it].place } ?: return emptyList()
        val tracks = mutableMapOf<Int, Pair<TrackShape, Double?>>()
        return leaving(station, day).mapNotNull { match ->
            val trip = feed.trips[match.trip]
            val index = trip.shape ?: return@mapNotNull null
            val shape = shape(trip) ?: return@mapNotNull null
            val track = tracks.getOrPut(index) { shape to shape.distancesOf(listOf(place)).firstOrNull() }
            val along = track.second ?: return@mapNotNull null
            WrongTrainCandidate(
                trip = TripKey(day, trip.id),
                lineId = feed.lines[trip.line].id,
                departure = day.gtfsTime(trip.departures[match.from]),
                shape = track.first,
                originAlong = along,
                stopsAfter = trip.stops.subList(match.from + 1, trip.stops.size).map { feed.stops[it].id },
            )
        }.sortedWith(compareBy({ it.departure }, { it.trip.tripId }))
    }

    /**
     * The same trips as [departures], each as a call that starts and ends at the station, so `TripUpdate.live` reads only
     * what the live feed says there: cancelled, the stop skipped, or the expected departure (TT-242).
     */
    fun departureCalls(station: String, day: ServiceDay): List<Call> = leaving(station, day).map { match ->
        val trip = feed.trips[match.trip]
        Call(
            tripId = trip.id,
            stops = trip.stops.map { feed.stops[it].id },
            arrivals = trip.arrivals.map { day.gtfsTime(it) },
            departures = trip.departures.map { day.gtfsTime(it) },
            from = match.from,
            to = match.from,
        )
    }

    /**
     * The first direct train between the two stations from [day] on, either way (today, else the next day that has one),
     * and the track of its ride between the two (TT-234, D116). Null when no train joins them in [days] days or that trip
     * has no shape: Automatic direction's track check is then left out.
     */
    fun directionTrack(first: String, second: String, day: ServiceDay, days: Int = 14): DirectionRule.Track? {
        for (offset in 0 until days) {
            val date = day.adding(offset)
            for ((from, to) in listOf(first to second, second to first)) {
                val call = directCalls(from, to, date).firstOrNull() ?: continue
                val track = ridePlan(Ride(TripKey(date, call.tripId), from, to))?.track ?: return null
                val start = track.stopDistances.firstOrNull() ?: return null
                val end = track.stopDistances.lastOrNull() ?: return null
                return DirectionRule.Track(track.shape, mapOf(from to start, to to end))
            }
        }
        return null
    }

    private fun shape(trip: GtfsFeed.Trip): TrackShape? {
        val index = trip.shape ?: return null
        val shapes = feed.shapes ?: return null
        return if (index < shapes.size) TrackShape.fromFlat(shapes[index].points) else null
    }

    private class Leaving(val trip: Int, val from: Int)

    /** The trips that run on the day and call at the station before their last stop, with its position. */
    private fun leaving(station: String, day: ServiceDay): List<Leaving> {
        val stop = stopIndex[station] ?: return emptyList()
        return tripsByDate[day.dateKey].orEmpty().mapNotNull { index ->
            val stops = feed.trips[index].stops
            val from = stops.indexOf(stop)
            if (from < 0 || from >= stops.size - 1) null else Leaving(index, from)
        }
    }

    private class Match(val trip: Int, val from: Int, val to: Int)

    /** The trips that run on the day and call at the origin, then later at the destination, with both positions. */
    private fun calls(origin: String, destination: String, day: ServiceDay): List<Match> {
        val a = stopIndex[origin] ?: return emptyList()
        val b = stopIndex[destination] ?: return emptyList()
        if (a == b) return emptyList()
        return tripsByDate[day.dateKey].orEmpty().mapNotNull { index ->
            val stops = feed.trips[index].stops
            val from = stops.indexOf(a).takeIf { it >= 0 } ?: return@mapNotNull null
            val to = (from + 1 until stops.size).firstOrNull { stops[it] == b } ?: return@mapNotNull null
            Match(index, from, to)
        }
    }

    private companion object {
        /**
         * For each stop, metres from Union along each line's trains (the sum of the straight hops between calls), by line
         * name, the least over the trips that call at Union (TT-200, D83): a line's stations in the order its trains reach
         * them. Each stopping pattern is walked once.
         */
        fun distancesFromUnion(feed: GtfsFeed): Map<Int, Map<String, Double>> {
            val union = feed.stops.indexOfFirst { it.id == "UN" }.takeIf { it >= 0 } ?: return emptyMap()
            val result = mutableMapOf<Int, MutableMap<String, Double>>()
            val walked = mutableSetOf<List<Int>>()
            for (trip in feed.trips) {
                val start = trip.stops.indexOf(union).takeIf { it >= 0 } ?: continue
                if (!walked.add(listOf(trip.line) + trip.stops)) continue
                val name = feed.lines[trip.line].name
                for (direction in listOf(1, -1)) {
                    var distance = 0.0
                    var previous = start
                    var index = start + direction
                    while (index in trip.stops.indices) {
                        val from = feed.stops[trip.stops[previous]].place ?: break
                        val to = feed.stops[trip.stops[index]].place ?: break
                        distance += TrackShape.distance(from, to)
                        val stop = trip.stops[index]
                        val along = result.getOrPut(stop) { mutableMapOf() }
                        along[name] = minOf(along[name] ?: Double.POSITIVE_INFINITY, distance)
                        previous = index
                        index += direction
                    }
                }
            }
            return result
        }

        /**
         * Finder's order (the iPhone's `localizedStandardCompare`) as far as station names need it: case-insensitive, with
         * runs of digits compared as numbers.
         */
        fun standardCompare(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                if (a[i].isDigit() && b[j].isDigit()) {
                    val startA = i
                    val startB = j
                    while (i < a.length && a[i].isDigit()) i++
                    while (j < b.length && b[j].isDigit()) j++
                    val numberA = a.substring(startA, i).trimStart('0')
                    val numberB = b.substring(startB, j).trimStart('0')
                    if (numberA.length != numberB.length) return numberA.length - numberB.length
                    val compared = numberA.compareTo(numberB)
                    if (compared != 0) return compared
                } else {
                    val compared = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                    if (compared != 0) return compared
                    i++
                    j++
                }
            }
            return (a.length - i) - (b.length - j)
        }
    }
}
