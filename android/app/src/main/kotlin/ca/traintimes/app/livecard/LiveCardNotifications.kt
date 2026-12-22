package ca.traintimes.app.livecard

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
import ca.traintimes.shared.livecard.CardKey
import ca.traintimes.shared.livecard.CardWords
import ca.traintimes.shared.livecard.DepartureCardContent
import kotlin.time.Instant

/**
 * The departure card as Android draws it (D164 (j), board 4 of the Android differences canvas): from Android 16 QPR2
 * (API 36.1, where Live Updates' API is public) a Live Update (an ongoing notification that asks to be promoted, with the
 * status bar chip, "11min", "Board" or the mark alone), before it the same ongoing notification with no chip. Standard style, two lines, not colourised; "On
 * board?" carries Yes and No as actions. A tap opens the train's Trip details; a swipe tells [LiveCardReceiver].
 */
class LiveCardNotifications(private val context: Context) : CardSurface {
    private val manager: NotificationManager? get() = context.getSystemService(NotificationManager::class.java)

    override val canShow: Boolean
        get() {
            val manager = manager ?: return false
            val channel = manager.getNotificationChannel(TrainNotifications.LIVE_CARD)
            return manager.areNotificationsEnabled() && channel?.importance != NotificationManager.IMPORTANCE_NONE
        }

    override fun show(key: CardKey, content: DepartureCardContent, leavesAt: Instant?, staleAt: Instant?, alerts: Boolean) {
        val manager = manager ?: return
        manager.notify(key.id, CARD_ID, build(context, key, content, staleAt, alerts))
    }

    override fun cancel(key: CardKey) {
        manager?.cancel(key.id, CARD_ID)
    }

    override fun boardNow(key: CardKey, title: String) {
        val manager = manager ?: return
        val notification = Notification.Builder(context, TrainNotifications.TIME_TO_BOARD)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.ic_launcher_background))
            .setContentTitle(title)
            .setContentIntent(open(context, key))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        manager.notify(key.id, BOARD_ID, notification)
    }

    override fun cancelBoard(key: CardKey) {
        manager?.cancel(key.id, BOARD_ID)
    }

    companion object {
        /** The card's notification id; its tag is the train's key, so each train has its own. */
        const val CARD_ID = 310
        const val BOARD_ID = 311

        /** The card's words from the app's resources (D164 (p)). */
        fun words(context: Context) = CardWords(
            platform = context.getString(R.string.android_card_platform, "%s"),
            platformPending = context.getString(R.string.android_card_platform_pending),
            boarding = context.getString(R.string.depart_boardingLabel),
            leavesIn = context.getString(R.string.android_card_leaves_in, "%s"),
            question = context.getString(R.string.depart_ask_question),
            boardChip = context.getString(R.string.android_card_board_chip),
        )

        /** The card's notification, as [show] posts it; tests read it back. */
        fun build(context: Context, key: CardKey, content: DepartureCardContent, staleAt: Instant?, alerts: Boolean): Notification {
            val builder = Notification.Builder(context, TrainNotifications.LIVE_CARD)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(context.getColor(R.color.ic_launcher_background))
                .setContentTitle(content.title)
                .setOngoing(true)
                // Only the card's first post sounds, as the iPhone's start does; the question's buzzes again.
                .setOnlyAlertOnce(!alerts)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentIntent(open(context, key))
                .setDeleteIntent(broadcast(context, key, LiveCardReceiver.ACTION_SWIPED))
            if (content.text.isNotEmpty()) builder.setContentText(content.text)
            staleAt?.let { (it.toEpochMilliseconds() - System.currentTimeMillis()).coerceAtLeast(1) }?.let(builder::setTimeoutAfter)
            if (content.asks) {
                val icon = Icon.createWithResource(context, R.drawable.ic_notification)
                val yes = PendingIntent.getActivity(
                    context,
                    "${key.id}|yes".hashCode(),
                    Intent(context, MainActivity::class.java)
                        .setAction(ACTION_YES)
                        .putExtra(EXTRA_KEY, key.id)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                builder.addAction(Notification.Action.Builder(icon, context.getString(R.string.detect_yes), yes).build())
                builder.addAction(Notification.Action.Builder(icon, context.getString(R.string.detect_no), broadcast(context, key, LiveCardReceiver.ACTION_NO)).build())
            }
            // Live Updates came with Android 16 QPR2 (API 36.1): before it the same card is an ordinary ongoing one.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                builder.setRequestPromotedOngoing(true)
                content.chip?.let(builder::setShortCriticalText)
            }
            return builder.build()
        }

        /** The card's tap: Trip details of its train (`trip_opened` with `source` `departure`). */
        const val ACTION_OPEN = "ca.traintimes.app.card.OPEN"
        /** "On board?"'s Yes: the train opens (ride mode is TT-314, #373). */
        const val ACTION_YES = "ca.traintimes.app.card.YES"
        const val EXTRA_KEY = "ca.traintimes.app.card.KEY"

        private fun open(context: Context, key: CardKey): PendingIntent = PendingIntent.getActivity(
            context,
            "${key.id}|open".hashCode(),
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN)
                .putExtra(EXTRA_KEY, key.id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun broadcast(context: Context, key: CardKey, action: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            "${key.id}|$action".hashCode(),
            Intent(context, LiveCardReceiver::class.java).setAction(action).putExtra(EXTRA_KEY, key.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
