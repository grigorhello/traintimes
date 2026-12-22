package ca.traintimes.app.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.shared.models.GoLineColor
import ca.traintimes.shared.models.Line

/** A line's colour (the iPhone's `GOLineColor.color(for:towardWhite:)`): GO's, else the feed's, else the ink. */
@Composable
fun lineColor(line: Line, towardWhite: Double = 0.0): Color =
    GoLineColor.rgb(line, towardWhite)?.let { Color(0xFF000000 or it.toLong()) } ?: TTColor.ink

/**
 * A line's tile (the iPhone's `LineTile`, D49): the code in white on the line's colour, 32 dp with a 9 dp radius; in
 * dark a 1 dp white 16 % edge keeps the darker lines off the canvas.
 */
@Composable
fun LineTile(line: Line, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(LineTileSize.radius)
    Box(
        modifier = modifier
            .size(LineTileSize.size)
            .background(lineColor(line), shape)
            .then(if (LocalTTDark.current) Modifier.border(1.dp, Color.White.copy(alpha = 0.16f), shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = line.id, style = TTFont.lineCode.copy(letterSpacing = 0.4.sp), color = Color.White, maxLines = 1)
    }
}

object LineTileSize {
    val size = 32.dp
    val radius = 9.dp
}

/** A hairline across its width (the iPhone's `Divider`): one pixel of the hairline colour. */
@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = TTColor.hairline) {
    val pixel = (1f / LocalDensity.current.density).dp
    Box(modifier.fillMaxWidth().height(pixel).background(color))
}
