package ca.traintimes.app.rating

import android.app.Activity
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.shared.feedback.FeedbackMessage
import ca.traintimes.shared.feedback.FeedbackSending
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.onboard.RideEndReason
import ca.traintimes.shared.rules.RatingMoment
import ca.traintimes.shared.rules.RatingRule
import ca.traintimes.shared.rules.RatingScreen
import com.google.android.play.core.review.ReviewManagerFactory
import kotlin.time.Instant

/**
 * The rating prompt's store and its one door (the iPhone's `RatingPrompt`, TT-287, D153; TT-311 on Android), one per
 * app: it counts the days of use, keeps when feedback was sent and the last ask, on device; [ask] is called by Schedule
 * after 2 s at rest and says whether to ask Google Play for its review prompt (D164 (g)). The rides that reached your
 * stop and a good ride's moment come with the ride (TT-314); a bad day once Not on it and the wrong train come (TT-316, TT-317).
 */
class RatingPrompt(
    private val preferences: SharedPreferences,
    private val clock: AppClock,
    /** This build's version ("1.0"). */
    private val version: String,
    /** False never asks by itself (tests); Settings › Testing still forces one. */
    private val asksByItself: Boolean,
) {
    private var openedAt: Instant? = null
    private var isAway = true

    /** Different days the app came to the front. */
    val daysUsed: Int get() = preferences.getInt(KEY_DAYS, 0)

    /** Real rides that reached your stop. */
    val rides: Int get() = preferences.getInt(KEY_RIDES, 0)

    /** Settings › Testing asked for the prompt on the next still Schedule. */
    val isForced: Boolean get() = preferences.getBoolean(KEY_FORCED, false)

    val history: RatingRule.History
        get() = RatingRule.History(
            daysUsed = daysUsed,
            version = version,
            askedVersion = preferences.getString(KEY_ASKED_VERSION, null),
            askedAt = instant(KEY_ASKED_AT),
            feedbackAt = instant(KEY_FEEDBACK_AT),
            badDay = preferences.getString(KEY_BAD_DAY, null)?.let(ServiceDay::parse),
            rideAt = instant(KEY_RIDE_AT),
            openedAt = openedAt,
        )

    /** Worth waiting on Schedule's rest at all: forced, or the rule could ask once Schedule is read. */
    val mayAsk: Boolean get() = isForced || (asksByItself && RatingRule.mayAsk(history, clock.now()))

    /** The app is in front: a new day counts once, and after a cold start or the background this is an arrival. */
    fun opened() {
        val now = clock.now()
        val today = ServiceDay.containing(now).toString()
        if (preferences.getString(KEY_LAST_DAY, null) != today) {
            preferences.edit().putInt(KEY_DAYS, daysUsed + 1).putString(KEY_LAST_DAY, today).apply()
        }
        if (isAway) {
            isAway = false
            openedAt = now
        }
    }

    fun wentToBackground() {
        isAway = true
    }

    /**
     * A real ride ended (the iPhone's `RatingPrompt.rideEnded`, TT-287, D153; TT-314): Not on it, the undo by itself and the
     * wrong train's ending spoil the day; one that reached your stop counts, and one less than 5 min late there leaves its
     * moment for the next arrival.
     */
    fun rideEnded(reason: RideEndReason, arrivedAt: Instant?, scheduledArrival: Instant?) {
        if (reason == RideEndReason.NOT_ON_IT || reason == RideEndReason.AUTO_UNDONE || reason == RideEndReason.WRONG_TRAIN) {
            markBadDay()
            return
        }
        if (arrivedAt == null) return
        val editor = preferences.edit().putInt(KEY_RIDES, rides + 1)
        val good = (reason == RideEndReason.ARRIVED || reason == RideEndReason.BY_RIDER) && scheduledArrival != null &&
            arrivedAt.secondsSince(scheduledArrival) < RatingRule.RIDE_LATE_LIMIT_SECONDS
        if (good) editor.putLong(KEY_RIDE_AT, clock.now().toEpochMilliseconds())
        editor.apply()
    }

    /** A bad day (a spoiled ride, a wrong train warning, TT-317): no ask today. */
    fun markBadDay() {
        preferences.edit().putString(KEY_BAD_DAY, ServiceDay.containing(clock.now()).toString()).apply()
    }

    /** The rider sent feedback: no ask for 14 days. */
    fun feedbackSent() {
        preferences.edit().putLong(KEY_FEEDBACK_AT, clock.now().toEpochMilliseconds()).apply()
    }

    /** Settings › Testing › Rating prompt: asks on the next still Schedule whatever the rule says, and is not counted. */
    fun askOnNextStill() {
        preferences.edit().putBoolean(KEY_FORCED, true).apply()
    }

    /**
     * Schedule has been at rest for 2 s showing [screen]: the moment to ask Play's prompt for, recorded and sent to
     * analytics (`rating_prompt_requested`), or null.
     */
    fun ask(screen: RatingScreen): RatingMoment? {
        val now = clock.now()
        val moment: RatingMoment
        if (isForced) {
            moment = RatingMoment.TESTING
            preferences.edit().remove(KEY_FORCED).apply()
        } else {
            if (!asksByItself) return null
            moment = RatingRule.moment(history, screen, now) ?: return null
            preferences.edit()
                .putString(KEY_ASKED_VERSION, version)
                .putLong(KEY_ASKED_AT, now.toEpochMilliseconds())
                .remove(KEY_RIDE_AT)
                .apply()
        }
        Analytics.track(AnalyticsEvent.ratingPromptRequested(moment.key, daysUsed, rides))
        return moment
    }

    private fun instant(key: String): Instant? =
        if (preferences.contains(key)) Instant.fromEpochMilliseconds(preferences.getLong(key, 0)) else null

    companion object {
        const val KEY_DAYS = "rating.days"
        const val KEY_LAST_DAY = "rating.lastDay"
        const val KEY_RIDES = "rating.rides"
        const val KEY_RIDE_AT = "rating.rideAt"
        const val KEY_BAD_DAY = "rating.badDay"
        const val KEY_FEEDBACK_AT = "rating.feedbackAt"
        const val KEY_ASKED_VERSION = "rating.askedVersion"
        const val KEY_ASKED_AT = "rating.askedAt"
        const val KEY_FORCED = "rating.forced"
    }
}

/** Asks the store for its review prompt: Google Play's In-App Review in the app, a recorder in tests. */
fun interface ReviewLauncher {
    fun launch(activity: Activity)
}

/**
 * Google Play's In-App Review (D164 (g)): Play decides whether its card shows (only in an app Play installed, and only
 * so often) and says neither whether it showed nor what was rated, so nothing follows it.
 */
object PlayReview : ReviewLauncher {
    override fun launch(activity: Activity) {
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnCompleteListener { request ->
            if (request.isSuccessful && !activity.isFinishing) manager.launchReviewFlow(activity, request.result)
        }
    }
}

/** The app's rating prompt and its review launcher, for Schedule's ask; null in screenshots and tests that leave it out. */
class RatingAccess(val prompt: RatingPrompt, val review: ReviewLauncher = PlayReview)

val LocalRatingPrompt = staticCompositionLocalOf<RatingAccess?> { null }

/** Feedback that went through counts for the rating prompt's quiet (the iPhone's `RatingNotingFeedbackSender`). */
class RatingNotingFeedbackSender(private val inner: FeedbackSending, private val rating: RatingPrompt) : FeedbackSending {
    override suspend fun send(message: FeedbackMessage) {
        inner.send(message)
        rating.feedbackSent()
    }
}
