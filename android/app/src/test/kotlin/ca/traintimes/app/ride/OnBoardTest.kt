package ca.traintimes.app.ride

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.autoride.AutoRideStore
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.RideFixtures
import ca.traintimes.app.wrongtrain.WrongTrain
import ca.traintimes.app.wrongtrain.WrongTrainStore
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.DemoAutoRide
import ca.traintimes.shared.onboard.DemoRide
import ca.traintimes.shared.onboard.RideCardContent
import ca.traintimes.shared.onboard.RidePhase
import ca.traintimes.shared.onboard.WrongTrainSurface
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

/**
 * TT-314: the demo ride plays end to end through the app's presenter on virtual time (Settings › Testing › Demo ride):
 * the screen follows the train from 5:32 PM to your stop, the card follows it, the feels play while the screen shows, the
 * wish comes 5 s after your stop, the ride ends 2 min after it, and the events go once. With Arrives late the money back
 * strip is due at the next arrival (D155).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnBoardTest {
    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun theDemoRidePlaysEndToEnd() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, late = false)
        rig.onBoard.playDemo()
        runCurrent()
        assertEquals(1, rig.onBoard.openRequest.value)
        rig.onBoard.willOpenByItself()
        rig.onBoard.screenOpened()
        val phases = mutableListOf<RidePhase>()
        var wishSeen = false
        repeat(200) {
            advanceTimeBy(1_000)
            runCurrent()
            val active = rig.onBoard.active.value ?: return@repeat
            if (phases.lastOrNull() != active.state.phase) phases += active.state.phase
            if (active.wish != null) wishSeen = true
        }
        assertEquals(
            listOf(RidePhase.RIDING, RidePhase.AT_STATION, RidePhase.YOUR_STOP_NEXT, RidePhase.ARRIVING, RidePhase.AT_YOUR_STOP),
            phases.distinct(),
        )
        assertTrue(wishSeen)
        assertNull(rig.onBoard.active.value)
        // The card followed the ride and went with it; the app was on screen, so the arriving feels played instead.
        assertTrue(rig.card.shown.isNotEmpty())
        assertEquals(1, rig.card.ended)
        assertEquals(0, rig.card.yourStopNext)
        val feels = rig.haptics.played.map { it.first }
        // From 5:32 PM the demo passes Port Credit only, the stop before yours: a Tap, no Tick.
        assertEquals(1, feels.count { it == HapticFeel.TAP })
        assertTrue(HapticFeel.ARRIVING in feels)
        assertTrue(HapticFeel.DONE in feels)
        val names = analytics.events.map { it.name }
        assertEquals(1, names.count { it == "ride_started" })
        assertEquals(1, names.count { it == "ride_ended" })
        assertEquals(1, names.count { it == "arrival_wish_shown" })
        val started = analytics.events.first { it.name == "ride_started" }.properties
        assertEquals("on_board", started["source"])
        assertEquals(true, started["demo"])
        val ended = analytics.events.first { it.name == "ride_ended" }.properties
        assertEquals("arrived", ended["reason"])
        assertEquals(true, ended["at_stop"])
        assertEquals(1, ended["opens"])
        assertEquals(1, ended["auto_opens"])
        assertEquals("auto", analytics.events.first { it.name == "arrival_wish_closed" }.properties["close"])
        // An on-time ride leaves no money back strip.
        rig.lateRides.arrived()
        assertNull(rig.lateRides.shown)
    }

    @Test
    fun aRideOffScreenSendsYourStopIsNextAndPlaysNothing() = runTest {
        val rig = Rig(this, late = false, onScreen = false)
        rig.onBoard.playDemo()
        repeat(200) {
            advanceTimeBy(1_000)
            runCurrent()
        }
        assertEquals(1, rig.card.yourStopNext)
        assertTrue(rig.haptics.played.isEmpty())
    }

    @Test
    fun endRideEndsItByTheRider() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, late = false)
        rig.onBoard.playDemo()
        advanceTimeBy(5_000)
        runCurrent()
        assertNotNull(rig.onBoard.active.value)
        rig.onBoard.end()
        runCurrent()
        assertNull(rig.onBoard.active.value)
        assertEquals("by_rider", analytics.events.first { it.name == "ride_ended" }.properties["reason"])
        assertEquals(false, analytics.events.first { it.name == "ride_ended" }.properties["at_stop"])
    }

    @Test
    fun aLateDemoRideShowsTheMoneyBackStripAtTheNextArrival() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, late = true)
        rig.onBoard.playDemo()
        repeat(200) {
            advanceTimeBy(1_000)
            runCurrent()
        }
        assertNull(rig.onBoard.active.value)
        assertNull(rig.lateRides.shown)
        assertTrue(analytics.events.any { it.name == "late_ride_noted" })
        rig.lateRides.arrived()
        val shown = requireNotNull(rig.lateRides.shown)
        assertEquals(18, shown.minutesLate)
        rig.lateRides.seeHow()
        assertTrue(rig.lateRides.state.value.sheetOpen)
        rig.lateRides.closeSheet()
        assertFalse(rig.lateRides.state.value.sheetOpen)
    }

    @Test
    fun theAutomaticRideDemoBoardsAndNotOnItCountsNothing() = runTest {
        val analytics = RecordingAnalytics.install()
        val store = AutoRideStore(MemoryPreferences())
        val rig = Rig(this, late = false, autoRideStore = store)
        rig.onBoard.playAutoRideDemo(DemoAutoRide.BOARDS)
        runCurrent()
        assertNull(rig.onBoard.active.value)
        // The train leaves 12 s after Play (5:16 PM at 10x); the phone leaves with it and the ride starts by itself.
        var seconds = 0
        while (rig.onBoard.active.value == null && seconds < 60) {
            advanceTimeBy(1_000)
            runCurrent()
            seconds += 1
        }
        val active = requireNotNull(rig.onBoard.active.value)
        assertTrue(active.isUndoable)
        assertEquals(1, rig.onBoard.openRequest.value)
        assertTrue(store.stripDue)
        assertEquals(AutoRideCheck.Outcome.STARTED, rig.onBoard.demoAutoRideCheck.value?.outcome)
        val started = analytics.events.single { it.name == "ride_started" }.properties
        assertEquals("auto", started["source"])
        assertEquals(true, started["demo"])
        // Not on it ends the demo's ride and counts nothing toward turning it off.
        rig.onBoard.notOnIt()
        runCurrent()
        assertNull(rig.onBoard.active.value)
        assertEquals("not_on_it", analytics.events.single { it.name == "ride_ended" }.properties["reason"])
        assertFalse(store.isOff)
        assertFalse(store.recordNotOnIt(Instant.parse("2026-12-22T15:10:00Z")))
    }

    @Test
    fun theAutomaticRideDemoStaysStartsNoRide() = runTest {
        val rig = Rig(this, late = false)
        rig.onBoard.playAutoRideDemo(DemoAutoRide.STAYS)
        repeat(60) {
            advanceTimeBy(1_000)
            runCurrent()
        }
        assertNull(rig.onBoard.active.value)
        assertEquals(AutoRideCheck.Outcome.NOT_ON_BOARD, rig.onBoard.demoAutoRideCheck.value?.outcome)
    }

    @Test
    fun theWrongTrainDemoWarnsTenSecondsInAndTrainsFromEndsTheRide() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, late = false, wrongTrain = true)
        rig.onBoard.playDemo()
        runCurrent()
        val start = requireNotNull(rig.onBoard.active.value)
        // The wrong train demo leaves Union at 5:13 PM.
        assertEquals(DemoRide.WRONG_TRAIN_START_SECONDS.toLong(), start.now.secondsIntoToronto())
        advanceTimeBy(9_000)
        runCurrent()
        assertNull(rig.onBoard.wrongTrainWarning.value)
        advanceTimeBy(1_000)
        runCurrent()
        val warning = requireNotNull(rig.onBoard.wrongTrainWarning.value)
        assertTrue(warning.isDemo)
        // The ride screen's hero gives way to the warning; Alarm played once with the app on screen.
        val details = requireNotNull(requireNotNull(rig.onBoard.active.value).details(RideFixtures.formatter))
        assertEquals("Doesn’t stop at Clarkson", details.wrongTrain?.reason)
        assertEquals("Trains from Oakville", details.wrongTrain?.trains)
        assertEquals(1, rig.haptics.played.count { it.first == HapticFeel.ALARM })
        assertEquals("app", analytics.events.single { it.name == "wrong_train_warned" }.properties["shown"])
        // "Trains from Oakville" on Schedule's strip: Tap, the ride ends as wrong_train, Schedule asks for the way back.
        rig.onBoard.wrongTrainTrains()
        runCurrent()
        assertNull(rig.onBoard.active.value)
        assertNull(rig.onBoard.wrongTrainWarning.value)
        assertEquals("wrong_train", analytics.events.single { it.name == "ride_ended" }.properties["reason"])
        assertEquals("OA", rig.wrongTrain?.routeRequest?.value?.nextStopId)
        assertEquals("trains", analytics.events.single { it.name == "wrong_train_answered" }.properties["answer"])
    }

    @Test
    fun imFineOnTheDemoKeepsTheRideGoing() = runTest {
        val rig = Rig(this, late = false, wrongTrain = true)
        rig.onBoard.playDemo()
        advanceTimeBy(10_500)
        runCurrent()
        assertNotNull(rig.onBoard.wrongTrainWarning.value)
        rig.onBoard.wrongTrainFine(WrongTrainSurface.RIDE)
        runCurrent()
        assertNull(rig.onBoard.wrongTrainWarning.value)
        val active = requireNotNull(rig.onBoard.active.value)
        assertNull(active.details(RideFixtures.formatter)?.wrongTrain)
        // End ride after an answer ends the ride only.
        rig.onBoard.end()
        runCurrent()
        assertNull(rig.onBoard.active.value)
    }

    @Test
    fun endRideUnderTheWarningAnswersItAsEndRide() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, late = false, wrongTrain = true)
        rig.onBoard.playDemo()
        advanceTimeBy(10_500)
        runCurrent()
        rig.onBoard.end()
        runCurrent()
        assertNull(rig.onBoard.wrongTrainWarning.value)
        assertEquals("end_ride", analytics.events.single { it.name == "wrong_train_answered" }.properties["answer"])
        assertEquals("by_rider", analytics.events.single { it.name == "ride_ended" }.properties["reason"])
    }

    /** OnBoard on a clock that reads the test's virtual time, ticking each second. */
    private class Rig(scope: TestScope, late: Boolean, onScreen: Boolean = true, autoRideStore: AutoRideStore? = null, wrongTrain: Boolean = false) {
        val clock = AppClock { Instant.parse("2026-12-22T15:00:00Z") + scope.testScheduler.currentTime.milliseconds }
        val haptics = FakeHaptics()
        val card = FakeCard()
        val lateRides = LateRides(MemoryPreferences(), clock, demoCounts = { late })
        val wrongTrain = if (wrongTrain) WrongTrain(null, null, WrongTrainStore(null), clock, scope.backgroundScope, isActive = { onScreen }) else null
        val onBoard = OnBoard(
            app = null,
            clock = clock,
            scope = scope.backgroundScope,
            haptics = haptics,
            lateRides = lateRides,
            card = card,
            onScreen = { onScreen },
            wishIndex = { 0 },
            demoLate = { late },
            autoRideStore = autoRideStore,
            wrongTrain = this.wrongTrain,
            demoWrongTrain = { wrongTrain },
        ).also { onBoard ->
            this.wrongTrain?.haptics = haptics
            this.wrongTrain?.endRide = onBoard::endWrongTrain
        }
    }

    /** Seconds since Toronto's midnight. */
    private fun Instant.secondsIntoToronto(): Long =
        java.time.Instant.ofEpochMilli(toEpochMilliseconds()).atZone(java.time.ZoneId.of("America/Toronto")).toLocalTime().toSecondOfDay().toLong()

    private class FakeCard : RideCardSurface {
        val shown = mutableListOf<RideCardContent>()
        var yourStopNext = 0
        var ended = 0

        override fun show(key: TripKey, content: RideCardContent) {
            shown += content
        }

        override fun yourStopIsNext(key: TripKey) {
            yourStopNext += 1
        }

        override fun end() {
            ended += 1
        }
    }
}
