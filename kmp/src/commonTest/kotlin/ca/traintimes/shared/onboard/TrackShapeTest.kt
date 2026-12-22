package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.schedule.GtfsFeed
import ca.traintimes.shared.schedule.GtfsTimetable
import ca.traintimes.shared.support.OnBoardFixtures
import ca.traintimes.shared.support.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Instant

/** TT-171: placing a position on a trip's track, and importing the tracks from shapes.txt. The iPhone's `TrackShapeTests`. */
class TrackShapeTest {
    /** About 1 km due east along Toronto's latitude, then 1 km due north. */
    private val corner = TrackShape(
        listOf(GeoPoint(43.6, -79.4), GeoPoint(43.6, -79.387_59), GeoPoint(43.609, -79.387_59)),
    )

    @Test
    fun projectionGivesTheDistanceAlongAndOffTheLine() {
        assertEquals(1_000.0, corner.distances[1], 5.0)
        assertEquals(2_000.0, corner.length, 10.0)
        // 100 m north of the first segment's middle.
        val projection = corner.project(GeoPoint(43.600_9, -79.393_8))
        assertEquals(500.0, projection.along, 5.0)
        assertEquals(100.0, projection.off, 2.0)
        // Before the start: the start, and the distance to it.
        val before = corner.project(GeoPoint(43.6, -79.401_24))
        assertEquals(0.0, before.along)
        assertEquals(100.0, before.off, 2.0)
    }

    @Test
    fun aPointAlongTheLineProjectsBackToItsDistance() {
        for (distance in listOf(0.0, 250.0, 999.0, 1_000.0, 1_500.0, 2_000.0)) {
            assertEquals(distance, corner.project(corner.pointAt(distance)).along, 1.0, "$distance")
            assertEquals(0.0, corner.project(corner.pointAt(distance)).off, 1.0, "$distance")
        }
        assertEquals(corner.points.first(), corner.pointAt(-10.0))
        assertEquals(corner.points.last(), corner.pointAt(5_000.0))
    }

    /** A line that doubles back keeps its stops in calling order: the third stop is nearest the start, but comes after the second. */
    @Test
    fun stopsKeepTheirCallingOrder() {
        val hairpin = TrackShape(
            listOf(GeoPoint(43.6, -79.4), GeoPoint(43.6, -79.387_59), GeoPoint(43.600_5, -79.387_59), GeoPoint(43.600_5, -79.4)),
        )
        val stops = listOf(hairpin.points[0], hairpin.points[1], GeoPoint(43.600_5, -79.399))
        val distances = hairpin.distancesOf(stops)
        assertEquals(0.0, distances[0], 1.0)
        assertEquals(1_000.0, distances[1], 5.0)
        assertEquals(1_974.0, distances[2], 5.0)
    }

    @Test
    fun simplifyingKeepsTheCornersOnly() {
        val straight = (0..10).map { GeoPoint(43.6, -79.4 + it * 0.001) }
        val bent = straight + GeoPoint(43.61, -79.39)
        assertEquals(listOf(straight[0], straight[10], bent[11]), TrackShape.simplified(bent, 3.0))
    }

    /** shapes.txt is imported for rail trips only, in sequence order, with each station's place (D35 ignored it before). */
    @Test
    fun shapesImportForRailTripsOnly() {
        val files = mapOf(
            "routes.txt" to "route_id,route_short_name,route_long_name,route_type\nR1,LW,Lakeshore West,2\nB1,56,Oakville / Oshawa,3",
            "stops.txt" to "stop_id,stop_name,stop_lat,stop_lon,location_type,parent_station\n" +
                "OA,Oakville GO,43.455594,-79.682242,1,\n" +
                "OA-1,\"Oakville GO, platform 1\",43.4556,-79.6823,0,OA\n" +
                "UN,Union Station GO,43.645195,-79.3806,1,",
            "trips.txt" to "route_id,service_id,trip_id,shape_id\nR1,DAY,train,RAIL\nB1,DAY,bus,BUS",
            "stop_times.txt" to """
                trip_id,arrival_time,departure_time,stop_id,stop_sequence
                train,07:32:00,07:32:00,OA-1,1
                train,08:05:00,08:05:00,UN,2
                bus,07:00:00,07:00:00,OA,1
                bus,08:30:00,08:30:00,UN,2
            """.trimIndent(),
            "calendar_dates.txt" to "service_id,date,exception_type\nDAY,20261109,1",
            "shapes.txt" to """
                shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence
                RAIL,43.645195,-79.3806,3
                RAIL,43.455594,-79.682242,1
                RAIL,43.55,-79.5,2
                BUS,43.5,-79.5,1
                BUS,43.6,-79.4,2
            """.trimIndent(),
        )
        val feed = GtfsFeed.import(Instant.fromEpochSeconds(0)) { files[it]?.encodeToByteArray() }
        assertEquals(listOf("RAIL"), feed.shapes?.map { it.id })
        assertEquals(listOf(43.455594, -79.682242, 43.55, -79.5, 43.645195, -79.3806), feed.shapes?.first()?.points)
        assertEquals(listOf<Int?>(0), feed.trips.map { it.shape })
        assertEquals(43.455594, feed.stops.first().latitude, "A platform takes its station's place")
        assertEquals(-79.682242, feed.stops.first().longitude)

        val ride = Ride(TripKey(ServiceDay(2026, 11, 9), "train"), "OA", "UN")
        val plan = assertNotNull(GtfsTimetable(feed).ridePlan(ride))
        assertEquals(listOf("OA", "UN"), plan.stops.map { it.station.id })
        val track = assertNotNull(plan.track)
        assertEquals(0.0, track.stopDistances[0], 1.0)
        assertEquals(track.shape.length, track.stopDistances[1], 1.0)
    }

    /** Without shapes.txt, a ride has no track and runs on the timetable. */
    @Test
    fun aTripWithoutAShapeHasNoTrack() {
        val timetable = GtfsTimetable(GtfsFeed.fromZip(Samples.gtfsZip(), Instant.fromEpochSeconds(0)))
        assertEquals(emptyList(), timetable.feed.shapes)
        val plan = assertNotNull(timetable.ridePlan(OnBoardFixtures.ride))
        assertEquals(6, plan.stops.size)
        assertNull(plan.track)
    }
}
