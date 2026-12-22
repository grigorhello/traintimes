package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.utc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/** TT-179 (D88): train positions from the alert server's `GET /v1/trains`. The iPhone's `RelayTrainPositionsTests` (the wrong train check's history comes with TT-317). */
class RelayTrainPositionsTest {
    private val monday = ServiceDay(2026, 11, 9)

    private val body = """
        {"timestamp":1762689600,"trains":[
          {"tripId":"20261109-LW-1713","startDate":"20261109","latitude":43.4467,"longitude":-79.6668,"stopped":true,"timestamp":1762689590},
          {"tripId":"20261109-LW-1015","latitude":43.6,"longitude":-79.5,"stopped":false}
        ]}
    """.trimIndent().encodeToByteArray()

    /** Counts downloads; [fails] makes the next ones throw. */
    private inner class Server {
        var calls = 0
        var fails = false

        fun download(): ByteArray {
            calls += 1
            if (fails) throw IllegalStateException("Bad server response")
            return body
        }
    }

    private fun key(trip: String, day: ServiceDay = monday) = TripKey(day, trip)

    @Test
    fun readsEachTrainsPositionAndTime() = runTest {
        val server = Server()
        val positions = RelayTrainPositions(TestClock(utc("2026-11-09T12:00:00Z"))) { server.download() }

        val train = positions.position(key("20261109-LW-1713"))
        assertEquals(GeoPoint(43.4467, -79.6668), train?.coordinate)
        assertEquals(Instant.fromEpochSeconds(1_762_689_590), train?.reportedAt)
        assertEquals(true, train?.hasVehicleTime)
        val noTime = positions.position(key("20261109-LW-1015"))
        assertEquals(Instant.fromEpochSeconds(1_762_689_600), noTime?.reportedAt, "the feed's time stands in")
        assertEquals(false, noTime?.hasVehicleTime, "and says so, so an automatic start never counts it (TT-242)")
        assertNull(positions.position(key("20261109-LW-1713", ServiceDay(2026, 11, 10))), "a start date of another service day is another train")
        assertNull(positions.position(key("20261109-LW-9999")))
        assertEquals(1, server.calls, "one fetch serves every trip")
    }

    @Test
    fun fetchesAgainAfter20SecondsAndGivesNothingWhileFailing() = runTest {
        val server = Server()
        val clock = TestClock(utc("2026-11-09T12:00:00Z"))
        val positions = RelayTrainPositions(clock) { server.download() }

        positions.position(key("20261109-LW-1713"))
        clock.advance(seconds = 19.0)
        positions.position(key("20261109-LW-1713"))
        assertEquals(1, server.calls)

        server.fails = true
        clock.advance(seconds = 1.0)
        assertNull(positions.position(key("20261109-LW-1713")))
        assertEquals(2, server.calls)

        server.fails = false
        clock.advance(seconds = 20.0)
        assertNotNull(positions.position(key("20261109-LW-1713")))
    }
}
