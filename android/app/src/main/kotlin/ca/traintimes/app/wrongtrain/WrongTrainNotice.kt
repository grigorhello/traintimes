package ca.traintimes.app.wrongtrain

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import ca.traintimes.app.MainActivity
import ca.traintimes.app.R
import ca.traintimes.app.TrainTimesApplication
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.analytics.PostHogAnalytics
import ca.traintimes.app.push.TrainNotifications
import ca.traintimes.app.ride.RideNotifications
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.WrongTrainSurface
import ca.traintimes.shared.onboard.WrongTrainWarning

/**
 * The wrong train warning in the notification shade (D127, D164 (k); TT-317): the ride's card taken over ([card], posted by
 * [RideNotifications] under the ride's id, a Live Update with the "Check" chip from API 36.1), or, with no ride card, one
 * notification of its own on Train changes ([WrongTrainNotifier]). Both carry "Trains from Oakville", which opens the app
 * on the way back, and "I’m fine", which answers without opening it ([WrongTrainReceiver]).
 */
object WrongTrainNotice {
    /** The notification's own id (no ride card to carry the warning). */
    const val NOTICE_ID = 317

    /** "Trains from …" (opens the app), "I’m fine" (the receiver) and the notification's tap (opens the app). */
    const val ACTION_TRAINS = "ca.traintimes.app.wrong.TRAINS"
    const val ACTION_FINE = "ca.traintimes.app.wrong.FINE"
    const val ACTION_OPEN = "ca.traintimes.app.wrong.OPEN"

    /** `notification_opened`'s `kind` for the warning's notification. */
    const val ANALYTICS_KIND = "wrong_train"

    private const val EXTRA_TRIP = "ca.traintimes.app.wrong.TRIP"
    private const val EXTRA_DATE = "ca.traintimes.app.wrong.DATE"
    private const val EXTRA_FROM = "ca.traintimes.app.wrong.FROM"
    private const val EXTRA_TO = "ca.traintimes.app.wrong.TO"
    private const val EXTRA_NEXT = "ca.traintimes.app.wrong.NEXT"
    private const val EXTRA_SURFACE = "ca.traintimes.app.wrong.SURFACE"

    /** An answer as an intent carried it: the train, X's next stop and where it was tapped. */
    data class Answer(val ride: Ride, val nextStopId: String, val surface: WrongTrainSurface)

    fun answer(intent: Intent?): Answer? {
        intent ?: return null
        val trip = intent.getStringExtra(EXTRA_TRIP) ?: return null
        val from = intent.getStringExtra(EXTRA_FROM) ?: return null
        val to = intent.getStringExtra(EXTRA_TO) ?: return null
        val date = intent.getIntExtra(EXTRA_DATE, 0).takeIf { it > 0 } ?: return null
        val surface = WrongTrainSurface.entries.firstOrNull { it.value == intent.getStringExtra(EXTRA_SURFACE) } ?: WrongTrainSurface.CARD
        return Answer(Ride(trip, date, from, to), intent.getStringExtra(EXTRA_NEXT).orEmpty(), surface)
    }

    private fun Intent.carrying(warning: WrongTrainWarning, surface: WrongTrainSurface): Intent = putExtra(EXTRA_TRIP, warning.ride.tripId)
        .putExtra(EXTRA_DATE, warning.ride.serviceDate)
        .putExtra(EXTRA_FROM, warning.ride.originId)
        .putExtra(EXTRA_TO, warning.ride.destinationId)
        .putExtra(EXTRA_NEXT, warning.nextStopId)
        .putExtra(EXTRA_SURFACE, surface.value)

    /**
     * The ride's card taken over: "Wrong train?", its line, the "Check" chip, and the two answers; [alerts] makes this post
     * sound and buzz (the five beats off screen), else it changes silently. Its tap opens the ride, as the card's does.
     */
    fun card(context: Context, warning: WrongTrainWarning, body: String, alerts: Boolean, open: PendingIntent): Notification {
        val builder = base(context, TrainNotifications.LIVE_CARD, warning, body, WrongTrainSurface.CARD)
            .setOngoing(true)
            .setOnlyAlertOnce(!alerts)
            .setShowWhen(false)
            .setContentIntent(open)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            builder.setRequestPromotedOngoing(true)
            builder.setShortCriticalText(context.getString(R.string.android_wrong_chip))
        }
        return builder.build()
    }

    /** The warning's own notification, on Train changes (a heads-up), with no ride card to carry it. */
    fun notification(context: Context, warning: WrongTrainWarning, body: String): Notification =
        base(context, TrainNotifications.TRAIN_CHANGES, warning, body, WrongTrainSurface.NOTIFICATION)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    REQUEST_OPEN,
                    Intent(context, MainActivity::class.java)
                        .setAction(ACTION_OPEN)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()

    private fun base(context: Context, channel: String, warning: WrongTrainWarning, body: String, surface: WrongTrainSurface): Notification.Builder {
        val icon = Icon.createWithResource(context, R.drawable.ic_notification)
        val trains = PendingIntent.getActivity(
            context,
            REQUEST_TRAINS + surface.ordinal,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_TRAINS)
                .carrying(warning, surface)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val fine = PendingIntent.getBroadcast(
            context,
            REQUEST_FINE + surface.ordinal,
            Intent(context, WrongTrainReceiver::class.java).setAction(ACTION_FINE).carrying(warning, surface),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.ic_launcher_background))
            .setContentTitle(warning.title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setCategory(Notification.CATEGORY_STATUS)
            .addAction(Notification.Action.Builder(icon, warning.trainsTitle, trains).build())
            .addAction(Notification.Action.Builder(icon, context.getString(R.string.wrong_fine), fine).build())
    }

    private const val REQUEST_TRAINS = 3170
    private const val REQUEST_FINE = 3180
    private const val REQUEST_OPEN = 3190
}

/** The warning's notification on the phone, when no ride card carries it. */
class WrongTrainNotifier(private val context: Context) : WrongTrainNotifying {
    private val manager: NotificationManager? get() = context.getSystemService(NotificationManager::class.java)

    override fun post(warning: WrongTrainWarning, body: String) {
        val manager = manager ?: return
        if (!manager.areNotificationsEnabled()) return
        manager.notify(WrongTrainNotice.NOTICE_ID, WrongTrainNotice.notification(context, warning, body))
    }

    override fun remove() {
        manager?.cancel(WrongTrainNotice.NOTICE_ID)
    }
}

/** "I’m fine" on the card or the notification: answered without opening the app (the iPhone's `WrongTrainFineIntent`). */
class WrongTrainReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WrongTrainNotice.ACTION_FINE) return
        val answer = WrongTrainNotice.answer(intent) ?: return
        val app = context.applicationContext as? TrainTimesApplication ?: return
        // The app may not be running: its answer still counts.
        if (Analytics.tracker == null) PostHogAnalytics.start(context)?.let(Analytics::start)
        if (answer.surface == WrongTrainSurface.NOTIFICATION) {
            Analytics.track(AnalyticsEvent.notificationOpened(WrongTrainNotice.ANALYTICS_KIND, action = "fine"))
        }
        app.wrongTrain.fine(answer.ride, answer.surface)
    }
}
