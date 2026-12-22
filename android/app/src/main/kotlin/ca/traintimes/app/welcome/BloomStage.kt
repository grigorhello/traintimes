package ca.traintimes.app.welcome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.AppMarkTile
import ca.traintimes.app.design.LineTile
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.lineColor
import ca.traintimes.shared.models.GoLineColor
import ca.traintimes.shared.models.Line
import kotlin.math.roundToInt

/** The seven lines as `Line`s, in the picture's order. */
internal val PictureLines: List<Line> = GoLineColor.lines.map { (id, name) -> Line(id, name, null) }

/**
 * The network's picture (the iPhone's `BloomStage`): the seven lines out of the mark, their rings, the mark and, on the
 * splash, the name; on the cold start with a saved route the tiles too. Drawn from a [BloomPose], moved down by
 * `pictureOffset` dp as it becomes the welcome. `glint` is the white dash's place: the line and its head, 1 at the tip.
 */
@Composable
fun BloomStage(
    layout: WelcomeLayout,
    pose: BloomPose,
    modifier: Modifier = Modifier,
    markSize: Dp = 96.dp,
    pictureOffset: Float = 0f,
    nameShown: Float = 1f,
    drawsTiles: Boolean = false,
    glint: Pair<Int, Float>? = null,
) {
    val geometry = remember(layout) { NetworkGeometry(layout.splashHub, layout.scale) }
    val towardWhite = if (LocalTTDark.current) 0.42 else 0.0
    val colours = PictureLines.map { lineColor(it, towardWhite) }
    val canvas = TTColor.canvas
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            translate(0f, pictureOffset.dp.toPx()) {
                for (index in PictureLines.indices) {
                    val path = geometry.path(index, density)
                    trimmed(path, 0f, pose.draw[index])?.let {
                        drawPath(it, colours[index], style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    val ringAlpha = pose.rings[index].coerceIn(0f, 1f)
                    if (ringAlpha > 0f) {
                        for (ring in geometry.rings(index)) {
                            val centre = ring * density
                            drawCircle(canvas, radius = 5.75.dp.toPx(), center = centre, alpha = ringAlpha)
                            drawCircle(colours[index], radius = 4.5.dp.toPx(), center = centre, alpha = ringAlpha, style = Stroke(2.5.dp.toPx()))
                        }
                    }
                }
                glint?.let { (index, head) ->
                    val dash = LaunchMotion.GLINT_LENGTH / geometry.length(index).coerceAtLeast(1f)
                    val from = head.coerceIn(0f, 1f)
                    val to = (head + dash).coerceIn(0f, 1f)
                    if (to > from) {
                        trimmed(geometry.path(index, density), from, to)?.let {
                            drawPath(it, Color.White.copy(alpha = 0.8f), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                        }
                    }
                }
            }
        }
        if (drawsTiles) {
            PictureLines.forEachIndexed { index, line ->
                val pop = pose.tiles[index]
                LineTile(
                    line,
                    Modifier
                        .centredAt(geometry.tip(index) + Offset(0f, pictureOffset))
                        .graphicsLayer {
                            val scale = 0.6f + 0.4f * pop
                            scaleX = scale
                            scaleY = scale
                            alpha = pop.coerceIn(0f, 1f)
                        },
                )
            }
        }
        AppMarkTile(
            markSize,
            Modifier
                .centredAt(geometry.hub + Offset(0f, pictureOffset))
                .graphicsLayer {
                    val scale = 0.9f + 0.1f * pose.mark
                    scaleX = scale
                    scaleY = scale
                },
        )
        Text(
            text = stringResource(R.string.app_name),
            style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, color = TTColor.ink),
            modifier = Modifier
                .centredAt(geometry.hub + Offset(0f, pictureOffset + 80f + (1 - pose.name) * 10f))
                .graphicsLayer { alpha = (pose.name * nameShown).coerceIn(0f, 1f) },
        )
    }
}

/** The part of `path` from `from` to `to` of its length, or null when nothing of it is drawn. */
private fun trimmed(path: Path, from: Float, to: Float): Path? {
    if (to <= from || to <= 0f) return null
    if (from <= 0f && to >= 1f) return path
    val measure = PathMeasure()
    measure.setPath(path, false)
    val length = measure.length
    val out = Path()
    measure.getSegment(length * from.coerceIn(0f, 1f), length * to.coerceIn(0f, 1f), out, true)
    return out
}

/** Places a child with its centre at `centre` dp in its parent, whatever its size. */
internal fun Modifier.centredAt(centre: Offset): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(placeable.width, placeable.height) {
            placeable.place(
                IntOffset(
                    (centre.x.dp.toPx() - placeable.width / 2f).roundToInt(),
                    (centre.y.dp.toPx() - placeable.height / 2f).roundToInt(),
                ),
            )
        }
    }
