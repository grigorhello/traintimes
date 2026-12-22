package ca.traintimes.app.autoride

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.support.EVENING
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.alerts.ActivityReport
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.AutoRideDemo
import ca.traintimes.shared.onboard.DemoAutoRide
import ca.traintimes.shared.onboard.DemoAutoRideLocation
import ca.traintimes.shared.onboard.DemoDeparture
import ca.traintimes.shared.onboard.DemoRideData
import ca.traintimes.shared.onboard.DemoTrainPositions
import ca.traintimes.shared.onboard.NoTrainPositions
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RideEngine
import ca.traintimes.shared.onboard.RideStartSource
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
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
 * TT-316 (D120, D177): the automatic ride's watch, on the Testing demo's train (the iPhone's `AutoRideDemoTests`) and on
 * the app's engine with the hold, the gates and the hand-off. Time moves by hand: each second a fix every 2 s and a look
 * every 15 s, as on the demo's 10x clock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutoRideWatchTest {
    @After
    fun tearDown() = Analytics.reset()

    private val day = ServiceDay.calendarDayContaining(EVENING.now())
    private val departs = day.gtfsTime(DemoDeparture.DEPARTURE_SECONDS).plusSeconds(DemoDeparture.DELAY_MINUTES * 60.0)

    @Test
    fun theDemoTrainLeavesThreeMinutesLate() {
        val plan = AutoRideDemo.plan(day)
        assertEquals(day.gtfsTime(17 * 3600 + 16 * 60), plan.stops.first().departure)
        assertEquals(day.gtfsTime(17 * 3600 + 46 * 60), plan.stops.last().arrival)
        assertNotNull(plan.track)
    }

    @Test
    fun boardsStartsTheRideByItself() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = DemoRig(this, DemoAutoRide.BOARDS)
        rig.play()
        assertEquals(1, rig.starts)
        val check = rig.watch.lastCheck.value
        assertEquals(AutoRideCheck.Outcome.STARTED, check?.outcome)
        assertTrue("${check?.secondsAfter}", check?.secondsAfter in 45..150)
        val started = analytics.events.single { it.name == "ride_started" }.properties
        assertEquals("auto", started["source"])
        assertEquals(true, started["demo"])
        assertEquals("started", analytics.events.single { it.name == "auto_ride_checked" }.properties["outcome"])
        assertFalse(rig.location.isUpdating)
    }

    @Test
    fun staysIsNotOnBoard() = runTest {
        val rig = DemoRig(this, DemoAutoRide.STAYS)
        rig.play()
        assertEquals(0, rig.starts)
        assertEquals(AutoRideCheck.Outcome.NOT_ON_BOARD, rig.watch.lastCheck.value?.outcome)
    }

    @Test
    fun noFeedCannotTell() = runTest {
        val rig = DemoRig(this, DemoAutoRide.NO_FEED)
        rig.play()
        assertEquals(0, rig.starts)
        val check = rig.watch.lastCheck.value
        assertEquals(AutoRideCheck.Outcome.UNSURE, check?.outcome)
        assertEquals(AutoRideCheck.Reason.NO_FEED, check?.reason)
        assertEquals(180, check?.secondsAfter)
    }

    @Test
    fun theDemoPhone() = runTest {
        val boards = DemoRig(this, DemoAutoRide.BOARDS)
        boards.now = departs.plusSeconds(10.0)
        assertNull(boards.location.fix())
        val stays = DemoRig(this, DemoAutoRide.STAYS)
        stays.now = departs.plusSeconds(10.0)
        assertEquals(true, stays.location.fix()?.isStationary)
        val noFeed = DemoRig(this, DemoAutoRide.NO_FEED)
        noFeed.now = departs.plusSeconds(60.0)
        assertNotNull(noFeed.location.fix())
    }

    // The app's watch

    @Test
    fun aGateArmsNothingAndCountsOnce() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = AppRig(this, startAt = departs.plusSeconds(-10 * 60.0))
        rig.store.isOff = true
        rig.watch.consider(listOf(rig.candidate()))
        rig.watch.consider(listOf(rig.candidate()))
        assertNull(rig.watch.watching.value)
        assertEquals(AutoRideCheck.Outcome.NOT_ARMED, rig.watch.lastCheck.value?.outcome)
        assertEquals(1, analytics.events.count { it.name == "auto_ride_checked" })
        assertEquals("not_armed", analytics.events.single { it.name == "auto_ride_checked" }.properties["outcome"])
    }

    @Test
    fun outsideItsWindowItIsNotConsidered() = runTest {
        val rig = AppRig(this, startAt = departs.plusSeconds(-40 * 60.0))
        rig.watch.consider(listOf(rig.candidate()))
        assertNull(rig.watch.watching.value)
        assertNull(rig.watch.lastCheck.value)
    }

    @Test
    fun theHoldGoesTwoMinutesBeforeWithNoCard() = runTest {
        val rig = AppRig(this, startAt = departs.plusSeconds(-10 * 60.0))
        rig.watch.consider(listOf(rig.candidate()))
        runCurrent()
        assertNotNull(rig.watch.watching.value)
        assertTrue(rig.reports.isEmpty())
        rig.now = departs.plusSeconds(-119.0)
        rig.watch.look()
        assertEquals(listOf<Boolean?>(true), rig.reports.map { it.holds })
        // Once the server has it, it is not sent again.
        rig.now = departs.plusSeconds(-100.0)
        rig.watch.look()
        assertEquals(1, rig.reports.size)
    }

    @Test
    fun withTheCardOnThePhoneTheHoldGoesAtOnce() = runTest {
        val rig = AppRig(this, startAt = departs.plusSeconds(-10 * 60.0), hasCard = true)
        rig.watch.consider(listOf(rig.candidate()))
        runCurrent()
        assertEquals(listOf<Boolean?>(true), rig.reports.map { it.holds })
    }

    @Test
    fun aStartOnTheAppsEngineHandsTheQuestionOff() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = AppRig(this, startAt = departs.plusSeconds(-60.0))
        rig.watch.consider(listOf(rig.candidate()))
        runCurrent()
        rig.playUntilDone()
        assertEquals(AutoRideCheck.Outcome.STARTED, rig.watch.lastCheck.value?.outcome)
        assertEquals(RideStartSource.AUTO, rig.engine.startSource)
        assertEquals(rig.candidate().ride, rig.adopted)
        assertEquals(rig.adopted, rig.watch.started.value?.ride)
        assertTrue(rig.store.stripDue)
        assertTrue(rig.reports.any { it.handedOff == true })
        assertEquals(false, analytics.events.single { it.name == "ride_started" }.properties["demo"])
        // Nothing is kept once it ended, and the same train is not watched again today.
        assertNull(rig.store.saved)
        assertTrue(rig.store.wasWatched(rig.candidate().ride))
    }

    @Test
    fun aRideThatStartsAfterItsWatchEndedIsStillFollowed() = runTest {
        val gate = CompletableDeferred<Unit>()
        val rig = AppRig(this, startAt = departs.plusSeconds(-60.0), startGate = gate)
        rig.watch.consider(listOf(rig.candidate()))
        runCurrent()
        rig.playUntil { rig.startAsked }
        // The alert goes while the engine starts the ride.
        rig.watch.alertsChanged { _, _ -> false }
        assertNull(rig.watch.watching.value)
        assertEquals(AutoRideCheck.Outcome.STOPPED, rig.watch.lastCheck.value?.outcome)
        gate.complete(Unit)
        runCurrent()
        assertEquals(rig.candidate().ride, rig.adopted)
        assertNotNull(rig.watch.started.value)
        assertTrue(rig.reports.any { it.handedOff == true })
    }

    @Test
    fun turningItOffStopsTheWatchAndLetsTheHoldGo() = runTest {
        val rig = AppRig(this, startAt = departs.plusSeconds(-90.0))
        rig.watch.consider(listOf(rig.candidate()))
        runCurrent()
        assertEquals(listOf<Boolean?>(true), rig.reports.map { it.holds })
        rig.store.isOff = true
        rig.watch.look()
        runCurrent()
        assertNull(rig.watch.watching.value)
        assertEquals(AutoRideCheck.Outcome.STOPPED, rig.watch.lastCheck.value?.outcome)
        assertEquals(listOf<Boolean?>(true, false), rig.reports.map { it.holds })
    }

    /** The demo watch on its own phone, driven second by second from 5:14 PM. */
    private inner class DemoRig(private val test: TestScope, mode: DemoAutoRide) {
        var now: Instant = day.gtfsTime(DemoDeparture.START_SECONDS)
        private val clock = AppClock { now }
        private val session = DemoDeparture.Session(day, clock)
        private val plan = AutoRideDemo.plan(day)
        val location = DemoAutoRideLocation(session, mode, scope = null, intervalMs = null)
        var starts = 0
        val watch = AutoRideWatch(
            ride = null,
            location = location,
            departures = AutoRideDepartureReading { _, _, at -> session.departure(at) },
            positions = if (mode == DemoAutoRide.NO_FEED) NoTrainPositions else DemoTrainPositions(plan, clock),
            clock = clock,
            store = AutoRideStore(null),
            scope = test.backgroundScope,
            isDemo = true,
            lookIntervalMs = null,
            startRide = {
                starts += 1
                true
            },
            rideRuns = { starts > 0 },
        )

        suspend fun play() {
            val departure = requireNotNull(session.departure(now))
            watch.watchDemo(AutoRideWatch.Candidate.of(session.route, departure), plan)
            test.runCurrent()
            val start = now
            var second = 0
            while (watch.watching.value != null && second < 20 * 60) {
                second += 1
                now = start.plusSeconds(second.toDouble())
                if (second % 2 == 0) location.tick()
                if (second % 15 == 0) watch.look()
                test.runCurrent()
            }
        }
    }

    /** The app's watch on a real engine with the demo train's plan, its phone on board, and a fake hold. */
    private inner class AppRig(
        private val test: TestScope,
        startAt: Instant,
        hasCard: Boolean = false,
        startGate: CompletableDeferred<Unit>? = null,
    ) {
        var now: Instant = startAt
        private val clock = AppClock { now }
        private val session = DemoDeparture.Session(day, clock)
        private val plan = AutoRideDemo.plan(day)
        val store = AutoRideStore(MemoryPreferences())
        val reports = mutableListOf<ActivityReport>()
        var adopted: Ride? = null
        var startAsked = false
        private val location = DemoAutoRideLocation(session, DemoAutoRide.BOARDS, scope = null, intervalMs = null)
        val engine = RideEngine(
            data = DemoRideData(plan),
            location = DemoAutoRideLocation(session, DemoAutoRide.BOARDS, scope = null, intervalMs = null),
            clock = clock,
            store = null,
            scope = null,
            tickIntervalMs = null,
        )
        val watch = AutoRideWatch(
            ride = engine,
            location = location,
            departures = AutoRideDepartureReading { _, _, at -> session.departure(at) },
            positions = DemoTrainPositions(plan, clock),
            holding = object : AutoRideHolding {
                override fun hasCard(ride: Ride) = hasCard

                override suspend fun reportHold(report: ActivityReport): Boolean {
                    reports += report
                    return true
                }
            },
            clock = clock,
            store = store,
            scope = test.backgroundScope,
            lookIntervalMs = null,
            startRide = startGate?.let { gate ->
                { ride ->
                    startAsked = true
                    gate.await()
                    engine.start(ride, RideStartSource.AUTO, asks = false)
                }
            },
            onStarted = { ride, _ -> adopted = ride },
        )

        fun candidate(): AutoRideWatch.Candidate = AutoRideWatch.Candidate.of(session.route, requireNotNull(session.departure(now)))

        suspend fun playUntilDone() = playUntil { watch.watching.value == null }

        suspend fun playUntil(done: () -> Boolean) {
            val start = now
            var second = 0
            while (!done() && second < 20 * 60) {
                second += 1
                now = start.plusSeconds(second.toDouble())
                if (second % 2 == 0) location.tick()
                if (second % 15 == 0) watch.look()
                test.runCurrent()
            }
        }
    }
}
