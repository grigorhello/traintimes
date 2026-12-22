package ca.traintimes.app.autoride

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import ca.traintimes.app.TrainTimesApplication
import ca.traintimes.app.ride.AndroidRideLocation
import ca.traintimes.app.widgets.WidgetUpdates
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android's wakes for "Also when the app is closed" (TT-318, D179): location all the time, asked only from the Settings
 * switch after the app's own explanation (Android's dialog on Android 10, the app's location page in Android's Settings
 * from Android 11); Google Play services' geofences round the alerted trains' stations, whose events let the app start
 * its location foreground service from the background; an alarm for the next train's window; and the ride's location
 * service as the hold while a wake is looked at. The geofences registered are kept on device (`autoRide.geofences`), so a
 * look that changes nothing registers nothing again: a geofence added again while the phone is inside it fires again.
 */
class AndroidWakes(
    private val context: Context,
    private val preferences: SharedPreferences,
    private val rideLocation: AndroidRideLocation,
) : WakeLocating {
    private var launcher: ActivityResultLauncher<String>? = null
    private var activity: WeakReference<ComponentActivity>? = null
    private var waiting: CancellableContinuation<Boolean>? = null

    /** The activity shows Android's ask; registered in its `onCreate`. */
    fun attach(activity: ComponentActivity) {
        this.activity = WeakReference(activity)
        launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            waiting?.takeIf { it.isActive }?.resume(allowsBackground)
            waiting = null
        }
    }

    private fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override val allowsBackground: Boolean
        get() = rideLocation.isAuthorized && granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    override val allowsWhenInUse: Boolean get() = rideLocation.isAuthorized

    override val canAskWhenInUse: Boolean get() = rideLocation.canAsk

    override val canAskBackground: Boolean
        get() {
            if (allowsBackground || !rideLocation.isAuthorized) return false
            if (!preferences.getBoolean(BACKGROUND_ASKED_KEY, false)) return true
            return activity?.get()?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == true
        }

    override suspend fun requestWhenInUse(): Boolean = rideLocation.requestWhenInUse()

    override suspend fun requestBackground(): Boolean {
        if (allowsBackground) return true
        val launcher = launcher ?: return false
        if (!canAskBackground) return false
        preferences.edit().putBoolean(BACKGROUND_ASKED_KEY, true).apply()
        return suspendCancellableCoroutine { continuation ->
            waiting = continuation
            launcher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    @SuppressLint("MissingPermission")
    override fun watchStations(stations: List<WakeStation>) {
        val now = System.currentTimeMillis()
        val registered = registered().filterValues { it > now }
        val wanted = if (allowsBackground) stations.filter { it.until.toEpochMilliseconds() > now } else emptyList()
        val client = LocationServices.getGeofencingClient(context)
        val gone = registered.keys - wanted.map { it.id }.toSet()
        if (gone.isNotEmpty()) {
            try {
                client.removeGeofences(gone.toList())
            } catch (_: RuntimeException) {
                // Play services missing: nothing was registered either.
            }
        }
        // A station is registered again only when its window now ends later: never for a change of a few seconds in L.
        val added = wanted.filter { station ->
            val until = registered[station.id] ?: return@filter true
            station.until.toEpochMilliseconds() > until + REREGISTER_AFTER_MS
        }
        // Gone ones go from the record at once; added ones only once Play services took them (it may refuse while location
        // is off), so a refused one is tried again at the next look.
        val kept = registered - gone
        save(kept)
        if (added.isNotEmpty()) {
            val fences = added.map { station ->
                Geofence.Builder()
                    .setRequestId(station.id)
                    .setCircularRegion(station.place.latitude, station.place.longitude, AutoRideWake.STATION_REACH_METRES)
                    .setExpirationDuration(station.until.toEpochMilliseconds() - now)
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
                    .setNotificationResponsiveness(RESPONSIVENESS_MS)
                    .build()
            }
            // A phone already at the station when its window opens is told at once.
            val request = GeofencingRequest.Builder().setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER).addGeofences(fences).build()
            val taken = added.associate { it.id to it.until.toEpochMilliseconds() }
            try {
                client.addGeofences(request, geofenceIntent(context)).addOnSuccessListener { save(registered() + taken) }
            } catch (_: SecurityException) {
                // Location all the time taken away meanwhile: nothing is watched.
            }
        }
    }

    override fun forget(stationIds: Set<String>) = save(registered() - stationIds)

    override fun wakeAt(at: kotlin.time.Instant?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = lookIntent(context)
        if (at == null) return alarms.cancel(intent)
        // Exact where Android allows it. Otherwise Android may ring it up to 0.75 × its lead late (an hour at most), so it
        // rings at a stage that comes by the moment at the latest, and the look it starts sets the next stage
        // (`WidgetUpdates.nextTrigger`).
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        val time = WidgetUpdates.nextTrigger(System.currentTimeMillis(), at.toEpochMilliseconds(), exact)
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
        }
    }

    /**
     * Android dropped every geofence (a restart of the phone, or location turned off, Play services' "not available"): the
     * next look registers the stations again.
     */
    fun forgetGeofences() = preferences.edit().remove(GEOFENCES_KEY).apply()

    override fun hold() = rideLocation.hold()

    override fun release() = rideLocation.release()

    private fun registered(): Map<String, Long> =
        preferences.getString(GEOFENCES_KEY, null)?.split(',')?.mapNotNull { entry ->
            val parts = entry.split('@', limit = 2)
            val until = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            parts[0] to until
        }?.toMap().orEmpty()

    private fun save(registered: Map<String, Long>) {
        val editor = preferences.edit()
        if (registered.isEmpty()) editor.remove(GEOFENCES_KEY) else editor.putString(GEOFENCES_KEY, registered.entries.joinToString(",") { "${it.key}@${it.value}" })
        editor.apply()
    }

    companion object {
        const val BACKGROUND_ASKED_KEY = "autoRide.backgroundAsked"
        const val GEOFENCES_KEY = "autoRide.geofences"

        /** Android may tell a geofence up to this late: it saves the phone's battery, and the window is 32 min. */
        private const val RESPONSIVENESS_MS = 60_000

        private const val REREGISTER_AFTER_MS = 5 * 60_000L

        const val ACTION_GEOFENCE = "ca.traintimes.app.autoride.GEOFENCE"
        const val ACTION_LOOK = "ca.traintimes.app.autoride.LOOK"

        /** Play services fills the geofence's event in, so this one intent is mutable. */
        fun geofenceIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, AutoRideWakeReceiver::class.java).setAction(ACTION_GEOFENCE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )

        private fun lookIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, AutoRideWakeReceiver::class.java).setAction(ACTION_LOOK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/**
 * A station's geofence, the next window's alarm, a restart of the phone or an update of the app (TT-318): the wake is
 * looked at, or the geofences and the alarm are set again (after a restart or Play services' error, every geofence). Answered without opening the app; Android keeps the app up
 * for the look by the location service the wake starts.
 */
class AutoRideWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? TrainTimesApplication ?: return
        val wake = app.autoRideWake ?: return
        val stations = when (intent.action) {
            AndroidWakes.ACTION_GEOFENCE -> {
                val event = GeofencingEvent.fromIntent(intent) ?: return
                if (event.hasError()) {
                    app.wakes.forgetGeofences()
                    null
                } else {
                    entered(event) ?: return
                }
            }
            // Geofences do not survive a restart of the phone.
            Intent.ACTION_BOOT_COMPLETED -> {
                app.wakes.forgetGeofences()
                null
            }
            else -> null
        }
        val pending = goAsync()
        val work = app.rideScope.launch {
            if (stations != null) wake.wake(stations) else wake.refresh()
        }
        // A wake's look goes on after this (the location service keeps the app up); a refresh's live reads are bounded
        // (`AutoRideWake.alertedTrains`), and the broadcast is let go well inside Android's minute for a background one; a
        // refresh cut short meanwhile has already set an alarm to try again (`AutoRideWake.refresh`).
        app.rideScope.launch {
            withTimeoutOrNull(BROADCAST_HOLD_MS) { work.join() }
            pending.finish()
        }
    }

    /** The stations a geofence event says the phone came near; null for another transition. */
    private fun entered(event: GeofencingEvent): Set<String>? {
        if (event.geofenceTransition != Geofence.GEOFENCE_TRANSITION_ENTER) return null
        return event.triggeringGeofences?.map { it.requestId }?.toSet()?.takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val BROADCAST_HOLD_MS = 25_000L
    }
}
