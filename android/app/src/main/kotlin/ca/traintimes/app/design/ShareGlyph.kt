package ca.traintimes.app.design

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

/** The share glyph (the iPhone's `square.and.arrow.up`, redrawn as our own vector, D164 (e)): an arrow out of an open box. */
@Composable
fun ShareGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(size.minDimension * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val arrow = Path().apply {
            moveTo(w * 0.5f, h * 0.62f)
            lineTo(w * 0.5f, h * 0.04f)
            moveTo(w * 0.32f, h * 0.21f)
            lineTo(w * 0.5f, h * 0.04f)
            lineTo(w * 0.68f, h * 0.21f)
        }
        val box = Path().apply {
            moveTo(w * 0.37f, h * 0.38f)
            lineTo(w * 0.17f, h * 0.38f)
            lineTo(w * 0.17f, h * 0.96f)
            lineTo(w * 0.83f, h * 0.96f)
            lineTo(w * 0.83f, h * 0.38f)
            lineTo(w * 0.63f, h * 0.38f)
        }
        drawPath(arrow, tint, style = stroke)
        drawPath(box, tint, style = stroke)
    }
}
