package ca.traintimes.app.push

import ca.traintimes.app.TrainTimesApplication
import ca.traintimes.shared.livecard.CardPush
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * FCM's messages (TT-300's data messages, D162): `type: alert` becomes a notification; `type: card` is the departure
 * card's start, update or end (TT-310, `DepartureCards`), whose start may arm Ride starts by itself with the app closed
 * (TT-318). A new token is registered with the alert server at once.
 */
class TrainTimesMessagingService : FirebaseMessagingService() {
    // Registration tokens until the move to installation ids (D169).
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        (application as? TrainTimesApplication)?.alerts?.tokenChanged()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val app = application as? TrainTimesApplication
        CardPush.of(message.data)?.let { push ->
            app?.cards?.receive(push)
            // A card's start comes at L − 30: with the app closed it may arm Ride starts by itself (TT-318), while Android
            // still lets a high-priority message start the location service. This thread waits for the look a while.
            if (push.event == CardPush.Event.START && message.priority == RemoteMessage.PRIORITY_HIGH) {
                app?.cardArrived(push.key)?.let { look -> runBlocking { withTimeoutOrNull(LOOK_WAIT_MS) { look.join() } } }
            }
        }
        val alert = PushAlert.of(message.data) ?: return
        TrainNotifications.post(this, alert)
    }
}

/** How long FCM's thread waits for a card's look before it lets the message go (the look runs on after it). */
private const val LOOK_WAIT_MS = 8_000L
