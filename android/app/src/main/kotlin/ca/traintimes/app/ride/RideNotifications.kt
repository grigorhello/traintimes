package ca.traintimes.app.ride

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import ca.traintimes.app.MainActivity
import ca.traintimes.app.R
import ca.traintimes.app.push.TrainNotifications
import ca.traintimes.app.wrongtrain.WrongTrainNotice
import ca.traintimes.app.wrongtrain.WrongTrainShowing
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RideCardContent
import ca.traintimes.shared.onboard.WrongTrainWarning
import kotlin.math.roundToInt

/**
 * The ride's card as Android draws it (D164 (k), TT-314): from Android 16 a `ProgressStyle` notification, one point per stop
 * and the line filled up to the train, the train mark riding it; from Android 16 QPR2 (API 36.1) it asks to be promoted to a
 * Live Update with its status bar chip ("11min"). Before Android 16 the same ongoing card with a plain progress bar. It is
 * also the location service's notification while the ride reads the phone's location ([RideLocationService]). "Your stop
 * is next" is its own heads-up notification. A tap opens the ride.
 */
class RideNotifications(private val context: Context) : RideCardSurface, WrongTrainShowing {
    private val manager: NotificationManager? get() = context.getSystemService(NotificationManager::class.java)

    /** The card as last posted, its bar to the step it draws: the same card is not posted again each second. */
    private var posted: RideCardContent? = null

    /** The ride the card shows, and its content as last given, for when a wrong train warning gives the card back. */
    private var shownKey: TripKey? = null
    private var content: RideCardContent? = null

    /** The wrong train warning that holds the card (TT-317): the ride's updates wait under it. */
    private var wrong: Ride? = null

    override fun show(key: TripKey, content: RideCardContent) {
        shownKey = key
        this.content = content
        if (wrong?.tripKey == key) return
        val shown = content.copy(progress = (content.progress * STEP).roundToInt().toDouble() / STEP)
        if (shown == posted && latest != null) return
        posted = shown
        val notification = build(context, content)
        latest = notification
        val manager = manager ?: return
        if (!manager.areNotificationsEnabled()) return
        manager.notify(RIDE_ID, notification)
    }

    /**
     * The wrong train warning takes the ride's card over (D164 (k), TT-317): "Wrong train?", its line, the "Check" chip and
     * its two answers, alerting on each of the five beats off screen; null gives the card back to the ride at once.
     */
    override fun showWrong(ride: Ride, warning: WrongTrainWarning?, body: String, alerts: Boolean): Boolean {
        if (warning == null) {
            if (wrong != ride) return false
            wrong = null
            posted = null
            val key = shownKey ?: return true
            content?.let { show(key, it) }
            return true
        }
        val manager = manager ?: return false
        if (shownKey != ride.tripKey || latest == null || !manager.areNotificationsEnabled()) return false
        // A blocked card channel shows nothing: the warning goes as its own notification instead.
        if (manager.getNotificationChannel(TrainNotifications.LIVE_CARD)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        wrong = ride
        val notification = WrongTrainNotice.card(context, warning, body, alerts, open(context))
        latest = notification
        manager.notify(RIDE_ID, notification)
        return true
    }

    override fun yourStopIsNext(key: TripKey) {
        val manager = manager ?: return
        if (!manager.areNotificationsEnabled()) return
        val notification = Notification.Builder(context, TrainNotifications.YOUR_STOP)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.ic_launcher_background))
            .setContentTitle(context.getString(R.string.notif_arriving_title))
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        manager.notify(STOP_ID, notification)
    }

    override fun end() {
        latest = null
        posted = null
        shownKey = null
        content = null
        wrong = null
        RideLocationService.stop(context)
        manager?.cancel(RIDE_ID)
        manager?.cancel(STOP_ID)
    }

    companion object {
        const val RIDE_ID = 314
        const val STOP_ID = 315

        /** The ride card's tap: the ride opens over Schedule. */
        const val ACTION_RIDE = "ca.traintimes.app.ride.OPEN"

        /** The card as last posted: the location service shows it as its own. */
        @Volatile var latest: Notification? = null
            private set

        /** The card for [content], as [show] posts it; tests read it back. */
        fun build(context: Context, content: RideCardContent): Notification {
            val accent = context.getColor(R.color.ic_launcher_background)
            val builder = Notification.Builder(context, TrainNotifications.LIVE_CARD)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(accent)
                .setContentTitle(content.title)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setContentIntent(open(context))
            if (content.text.isNotEmpty()) builder.setContentText(content.text)
            val stops = content.points.coerceAtLeast(2)
            val progress = (content.progress * STEP).roundToInt().coerceIn(0, (stops - 1) * STEP)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                val style = Notification.ProgressStyle()
                    .setStyledByProgress(true)
                    .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_notification))
                    .setProgressSegments(List(stops - 1) { Notification.ProgressStyle.Segment(STEP).setColor(accent) })
                    .setProgressPoints(List(stops) { Notification.ProgressStyle.Point(it * STEP).setColor(accent) })
                    .setProgress(progress)
                builder.setStyle(style)
            } else {
                builder.setProgress((stops - 1) * STEP, progress, false)
            }
            // Live Updates came with Android 16 QPR2 (API 36.1): before it the same card is an ordinary ongoing one.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                builder.setRequestPromotedOngoing(true)
                content.chip?.let(builder::setShortCriticalText)
            }
            return builder.build()
        }

        /** Before the first card (the service must show one at once): "You’re on board". */
        fun placeholder(context: Context): Notification = Notification.Builder(context, TrainNotifications.LIVE_CARD)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.ic_launcher_background))
            .setContentTitle(context.getString(R.string.onboard_youreOnBoard))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open(context))
            .build()

        /** The location service's notification while Ride starts by itself watches a train (TT-316, D177). */
        fun watching(context: Context): Notification = Notification.Builder(context, TrainNotifications.LIVE_CARD)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.ic_launcher_background))
            .setContentTitle(context.getString(R.string.settings_auto_ride))
            .setContentText(context.getString(R.string.autoride_strip_body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // No sound or buzz when a watch arms: the automatic ride adds no feedback of its own (D120). A notification in
            // a group that alerts only for its summary never alerts (what NotificationCompat's setSilent does).
            .setGroup(WATCHING_GROUP)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
            .setContentIntent(open(context))
            .build()

        /** Each stop's share of the bar. */
        private const val STEP = 100

        private const val WATCHING_GROUP = "autoride.watching"

        private fun open(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            RIDE_ID,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_RIDE)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
