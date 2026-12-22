package ca.traintimes.shared.onboard

import ca.traintimes.shared.onboard.AutoRideCheck.Reason
import ca.traintimes.shared.onboard.AutoRideRule.Verdict
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.support.AutoRideFixtures
import ca.traintimes.shared.support.OnBoardFixtures
import ca.traintimes.shared.support.PhoneFix
import ca.traintimes.shared.support.RuleRig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/**
 * The automatic start rule (TT-242, D120) on the synthetic track, in seconds after L: the phone at the station from 5 min
 * before, leaving with the train at 10 s; GO's positions every 30 s, 40 s late; leftAt 60 s. The iPhone's
 * `AutoRideRuleTests`, case for case.
 */
class AutoRideRuleTest {
    private val atStation: (Double) -> PhoneFix? = { PhoneFix(0.0) }

    /** The phone's fixes once the train is 400 m out, with no fix near the station before them. */
    private val outOnly: (Double) -> PhoneFix? = { s ->
        val along = AutoRideFixtures.boarding(s)
        if (along >= 400) PhoneFix(along) else null
    }

    // The start

    @Test
    fun startsWhenThePhoneLeavesWithTheTrain() {
        val result = RuleRig().run(-300, 400)
        assertEquals(Verdict.Starts, result?.first)
        // Tp at 45 s, Y2 by 90 s, the positions reported at 60 and 90 s read by 130 s.
        assertEquals(130, result?.second)
    }

    @Test
    fun noVerdictWhileLeftAtIsUnknown() {
        assertNull(RuleRig().run(-300, 600, left = null))
    }

    @Test
    fun aNoOrARideKeepsItWaiting() {
        val rig = RuleRig()
        rig.answered = true
        assertNull(rig.run(-300, 600))
    }

    // Y1

    @Test
    fun neverAtTheStationIsUnsure() {
        val result = RuleRig().run(-300, 400, phone = { if (it >= 60) PhoneFix(AutoRideFixtures.boarding(it)) else null })
        assertEquals(Verdict.Unsure(Reason.NO_STATION), result?.first)
        assertEquals(240, result?.second)
    }

    @Test
    fun aStationFixMoreThan15MinutesBeforeDoesNotCount() {
        val rig = RuleRig()
        rig.phone(-20 * 60.0, 0.0)
        assertEquals(Verdict.Unsure(Reason.NO_STATION), rig.run(-300, 400, phone = outOnly)?.first)
    }

    @Test
    fun aStationaryFixHoldsWhileItIsTheLatest() {
        val rig = RuleRig()
        // Still on the platform from 20 min before: held until 10 min before, inside the 15 min.
        rig.phone(-20 * 60.0, 0.0, stationary = true)
        assertEquals(Verdict.Starts, rig.run(-300, 400, phone = outOnly)?.first)
    }

    @Test
    fun aStationaryFixHeldTooLongDoesNotCount() {
        val rig = RuleRig()
        rig.phone(-30 * 60.0, 0.0, stationary = true)
        assertEquals(Verdict.Unsure(Reason.NO_STATION), rig.run(-300, 400, phone = outOnly)?.first)
    }

    @Test
    fun unionTakesTheCoveredForm() {
        val rig = RuleRig(origin = "UN")
        // No good fix under the shed; the first after L − 60 s is 300 m out and the next farther on.
        val result = rig.run(-300, 400, phone = { s ->
            val along = AutoRideFixtures.boarding(s)
            if (along >= 300) PhoneFix(along) else null
        })
        assertEquals(Verdict.Starts, result?.first)
    }

    @Test
    fun unionDoesNotTakeAPlatformFix() {
        assertEquals(Verdict.Unsure(Reason.NO_STATION), RuleRig(origin = "UN").run(-300, 400)?.first)
    }

    @Test
    fun theCoveredFormNeedsTheNextFixFartherOn() {
        val rig = RuleRig(origin = "UN")
        rig.phone(50.0, 400.0)
        rig.phone(51.0, 380.0)
        val result = rig.run(52, 400, phone = { if (it >= 60) PhoneFix(AutoRideFixtures.boarding(it)) else null })
        assertEquals(Verdict.Unsure(Reason.NO_STATION), result?.first)
    }

    @Test
    fun aWatchArmedAfterLTakesTheCoveredFormAnywhere() {
        val rig = RuleRig(origin = "EX", armedLate = true)
        val result = rig.run(0, 400, phone = { s ->
            val along = AutoRideFixtures.boarding(s)
            if (along >= 300) PhoneFix(along) else null
        })
        assertEquals(Verdict.Starts, result?.first)
    }

    // Y2

    @Test
    fun aTenSecondGapWithNoStationaryUpdatesStartsTheLeavingAgain() {
        // No fix from 60 to 72 s.
        val gap: (Double) -> PhoneFix? = { s -> if (s >= 60 && s < 72) null else PhoneFix(AutoRideFixtures.boarding(s)) }
        assertEquals(130, RuleRig(reportsStationary = true).run(-300, 400, phone = gap)?.second)
        val late = RuleRig(reportsStationary = false).run(-300, 400, phone = gap)
        assertEquals(Verdict.Starts, late?.first)
        // The 45 s from 72 s: 117 s, and the positions are already in.
        assertEquals(130, late?.second)
        // At 116 s the leaving has not held for 45 s since the gap.
        val check = RuleRig(reportsStationary = false)
        check.run(-300, 116, phone = gap, stopAt = { false })
        check.train(120.0, AutoRideFixtures.boarding(120.0), lag = -4.0)
        assertEquals(Verdict.Waiting, check.verdict(116.0))
    }

    @Test
    fun aTwentySecondGapStartsTheLeavingAgainOnBoth() {
        val gap: (Double) -> PhoneFix? = { s -> if (s >= 80 && s < 101) null else PhoneFix(AutoRideFixtures.boarding(s)) }
        val result = RuleRig(reportsStationary = true).run(-300, 400, phone = gap)
        assertEquals(Verdict.Starts, result?.first)
        // The 45 s again from 101 s; the position reported at 90 s falls in the gap, so the one at 120 s (read at 160 s)
        // makes the pair.
        assertEquals(160, result?.second)
    }

    @Test
    fun aStandstillStartsTheLeavingAgain() {
        // The train stands 25 s at 380 m, then goes on: under 2 m/s over 8 s for more than 10 s.
        val stops: (Double) -> Double = { s ->
            val reach = 49.0
            when {
                s < reach -> AutoRideFixtures.boarding(s)
                s < reach + 25 -> AutoRideFixtures.boarding(reach)
                else -> AutoRideFixtures.boarding(s - 25)
            }
        }
        val result = RuleRig().run(-300, 500, phone = { PhoneFix(stops(it)) }, train = { stops(it) })
        assertEquals(Verdict.Starts, result?.first)
        // The 45 s again once it moves at 74 s.
        assertTrue((result?.second ?: 0) >= 119)
    }

    @Test
    fun fixesOffTheTrackAreWeak() {
        val result = RuleRig().run(-300, 400, phone = { s ->
            val along = AutoRideFixtures.boarding(s)
            PhoneFix(along, if (along > 100) 200.0 else 0.0)
        })
        assertEquals(Verdict.Unsure(Reason.WEAK_FIXES), result?.first)
    }

    @Test
    fun inaccurateFixesAreNotGood() {
        val rig = RuleRig()
        for (second in -300..400) {
            val s = second.toDouble()
            rig.phone(s, AutoRideFixtures.boarding(s), accuracy = if (s < 0) 8.0 else 150.0)
            if (second % 30 == 0) rig.train(s - 40, AutoRideFixtures.boarding(s - 40))
        }
        rig.leftAt = rig.time(60.0)
        assertEquals(Verdict.Unsure(Reason.WEAK_FIXES), rig.verdict(400.0), "GO's feed was fine: the phone's fixes were not good")
    }

    // Y3

    @Test
    fun aPhoneAndATrainStandingAtThePlatformDoNotStart() {
        // Both at the platform with positions; the phone leaves, the train's positions after Tp never come.
        val result = RuleRig().run(-300, 400, train = { s -> if (s < 45) 0.0 else null })
        assertEquals(Verdict.Unsure(Reason.NO_FEED), result?.first)
    }

    @Test
    fun positionsWithoutTheVehiclesTimeDoNotCount() {
        val rig = RuleRig()
        for (second in -300..400) {
            val s = second.toDouble()
            rig.leftAt = if (s >= 60) rig.time(60.0) else null
            rig.phone(s, AutoRideFixtures.boarding(s))
            if (second % 30 == 10) rig.train(s - 40, AutoRideFixtures.boarding(s - 40), vehicleTime = false)
        }
        assertEquals(Verdict.Unsure(Reason.NO_FEED), rig.verdict(400.0))
    }

    @Test
    fun positionsReadTooLateDoNotCount() {
        val rig = RuleRig()
        rig.run(-300, 400, train = null, stopAt = { false })
        rig.train(60.0, AutoRideFixtures.boarding(60.0), lag = 95.0)
        rig.train(90.0, AutoRideFixtures.boarding(90.0), lag = 95.0)
        assertEquals(Verdict.Unsure(Reason.NO_FEED), rig.verdict(400.0))
    }

    @Test
    fun aGapThatChangesTooMuchDoesNotAgree() {
        val rig = RuleRig()
        rig.run(-300, 200, train = null, stopAt = { false })
        // 300 m behind, then 50 m ahead: both within 400 m, but the gap moved 350 m.
        rig.train(60.0, AutoRideFixtures.boarding(60.0) - 300, lag = 10.0)
        rig.train(90.0, AutoRideFixtures.boarding(90.0) + 50, lag = 10.0)
        assertEquals(Verdict.Waiting, rig.verdict(200.0))
        assertEquals(Verdict.Unsure(Reason.NO_FEED), rig.verdict(240.0))
    }

    @Test
    fun twoPositionsLessThan20SecondsApartDoNotAgree() {
        val rig = RuleRig()
        rig.run(-300, 300, train = null, stopAt = { false })
        rig.train(60.0, AutoRideFixtures.boarding(60.0), lag = 10.0)
        rig.train(75.0, AutoRideFixtures.boarding(75.0), lag = 10.0)
        assertEquals(Verdict.Unsure(Reason.NO_FEED), rig.verdict(300.0))
    }

    // Y4

    @Test
    fun aRivalOnTheSameTrackBlocksTheStart() {
        val rig = RuleRig()
        rig.rule.setRivals(listOf(AutoRideFixtures.rival(rig.plan)))
        assertEquals(Verdict.Unsure(Reason.RIVAL), rig.run(-300, 400)?.first)
    }

    @Test
    fun aRivalWhoseTrackPartsIsLetGo() {
        val rig = RuleRig()
        rig.rule.setRivals(listOf(AutoRideFixtures.rival(rig.plan, shape = AutoRideFixtures.parting(rig.plan, 700.0))))
        assertEquals(Verdict.Starts, rig.run(-300, 400)?.first)
    }

    @Test
    fun aRivalOnAnotherTrackIsNoRival() {
        val rig = RuleRig()
        rig.rule.setRivals(listOf(AutoRideFixtures.rival(rig.plan, shape = AutoRideFixtures.parting(rig.plan, 0.0))))
        assertEquals(130, rig.run(-300, 400)?.second)
    }

    @Test
    fun aRivalLeavingLongAfterIsNoRival() {
        val rig = RuleRig()
        rig.rule.setRivals(listOf(AutoRideFixtures.rival(rig.plan, after = 200.0)))
        assertEquals(Verdict.Starts, rig.run(-300, 400)?.first)
    }

    @Test
    fun aRivalFarFromThePhoneIsLetGo() {
        val rig = RuleRig()
        rig.rule.setRivals(listOf(AutoRideFixtures.rival(rig.plan)))
        rig.run(-300, 125, stopAt = { false })
        // Still at the platform when the phone is 1 km out.
        rig.rival("RIVAL", 90.0, 0.0, lag = 30.0)
        assertEquals(Verdict.Starts, rig.run(126, 400)?.first)
    }

    @Test
    fun aRivalFallingBehindIsLetGo() {
        val rig = RuleRig()
        rig.rule.setRivals(listOf(AutoRideFixtures.rival(rig.plan)))
        rig.run(-300, 125, stopAt = { false })
        assertEquals(Verdict.Waiting, rig.verdict(125.0))
        // 500 m behind at two positions 30 s apart: under 800 m away, more than 400 m along.
        rig.rival("RIVAL", 60.0, AutoRideFixtures.boarding(60.0) - 500, lag = 30.0)
        rig.rival("RIVAL", 90.0, AutoRideFixtures.boarding(90.0) - 500, lag = 30.0)
        assertEquals(130, rig.run(126, 400)?.second)
    }

    @Test
    fun aRivalWithNoFreshPositionStaysARival() {
        val rig = RuleRig()
        rig.rule.setRivals(listOf(AutoRideFixtures.rival(rig.plan)))
        rig.rival("RIVAL", -400.0, 0.0, lag = 30.0)
        rig.run(-300, 125, stopAt = { false })
        // Far away, but read too late.
        rig.rival("RIVAL", 90.0, -2000.0, lag = 120.0)
        assertEquals(Verdict.Unsure(Reason.RIVAL), rig.run(126, 400)?.first)
    }

    // Y5

    @Test
    fun lessThanFiveMinutesToTheStopIsShort() {
        val rig = RuleRig()
        rig.arrival = rig.time(6 * 60.0)
        val result = rig.run(-300, 400)
        assertEquals(Verdict.Unsure(Reason.SHORT), result?.first)
        assertEquals(240, result?.second)
    }

    // Not on board

    @Test
    fun aPhoneThatStayedIsNotOnBoard() {
        val result = RuleRig().run(-300, 400, phone = atStation)
        assertEquals(Verdict.NotOnBoard, result?.first)
        // 60 s of fixes after leftAt, and the train placed 800 m along (reported at 90 s, read at 130 s).
        assertEquals(130, result?.second)
    }

    @Test
    fun aHeldStationaryFixThatStayedIsNotOnBoard() {
        val rig = RuleRig()
        rig.phone(-120.0, 20.0, stationary = true)
        assertEquals(Verdict.NotOnBoard, rig.run(-100, 400, phone = { null })?.first)
    }

    @Test
    fun aPhoneThatStayedWithNoFeedIsNotDecided() {
        assertEquals(Verdict.Unsure(Reason.NO_FEED), RuleRig().run(-300, 400, phone = atStation, train = null)?.first)
    }

    @Test
    fun aHeldStationaryFixWithNoFeedIsNoFeedNotWeakFixes() {
        val rig = RuleRig()
        // Still on the platform: the system sends one stationary fix and then nothing; GO places no train.
        rig.phone(-120.0, 20.0, stationary = true)
        val result = rig.run(-100, 400, phone = { null }, train = null)
        assertEquals(Verdict.Unsure(Reason.NO_FEED), result?.first, "The phone stood still; GO's feed was missing")
    }

    @Test
    fun missingFixesNeverSayStayed() {
        val result = RuleRig().run(-300, 400, phone = { s -> if (s < 55) PhoneFix(0.0) else null })
        assertEquals(Verdict.Unsure(Reason.WEAK_FIXES), result?.first, "No fix since the train left: the phone's side failed")
    }

    @Test
    fun aPhoneOffTheTrackFor60SecondsIsNotOnBoard() {
        val result = RuleRig().run(-300, 400, phone = { s -> if (s < 70) PhoneFix(0.0) else PhoneFix(0.0, 500.0) })
        assertEquals(Verdict.NotOnBoard, result?.first)
        assertEquals(130, result?.second)
    }

    @Test
    fun aPhoneFarAwayAsTheTrainLeftIsNotOnBoard() {
        val result = RuleRig().run(50, 400, phone = { PhoneFix(3000.0, 600.0) })
        assertEquals(Verdict.NotOnBoard, result?.first)
        assertEquals(60, result?.second)
    }

    // Times

    @Test
    fun theDeadlineIsCappedAtLPlusSixMinutes() {
        assertEquals(360, RuleRig().run(-300, 600, left = 300.0, phone = atStation, train = null)?.second)
    }

    @Test
    fun aStartIsStillAllowedAfterTheDeadline() {
        val rig = RuleRig()
        rig.run(-300, 289, train = null, stopAt = { false })
        assertEquals(Verdict.Unsure(Reason.NO_FEED), rig.verdict(240.0))
        rig.train(240.0, AutoRideFixtures.boarding(240.0), lag = 20.0)
        rig.train(270.0, AutoRideFixtures.boarding(270.0), lag = 20.0)
        assertEquals(Verdict.Starts, rig.run(290, 300, train = null)?.first)
    }

    @Test
    fun leftAtIsTheLookThatSawItLeave() {
        val departure = Instant.fromEpochSeconds(1_000_000)
        val look = departure.plusSeconds(50.0)
        assertEquals(look, AutoRideRule.leftAt(look, look.plusSeconds(-15.0), departure, sighted = true))
        // After a 2 min suspension: the look before, or L if that was earlier.
        assertEquals(departure, AutoRideRule.leftAt(look, look.plusSeconds(-120.0), departure, sighted = true))
        assertEquals(look, AutoRideRule.leftAt(look.plusSeconds(200.0), look, departure, sighted = true))
        // With no fresh position: L.
        assertEquals(departure, AutoRideRule.leftAt(look, null, departure, sighted = false))
    }

    @Test
    fun aPlanWithNoTrackCannotBeChecked() {
        val plan = OnBoardFixtures.plan()
        assertNull(AutoRideRule.of(RidePlan(plan.stops, null), "EX", armedLate = false, reportsStationary = true))
    }
}
