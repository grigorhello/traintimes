package ca.traintimes.app.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import ca.traintimes.app.TrainTimesApplication
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.widgets.DeparturesContent
import ca.traintimes.shared.widgets.LargeContent
import ca.traintimes.shared.widgets.NextTrainContent
import ca.traintimes.shared.widgets.WidgetEntryBuilder
import ca.traintimes.shared.widgets.WidgetFile
import ca.traintimes.shared.widgets.WidgetKind
import kotlin.time.Instant

/** What one widget draws at one moment: its kind's content, made from the widget file, its choices and the clock. */
/**
 * The sizes the widgets are drawn at on the reference phone (D171): the Pixel 9's 2×2, 4×2 and 4×4 cells on the Pixel
 * launcher's 4-column grid, estimated until measured on a phone, as the iPhone's large size was (D132).
 */
object WidgetSizes {
    val small = DpSize(170.dp, 170.dp)
    val medium = DpSize(356.dp, 170.dp)
    val large = DpSize(356.dp, 356.dp)
}

sealed interface WidgetModel {
    data class Small(val content: NextTrainContent) : WidgetModel

    data class Medium(val content: DeparturesContent) : WidgetModel

    data class Large(val content: LargeContent) : WidgetModel

    companion object {
        fun of(kind: WidgetKind, file: WidgetFile?, config: WidgetConfig, now: Instant, formatter: TimeFormatter): WidgetModel {
            val entry = WidgetEntryBuilder.entry(file, config.route, config.turnsAround, config.show, config.second(kind), now)
            return when (kind) {
                WidgetKind.NEXT_TRAIN -> Small(NextTrainContent.of(entry, formatter))
                WidgetKind.DEPARTURES -> Medium(DeparturesContent.of(entry, formatter))
                WidgetKind.LARGE -> Large(LargeContent.of(entry, formatter))
            }
        }
    }
}

/**
 * A Home Screen widget (the iPhone's `NextTrainWidget` and `DeparturesWidget`, TT-183, D113; Android D164 (l), D171):
 * Glance draws it from the widget file, the widget's choices, the real clock and the phone's 12 or 24-hour setting,
 * never Mock time or Demo trains, and plays no haptics. Its Glance state holds only [WidgetUpdates.TICK], so each
 * update draws it again.
 */
abstract class TrainWidget(private val kind: WidgetKind) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val configs = WidgetConfigs((context.applicationContext as TrainTimesApplication).preferences)
        provideContent {
            currentState<Preferences>()
            val formatter = TimeFormatter(TimeFormat.DEVICE, DateFormat.is24HourFormat(context))
            WidgetView(WidgetModel.of(kind, WidgetFiles.read(context), configs.of(appWidgetId), SystemClock.now(), formatter))
        }
    }
}

class NextTrainWidget : TrainWidget(WidgetKind.NEXT_TRAIN)

class DeparturesWidget : TrainWidget(WidgetKind.DEPARTURES)

class LargeWidget : TrainWidget(WidgetKind.LARGE)

/**
 * A widget's receiver: Glance's, which also sets the widgets' next alarm when the launcher asks for an update (a widget
 * placed, the phone started) and forgets a removed widget's choices.
 */
abstract class TrainWidgetReceiver(kind: WidgetKind) : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TrainWidgets.widget(kind)

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetUpdates.schedule(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val configs = WidgetConfigs((context.applicationContext as TrainTimesApplication).preferences)
        appWidgetIds.forEach(configs::delete)
        WidgetUpdates.schedule(context)
    }
}

class NextTrainWidgetReceiver : TrainWidgetReceiver(WidgetKind.NEXT_TRAIN)

class DeparturesWidgetReceiver : TrainWidgetReceiver(WidgetKind.DEPARTURES)

class LargeWidgetReceiver : TrainWidgetReceiver(WidgetKind.LARGE)

object TrainWidgets {
    fun widget(kind: WidgetKind): GlanceAppWidget = when (kind) {
        WidgetKind.NEXT_TRAIN -> NextTrainWidget()
        WidgetKind.DEPARTURES -> DeparturesWidget()
        WidgetKind.LARGE -> LargeWidget()
    }

    fun receiver(kind: WidgetKind): Class<out TrainWidgetReceiver> = when (kind) {
        WidgetKind.NEXT_TRAIN -> NextTrainWidgetReceiver::class.java
        WidgetKind.DEPARTURES -> DeparturesWidgetReceiver::class.java
        WidgetKind.LARGE -> LargeWidgetReceiver::class.java
    }

    /** The kind of a placed widget, by its receiver. */
    fun kind(context: Context, appWidgetId: Int): WidgetKind? {
        val provider = AppWidgetManager.getInstance(context)?.getAppWidgetInfo(appWidgetId)?.provider ?: return null
        return WidgetKind.entries.firstOrNull { receiver(it).name == provider.className }
    }
}

@Composable
fun WidgetView(model: WidgetModel) {
    when (model) {
        is WidgetModel.Small -> NextTrainView(model.content)
        is WidgetModel.Medium -> DeparturesView(model.content)
        is WidgetModel.Large -> LargeView(model.content)
    }
}
