package ca.traintimes.shared.realtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield

/** Schedule and Trip details share each fetch; one screen going away never takes the other's answer with it. */
class SingleFlightTest {
    @Test
    fun callersAtTheSameTimeShareOneRun() = runTest {
        val flight = SingleFlight<Int>()
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        val first = async { flight.run { runs += 1; gate.await(); 7 } }
        val second = async { flight.run { runs += 1; 8 } }
        yield()
        gate.complete(Unit)
        assertEquals(listOf(7, 7), listOf(first.await(), second.await()))
        assertEquals(1, runs)
    }

    @Test
    fun aCancelledCallerLeavesTheOthersTheirAnswer() = runTest {
        val flight = SingleFlight<Int>()
        val started = CompletableDeferred<Unit>()
        val owner = async { flight.run { started.complete(Unit); awaitCancellation() } }
        started.await()
        val waiter = async { flight.run { 8 } }
        yield()
        owner.cancel()
        assertEquals(8, waiter.await(), "The waiter ran it again")
    }
}
