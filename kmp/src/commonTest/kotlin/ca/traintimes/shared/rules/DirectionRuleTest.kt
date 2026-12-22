package ca.traintimes.shared.rules

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.rules.DirectionRule.Verdict
import ca.traintimes.shared.schedule.GtfsFeed
import ca.traintimes.shared.schedule.GtfsTimetable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/**
 * Automatic direction's rule (TT-234, D116), case by case, on Oakville GO to Union Station (about 32 km apart): which end a
 * reading is at, the readings in between or far from both, the circle too wide to tell and the old reading, the train check
 * on the track, and turn or ask. The iPhone's `DirectionRuleTests`.
 */
class DirectionRuleTest {
    private val oakville = GeoPoint(43.455594, -79.682242)
    private val union = GeoPoint(43.645195, -79.3806)

    /** From Oakville to Union: the rider is expected at Oakville. */
    private val ends = DirectionRule.Ends("OA", oakville, "UN", union)

    /** A straight track from Oakville to Union. */
    private val rails = TrackShape(listOf(oakville, union))
    private val metresPerDegree = 111_195.08

    private val apart: Double get() = TrackShape.distance(oakville, union)

    private val track: DirectionRule.Track get() = DirectionRule.Track(rails, mapOf("OA" to 0.0, "UN" to rails.length))

    /** [north] metres north and [east] metres east of [place]. */
    private fun moved(place: GeoPoint, north: Double = 0.0, east: Double = 0.0) = GeoPoint(
        place.latitude + north / metresPerDegree,
        place.longitude + east / (metresPerDegree * cos(place.latitude * PI / 180)),
    )

    /** The place on the straight line between the two stations, [distance] metres from Union. */
    private fun fromUnion(distance: Double): GeoPoint = rails.pointAt(rails.length - distance)

    /** The same, [distance] metres from Oakville. */
    private fun fromOakville(distance: Double): GeoPoint = rails.pointAt(distance)

    /** The way from Oakville to Union as a unit vector. */
    private val heading: Pair<Double, Double>
        get() {
            val north = (union.latitude - oakville.latitude) * metresPerDegree
            val east = (union.longitude - oakville.longitude) * metresPerDegree * cos((union.latitude + oakville.latitude) / 2 * PI / 180)
            val length = hypot(north, east)
            return north / length to east / length
        }

    /** [distance] metres before Union along the track and [off] metres to its side. */
    private fun beforeUnion(distance: Double, off: Double): GeoPoint =
        moved(fromUnion(distance), north = off * heading.second, east = -off * heading.first)

    private fun verdict(
        place: GeoPoint,
        radius: Double = 20.0,
        age: Double = 0.0,
        ends: DirectionRule.Ends? = null,
        track: DirectionRule.Track? = null,
    ): Verdict = DirectionRule.verdict(ends ?: this.ends, DirectionReading(place, radius, age), track)

    /** Union to Oakville: the same two stations the other way round. */
    private val turnedEnds = DirectionRule.Ends("UN", union, "OA", oakville)

    private val middle: GeoPoint get() = rails.pointAt(rails.length / 2)

    // Which end

    @Test
    fun theTwoStationsAreAbout32KmApart() {
        assertEquals(32_178.0, apart, 50.0)
        assertEquals(apart, rails.length, 1.0)
    }

    /** From is already the closer station: nothing to do. */
    @Test
    fun fromAlreadyTheCloserStationStays() {
        assertEquals(Verdict.STAYS, verdict(oakville))
        assertEquals(Verdict.STAYS, verdict(fromOakville(10_000.0)))
        assertEquals(Verdict.STAYS, verdict(union, ends = turnedEnds))
    }

    /** At the To station the route should leave from it. */
    @Test
    fun atTheToStationTurns() {
        assertEquals(Verdict.TURNS, verdict(union))
        assertEquals(Verdict.TURNS, verdict(fromUnion(10_000.0)))
        assertEquals(Verdict.TURNS, verdict(oakville, ends = turnedEnds))
    }

    /** The other station must be at least 1.5 times as far: each end reaches 12.9 km toward the other, the stretch between is nowhere. */
    @Test
    fun inBetweenIsNowhere() {
        assertEquals(Verdict.NOWHERE, verdict(middle))
        assertEquals(Verdict.NOWHERE, verdict(fromUnion(14_000.0)))
        assertEquals(Verdict.NOWHERE, verdict(fromOakville(14_000.0)))
        assertEquals(Verdict.TURNS, verdict(fromUnion(12_000.0)))
        assertEquals(Verdict.STAYS, verdict(fromOakville(12_000.0)))
    }

    /** The ticket's own example: Clarkson to Union is 25 km, each end reaches 10 km and the 5 km between is in between. */
    @Test
    fun clarksonToUnionReaches10KmFromEachEnd() {
        val clarkson = GeoPoint(43.513127, -79.633206)
        val ends = DirectionRule.Ends("CL", clarkson, "UN", union)
        val line = TrackShape(listOf(clarkson, union))
        assertEquals(25_094.0, line.length, 50.0)

        assertEquals(Verdict.TURNS, verdict(line.pointAt(line.length - 9_000), ends = ends))
        assertEquals(Verdict.STAYS, verdict(line.pointAt(9_000.0), ends = ends))
        assertEquals(Verdict.NOWHERE, verdict(line.pointAt(line.length - 11_000), ends = ends))
        assertEquals(Verdict.NOWHERE, verdict(line.pointAt(11_000.0), ends = ends))
        assertEquals(Verdict.NOWHERE, verdict(line.pointAt(line.length / 2), ends = ends))
    }

    /** The closer station is more than 15 km away, and the reading is not on its outer side: far from both. */
    @Test
    fun closerButBeyond15KmAndNotOnTheOuterSideIsNowhere() {
        val south = moved(union, north = -16_000.0)
        val toUnion = TrackShape.distance(south, union)
        val toOakville = TrackShape.distance(south, oakville)
        assertTrue(toUnion > DirectionRule.REACH)
        assertTrue(toOakville >= DirectionRule.RATIO * toUnion, "the ratio alone would give an answer")
        assertTrue(toOakville < apart, "not on Union's outer side")
        assertEquals(Verdict.NOWHERE, verdict(south, radius = 0.0))
        assertEquals(Verdict.TURNS, verdict(moved(union, north = -14_000.0), radius = 0.0))

        assertEquals(Verdict.NOWHERE, verdict(moved(oakville, north = 16_000.0), radius = 0.0))
        assertEquals(Verdict.STAYS, verdict(moved(oakville, north = 14_000.0), radius = 0.0))
    }

    /** Beyond 15 km but on the station's outer side, the closer station is still the answer. */
    @Test
    fun beyond15KmOnTheOuterSideGivesAnAnswer() {
        val north = moved(union, north = 20_000.0)
        assertTrue(TrackShape.distance(north, union) > DirectionRule.REACH)
        assertTrue(TrackShape.distance(north, oakville) > apart)
        assertEquals(Verdict.TURNS, verdict(north))

        val south = moved(oakville, north = -20_000.0)
        assertTrue(TrackShape.distance(south, oakville) > DirectionRule.REACH)
        assertTrue(TrackShape.distance(south, union) > apart)
        assertEquals(Verdict.STAYS, verdict(south))
    }

    /** 100 km out, the other station is only 1.2 times as far: far from both, even on the outer side. */
    @Test
    fun farFromBothIsNowhere() {
        assertEquals(Verdict.NOWHERE, verdict(moved(union, north = 100_000.0)))
        assertEquals(Verdict.NOWHERE, verdict(moved(oakville, north = -100_000.0)))
    }

    // A usable reading

    /** The whole circle must give the answer; a circle that names a station at its best and none at its worst is skipped. */
    @Test
    fun aWideCircleThatReachesTheMiddleIsSkipped() {
        val tenOut = fromUnion(10_000.0)
        assertEquals(Verdict.TURNS, verdict(tenOut, radius = 100.0))
        assertEquals(Verdict.SKIPPED, verdict(tenOut, radius = 3_500.0), "13.5 km and 18.7 km: 1.4 times as far")

        assertEquals(Verdict.TURNS, verdict(union, radius = 1_000.0))
        assertEquals(Verdict.TURNS, verdict(union, radius = 12_000.0), "12 km and 20.2 km: still 1.7 times as far")
        assertEquals(Verdict.SKIPPED, verdict(union, radius = 14_000.0))
        assertEquals(Verdict.SKIPPED, verdict(oakville, radius = 14_000.0), "nor does it stay: the reading says nothing")
    }

    /** A circle in between or far from both wherever the phone is in it is nowhere; one that also reaches a named station is skipped. */
    @Test
    fun aCircleThatNamesNoStationAnywhereIsNowhere() {
        assertEquals(Verdict.NOWHERE, verdict(middle, radius = 3_000.0), "13.1 km and 19.1 km at best: 1.46 times as far")
        assertEquals(Verdict.SKIPPED, verdict(middle, radius = 5_000.0), "11.1 km and 21.1 km at best: 1.9 times as far")

        val fourteenOut = fromUnion(14_000.0)
        assertEquals(Verdict.NOWHERE, verdict(fourteenOut, radius = 1_000.0), "13 km and 19.2 km at best: 1.48 times as far")
        assertEquals(Verdict.SKIPPED, verdict(fourteenOut, radius = 2_000.0), "12 km and 20.2 km at best: 1.7 times as far")

        val south = moved(union, north = -16_000.0)
        assertEquals(Verdict.NOWHERE, verdict(south, radius = 500.0))
        assertEquals(Verdict.SKIPPED, verdict(south, radius = 2_000.0))

        val north = moved(union, north = 100_000.0)
        assertEquals(Verdict.NOWHERE, verdict(north, radius = 5_000.0))
        assertEquals(Verdict.SKIPPED, verdict(north, radius = 30_000.0))
    }

    /** An old reading may have moved at a train's speed since: its circle grows by 42 m for each second of its age. */
    @Test
    fun anOldReadingIsWidenedBy42MetresASecond() {
        val tenOut = fromUnion(10_000.0)
        assertEquals(Verdict.TURNS, verdict(tenOut, age = 10.0))
        assertEquals(Verdict.SKIPPED, verdict(tenOut, age = 80.0), "80 s is 3.4 km more")
        assertEquals(Verdict.TURNS, verdict(union, age = 5.0))
        assertEquals(Verdict.SKIPPED, verdict(union, age = 400.0), "400 s is 16.8 km more")
        assertEquals(Verdict.NOWHERE, verdict(middle, age = 60.0), "60 s is 2.5 km more")
        assertEquals(Verdict.SKIPPED, verdict(middle, age = 300.0), "300 s is 12.6 km more")

        val spots = listOf(union, oakville, tenOut, fromOakville(10_000.0), middle)
        for (age in listOf(0.0, 10.0, 59.0, 70.0, 80.0, 300.0)) {
            for (spot in spots) {
                assertEquals(
                    verdict(spot, radius = 20 + age * DirectionRule.SPEED, age = 0.0), verdict(spot, radius = 20.0, age = age),
                    "$age s at $spot",
                )
            }
        }
    }

    /** A radius or an age below zero widens nothing, and narrows nothing either. */
    @Test
    fun aNegativeRadiusOrAgeCountsAsNone() {
        assertEquals(Verdict.NOWHERE, verdict(middle, radius = -10_000.0))
        assertEquals(Verdict.NOWHERE, verdict(middle, radius = 0.0, age = -300.0))
        assertEquals(Verdict.TURNS, verdict(union, radius = -1.0, age = -1.0))
        assertEquals(Verdict.SKIPPED, verdict(middle, radius = 5_000.0, age = -300.0))
    }

    // Maybe on the train

    /** Within 300 m of the track and more than 1 km before the station it names: maybe on the train. */
    @Test
    fun onTheTrackWellBeforeTheStationMayBeOnTheTrain() {
        assertEquals(Verdict.MAYBE_ON_TRAIN, verdict(fromUnion(5_000.0), track = track))
        assertEquals(Verdict.MAYBE_ON_TRAIN, verdict(fromUnion(1_500.0), track = track))
        assertEquals(Verdict.MAYBE_ON_TRAIN, verdict(beforeUnion(5_000.0, off = 200.0), track = track))
        assertEquals(Verdict.TURNS, verdict(fromUnion(5_000.0), track = null))
    }

    /** At the station, or within its last kilometre, the route turns. */
    @Test
    fun atTheStationOnTheTrackTurns() {
        assertEquals(Verdict.TURNS, verdict(union, track = track))
        assertEquals(Verdict.TURNS, verdict(fromUnion(500.0), track = track))
        val past = moved(union, north = 2_000 * heading.first, east = 2_000 * heading.second)
        assertEquals(2_000.0, TrackShape.distance(past, union), 20.0)
        assertEquals(Verdict.TURNS, verdict(past, track = track))
    }

    /** More than 300 m off the track is not on the train, however far before the station. */
    @Test
    fun farOffTheTrackIsNotOnTheTrain() {
        val near = beforeUnion(5_000.0, off = 400.0)
        assertEquals(400.0, rails.project(near).off, 20.0)
        assertEquals(Verdict.TURNS, verdict(near, track = track))

        val far = beforeUnion(5_000.0, off = 1_000.0)
        assertEquals(1_000.0, rails.project(far).off, 20.0)
        assertEquals(5_000.0, rails.length - rails.project(far).along, 50.0)
        assertEquals(Verdict.TURNS, verdict(far, track = track))
    }

    /** "Before the station" is measured along the track whichever way it was drawn, and for either station. */
    @Test
    fun theTrainCheckReadsTheTrackEitherWay() {
        val back = TrackShape(listOf(union, oakville))
        val drawnBack = DirectionRule.Track(back, mapOf("UN" to 0.0, "OA" to back.length))
        assertEquals(Verdict.MAYBE_ON_TRAIN, verdict(fromUnion(5_000.0), track = drawnBack))
        assertEquals(Verdict.TURNS, verdict(fromUnion(500.0), track = drawnBack))
        assertEquals(Verdict.TURNS, verdict(union, track = drawnBack))

        for (drawn in listOf(track, drawnBack)) {
            assertEquals(Verdict.MAYBE_ON_TRAIN, verdict(fromOakville(5_000.0), ends = turnedEnds, track = drawn))
            assertEquals(Verdict.TURNS, verdict(fromOakville(500.0), ends = turnedEnds, track = drawn))
            assertEquals(Verdict.TURNS, verdict(oakville, ends = turnedEnds, track = drawn))
        }
    }

    /** The train check only stands between a reading and a turn. */
    @Test
    fun theTrainCheckLeavesTheOtherAnswersAlone() {
        assertEquals(Verdict.STAYS, verdict(fromOakville(5_000.0), track = track))
        assertEquals(Verdict.NOWHERE, verdict(middle, track = track))
        assertEquals(Verdict.SKIPPED, verdict(fromUnion(5_000.0), radius = 9_000.0, track = track))
    }

    /** A track that does not place both stations is left out. */
    @Test
    fun aTrackThatDoesNotPlaceBothStationsIsLeftOut() {
        val half = DirectionRule.Track(rails, mapOf("UN" to rails.length))
        assertEquals(Verdict.TURNS, verdict(fromUnion(5_000.0), track = half))
        val other = DirectionRule.Track(rails, mapOf("CL" to 0.0, "UN" to rails.length))
        assertEquals(Verdict.TURNS, verdict(fromUnion(5_000.0), track = other))
    }

    // Turn or ask

    @Test
    fun aSkippedReadingHasNoOutcome() {
        assertNull(DirectionRule.outcome(Verdict.SKIPPED, mayTurn = true))
        assertNull(DirectionRule.outcome(Verdict.SKIPPED, mayTurn = false))
    }

    @Test
    fun nowhereEndsTheLookWithNothing() {
        val nothing = DirectionRule.Outcome.Nothing(DirectionRule.Reason.IN_BETWEEN)
        assertEquals(nothing, DirectionRule.outcome(Verdict.NOWHERE, mayTurn = true))
        assertEquals(nothing, DirectionRule.outcome(Verdict.NOWHERE, mayTurn = false))
    }

    @Test
    fun fromAlreadyCloserEndsTheLookWithNothing() {
        val nothing = DirectionRule.Outcome.Nothing(DirectionRule.Reason.ALREADY_CLOSER)
        assertEquals(nothing, DirectionRule.outcome(Verdict.STAYS, mayTurn = true))
        assertEquals(nothing, DirectionRule.outcome(Verdict.STAYS, mayTurn = false))
    }

    @Test
    fun atTheToStationTurnsInTimeAndAsksLater() {
        assertEquals(DirectionRule.Outcome.Turn, DirectionRule.outcome(Verdict.TURNS, mayTurn = true))
        assertEquals(DirectionRule.Outcome.Ask, DirectionRule.outcome(Verdict.TURNS, mayTurn = false))
    }

    @Test
    fun maybeOnTheTrainAlwaysAsks() {
        assertEquals(DirectionRule.Outcome.Ask, DirectionRule.outcome(Verdict.MAYBE_ON_TRAIN, mayTurn = true))
        assertEquals(DirectionRule.Outcome.Ask, DirectionRule.outcome(Verdict.MAYBE_ON_TRAIN, mayTurn = false))
    }

    @Test
    fun theRulesNumbers() {
        assertEquals(1.5, DirectionRule.RATIO)
        assertEquals(15_000.0, DirectionRule.REACH)
        assertEquals(42.0, DirectionRule.SPEED)
        assertEquals(300.0, DirectionRule.TRACK_REACH)
        assertEquals(1_000.0, DirectionRule.TRACK_LEAD)
        assertEquals(1.0, DirectionRule.QUICK_SECONDS)
        assertEquals(10.0, DirectionRule.LIMIT_SECONDS)
        assertEquals(600.0, DirectionRule.HAND_HOLD_SECONDS)
        assertEquals(3_600.0, DirectionRule.UNDO_HOLD_SECONDS)
        assertEquals(3_600.0, DirectionRule.PROOF_LASTS_SECONDS)
    }

    // The track from the timetable

    private val monday = ServiceDay(2026, 11, 9)

    /** One train from Oakville to Union on Mon Nov 9, on a track that bends once between them. */
    private fun timetable(shapes: Boolean = true): GtfsTimetable {
        val files = mutableMapOf(
            "routes.txt" to "route_id,route_short_name,route_long_name,route_type\nR1,LW,Lakeshore West,2",
            "stops.txt" to """
                stop_id,stop_name,stop_lat,stop_lon,location_type,parent_station
                OA,Oakville GO,43.455594,-79.682242,1,
                UN,Union Station GO,43.645195,-79.3806,1,
            """.trimIndent(),
            "trips.txt" to "route_id,service_id,trip_id,shape_id\nR1,DAY,train,RAIL",
            "stop_times.txt" to """
                trip_id,arrival_time,departure_time,stop_id,stop_sequence
                train,07:32:00,07:32:00,OA,1
                train,08:05:00,08:05:00,UN,2
            """.trimIndent(),
            "calendar_dates.txt" to "service_id,date,exception_type\nDAY,20261109,1",
        )
        if (shapes) {
            files["shapes.txt"] = """
                shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence
                RAIL,43.455594,-79.682242,1
                RAIL,43.55,-79.5,2
                RAIL,43.645195,-79.3806,3
            """.trimIndent()
        }
        return GtfsTimetable(GtfsFeed.import(Instant.fromEpochSeconds(0)) { files[it]?.encodeToByteArray() })
    }

    /** The track is the first direct train's, whichever way it runs, with each station's distance along it. */
    @Test
    fun theTrackIsTheFirstDirectTrainsEitherWay() {
        val timetable = timetable()
        val track = assertNotNull(timetable.directionTrack("OA", "UN", monday))
        assertEquals(3, track.shape.points.size)
        assertEquals(32_362.0, track.shape.length, 50.0)
        assertEquals(0.0, assertNotNull(track.along["OA"]), 1.0)
        assertEquals(track.shape.length, assertNotNull(track.along["UN"]), 1.0)
        assertEquals(2, track.along.size)

        assertEquals(track, timetable.directionTrack("UN", "OA", monday))

        val beforeUnion = track.shape.pointAt(track.shape.length - 5_000)
        assertEquals(Verdict.MAYBE_ON_TRAIN, verdict(beforeUnion, track = track))
        assertEquals(Verdict.TURNS, verdict(track.shape.pointAt(track.shape.length - 500), track = track))
        assertEquals(Verdict.MAYBE_ON_TRAIN, verdict(track.shape.pointAt(5_000.0), ends = turnedEnds, track = track))
        assertEquals(Verdict.TURNS, verdict(track.shape.pointAt(500.0), ends = turnedEnds, track = track))
    }

    /** A day with no direct train takes the next day that has one, as far as `days` reaches. */
    @Test
    fun theTrackComesFromTheNextDayThatHasATrain() {
        val timetable = timetable()
        val thursday = ServiceDay(2026, 11, 5)
        assertNotNull(timetable.directionTrack("OA", "UN", thursday))
        assertEquals(timetable.directionTrack("OA", "UN", monday), timetable.directionTrack("OA", "UN", thursday))
        assertNotNull(timetable.directionTrack("OA", "UN", thursday, days = 5))
        assertNull(timetable.directionTrack("OA", "UN", thursday, days = 4))
        assertNull(timetable.directionTrack("OA", "UN", monday.adding(1)), "the train ran yesterday")
    }

    /** No train between the two, or a train with no shape: no track, and the rule leaves the train check out. */
    @Test
    fun noTrackWithoutADirectTrainOrAShape() {
        assertNull(timetable().directionTrack("OA", "XX", monday))
        assertNull(timetable().directionTrack("OA", "OA", monday))
        assertNull(timetable(shapes = false).directionTrack("OA", "UN", monday))
    }
}
