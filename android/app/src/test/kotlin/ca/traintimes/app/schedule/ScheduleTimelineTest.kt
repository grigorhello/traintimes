package ca.traintimes.app.schedule

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.TripStatus
import ca.traintimes.app.support.FailingRepository
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.LiveOverride
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.OriginFix
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.schedule.FixtureScheduleRepository.Scenario
import kotlin.time.Duration.Companion.minutes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Schedule's timeline (TT-304): the trains, their live status, departed and Boarding, the arrival, and their events. */
class ScheduleTimelineTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val analytics = RecordingAnalytics.install()
    private val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)

    @After
    fun tearDown() = Analytics.reset()

    private fun key(time: String) = TripKey(ScheduleFixtures.day, "LW-$time-20261105")

    @Test
    fun opensOnTodayWithTheNextTrainAndItsCountdown() {
        val model = ScheduleFixtures.model(ScheduleFixtures.repository(), ScheduleFixtures.clock())
        val state = model.state.value

        assertEquals(ScheduleViewModel.Content.Timeline, state.content)
        assertEquals(key("0732"), state.nextDepartureId)
        val cards = state.cards(formatter)
        assertEquals(listOf("7:32 AM", "7:58 AM", "8:21 AM", "8:50 AM"), cards.map { it.time })
        assertEquals("in 11 min", cards[0].relativeTime)
        assertEquals("2", cards[0].platform)
        assertEquals(TripStatus.OnTime, cards[0].shownStatus)
        assertTrue(cards[1].isExpress)
        assertEquals("40 min ride", cards[0].tripLength)
        assertNotNull(state.layout.nowY)
        assertNull(state.statusRow)
        // One cascade, one jump to Now and one play of the Now line.
        assertEquals(1, state.cues.entrance)
        assertEquals(1, state.cues.scroll)
        assertTrue(state.cues.scrollJumps)
        assertEquals(1, state.cues.nowPulse)
    }

    @Test
    fun aLateTrainShowsItsNewTimeAndACancelledOneSendsYouDown() {
        val late = ScheduleFixtures.model(ScheduleFixtures.repository(Scenario.DELAYED), ScheduleFixtures.clock()).state.value
        val card = late.cards(formatter).first()
        assertEquals("7:41 AM", card.time)
        assertEquals("7:32 AM", card.scheduledTime)
        assertEquals(TripStatus.Delayed(9), card.status)
        assertNotNull(late.layout.cards.first { it.id == key("0732") }.delayBar)
        assertEquals(1, late.shownNotices.size)

        val cancelled = ScheduleFixtures.model(ScheduleFixtures.repository(Scenario.CANCELLED), ScheduleFixtures.clock()).state.value
        val first = cancelled.cards(formatter).first()
        assertTrue(first.isCancelled)
        assertTrue(first.hasNextUsableBelow)
        assertEquals(key("0758"), cancelled.nextDepartureId)
    }

    @Test
    fun offlineSaysWhenItLastUpdatedAndCountsOnce() {
        val model = ScheduleFixtures.model(ScheduleFixtures.repository(Scenario.OFFLINE), ScheduleFixtures.clock())
        model.pollOnce()

        assertEquals(ScheduleViewModel.StatusRow.Offline(ScheduleFixtures.at(6, 52)), model.state.value.statusRow)
        assertEquals(TripStatus.Scheduled, model.state.value.cards(formatter).first().shownStatus)
        assertEquals(listOf(AnalyticsEvent.offlineShown(timetable = false)), analytics.events.filter { it.name == "offline_shown" })
    }

    @Test
    fun aTimetableThatCannotDownloadOffersTryAgain() {
        val repository = FailingRepository(ScheduleFixtures.repository())
        val model = ScheduleFixtures.model(repository, ScheduleFixtures.clock())
        assertEquals(ScheduleViewModel.Content.Failed, model.state.value.content)
        assertEquals(listOf(AnalyticsEvent.offlineShown(timetable = true)), analytics.events.filter { it.name == "offline_shown" })

        repository.works = true
        model.retry()
        assertEquals(ScheduleViewModel.Content.Timeline, model.state.value.content)
    }

    @Test
    fun aTrainAtItsPlatformIsBoardingAndCountedOnce() {
        val clock = ScheduleFixtures.clock(7, 31)
        val repository = LiveOverride(ScheduleFixtures.repository()) { live ->
            live.copy(updatedAt = clock.now(), originFixes = mapOf("LW-0732-20261105" to OriginFix(120.0, clock.now())))
        }
        val model = ScheduleFixtures.model(repository, clock)
        model.pollOnce()

        val card = model.state.value.cards(formatter).first()
        assertTrue(card.isBoarding)
        assertEquals(TripStatus.Boarding, card.shownStatus)
        assertEquals(listOf(AnalyticsEvent.boardingShown(minutesBefore = 1, surface = "schedule")), analytics.events.filter { it.name == "boarding_shown" })
    }

    @Test
    fun theNextTrainLeavingOnTheMinuteStepsUpAndCounts() {
        val clock = ScheduleFixtures.clock(7, 31)
        val repository = LiveOverride(ScheduleFixtures.repository()) { it.copy(updatedAt = clock.now()) }
        val model = ScheduleFixtures.model(repository, clock)
        model.tick(playsDepartures = false)

        clock.advance(1.minutes)
        model.tick()

        val state = model.state.value
        val cue = state.cues.departure
        assertEquals(1, cue.request)
        assertEquals(setOf(key("0732")), cue.departing)
        assertEquals(key("0732"), cue.lead)
        assertEquals(key("0758"), cue.next)
        assertTrue(state.layout.cards.first().isSteppedUp)
        assertEquals(TripStatus.Departed, state.cards(formatter).first().shownStatus)
        assertEquals(listOf(AnalyticsEvent.trainDeparted("clock", 0)), analytics.events.filter { it.name == "train_departed" })

        // The same train never counts twice.
        clock.advance(1.minutes)
        model.tick()
        assertEquals(1, analytics.events.count { it.name == "train_departed" })
    }

    @Test
    fun anotherDayShowsScheduledTimesAndTodayGoesBackToNow() {
        val haptics = FakeHaptics()
        val model = ScheduleFixtures.model(ScheduleFixtures.repository(), ScheduleFixtures.clock(), haptics)
        val today = model.state.value.today
        haptics.played.clear()

        model.dayTapped(today.adding(1))
        var state = model.state.value
        assertEquals(today.adding(1), state.selectedDay)
        assertNull(state.layout.nowY)
        assertNull(state.nextDepartureId)
        assertEquals(TripStatus.Scheduled, state.cards(formatter).first().shownStatus)
        assertEquals(2, state.cues.scroll)

        model.dayTapped(today)
        state = model.state.value
        assertTrue(state.isToday)
        assertEquals(2, state.cues.nowPulse)
        assertEquals(listOf(HapticFeel.TICK, HapticFeel.TICK), haptics.played.map { it.first })
    }

    @Test
    fun sundayHasNoDirectTrainsAndOffersMonday() {
        val model = ScheduleFixtures.model(ScheduleFixtures.repository(), ScheduleFixtures.clock())
        val sunday = model.state.value.today.adding(3)
        model.select(sunday)

        assertEquals(ScheduleViewModel.Content.NoTrains(sunday, sunday.adding(1)), model.state.value.content)
        model.showNextDayWithTrains()
        assertEquals(sunday.adding(1), model.state.value.selectedDay)
        assertEquals(ScheduleViewModel.Content.Timeline, model.state.value.content)
    }

    @Test
    fun aCardTapOpensTheTrip() {
        val model = ScheduleFixtures.model(ScheduleFixtures.repository(), ScheduleFixtures.clock())
        analytics.events.clear()
        model.openTrip(key("0758"))

        assertEquals(key("0758"), model.state.value.openedTrip)
        assertEquals(listOf(AnalyticsEvent.tripOpened("schedule", isToday = true)), analytics.events)
        assertEquals(AnalyticsScreen.TRIP_DETAILS, analytics.screens.last())

        // Closing it names Schedule again, once.
        model.closeTrip()
        model.closeTrip()
        assertNull(model.state.value.openedTrip)
        assertEquals(listOf(AnalyticsScreen.TRIP_DETAILS, AnalyticsScreen.SCHEDULE), analytics.screens.takeLast(2))
        assertEquals(1, analytics.screens.count { it == AnalyticsScreen.SCHEDULE })
    }

    @Test
    fun backAfterTenMinutesAwayGoesBackToNow() {
        val clock = ScheduleFixtures.clock()
        val model = ScheduleFixtures.model(ScheduleFixtures.repository(), clock)
        val today = model.state.value.today

        // Five minutes away keeps the day; Now plays where it is.
        model.wentToBackground()
        clock.advance(5.minutes)
        model.cameToForeground()
        assertEquals(2, model.state.value.cues.nowPulse)
        assertTrue(analytics.events.none { it.name == "back_to_now" })

        model.select(today.adding(1))
        model.wentToBackground()
        clock.advance(11.minutes)
        model.cameToForeground()
        assertEquals(today, model.state.value.selectedDay)
        assertEquals(listOf(AnalyticsEvent.backToNow("reopen")), analytics.events.filter { it.name == "back_to_now" })
    }

    @Test
    fun theArrivalHoldsAPollUntilItEnds() {
        val clock = ScheduleFixtures.clock()
        var late = false
        val repository = LiveOverride(ScheduleFixtures.repository()) { live ->
            if (!late) live else live.copy(updates = live.updates + ("LW-0732-20261105" to live.updates.getValue("LW-0732-20261105").copy(delayMinutes = 5)))
        }
        val model = ScheduleFixtures.model(repository, clock, playsArrival = true)
        assertTrue(model.state.value.isArriving)

        late = true
        model.pollOnce()
        assertEquals(TripStatus.OnTime, model.state.value.cards(formatter).first().status)

        model.endArrival()
        assertFalse(model.state.value.isArriving)
        assertEquals(TripStatus.Delayed(5), model.state.value.cards(formatter).first().status)
    }

    @Test
    fun underTheSplashTheTrainsWaitForItsLift() {
        val model = ScheduleFixtures.model(ScheduleFixtures.repository(), ScheduleFixtures.clock(), playsArrival = true, splashCovers = true)
        assertTrue(model.state.value.cues.holdsEntrance)
        assertEquals(0, model.state.value.cues.entrance)
        assertEquals(0, model.state.value.cues.nowPulse)

        model.setSplashCovers(false)
        val cues = model.state.value.cues
        assertFalse(cues.holdsEntrance)
        assertEquals(1, cues.entrance)
        assertEquals(1, cues.nowPulse)
    }

    @Test
    fun aHitchIsReportedOncePerOpen() {
        val model = ScheduleFixtures.model(ScheduleFixtures.repository(), ScheduleFixtures.clock())
        model.frameGap(120, scrolling = false)
        model.frameGap(312, scrolling = false)
        model.frameGap(900, scrolling = true)

        assertEquals(listOf(AnalyticsEvent.scheduleHitch("arrival", 300, cards = 4)), analytics.events.filter { it.name == "schedule_hitch" })
    }
}
