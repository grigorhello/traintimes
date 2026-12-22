package ca.traintimes.app.alerts

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Android's notification permission as the bells read it (D164 (h)): on Android 13 and later the system dialog, asked
 * only on the rider's own tap, while Android still shows it (never asked, or refused once); after that it is off and
 * the bell opens the notifications-off sheet. Android 10 to 12 ask nothing: on unless turned off in Settings.
 */
class AndroidNotificationPermissions(private val context: Context, private val preferences: SharedPreferences) : NotificationPermissions {
    private var launcher: ActivityResultLauncher<String>? = null
    private var activity: WeakReference<ComponentActivity>? = null
    private var waiting: CancellableContinuation<Boolean>? = null

    /** The activity asks for the dialog; registered in its `onCreate`. */
    fun attach(activity: ComponentActivity) {
        this.activity = WeakReference(activity)
        launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            waiting?.takeIf { it.isActive }?.resume(granted)
            waiting = null
        }
    }

    override fun current(): NotificationPermission {
        val enabled = context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return if (enabled) NotificationPermission.ALLOWED else NotificationPermission.OFF
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            return if (enabled) NotificationPermission.ALLOWED else NotificationPermission.OFF
        }
        if (!preferences.getBoolean(ASKED_KEY, false)) return NotificationPermission.NOT_ASKED
        val shown = activity?.get() ?: return NotificationPermission.OFF
        // Refused once: Android shows its dialog one more time.
        return if (shown.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) NotificationPermission.NOT_ASKED else NotificationPermission.OFF
    }

    override suspend fun ask(): NotificationPermission {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return current()
        val launcher = launcher ?: return current()
        preferences.edit().putBoolean(ASKED_KEY, true).apply()
        val granted = suspendCancellableCoroutine { continuation ->
            waiting = continuation
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        return if (granted) current() else NotificationPermission.OFF
    }

    companion object {
        const val ASKED_KEY = "alerts.permissionAsked"
    }
}
