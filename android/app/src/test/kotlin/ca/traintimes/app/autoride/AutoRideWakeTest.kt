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
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RideEngine
import kotlin.time.Instant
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
 * TT-318 (D120, D179): "Also when the app is closed" on Android (the iPhone's `AutoRideWakeTests`): the station's wake
 * and the card's arrival arm the watch with the app closed, inside the train's window only; the geofences and the alarm
 * follow the alerted trains; the switch asks Android only after the app's explanation.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutoRideWakeTest {
    @After
    fun tearDown() = Analytics.reset()

    private val day = ServiceDay.calendarDayContaining(EVENING.now())
    private val departs = day.gtfsTime(DemoDeparture.DEPARTURE_SECONDS).plusSeconds(DemoDeparture.DELAY_MINUTES * 60.0)
    private val origin = "UN"

    @Test
    fun aWakeAtTheStationInTheWindowArmsTheWatch() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0))
        assertEquals(AutoRideWake.Outcome.ARMED, rig.wake.wake(setOf(origin)))
        runCurrent()
        val watched = requireNotNull(rig.watch.watching.value)
        assertEquals(AutoRideCheck.Armed.WAKE, watched.armed)
        // Armed with the app closed, the covered form counts at any station.
        assertTrue(watched.armedLate)
        // The look kept the app up, and the watch has the location now.
        assertEquals(1, rig.wakes.holds)
        assertEquals(1, rig.wakes.releases)
        rig.playUntilDone()
        assertEquals(AutoRideCheck.Outcome.STARTED, rig.watch.lastCheck.value?.outcome)
        assertEquals(AutoRideCheck.Armed.WAKE, rig.watch.lastCheck.value?.armed)
        assertEquals("wake", analytics.events.single { it.name == "auto_ride_checked" }.properties["armed"])
    }

    @Test
    fun theCardArrivingArmsItAsCard() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-20 * 60.0))
        assertEquals(AutoRideWake.Outcome.ARMED, rig.wake.cardArrived(rig.ride))
        assertEquals(AutoRideCheck.Armed.CARD, rig.watch.watching.value?.armed)
    }

    @Test
    fun withoutLocationAllTheTimeNothingArmsAndNothingIsWatched() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0))
        rig.wake.refresh()
        assertEquals(listOf(origin), rig.wakes.stations.map { it.id })
        assertNotNull(rig.wakes.alarm)
        // Location all the time taken away in Android's Settings: the next wake takes the geofences and the alarm away.
        rig.wakes.background = false
        assertFalse(rig.wake.isOn)
        assertEquals(AutoRideWake.Outcome.OFF, rig.wake.wake(setOf(origin)))
        assertEquals(AutoRideWake.Outcome.OFF, rig.wake.cardArrived(rig.ride))
        assertNull(rig.watch.watching.value)
        assertEquals(emptyList<WakeStation>(), rig.wakes.stations)
        assertNull(rig.wakes.alarm)
        assertEquals(0, rig.wakes.holds)
    }

    @Test
    fun rideStartsByItselfOffTurnsTheWakesOff() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0))
        rig.wake.refresh()
        assertEquals(1, rig.wakes.stations.size)
        rig.store.isOff = true
        assertFalse(rig.wake.isOn)
        assertEquals(AutoRideWake.Outcome.OFF, rig.wake.wake(setOf(origin)))
        assertNull(rig.watch.watching.value)
        assertEquals(emptyList<WakeStation>(), rig.wakes.stations)
        assertNull(rig.wakes.alarm)
    }

    @Test
    fun withTheAppOnScreenItsOwnArmingRunsAndTheStationIsWatchedAgainAfter() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0), inFront = true)
        assertEquals(AutoRideWake.Outcome.BUSY, rig.wake.wake(setOf(origin)))
        assertEquals(AutoRideWake.Outcome.BUSY, rig.wake.cardArrived(rig.ride))
        assertNull(rig.watch.watching.value)
        // A geofence tells only when the phone comes in: the station is registered again at the next look.
        assertEquals(setOf(origin), rig.wakes.forgotten)
    }

    @Test
    fun theFeedsPlansHaveNoPlacesSoTheGeofenceIsWhereTheTrackStarts() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0), placeless = true)
        rig.wake.refresh()
        val track = requireNotNull(AutoRideDemo.plan(day).track)
        assertEquals(track.shape.pointAt(track.stopDistances.first()), rig.wakes.stations.single().place)
    }

    @Test
    fun theStationWatchedNowIsNotRegisteredAgain() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0))
        assertEquals(AutoRideWake.Outcome.ARMED, rig.wake.wake(setOf(origin)))
        // The watch has the location: no geofence for its own train while it runs.
        assertEquals(emptyList<WakeStation>(), rig.wakes.stations)
    }

    @Test
    fun aWakeAtAnotherStationArmsNothing() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0))
        assertEquals(AutoRideWake.Outcome.NOTHING, rig.wake.wake(setOf("OA")))
        assertNull(rig.watch.watching.value)
        assertNull(rig.watch.lastCheck.value)
    }

    @Test
    fun beforeTheWindowNothingArms() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-40 * 60.0))
        assertEquals(AutoRideWake.Outcome.NOTHING, rig.wake.wake(setOf(origin)))
        assertEquals(AutoRideWake.Outcome.NOTHING, rig.wake.cardArrived(rig.ride))
        assertNull(rig.watch.watching.value)
    }

    @Test
    fun aWakeAfterTheWindowCountsNotArmedOnce() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, startAt = departs.plusSeconds(4 * 60.0))
        assertEquals(AutoRideWake.Outcome.LATE, rig.wake.wake(setOf(origin)))
        assertEquals(AutoRideWake.Outcome.LATE, rig.wake.wake(setOf(origin)))
        assertNull(rig.watch.watching.value)
        val checked = analytics.events.single { it.name == "auto_ride_checked" }.properties
        assertEquals("not_armed", checked["outcome"])
        assertEquals("wake", checked["armed"])
    }

    @Test
    fun aGateKeepsItFromArmingAndCountsNotArmed() = runTest {
        val analytics = RecordingAnalytics.install()
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0), testing = true)
        assertEquals(AutoRideWake.Outcome.NOTHING, rig.wake.cardArrived(rig.ride))
        assertNull(rig.watch.watching.value)
        assertEquals("card", analytics.events.single { it.name == "auto_ride_checked" }.properties["armed"])
    }

    @Test
    fun theStationIsWatchedOnlyInItsWindowAndTheAlarmIsForTheNextOne() = runTest {
        // Before 5:04 PM the demo train is on time.
        val scheduled = day.gtfsTime(DemoDeparture.DEPARTURE_SECONDS)
        val rig = Rig(this, startAt = scheduled.plusSeconds(-40 * 60.0))
        rig.wake.refresh()
        assertEquals(emptyList<WakeStation>(), rig.wakes.stations)
        assertEquals(scheduled.plusSeconds(-30 * 60.0), rig.wakes.alarm)
        rig.now = scheduled.plusSeconds(-29 * 60.0)
        rig.wake.refresh()
        val station = rig.wakes.stations.single()
        assertEquals(origin, station.id)
        assertEquals(scheduled.plusSeconds(2 * 60.0), station.until)
        // A minute before the geofence ends it looks again, so a delay posted meanwhile moves the geofence.
        assertEquals(scheduled.plusSeconds(60.0), rig.wakes.alarm)
        // There the demo train is 3 min late: the geofence goes on to its new end.
        rig.now = scheduled.plusSeconds(60.0)
        rig.wake.refresh()
        assertEquals(departs.plusSeconds(2 * 60.0), rig.wakes.stations.single().until)
        assertEquals(departs.plusSeconds(60.0), rig.wakes.alarm)
        rig.now = departs.plusSeconds(90.0)
        rig.wake.refresh()
        // No other alerted train today or tomorrow: it looks again as the next service day starts.
        assertEquals(day.adding(1).date(hour = 3, minute = 5), rig.wakes.alarm)
    }

    @Test
    fun aTrainWatchedTodayIsNotWatchedAgain() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0))
        rig.store.check(rig.ride, AutoRideCheck.Outcome.NOT_ON_BOARD)
        rig.wake.refresh()
        assertEquals(emptyList<WakeStation>(), rig.wakes.stations)
        assertEquals(AutoRideWake.Outcome.NOTHING, rig.wake.wake(setOf(origin)))
        assertNull(rig.watch.watching.value)
    }

    @Test
    fun switchingItOffStopsAWatchArmedWithTheAppClosed() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0))
        rig.wake.wake(setOf(origin))
        runCurrent()
        assertNotNull(rig.watch.watching.value)
        rig.wake.turnOff()
        assertNull(rig.wakes.alarm)
        rig.watch.look()
        assertNull(rig.watch.watching.value)
        assertEquals(AutoRideCheck.Outcome.STOPPED, rig.watch.lastCheck.value?.outcome)
    }

    @Test
    fun turningItOnAsksAndroidWhereItStillCan() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0), background = false)
        rig.wakes.grantsOnAsk = true
        assertFalse(rig.wake.switchOn())
        assertTrue(rig.store.closed)
        assertTrue(rig.wake.turnOn())
        assertEquals(1, rig.wakes.backgroundAsks)
        assertEquals(origin, rig.wakes.stations.single().id)
    }

    @Test
    fun turningItOnWhereAndroidNoLongerAsksStaysOff() = runTest {
        val rig = Rig(this, startAt = departs.plusSeconds(-10 * 60.0), background = false)
        rig.wakes.canAskBackground = false
        assertFalse(rig.wake.turnOn())
        assertEquals(0, rig.wakes.backgroundAsks)
        assertTrue(rig.store.closed)
    }

    @Test
    fun aWakeIsLateOnlyBetweenTheWindowAndTheQuestionsEnd() {
        val session = DemoDeparture.Session(day, AppClock { departs })
        val candidate = AutoRideWatch.Candidate(session.route, session.trip(departs), departs, departs.plusSeconds(30 * 60.0))
        assertFalse(AutoRideWake.isLate(candidate, departs.plusSeconds(60.0)))
        assertTrue(AutoRideWake.isLate(candidate, departs.plusSeconds(3 * 60.0)))
        // The question ends 10 min after L.
        assertFalse(AutoRideWake.isLate(candidate, departs.plusSeconds(11 * 60.0)))
    }

    /** The app's watch on a real engine with the demo train's plan, its phone on board, and fake wakes. */
    private inner class Rig(
        private val test: TestScope,
        startAt: Instant,
        background: Boolean = true,
        inFront: Boolean = false,
        testing: Boolean = false,
        placeless: Boolean = false,
    ) {
        var now: Instant = startAt
        private val clock = AppClock { now }
        private val session = DemoDeparture.Session(day, clock)
        private val plan = AutoRideDemo.plan(day).let { plan ->
            if (!placeless) plan else plan.copy(stops = plan.stops.map { it.copy(station = it.station.copy(place = null)) })
        }
        val store = AutoRideStore(MemoryPreferences()).also { it.closed = true }
        private val location = DemoAutoRideLocation(session, DemoAutoRide.BOARDS, scope = null, intervalMs = null)
        val wakes = FakeWakes(background)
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
                override fun hasCard(ride: Ride) = false

                override suspend fun reportHold(report: ActivityReport) = true
            },
            clock = clock,
            store = store,
            scope = test.backgroundScope,
            lookIntervalMs = null,
            isTesting = { testing },
            inFront = { inFront },
        )
        val wake = AutoRideWake(
            location = wakes,
            watch = watch,
            store = store,
            clock = clock,
            trains = { at -> listOf(AutoRideTrain(candidate(at), plan)) },
            inFront = { inFront },
        )

        val ride: Ride get() = candidate(now).ride

        private fun candidate(at: Instant) = AutoRideWatch.Candidate.of(session.route, requireNotNull(session.departure(at)))

        suspend fun playUntilDone() {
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
}

/** Android's wakes, recorded: location all the time as set, the stations watched, the alarm, the holds. */
class FakeWakes(var background: Boolean = true) : WakeLocating {
    var stations: List<WakeStation> = emptyList()
    var alarm: Instant? = null
    var holds = 0
    var releases = 0
    var backgroundAsks = 0
    var grantsOnAsk = false
    var forgotten: Set<String> = emptySet()
    override var canAskBackground = true

    override val allowsBackground: Boolean get() = background
    override val allowsWhenInUse = true
    override val canAskWhenInUse = false

    override suspend fun requestWhenInUse() = true

    override suspend fun requestBackground(): Boolean {
        backgroundAsks += 1
        if (grantsOnAsk) background = true
        return background
    }

    override fun watchStations(stations: List<WakeStation>) {
        this.stations = stations
    }

    override fun wakeAt(at: Instant?) {
        alarm = at
    }

    override fun hold() {
        holds += 1
    }

    override fun release() {
        releases += 1
    }

    override fun forget(stationIds: Set<String>) {
        forgotten = forgotten + stationIds
    }
}
