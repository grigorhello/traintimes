package ca.traintimes.app.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referenceSheet
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import org.junit.Rule
import org.junit.Test

/** The design tokens on one sheet of the reference phone, light and dark (TT-298). */
class TokenSheetTest {
    @get:Rule
    val paparazzi = referenceSheet()

    @Test
    fun light() {
        paparazzi.snapshot { TrainTimesTheme { TokenSheet() } }
    }

    @Test
    fun dark() {
        paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.sheetDark, renderingMode = RenderingMode.SHRINK)
        paparazzi.snapshot { TrainTimesTheme { TokenSheet() } }
    }
}

@Composable
private fun TokenSheet() {
    Column(
        modifier = Modifier.background(TTColor.canvas).padding(TTSpace.s4),
        verticalArrangement = Arrangement.spacedBy(TTSpace.s6),
    ) {
        Section("Colours") {
            Grid { colours().forEach { (name, color) -> Swatch(name, color) } }
        }
        Section("Type") {
            fonts().forEach { (name, style) -> TypeRow(name, style) }
        }
        Section("Space") {
            spaces().forEach { (name, value) ->
                Measure(name, value) { Box(Modifier.width(value).height(TTSpace.s3).background(TTColor.accent)) }
            }
        }
        Section("Size") {
            sizes().forEach { (name, value) ->
                Measure(name, value) {
                    Box(Modifier.size(value).background(TTColor.accentSoft).border(1.dp, TTColor.accent))
                }
            }
        }
        Section("Radius") {
            Grid { radii().forEach { (name, value) -> Corner(name, value) } }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
        Text(title, style = TTFont.headline, color = TTColor.ink)
        content()
    }
}

@Composable
private fun Grid(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
        verticalArrangement = Arrangement.spacedBy(TTSpace.s3),
    ) { content() }
}

@Composable
private fun Swatch(name: String, color: Color) {
    val shape = RoundedCornerShape(TTRadius.sm)
    Row(modifier = Modifier.width(182.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(TTSize.targetMin).background(color, shape).border(1.dp, TTColor.hairline, shape))
        Column(Modifier.padding(start = TTSpace.s2)) {
            Text(name, style = TTFont.footnote, color = TTColor.ink, maxLines = 1)
            Text("#%08X".format(color.toArgb()), style = TTFont.footnote.monospacedDigit(), color = TTColor.inkTertiary)
        }
    }
}

@Composable
private fun TypeRow(name: String, style: TextStyle) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("$name ${size(style.fontSize.value)}")
        Text("Ag 7:32", style = style.monospacedDigit(), color = TTColor.ink, maxLines = 1)
    }
}

@Composable
private fun Label(text: String) {
    Text(text, modifier = Modifier.width(136.dp), style = TTFont.footnote, color = TTColor.inkSecondary, maxLines = 1)
}

@Composable
private fun Measure(name: String, value: Dp, sample: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("$name ${size(value.value)}")
        sample()
    }
}

@Composable
private fun Corner(name: String, value: Dp) {
    val shape = RoundedCornerShape(value)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).background(TTColor.surface, shape).border(1.dp, TTColor.hairline, shape))
        Text("$name ${size(value.value)}", style = TTFont.footnote, color = TTColor.inkSecondary)
    }
}

private fun size(value: Float) = if (value % 1 == 0f) value.toInt().toString() else value.toString()

@Composable
private fun colours(): List<Pair<String, Color>> = with(TTColor) {
    listOf(
        "canvas" to canvas, "surface" to surface, "surfaceRaised" to surfaceRaised, "hairline" to hairline,
        "controlBorder" to controlBorder, "ink" to ink, "inkSecondary" to inkSecondary, "inkTertiary" to inkTertiary,
        "accent" to accent, "accentPressed" to accentPressed, "onAccent" to onAccent, "accentSoft" to accentSoft,
        "ontimeInk" to ontimeInk, "ontimeFill" to ontimeFill, "delayInk" to delayInk, "delayFill" to delayFill,
        "cancelInk" to cancelInk, "cancelFill" to cancelFill, "scheduledInk" to scheduledInk,
        "scheduledFill" to scheduledFill, "veil" to veil, "scrim" to scrim, "capsuleGlass" to capsuleGlass,
        "capsulePill" to capsulePill, "capsuleTile" to capsuleTile, "weatherSun" to weatherSun,
        "weatherCloud" to weatherCloud, "weatherRain" to weatherRain, "weatherSnow" to weatherSnow,
        "weatherMoon" to weatherMoon,
    )
}

/** The tokens in the order they are written, read from the objects themselves so the sheet never leaves one out. */
private fun fonts(): List<Pair<String, TextStyle>> = tokens(TTFont)
private fun spaces(): List<Pair<String, Dp>> = tokens<Float>(TTSpace).map { (name, value) -> name to value.dp }
private fun radii(): List<Pair<String, Dp>> = tokens<Float>(TTRadius).map { (name, value) -> name to value.dp }
private fun sizes(): List<Pair<String, Dp>> = tokens<Float>(TTSize).map { (name, value) -> name to value.dp }

@Suppress("UNCHECKED_CAST")
private fun <T> tokens(holder: Any): List<Pair<String, T>> = holder.javaClass.declaredFields
    .filter { !it.isSynthetic && it.name != "INSTANCE" && !it.name.startsWith("$") }
    .map { field -> field.isAccessible = true; field.name to field.get(null) as T }
