package ca.traintimes.app.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import ca.traintimes.app.alerts.AlertRules
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.route.RouteStore
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.schedule.ScheduleRepository
import ca.traintimes.shared.widgets.WidgetFile
import ca.traintimes.shared.widgets.WidgetFileMaker
import ca.traintimes.shared.widgets.WidgetKind
import ca.traintimes.shared.widgets.WidgetMode
import ca.traintimes.shared.widgets.WidgetSecondRoute
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The widget file in the app's files (the iPhone's App Group file, TT-182, D107): read by the widgets, written by
 * [WidgetFileWriter]. The parsed file is kept while its bytes stay the same, so a widget drawn each minute reads it once.
 */
object WidgetFiles {
    private var cached: Triple<Long, Long, WidgetFile?>? = null

    private fun file(context: Context) = File(context.applicationContext.filesDir, WidgetFile.FILE_NAME)

    @Synchronized
    fun read(context: Context): WidgetFile? {
        val file = file(context)
        if (!file.exists()) return null
        val stamp = file.lastModified() to file.length()
        cached?.let { (modified, length, parsed) -> if (modified == stamp.first && length == stamp.second) return parsed }
        val parsed = runCatching { WidgetFile.decode(file.readText()) }.getOrNull()
        cached = Triple(stamp.first, stamp.second, parsed)
        return parsed
    }

    /** Writes [text] whole (a temporary file, then a rename); false when the file already says it. */
    @Synchronized
    fun write(context: Context, text: String): Boolean {
        val file = file(context)
        if (file.exists() && runCatching { file.readText() }.getOrNull() == text) return false
        val temporary = File(file.parentFile, "${file.name}.new")
        temporary.writeText(text)
        if (!temporary.renameTo(file)) {
            file.writeText(text)
            temporary.delete()
        }
        cached = null
        return true
    }
}

/** A widget on the Home Screen: its kind, its app widget id and its choices. */
data class PlacedWidget(val kind: WidgetKind, val id: Int, val config: WidgetConfig)

/** The widgets on the Home Screen, read from the launcher by each widget's receiver. */
object PlacedWidgets {
    fun all(context: Context, configs: WidgetConfigs): List<PlacedWidget> {
        val manager = AppWidgetManager.getInstance(context) ?: return emptyList()
        return WidgetKind.entries.flatMap { kind ->
            manager.getAppWidgetIds(ComponentName(context, TrainWidgets.receiver(kind))).map { PlacedWidget(kind, it, configs.of(it)) }
        }
    }
}

/**
 * Writes the widget file (the iPhone's `WidgetFileWriter`, TT-182, D107): the open route, each placed widget's routes and
 * each switched-on alert's route, from the feed before Settings › Testing (never Demo trains or Mock time), at each
 * foreground and background, after a route, alert or Edit widget change. The widgets are drawn again only when the
 * bytes change. One write at a time; a call during a write writes once more after it.
 */
class WidgetFileWriter(
    private val context: Context,
    private val feed: () -> ScheduleRepository,
    private val routes: RouteStore,
    private val alerts: AlertRules,
    private val configs: WidgetConfigs,
    /** The rider's own morning way (Nearest station first's store, TT-315), so a turn by itself never flips it. */
    private val morningWay: () -> WidgetFile.RouteKey? = { null },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    fun update() {
        scope.launch { write() }
    }

    /** Writes the file now; true when its bytes changed (the widgets are then drawn again). */
    suspend fun write(): Boolean = mutex.withLock {
        val placed = PlacedWidgets.all(context, configs)
        val snapshot = alerts.snapshot.value
        val file = runCatching {
            WidgetFileMaker.make(
                repository = feed(),
                now = SystemClock.now(),
                openRoute = routes.load(),
                placed = placed.flatMap { it.config.routes(it.kind) },
                rules = snapshot.rules,
                alertFor = snapshot::alert,
                morningWay = morningWay(),
            )
        }.getOrNull() ?: return@withLock false
        val changed = WidgetFiles.write(context, file.encoded())
        if (changed) WidgetUpdates.refresh(context)
        changed
    }
}

/**
 * `widgets_placed` (the iPhone's `WidgetsPlacedCount`, TT-183): how many of each widget are placed, how many show My
 * trains and A route, and how many show two routes; read each time the app comes to the front and sent only when the
 * counts differ from the last ones sent, kept only while a tracker runs. Android has no Lock Screen sizes, so `lock` is 0.
 */
class WidgetsPlacedCount(private val preferences: SharedPreferences) {
    fun report(widgets: List<PlacedWidget>) {
        if (Analytics.tracker == null) return
        val counts = Counts.of(widgets)
        if (counts.key == (preferences.getString(KEY, null) ?: Counts().key)) return
        Analytics.track(counts.event)
        preferences.edit().putString(KEY, counts.key).apply()
    }

    data class Counts(
        val nextTrain: Int = 0,
        val departures: Int = 0,
        val myTrains: Int = 0,
        val route: Int = 0,
        val large: Int = 0,
        val twoRoutes: Int = 0,
    ) {
        val key: String get() = listOf(nextTrain, departures, 0, myTrains, route, large, twoRoutes).joinToString(",")
        val event: AnalyticsEvent get() = AnalyticsEvent.widgetsPlaced(nextTrain, departures, myTrains, route, large, twoRoutes)

        companion object {
            fun of(widgets: List<PlacedWidget>): Counts {
                val myTrains = widgets.count { it.config.show == WidgetMode.MY_TRAINS }
                return Counts(
                    nextTrain = widgets.count { it.kind == WidgetKind.NEXT_TRAIN },
                    departures = widgets.count { it.kind == WidgetKind.DEPARTURES },
                    myTrains = myTrains,
                    route = widgets.size - myTrains,
                    large = widgets.count { it.kind == WidgetKind.LARGE },
                    twoRoutes = widgets.count { it.config.second(it.kind) != null },
                )
            }
        }
    }

    companion object {
        const val KEY = "analytics.widgetsPlaced"
    }
}

/** The second route a placed widget shows, for its entry. */
internal fun PlacedWidget.second(): WidgetSecondRoute? = config.second(kind)
