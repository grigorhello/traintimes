package ca.traintimes.shared.models

import kotlin.math.roundToLong
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext

/** GO trains run on Toronto time, whatever time zone the phone is in (D17). */
object GoTime {
    val zone: TimeZone = TimeZoneContext.System.get("America/Toronto")
}

/** The app's clock (the iPhone's `AppClock`): the system clock in the app, a fixed or stepped one in tests. */
fun interface AppClock {
    fun now(): Instant
}

/** The device clock. */
object SystemClock : AppClock {
    override fun now(): Instant = Clock.System.now()
}

/** Seconds from `other` to this moment, as the iPhone's `timeIntervalSince` counts them: negative when earlier. */
fun Instant.secondsSince(other: Instant): Double = (this - other).toDouble(DurationUnit.SECONDS)

/** The moment `seconds` after this one, as the iPhone's `addingTimeInterval`. */
fun Instant.plusSeconds(seconds: Double): Instant = this + seconds.seconds

/** A moment from seconds since 1970, which the relay's JSON writes. */
fun instantOfEpochSeconds(seconds: Double): Instant = Instant.fromEpochMilliseconds((seconds * 1000).roundToLong())
