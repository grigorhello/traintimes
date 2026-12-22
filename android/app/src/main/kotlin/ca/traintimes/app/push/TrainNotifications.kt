package ca.traintimes.app.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import ca.traintimes.app.MainActivity
import ca.traintimes.app.R

/**
 * The notifications (D164 (i)): Train changes and Time to board at high importance (the iPhone's Time Sensitive), and
 * the Live card (the departure card, TT-310, and the ride's card, TT-314) at default importance, so only its first post and
 * its question make a sound; Your stop is next (TT-314) at high importance. The small icon is the app's mark.
 */
object TrainNotifications {
    const val TRAIN_CHANGES = "train_changes"
    const val LIVE_CARD = "live_card"
    const val TIME_TO_BOARD = "time_to_board"
    const val YOUR_STOP = "your_stop_next"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        fun channel(id: String, name: Int, description: Int, importance: Int) =
            NotificationChannel(id, context.getString(name), importance).apply { this.description = context.getString(description) }
        manager.createNotificationChannels(
            listOf(
                channel(TRAIN_CHANGES, R.string.android_channel_train_changes, R.string.android_channel_train_changes_description, NotificationManager.IMPORTANCE_HIGH),
                channel(TIME_TO_BOARD, R.string.android_channel_time_to_board, R.string.android_channel_time_to_board_description, NotificationManager.IMPORTANCE_HIGH),
                channel(LIVE_CARD, R.string.android_channel_live_card, R.string.android_channel_live_card_description, NotificationManager.IMPORTANCE_DEFAULT),
                channel(YOUR_STOP, R.string.android_channel_your_stop, R.string.android_channel_your_stop_description, NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    /** Shows an alert as the server wrote it; a tap opens its train's Trip details, or the My trains tab. */
    fun post(context: Context, alert: PushAlert) {
        if (alert.isDepartureQuestion) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .let { alert.link?.into(it) ?: it }
        val tap = PendingIntent.getActivity(context, alert.notificationId, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(context, TRAIN_CHANGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.ic_launcher_background))
            .setContentTitle(alert.title)
            .apply { if (alert.body.isNotEmpty()) setContentText(alert.body).setStyle(Notification.BigTextStyle().bigText(alert.body)) }
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        manager.notify(alert.notificationId, notification)
    }
}
