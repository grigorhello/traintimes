package ca.traintimes.app.tripdetails

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.TripStatus
import ca.traintimes.app.schedule.BoardingShown
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.FakeMaps
import ca.traintimes.app.support.LiveOverride
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.support.TripDetailsFixtures
import ca.traintimes.app.tripdetails.DepartureHero.AtDay
import ca.traintimes.app.tripdetails.DepartureHero.Line
import ca.traintimes.app.tripdetails.DepartureHero.Number
import ca.traintimes.app.tripdetails.DepartureHero.State
import ca.traintimes.app.tripdetails.DepartureHero.Status
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.OriginFix
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.schedule.FixtureScheduleRepository.Scenario
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trip details' model (TT-305): the top card's states, the stops, the fold and Directions, as on the iPhone (D142). */
class TripDetailsViewModelTest {
    private val analytics = RecordingAnalytics.install()
    private val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)

    @After
    fun tearDown() = Analytics.reset()

    private fun hero(model: TripDetailsViewModel) = model.state.value.hero(formatter)!!

    private fun details(model: TripDetailsViewModel) = model.state.value.details(formatter)!!

    @Test
    fun theNextTrainCountsDownWithItsPlatformAndFoldedStops() {
        val model = TripDetailsFixtures.model()
        val hero = hero(model)

        assertEquals(State.RUNNING, hero.state)
        assertEquals(Line.DepartsIn, hero.line)
        assertEquals("7:32 AM", hero.time)
        assertNull(hero.struck)
        assertEquals(Number.Minutes("11 min"), hero.number)
        assertEquals(Status.Plain(TripStatus.OnTime), hero.status)
        assertTrue(hero.showsPlatform)
        assertEquals("2", hero.platform)
        assertFalse(hero.showsBolt)

        val details = details(model)
        assertEquals("40 min ride", details.rideLine)
        assertEquals(listOf("OA", "CL", "PO", "LO", "MO", "EX", "UN"), details.stops.map { it.id })
        assertTrue(details.folds)
        assertEquals(
            listOf("stop.OA", "stop.CL", "fold", "stop.EX", "stop.UN"),
            details.rows(open = false).map { it.key },
        )
        assertEquals(TripDetails.Row.Fold(hidden = 3, isOpen = false, hasSkip = false), details.rows(open = false)[2])
        assertEquals(8, details.rows(open = true).size)
        assertTrue(details.showsDirections)
        assertFalse(details.isExpress)
        assertTrue(details.skips.isEmpty())
    }

    @Test
    fun aLaterTrainShowsItsTimeAndAnotherDayNamesTheDay() {
        val later = TripDetailsFixtures.model(TripDetailsFixtures.key("0850"))
        assertEquals(Number.Clock("8:50 AM"), hero(later).number)
        assertEquals(Line.DepartsAt(AtDay.Today), hero(later).line)

        val today = ScheduleFixtures.day
        assertEquals(AtDay.Tomorrow, DepartureHero.atDay(today.adding(1), today))
        assertEquals(AtDay.Weekday("Saturday"), DepartureHero.atDay(today.adding(2), today))
        assertEquals(AtDay.Date(ServiceDay(2026, 11, 13).weekdayShort, 13), DepartureHero.atDay(today.adding(8), today))
    }

    @Test
    fun aLateTrainStrikesItsTimesAndSaysHowLate() {
        val model = TripDetailsFixtures.model(repository = ScheduleFixtures.repository(Scenario.DELAYED))
        val hero = hero(model)

        assertEquals("7:32 AM", hero.struck)
        assertEquals("7:41 AM", hero.time)
        assertEquals(Number.Minutes("20 min"), hero.number)
        assertEquals(Status.Late(9), hero.status)
        assertTrue(hero.runsLate)

        val details = details(model)
        assertEquals(TripDetails.Time("7:41 AM", "7:32 AM", isLate = true), details.stops.first().time)
        assertEquals(TripDetails.Time("7:49 AM", "7:40 AM", isLate = true), details.stops[1].time)
        assertEquals(TripDetails.Time("8:21 AM", "8:12 AM", isLate = true), details.stops.last().time)
    }

    @Test
    fun aCancelledTrainNamesTheNextOneAndStrikesEverything() {
        val model = TripDetailsFixtures.model(repository = ScheduleFixtures.repository(Scenario.CANCELLED))
        val hero = hero(model)

        assertEquals(State.CANCELLED, hero.state)
        assertEquals(Number.Cancelled(TripStatus.Cancelled), hero.number)
        assertEquals("7:32 AM", hero.struck)
        assertEquals("7:58 AM", hero.nextTrain)
        assertNull(hero.status)

        val details = details(model)
        assertTrue(details.isTrainCancelled)
        assertNull(details.bikes)
        assertFalse(details.showsDirections)
    }

    @Test
    fun aTrainThatHasLeftIsGreyWithNoDirections() {
        val model = TripDetailsFixtures.model(clock = ScheduleFixtures.clock(7, 50))

        assertEquals(State.DEPARTED, hero(model).state)
        assertEquals(Number.Departed, hero(model).number)
        assertTrue(details(model).hasDeparted)
        assertFalse(details(model).showsDirections)
    }

    @Test
    fun aTrainStandingPastItsTimeIsDeparting() {
        val clock = ScheduleFixtures.clock(7, 33)
        val repository = LiveOverride(ScheduleFixtures.repository()) { live ->
            live.copy(updatedAt = clock.now(), originFixes = mapOf("LW-0732-20261105" to OriginFix(120.0, clock.now())))
        }
        val model = TripDetailsFixtures.model(repository = repository, clock = clock)

        assertEquals(Number.Departing, hero(model).number)
        assertEquals(Status.BoardingNow, hero(model).status)
        assertTrue(hero(model).isBoarding)
    }

    @Test
    fun anExpressShowsItsBoltSkipsAndNoBikes() {
        val model = TripDetailsFixtures.express()
        val hero = hero(model)
        assertTrue(hero.showsBolt)
        assertEquals(Number.Minutes("11 min"), hero.number)
        assertEquals("4", hero.platform)

        val details = details(model)
        assertTrue(details.isExpress)
        assertEquals(Trip.Bikes.NOT_ALLOWED, details.bikes)
        assertEquals(listOf(TripDetails.Skip(after = 1, count = 3)), details.skips)
        assertEquals(listOf("stop.CL", "stop.PO", "skip.1", "stop.UN"), details.rows(open = false).map { it.key })
        assertTrue(details.stops[1].lacksStepFree)
        assertFalse(details.folds)
    }

    @Test
    fun theOpenSheetPlaysWarningWhenItsTrainTurnsLateAndRailJointWhenItBoards() {
        val haptics = FakeHaptics()
        val clock = ScheduleFixtures.clock(7, 25)
        var late = false
        var boards = false
        val repository = LiveOverride(ScheduleFixtures.repository()) { live ->
            val update = live.updates.getValue("LW-0732-20261105")
            live.copy(
                updatedAt = clock.now(),
                updates = if (late) live.updates + ("LW-0732-20261105" to update.copy(delayMinutes = 4, expectedDeparture = ScheduleFixtures.at(7, 36), reportedAt = clock.now())) else live.updates,
                originFixes = if (boards) mapOf("LW-0732-20261105" to OriginFix(120.0, clock.now())) else emptyMap(),
            )
        }
        val shared = BoardingShown()
        val model = TripDetailsFixtures.model(repository = repository, clock = clock, haptics = haptics, boardingShown = shared)
        assertTrue(haptics.played.isEmpty())

        late = true
        runBlocking { model.load() }
        assertEquals(listOf(HapticFeel.WARNING), haptics.played.map { it.first })

        boards = true
        clock.advance(1.minutes)
        runBlocking { model.load() }
        runBlocking { model.load() }
        assertEquals(listOf(HapticFeel.WARNING, HapticFeel.RAIL_JOINT), haptics.played.map { it.first })
        assertEquals(1, analytics.events.count { it.name == "boarding_shown" })
        assertEquals("trip", analytics.events.first { it.name == "boarding_shown" }.properties["surface"])

        // Schedule counts the same train once too: one shared store for the app.
        val schedule = model.state.value.departure!!
        shared.shown(schedule, clock.now(), surface = "schedule")
        assertEquals(1, analytics.events.count { it.name == "boarding_shown" })
    }

    @Test
    fun theFoldTicksAndSaysHowManyStops() {
        val haptics = FakeHaptics()
        val model = TripDetailsFixtures.model(haptics = haptics)

        model.stopsToggled(open = true, stops = 7)

        assertEquals(listOf(HapticFeel.TICK), haptics.played.map { it.first })
        assertEquals(listOf(AnalyticsEvent.tripStopsToggled(open = true, stops = 7)), analytics.events)
        assertEquals("trip_stops_toggled", analytics.events.single().name)
    }

    @Test
    fun directionsOpenTheDefaultMapsAppAtTheDepartureStation() {
        val maps = FakeMaps()
        val model = TripDetailsFixtures.model(maps = maps)

        model.openDirections()

        assertEquals(listOf("Oakville GO" to GeoPoint(43.455594, -79.682242)), maps.opened)
        assertEquals(listOf(AnalyticsEvent("directions_opened", mapOf("app" to "default", "asked" to false))), analytics.events)
    }
}
