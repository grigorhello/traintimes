package ca.traintimes.app.share

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent

/** Sends a shared train's words and link (TT-291, D160; TT-311): Android's own share sheet in the app (D164 (g)), a fake in tests. */
fun interface TrainSharing {
    fun share(text: String, url: String, surface: String)
}

/**
 * Android's share sheet with the train's words and its link on the next line, as one text: the target apps lay out the
 * link themselves. The sheet tells [ShareChosenReceiver] which app the rider picked, which is the moment the iPhone's
 * share sheet reports as sent (`train_shared`); a rider who backs out of the sheet sends nothing.
 */
class AndroidShareSheet(private val context: Context) : TrainSharing {
    override fun share(text: String, url: String, surface: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "$text\n$url")
        }
        // Mutable so the share sheet can fill in the chosen app; explicit, so nothing else can receive it.
        val chosen = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, ShareChosenReceiver::class.java).putExtra(ShareChosenReceiver.EXTRA_SURFACE, surface),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        try {
            context.startActivity(Intent.createChooser(send, null, chosen.intentSender).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // No share sheet on this phone: nothing to open.
        }
    }
}

/** Android's share sheet picked an app for the train: `train_shared`, never which app. */
class ShareChosenReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val surface = intent.getStringExtra(EXTRA_SURFACE) ?: return
        Analytics.track(AnalyticsEvent.trainShared(surface))
    }

    companion object {
        const val EXTRA_SURFACE = "ca.traintimes.app.share.SURFACE"
    }
}
