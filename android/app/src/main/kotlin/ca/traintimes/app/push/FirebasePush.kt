package ca.traintimes.app.push

import android.content.Context
import ca.traintimes.app.BuildConfig
import ca.traintimes.app.alerts.PushTokens
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Firebase Cloud Messaging, started by hand from the Firebase config the build reads from `android/app/google-services.json`
 * (TT-306, D169; no Google services plugin). Until that file is in the repo the build carries empty values: nothing
 * starts, no token comes, and an alert cannot be saved ("Couldn't add the train"). Auto-init is off in the manifest
 * (TT-308): Firebase gets no installation id or token until the first alert asks for one, as on the iPhone.
 */
object FirebasePush {
    val isConfigured: Boolean get() = BuildConfig.FIREBASE_APP_ID.isNotEmpty()

    /** Starts Firebase once; false while the build has no Firebase config. */
    fun start(context: Context): Boolean {
        if (!isConfigured) return false
        if (FirebaseApp.getApps(context).isNotEmpty()) return true
        val options = FirebaseOptions.Builder()
            .setApplicationId(BuildConfig.FIREBASE_APP_ID)
            .setApiKey(BuildConfig.FIREBASE_API_KEY)
            .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
            .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
            .build()
        FirebaseApp.initializeApp(context.applicationContext, options)
        return true
    }
}

/**
 * The phone's FCM registration token, which the alert server sends this phone's pushes to (TT-300, D162). Firebase 26
 * deprecates tokens for installation ids (`register()`, `onRegistered`), which the server's `fid` field takes; the
 * server's `token` field takes these until Google removes it (D169 says what moving over needs).
 */
class FirebasePushTokens(private val context: Context) : PushTokens {
    class Unavailable : Exception("Firebase is not configured in this build")

    override suspend fun token(): String {
        if (!FirebasePush.start(context)) throw Unavailable()
        return suspendCancellableCoroutine { continuation ->
            @Suppress("DEPRECATION")
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                // A failed task throws from `result`, on the main thread: read it only once the task succeeded, so no
                // signal or a Firebase error fails the save ("Couldn't add the train") instead of closing the app.
                val token = if (task.isSuccessful) task.result else null
                if (token != null) continuation.resume(token) else continuation.resumeWithException(task.exception ?: Unavailable())
            }
        }
    }
}
