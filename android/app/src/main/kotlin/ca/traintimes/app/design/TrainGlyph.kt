package ca.traintimes.app.design

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin

/**
 * The train (the iPhone's `TrainGlyph`, `Shared/`): a rounded body with its window and wheels cut out, on a rail, in a
 * 100 unit square. The ride's train mark, the ride strip and the "You’re on the 5:13 PM" line draw it.
 */
@Composable
fun TrainGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) { drawPath(trainPath(size.minDimension, Offset((size.width - size.minDimension) / 2, (size.height - size.minDimension) / 2)), tint) }
}

fun trainPath(side: Float, origin: Offset = Offset.Zero): Path {
    val unit = side / 100f
    fun box(x: Float, y: Float, width: Float, height: Float) =
        Rect(Offset(origin.x + x * unit, origin.y + y * unit), Size(width * unit, height * unit))
    return Path().apply {
        fillType = PathFillType.EvenOdd
        addRoundRect(
            RoundRect(
                box(18f, 18f, 64f, 62f),
                topLeft = CornerRadius(18f * unit), topRight = CornerRadius(18f * unit),
                bottomRight = CornerRadius(10f * unit), bottomLeft = CornerRadius(10f * unit),
            ),
        )
        addRoundRect(RoundRect(box(28f, 30f, 44f, 22f), CornerRadius(5f * unit)))
        addOval(box(30f, 60f, 12f, 12f))
        addOval(box(58f, 60f, 12f, 12f))
        addRoundRect(RoundRect(box(24f, 86f, 52f, 7f), CornerRadius(3.5f * unit)))
    }
}

/** A chevron, down ([down]) or to the end: the ride screen's close and the ride strip's arrow. */
@Composable
fun ChevronGlyph(tint: Color, modifier: Modifier = Modifier, down: Boolean = false, weight: Float = 0.14f) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            if (down) {
                moveTo(w * 0.2f, h * 0.36f)
                lineTo(w * 0.5f, h * 0.66f)
                lineTo(w * 0.8f, h * 0.36f)
            } else {
                moveTo(w * 0.36f, h * 0.2f)
                lineTo(w * 0.66f, h * 0.5f)
                lineTo(w * 0.36f, h * 0.8f)
            }
        }
        drawPath(path, tint, style = Stroke(size.minDimension * weight, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
