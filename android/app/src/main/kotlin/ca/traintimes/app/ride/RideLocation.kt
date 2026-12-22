package ca.traintimes.app.ride

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.onboard.LocationFix
import ca.traintimes.shared.onboard.LocationProviding
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * The phone's location during a ride on Android (the iPhone's `SystemLocationProvider`, D60; TT-314): asked only when a ride
 * the rider started begins (Android's own dialog, while it still shows it), never at launch. Updates about once a second
 * through the fused provider where the phone has it (Android 12 and later), else GPS, kept going in the background by a
 * location foreground service whose notification is the ride's card ([RideLocationService]).
 */
class AndroidRideLocation(private val context: Context, private val preferences: SharedPreferences) : LocationProviding {
    private var launcher: ActivityResultLauncher<Array<String>>? = null
    private var activity: WeakReference<ComponentActivity>? = null
    private var waiting: CancellableContinuation<Boolean>? = null
    private var listener: LocationListener? = null
    private val manager: LocationManager? get() = context.getSystemService(LocationManager::class.java)

    /** The activity asks for the dialog; registered in its `onCreate`. */
    fun attach(activity: ComponentActivity) {
        this.activity = WeakReference(activity)
        launcher = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            waiting?.takeIf { it.isActive }?.resume(isAuthorized)
            waiting = null
        }
    }

    private fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override val isAuthorized: Boolean get() = granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Android still shows its dialog: never asked, or refused once (it shows it one more time). */
    override val canAsk: Boolean
        get() {
            if (isAuthorized) return false
            if (!preferences.getBoolean(ASKED_KEY, false)) return true
            return activity?.get()?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) == true
        }

    override val isPrecise: Boolean get() = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    override suspend fun requestWhenInUse(): Boolean {
        if (isAuthorized) return true
        val launcher = launcher ?: return false
        if (!canAsk) return false
        preferences.edit().putBoolean(ASKED_KEY, true).apply()
        return suspendCancellableCoroutine { continuation ->
            waiting = continuation
            launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    @SuppressLint("MissingPermission")
    override fun startUpdates(onFix: (LocationFix) -> Unit) {
        val manager = manager ?: return
        listener?.let(manager::removeUpdates)
        if (!isAuthorized) return
        RideLocationService.start(context)
        val provider = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && manager.hasProvider(LocationManager.FUSED_PROVIDER)) {
            LocationManager.FUSED_PROVIDER
        } else {
            LocationManager.GPS_PROVIDER
        }
        val next = LocationListener { location -> onFix(fix(location)) }
        listener = next
        try {
            manager.requestLocationUpdates(provider, INTERVAL_MS, 0f, next, Looper.getMainLooper())
        } catch (_: RuntimeException) {
            // Permission taken away meanwhile: the ride runs on the timetable.
        }
    }

    override fun stopUpdates() {
        listener?.let { manager?.removeUpdates(it) }
        listener = null
        RideLocationService.stop(context)
    }

    companion object {
        const val ASKED_KEY = "onboard.locationAsked"
        private const val INTERVAL_MS = 1_000L

        /** A fix as the ride reads it, its age from when Android measured it. */
        fun fix(location: Location): LocationFix = LocationFix(
            coordinate = GeoPoint(location.latitude, location.longitude),
            horizontalAccuracy = if (location.hasAccuracy()) location.accuracy.toDouble() else -1.0,
            age = ((SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1e9).coerceAtLeast(0.0),
        )
    }
}

/**
 * Keeps the ride's location going with the screen off and the app in the background (D164 (k)): a foreground service of
 * type location, started with the ride's updates while the rider is in the app, showing the ride's card as its
 * notification, and stopped with them. The card stays on until the ride ends.
 */
class RideLocationService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = RideNotifications.latest ?: RideNotifications.placeholder(this)
        runCatching { startForeground(RideNotifications.RIDE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) }
            .onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    companion object {
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, RideLocationService::class.java))
            } catch (_: RuntimeException) {
                // Android refuses a foreground service from the background: the ride runs on, its card posted alone.
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RideLocationService::class.java))
        }
    }
}
