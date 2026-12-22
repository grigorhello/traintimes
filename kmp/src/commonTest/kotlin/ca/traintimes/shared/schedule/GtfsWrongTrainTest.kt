package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.support.OnBoardFixtures
import ca.traintimes.shared.support.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/**
 * TT-251 (D127): a trip by id and the trains leaving a station, on the sample feed (Nov 27) with synthetic tracks: the
 * Lakeshore West shapes are `OnBoardFixtures`' Union to Oakville line (the eastbound one turned round), Kitchener's run
 * Union, Bramalea, Kitchener. The iPhone's `GTFSWrongTrainTests`.
 */
class GtfsWrongTrainTest {
    private val friday = OnBoardFixtures.friday

    private fun timetable(withShapes: Boolean = true): GtfsTimetable {
        val archive = ZipArchive(Samples.gtfsZip())
        val lakeshore = OnBoardFixtures.SHAPES.trim().lines().drop(1).map { line ->
            val fields = line.split(",")
            "${fields[1]},${fields[2]}"
        }
        val kitchener = listOf("43.645195,-79.380600", "43.702259,-79.688751", "43.455686,-80.493130")
        val rows = mutableListOf("shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence,shape_dist_traveled")
        for ((id, points) in listOf(
            "UNAL" to lakeshore, "UNAP" to lakeshore, "UNHA" to lakeshore, "UNNI" to lakeshore, "ALUN" to lakeshore.reversed(),
            "UNBE" to kitchener, "UNKI" to kitchener, "KIUN" to kitchener.reversed(),
        )) {
            points.forEachIndexed { index, point -> rows.add("$id,$point,${index + 1},") }
        }
        val shapes = rows.joinToString("\n")
        return GtfsTimetable(
            GtfsFeed.import(Instant.fromEpochSeconds(0)) { name ->
                if (name == "shapes.txt") (if (withShapes) shapes.encodeToByteArray() else null) else archive.data(name)
            },
        )
    }

    private fun time(hours: Int, minutes: Int): Instant = OnBoardFixtures.time(hours, minutes)

    @Test
    fun aTripByIdHasItsStopsItsLineAndItsTrack() {
        val trip = assertNotNull(timetable().trip("20261127-LW-1327", friday))
        assertEquals(TripKey(friday, "20261127-LW-1327"), trip.key)
        assertEquals("LW", trip.lineId)
        assertEquals("UN", trip.stops.first().station.id)
        assertEquals(time(17, 35), trip.stops.first().departure)
        assertEquals("AP", trip.stops.last().station.id)
        assertEquals(time(18, 29), trip.stops.last().arrival)
        assertNotNull(trip.stops.first().station.place)
        val track = assertNotNull(trip.track)
        assertEquals(trip.stops.size, track.stopDistances.size, "every stop placed")
        assertEquals(track.stopDistances.sorted(), track.stopDistances, "in calling order")
    }

    @Test
    fun aTripByIdIsNullOnAnotherDayOrUnknownAndHasNoTrackWithoutShapes() {
        val table = timetable()
        assertNull(table.trip("20261127-LW-1327", ServiceDay(2026, 11, 9)))
        assertNull(table.trip("20261127-LW-9999", friday))
        val plain = assertNotNull(timetable(withShapes = false).trip("20261127-LW-1327", friday))
        assertNull(plain.track)
    }

    @Test
    fun theCandidatesAtUnion() {
        val candidates = timetable().candidates("UN", friday)
        val byId = candidates.groupBy { it.trip.tripId }.mapValues { it.value.first() }
        // Two pairs leaving a minute apart, Kitchener and Lakeshore West.
        assertEquals(time(17, 34), byId["20261127-GT-3227"]?.departure)
        assertEquals(time(17, 35), byId["20261127-LW-1327"]?.departure)
        assertEquals(time(17, 50), byId["20261127-LW-1879"]?.departure)
        assertEquals(time(17, 51), byId["20261127-GT-3877"]?.departure)
        // Block 70P: the Kitchener train ends at Union and is no candidate there; it leaves again as LW-1077.
        assertNull(byId["20261127-GT-3776"])
        assertEquals(time(17, 29), byId["20261127-LW-1077"]?.departure)
        val lakeshore = assertNotNull(byId["20261127-LW-1327"])
        assertEquals("LW", lakeshore.lineId)
        assertEquals(0.0, lakeshore.originAlong, 1.0, "Union is where its track starts")
        assertEquals("EX", lakeshore.stopsAfter.first())
        assertEquals("AP", lakeshore.stopsAfter.last())
        assertTrue(candidates.all { it.stopsAfter.isNotEmpty() })
        assertEquals(candidates.map { it.departure }.sorted(), candidates.map { it.departure })
    }

    @Test
    fun theCandidatesAtClarksonGoBothWays() {
        val candidates = timetable().candidates("CL", friday)
        val byId = candidates.groupBy { it.trip.tripId }.mapValues { it.value.first() }
        val west = assertNotNull(byId["20261127-LW-1977"])
        assertEquals(time(17, 24), west.departure)
        assertEquals("OA", west.stopsAfter.first())
        val east = assertNotNull(byId["20261127-LW-1028"])
        assertEquals(time(17, 39), east.departure)
        assertEquals("UN", east.stopsAfter.last())
        assertTrue(west.originAlong > 0)
        assertTrue(east.originAlong > 0)
    }

    @Test
    fun noCandidateWithoutATrack() {
        assertTrue(timetable(withShapes = false).candidates("UN", friday).isEmpty())
    }
}
