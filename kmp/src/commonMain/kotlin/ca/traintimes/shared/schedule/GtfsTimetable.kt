package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.TripStop
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.TrainTag
import kotlin.time.Instant

/**
 * What the app asks of an imported GTFS feed (TT-130): stations, the line between two of them, and the direct trains
 * between them on a service day, as domain types (the iPhone's `GTFSTimetable`). Ride plans, a station's departures and a
 * trip by id come with shared logic part 2 (TT-313).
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
