package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.onboard.WrongTrainRule.Verdict
import ca.traintimes.shared.support.WrongRig
import ca.traintimes.shared.support.WrongWorld
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** TT-251 (D127): the wrong train rule on [WrongWorld]'s straight tracks, with a clock in seconds after L (5:30 PM). The iPhone's `WrongTrainRuleTests`. */
class WrongTrainRuleTest {
    private val world = WrongWorld

    private fun finding(result: Pair<Verdict, Int>?): Pair<WrongTrainRule.Finding, Int> {
        val wrong = result?.first as? Verdict.Wrong ?: fail("no warning")
        return wrong.finding to result.second
    }

    /** T comes 6 km late from the west, at 25 m/s. */
    private fun lateT(rig: WrongRig): (Double) -> GeoPoint? = { rig.point("T", -6_000 - 25 * max(0.0, -it)) }

    /** The phone at O until [start], then on trip [id], and that train's positions with it. */
    private fun leaving(rig: WrongRig, id: String, start: Double): (Double) -> GeoPoint = { rig.point(id, world.moving(it, start)) }

    // Warns

    @Test
    fun theWrongWayFromAnOpenAirStation() {
        // An alert on the eastbound T; the phone leaves with the westbound before T comes.
        val rig = WrongRig(candidates = listOf(world.westbound(after = -300.0), world.express(after = 900.0)))
        rig.stops("WEST", listOf("W1", "W2"))
        val phone = leaving(rig, "WEST", -300.0)
        val (found, second) = finding(rig.run(-600, 0, phone, mapOf("WEST" to phone, "T" to lateT(rig))))
        assertEquals("WEST", found.trip?.tripId)
        assertEquals(WrongTrainReason.WRONG_WAY, found.reason)
        assertEquals(WrongTrainEvidence.FEED, found.evidence)
        assertEquals("W1", found.nextStopId)
        assertEquals(world.departure.plusSeconds(300.0), found.nextStopTime)
        assertTrue(second <= -120, "within about 3 min of leaving")
        assertTrue(found.seconds > 60)
    }

    @Test
    fun anExpressThatSkipsTheStopFromUnionOnARide() {
        // Under Union's roof until the train is 300 m out; T stands at its platform.
        val rig = WrongRig(origin = "UN", tie = WrongTrainRule.Tie.RIDE_AT_ORIGIN, candidates = listOf(world.express(after = -120.0)))
        rig.stops("EXPRESS", listOf("E3"))
        rig.stops("T", listOf("UN", "E1", "D"))
        val phone = leaving(rig, "EXPRESS", -120.0)
        val (found, _) = finding(
            rig.run(
                -600, 180, phone, mapOf("EXPRESS" to phone, "T" to { _: Double -> rig.point("T", 0.0) }),
                accuracy = { if (world.moving(it, -120.0) < 300) 200.0 else 8.0 },
            ),
        )
        assertEquals(WrongTrainReason.SKIPS_STOP, found.reason)
        assertEquals("E3", found.nextStopId)
    }

    @Test
    fun anotherLineFromUnionOnceTheTracksPart() {
        // T and the other line leave Union 30 s apart on the same track, which parts 800 m out.
        val rig = WrongRig(origin = "UN", tie = WrongTrainRule.Tie.RIDE_AT_ORIGIN, candidates = listOf(world.otherLine(after = 30.0)))
        rig.stops("OTHER", listOf("N1"))
        val phone = leaving(rig, "OTHER", 30.0)
        val (found, second) = finding(
            rig.run(
                -300, 420, phone, mapOf("OTHER" to phone, "T" to { s: Double -> rig.point("T", world.moving(s, 0.0)) }),
                accuracy = { if (world.moving(it, 30.0) < 300) 200.0 else 8.0 },
            ),
        )
        assertEquals(WrongTrainReason.OTHER_LINE, found.reason)
        assertEquals("N1", found.nextStopId)
        assertTrue(world.moving(second.toDouble(), 30.0) > 800 + 250, "not before the tracks part")
    }

    @Test
    fun theMissedTrain() {
        // T leaves at L; the phone stays on the platform and leaves 10 min later on the westbound.
        val rig = WrongRig(candidates = listOf(world.westbound(after = 600.0)))
        rig.stops("WEST", listOf("W1", "W2"))
        val phone = leaving(rig, "WEST", 600.0)
        val (found, second) = finding(
            rig.run(-120, 900, phone, mapOf("WEST" to phone, "T" to { s: Double -> rig.point("T", world.moving(s, 0.0)) })),
        )
        assertEquals(WrongTrainReason.WRONG_WAY, found.reason)
        assertTrue(second > 600)
    }

    @Test
    fun aRideStartedAfterTLeftWithNoFixAtTheStation() {
        val rig = WrongRig(tie = WrongTrainRule.Tie.RIDE_AFTER_LEFT, candidates = listOf(world.westbound(after = 600.0)))
        rig.stops("WEST", listOf("W1", "W2"))
        val train = leaving(rig, "WEST", 600.0)
        val (found, _) = finding(
            rig.run(
                600, 900, { if (it >= 660) train(it) else null },
                mapOf("WEST" to train, "T" to { s: Double -> rig.point("T", world.moving(s, 0.0)) }),
            ),
        )
        assertEquals(WrongTrainReason.WRONG_WAY, found.reason)
    }

    @Test
    fun theWrongWayByTheTrackWithNoFeed() {
        val rig = WrongRig(tie = WrongTrainRule.Tie.RIDE_AT_ORIGIN, candidates = emptyList())
        val (found, _) = finding(rig.run(-300, 200, { rig.point("T", -world.moving(it, 0.0)) }))
        assertEquals(WrongTrainEvidence.TRACK, found.evidence)
        assertEquals(WrongTrainReason.WRONG_WAY, found.reason)
        assertNull(found.trip)
        assertEquals("W1", found.nextStopId, "the nearest station of T's line behind O")
        assertNull(found.nextStopTime)
    }

    // Never warns

    private fun neverWarns(
        rig: WrongRig,
        from: Int,
        to: Int,
        phone: (Double) -> GeoPoint?,
        trains: Map<String, (Double) -> GeoPoint?> = emptyMap(),
        timed: Boolean = true,
        accuracy: (Double) -> Double = { 8.0 },
        stationary: (Double) -> Boolean = { false },
    ) {
        val result = rig.run(from, to, phone, trains, timed = timed, accuracy = accuracy, stationary = stationary)
        assertNull(result, "warned at ${result?.second ?: 0} s")
    }

    @Test
    fun aTrainRunningIntoTheStation() {
        val rig = WrongRig(candidates = listOf(world.westbound(after = 0.0)))
        rig.stops("WEST", listOf("W1", "W2"))
        // The phone comes in on the westbound from 2 km east and stays at O; the train goes on.
        val phone: (Double) -> GeoPoint = { rig.point("WEST", min(0.0, -2_000 + 25 * (it + 80))) }
        neverWarns(
            rig, -120, 400, phone,
            mapOf("WEST" to { s: Double -> if (s < 0) phone(s) else rig.point("WEST", world.moving(s, 0.0)) }, "T" to lateT(rig)),
        )
    }

    @Test
    fun aCarBesideTheLine() {
        val rig = WrongRig(candidates = listOf(world.westbound(after = -300.0)))
        rig.stops("WEST", listOf("W1", "W2"))
        val train = leaving(rig, "WEST", -300.0)
        neverWarns(
            rig, -600, 0, { rig.point("WEST", world.moving(it, -300.0), north = 250.0) },
            mapOf("WEST" to train, "T" to lateT(rig)),
        )
    }

    @Test
    fun twoTrainsLeavingTogetherOnTheSameTrackWhileTIsQuiet() {
        val rig = WrongRig(candidates = listOf(world.express(after = -90.0)))
        rig.stops("EXPRESS", listOf("E3"))
        val phone = leaving(rig, "EXPRESS", -90.0)
        neverWarns(rig, -400, 400, phone, mapOf("EXPRESS" to phone))
    }

    @Test
    fun tCancelledOrSkippingTheStopIsQuiet() {
        for ((cancelled, skipped) in listOf(true to emptySet(), false to setOf("D"), false to setOf("O"))) {
            val rig = WrongRig(candidates = listOf(world.westbound(after = -300.0)))
            rig.stops("WEST", listOf("W1", "W2"))
            rig.stops("T", listOf("O", "E1", "D"), cancelled = cancelled, skipped = skipped)
            val phone = leaving(rig, "WEST", -300.0)
            neverWarns(rig, -600, 0, phone, mapOf("WEST" to phone, "T" to lateT(rig)))
            assertEquals(Verdict.Quiet, rig.verdict(0.0))
        }
    }

    @Test
    fun aJumpyFixUnderUnionsRoof() {
        val rig = WrongRig(origin = "UN", tie = WrongTrainRule.Tie.RIDE_AT_ORIGIN, candidates = listOf(world.express(after = -120.0)))
        rig.stops("EXPRESS", listOf("E3"))
        rig.stops("T", listOf("UN", "E1", "D"))
        val jumps = mapOf(-100.0 to 500.0, -99.0 to 520.0)
        neverWarns(
            rig, -600, 300, { rig.point("EXPRESS", jumps[it] ?: 0.0) },
            mapOf("EXPRESS" to { s: Double -> rig.point("EXPRESS", world.moving(s, -120.0)) }, "T" to { _: Double -> rig.point("T", 0.0) }),
            accuracy = { if (jumps[it] == null) 200.0 else 8.0 },
        )
    }

    @Test
    fun anEarlierTrainThatAlsoStopsAtTheStop() {
        val rig = WrongRig(candidates = listOf(world.candidate("LOCAL", -600.0, world.east, listOf("E1", "D", "E3"))))
        rig.stops("LOCAL", listOf("E1", "D", "E3"))
        val phone = leaving(rig, "LOCAL", -600.0)
        neverWarns(rig, -900, -200, phone, mapOf("LOCAL" to phone, "T" to lateT(rig)))
        assertEquals(Verdict.Quiet, rig.verdict(-200.0))
    }

    @Test
    fun onBoardTappedAwayFromTheStationThenMovingAlongTheLine() {
        val rig = WrongRig(tie = WrongTrainRule.Tie.RIDE_AT_ORIGIN, candidates = listOf(world.express(after = -300.0)))
        rig.stops("EXPRESS", listOf("E3"))
        rig.stops("T", listOf("O", "E1", "D"))
        // The phone is never at O: its first fix is 2 km out, on the train.
        val train: (Double) -> GeoPoint = { rig.point("EXPRESS", 2_000 + world.moving(it, -300.0)) }
        neverWarns(rig, -200, 100, train, mapOf("EXPRESS" to train, "T" to { _: Double -> rig.point("T", 0.0) }))
    }

    @Test
    fun twoCandidatesMatchingWait() {
        val rig = WrongRig(candidates = listOf(world.westbound("WEST", -300.0), world.westbound("WEST2", -280.0)))
        rig.stops("WEST", listOf("W1", "W2"))
        rig.stops("WEST2", listOf("W1", "W2"))
        val phone = leaving(rig, "WEST", -300.0)
        neverWarns(rig, -600, 0, phone, mapOf("WEST" to phone, "WEST2" to phone, "T" to lateT(rig)))
        assertIs<Verdict.Following>(rig.verdict(0.0), "waits, following")
    }

    @Test
    fun noFreshUpdateForTheTrainNeverWarns() {
        val rig = WrongRig(candidates = listOf(world.westbound(after = -300.0)))
        rig.stops("WEST", listOf("W1", "W2"), fresh = false)
        val phone = leaving(rig, "WEST", -300.0)
        neverWarns(rig, -600, 0, phone, mapOf("WEST" to phone, "T" to lateT(rig)))
        assertIs<Verdict.Following>(rig.verdict(0.0), "following")
    }

    @Test
    fun untimedPositionsNeverMatch() {
        val rig = WrongRig(candidates = listOf(world.westbound(after = -300.0)))
        rig.stops("WEST", listOf("W1", "W2"))
        val phone = leaving(rig, "WEST", -300.0)
        neverWarns(rig, -600, 0, phone, mapOf("WEST" to phone, "T" to lateT(rig)), timed = false)
    }

    @Test
    fun aPhoneStandingStill() {
        val rig = WrongRig(candidates = listOf(world.westbound(after = -300.0)))
        rig.stops("WEST", listOf("W1", "W2"))
        neverWarns(
            rig, -600, 0, { rig.point("WEST", 0.0) },
            mapOf("WEST" to leaving(rig, "WEST", -300.0), "T" to lateT(rig)), stationary = { true },
        )
        assertEquals(Verdict.Quiet, rig.verdict(0.0))
    }

    @Test
    fun theTrackProofDoesNotApplyWhereTsTrackStartsAtTheStation() {
        val rig = WrongRig(tie = WrongTrainRule.Tie.RIDE_AT_ORIGIN, shape = world.fromOrigin, candidates = emptyList())
        neverWarns(rig, -300, 300, { world.at(-world.moving(it, 0.0)) })
    }

    @Test
    fun theTrackProofIsForRidesOnly() {
        val rig = WrongRig(tie = WrongTrainRule.Tie.ALERT, candidates = emptyList())
        neverWarns(rig, -300, 300, { rig.point("T", -world.moving(it, 0.0)) })
    }

    // With your train, following

    @Test
    fun withTheTrainWhenThePhoneMovesWithT() {
        val rig = WrongRig(candidates = listOf(world.westbound(after = -300.0), world.express(after = 900.0)))
        val phone: (Double) -> GeoPoint = { rig.point("T", world.moving(it, 0.0)) }
        assertNotNull(rig.run(-300, 300, phone, mapOf("T" to phone), stopAt = { it == Verdict.WithTrain }))
    }

    @Test
    fun aTwinKeepsWithTheTrainBackUntilTheTracksPart() {
        // On T, with the other line leaving 30 s later on the same track: not with T until the phone left its track.
        val rig = WrongRig(origin = "UN", tie = WrongTrainRule.Tie.RIDE_AT_ORIGIN, candidates = listOf(world.otherLine(after = 30.0)))
        rig.stops("OTHER", listOf("N1"))
        val phone: (Double) -> GeoPoint = { rig.point("T", world.moving(it, 0.0)) }
        val result = rig.run(
            -300, 400, phone,
            mapOf("T" to phone, "OTHER" to { s: Double -> rig.point("OTHER", world.moving(s, 30.0)) }),
            accuracy = { if (world.moving(it, 0.0) < 300) 200.0 else 8.0 },
            stopAt = { it is Verdict.Wrong || it == Verdict.WithTrain },
        )
        assertEquals(Verdict.WithTrain, result?.first)
        assertTrue(world.moving((result?.second ?: 0).toDouble(), 0.0) > 800 + 250)
    }

    /**
     * The express on T's track is timetabled 5 min before T, and T is missing from GO's positions. On time, T's absence
     * proves the phone is not on it; running late and leaving 90 s before T's time, the two leave together and it proves
     * nothing, as in [twoTrainsLeavingTogetherOnTheSameTrackWhileTIsQuiet]: the candidate is weighed at its fresh expected
     * departure.
     */
    @Test
    fun aLateTrainLeavingWithTDoesNotProveTMissing() {
        fun run(late: Boolean): Verdict? {
            val rig = WrongRig(candidates = listOf(world.express(after = -300.0)))
            if (late) {
                rig.rule.setStops(
                    LiveStopsAhead(
                        listOf(
                            LiveStopsAhead.Stop("O", world.departure.plusSeconds(-90.0)),
                            LiveStopsAhead.Stop("E3", world.departure.plusSeconds(600.0)),
                        ),
                        isFresh = true,
                    ),
                    "EXPRESS",
                )
            }
            rig.stops("EXPRESS", listOf("E3"))
            val phone = leaving(rig, "EXPRESS", if (late) -90.0 else -300.0)
            return rig.run(-600, 400, phone, mapOf("EXPRESS" to phone))?.first
        }
        assertIs<Verdict.Wrong>(run(late = false), "on time, T missing proves it")
        assertNull(run(late = true))
    }

    @Test
    fun followingBeforeTheProofIsComplete() {
        fun rig(): WrongRig = WrongRig(candidates = listOf(world.westbound(after = -300.0))).also { it.stops("WEST", listOf("W1", "W2")) }
        val rig = rig()
        val copy = rig()
        val phone = leaving(rig, "WEST", -300.0)
        val following = rig.run(-600, 0, phone, mapOf("WEST" to phone, "T" to lateT(rig)), stopAt = { it is Verdict.Following })
        val warned = copy.run(-600, 0, phone, mapOf("WEST" to phone, "T" to lateT(copy)))
        val first = assertNotNull(following)
        assertTrue(first.second < assertNotNull(warned).second)
        val since = assertIs<Verdict.Following>(first.first).since
        assertTrue(since > world.departure.plusSeconds(-300.0), "since the first moving fix")
    }
}
