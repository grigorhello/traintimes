package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.resolve
import ca.traintimes.shared.rules.shown
import ca.traintimes.shared.schedule.GtfsFeed
import ca.traintimes.shared.support.FeedReplay
import ca.traintimes.shared.support.Samples
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.at
import ca.traintimes.shared.support.replayingRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/**
 * TT-132 feed replay (D37): the iPhone's GTFS-realtime Alerts samples for real GO routes in the feed sample, read at 7:02
 * and 7:05 AM on Monday Nov 9, 2026, and the models of GO's real Alerts feed. The iPhone's `LineNoticeReplayTests`.
 */
class LineNoticeReplayTest {
    private val monday = ServiceDay(2026, 11, 9)
    private val lakeshore = Line("LW", "Lakeshore West", "#98002e")
    private val kitchener = Line("KI", "Kitchener", "#00853e")

    private fun at(hour: Int, minute: Int, second: Int = 0): Instant = monday.at(hour, minute, second)

    @Test
    fun decodesTheAlerts() {
        val feed = GtfsRealtimeFeed.decode(Samples.realtime("alerts-0702"))
        assertEquals(at(7, 2), feed.timestamp)
        assertTrue(feed.tripUpdates.isEmpty())
        assertEquals(listOf("LW-1001", "KI-2001", "OA-3001", "TRIP-4001", "LW-0900", "LW-0901"), feed.alerts.map { it.id })
        val notice = feed.alerts.first()
        assertEquals("Delays of up to 15 min near Port Credit", notice.header, "English, not the French translation listed first")
        assertEquals(true, notice.description?.startsWith("Trains are moving slowly"))
        assertEquals(listOf(GtfsRealtimeFeed.ActivePeriod(start = at(7, 0), end = null)), notice.activePeriods)
        assertEquals(listOf(GtfsRealtimeFeed.InformedEntity(routeId = "09261126-LW", stopId = "PO", hasTrip = false)), notice.informedEntities)
        assertEquals(true, feed.alerts[3].informedEntities.first().hasTrip)
    }

    /** A notice reaches only its own line, while it is active; a station or trip alert is not a line notice. */
    @Test
    fun scopesNoticesToTheLine() = runTest {
        val repository = replayingRepository(this, TestClock(at(7, 2, 30)), alerts = FeedReplay("alerts-0702"))

        val notices = repository.lineNotices(lakeshore)
        assertEquals(listOf("LW-1001"), notices.map { it.id }, "Not the station, trip, ended or later notices")
        assertEquals("Lakeshore West", notices.first().lineName)
        assertEquals("Delays of up to 15 min near Port Credit", notices.first().text)
        assertEquals(true, notices.first().details?.endsWith("Allow extra travel time."))
        assertEquals(at(7, 0), notices.first().reportedAt, "The start of its active period")

        assertEquals(listOf("KI-2001"), repository.lineNotices(kitchener).map { it.id }, "Route 09261126-GT is the Kitchener line")
    }

    @Test
    fun routeCodeIgnoresTheSchedulePeriod() {
        assertEquals("LW", GtfsFeed.routeCode("09261126-LW"))
        assertEquals("LW", GtfsFeed.routeCode("11271231-LW"))
        assertEquals("LW", GtfsFeed.routeCode("LW"))
    }

    /** No Alerts feed: no notices. */
    @Test
    fun noAlertsFeedHasNoNotices() = runTest {
        assertTrue(replayingRepository(this, TestClock(at(7, 2))).lineNotices(lakeshore).isEmpty())
    }

    /**
     * A notice alone never marks a trip cancelled, even one that says so with NO_SERVICE (TRIP-4001 for the 7:21 AM train):
     * only TripUpdates change a status.
     */
    @Test
    fun aNoticeAloneNeverMarksATripCancelled() = runTest {
        val route = Route(Station("OA", "Oakville GO"), Station("UN", "Union Station GO"), lakeshore)
        val clock = TestClock(at(7, 2, 30))
        val key = TripKey(monday, "20261109-LW-1108")

        val alertsOnly = replayingRepository(this, clock, alerts = FeedReplay("alerts-0702"))
        val trips = alertsOnly.trips(route, monday)
        val noLive = alertsOnly.liveStatus(route, monday)
        assertFalse(alertsOnly.lineNotices(lakeshore).isEmpty())
        assertEquals(LiveSnapshot.EMPTY, noLive)
        val scheduled = Departure.resolve(trips, noLive, Freshness.of(noLive, clock.now()), isToday = true)
        assertFalse(scheduled.isEmpty())
        assertTrue(scheduled.all { it.status == TrainStatus.Scheduled })

        val withLive = replayingRepository(this, clock, live = FeedReplay("tripupdates-0700"), alerts = FeedReplay("alerts-0702"))
        val live = withLive.liveStatus(route, monday)
        val departures = Departure.resolve(trips, live, Freshness.of(live, clock.now()), isToday = true)
        assertEquals(TrainStatus.Delayed(5, at(7, 0)), departures.first { it.id == key }.status)
        assertFalse(departures.any { it.status is TrainStatus.Cancelled })
    }

    /**
     * GO's real Alerts feed (D91), modelled in `alerts-go-real.pb`: every informed entity sets agency, route, route type
     * and stop, the unused ones empty; a line notice names its route with an empty stop, and its active period starts when
     * GO posted it. Station and trip alerts, a bus route and other lines are not Lakeshore West notices.
     */
    @Test
    fun realGoFeedScopesNoticesToTheLine() = runTest {
        val feed = GtfsRealtimeFeed.decode(Samples.realtime("alerts-go-real"))
        assertEquals(listOf(GtfsRealtimeFeed.InformedEntity(routeId = "09261126-LW", stopId = "", hasTrip = false)), feed.alerts.first().informedEntities)

        val repository = replayingRepository(this, TestClock(at(7, 2, 30)), alerts = FeedReplay("alerts-go-real"))
        val notices = repository.lineNotices(lakeshore)
        assertEquals(listOf("532843", "533119"), notices.map { it.id })
        assertEquals("Lakeshore West - Track speed reductions", notices.first().text)
        assertEquals(ServiceDay(2026, 11, 7).date(13, 57), notices.first().reportedAt)
        assertEquals(at(6, 40), notices.last().reportedAt)

        assertEquals(listOf("532102"), repository.lineNotices(kitchener).map { it.id }, "Named with Barrie, by route GT")
    }

    /**
     * GO's real Alerts feed of Dec 2 (TT-266), modelled in `alerts-go-dec.pb`: a station's own notices name the line's
     * route with that station, so the repository keeps the stations; one notice comes twice, line-wide and station by
     * station, one space apart. An Oakville to Union rider sees the line's notices and Oakville's, once each, and none from
     * more than 30 days ago.
     */
    @Test
    fun decemberFeedShowsTheRidersNoticesOnce() = runTest {
        val clock = TestClock(at(7, 2, 30))
        val repository = replayingRepository(this, clock, alerts = FeedReplay("alerts-go-dec"))
        val notices = repository.lineNotices(lakeshore)
        assertEquals(9, notices.size, "Every one names Lakeshore West")
        assertEquals(setOf("CL", "OA", "BU"), notices.first { it.id == "534261" }.stations)
        assertEquals(emptySet(), notices.first { it.id == "533640" }.stations, "Line-wide")
        assertEquals(setOf("CF"), notices.first { it.id == "535048" }.stations, "Its trips are not stations")

        val oakville = Station("OA", "Oakville GO")
        val union = Station("UN", "Union Station GO")
        val shown = LineNotice.shown(notices, Route(oakville, union, lakeshore), clock.now())
        assertEquals(listOf("533640", "534261", "535232"), shown.map { it.id }, "Not West Harbour's, Exhibition's or the old one at Oakville")

        val mimico = Station("MI", "Mimico GO")
        val fromMimico = LineNotice.shown(notices, Route(mimico, union, lakeshore), clock.now())
        assertEquals(listOf(listOf("533640", "533642"), listOf("535232")), fromMimico.map { it.allIds }, "Mimico's copy is the same notice")
    }
}
