package ca.traintimes.app.direction

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.onboard.RideArrival
import ca.traintimes.shared.rules.DirectionReading
import ca.traintimes.shared.rules.DirectionRule
import ca.traintimes.shared.schedule.StationRepository
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Oakville to Union with their places (the iPhone's `DirectionFixtures`). */
private val oakville = Station("OA", "Oakville GO", place = GeoPoint(43.455594, -79.682242))
private val union = Station("UN", "Union Station", place = GeoPoint(43.645195, -79.3806))
private val toUnion = Route(oakville, union, GoNetwork.line("LW")!!.line)
private val start = Instant.parse("2026-12-22T12:40:00Z")
private val clear = DirectionLook.Scene(isActive = true, isInFront = true)

/** One reading at a station, as the phone's own fix. */
private fun at(station: Station, radius: Double = 30.0) = DirectionReading(station.place!!, radius, age = 0.0)

/** The look's reader, fed by hand (the iPhone's `FakeDirectionLocation`). */
class FakeDirectionLocation(
    override var permission: DirectionPermission = DirectionPermission.ALLOWED,
    override var isPrecise: Boolean = true,
) : DirectionLocating {
    var started = 0
    private var onReading: ((DirectionReading) -> Unit)? = null

    override suspend fun requestWhenInUse(): Boolean {
        permission = DirectionPermission.ALLOWED
        return true
    }

    override fun start(onReading: (DirectionReading) -> Unit) {
        started += 1
        this.onReading = onReading
    }

    override fun stop() {
        onReading = null
    }

    fun send(reading: DirectionReading) = onReading?.invoke(reading)
}

/** Schedule as the look turns it (the iPhone's `FakeRouteTurning`): [gate] holds the other direction's trains. */
class FakeRouteTurning(override var route: Route?) : RouteTurning {
    override var isToday = true
    override var nextTrain: Departure? = null
    val kinds = mutableListOf<RouteTurnKind>()
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun turn(kind: RouteTurnKind, stillMay: () -> Boolean): Boolean {
        gate?.await()
        val shown = route ?: return false
        if (!stillMay()) return false
        kinds += kind
        route = Route(shown.to, shown.from, shown.line)
        return true
    }
}

private class FakeRide(override var holdsRide: Boolean = false, override var arrival: RideArrival? = null) : DirectionRideSource

private object Stations : StationRepository {
    override suspend fun stations() = listOf(oakville, union)

    override suspend fun route(from: Station, to: Station) = Route(from, to, toUnion.line)
}

@OptIn(ExperimentalCoroutinesApi::class)
class DirectionLookTest {
    private val analytics = RecordingAnalytics.install()

    @After
    fun tearDown() = Analytics.reset()

    private class Rig(val look: DirectionLook, val location: FakeDirectionLocation, val turning: FakeRouteTurning, val store: DirectionStore, val haptics: FakeHaptics)

    /** The look on Oakville to Union at 7:40 AM, the clock on the test's virtual time; the sheet seen unless [meetsIntro]. */
    private fun TestScope.rig(
        store: DirectionStore = DirectionStore(null),
        meetsIntro: Boolean = false,
        ride: DirectionRideSource? = null,
        location: FakeDirectionLocation = FakeDirectionLocation(),
    ): Rig {
        if (!meetsIntro) store.introSeen = true
        val turning = FakeRouteTurning(toUnion)
        val haptics = FakeHaptics()
        val clock = AppClock { start + testScheduler.currentTime.milliseconds }
        val look = DirectionLook(turning, location, Stations, store, clock, scope = backgroundScope, ride = ride, playsSplash = false)
        look.haptics = haptics
        return Rig(look, location, turning, store, haptics)
    }

    @Test
    fun aClearReadingAtTheOtherStationTurnsTheRouteByItselfThenSaysSo() = runTest {
        val rig = rig()
        rig.look.update(clear)
        runCurrent()
        rig.location.send(at(union))
        runCurrent()
        assertEquals(listOf(RouteTurnKind.BY_ITSELF), rig.turning.kinds)
        assertEquals("UN", rig.turning.route?.from?.id)
        assertEquals(DirectionRule.Outcome.Turn, rig.look.lastLook?.outcome)
        assertNull(rig.look.capsule.shown.value)
        advanceTimeBy(1_001)
        assertEquals(DirectionCapsule.Kind.Turned("Union"), rig.look.capsule.shown.value?.kind)
        // No haptic and no event for a turn the rider did not cause (D116).
        assertTrue(rig.haptics.played.isEmpty())
        assertTrue(analytics.events.isEmpty())
        assertEquals(1, rig.store.turnsCounted)
    }

    @Test
    fun atTheCloserStationNothingTurns() = runTest {
        val rig = rig()
        rig.look.update(clear)
        runCurrent()
        rig.location.send(at(oakville))
        runCurrent()
        assertTrue(rig.turning.kinds.isEmpty())
        assertEquals(DirectionRule.Outcome.Nothing(DirectionRule.Reason.ALREADY_CLOSER), rig.look.lastLook?.outcome)
    }

    @Test
    fun anAnswerAfterTheFirstSecondAsksAndSwitchTurns() = runTest {
        val rig = rig()
        rig.look.update(clear)
        runCurrent()
        advanceTimeBy(1_500)
        rig.location.send(at(union))
        runCurrent()
        assertTrue(rig.turning.kinds.isEmpty())
        assertEquals(DirectionCapsule.Kind.Asks("Union"), rig.look.capsule.shown.value?.kind)
        rig.look.switchRoute()
        runCurrent()
        assertEquals(listOf(RouteTurnKind.SWITCHED), rig.turning.kinds)
        assertEquals(listOf(HapticFeel.TAP to 310L), rig.haptics.played)
        assertNull(rig.look.capsule.shown.value)
    }

    @Test
    fun aTouchBeforeTheAnswerMakesItAsk() = runTest {
        val rig = rig()
        rig.look.update(clear)
        runCurrent()
        rig.look.touched()
        rig.location.send(at(union))
        runCurrent()
        assertTrue(rig.turning.kinds.isEmpty())
        assertEquals(DirectionRule.Outcome.Ask, rig.look.lastLook?.outcome)
    }

    @Test
    fun trainsThatComeLateAsk() = runTest {
        val rig = rig()
        rig.turning.gate = CompletableDeferred()
        rig.look.update(clear)
        runCurrent()
        rig.location.send(at(union))
        runCurrent()
        advanceTimeBy(1_001)
        assertEquals(DirectionCapsule.Kind.Asks("Union"), rig.look.capsule.shown.value?.kind)
        rig.turning.gate?.complete(Unit)
        runCurrent()
        assertTrue(rig.turning.kinds.isEmpty())
        assertEquals("OA", rig.turning.route?.from?.id)
    }

    @Test
    fun undoTurnsBackAndHoldsTheRouteForAnHour() = runTest {
        val rig = rig()
        rig.look.update(clear)
        runCurrent()
        rig.location.send(at(union))
        runCurrent()
        advanceTimeBy(1_001)
        rig.look.undo()
        runCurrent()
        assertEquals(listOf(RouteTurnKind.BY_ITSELF, RouteTurnKind.UNDONE), rig.turning.kinds)
        assertEquals(DirectionCapsule.Kind.Kept, rig.look.capsule.shown.value?.kind)
        assertEquals(listOf(HapticFeel.TAP to 0L), rig.haptics.played)
        // The next visit inside the hour does not look.
        rig.look.wentToBackground()
        advanceTimeBy(2.minutes)
        assertFalse(rig.look.cameBack())
        assertEquals(DirectionRule.Outcome.Nothing(DirectionRule.Reason.UNDONE), rig.look.lastLook?.outcome)
        assertEquals(1, rig.location.started)
    }

    @Test
    fun aRouteChosenByHandHoldsUntilTenMinutesOutOfView() = runTest {
        val rig = rig()
        rig.look.chose(toUnion, RouteChoice.BY_HAND)
        rig.look.wentToBackground()
        advanceTimeBy(5.minutes)
        assertFalse(rig.look.cameBack(clear))
        assertEquals(DirectionRule.Outcome.Nothing(DirectionRule.Reason.CHOSEN_BY_HAND), rig.look.lastLook?.outcome)
        assertEquals(0, rig.location.started)
        rig.look.wentToBackground()
        advanceTimeBy(11.minutes)
        val back = async { rig.look.cameBack(clear) }
        runCurrent()
        assertEquals(1, rig.location.started)
        rig.location.send(at(union))
        runCurrent()
        // The visit's arrival is the turn's own.
        assertTrue(back.await())
        assertEquals(listOf(RouteTurnKind.BY_ITSELF), rig.turning.kinds)
    }

    @Test
    fun comingBackWaitsForTheLookAtMostTheFirstSecond() = runTest {
        val rig = rig()
        rig.look.update(clear)
        runCurrent()
        rig.location.send(at(oakville))
        runCurrent()
        rig.look.wentToBackground()
        advanceTimeBy(1.minutes)
        val back = async { rig.look.cameBack() }
        runCurrent()
        assertFalse(back.isCompleted)
        advanceTimeBy(1_001)
        assertFalse(back.await())
    }

    @Test
    fun theCapsuleSaysSoOnTheFirstEightTurnsOnly() = runTest {
        val store = DirectionStore(null)
        repeat(8) { store.countTurn() }
        val rig = rig(store)
        rig.look.update(clear)
        runCurrent()
        rig.location.send(at(union))
        runCurrent()
        advanceTimeBy(2_000)
        assertEquals(listOf(RouteTurnKind.BY_ITSELF), rig.turning.kinds)
        assertNull(rig.look.capsule.shown.value)
    }

    @Test
    fun theFirstTurnEarnsAutoThenBringsTheSheetAndGotItShowsTheCapsule() = runTest {
        val rig = rig(meetsIntro = true)
        rig.look.update(clear)
        runCurrent()
        rig.location.send(at(union))
        runCurrent()
        assertFalse(rig.look.showsMark.value)
        assertTrue(rig.look.awaitsIntro)
        // AUTO lands 300 ms after the names rest (690 ms), the sheet 250 ms after it.
        advanceTimeBy(700)
        assertTrue(rig.look.showsMark.value)
        assertEquals(1, rig.look.markPops.value)
        assertNull(rig.look.intro.value)
        advanceTimeBy(250)
        val intro = rig.look.intro.value
        assertNotNull(intro)
        assertEquals("Union", intro?.near)
        assertEquals("Oakville", intro?.far)
        assertEquals(32, intro?.farKm)
        assertNull(rig.look.capsule.shown.value)
        rig.look.closeIntro(gotIt = true)
        assertNull(rig.look.intro.value)
        assertTrue(rig.store.introSeen)
        assertEquals(DirectionCapsule.Kind.Turned("Union"), rig.look.capsule.shown.value?.kind)
        assertEquals(listOf(HapticFeel.TAP to 0L), rig.haptics.played)
        assertEquals(listOf("feature_intro_opened", "feature_intro_closed"), analytics.events.map { it.name })
        assertEquals("first_turn", analytics.events[0].properties["source"])
        assertEquals("got_it", analytics.events[1].properties["outcome"])
    }

    @Test
    fun aTouchBeforeTheSheetRisesShowsTheCapsuleAndKeepsTheSheetForNextTime() = runTest {
        val rig = rig(meetsIntro = true)
        rig.look.update(clear)
        runCurrent()
        rig.location.send(at(union))
        runCurrent()
        advanceTimeBy(400)
        rig.look.touched()
        advanceTimeBy(2_000)
        assertNull(rig.look.intro.value)
        assertFalse(rig.store.introSeen)
        assertEquals(DirectionCapsule.Kind.Turned("Union"), rig.look.capsule.shown.value?.kind)
    }

    @Test
    fun aRideThatEndedAtYourStopTurnsTheRouteWithNoReading() = runTest {
        val ride = FakeRide(arrival = RideArrival("UN", start))
        val rig = rig(ride = ride)
        rig.look.update(clear)
        runCurrent()
        assertEquals(listOf(RouteTurnKind.BY_ITSELF), rig.turning.kinds)
        assertEquals(0, rig.location.started)
    }

    @Test
    fun offOrWithoutPreciseLocationThereIsNoLook() = runTest {
        val store = DirectionStore(null).apply { isOff = true }
        val off = rig(store)
        off.look.update(clear)
        runCurrent()
        assertEquals(DirectionRule.Outcome.Nothing(DirectionRule.Reason.OFF), off.look.lastLook?.outcome)
        val coarse = rig(location = FakeDirectionLocation(isPrecise = false))
        coarse.look.update(clear)
        runCurrent()
        assertEquals(0, off.location.started + coarse.location.started)
        assertFalse(coarse.look.isOn)
    }

    @Test
    fun somethingOverScheduleWaitsAndARideHoldsTheLook() = runTest {
        val rig = rig(ride = FakeRide(holdsRide = true))
        rig.look.update(clear.copy(isBusy = true))
        runCurrent()
        assertEquals(0, rig.location.started)
        rig.look.update(clear)
        runCurrent()
        assertEquals(DirectionRule.Outcome.Nothing(DirectionRule.Reason.RIDING), rig.look.lastLook?.outcome)
        assertEquals(0, rig.location.started)
    }

    @Test
    fun swapAutoSaysWhetherAutoHeld() = runTest {
        val rig = rig()
        assertEquals("on", rig.look.swapAuto)
        rig.look.chose(toUnion, RouteChoice.BY_HAND)
        assertEquals("held", rig.look.swapAuto)
        rig.store.isOff = true
        assertEquals("off", rig.look.swapAuto)
    }
}
