package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.realtime.TrainPosition
import ca.traintimes.shared.support.AutoRideFixtures
import ca.traintimes.shared.support.FakeLocation
import ca.traintimes.shared.support.FakeRideData
import ca.traintimes.shared.support.FakeTrainPositions
import ca.traintimes.shared.support.OnBoardFixtures
import ca.traintimes.shared.support.PhoneFix
import ca.traintimes.shared.support.RuleRig
import ca.traintimes.shared.support.TestClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/**
 * The undo by itself and Not on it's ending (TT-243, D120): [AutoRideRule.undoVerdict] on the On board tests' train (Union
 * to Clarkson at 11:17 AM), the ride engine ending a ride that started by itself in its first 10 min, Not on it before a
 * launch's restore, the window across a relaunch and the ride that started with the app closed. The iPhone's
 * `AutoRideUndoTests`; its cases for the declined-today store, a saved ride of a retired start and a background fix's age
 * are the app's, not the shared module's.
 */
class AutoRideUndoTest {
    // The rule

    @Test
    fun aPhoneThatStayedAsTheTrainWentOnIsUndone() {
        val rig = RuleRig()
        rig.run(0, 200, phone = { PhoneFix(0.0) }, stopAt = { false })
        assertEquals(AutoRideRule.Undo.STAYED, rig.rule.undoVerdict(rig.time(200.0)))
    }

    @Test
    fun aPhoneOnTheTrainKeepsTheRide() {
        val rig = RuleRig()
        rig.run(0, 400, stopAt = { false })
        assertEquals(AutoRideRule.Undo.KEEPS, rig.rule.undoVerdict(rig.time(400.0)))
    }

    @Test
    fun aPhoneOffTheLineFor60SecondsIsUndone() {
        val rig = RuleRig()
        rig.run(0, 40, phone = { PhoneFix(0.0, 500.0) }, stopAt = { false })
        assertEquals(AutoRideRule.Undo.KEEPS, rig.rule.undoVerdict(rig.time(40.0)), "Not 60 s yet")
        rig.run(41, 70, phone = { PhoneFix(0.0, 500.0) }, stopAt = { false })
        assertEquals(AutoRideRule.Undo.OFF_THE_LINE, rig.rule.undoVerdict(rig.time(70.0)))
    }

    @Test
    fun stationaryFixesOffTheLineNeverUndo() {
        val rig = RuleRig()
        rig.run(0, 300, phone = { PhoneFix(0.0, 500.0, stationary = true) }, stopAt = { false })
        assertEquals(AutoRideRule.Undo.KEEPS, rig.rule.undoVerdict(rig.time(300.0)), "A smooth train can pass for a phone at rest")
    }

    @Test
    fun aPauseNeverUndoes() {
        val rig = RuleRig()
        rig.run(0, 70, phone = { s -> if (s in 40.0..55.0) null else PhoneFix(0.0, 500.0) }, stopAt = { false })
        assertEquals(AutoRideRule.Undo.KEEPS, rig.rule.undoVerdict(rig.time(70.0)), "A 17 s gap breaks the 60 s")
    }

    @Test
    fun missingFixesNeverUndo() {
        val rig = RuleRig()
        rig.run(0, 300, phone = { s -> if (s < 30) PhoneFix(AutoRideFixtures.boarding(s)) else null }, stopAt = { false })
        assertEquals(AutoRideRule.Undo.KEEPS, rig.rule.undoVerdict(rig.time(300.0)), "The feed moved on while the phone sent nothing")
    }

    @Test
    fun aPhoneFallingBehindTheTrainIsUndone() {
        val rig = RuleRig()
        rig.run(0, 200, phone = { s -> PhoneFix(AutoRideFixtures.boarding(s) / 2) }, stopAt = { false })
        assertEquals(AutoRideRule.Undo.FALLING_BEHIND, rig.rule.undoVerdict(rig.time(200.0)))
    }

    /**
     * The train at 90 km/h, its positions read 45 s after GO reported them: the phone's place now is never set against them,
     * so a phone on the train is not behind.
     */
    @Test
    fun aFastTrainsOldPositionsAreNotFallingBehind() {
        val rig = RuleRig()
        for (second in 0..400) {
            val s = second.toDouble()
            rig.phone(s, AutoRideFixtures.boarding(s))
            val reported = s - 45
            if (reported >= 0 && reported.toInt() % 30 == 0) rig.train(reported, AutoRideFixtures.boarding(reported), lag = 45.0)
        }
        assertEquals(AutoRideRule.Undo.KEEPS, rig.rule.undoVerdict(rig.time(400.0)))
    }

    // The engine

    private class EngineRig(
        val engine: RideEngine,
        val clock: TestClock,
        val location: FakeLocation,
        val trains: FakeTrainPositions,
        val store: MemoryRideStore,
        val plan: RidePlan,
        val departure: Instant,
    ) {
        val endings = mutableListOf<RideEnding>()
        val declined = mutableListOf<TripKey>()

        init {
            engine.onEnded = { endings += it }
            engine.decline = { declined += it }
        }

        fun time(seconds: Double): Instant = departure.plusSeconds(seconds)
    }

    /** An engine on the On board tests' train with location allowed, at [seconds] after L. */
    private fun engineRig(seconds: Double = 60.0, store: MemoryRideStore = MemoryRideStore()): EngineRig {
        val plan = OnBoardFixtures.plan()
        val departure = AutoRideFixtures.departure(plan)
        val clock = TestClock(departure.plusSeconds(seconds))
        val location = FakeLocation(authorized = true)
        val trains = FakeTrainPositions()
        val engine = RideEngine(FakeRideData(plan), location, trains, clock, store, tickIntervalMs = null)
        return EngineRig(engine, clock, location, trains, store, plan, departure)
    }

    /**
     * The phone at Union each second from [from] to [to] after L while GO's train leaves (reported 20 s before each half
     * minute's read), until the ride ends.
     */
    private suspend fun stayAtUnion(rig: EngineRig, from: Int, to: Int) {
        for (second in from..to) {
            val s = second.toDouble()
            rig.clock.set(rig.time(s))
            rig.location.send(LocationFix(AutoRideFixtures.point(rig.plan, 0.0), 8.0))
            if (second % 30 == 0) {
                rig.trains.position = TrainPosition(AutoRideFixtures.point(rig.plan, AutoRideFixtures.boarding(s - 20)), rig.time(s - 20))
                rig.engine.refresh()
            }
            if (rig.engine.state?.phase == RidePhase.ENDED) return
        }
    }

    @Test
    fun theEngineEndsARideThatStartedByItselfWhenThePhoneStayed() = runTest {
        val rig = engineRig()
        assertTrue(rig.engine.start(OnBoardFixtures.ride, RideStartSource.AUTO, asks = false))
        assertEquals(rig.time(60.0 + 600), rig.engine.autoUndoUntil)

        stayAtUnion(rig, 60, 300)

        assertEquals(RideEndReason.AUTO_UNDONE, rig.engine.state?.endReason)
        assertNull(rig.engine.autoUndoUntil)
        assertFalse(rig.location.isUpdating)
        assertNull(rig.store.saved)
        assertEquals(RideEnding(OnBoardFixtures.ride, RideEndReason.AUTO_UNDONE, RideStartSource.AUTO, atStop = false, surface = null), rig.endings.last())
        assertEquals(listOf(OnBoardFixtures.ride.tripKey), rig.declined, "Nothing asks again today")
    }

    @Test
    fun aRideStartedByTheRiderIsNeverUndone() = runTest {
        val rig = engineRig()
        assertTrue(rig.engine.start(OnBoardFixtures.ride, RideStartSource.ON_BOARD))
        assertNull(rig.engine.autoUndoUntil)

        stayAtUnion(rig, 60, 300)

        assertNotEquals(RidePhase.ENDED, rig.engine.state?.phase)
    }

    @Test
    fun theUndoIsLetGoAfterTenMinutes() = runTest {
        val rig = engineRig()
        assertTrue(rig.engine.start(OnBoardFixtures.ride, RideStartSource.AUTO, asks = false))

        // The phone reaches the station only from 10 min after the start: the rule has been let go.
        stayAtUnion(rig, 60 + 600, 60 + 840)

        assertNotEquals(RideEndReason.AUTO_UNDONE, rig.engine.state?.endReason)
    }

    // Not on it and the relaunch

    @Test
    fun notOnItBeforeTheRestoreEndsTheSavedRide() = runTest {
        val store = MemoryRideStore()
        val first = engineRig(store = store)
        assertTrue(first.engine.start(OnBoardFixtures.ride, RideStartSource.AUTO, asks = false))

        // The card's Not on it opens a stopped app: a new engine on the same store, before its restore.
        val relaunched = engineRig(120.0, store)
        assertEquals(OnBoardFixtures.ride, relaunched.engine.end(RideEndReason.NOT_ON_IT, RideEndSurface.CARD))

        assertNull(store.saved)
        assertEquals(listOf(OnBoardFixtures.ride.tripKey), relaunched.declined)
        assertEquals(
            RideEnding(OnBoardFixtures.ride, RideEndReason.NOT_ON_IT, RideStartSource.AUTO, atStop = null, surface = RideEndSurface.CARD),
            relaunched.endings.last(),
        )

        relaunched.engine.restore()
        assertNull(relaunched.engine.ride, "The restore does not bring it back")
    }

    @Test
    fun notOnItOnTheRideScreenEndsTheRunningRide() = runTest {
        val rig = engineRig()
        assertTrue(rig.engine.start(OnBoardFixtures.ride, RideStartSource.AUTO, asks = false))

        assertEquals(OnBoardFixtures.ride, rig.engine.end(RideEndReason.NOT_ON_IT, RideEndSurface.RIDE))

        assertEquals(RideEndReason.NOT_ON_IT, rig.engine.state?.endReason)
        assertNull(rig.engine.end(RideEndReason.NOT_ON_IT, RideEndSurface.RIDE), "Once")
        assertEquals(RideEndSurface.RIDE, rig.endings.last().surface)
        assertEquals(listOf(OnBoardFixtures.ride.tripKey), rig.declined)
    }

    @Test
    fun theWindowHoldsAcrossARelaunch() = runTest {
        val store = MemoryRideStore()
        assertTrue(engineRig(store = store).engine.start(OnBoardFixtures.ride, RideStartSource.AUTO, asks = false))

        val relaunched = engineRig(360.0, store)
        relaunched.engine.restore()

        assertEquals(relaunched.time(60.0 + 600), relaunched.engine.autoUndoUntil, "Counted from the start, not the relaunch")
    }

    @Test
    fun aRideThatStartedWithTheAppClosedRidesOnItsLocationUntilTheRestore() = runTest {
        val store = MemoryRideStore()
        val rig = engineRig(store = store)
        val closed = FakeLocation(authorized = true)
        assertTrue(rig.engine.start(OnBoardFixtures.ride, RideStartSource.AUTO, asks = false, rideLocation = closed))
        assertTrue(closed.isUpdating)
        assertFalse(rig.location.isUpdating, "The app's own location is not started from the background")

        val relaunched = engineRig(120.0, store)
        relaunched.engine.restore()
        assertTrue(relaunched.location.isUpdating, "The next restore goes back to the app's location")
    }
}
