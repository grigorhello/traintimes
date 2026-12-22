package ca.traintimes.app.direction

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.onboard.LocationProviding
import ca.traintimes.shared.rules.DirectionReading
import ca.traintimes.shared.schedule.StationRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Where Android's location permission stands for Automatic direction (the iPhone's `DirectionPermission`). */
enum class DirectionPermission { ALLOWED, NOT_ASKED, REFUSED, UNAVAILABLE }

/**
 * The look's own location reader (the iPhone's `DirectionLocating`, TT-234, D116): the permission, Precise Location, the
 * ask (only from Settings' Turn on, never from the look) and one run of readings while a look lasts.
 */
interface DirectionLocating {
    val permission: DirectionPermission
    val isPrecise: Boolean

    /** Android's dialog, when it still shows it; true once location is allowed. */
    suspend fun requestWhenInUse(): Boolean

    fun start(onReading: (DirectionReading) -> Unit)

    fun stop()
}

/** Nearest station first reads on: location allowed with Precise Location, and the rider has not turned it off. */
fun DirectionLocating.readsOn(store: DirectionStore): Boolean =
    permission == DirectionPermission.ALLOWED && isPrecise && !store.isOff

/** No location at all: previews and screenshots. */
object NoDirectionLocation : DirectionLocating {
    override val permission = DirectionPermission.UNAVAILABLE
    override val isPrecise = false

    override suspend fun requestWhenInUse() = false

    override fun start(onReading: (DirectionReading) -> Unit) = Unit

    override fun stop() = Unit
}

/**
 * Settings › Testing › Demo place (the iPhone's `DemoPlace`, TT-234): the phone reads as standing at one of the route's
 * two stations, by id, in debug builds only.
 */
object DemoPlace {
    const val SETTING = "settings.demoPlace"

    /** The stored station when it is one of [route]'s two; any other leaves the real location. */
    fun station(route: Route?, stored: String?): String? =
        stored?.takeIf { route != null && (it == route.from.id || it == route.to.id) }
}

/**
 * The reader with Demo place over it (the iPhone's `DemoPlaceLocation`): while a demo station stands, location counts as
 * allowed and precise, and a look gets one reading at that station's place at once, read by id from [stations]
 * (the fixture's carry places too, so it works on the fixture route). Otherwise [base].
 */
class DemoPlaceLocation(
    private val base: DirectionLocating,
    private val stations: StationRepository,
    private val route: () -> Route?,
    private val stored: () -> String?,
    private val scope: CoroutineScope,
) : DirectionLocating {
    private var reading: Job? = null

    private val station: String? get() = DemoPlace.station(route(), stored())

    override val permission: DirectionPermission get() = if (station == null) base.permission else DirectionPermission.ALLOWED

    override val isPrecise: Boolean get() = if (station == null) base.isPrecise else true

    override suspend fun requestWhenInUse(): Boolean = if (station == null) base.requestWhenInUse() else true

    override fun start(onReading: (DirectionReading) -> Unit) {
        val station = station ?: return base.start(onReading)
        reading?.cancel()
        reading = scope.launch {
            val place = runCatching { stations.stations() }.getOrNull()?.firstOrNull { it.id == station }?.place ?: return@launch
            onReading(DirectionReading(place, radius = 0.0, age = 0.0))
        }
    }

    override fun stop() {
        reading?.cancel()
        reading = null
        base.stop()
    }
}

/**
 * The phone's location for the look (the iPhone's `SystemDirectionLocation`): its own listener, running only while a look
 * lasts (10 s at most), with no foreground service. The permission and its dialog are the ride's ([asker], one location
 * permission for the app); the last known fix comes first, its age growing its circle as the rule counts it.
 */
class AndroidDirectionLocation(private val context: Context, private val asker: LocationProviding) : DirectionLocating {
    private var listener: LocationListener? = null
    private val manager: LocationManager? get() = context.getSystemService(LocationManager::class.java)

    override val permission: DirectionPermission
        get() = when {
            asker.isAuthorized -> DirectionPermission.ALLOWED
            asker.canAsk -> DirectionPermission.NOT_ASKED
            else -> DirectionPermission.REFUSED
        }

    override val isPrecise: Boolean get() = asker.isPrecise

    override suspend fun requestWhenInUse(): Boolean = asker.requestWhenInUse()

    @SuppressLint("MissingPermission")
    override fun start(onReading: (DirectionReading) -> Unit) {
        stop()
        val manager = manager ?: return
        if (!asker.isAuthorized) return
        val provider = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && manager.hasProvider(LocationManager.FUSED_PROVIDER)) {
            LocationManager.FUSED_PROVIDER
        } else {
            LocationManager.GPS_PROVIDER
        }
        val next = LocationListener { onReading(reading(it)) }
        listener = next
        try {
            manager.getLastKnownLocation(provider)?.let { onReading(reading(it)) }
            manager.requestLocationUpdates(provider, INTERVAL_MS, 0f, next, Looper.getMainLooper())
        } catch (_: RuntimeException) {
            // Permission taken away meanwhile: the look ends with no reading.
        }
    }

    override fun stop() {
        listener?.let { manager?.removeUpdates(it) }
        listener = null
    }

    private fun reading(location: Location) = DirectionReading(
        place = GeoPoint(location.latitude, location.longitude),
        radius = if (location.hasAccuracy()) location.accuracy.toDouble() else NO_ACCURACY,
        age = ((SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1e9).coerceAtLeast(0.0),
    )

    private companion object {
        const val INTERVAL_MS = 1_000L
        /** A fix with no accuracy counts as this wide: too wide to tell, so the look waits for the next. */
        const val NO_ACCURACY = 5_000.0
    }
}

/** The app's page in Android's Settings, where location and Precise Location are allowed again (the iPhone's `iosLocation`). */
fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No Settings app to open: nothing to do.
    }
}
