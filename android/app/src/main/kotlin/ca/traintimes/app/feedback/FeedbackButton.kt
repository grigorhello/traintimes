package ca.traintimes.app.feedback

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TTSize
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The app's feedback, as the screens reach it (the iPhone's `\.feedbackNudge` and the sheet each entry opens): the nudge,
 * and the one sheet the app's root draws while [source] is set. Null in screenshot tests of other screens, so their
 * headers keep no Feedback button (the iPhone's `showsFeedbackPill`).
 */
@Stable
class FeedbackAccess(val nudge: FeedbackNudge) {
    /** Where the open sheet was opened from; null while it is closed. */
    var source by mutableStateOf<FeedbackOpenSource?>(null)
        private set

    val isOpen: Boolean get() = source != null

    fun open(from: FeedbackOpenSource) {
        nudge.sheetOpened(from)
        source = from
    }

    fun close() {
        source = null
    }
}

val LocalFeedback = staticCompositionLocalOf<FeedbackAccess?> { null }

/** Screenshots draw the button as it asks ([FeedbackNudgeMotion.ASKING]), about 1000 ms in. */
val LocalFeedbackFrozen = staticCompositionLocalOf { false }

/**
 * The Feedback button (the iPhone's `ScheduleFeedbackEntry`, TT-202, D85): opens the feedback sheet and asks each time
 * the app's [FeedbackNudge] says so, drawn from the frame clock. Nothing without [LocalFeedback].
 */
@Composable
fun FeedbackButton(source: FeedbackOpenSource, tag: String, compact: Boolean, modifier: Modifier = Modifier) {
    val access = LocalFeedback.current ?: return
    val request by access.nudge.playRequest.collectAsState()
    // A request made before this button showed is not played again when it comes back on screen.
    val shownAt = remember { access.nudge.playRequest.value }
    var frame by remember { mutableStateOf(FeedbackNudgeMotion.REST) }
    LaunchedEffect(request) {
        if (request == shownAt) return@LaunchedEffect
        val start = withFrameMillis { it }
        while (true) {
            val elapsed = withFrameMillis { it } - start
            frame = FeedbackNudgeMotion.frame(elapsed)
            if (elapsed >= FeedbackNudgeMotion.DURATION_MS) break
        }
    }
    FeedbackPill(
        compact = compact,
        frame = if (LocalFeedbackFrozen.current) FeedbackNudgeMotion.ASKING else frame,
        tag = tag,
        onClick = { access.open(source) },
        modifier = modifier,
    )
}

/**
 * "Feedback" in accent on the soft accent capsule, 30 dp tall like the Notice chip, in a 44 dp tall target that takes
 * only the pill's height in its row; icon only when [compact]. While asking it fills, bounces and draws the question mark.
 */
@Composable
fun FeedbackPill(compact: Boolean, frame: FeedbackNudgeMotion.Frame, tag: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.schedule_feedback)
    val ink = if (frame.ink >= 0.5f) TTColor.onAccent else TTColor.accent
    val accent = TTColor.accent
    val soft = TTColor.accentSoft
    val scale = if (compact) frame.scale else FeedbackNudgeMotion.pillScale(frame.scale)
    TTButton(
        feel = HapticMoment.PRESS,
        onClick = onClick,
        modifier = modifier.height(TTSize.targetMin).testTag(tag).semantics { contentDescription = label },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Row(
                Modifier
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .height(30.dp)
                    .then(if (compact) Modifier.size(30.dp) else Modifier)
                    .background(soft, CircleShape)
                    .background(accent.copy(alpha = frame.fill), CircleShape)
                    .padding(start = if (compact) 0.dp else 8.dp, end = if (compact) 0.dp else TTSpace.s3),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            ) {
                FeedbackGlyph(
                    frame,
                    ink,
                    Modifier.size(GLYPH).graphicsLayer {
                        rotationZ = frame.tilt
                        scaleX = frame.glyphScale
                        scaleY = frame.glyphScale
                    },
                )
                if (!compact) Text(label, style = TTFont.badgeLarge.copy(letterSpacing = (-0.2).sp), color = ink, maxLines = 1)
            }
        }
    }
}

/** The labelled pill's width beyond its word: 8 dp, the glyph, 5 dp and 12 dp; the line row reserves it for the name. */
val FEEDBACK_PILL_CHROME: Dp = 8.dp + 20.dp + 5.dp + 12.dp

private val GLYPH = 20.dp

/**
 * The feedback bubble drawn in a 24-unit box (the iPhone's `FeedbackGlyph`, board 24's paths): the outline always, the
 * two text lines and the question mark as far as [frame] says.
 */
@Composable
fun FeedbackGlyph(frame: FeedbackNudgeMotion.Frame, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = min(size.width, size.height) / 24f
        val stroke = Stroke(width = unit * 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(bubble(unit), tint, style = stroke)
        trimmed(line(unit, 7.5f, 16.5f, 9f), 0f, frame.upper, tint, stroke)
        trimmed(line(unit, 7.5f, 13.5f, 12.5f), 0f, frame.lower, tint, stroke)
        val shown = frame.hookTo - frame.hookFrom
        if (shown > 0.005f) {
            // A short piece of the hook is only its round cap, which reads as the dot: it fades over the first tenth.
            trimmed(hook(unit), frame.hookFrom, frame.hookTo, tint.copy(alpha = tint.alpha * min(1f, shown / 0.12f)), stroke)
        }
        if (frame.dot > 0.01f) {
            val centre = Offset(12f * unit, 14.2f * unit)
            scale(frame.dot, centre) { drawCircle(tint, 1.1f * unit, centre) }
        }
    }
}

private fun DrawScope.trimmed(path: Path, from: Float, to: Float, tint: Color, stroke: Stroke) {
    if (to - from <= 0.01f) return
    val measure = PathMeasure()
    measure.setPath(path, false)
    val piece = Path()
    measure.getSegment(from * measure.length, to * measure.length, piece, true)
    drawPath(piece, tint, style = stroke)
}

private fun line(unit: Float, x0: Float, x1: Float, y: Float) = Path().apply {
    moveTo(x0 * unit, y * unit)
    lineTo(x1 * unit, y * unit)
}

/** M5.5 4.5h13a2.5 2.5 0 0 1 2.5 2.5v8a2.5 2.5 0 0 1-2.5 2.5H11l-4.6 3.4c-.4.3-.9 0-.9-.4v-3H5.5A2.5 2.5 0 0 1 3 15V7…z */
private fun bubble(unit: Float) = Path().apply {
    fun r(l: Float, t: Float) = Rect(l * unit, t * unit, (l + 5f) * unit, (t + 5f) * unit)
    moveTo(5.5f * unit, 4.5f * unit)
    lineTo(18.5f * unit, 4.5f * unit)
    arcTo(r(16f, 4.5f), -90f, 90f, false)
    lineTo(21f * unit, 15f * unit)
    arcTo(r(16f, 12.5f), 0f, 90f, false)
    lineTo(11f * unit, 17.5f * unit)
    lineTo(6.4f * unit, 20.9f * unit)
    cubicTo(6.0f * unit, 21.2f * unit, 5.5f * unit, 20.9f * unit, 5.5f * unit, 20.5f * unit)
    lineTo(5.5f * unit, 17.5f * unit)
    arcTo(r(3f, 12.5f), 90f, 90f, false)
    lineTo(3f * unit, 7f * unit)
    arcTo(r(3f, 4.5f), 180f, 90f, false)
    close()
}

/** The question mark's hook: the arc (centre 12, 8.71) over the top from its left, then down to (12, 12.1). */
private fun hook(unit: Float) = Path().apply {
    val start = -179.7 * Math.PI / 180
    val end = 58.4 * Math.PI / 180
    val steps = 36
    for (step in 0..steps) {
        val angle = start + (end - start) * step / steps
        val x = (12 + 2.1 * cos(angle)).toFloat() * unit
        val y = (8.711 + 2.1 * sin(angle)).toFloat() * unit
        if (step == 0) moveTo(x, y) else lineTo(x, y)
    }
    cubicTo(12.4f * unit, 10.92f * unit, 12f * unit, 11.4f * unit, 12f * unit, 12.1f * unit)
}

/**
 * The nudge's wait on a screen (the iPhone's `Stillness` and `TabFeedbackEntry`): while [still] and no feedback sheet is
 * up, the button plays whenever the nudge says, counted from now; anything over the screen cancels the wait.
 */
@Composable
fun FeedbackNudgeWhileStill(still: Boolean) {
    val access = LocalFeedback.current ?: return
    val waits = still && !access.isOpen
    LaunchedEffect(waits) { if (waits) access.nudge.playWhileStill() }
}

/** Every touch on the screen starts the nudge's wait again (TT-293, D156: nothing is redrawn for it). */
fun Modifier.restartsNudge(nudge: FeedbackNudge?): Modifier = if (nudge == null) this else pointerInput(nudge) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial)
            nudge.touched()
        }
    }
}
