package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.realtime.TrainPosition
import ca.traintimes.shared.support.FakeLocation
import ca.traintimes.shared.support.FakeRideData
import ca.traintimes.shared.support.FakeTrainPositions
import ca.traintimes.shared.support.OnBoardFixtures
import ca.traintimes.shared.support.TestClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/**
 * TT-171: the ride engine on the 11:17 AM Lakeshore West train from Union to Clarkson ([OnBoardFixtures]), driven by a
 * synthetic location track and a hand-moved clock. The iPhone's `RideEngineTests`, case for case.
 */
class RideEngineTest {
    private val ride = OnBoardFixtures.ride

    private class Rig(
        val engine: RideEngine,
        val clock: TestClock,
        val location: FakeLocation,
        val data: FakeRideData,
        val store: MemoryRideStore,
        val plan: RidePlan,
    )

    private fun rig(
        at: Instant,
        authorized: Boolean = false,
        answer: Boolean = true,
        trains: FakeTrainPositions? = null,
        store: MemoryRideStore = MemoryRideStore(),
    ): Rig {
        val plan = OnBoardFixtures.plan()
        val clock = TestClock(at)
        val location = FakeLocation(authorized)
        location.answer = answer
        val data = FakeRideData(plan)
        val engine = RideEngine(data, location, trains, clock, store, tickIntervalMs = null)
        return Rig(engine, clock, location, data, store, plan)
    }

    private fun t(hours: Int, minutes: Int, seconds: Int = 0): Instant = OnBoardFixtures.time(hours, minutes, seconds)

    /** Sets the clock and sends the fix of a train on time at that moment. */
    private fun drive(rig: Rig, to: Instant) {
        rig.clock.set(to)
        rig.location.send(OnBoardFixtures.fix(OnBoardFixtures.along(to, rig.plan), rig.plan))
    }

    /** The phases the engine sends from now on. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun TestScope.phases(engine: RideEngine): List<RidePhase> {
        val phases = mutableListOf<RidePhase>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            engine.events.collect { if (it is RideEvent.Phase) phases += it.phase }
        }
        return phases
    }

    @Test
    fun thePlanPlacesEachStopAlongTheTrack() {
        val plan = OnBoardFixtures.plan()
        assertEquals(listOf("UN", "EX", "MI", "LO", "PO", "CL"), plan.stops.map { it.station.id })
        assertEquals(t(11, 17), plan.stops.first().departure)
        assertEquals(t(11, 52), plan.stops.last().arrival)
        val distances = assertNotNull(plan.track).stopDistances
        assertEquals(0.0, distances.first(), 1.0)
        assertEquals(distances.sorted(), distances)
        assertEquals(25_943.0, distances.last(), 50.0, "Union to Clarkson is about 26 km of track")
    }

    /**
     * Acceptance: a location track from Union to Clarkson drives the engine through every phase in order, with the right
     * next stop and stops left at each point; the ride ends by itself 2 min after your stop (D103).
     */
    @Test
    fun unionToClarksonGoesThroughEveryPhaseInOrder() = runTest {
        val rig = rig(t(11, 10))
        val emitted = phases(rig.engine)
        assertTrue(rig.engine.start(ride))
        assertTrue(rig.location.isUpdating)
        assertEquals(42, rig.engine.state?.minutesToYourStop)

        data class Check(val phase: RidePhase, val at: String?, val next: String?, val left: Int)
        val checks = mapOf(
            t(11, 10) to Check(RidePhase.AT_STATION, "UN", "EX", 5),
            t(11, 20) to Check(RidePhase.RIDING, null, "EX", 5),
            t(11, 24) to Check(RidePhase.AT_STATION, "EX", "MI", 4),
            t(11, 35) to Check(RidePhase.RIDING, null, "LO", 3),
            t(11, 38) to Check(RidePhase.AT_STATION, "LO", "PO", 2),
            t(11, 45) to Check(RidePhase.AT_STATION, "PO", "CL", 1),
            t(11, 48) to Check(RidePhase.YOUR_STOP_NEXT, null, "CL", 1),
            t(11, 51, 10) to Check(RidePhase.ARRIVING, null, "CL", 1),
            t(11, 52) to Check(RidePhase.AT_YOUR_STOP, "CL", null, 0),
            t(11, 53) to Check(RidePhase.AT_YOUR_STOP, "CL", null, 0),
            t(11, 54, 30) to Check(RidePhase.ENDED, "CL", null, 0),
        )
        val phases = mutableListOf<RidePhase>()
        var time = t(11, 10)
        while (time <= t(11, 56)) {
            drive(rig, time)
            rig.engine.update()
            val state = assertNotNull(rig.engine.state)
            if (state.phase != phases.lastOrNull()) phases += state.phase
            checks[time]?.let { check ->
                assertEquals(check.phase, state.phase, "$time")
                assertEquals(check.at, state.currentStop?.id, "$time")
                assertEquals(check.next, state.nextStop?.id, "$time")
                assertEquals(check.left, state.stopsLeft, "$time")
            }
            if (time == t(11, 45)) assertEquals(7, state.minutesToYourStop, "On time at Port Credit")
            if (state.phase != RidePhase.ENDED) assertEquals(RidePositionSource.PHONE, state.source, "$time")
            time = time.plusSeconds(5.0)
        }

        val expected = listOf(
            RidePhase.AT_STATION, RidePhase.RIDING, RidePhase.AT_STATION, RidePhase.RIDING, RidePhase.AT_STATION,
            RidePhase.RIDING, RidePhase.AT_STATION, RidePhase.RIDING, RidePhase.AT_STATION, RidePhase.YOUR_STOP_NEXT,
            RidePhase.ARRIVING, RidePhase.AT_YOUR_STOP, RidePhase.ENDED,
        )
        assertEquals(expected, phases)
        assertEquals(RideEndReason.ARRIVED, rig.engine.state?.endReason)
        assertFalse(rig.location.isUpdating, "Location stops with the ride")
        assertNull(rig.store.saved, "An ended ride is not kept")
        // The same phases reach the nudge and the Live card as events, the arriving one once.
        assertEquals(expected, emitted)
    }

    /** Acceptance: 60 s without a fix switches the source to the timetable, and back when the fix returns. */
    @Test
    fun sixtySecondsWithoutAFixFallBackToTheTimetableAndBack() = runTest {
        val rig = rig(t(11, 20))
        rig.engine.start(ride)
        assertEquals(RidePositionSource.PHONE, rig.engine.state?.source, "The first 60 s wait for the first fix")
        drive(rig, t(11, 20))
        assertEquals(RidePositionSource.PHONE, rig.engine.state?.source)
        assertEquals(t(11, 20), rig.engine.state?.lastUpdate)

        rig.clock.set(t(11, 20, 59))
        rig.engine.update()
        assertEquals(RidePositionSource.PHONE, rig.engine.state?.source)
        rig.clock.set(t(11, 21, 1))
        rig.engine.update()
        assertEquals(RidePositionSource.TIMETABLE, rig.engine.state?.source)
        assertEquals(t(11, 20), rig.engine.state?.lastUpdate, "The status shows when the phone last placed the train")
        assertEquals("EX", rig.engine.state?.nextStop?.id)

        drive(rig, t(11, 21, 30))
        assertEquals(RidePositionSource.PHONE, rig.engine.state?.source)
        assertEquals(t(11, 21, 30), rig.engine.state?.lastUpdate)
    }

    /** After the phone, the train feed places the train while its position is fresh; then the timetable. */
    @Test
    fun theTrainFeedComesBeforeTheTimetable() = runTest {
        val trains = FakeTrainPositions()
        val rig = rig(t(11, 20), trains = trains)
        rig.engine.start(ride)
        drive(rig, t(11, 20))
        rig.clock.set(t(11, 21, 1))
        val along = OnBoardFixtures.along(rig.clock.now(), rig.plan)
        val place = OnBoardFixtures.fix(along, rig.plan).coordinate
        trains.position = TrainPosition(place, rig.clock.now())
        rig.engine.refresh()
        assertEquals(RidePositionSource.TRAIN_FEED, rig.engine.state?.source)
        assertEquals(t(11, 21, 1), rig.engine.state?.lastUpdate)

        rig.clock.advance(seconds = 91.0)
        rig.engine.update()
        assertEquals(RidePositionSource.TIMETABLE, rig.engine.state?.source)
    }

    /**
     * The system sends nothing while the phone does not move, so a stationary fix holds; a train still at a station after
     * its departure time is late by that much.
     */
    @Test
    fun aStationaryFixHoldsAtAStation() = runTest {
        val rig = rig(t(11, 24))
        rig.engine.start(ride)
        val exhibition = assertNotNull(rig.plan.track).stopDistances[1]
        rig.location.send(OnBoardFixtures.fix(exhibition, rig.plan, stationary = true))
        rig.clock.set(t(11, 29))
        rig.engine.update()
        assertEquals(RidePositionSource.PHONE, rig.engine.state?.source)
        assertEquals(RidePhase.AT_STATION, rig.engine.state?.phase)
        assertEquals("EX", rig.engine.state?.currentStop?.id)
        assertEquals(t(11, 57), rig.engine.state?.expectedArrival, "5 min late leaving Exhibition")
    }

    /**
     * A train held between stations: the system sends one stationary fix and then nothing, and the delay keeps growing, so
     * the arriving tap waits for the train to move.
     */
    @Test
    fun aStationaryFixBetweenStationsKeepsTheDelayGrowing() = runTest {
        val rig = rig(t(11, 50, 20))
        rig.engine.start(ride)
        val distances = assertNotNull(rig.plan.track).stopDistances
        rig.location.send(OnBoardFixtures.fix(distances[5] - 1_400, rig.plan, stationary = true))
        rig.clock.set(t(11, 53))
        rig.engine.update()
        val state = assertNotNull(rig.engine.state)
        assertEquals(RidePositionSource.PHONE, state.source)
        assertEquals(RidePhase.YOUR_STOP_NEXT, state.phase, "Still held 1.4 km before Clarkson: no arriving tap yet")
        assertEquals(2, state.minutesToYourStop)
    }

    /** TT-220: a fix counts from when it was measured, and one older than 60 s does not place the train at all. */
    @Test
    fun aFixCountsFromWhenItWasMeasured() = runTest {
        val rig = rig(t(11, 30))
        rig.engine.start(ride)
        drive(rig, t(11, 30))
        val onTime = assertNotNull(rig.engine.state?.expectedArrival)

        rig.clock.set(t(11, 30, 30))
        val late = OnBoardFixtures.fix(OnBoardFixtures.along(t(11, 30), rig.plan), rig.plan).copy(age = 30.0)
        rig.location.send(late)
        assertEquals(onTime, rig.engine.state?.expectedArrival, "Handed over 30 s late, it is not 30 s of delay")

        val old = OnBoardFixtures.fix(OnBoardFixtures.along(t(11, 30, 20), rig.plan), rig.plan).copy(age = 10 * 60.0)
        rig.location.send(old)
        assertEquals(t(11, 30), rig.engine.state?.lastUpdate, "A fix 10 min old says nothing about now")
    }

    /**
     * TT-220, Clarkson to Union with no stop between: a placement well behind the furthest one does not reset the delay,
     * though it is still on the same stretch.
     */
    @Test
    fun aPlacementBehindOnTheSameStretchIsLeftOut() = runTest {
        val rig = rig(t(11, 46))
        rig.engine.start(ride)
        drive(rig, t(11, 50))
        val onTime = assertNotNull(rig.engine.state?.expectedArrival)

        rig.clock.set(t(11, 50, 5))
        rig.location.send(OnBoardFixtures.fix(OnBoardFixtures.along(t(11, 47), rig.plan), rig.plan))
        val state = assertNotNull(rig.engine.state)
        assertEquals(onTime, state.expectedArrival, "Not 3 min late: the train was already 3 km further on")
        assertEquals(RidePhase.YOUR_STOP_NEXT, state.phase)
    }

    /** TT-220: a smooth train can pass for a phone at rest; GO's train feed placing it further on wins over the held fix. */
    @Test
    fun theTrainFeedOverrulesAHeldStationaryFixFurtherOn() = runTest {
        val trains = FakeTrainPositions()
        val rig = rig(t(11, 46), trains = trains)
        rig.engine.start(ride)
        rig.clock.set(t(11, 47))
        rig.location.send(OnBoardFixtures.fix(OnBoardFixtures.along(t(11, 47), rig.plan), rig.plan, stationary = true))

        rig.clock.set(t(11, 50))
        val place = OnBoardFixtures.fix(OnBoardFixtures.along(t(11, 50), rig.plan), rig.plan).coordinate
        trains.position = TrainPosition(place, t(11, 50))
        rig.engine.refresh()
        val state = assertNotNull(rig.engine.state)
        assertEquals(RidePositionSource.TRAIN_FEED, state.source)
        assertEquals(0.0, state.expectedArrival.secondsSince(t(11, 52)), 30.0, "On time, not 3 min late")
    }

    /** The live status is read before the first update, so a ride starts with the feed's delay. */
    @Test
    fun aRideStartsWithTheFeedsDelay() = runTest {
        val rig = rig(t(11, 10), answer = false)
        rig.data.status = RideStatus(delay = 300.0)
        rig.engine.start(ride)
        assertEquals(t(11, 57), rig.engine.state?.expectedArrival)
    }

    /**
     * A late train with no delay in the feed: until the first fix the timetable only fills in, so a ride started after the
     * timetable's arrival at your stop neither arrives nor ends, and the phone places the train.
     */
    @Test
    fun aLateTrainIsPlacedByThePhoneNotTheTimetable() = runTest {
        val rig = rig(t(11, 55))
        val emitted = phases(rig.engine)
        rig.engine.start(ride)
        assertNotEquals(RidePhase.ENDED, rig.engine.state?.phase)
        val atUnion = OnBoardFixtures.fix(0.0, rig.plan)
        for (second in 0..15 * 60 step 10) {
            rig.clock.set(t(11, 55).plusSeconds(second.toDouble()))
            rig.location.send(atUnion)
        }
        val state = assertNotNull(rig.engine.state)
        assertEquals(RidePhase.AT_STATION, state.phase, "Still at Union at 12:10, after the timetable's 11:52 at Clarkson")
        assertEquals("UN", state.currentStop?.id)
        assertEquals(5, state.stopsLeft)
        assertEquals(t(12, 45), state.expectedArrival, "53 min late leaving Union")

        rig.engine.end()
        assertEquals(listOf(RidePhase.AT_STATION, RidePhase.ENDED), emitted, "No phase is sent before the first fix")
    }

    /**
     * After a minute without a fix the timetable can place the arrival; the phone's next fix short of your stop takes it
     * back, and the ride ends 2 min after the measured arrival.
     */
    @Test
    fun aFixTakesBackTheTimetablesArrival() = runTest {
        val rig = rig(t(11, 45))
        rig.engine.start(ride)
        val distances = assertNotNull(rig.plan.track).stopDistances
        rig.location.send(OnBoardFixtures.fix(distances[4], rig.plan))
        rig.clock.set(t(11, 53))
        rig.engine.update()
        assertEquals(RidePositionSource.TIMETABLE, rig.engine.state?.source)
        assertEquals(RidePhase.AT_YOUR_STOP, rig.engine.state?.phase)

        rig.location.send(OnBoardFixtures.fix(distances[5] - 2_000, rig.plan))
        assertEquals(RidePhase.YOUR_STOP_NEXT, rig.engine.state?.phase)
        assertEquals("CL", rig.engine.state?.nextStop?.id)

        val atClarkson = OnBoardFixtures.fix(distances[5], rig.plan)
        rig.clock.set(t(11, 55))
        rig.location.send(atClarkson)
        assertEquals(RidePhase.AT_YOUR_STOP, rig.engine.state?.phase)
        rig.clock.set(t(11, 56))
        rig.location.send(atClarkson)
        assertEquals(RidePhase.AT_YOUR_STOP, rig.engine.state?.phase, "The timetable's 11:52 would have ended it at 11:54")
        rig.clock.set(t(11, 57))
        rig.engine.update()
        assertEquals(RidePhase.ENDED, rig.engine.state?.phase)
        assertEquals(RideEndReason.ARRIVED, rig.engine.state?.endReason)
    }

    /**
     * A fix at your stop after the timetable placed the arrival keeps that arrival, and the offset the first fix there made:
     * standing at Clarkson does not read as running later and later.
     */
    @Test
    fun aFixAtYourStopKeepsTheTimetablesArrival() = runTest {
        val rig = rig(t(11, 45))
        rig.engine.start(ride)
        val distances = assertNotNull(rig.plan.track).stopDistances
        rig.location.send(OnBoardFixtures.fix(distances[4], rig.plan))
        rig.clock.set(t(11, 53))
        rig.engine.update()
        assertEquals(RidePositionSource.TIMETABLE, rig.engine.state?.source)
        assertEquals(RidePhase.AT_YOUR_STOP, rig.engine.state?.phase)

        val atClarkson = OnBoardFixtures.fix(distances[5], rig.plan)
        rig.clock.set(t(11, 53, 20))
        rig.location.send(atClarkson)
        val arrival = assertNotNull(rig.engine.state?.expectedArrival)
        // The ride ends 2 min after the timetable's 11:52 (D103), so standing there is checked before that.
        rig.clock.set(t(11, 53, 50))
        rig.location.send(atClarkson)
        assertEquals(RidePhase.AT_YOUR_STOP, rig.engine.state?.phase)
        assertEquals(arrival, rig.engine.state?.expectedArrival, "Standing at Clarkson is not running later")
    }

    /**
     * The arriving tap comes once a ride: the timetable's while the phone was silent counts, and a fix that brings the train
     * back to Port Credit, 6 min late, does not make a second one.
     */
    @Test
    fun theArrivingTapComesOnce() = runTest {
        val rig = rig(t(11, 45))
        val emitted = phases(rig.engine)
        rig.engine.start(ride)
        drive(rig, t(11, 45))
        rig.clock.set(t(11, 51, 10))
        rig.engine.update()
        assertEquals(RidePositionSource.TIMETABLE, rig.engine.state?.source)
        assertEquals(RidePhase.ARRIVING, rig.engine.state?.phase)

        val phases = mutableListOf<RidePhase>()
        var time = t(11, 51, 15)
        while (time <= t(11, 58, 30)) {
            rig.clock.set(time)
            val along = OnBoardFixtures.along(time.plusSeconds(-6 * 60.0), rig.plan)
            rig.location.send(OnBoardFixtures.fix(along, rig.plan))
            val phase = assertNotNull(rig.engine.state).phase
            if (phase != phases.lastOrNull()) phases += phase
            time = time.plusSeconds(5.0)
        }
        assertEquals(
            listOf(RidePhase.AT_STATION, RidePhase.YOUR_STOP_NEXT, RidePhase.ARRIVING, RidePhase.AT_YOUR_STOP), phases,
            "The card still shows arriving",
        )

        rig.engine.end()
        assertEquals(
            listOf(
                RidePhase.AT_STATION, RidePhase.ARRIVING, RidePhase.AT_STATION, RidePhase.YOUR_STOP_NEXT, RidePhase.AT_YOUR_STOP,
                RidePhase.ENDED,
            ),
            emitted,
        )
    }

    /** Acceptance: a ride survives a relaunch: it is restored from disk, and the background updates start again without asking. */
    @Test
    fun aRideSurvivesARelaunch() = runTest {
        val store = MemoryRideStore()
        val first = rig(t(11, 30), store = store)
        first.engine.start(ride)
        drive(first, t(11, 30))
        assertNotNull(store.saved)

        // The system stopped the app and relaunches it.
        val relaunched = rig(t(11, 31), authorized = true, store = store)
        relaunched.engine.restore()
        assertEquals(ride, relaunched.engine.ride)
        assertEquals(0, relaunched.location.requests, "A restore never asks for location")
        assertTrue(relaunched.location.isUpdating, "The background session is created again")
        assertEquals(RidePhase.RIDING, relaunched.engine.state?.phase)
        assertEquals("MI", relaunched.engine.state?.nextStop?.id)
        assertEquals(4, relaunched.engine.state?.stopsLeft)
        assertEquals(t(11, 30), relaunched.engine.state?.lastUpdate)
        drive(relaunched, t(11, 33))
        assertEquals(RidePositionSource.PHONE, relaunched.engine.state?.source)
        assertEquals("LO", relaunched.engine.state?.nextStop?.id)
    }

    /** The saved ride reads back as it was written. */
    @Test
    fun theSavedRideReadsBack() {
        val saved = SavedRide(ride, t(11, 30), offset = 42.5, arrivedAt = t(11, 52), arrivalGuessed = true, startSource = RideStartSource.AUTO)
        assertEquals(saved, SavedRide.decoded(saved.encoded()))
        assertNull(SavedRide.decoded("{"))
    }

    /** TT-174: the Live card's End ride can open a stopped app before its restore has finished: the ride stays ended. */
    @Test
    fun endRideBeforeTheRestoreFinishedKeepsTheRideEnded() = runTest {
        val store = MemoryRideStore()
        rig(t(11, 30), store = store).engine.start(ride)
        val relaunched = rig(t(11, 31), authorized = true, store = store)
        relaunched.engine.end()
        relaunched.engine.restore()
        assertNull(relaunched.engine.ride)
        assertNull(relaunched.engine.state)
        assertFalse(relaunched.location.isUpdating)
        assertNull(store.saved)
    }

    /** A ride restored long after your stop ends at once. */
    @Test
    fun aRideRestoredLongAfterYourStopEnds() = runTest {
        val store = MemoryRideStore()
        rig(t(11, 30), store = store).engine.start(ride)
        val later = rig(t(13, 0), authorized = true, store = store)
        later.engine.restore()
        assertEquals(RidePhase.ENDED, later.engine.state?.phase)
        assertEquals(RideEndReason.ARRIVED, later.engine.state?.endReason)
        assertFalse(later.location.isUpdating)
        assertNull(store.saved)
    }

    /** Acceptance: 1 km off the line for 3 min ends the ride; before the train leaves it does not count. */
    @Test
    fun theRideEndsOffTheLine() = runTest {
        val rig = rig(t(11, 12))
        rig.engine.start(ride)
        for (second in 0..270 step 10) {
            rig.clock.set(t(11, 12).plusSeconds(second.toDouble()))
            rig.location.send(OnBoardFixtures.fix(0.0, rig.plan, north = 2_000.0))
        }
        assertNotEquals(RidePhase.ENDED, rig.engine.state?.phase, "Walking to the station before departure")

        for (second in 0..170 step 10) {
            rig.clock.set(t(11, 20).plusSeconds(second.toDouble()))
            rig.location.send(OnBoardFixtures.fix(OnBoardFixtures.along(rig.clock.now(), rig.plan), rig.plan, north = 2_000.0))
        }
        assertNotEquals(RidePhase.ENDED, rig.engine.state?.phase)
        rig.clock.set(t(11, 23))
        rig.location.send(OnBoardFixtures.fix(OnBoardFixtures.along(t(11, 23), rig.plan), rig.plan, north = 2_000.0))
        assertEquals(RidePhase.ENDED, rig.engine.state?.phase)
        assertEquals(RideEndReason.LEFT_THE_LINE, rig.engine.state?.endReason)
        assertFalse(rig.location.isUpdating)
    }

    /**
     * TT-251 (D127): every fix reaches the wrong train check before the engine's filter, and left the line waits while the
     * check holds it; once it lets go, the ride ends as before.
     */
    @Test
    fun theWrongTrainCheckSeesEachFixAndHoldsLeftTheLine() = runTest {
        val rig = rig(t(11, 20))
        rig.engine.start(ride)
        var taps = 0
        var holds = true
        val asked = mutableListOf<RideEndReason>()
        rig.engine.fixTap = { taps += 1 }
        rig.engine.holdsEnding = { reason ->
            asked += reason
            holds
        }
        for (second in 0..240 step 10) {
            rig.clock.set(t(11, 20).plusSeconds(second.toDouble()))
            rig.location.send(OnBoardFixtures.fix(OnBoardFixtures.along(rig.clock.now(), rig.plan), rig.plan, north = 2_000.0))
        }
        assertEquals(25, taps)
        assertNotEquals(RidePhase.ENDED, rig.engine.state?.phase, "Held while the check warns or follows")
        assertEquals(setOf(RideEndReason.LEFT_THE_LINE), asked.toSet())
        holds = false
        rig.clock.set(t(11, 24, 10))
        rig.location.send(OnBoardFixtures.fix(OnBoardFixtures.along(rig.clock.now(), rig.plan), rig.plan, north = 2_000.0))
        assertEquals(RideEndReason.LEFT_THE_LINE, rig.engine.state?.endReason)
    }

    /** Acceptance: a cancelled trip ends the ride. */
    @Test
    fun aCancelledTripEndsTheRide() = runTest {
        val rig = rig(t(11, 20))
        rig.engine.start(ride)
        rig.data.status = RideStatus(isCancelled = true)
        rig.engine.refresh()
        assertEquals(RidePhase.ENDED, rig.engine.state?.phase)
        assertEquals(RideEndReason.CANCELLED, rig.engine.state?.endReason)
        assertNull(rig.store.saved)
    }

    @Test
    fun endRide() = runTest {
        val rig = rig(t(11, 20))
        val endings = mutableListOf<RideEnding>()
        rig.engine.onEnded = { endings += it }
        rig.engine.start(ride)
        rig.engine.end()
        assertEquals(RidePhase.ENDED, rig.engine.state?.phase)
        assertEquals(RideEndReason.BY_RIDER, rig.engine.state?.endReason)
        assertFalse(rig.location.isUpdating)
        assertNull(rig.store.saved)
        assertEquals(listOf(RideEnding(ride, RideEndReason.BY_RIDER, RideStartSource.ON_BOARD, atStop = false, surface = null)), endings)
    }

    /** Acceptance: no location request at launch; the engine asks only at a ride's start. */
    @Test
    fun locationIsAskedOnlyWhenARideStarts() = runTest {
        val rig = rig(t(11, 10))
        rig.engine.restore()
        assertNull(rig.engine.ride)
        assertEquals(0, rig.location.requests, "Launch asks nothing")
        assertFalse(rig.location.isUpdating)
        rig.engine.start(ride)
        assertEquals(1, rig.location.requests)
    }

    /** Location denied: the ride runs on the timetable, corrected by the feed's delay (D36). */
    @Test
    fun withoutLocationTheRideRunsOnTheTimetable() = runTest {
        val rig = rig(t(11, 23, 45), answer = false)
        rig.engine.start(ride)
        assertFalse(rig.location.isUpdating)
        assertEquals(RidePositionSource.TIMETABLE, rig.engine.state?.source)
        assertNull(rig.engine.state?.lastUpdate)
        assertEquals(RidePhase.AT_STATION, rig.engine.state?.phase)
        assertEquals("EX", rig.engine.state?.currentStop?.id)

        rig.clock.set(t(11, 28))
        rig.data.status = RideStatus(delay = 120.0)
        rig.engine.refresh()
        assertEquals(RidePhase.RIDING, rig.engine.state?.phase)
        assertEquals("MI", rig.engine.state?.nextStop?.id)
        assertEquals(t(11, 54), rig.engine.state?.expectedArrival)
        assertEquals(26, rig.engine.state?.minutesToYourStop)
    }

    // The ride's proof (TT-234, D116)

    /** A ride the phone followed to your stop, ended by itself 2 min later: Automatic direction's proof. */
    @Test
    fun aRideThePhoneFollowedToYourStopIsProofWhenItEndsByItself() = runTest {
        val rig = rig(t(11, 45))
        rig.engine.start(ride)
        drive(rig, t(11, 52))
        assertEquals(RidePhase.AT_YOUR_STOP, rig.engine.state?.phase)
        assertEquals(RidePositionSource.PHONE, rig.engine.state?.source)
        assertNull(rig.engine.arrival, "At your stop, the ride still runs")

        rig.clock.set(t(11, 54, 30))
        rig.engine.update()

        assertEquals(RideEndReason.ARRIVED, rig.engine.state?.endReason)
        assertEquals(RideArrival("CL", t(11, 54, 30)), rig.engine.arrival)
        assertNull(rig.store.saved, "Kept in memory only")
    }

    /** Done, or End ride at your stop, is the same proof; the next ride starts without it. */
    @Test
    fun endRideAtYourStopIsProofUntilTheNextRide() = runTest {
        val rig = rig(t(11, 45))
        rig.engine.start(ride)
        drive(rig, t(11, 52))

        rig.clock.set(t(11, 53))
        rig.engine.end()

        assertEquals(RideEndReason.BY_RIDER, rig.engine.state?.endReason)
        assertEquals(RideArrival("CL", t(11, 53)), rig.engine.arrival)

        rig.engine.start(ride)
        assertNull(rig.engine.arrival, "A new ride: the old proof no longer says where the rider is")
    }

    /** A ride that ran on the timetable alone ends at your stop too, by itself or by the rider, but proves nothing. */
    @Test
    fun aRideOnTheTimetableAloneIsNoProof() = runTest {
        val byItself = rig(t(11, 45), answer = false)
        byItself.engine.start(ride)
        byItself.clock.set(t(11, 52))
        byItself.engine.update()
        assertEquals(RidePhase.AT_YOUR_STOP, byItself.engine.state?.phase)
        byItself.clock.set(t(11, 54, 30))
        byItself.engine.update()
        assertEquals(RideEndReason.ARRIVED, byItself.engine.state?.endReason)
        assertNull(byItself.engine.arrival)

        val byRider = rig(t(11, 45), answer = false)
        byRider.engine.start(ride)
        byRider.clock.set(t(11, 52, 30))
        byRider.engine.update()
        assertEquals(RidePhase.AT_YOUR_STOP, byRider.engine.state?.phase)
        byRider.engine.end()
        assertEquals(RideEndReason.BY_RIDER, byRider.engine.state?.endReason)
        assertNull(byRider.engine.arrival)
    }

    /** The phone followed the ride, but the rider ended it before their stop. */
    @Test
    fun aRideEndedBeforeItsStopIsNoProof() = runTest {
        val rig = rig(t(11, 20))
        rig.engine.start(ride)
        drive(rig, t(11, 30))
        assertEquals(RidePositionSource.PHONE, rig.engine.state?.source)

        rig.engine.end()

        assertEquals(RidePhase.ENDED, rig.engine.state?.phase)
        assertNull(rig.engine.arrival)
    }

    /** The phone went silent before your stop and the timetable alone placed the arrival: no proof. A fix there is one. */
    @Test
    fun thePhoneNotTheTimetablePlacesTheProof() = runTest {
        val silent = rig(t(11, 45))
        silent.engine.start(ride)
        drive(silent, t(11, 45))
        silent.clock.set(t(11, 53))
        silent.engine.update()
        assertEquals(RidePositionSource.TIMETABLE, silent.engine.state?.source)
        assertEquals(RidePhase.AT_YOUR_STOP, silent.engine.state?.phase)
        silent.clock.set(t(11, 55))
        silent.engine.update()
        assertEquals(RideEndReason.ARRIVED, silent.engine.state?.endReason)
        assertNull(silent.engine.arrival, "Location was allowed, but no fix placed the phone at Clarkson")

        val back = rig(t(11, 45))
        back.engine.start(ride)
        drive(back, t(11, 45))
        back.clock.set(t(11, 53))
        back.engine.update()
        assertEquals(RidePositionSource.TIMETABLE, back.engine.state?.source)
        drive(back, t(11, 53, 20))
        assertEquals(RidePositionSource.PHONE, back.engine.state?.source)
        back.clock.set(t(11, 54, 10))
        back.engine.update()
        assertEquals(RideEndReason.ARRIVED, back.engine.state?.endReason)
        assertEquals(RideArrival("CL", t(11, 54, 10)), back.engine.arrival)
    }

    /** GO's train feed placed the train at your stop while the phone was silent: the train is there, the phone may not be. */
    @Test
    fun anArrivalTheTrainFeedPlacedIsNoProof() = runTest {
        val trains = FakeTrainPositions()
        val rig = rig(t(11, 45), trains = trains)
        rig.engine.start(ride)
        drive(rig, t(11, 45))

        rig.clock.set(t(11, 52, 30))
        val clarkson = assertNotNull(rig.plan.track).stopDistances[5]
        trains.position = TrainPosition(OnBoardFixtures.fix(clarkson, rig.plan).coordinate, rig.clock.now())
        rig.engine.refresh()
        assertEquals(RidePositionSource.TRAIN_FEED, rig.engine.state?.source)
        assertEquals(RidePhase.AT_YOUR_STOP, rig.engine.state?.phase)

        rig.clock.set(t(11, 54, 40))
        rig.engine.update()

        assertEquals(RideEndReason.ARRIVED, rig.engine.state?.endReason)
        assertNull(rig.engine.arrival)
    }

    /** A ride restore brings back long after your stop ends at once, with no location: no proof. */
    @Test
    fun aRideRestoredAsAlreadyOverIsNoProof() = runTest {
        val store = MemoryRideStore()
        val first = rig(t(11, 45), store = store)
        first.engine.start(ride)
        drive(first, t(11, 52))
        assertEquals(RidePhase.AT_YOUR_STOP, first.engine.state?.phase)
        assertNotNull(store.saved)

        val later = rig(t(13, 0), authorized = true, store = store)
        later.engine.restore()

        assertEquals(RidePhase.ENDED, later.engine.state?.phase)
        assertEquals(RideEndReason.ARRIVED, later.engine.state?.endReason)
        assertNull(later.engine.arrival)
    }

    /** Automatic direction does not look while a ride runs, or while one is saved on device and not restored yet. */
    @Test
    fun holdsRideWhileARideRunsAndWhileOneWaitsToBeRestored() = runTest {
        val store = MemoryRideStore()
        val first = rig(t(11, 30), store = store)
        assertFalse(first.engine.holdsRide, "No ride yet")
        first.engine.start(ride)
        assertTrue(first.engine.holdsRide)

        // The system stopped the app and relaunches it: the ride is on device, and the launch's restore has not run yet.
        val relaunched = rig(t(11, 31), authorized = true, store = store)
        assertNull(relaunched.engine.state)
        assertTrue(relaunched.engine.holdsRide, "Saved, not restored yet")
        relaunched.engine.restore()
        assertTrue(relaunched.engine.holdsRide)

        relaunched.engine.end()
        assertFalse(relaunched.engine.holdsRide, "An ended ride is not held")
        assertFalse(rig(t(11, 32), store = store).engine.holdsRide, "Nor kept on device")
    }
}
