package ca.traintimes.app.wrongtrain

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.onboard.DemoRide
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.WrongTrainRouteRequest
import ca.traintimes.shared.onboard.WrongTrainSource
import ca.traintimes.shared.onboard.WrongTrainSurface
import ca.traintimes.shared.onboard.WrongTrainWarning
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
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
 * TT-317: the wrong train warning's presenter (the iPhone's `WrongTrainTests`, D127). With the app on screen Alarm plays once
 * and the card changes silently; off screen the ride's card alerts five times 1.5 s apart; with no card one notification
 * goes. Each answer, the expiry and a withdrawal end it once, give the card back and report it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WrongTrainTest {
    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun onScreenPlaysAlarmOnceAndChangesTheCardSilently() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, active = true)
        rig.presenter.raise(rig.warning(), rig.now())
        runCurrent()
        assertEquals(listOf(HapticFeel.ALARM), rig.haptics.played.map { it.first })
        assertEquals(listOf(false), rig.card.shows.map { it.alerts })
        assertTrue(rig.notifier.posted.isEmpty())
        val warned = analytics.events.single { it.name == "wrong_train_warned" }.properties
        assertEquals("app", warned["shown"])
        assertEquals("skips_stop", warned["reason"])
        assertEquals("on_board", warned["source"])
        assertEquals(false, warned["demo"])
        assertNotNull(rig.presenter.warnings.value)
    }

    @Test
    fun offScreenTheCardAlertsFiveTimesApart() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, active = false)
        rig.presenter.raise(rig.warning(), rig.now())
        runCurrent()
        assertEquals(1, rig.card.shows.size)
        advanceTimeBy(1_499)
        runCurrent()
        assertEquals(1, rig.card.shows.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, rig.card.shows.size)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(List(5) { true }, rig.card.shows.map { it.alerts })
        assertTrue(rig.card.shows.all { it.warning != null && it.body == "Doesn’t stop at Clarkson. Next stop Oakville, 5:35 PM." })
        assertTrue(rig.haptics.played.isEmpty())
        assertEquals("card", analytics.events.single { it.name == "wrong_train_warned" }.properties["shown"])
    }

    @Test
    fun anAnswerStopsTheBeatsStillToCome() = runTest {
        val rig = Rig(this, active = false)
        rig.presenter.raise(rig.warning(), rig.now())
        advanceTimeBy(1_600)
        runCurrent()
        rig.presenter.fine(WrongTrainSurface.CARD)
        advanceTimeBy(10_000)
        runCurrent()
        // Two beats, then the card given back.
        assertEquals(listOf(true, true), rig.card.shows.filter { it.warning != null }.map { it.alerts })
        assertNull(rig.card.shows.last().warning)
    }

    @Test
    fun withNoCardOneNotificationGoes() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, active = false, cardShows = false)
        rig.presenter.raise(rig.warning(), rig.now())
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(1, rig.notifier.posted.size)
        assertEquals("notification", analytics.events.single { it.name == "wrong_train_warned" }.properties["shown"])
        rig.presenter.withdraw()
        assertEquals(1, rig.notifier.removed)
    }

    @Test
    fun imFineKeepsTheTrainQuietForTheDay() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, active = true)
        val warning = rig.warning()
        rig.presenter.raise(warning, rig.now())
        advanceTimeBy(4_000)
        runCurrent()
        rig.presenter.fine(WrongTrainSurface.RIDE)
        assertNull(rig.presenter.warning)
        assertNull(rig.card.shows.last().warning)
        assertTrue(rig.store.isFine(warning.ride))
        val answered = analytics.events.single { it.name == "wrong_train_answered" }.properties
        assertEquals("fine", answered["answer"])
        assertEquals("ride", answered["surface"])
        assertEquals(4, answered["seconds"])
        // A ride already answered is not warned again today, and nothing ended or was declined.
        assertNull(rig.presenter.raise(warning, rig.now()))
        assertTrue(rig.ended.isEmpty())
        assertTrue(rig.declined.isEmpty())
    }

    @Test
    fun trainsFromEndsTheRideAndAsksForTheWayBack() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, active = true)
        val warning = rig.warning()
        rig.presenter.raise(warning, rig.now())
        runCurrent()
        rig.presenter.trains(WrongTrainSurface.SCHEDULE)
        assertEquals(listOf(warning.ride), rig.ended)
        val request = assertNotNullValue(rig.presenter.routeRequest.value)
        assertEquals(WrongTrainRouteRequest("OA", "CL", "UN", request.id), request)
        rig.presenter.routeHandled(request)
        assertNull(rig.presenter.routeRequest.value)
        val answered = analytics.events.single { it.name == "wrong_train_answered" }.properties
        assertEquals("trains", answered["answer"])
        assertEquals("schedule", answered["surface"])
        assertTrue(rig.declined.isEmpty())
    }

    @Test
    fun withNoAnswerTheWarningAndTheRideEndAtItsExpiry() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, active = true)
        val warning = rig.warning()
        // Raised 2 min before its expiry on an engine running six times as fast: 20 s of real time.
        rig.presenter.raise(warning, warning.expires.minus(120.seconds), rate = 6.0)
        advanceTimeBy(19_000)
        runCurrent()
        assertNotNull(rig.presenter.warning)
        advanceTimeBy(1_001)
        runCurrent()
        assertNull(rig.presenter.warning)
        assertEquals(listOf(warning.ride), rig.ended)
        val answered = analytics.events.single { it.name == "wrong_train_answered" }.properties
        assertEquals("expired", answered["answer"])
        assertFalse(answered.containsKey("surface"))
    }

    @Test
    fun aWarningWithNoRideHandsTheCardOffAndAnAnswerDeclinesTheTrain() = runTest {
        val rig = Rig(this, active = true)
        val warning = rig.warning(source = WrongTrainSource.ALERT)
        rig.presenter.raise(warning, rig.now())
        assertEquals(listOf(warning.ride), rig.handedOff)
        rig.presenter.fine(WrongTrainSurface.RIDE)
        assertEquals(listOf(warning.ride), rig.declined)
    }

    @Test
    fun aWithdrawalDeclinesNothing() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, active = true)
        rig.presenter.raise(rig.warning(source = WrongTrainSource.ALERT), rig.now())
        rig.presenter.withdraw()
        assertNull(rig.presenter.warning)
        assertTrue(rig.declined.isEmpty())
        assertTrue(rig.ended.isEmpty())
        assertEquals("withdrawn", analytics.events.single { it.name == "wrong_train_answered" }.properties["answer"])
    }

    @Test
    fun theCardsFineActionAnswersByTheTrainsIds() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, active = false)
        val warning = rig.warning()
        rig.presenter.raise(warning, rig.now())
        runCurrent()
        rig.presenter.fine(warning.ride, WrongTrainSurface.CARD)
        assertNull(rig.presenter.warning)
        assertEquals("card", analytics.events.single { it.name == "wrong_train_answered" }.properties["surface"])
    }

    @Test
    fun theDemosImFineLastsForItsRideOnly() = runTest {
        val rig = Rig(this, active = true)
        val warning = DemoRide.wrongTrainWarning(DemoRide.ride(rig.day))
        rig.presenter.raise(warning, rig.now())
        rig.presenter.fine(WrongTrainSurface.RIDE)
        assertFalse(rig.store.isFine(warning.ride))
        assertNull(rig.presenter.raise(warning, rig.now()))
        rig.presenter.demoEnded()
        rig.presenter.followDemo(DemoRide.engine(rig.day, rig.clock, scope = null, tickIntervalMs = null, fixIntervalMs = null, lateBySeconds = 0.0))
        assertNotNull(rig.presenter.raise(warning, rig.now()))
        rig.presenter.demoEnded()
        assertNull(rig.presenter.warning)
    }

    private fun <T> assertNotNullValue(value: T?): T = requireNotNull(value)

    private class Rig(scope: TestScope, active: Boolean, cardShows: Boolean = true) {
        val day = ServiceDay(2026, 12, 22)
        val clock = AppClock { day.gtfsTime(17 * 3600 + 20 * 60) + scope.testScheduler.currentTime.milliseconds }
        val haptics = FakeHaptics()
        val card = FakeCard(cardShows)
        val notifier = FakeNotifier()
        val store = WrongTrainStore(null)
        val ended = mutableListOf<Ride>()
        val declined = mutableListOf<Ride>()
        val handedOff = mutableListOf<Ride>()
        val presenter = WrongTrain(card, notifier, store, clock, scope.backgroundScope, isActive = { active }).also { presenter ->
            presenter.haptics = haptics
            presenter.endRide = { ended += it; true }
            presenter.decline = { declined += it }
            presenter.handOff = { handedOff += it }
        }

        fun now(): Instant = clock.now()

        /** The demo's warning on a real train of the same day. */
        fun warning(source: WrongTrainSource = WrongTrainSource.ON_BOARD): WrongTrainWarning =
            DemoRide.wrongTrainWarning(Ride(TripKey(day, "20261222-LW-1913"), "UN", "CL")).copy(source = source, isDemo = false)
    }

    private class FakeCard(private val available: Boolean) : WrongTrainShowing {
        class Show(val warning: WrongTrainWarning?, val body: String, val alerts: Boolean)

        val shows = mutableListOf<Show>()

        override fun showWrong(ride: Ride, warning: WrongTrainWarning?, body: String, alerts: Boolean): Boolean {
            if (!available) return false
            this.shows += Show(warning, body, alerts)
            return true
        }
    }

    private class FakeNotifier : WrongTrainNotifying {
        val posted = mutableListOf<WrongTrainWarning>()
        var removed = 0

        override fun post(warning: WrongTrainWarning, body: String) {
            posted += warning
        }

        override fun remove() {
            removed += 1
        }
    }
}
