package ca.traintimes.shared.realtime

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The app's one way out to the network, given to every store (the Android app passes its HTTP client, tests a fake):
 * the body of a GET, or an exception for anything but a 200. A dead connection should give up within about 10 s, so
 * Offline shows within seconds.
 */
fun interface HttpGet {
    suspend fun get(url: String): ByteArray
}

/**
 * The alert server, which relays GO's live feeds and holds the Metrolinx key (TT-179, D88): the app ships no key.
 * Its paths are the iPhone's.
 */
object Relay {
    const val PRODUCTION = "https://alerts.traintimes.ca"

    /** GO's TripUpdates, at most 30 s old (TT-131, D36). */
    const val TRIP_UPDATES = "$PRODUCTION/v1/live/trip-updates"

    /** GO's service alerts, for line notices (TT-132, D37). */
    const val ALERTS = "$PRODUCTION/v1/live/alerts"

    /** GO's departures board for one station, which posts its platforms (TT-225, D104): `?stop=UN`. */
    const val PLATFORMS = "$PRODUCTION/v1/live/platforms"

    /** Where GO's train feed places each train (TT-179). */
    const val TRAINS = "$PRODUCTION/v1/trains"

    /** The fast form while the phone moves (TT-251): a copy of GO's feed at most 15 s old. */
    const val TRAINS_FAST = "$TRAINS?fresh=15"
}

/**
 * One run of [work] however many callers ask at the same time (the iPhone's shared `Task`): the others wait for its answer.
 * A caller that is cancelled while it runs the work does not cancel the others: one of them runs it again.
 */
internal class SingleFlight<T> {
    private class Abandoned : Exception("the caller running it was cancelled")

    private val mutex = Mutex()
    private var running: CompletableDeferred<T>? = null

    suspend fun isRunning(): Boolean = mutex.withLock { running != null }

    suspend fun run(work: suspend () -> T): T {
        while (true) {
            var owns = false
            val flight = mutex.withLock {
                running ?: CompletableDeferred<T>().also {
                    running = it
                    owns = true
                }
            }
            if (!owns) {
                try {
                    return flight.await()
                } catch (_: Abandoned) {
                    continue
                }
            }
            val outcome = runCatching { work() }
            // Cleared before the waiters hear, so one that runs it again starts a new flight.
            withContext(NonCancellable) { mutex.withLock { if (running === flight) running = null } }
            val value = outcome.getOrElse { error ->
                flight.completeExceptionally(if (error is CancellationException) Abandoned() else error)
                throw error
            }
            flight.complete(value)
            return value
        }
    }
}

/** Runs [block], turning any failure but a cancellation into null. */
internal suspend fun <T> orNull(block: suspend () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
