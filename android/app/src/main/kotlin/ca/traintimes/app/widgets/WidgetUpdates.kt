package ca.traintimes.app.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import ca.traintimes.app.TrainTimesApplication
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.widgets.WidgetEntryBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * When the widgets are drawn again (D164 (l)): Android has no timeline of entries like WidgetKit's, so the app asks for
 * an alarm at the widgets' next change, [WidgetEntryBuilder.nextUpdate]: each minute while a widget shows minutes (the
 * hour before a train), else at its next departure, the hour before it, 12 PM or 10 PM, and 3 h on at the latest. The
 * alarm never wakes the phone: with the screen off nothing is seen, and it rings as the screen comes on.
 */
object WidgetUpdates {
    /** Each widget's draw count, written into its Glance state so a widget whose session still runs draws again. */
    val TICK = longPreferencesKey("tick")

    private const val ACTION = "ca.traintimes.app.WIDGET_TICK"
    private const val BOUNDARY = "boundary"

    /** Under this an inexact alarm is not moved by the system (AOSP's 10 s fuzz floor), so the last stage aims exactly. */
    private const val UNFUZZED_MS = 10_000L

    /** An inexact alarm may ring up to 0.75 × its lead late: aiming at lead / 1.75 rings at the boundary at the latest. */
    private const val FUZZ = 1.75

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * The alarm to set for a widget change at [boundary]: the boundary itself with exact alarms (always allowed before
     * Android 12), else a stage that rings by the boundary at the latest; the alarm that rings early sets the next stage.
     */
    fun nextTrigger(now: Long, boundary: Long, exact: Boolean): Long {
        val lead = boundary - now
        if (exact || lead < UNFUZZED_MS) return boundary
        return now + (lead / FUZZ).toLong()
    }

    /** Draws every placed widget again now, then sets the next alarm. */
    suspend fun refresh(context: Context) {
        val manager = GlanceAppWidgetManager(context)
        val tick = System.currentTimeMillis()
        for (kind in ca.traintimes.shared.widgets.WidgetKind.entries) {
            val widget = TrainWidgets.widget(kind)
            for (id in manager.getGlanceIds(widget.javaClass)) {
                updateAppWidgetState(context, id) { it[TICK] = tick }
                widget.update(context, id)
            }
        }
        schedule(context)
    }

    /** Draws the widgets again off the caller's thread, for a writer or a screen that cannot wait. */
    fun refreshSoon(context: Context) {
        val app = context.applicationContext
        scope.launch { refresh(app) }
    }

    /** Runs [work] for a receiver, which keeps the process up until it ends. */
    internal fun async(receiver: BroadcastReceiver, work: suspend () -> Unit) {
        val pending = receiver.goAsync()
        scope.launch {
            try {
                work()
            } finally {
                pending.finish()
            }
        }
    }

    /** Sets the alarm for the placed widgets' next change; none while no widget is placed. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val configs = WidgetConfigs((app as TrainTimesApplication).preferences)
        val placed = PlacedWidgets.all(app, configs)
        val intent = PendingIntent.getBroadcast(
            app,
            0,
            Intent(app, WidgetTickReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (placed.isEmpty()) {
            alarms.cancel(intent)
            return
        }
        val file = WidgetFiles.read(app)
        val now = SystemClock.now()
        val boundary = placed.minOf { widget ->
            WidgetEntryBuilder.nextUpdate(file, widget.config.route, widget.config.turnsAround, widget.config.show, widget.second(), now)
        }.toEpochMilliseconds()
        set(app, alarms, System.currentTimeMillis(), boundary)
    }

    private fun set(context: Context, alarms: AlarmManager, now: Long, boundary: Long) {
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        val trigger = nextTrigger(now, boundary, exact)
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, WidgetTickReceiver::class.java).setAction(ACTION).putExtra(BOUNDARY, boundary),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (exact) alarms.setExact(AlarmManager.RTC, trigger, intent) else alarms.set(AlarmManager.RTC, trigger, intent)
    }

    /**
     * An alarm rang: a stage before its boundary sets the next stage and says false; at the boundary it says true, and
     * the widgets are drawn again.
     */
    internal fun rang(context: Context, boundary: Long): Boolean {
        val now = System.currentTimeMillis()
        if (boundary > 0 && now < boundary - 500) {
            context.getSystemService(AlarmManager::class.java)?.let { set(context, it, now, boundary) }
            return false
        }
        return true
    }

    /** Reads an alarm's boundary from its intent. */
    internal fun boundary(intent: Intent): Long = intent.getLongExtra(BOUNDARY, 0L)
}

/** The widgets' alarm, and the clock or time zone changing under them. */
class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val changed = intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED
        if (changed || WidgetUpdates.rang(app, WidgetUpdates.boundary(intent))) WidgetUpdates.async(this) { WidgetUpdates.refresh(app) }
    }
}
