package ca.traintimes.app.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ca.traintimes.app.alerts.BellFace
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val BELL_BODY = PathParser().parsePathString(
    "M12,4.4 C8.9,4.4 6.7,6.9 6.7,10.1 L6.7,14.4 L4.9,16.9 C4.5,17.5 4.9,18.3 5.6,18.3 L18.4,18.3 C19.1,18.3 19.5,17.5 19.1,16.9 L17.3,14.4 L17.3,10.1 C17.3,6.9 15.1,4.4 12,4.4 Z",
).toPath()
private val BELL_CLAPPER = PathParser().parsePathString(
    "M9.6,19.6 L14.4,19.6 C14.2,20.9 13.2,21.8 12,21.8 C10.8,21.8 9.8,20.9 9.6,19.6 Z",
).toPath()
private val CHECK = PathParser().parsePathString("M6.5,12.6 L10.3,16.3 L17.5,8").toPath()

/**
 * The bell (D164 (e): SF Symbols' `bell`, `bell.fill` and their slashed forms redrawn): its knob, body and clapper in a
 * 24 unit box; outline at [weight] units, or filled; [slashed] crosses it with a gap cut either side of the bar.
 */
@Composable
fun BellGlyph(tint: Color, filled: Boolean, modifier: Modifier = Modifier, slashed: Boolean = false, weight: Float = 1.7f) {
    Canvas(modifier.graphicsLayer { compositingStrategy = if (slashed) CompositingStrategy.Offscreen else CompositingStrategy.Auto }) {
        val unit = size.minDimension / 24f
        scale(unit, unit, pivot = Offset.Zero) {
            if (filled) drawPath(BELL_BODY, tint) else drawPath(BELL_BODY, tint, style = Stroke(weight, join = StrokeJoin.Round))
            drawCircle(tint, radius = 1.35f, center = Offset(12f, 3.4f))
            drawPath(BELL_CLAPPER, tint)
            if (slashed) {
                val from = Offset(4.2f, 3f)
                val to = Offset(19.8f, 21f)
                drawLine(Color.Black, from, to, strokeWidth = weight + 2.4f, cap = StrokeCap.Round, blendMode = BlendMode.Clear)
                drawLine(tint, from, to, strokeWidth = weight, cap = StrokeCap.Round)
            }
        }
    }
}

/** A tick (SF Symbols' `checkmark`), stroked at [weight] units in a 24 unit box. */
@Composable
fun CheckGlyph(tint: Color, modifier: Modifier = Modifier, weight: Float = 2.6f) {
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        scale(unit, unit, pivot = Offset.Zero) {
            drawPath(CHECK, tint, style = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A filled circle with an exclamation mark cut out (SF Symbols' `exclamationmark.circle.fill`). */
@Composable
fun ExclamationGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val unit = size.minDimension / 24f
        scale(unit, unit, pivot = Offset.Zero) {
            drawCircle(tint, radius = 10f, center = Offset(12f, 12f))
            drawLine(Color.Black, Offset(12f, 6.8f), Offset(12f, 13.2f), strokeWidth = 2.4f, cap = StrokeCap.Round, blendMode = BlendMode.Clear)
            drawCircle(Color.Black, radius = 1.4f, center = Offset(12f, 17f), blendMode = BlendMode.Clear)
        }
    }
}

val BellFace.isFilled: Boolean get() = this == BellFace.ON || this == BellFace.WAITING

/**
 * The bell on a departure card (the iPhone's `AlertBellButton`, TT-141, TT-166, D62, D72): outline in ink-secondary
 * when off, filled in accent when on, half strength while saving, crossed while notifications are off, the outline in
 * accent held at 1.12 while Android asks. Turning on it swells to 1.3 over 0.1 s and springs back (`TTMotion.pop`);
 * turning off it settles from 0.86 (`TTMotion.settle`); each increase of [shakes] shakes it 7, 6, 4 and 2 dp over 420 ms.
 * [feel] is null on the cards: the bell's model plays the bell's feels (D95).
 *
 * Pointing at the bell (TT-288, D159, Schedule canvas board 34; TT-311): each increase of [hint] pops it once, 1 to 1.3
 * over 0.1 s and back on the pop's spring, draws it in the accent for 1 s and sends one accent ring out from 18 to 52 dp,
 * fading over 500 ms. Silent: nothing was tapped. Where nothing moves (screenshots) only the accent shows.
 */
@Composable
fun AlertBellButton(
    face: BellFace,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shakes: Int = 0,
    glyph: Dp = 26.dp,
    target: Dp = 48.dp,
    tint: Color? = null,
    weight: Float = 1.7f,
    feel: HapticMoment? = null,
    tag: String? = null,
    hint: Int = 0,
) {
    val plays = LocalPlaysLaunchMotion.current
    val scale = remember { Animatable(if (face == BellFace.ASKING) ASKING_SCALE else 1f) }
    val shake = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(face) }
    var shakesSeen by remember { mutableStateOf(shakes) }
    LaunchedEffect(face, plays) {
        val was = shown
        shown = face
        if (!plays) return@LaunchedEffect scale.snapTo(if (face == BellFace.ASKING) ASKING_SCALE else 1f)
        when {
            face == BellFace.ASKING -> scale.animateTo(ASKING_SCALE, tween(120, easing = LinearOutSlowInEasing))
            face.isFilled && !was.isFilled -> {
                scale.animateTo(1.3f, tween(100, easing = LinearOutSlowInEasing))
                scale.animateTo(1f, POP.spec())
            }
            !face.isFilled && was.isFilled -> {
                scale.snapTo(0.86f)
                scale.animateTo(1f, SETTLE.spec())
            }
            else -> scale.animateTo(1f, SETTLE.spec())
        }
    }
    LaunchedEffect(shakes, plays) {
        if (shakes == shakesSeen) return@LaunchedEffect
        shakesSeen = shakes
        if (!plays) return@LaunchedEffect
        for ((x, ms) in listOf(-7f to 70, 6f to 90, -4f to 90, 2f to 90, 0f to 80)) shake.animateTo(x, tween(ms))
    }
    var hintsSeen by remember { mutableStateOf(hint) }
    var pointedAt by remember { mutableStateOf(false) }
    val ring = remember { Animatable(1f) }
    LaunchedEffect(hint, plays) {
        if (hint == hintsSeen) return@LaunchedEffect
        hintsSeen = hint
        pointedAt = true
        if (plays) {
            launch {
                ring.snapTo(0f)
                ring.animateTo(1f, tween(500, easing = LinearOutSlowInEasing))
            }
            scale.animateTo(HINT_SCALE, tween(100, easing = LinearOutSlowInEasing))
            scale.animateTo(1f, POP.spec())
        }
        delay(HINT_ACCENT_MS)
        pointedAt = false
    }
    val colour = tint ?: when {
        pointedAt -> TTColor.accent
        face == BellFace.OFF || face == BellFace.CROSSED -> TTColor.inkSecondary
        else -> TTColor.accent
    }
    val ringColour = TTColor.accent
    TTButton(
        feel = feel,
        onClick = onClick,
        pressScale = 1f,
        modifier = modifier
            .size(target)
            // The ring goes out behind the bell from its centre, unscaled by its pop.
            .drawBehind {
                val progress = ring.value
                if (progress >= 1f) return@drawBehind
                val diameter = (18 + (52 - 18) * progress).dp.toPx()
                drawCircle(ringColour.copy(alpha = 0.6f * (1 - progress)), radius = diameter / 2, style = Stroke(2.dp.toPx()))
            }
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                translationX = shake.value.dp.toPx()
            }
            .semantics {
                contentDescription = label
                stateDescription = face.name.lowercase()
            }
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
    ) {
        Box(contentAlignment = Alignment.Center) {
            BellGlyph(
                tint = colour,
                filled = face.isFilled,
                slashed = face == BellFace.CROSSED,
                weight = weight,
                modifier = Modifier.size(glyph).graphicsLayer { alpha = if (face == BellFace.WAITING) 0.5f else 1f },
            )
        }
    }
}

private const val ASKING_SCALE = 1.12f
/** Pointing at the bell (TT-288): its pop's peak, and how long it stays in the accent. */
private const val HINT_SCALE = 1.3f
private const val HINT_ACCENT_MS = 1_000L
/** `TTMotion.pop` and `TTMotion.settle`. */
private val POP = LaunchMotion.Spring(0.35, 0.45)
private val SETTLE = LaunchMotion.Spring(0.40, 0.70)
