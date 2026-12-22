package ca.traintimes.shared.rules

import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.LiveTripUpdate
import ca.traintimes.shared.models.OriginFix
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.support.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The status rules (`TrainStatus.resolve`, `Departure.resolve`), the platform wait (TT-162, D55) and the line notices a
 * rider sees (TT-266, D138): the rule cases of the iPhone's `ScheduleRepositoryTests`, `PlatformWaitTests`,
 * `LineNoticeRuleTests`, `OriginSightingTests` and `PlatformStoreTests`. Its fixture cases come with the fixtures (TT-298).
 */
class ScheduleRulesTest {
    private val day = ServiceDay(2026, 11, 5)

    private fun trip(id: String = "T", hour: Int = 7, minute: Int = 32, platform: Platform = Platform.Pending) = Trip(
        key = TripKey(day, id),
        scheduledDeparture = day.at(hour, minute),
        scheduledArrival = day.at(hour, minute).plusSeconds(40 * 60.0),
        platform = platform,
        tags = emptyList(),
    )

    // MARK: Status

    @Test
    fun delayThresholdIsThreeMinutes() {
        val trip = trip()
        val fresh = Freshness.Live(day.at(7, 21))
        fun status(expectedMinute: Int): TrainStatus {
            val update = LiveTripUpdate(expectedDeparture = day.at(7, expectedMinute), reportedAt = day.at(7, 20))
            return TrainStatus.resolve(trip, update, fresh, isToday = true)
        }
        assertEquals(TrainStatus.OnTime, status(34))
        assertEquals(TrainStatus.Delayed(3, day.at(7, 20)), status(35))
    }

    @Test
    fun missingLiveDataIsScheduled() {
        val freshness = Freshness.of(LiveSnapshot.EMPTY, day.at(7, 21))
        assertEquals(Freshness.ScheduledOnly, freshness)
        val result = Departure.resolve(listOf(trip("a", 7, 32), trip("b", 7, 58)), LiveSnapshot.EMPTY, freshness, isToday = true)
        assertEquals(listOf(TrainStatus.Scheduled, TrainStatus.Scheduled), result.map { it.status })
    }

    /** TT-233 (D114): the origin's fixes and the feed's left flag reach Today's cards only, and never offline. */
    @Test
    fun fixesAreDroppedOfflineAndOnAnotherDay() {
        val trip = trip("20261109-LW-1256", 7, 14)
        val live = LiveSnapshot(
            updatedAt = day.at(7, 0),
            originFixes = mapOf(trip.key.tripId to OriginFix(120.0, day.at(7, 0))),
            leftOrigin = setOf(trip.key.tripId),
        )
        val today = Departure.resolve(listOf(trip), live, Freshness.Live(day.at(7, 0)), isToday = true)
        assertEquals(120.0, today.first().originFix?.metres)
        assertTrue(today.first().hasLeftOrigin)
        val otherDay = Departure.resolve(listOf(trip), live, Freshness.Live(day.at(7, 0)), isToday = false)
        assertNull(otherDay.first().originFix)
        assertFalse(otherDay.first().hasLeftOrigin)
        val offline = Departure.resolve(listOf(trip), live, Freshness.Offline(day.at(7, 0)), isToday = true)
        assertNull(offline.first().originFix, "offline nothing is guessed: the clock")
        assertFalse(offline.first().hasLeftOrigin)
    }

    @Test
    fun offlineKeepsPlatformPending() {
        val trip = trip("20261109-LW-1108", 7, 21)
        val live = LiveSnapshot(updatedAt = day.at(7, 0), isOffline = true, platforms = mapOf(trip.key.tripId to "3"))
        val resolved = Departure.resolve(listOf(trip), live, Freshness.Offline(null), isToday = true)
        assertEquals(Platform.Pending, resolved.first().trip.platform)
    }

    // MARK: Platform wait (TT-162, D55)

    private val departure = day.at(7, 32)
    private val fresh = Freshness.Live(departure.plusSeconds(-600.0))

    private fun waitTrain(platform: Platform = Platform.Pending, status: TrainStatus = TrainStatus.OnTime) =
        Departure(trip(id = "LW-0732", platform = platform), status, expectedDeparture = null, expectedArrival = null)

    private fun waits(
        departure: Departure = waitTrain(),
        isNext: Boolean = true,
        minutesBefore: Double = 11.0,
        freshness: Freshness = fresh,
        source: Boolean = true,
    ) = departure.awaitsPlatform(isNext, this.departure.plusSeconds(-minutesBefore * 60), freshness, source)

    @Test
    fun nextTrainInTheWindowWaits() {
        assertTrue(waits())
        assertTrue(waits(minutesBefore = 15.0), "\"in 15 min\" is still inside")
        assertTrue(waits(minutesBefore = 1.0), "\"in 1 min\" is the last minute")
        assertTrue(waits(waitTrain(status = TrainStatus.Delayed(9, departure)), minutesBefore = 11.0))
    }

    @Test
    fun everyOtherCardKeepsTheDash() {
        assertFalse(waits(isNext = false), "A later train")
        assertFalse(waits(minutesBefore = 16.0), "Over 15 min out")
        assertFalse(waits(minutesBefore = 0.5), "Under a minute: Departing")
        assertFalse(waits(minutesBefore = -2.0), "Already left")
        assertFalse(waits(freshness = Freshness.Offline(departure)), "Offline")
        assertFalse(waits(freshness = Freshness.Stale(departure)), "Stale")
        assertFalse(waits(freshness = Freshness.ScheduledOnly), "No live data, as on another day")
        assertFalse(waits(source = false), "No platform source: the real feeds, D35 and D36")
        assertFalse(waits(waitTrain(status = TrainStatus.Cancelled(departure))), "Cancelled")
        assertFalse(waits(waitTrain(status = TrainStatus.StopSkipped)), "Stop skipped")
        assertFalse(waits(waitTrain(platform = Platform.Published("2"))), "The platform is published")
    }

    // MARK: Line notices (TT-266, D138)

    private val noticeNow = ServiceDay(2026, 12, 2).date(22, 9)
    private val route = Route(
        from = Station("UN", "Union Station GO"),
        to = Station("OA", "Oakville GO"),
        line = Line("LW", "Lakeshore West", "#98002e"),
    )

    private fun notice(
        id: String,
        text: String = "Dec. 5-6: Service adjustments",
        details: String? = null,
        daysAgo: Double = 1.0,
        stations: Set<String> = emptySet(),
    ) = LineNotice(
        id = id,
        lineName = "Lakeshore West",
        text = text,
        details = details,
        reportedAt = noticeNow.plusSeconds(-daysAgo * 24 * 3600),
        stations = stations,
    )

    @Test
    fun theSameNoticeShowsOnce() {
        val shown = LineNotice.shown(
            listOf(
                notice("1", details = "No trains between Aldershot GO and Union Station. No service at Mimico GO."),
                notice("2", "Elevator out of service", stations = setOf("OA")),
                notice("3", "DEC. 5-6: Service  adjustments", details = "No trains between Aldershot GO and Union Station.No service at Mimico GO."),
                notice("2", "Elevator out of service", stations = setOf("OA")),
            ),
            route,
            noticeNow,
        )
        assertEquals(listOf("1", "2"), shown.map { it.id }, "Copies by text (case and spaces ignored) and by id are merged, in order")
        assertEquals(listOf("1", "3"), shown.first().allIds)
        assertEquals(listOf("2"), shown.last().allIds)
    }

    @Test
    fun theSameHeadlineWithOtherTextStaysTwo() {
        val shown = LineNotice.shown(
            listOf(
                notice("534260", "Lakeshore West Service Adjustments Dec. 5-6", details = "GO train service is adjusted.", stations = setOf("OA")),
                notice("534261", "Lakeshore West Service Adjustments Dec. 5-6", details = "There is no GO train service at this station.", stations = setOf("UN")),
            ),
            route,
            noticeNow,
        )
        assertEquals(listOf("534260", "534261"), shown.map { it.id })
    }

    @Test
    fun onlyTheRoutesOwnStations() {
        val shown = LineNotice.shown(
            listOf(
                notice("line"),
                notice("from", "Street level access", stations = setOf("UN")),
                notice("to", "Elevator out of service", stations = setOf("OA", "BU")),
                notice("passed", "Pedestrian Bridge Closed", stations = setOf("EX")),
                notice("elsewhere", "Platform repairs", stations = setOf("WR")),
            ),
            route,
            noticeNow,
        )
        assertEquals(listOf("line", "from", "to"), shown.map { it.id }, "A station the train only passes, or another one, is not the rider's")
    }

    @Test
    fun aNoticeOlderThanThirtyDaysRests() {
        val shown = LineNotice.shown(
            listOf(
                notice("old", "Street level access after station hours", daysAgo = 344.0, stations = setOf("UN")),
                notice("month", "Elevator out of service", daysAgo = 31.0),
                notice("recent", "Parking garage rehabilitation", daysAgo = 29.0),
            ),
            route,
            noticeNow,
        )
        assertEquals(listOf("recent"), shown.map { it.id })
    }
}
