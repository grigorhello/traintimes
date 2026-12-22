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
 * The notifications (D164 (i)): one channel so far, Train changes, at high importance (the iPhone's Time Sensitive);
 * Time to board, Your stop is next and the Live card come with TT-310 and TT-314. The small icon is the app's mark.
 */
object TrainNotifications {
    const val TRAIN_CHANGES = "train_changes"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(TRAIN_CHANGES, context.getString(R.string.android_channel_train_changes), NotificationManager.IMPORTANCE_HIGH)
        channel.description = context.getString(R.string.android_channel_train_changes_description)
        manager.createNotificationChannel(channel)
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
