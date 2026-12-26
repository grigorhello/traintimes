package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TrackShape
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import okio.Buffer
import okio.Source

/**
 * The rail part of a GTFS feed, as kept on device (TT-130, D35): stations, lines, each service's dates and each trip's
 * stops and times, and the track each trip runs on (TT-171). Feed types stay inside the GTFS repository; screens read
 * domain types ([GtfsTimetable]). The iPhone's `GTFSFeed`.
 */
@Serializable
data class GtfsFeed(
    /** [CURRENT_VERSION] when imported; null in a copy stored in an older form. */
    val version: Int? = null,
    /** When it was imported, in milliseconds since 1970 ([importedAt]). */
    val importedAtMillis: Long,
    val stops: List<Stop>,
    val lines: List<Line>,
    /** Each service's dates as yyyymmdd, ascending. */
    val services: List<List<Int>>,
    val trips: List<Trip>,
    /** The tracks the rail trips run on (TT-171). Null in a copy imported before them; empty when the feed has no shapes.txt. */
    val shapes: List<Shape>? = null,
) {
    val importedAt: Instant get() = Instant.fromEpochMilliseconds(importedAtMillis)

    @Serializable
    data class Stop(
        val id: String,
        val name: String,
        /** Where the station is (WGS 84), to place it on its trips' track (TT-171). Null where the feed gives none. */
        val latitude: Double? = null,
        val longitude: Double? = null,
        /** GTFS `wheelchair_boarding` (TT-275, D143): 1 is true, 2 false; null when the feed says 0 or nothing. */
        val isStepFree: Boolean? = null,
    ) {
        val place: GeoPoint?
            get() = if (latitude != null && longitude != null) GeoPoint(latitude, longitude) else null
    }

    @Serializable
    data class Line(
        /** The route's short name ("LW"), which stays the same from one feed to the next; the route id does not. */
        val id: String,
        val name: String,
        /** "#98002e"; null when the feed has none. */
        val color: String?,
        /** The feed's route ids for the line ("09261126-LW"), to scope service alerts to it (TT-132). */
        val routeIds: List<String>? = null,
    )

    @Serializable
    data class Trip(
        val id: String,
        /** Index into [lines]. */
        val line: Int,
        /** Index into [services]. */
        val service: Int,
        /** Indexes into [stops], in calling order. */
        val stops: List<Int>,
        /** Seconds after noon minus 12 h on the service date, the GTFS reference: 25:10:00 is 90,600. */
        val arrivals: List<Int>,
        val departures: List<Int>,
        /** Index into [shapes]; null when the feed gives the trip no track (TT-171). */
        val shape: Int? = null,
        /** GTFS `bikes_allowed` (TT-275, D143): 1 is true, 2 false (GO's rush hour trains); null when the feed says 0 or nothing. */
        val bikesAllowed: Boolean? = null,
    )

    /** A trip's track (GTFS shapes.txt, TT-171): latitude and longitude pairs in order, simplified on import. */
    @Serializable
    data class Shape(
        val id: String,
        /** Latitude, longitude, latitude, longitude, … */
        val points: List<Double>,
    )

    sealed class ImportException(message: String) : Exception(message) {
        data class MissingFile(val name: String) : ImportException("missing $name")
        class NoRail : ImportException("no rail") {
            override fun equals(other: Any?): Boolean = other is NoRail
            override fun hashCode(): Int = 1
        }
    }

    companion object {
        /**
         * The stored form's version: a copy on device older than this is imported again once ([GtfsFeedStore.isDue]), in the
         * background while it still shows. 1: bikes per trip and step-free access per station (TT-275, D143).
         */
        const val CURRENT_VERSION = 1

        /**
         * The part of a route id that stays the same from one feed to the next: GO's route ids carry the schedule period
         * ("09261126-LW"), which changes between feeds, so a live alert and an older copy on device may differ in it (D37).
         */
        fun routeCode(routeId: String): String = routeId.split('-').lastOrNull { it.isNotEmpty() } ?: routeId

        /** Imports the rail routes (route_type 2) of a GTFS zip in memory (tests). */
        fun fromZip(zip: ByteArray, importedAt: Instant): GtfsFeed = fromZip(ZipArchive(zip), importedAt)

        /** Imports the rail routes (route_type 2) of a GTFS zip, reading each feed file from it as a stream (TT-320). */
        fun fromZip(archive: ZipArchive, importedAt: Instant): GtfsFeed = importFiles(importedAt) { archive.source(it) }

        /** [importFiles] from feed files in memory: [file] returns one's contents by name, null when the feed has none. */
        fun import(importedAt: Instant, file: (String) -> ByteArray?): GtfsFeed =
            importFiles(importedAt) { name -> file(name)?.let { Buffer().write(it) } }

        /**
         * Imports the rail routes (route_type 2): their trips, stop times, stations, service dates and track shapes. [open]
         * opens a feed file by name, null when the feed has none; each file is read once, a chunk at a time, and closed, so
         * only the rail rows kept are ever held (TT-320: GO's whole feed unzipped outgrew a phone's 192 MB heap).
         */
        fun importFiles(importedAt: Instant, open: (String) -> Source?): GtfsFeed {
            fun required(name: String): Source = open(name) ?: throw ImportException.MissingFile(name)

            // Rail routes. Routes that share a short name are one line.
            val lineIds = mutableListOf<String>()
            val lineNames = mutableListOf<String>()
            val lineColors = mutableListOf<String?>()
            val lineRoutes = mutableListOf<MutableList<String>>()
            val lineByRoute = mutableMapOf<String, Int>()
            GtfsCsv.forEach(required("routes.txt")) { route ->
                if (route["route_type"] != "2") return@forEach
                val id = route["route_short_name"].ifEmpty { route["route_id"] }
                if (id !in lineIds) {
                    val name = route["route_long_name"]
                    val color = route["route_color"]
                    lineIds += id
                    lineNames += name.ifEmpty { id }
                    lineColors += if (color.isEmpty()) null else "#$color"
                    lineRoutes += mutableListOf<String>()
                }
                val index = lineIds.indexOf(id)
                lineRoutes[index] += route["route_id"]
                lineByRoute[route["route_id"]] = index
            }
            if (lineIds.isEmpty()) throw ImportException.NoRail()
            val lines = lineIds.indices.map { Line(lineIds[it], lineNames[it], lineColors[it], lineRoutes[it]) }

            // Their trips.
            val tripIds = mutableListOf<String>()
            val tripLines = mutableListOf<Int>()
            val tripServices = mutableListOf<String>()
            val tripShapes = mutableListOf<String>()
            val tripBikes = mutableListOf<Boolean?>()
            val tripIndex = mutableMapOf<String, Int>()
            GtfsCsv.forEach(required("trips.txt")) { trip ->
                val line = lineByRoute[trip["route_id"]] ?: return@forEach
                if (trip["trip_id"] in tripIndex) return@forEach
                tripIndex[trip["trip_id"]] = tripIds.size
                tripIds += trip["trip_id"]
                tripLines += line
                tripServices += trip["service_id"]
                tripShapes += trip["shape_id"]
                tripBikes += yesNo(trip["bikes_allowed"])
            }

            // Their stop times; stop_times.txt is mostly buses, so other rows are skipped unsplit. A stop with no time is skipped.
            class Call(val sequence: Int, val stop: String, val arrival: Int, val departure: Int)
            val calls = List(tripIds.size) { mutableListOf<Call>() }
            GtfsCsv.forEach(required("stop_times.txt"), GtfsCsv.Filter("trip_id") { it in tripIndex }) { time ->
                val index = tripIndex[time["trip_id"]] ?: return@forEach
                val sequence = time["stop_sequence"].toIntOrNull() ?: return@forEach
                val departureTime = seconds(time["departure_time"])
                val arrival = seconds(time["arrival_time"]) ?: departureTime ?: return@forEach
                calls[index] += Call(sequence, time["stop_id"], arrival, departureTime ?: arrival)
            }

            // Stations: a platform with a parent station counts as that station.
            val stopNames = mutableMapOf<String, String>()
            val stopPlaces = mutableMapOf<String, GeoPoint>()
            val stepFree = mutableMapOf<String, Boolean?>()
            val parents = mutableMapOf<String, String>()
            GtfsCsv.forEach(required("stops.txt")) { stop ->
                val id = stop["stop_id"]
                stopNames[id] = stop["stop_name"]
                stepFree[id] = yesNo(stop["wheelchair_boarding"])
                val latitude = stop["stop_lat"].toDoubleOrNull()
                val longitude = stop["stop_lon"].toDoubleOrNull()
                if (latitude != null && longitude != null) stopPlaces[id] = GeoPoint(latitude, longitude)
                if (stop["parent_station"].isNotEmpty()) parents[id] = stop["parent_station"]
            }

            // Track shapes (TT-171): shapes.txt is mostly buses, so only the rail trips' shapes are split. Each is simplified
            // to the points that matter within a few metres, which keeps the copy on device small.
            val railShapes = tripShapes.filter { it.isNotEmpty() }.toSet()
            val shapePoints = mutableMapOf<String, MutableList<Pair<Int, GeoPoint>>>()
            open("shapes.txt")?.let { shapesFile ->
                GtfsCsv.forEach(shapesFile, GtfsCsv.Filter("shape_id") { it in railShapes }) { point ->
                    val sequence = point["shape_pt_sequence"].toIntOrNull() ?: return@forEach
                    val latitude = point["shape_pt_lat"].toDoubleOrNull() ?: return@forEach
                    val longitude = point["shape_pt_lon"].toDoubleOrNull() ?: return@forEach
                    shapePoints.getOrPut(point["shape_id"]) { mutableListOf() } += sequence to GeoPoint(latitude, longitude)
                }
            }

            // Service dates: calendar.txt weekly patterns, then calendar_dates.txt additions (1) and removals (2).
            val usedServices = tripServices.toSet()
            val dates = mutableMapOf<String, MutableSet<Int>>()
            open("calendar.txt")?.let { calendar ->
                val weekdays = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")
                GtfsCsv.forEach(calendar) { service ->
                    val id = service["service_id"]
                    if (id !in usedServices) return@forEach
                    val start = service["start_date"].toIntOrNull() ?: return@forEach
                    val end = service["end_date"].toIntOrNull() ?: return@forEach
                    val runs = weekdays.map { service[it] == "1" }
                    var day = ServiceDay.fromDateKey(start)
                    while (day.dateKey <= end) {
                        if (runs[day.weekday - 1]) dates.getOrPut(id) { mutableSetOf() } += day.dateKey
                        day = day.adding(1)
                    }
                }
            }
            open("calendar_dates.txt")?.let { calendarDates ->
                GtfsCsv.forEach(calendarDates) { exception ->
                    val id = exception["service_id"]
                    if (id !in usedServices) return@forEach
                    val date = exception["date"].toIntOrNull() ?: return@forEach
                    when (exception["exception_type"]) {
                        "1" -> dates.getOrPut(id) { mutableSetOf() } += date
                        "2" -> dates[id]?.remove(date)
                    }
                }
            }

            // The stored form: only trips that run on some date and call at two stations or more.
            val stops = mutableListOf<Stop>()
            val stopIndex = mutableMapOf<String, Int>()
            val services = mutableListOf<List<Int>>()
            val serviceIndex = mutableMapOf<String, Int>()
            val shapes = mutableListOf<Shape>()
            val shapeIndex = mutableMapOf<String, Int>()
            val trips = mutableListOf<Trip>()
            for (index in tripIds.indices) {
                val ordered = calls[index].sortedBy { it.sequence }
                val serviceDates = dates[tripServices[index]]
                if (ordered.size < 2 || serviceDates.isNullOrEmpty()) continue
                val service = serviceIndex.getOrPut(tripServices[index]) {
                    services += serviceDates.sorted()
                    services.size - 1
                }
                val indexes = ordered.map { call ->
                    val id = parents[call.stop] ?: call.stop
                    stopIndex.getOrPut(id) {
                        val name = stopNames[id].orEmpty()
                        val place = stopPlaces[id]
                        stops += Stop(id, name.ifEmpty { id }, place?.latitude, place?.longitude, stepFree[id])
                        stops.size - 1
                    }
                }
                val shapeId = tripShapes[index]
                val points = shapePoints[shapeId]
                if (shapeId !in shapeIndex && points != null && points.size >= 2) {
                    shapeIndex[shapeId] = shapes.size
                    val track = TrackShape.simplified(points.sortedBy { it.first }.map { it.second }, tolerance = 3.0)
                    shapes += Shape(shapeId, track.flatMap { listOf(it.latitude, it.longitude) })
                }
                trips += Trip(
                    id = tripIds[index],
                    line = tripLines[index],
                    service = service,
                    stops = indexes,
                    arrivals = ordered.map { it.arrival },
                    departures = ordered.map { it.departure },
                    shape = shapeIndex[shapeId],
                    bikesAllowed = tripBikes[index],
                )
            }
            if (trips.isEmpty()) throw ImportException.NoRail()

            return GtfsFeed(
                version = CURRENT_VERSION,
                importedAtMillis = importedAt.toEpochMilliseconds(),
                stops = stops,
                lines = lines,
                services = services,
                trips = trips,
                shapes = shapes,
            )
        }

        /** GTFS's three-way fields (`bikes_allowed`, `wheelchair_boarding`): "1" yes, "2" no, anything else unknown. */
        fun yesNo(field: String): Boolean? = when (field) {
            "1" -> true
            "2" -> false
            else -> null
        }

        /** "25:10:00" as 90,600 seconds; null when empty or malformed. Hours may pass 24 and may have one digit. */
        fun seconds(time: String): Int? {
            val parts = time.split(':')
            if (parts.size != 3) return null
            val hours = parts[0].toIntOrNull() ?: return null
            val minutes = parts[1].toIntOrNull() ?: return null
            val seconds = parts[2].toIntOrNull() ?: return null
            return hours * 3600 + minutes * 60 + seconds
        }
    }
}
