package ca.traintimes.app.ride

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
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

    override fun startUpdates(onFix: (LocationFix) -> Unit) = start(onFix, watching = false)

    /**
     * The automatic ride's watch's handle on the same reader (TT-316, D177): its updates keep going in the background like
     * a ride's, the service's notification saying Ride starts by itself watches; a ride that starts takes them over.
     */
    val forWatch: LocationProviding = object : LocationProviding by this@AndroidRideLocation {
        override fun startUpdates(onFix: (LocationFix) -> Unit) = start(onFix, watching = true)
    }

    @SuppressLint("MissingPermission")
    private fun start(onFix: (LocationFix) -> Unit, watching: Boolean) {
        val manager = manager ?: return
        listener?.let(manager::removeUpdates)
        if (!isAuthorized) return
        RideLocationService.watching = watching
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

    /**
     * A wake with the app closed is looked at (TT-318, D179): the service starts at once with Ride starts by itself's
     * notification, while Android still lets the app start it after the wake, and keeps the app up; no updates yet.
     */
    fun hold() {
        if (RideLocationService.running || !isAuthorized) return
        RideLocationService.watching = true
        RideLocationService.start(context)
    }

    /** The wake was looked at: the service stops unless a watch or a ride has the updates by now. */
    fun release() {
        if (listener == null) RideLocationService.stop(context)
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
        val notification = if (watching) RideNotifications.watching(this) else RideNotifications.latest ?: RideNotifications.placeholder(this)
        runCatching { startForeground(RideNotifications.RIDE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) }
            .onSuccess { running = true }
            .onFailure { stopSelf() }
        starting = false
        // Let go before it was in the foreground (a wake looked at at once): it goes now, as Android requires it to have
        // been in the foreground first.
        if (stopWhenStarted) {
            stopWhenStarted = false
            running = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        /** The automatic ride's watch has the updates, not a ride (TT-316): its own notification. */
        @Volatile var watching = false

        /** The service is in the foreground (TT-318): a start from the background then only changes its notification. */
        @Volatile var running = false

        /** Started and not in the foreground yet: a stop meanwhile waits for it ([stopWhenStarted]). */
        @Volatile private var starting = false

        @Volatile private var stopWhenStarted = false

        fun start(context: Context) {
            stopWhenStarted = false
            if (starting) return
            if (running) {
                // Android refuses a second start from the background; the service runs on, its notification changed in
                // place (a ride's own card replaces it as the ride shows).
                if (watching) {
                    try {
                        context.getSystemService(NotificationManager::class.java)?.notify(RideNotifications.RIDE_ID, RideNotifications.watching(context))
                    } catch (_: SecurityException) {
                        // Notifications not allowed: the service runs on all the same.
                    }
                }
                return
            }
            try {
                starting = true
                context.startForegroundService(Intent(context, RideLocationService::class.java))
            } catch (_: RuntimeException) {
                // Android refuses a foreground service from the background: the ride runs on, its card posted alone.
                starting = false
            }
        }

        fun stop(context: Context) {
            if (starting) {
                // Android ends the app if a service started for the foreground stops before it got there.
                stopWhenStarted = true
                return
            }
            running = false
            context.stopService(Intent(context, RideLocationService::class.java))
        }
    }
}
