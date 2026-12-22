package ca.traintimes.app.tripdetails

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.support.FakeSharing
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.support.TripDetailsFixtures
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.schedule.FixtureScheduleRepository.Scenario
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Share my train on Trip details (TT-311, the iPhone's TT-291, D160): when it shows, what it sends and its events. */
class ShareTrainTest {
    private val analytics = RecordingAnalytics.install()
    private val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)

    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun aTrainStillToLeaveSharesItsWordsAndLink() {
        val sharing = FakeSharing()
        val model = TripDetailsFixtures.model(sharing = sharing)
        assertTrue(model.sharesTrains)

        model.share(formatter)

        assertEquals(
            listOf(
                FakeSharing.Shared(
                    "I’m taking the 7:32 AM from Oakville. Arriving at Union at 8:12 AM.",
                    "https://traintimes.ca/ride/?t=LW-0732-20261105&d=20261105&f=OA&to=UN",
                    "trip",
                ),
            ),
            sharing.shared,
        )
        assertEquals(listOf(AnalyticsEvent.trainShareOpened("trip", riding = false)), analytics.events)
    }

    @Test
    fun aLateTrainSharesItsExpectedArrival() {
        val sharing = FakeSharing()
        TripDetailsFixtures.model(repository = ScheduleFixtures.repository(Scenario.DELAYED), sharing = sharing).share(formatter)
        assertTrue(sharing.shared.single().text, sharing.shared.single().text.endsWith("Arriving at Union at 8:21 AM."))
    }

    @Test
    fun noShareOnceTheTrainHasLeftOrIsCancelled() {
        assertNull(TripDetailsFixtures.model(clock = ScheduleFixtures.clock(7, 50)).state.value.sharedTrain)
        assertNull(TripDetailsFixtures.model(repository = ScheduleFixtures.repository(Scenario.CANCELLED)).state.value.sharedTrain)
    }

    @Test
    fun noButtonWithoutASheetToShareThrough() {
        val model = TripDetailsFixtures.model()
        assertFalse(model.sharesTrains)
        model.share(formatter)
        assertTrue(analytics.events.isEmpty())
    }
}
