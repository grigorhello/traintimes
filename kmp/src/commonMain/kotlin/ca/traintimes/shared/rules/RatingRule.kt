package ca.traintimes.shared.rules

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.secondsSince
import kotlin.time.Instant

/** Why the phone's rating prompt was asked for (`rating_prompt_requested`, TT-287, D153; TT-311 on Android). */
enum class RatingMoment(val key: String) {
    /** The next arrival on Schedule after a real ride that ended at your stop less than 5 min late. */
    RIDE("ride"),

    /** Schedule with a switched-on My train today that left on time or is still on time. */
    MY_TRAIN("my_train"),

    /** Settings › Testing › Rating prompt. */
    TESTING("testing"),
}

/** What the rating rule reads from Schedule at rest. */
data class RatingScreen(
    /** Schedule shows today. */
    val isToday: Boolean,
    /** The shown day's data; null before the first load. */
    val freshness: Freshness?,
    /** Today's switched-on My trains on Schedule's route, by status; none on another day. */
    val myTrains: List<TrainStatus>,
)

/**
 * When Train Times asks the phone for its rating prompt (the iPhone's `RatingRule`, TT-287, D153), pure: the phone's own
 * prompt (Google Play's In-App Review on Android, D164 (g)), nothing of ours before it, at a good moment only. A good
 * moment is the next arrival on Schedule after a real ride that ended at your stop less than 5 min late, or Schedule with
 * a switched-on My train today that left or is still on time. Both need 3 different days of use and Schedule at rest for
 * 2 s (the caller waits). Never while a My train on Schedule is late or cancelled, offline, on a bad day (a wrong train
 * warning, or a ride ended as Not on it or undone by itself), or within 14 days of sending feedback; once per app version
 * and at most once in 120 days. On Android the ride and the bad day come with the ride (TT-314, TT-317): until then
 * [History.rideAt] and [History.badDay] stay null.
 */
object RatingRule {
    /** Different days of use before any ask. */
    const val DAYS_NEEDED = 3

    /** Schedule is still this long before the ask. */
    const val REST_MS = 2_000L

    /** A ride that reached your stop this late or later is no good moment. */
    const val RIDE_LATE_LIMIT_SECONDS = 5 * 60.0

    /** A good ride's moment waits this long for the rider's next arrival. */
    const val RIDE_MOMENT_LASTS_SECONDS = 24 * 60 * 60.0

    /** No ask this soon after the rider sent feedback. */
    const val QUIET_AFTER_FEEDBACK_SECONDS = 14 * 24 * 60 * 60.0

    /** At most one ask in this long, by our own count. */
    const val SPACING_SECONDS = 120 * 24 * 60 * 60.0

    /** What the store remembers. */
    data class History(
        val daysUsed: Int = 0,
        /** This build's version ("1.0.1"). */
        val version: String,
        val askedVersion: String? = null,
        val askedAt: Instant? = null,
        val feedbackAt: Instant? = null,
        /** A wrong train warning, or a ride ended as Not on it or undone by itself, on that day. */
        val badDay: ServiceDay? = null,
        /** When a good ride ended; null once asked or with none. */
        val rideAt: Instant? = null,
        /** When the app last came to the front from away (a cold start or back from the background). */
        val openedAt: Instant? = null,
    )

    /** Whether anything could ask now, before Schedule is read: the days, the version, the 120 days, the bad day and the quiet after feedback. */
    fun mayAsk(history: History, now: Instant): Boolean {
        if (history.daysUsed < DAYS_NEEDED || history.askedVersion == history.version) return false
        history.askedAt?.let { if (now.secondsSince(it) < SPACING_SECONDS) return false }
        history.feedbackAt?.let { if (now.secondsSince(it) < QUIET_AFTER_FEEDBACK_SECONDS) return false }
        return history.badDay != ServiceDay.containing(now)
    }

    /** The good moment Schedule at rest is, or null. */
    fun moment(history: History, screen: RatingScreen, now: Instant): RatingMoment? {
        if (!mayAsk(history, now)) return null
        val freshness = screen.freshness ?: return null
        if (freshness is Freshness.Offline) return null
        if (screen.myTrains.any(::isLateOrCancelled)) return null
        val rideAt = history.rideAt
        val openedAt = history.openedAt
        if (rideAt != null && openedAt != null && openedAt > rideAt && now.secondsSince(rideAt) < RIDE_MOMENT_LASTS_SECONDS) {
            return RatingMoment.RIDE
        }
        if (screen.isToday && freshness.isLive && screen.myTrains.any(::isOnTime)) return RatingMoment.MY_TRAIN
        return null
    }

    /** "On time" on the card: fresh live data says so, or says nothing about the train. */
    private fun isOnTime(status: TrainStatus) = status == TrainStatus.OnTime || status == TrainStatus.Scheduled

    private fun isLateOrCancelled(status: TrainStatus) =
        status is TrainStatus.Delayed || status is TrainStatus.Cancelled || status == TrainStatus.StopSkipped
}
