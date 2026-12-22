package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.schedule.GtfsFeed
import ca.traintimes.shared.schedule.GtfsTimetable
import ca.traintimes.shared.support.OnBoardFixtures
import ca.traintimes.shared.support.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/**
 * TT-232, D111: which stations a ride passes without stopping and where they lie on a stretch. The plan part of the
 * iPhone's `RideExpressTests`; the rows, the train's place and the card are the ride screen's (TT-314).
 */
class RidePlanSkippedTest {
    private val friday = OnBoardFixtures.friday

    private fun t(hours: Int, minutes: Int): Instant = OnBoardFixtures.time(hours, minutes)

    private fun stop(id: String, name: String, time: Instant) = RidePlan.Stop(Station(id = id, name = name), time, time)

    /** Union, Mimico and Clarkson: Exhibition is passed on the first stretch, Long Branch and Port Credit on the second. */
    private fun mixedPlan(): RidePlan {
        val stops = listOf(stop("UN", "Union Station GO", t(17, 13)), stop("MI", "Mimico GO", t(17, 25)), stop("CL", "Clarkson GO", t(17, 43)))
        return RidePlan(stops, null, RidePlan.skipped(stops, null, "LW"))
    }

    @Test
    fun anUnknownOrderFallsBackToTheStopsOnly() {
        val stops = listOf(stop("UN", "Union Station GO", t(17, 13)), stop("ZZ", "Elsewhere GO", t(17, 39)))
        assertEquals(emptyList(), RidePlan.skipped(stops, null, "LW"))
        val ends = listOf(stop("UN", "Union Station GO", t(17, 13)), stop("CL", "Clarkson GO", t(17, 39)))
        assertEquals(emptyList(), RidePlan.skipped(ends, null, null), "No line: no order")
    }

    @Test
    fun withNoTrackTheSkippedStationsAreSpacedEvenly() {
        val skipped = mixedPlan().skipped
        assertEquals(listOf("EX", "LO", "PO"), skipped.map { it.station.id })
        assertEquals(listOf(0, 1, 1), skipped.map { it.after })
        assertEquals(0.5, skipped[0].along, 0.0001)
        assertEquals(1.0 / 3, skipped[1].along, 0.0001)
        assertEquals(2.0 / 3, skipped[2].along, 0.0001)
    }

    /**
     * On a track they are spaced by distance and a station off the track is left out: the fixture's stopping train turned
     * into one that calls only at Union and Clarkson on the same track (the iPhone's demo express, on the fixture's track).
     */
    @Test
    fun onATrackTheyAreSpacedByDistanceAndAStationOffTheTrackIsLeftOut() {
        val stopping = OnBoardFixtures.plan()
        assertEquals(listOf("UN", "EX", "MI", "LO", "PO", "CL"), stopping.stops.map { it.station.id })
        val track = assertNotNull(stopping.track)
        val ends = listOf(stopping.stops.first(), stopping.stops.last())
        val express = RidePlan.Track(track.shape, listOf(track.stopDistances.first(), track.stopDistances.last()))
        val places = OnBoardFixtures.timetable.stations.filter { it.place != null }.associate { it.id to it.place!! }

        val skipped = RidePlan.skipped(ends, express, "LW", places)
        assertEquals(listOf("EX", "MI", "LO", "PO"), skipped.map { it.station.id })
        assertEquals(listOf(0, 0, 0, 0), skipped.map { it.after })
        val length = track.stopDistances.last() - track.stopDistances.first()
        for ((index, along) in skipped.map { it.along }.withIndex()) {
            val expected = (track.stopDistances[index + 1] - track.stopDistances.first()) / length
            assertEquals(expected, along, 0.005, "Where the station is along the track from Union to Clarkson")
        }
        assertEquals(skipped.map { it.along }.sorted(), skipped.map { it.along })

        // Mimico placed 5 km north of the track, as a station on another branch would be.
        val moved = places + ("MI" to GeoPoint(43.6614, -79.4978))
        assertEquals(listOf("EX", "LO", "PO"), RidePlan.skipped(ends, express, "LW", moved).map { it.station.id })
        // A train that stops everywhere passes nothing.
        assertEquals(emptyList(), stopping.skipped)
        assertFalse(stopping.isExpress)
    }

    @Test
    fun theFeedsExpressSkipsTheFourStationsBetweenUnionAndClarkson() {
        val timetable = GtfsTimetable(GtfsFeed.fromZip(Samples.gtfsZip(), Instant.fromEpochSeconds(0)))
        // The 4:50 PM from Union calls at Clarkson next; the 5:05 PM calls everywhere.
        val plan = assertNotNull(timetable.ridePlan(Ride(TripKey(friday, "20261127-LW-1875"), "UN", "CL")))
        assertEquals(listOf("UN", "CL"), plan.stops.map { it.station.id })
        assertEquals(listOf("EX", "MI", "LO", "PO"), plan.skipped.map { it.station.id })
        assertTrue(plan.isExpress)
        val all = assertNotNull(timetable.ridePlan(Ride(TripKey(friday, "20261127-LW-1127"), "UN", "CL")))
        assertEquals(6, all.stops.size)
        assertEquals(emptyList(), all.skipped)
        assertFalse(all.isExpress)
    }

    @Test
    fun aDayWithNoSuchTripHasNoPlan() {
        val timetable = GtfsTimetable(GtfsFeed.fromZip(Samples.gtfsZip(), Instant.fromEpochSeconds(0)))
        assertEquals(null, timetable.ridePlan(Ride(TripKey(ServiceDay(2026, 11, 26), "20261127-LW-1875"), "UN", "CL")))
    }
}
