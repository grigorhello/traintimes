package ca.traintimes.shared.onboard

import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.formatter.TimeFormatter
import kotlin.math.floor
import kotlin.time.Instant

/**
 * The ride card's words and progress on Android (D164 (k), TT-314; the iPhone's Live Activity while riding): one point per
 * stop of the ride, the line filled up to the train; skipped stations and the express bolt are left out. Title "Clarkson in
 * 11 min", "Clarkson is next · 5 min", "Arriving at Clarkson · 1 min", "This is Clarkson", then the arrival wish 5 s after
 * your stop; the second line "Arrives 5:43 PM", with the delay only when late. No green card at your stop.
 */
data class RideCardContent(
    val title: String,
    val text: String,
    /** The status bar chip's words ("11min"), 7 characters at most; null shows the mark alone. */
    val chip: String?,
    /** One point per stop of the ride. */
    val points: Int,
    /** Where the train is, in stops from the first (0) to your stop (`points - 1`). */
    val progress: Double,
    val isComplete: Boolean,
) {
    companion object {
        private const val SEPARATOR = " · "
        private const val CHIP_MAX = 7

        /** The card at [now] (the engine's clock). [wish]: the arrival wish's words once it shows. */
        fun of(plan: RidePlan, state: RideState, now: Instant, formatter: TimeFormatter, wish: String? = null): RideCardContent? {
            val details = RideDetails.of(plan, state, now, formatter) ?: return null
            val times = RideTimes.of(plan, state) ?: return null
            val last = times.last
            val title = when {
                details.isComplete -> wish ?: details.kicker
                details.moment == RideDetails.Moment.ARRIVING || details.yoursIsNext -> details.kicker + SEPARATOR + details.countdown
                else -> details.kicker + " " + details.countdown
            }
            val arrives = Copy.text("depart.arrivesLabel") + " " + formatter.time(times.time(last))
            val text = if (details.isComplete) "" else listOfNotNull(arrives, details.late).joinToString(SEPARATOR)
            // The train between stops, counted in the ride's own stops: the skipped stations are not points.
            val progress = when (details.moment) {
                RideDetails.Moment.AT_YOUR_STOP -> last.toDouble()
                RideDetails.Moment.AT_STATION -> times.passed.toDouble()
                else -> times.passed + times.fraction(times.passed, now)
            }
            val chip = if (details.isComplete) null else details.countdown.replace(" ", "").takeIf { it.length <= CHIP_MAX }
            return RideCardContent(title, text, chip, plan.stops.size, progress.coerceIn(0.0, last.toDouble()), details.isComplete)
        }

        /** The stop the card's line is filled up to: whole stops behind the train. */
        fun filledStops(progress: Double): Int = floor(progress).toInt()
    }
}
