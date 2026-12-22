package ca.traintimes.shared.rules

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.plusSeconds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

/** The iPhone's `RatingPromptTests` rule cases, value for value (TT-287, D153). */
class RatingRuleTest {
    /** Noon on Thursday, Nov 19, 2026, in Toronto. */
    private val start = Instant.fromEpochSeconds(1_795_107_600)
    private val day = 24 * 60 * 60.0

    /** Three days of use, nothing asked yet, the app opened an hour ago. */
    private fun history(change: (RatingRule.History) -> RatingRule.History = { it }) =
        change(RatingRule.History(daysUsed = 3, version = "1.0.1", openedAt = start.plusSeconds(-3600.0)))

    private fun screen(myTrains: List<TrainStatus> = listOf(TrainStatus.OnTime), today: Boolean = true, freshness: Freshness? = null) =
        RatingScreen(isToday = today, freshness = freshness ?: Freshness.Live(start), myTrains = myTrains)

    private fun moment(history: RatingRule.History, screen: RatingScreen) = RatingRule.moment(history, screen, start)

    @Test
    fun aGoodRideAsksAtTheNextArrival() {
        val ended = start.plusSeconds(-2 * 3600.0)
        assertEquals(RatingMoment.RIDE, moment(history { it.copy(rideAt = ended) }, screen(emptyList())))
        assertNull(moment(history { it.copy(rideAt = ended, openedAt = ended.plusSeconds(-60.0)) }, screen(emptyList())))
        val old = start.plusSeconds(-RatingRule.RIDE_MOMENT_LASTS_SECONDS - 60)
        assertNull(moment(history { it.copy(rideAt = old, openedAt = start.plusSeconds(-60.0)) }, screen(emptyList())))
    }

    @Test
    fun aMyTrainOnTimeAsks() {
        assertEquals(RatingMoment.MY_TRAIN, moment(history(), screen(listOf(TrainStatus.OnTime))))
        assertEquals(RatingMoment.MY_TRAIN, moment(history(), screen(listOf(TrainStatus.Scheduled))))
        assertNull(moment(history(), screen(emptyList())))
        assertNull(moment(history(), screen(today = false)))
        assertNull(moment(history(), screen(freshness = Freshness.Stale(start))))
        assertNull(moment(history(), screen(freshness = Freshness.ScheduledOnly)))
    }

    @Test
    fun neverWhileAMyTrainIsLateOrCancelled() {
        val ride = history { it.copy(rideAt = start.plusSeconds(-7200.0)) }
        for (status in listOf(TrainStatus.Delayed(6, start), TrainStatus.Cancelled(start), TrainStatus.StopSkipped)) {
            assertNull(moment(history(), screen(listOf(TrainStatus.OnTime, status))), "$status")
            assertNull(moment(ride, screen(listOf(status))), "$status")
        }
    }

    @Test
    fun neverOffline() {
        val ride = history { it.copy(rideAt = start.plusSeconds(-7200.0)) }
        assertNull(moment(ride, screen(emptyList(), freshness = Freshness.Offline(null))))
        assertNull(moment(history(), screen(freshness = Freshness.Offline(start))))
    }

    @Test
    fun neverOnABadDayOrSoonAfterFeedback() {
        assertNull(moment(history { it.copy(badDay = ServiceDay.containing(start)) }, screen()))
        assertEquals(RatingMoment.MY_TRAIN, moment(history { it.copy(badDay = ServiceDay.containing(start.plusSeconds(-day))) }, screen()))
        assertNull(moment(history { it.copy(feedbackAt = start.plusSeconds(-13 * day)) }, screen()))
        assertEquals(RatingMoment.MY_TRAIN, moment(history { it.copy(feedbackAt = start.plusSeconds(-15 * day)) }, screen()))
    }

    @Test
    fun needsThreeDaysOfUse() {
        assertNull(moment(history { it.copy(daysUsed = 2) }, screen()))
    }

    @Test
    fun oncePerVersionAndOnceIn120Days() {
        assertNull(moment(history { it.copy(askedVersion = "1.0.1", askedAt = start.plusSeconds(-200 * day)) }, screen()))
        assertNull(moment(history { it.copy(askedVersion = "1.0", askedAt = start.plusSeconds(-119 * day)) }, screen()))
        assertEquals(RatingMoment.MY_TRAIN, moment(history { it.copy(askedVersion = "1.0", askedAt = start.plusSeconds(-121 * day)) }, screen()))
    }
}
