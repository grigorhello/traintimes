package ca.traintimes.app.push

import ca.traintimes.app.TrainTimesApplication
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * FCM's messages (TT-300's data messages, D162): `type: alert` becomes a notification; `type: card`, the Live Update,
 * waits for TT-310. A new token is registered with the alert server at once.
 */
class TrainTimesMessagingService : FirebaseMessagingService() {
    // Registration tokens until the move to installation ids (D169).
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        (application as? TrainTimesApplication)?.alerts?.tokenChanged()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val alert = PushAlert.of(message.data) ?: return
        TrainNotifications.post(this, alert)
    }
}
