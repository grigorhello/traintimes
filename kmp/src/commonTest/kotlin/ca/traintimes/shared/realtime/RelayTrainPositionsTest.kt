package ca.traintimes.shared.realtime

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.onboard.TrainPositionHistory
import ca.traintimes.shared.support.TestClock
import ca.traintimes.shared.support.utc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/** TT-179 (D88): train positions from the alert server's `GET /v1/trains`. The iPhone's `RelayTrainPositionsTests`, with the wrong train check's history (TT-251, D127). */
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
    // The history (TT-251, D127)

    /** A body with train A at [time] (seconds after the feed's 1762689600) and train B with no time of its own. */
    private fun body(time: Long, latitude: Double = 43.44): ByteArray = """
        {"timestamp":${1_762_689_600 + time},"trains":[
          {"tripId":"20261109-LW-1713","startDate":"20261109","latitude":$latitude,"longitude":-79.66,"timestamp":${1_762_689_600 + time}},
          {"tripId":"20261109-LW-1015","latitude":43.6,"longitude":-79.5}
        ]}
    """.trimIndent().encodeToByteArray()

    /** Serves the next body each call; [fails] makes the next ones throw. Counts the fast calls apart. */
    private class Feed(bodies: List<ByteArray>) {
        private val bodies = bodies.toMutableList()
        var fails = false
        var calls = 0
            private set
        var fastCalls = 0
            private set

        fun download(fast: Boolean): ByteArray {
            calls += 1
            if (fast) fastCalls += 1
            if (fails) throw IllegalStateException("Bad server response")
            return if (bodies.size > 1) bodies.removeAt(0) else bodies[0]
        }
    }

    @Test
    fun keepsTheLastFourTimedPositionsOfEachTrainAcrossAFailedFetch() = runTest {
        // Five fetches, the train's own time new in each but one.
        val feed = Feed(listOf(body(0), body(20), body(20), body(40), body(60), body(80)))
        val clock = TestClock(Instant.fromEpochSeconds(1_762_689_605))
        val positions = RelayTrainPositions(clock, { feed.download(fast = true) }) { feed.download(fast = false) }
        var history = TrainPositionHistory()
        repeat(6) {
            history = positions.positions(monday, fast = false)
            clock.advance(seconds = 20.0)
        }
        val timed = history.timed["20261109-LW-1713"].orEmpty()
        assertEquals(
            listOf(1_762_689_620L, 1_762_689_640L, 1_762_689_660L, 1_762_689_680L), timed.map { it.position.reportedAt.epochSeconds },
            "the last four, a repeated vehicle time once",
        )
        assertEquals(Instant.fromEpochSeconds(1_762_689_605 + 100), timed.lastOrNull()?.readAt, "each stamped with when it was read")
        assertNull(history.timed["20261109-LW-1015"], "a position with no time of its own is not timed")
        assertEquals(false, history.latest["20261109-LW-1015"]?.position?.hasVehicleTime, "but is the latest of any kind")

        feed.fails = true
        history = positions.positions(monday, fast = false)
        assertEquals(4, history.timed["20261109-LW-1713"]?.size, "a failed fetch keeps the history")
        assertNull(positions.position(key("20261109-LW-1713")), "while one position still gives nothing, as before")
        val otherDay = positions.positions(ServiceDay(2026, 11, 10), fast = false)
        assertTrue(otherDay.timed.isEmpty(), "a start date of another service day is another train")
    }

    @Test
    fun theFastFormIsReusedFor10Seconds() = runTest {
        val feed = Feed(listOf(body(0)))
        val clock = TestClock(Instant.fromEpochSeconds(1_762_689_605))
        val positions = RelayTrainPositions(clock, { feed.download(fast = true) }) { feed.download(fast = false) }
        positions.positions(monday, fast = true)
        clock.advance(seconds = 9.0)
        positions.positions(monday, fast = true)
        assertEquals(1, feed.fastCalls)
        clock.advance(seconds = 1.0)
        positions.positions(monday, fast = true)
        assertEquals(2, feed.fastCalls, "10 s on, the fast form fetches again")
        clock.advance(seconds = 15.0)
        positions.position(key("20261109-LW-1713"))
        assertEquals(2, feed.calls, "the ordinary form reuses any fetch for 20 s")
        assertTrue(Relay.TRAINS_FAST.endsWith("/v1/trains?fresh=15"))
    }
}
