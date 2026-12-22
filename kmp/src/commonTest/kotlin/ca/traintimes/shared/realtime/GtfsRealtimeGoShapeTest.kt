package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.realtime.GtfsRealtimeFeed.Event
import ca.traintimes.shared.realtime.GtfsRealtimeFeed.StopTimeUpdate
import ca.traintimes.shared.realtime.GtfsRealtimeFeed.TripUpdate
import ca.traintimes.shared.schedule.GtfsTimetable
import ca.traintimes.shared.support.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/**
 * The shape of GO's real TripUpdates feed (TT-131, D89): departures only, with the delay and the time at every stop still
 * ahead, the last stop included, and no arrivals; stops already left dropped; a cancelled trip CANCELED with every stop
 * SKIPPED. Modelled on 20261113-LW-1031, Oakville to Aldershot. The iPhone's `GTFSRealtimeGoShapeTests`.
 */
class GtfsRealtimeGoShapeTest {
    private val day = ServiceDay(2026, 11, 13)

    private fun at(hour: Int, minute: Int, second: Int = 0): Instant = day.at(hour, minute, second)

    /** The trip from Clarkson to Aldershot, ridden from Oakville (OA) to Aldershot (AL); GO's arrivals equal its departures. */
    private val call: GtfsTimetable.Call
        get() {
            val times = listOf(at(19, 53), at(20, 0), at(20, 6), at(20, 12), at(20, 19), at(20, 27))
            return GtfsTimetable.Call("20261113-LW-1031", listOf("CL", "OA", "BO", "AP", "BU", "AL"), times, times, from = 1, to = 5)
        }

    private fun departure(stop: String, time: Instant, delay: Int) = StopTimeUpdate(stopId = stop, departure = Event(delay, time))

    @Test
    fun theDestinationsDepartureIsItsArrivalEstimate() {
        val update = TripUpdate(
            tripId = "20261113-LW-1031",
            startDate = "20261113",
            stopTimeUpdates = listOf(
                departure("OA", at(20, 1, 16), 76), departure("BO", at(20, 7, 16), 76),
                departure("AP", at(20, 13, 16), 76), departure("BU", at(20, 20, 16), 76),
                departure("AL", at(20, 28, 16), 76),
            ),
            timestamp = at(19, 54, 59),
        )
        val live = assertNotNull(update.live(call, at(19, 55, 2)))
        assertEquals(at(20, 1, 16), live.expectedDeparture)
        assertEquals(at(20, 28, 16), live.expectedArrival, "GO posts no arrivals: Aldershot's departure is the estimate")
        assertEquals(1, live.delayMinutes)
    }

    @Test
    fun anArrivalStillWinsOverTheDeparture() {
        val last = departure("AL", at(20, 29), 120).copy(arrival = Event(time = at(20, 28)))
        val update = TripUpdate(tripId = "20261113-LW-1031", stopTimeUpdates = listOf(departure("OA", at(20, 1), 60), last))
        assertEquals(at(20, 28), update.live(call, at(19, 55))?.expectedArrival)
    }

    @Test
    fun aCarriedDelayIsStillNoArrivalEstimate() {
        val update = TripUpdate(tripId = "20261113-LW-1031", stopTimeUpdates = listOf(departure("OA", at(20, 5), 300)))
        assertNull(update.live(call, at(19, 55))?.expectedArrival)
    }

    @Test
    fun aCancelledTripWithEveryStopSkippedIsCancelled() {
        val skipped = call.stops.map { StopTimeUpdate(stopId = it, departure = Event(delay = 0), relationship = StopTimeUpdate.Relationship.SKIPPED) }
        val update = TripUpdate(tripId = "20261113-LW-1031", isCancelled = true, stopTimeUpdates = skipped, timestamp = at(18, 39, 52))
        val live = assertNotNull(update.live(call, at(19, 55)))
        assertTrue(live.isCancelled)
        assertFalse(live.isStopSkipped)
        assertEquals(at(18, 39, 52), live.reportedAt)
    }
}
