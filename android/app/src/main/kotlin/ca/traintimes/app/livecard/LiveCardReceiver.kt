package ca.traintimes.app.livecard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ca.traintimes.app.TrainTimesApplication
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.PostHogAnalytics

/**
 * The departure card's answers that need no screen (TT-310): "On board?"'s No (the card goes without opening the app,
 * the iPhone's `DeclineDepartureIntent`) and the rider's swipe (the card's delete intent).
 */
class LiveCardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(LiveCardNotifications.EXTRA_KEY) ?: return
        val cards = (context.applicationContext as? TrainTimesApplication)?.cards ?: return
        when (intent.action) {
            ACTION_NO -> {
                // The app may not be running: its answer still counts.
                if (Analytics.tracker == null) PostHogAnalytics.start(context)?.let(Analytics::start)
                cards.answered(id, yes = false)
            }
            ACTION_SWIPED -> cards.swiped(id)
        }
    }

    companion object {
        const val ACTION_NO = "ca.traintimes.app.card.NO"
        const val ACTION_SWIPED = "ca.traintimes.app.card.SWIPED"
    }
}
