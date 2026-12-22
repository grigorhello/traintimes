package ca.traintimes.app.widgets

import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews

import ca.traintimes.app.support.WidgetFixtures
import ca.traintimes.app.support.WidgetFixtures.at
import ca.traintimes.app.support.WidgetFixtures.wed
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referenceSheet
import ca.traintimes.shared.widgets.WidgetFile
import ca.traintimes.shared.widgets.WidgetKind
import ca.traintimes.shared.widgets.WidgetMode
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

/**
 * The Home Screen widgets (TT-309, D171) against board 6 of the TT-301 canvas: Glance's RemoteViews as a launcher
 * applies them, on a plain wallpaper, at the sizes D171 gives the Pixel 9's 2×2, 4×2 and 4×4 cells. One sheet per
 * size with its states, light and dark; the sample is Wed Nov 11, 2026, Oakville ⇄ Union ([WidgetFixtures]).
 */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
class WidgetScreenshotTest {
    @get:Rule
    val paparazzi = referenceSheet()

    private val route = WidgetConfig(show = WidgetMode.ROUTE, also = WidgetConfig.Also.NOTHING)
    private val myTrains = WidgetConfig(show = WidgetMode.MY_TRAINS, also = WidgetConfig.Also.NOTHING)
    private val wayBack = WidgetConfig(show = WidgetMode.ROUTE, also = WidgetConfig.Also.WAY_BACK)

    private class State(val config: WidgetConfig, val time: String, val file: WidgetFile? = WidgetFixtures.file())

    private fun sheet(kind: WidgetKind, dark: Boolean, perRow: Int, states: List<State>) {
        if (dark) paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.sheetDark, renderingMode = RenderingMode.SHRINK)
        val context = paparazzi.context
        val density = context.resources.displayMetrics.density
        val size = when (kind) {
            WidgetKind.NEXT_TRAIN -> WidgetSizes.small
            WidgetKind.DEPARTURES -> WidgetSizes.medium
            WidgetKind.LARGE -> WidgetSizes.large
        }
        val gap = (16 * density).toInt()
        val page = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (dark) Color.rgb(0x22, 0x2B, 0x3A) else Color.rgb(0x9F, 0xB8, 0xD8))
            setPadding(gap, gap, gap, gap)
        }
        for (row in states.chunked(perRow)) {
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (state in row) {
                val model = WidgetModel.of(kind, state.file, state.config, at(wed, state.time), WidgetFixtures.formatter)
                val widget = applied(size) { WidgetView(model) }
                line.addView(
                    widget,
                    LinearLayout.LayoutParams((size.width.value * density).toInt(), (size.height.value * density).toInt()).apply {
                        setMargins(0, 0, gap, gap)
                    },
                )
            }
            page.addView(line)
        }
        paparazzi.snapshot(page)
    }

    private fun applied(size: DpSize, content: @androidx.compose.runtime.Composable () -> Unit): View {
        val context = paparazzi.context
        val remote = runBlocking { GlanceRemoteViews().compose(context, size) { content() } }.remoteViews
        return remote.apply(context, FrameLayout(context))
    }

    // Next train: your train in its hour, the next one farther out, the way back after noon, the last train, the night's
    // message, My trains' saved train and the file not written yet.
    private val small = listOf(
        State(route, "07:47"),
        State(route, "05:00"),
        State(route, "16:30"),
        State(route, "23:00"),
        State(route, "23:50"),
        State(myTrains, "07:00"),
        State(myTrains, "18:00"),
        State(route, "07:47", file = null),
    )

    // Departures: a route, My trains, the way back after noon, the night's message.
    private val medium = listOf(
        State(route, "07:47"),
        State(myTrains, "07:47"),
        State(route, "16:30"),
        State(route, "23:50"),
    )

    // Large: a route's next six, the pair (and the way back), My trains, the night's message.
    private val large = listOf(
        State(route, "07:47"),
        State(wayBack, "07:47"),
        State(myTrains, "07:47"),
        State(route, "23:50"),
    )

    @Test fun nextTrainLight() = sheet(WidgetKind.NEXT_TRAIN, dark = false, perRow = 2, states = small)

    @Test fun nextTrainDark() = sheet(WidgetKind.NEXT_TRAIN, dark = true, perRow = 2, states = small)

    @Test fun departuresLight() = sheet(WidgetKind.DEPARTURES, dark = false, perRow = 1, states = medium)

    @Test fun departuresDark() = sheet(WidgetKind.DEPARTURES, dark = true, perRow = 1, states = medium)

    @Test fun largeLight() = sheet(WidgetKind.LARGE, dark = false, perRow = 1, states = large)

    @Test fun largeDark() = sheet(WidgetKind.LARGE, dark = true, perRow = 1, states = large)
}
