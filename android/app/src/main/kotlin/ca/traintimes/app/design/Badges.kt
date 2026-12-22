package ca.traintimes.app.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.formatter.TimeFormatter
import kotlin.math.PI
import kotlin.math.sin

/** A train's status as the timeline card says it (the iPhone's `TripStatus`, D12, D50, D86, D114): a closed set. */
sealed interface TripStatus {
    data object OnTime : TripStatus
    data class Delayed(val minutes: Int) : TripStatus
    data object Cancelled : TripStatus
    data object StopSkipped : TripStatus
    data object Scheduled : TripStatus
    data class LastReported(val time: String) : TripStatus
    data object Offline : TripStatus
    data object Departed : TripStatus
    data object Boarding : TripStatus

    /** Live information: a filled dot. Scheduled, Last reported and Offline are a ring. */
    val isLive: Boolean
        get() = when (this) {
            OnTime, is Delayed, Cancelled, StopSkipped, Departed, Boarding -> true
            Scheduled, is LastReported, Offline -> false
        }

    val ink: Color
        @Composable get() = when (this) {
            OnTime -> TTColor.ontimeInk
            is Delayed -> TTColor.delayInk
            Cancelled, StopSkipped -> TTColor.cancelInk
            Scheduled, is LastReported, Offline -> TTColor.scheduledInk
            Departed -> TTColor.inkSecondary
            Boarding -> TTColor.accent
        }

    val text: String
        @Composable get() = when (this) {
            OnTime -> stringResource(R.string.status_on_time)
            is Delayed -> stringResource(R.string.status_delayed, TimeFormatter.duration(minutes))
            Cancelled -> stringResource(R.string.status_cancelled)
            StopSkipped -> stringResource(R.string.status_stop_skipped)
            Scheduled -> stringResource(R.string.status_scheduled)
            is LastReported -> stringResource(R.string.status_last_reported, time)
            Offline -> stringResource(R.string.status_offline)
            Departed -> stringResource(R.string.trip_departed)
            Boarding -> stringResource(R.string.status_boarding)
        }

    companion object
}

/**
 * The timeline card's status (TT-157, D50): a 10 dp dot and the word, 15 sp semibold, in the status colour. Filled for
 * live information, a ring for Scheduled, Last reported and Offline. Boarding's dot pings (TT-233).
 */
@Composable
fun StatusLine(
    status: TripStatus,
    modifier: Modifier = Modifier,
    dot: Dp = 10.dp,
    style: TextStyle = TTFont.badgeLarge,
    /** Words of the page's own in the status's look ("9 min late", "Boarding now" on Trip details); the status's word when null. */
    text: String? = null,
) {
    val ink = status.ink
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
        Box(Modifier.size(dot), contentAlignment = Alignment.Center) {
            if (status == TripStatus.Boarding) BoardingPing(ink, dot)
            Canvas(Modifier.size(dot)) {
                val ring = 2.dp.toPx()
                if (status.isLive) drawCircle(ink) else drawCircle(ink, radius = (size.minDimension - ring) / 2, style = Stroke(ring))
            }
        }
        Text(text ?: status.text, style = style.monospacedDigit(), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The Boarding dot's ping (TT-233, D114): a halo that grows from the dot to 7 dp out while it fades, every 1.6 s, from
 * the frame clock. None when launch motion is off (screenshot tests), so they stay still.
 */
@Composable
private fun BoardingPing(colour: Color, dot: Dp) {
    if (!LocalPlaysLaunchMotion.current) return
    var nanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { nanos = it } }
    Box(
        Modifier.size(dot).drawBehind {
            val phase = (nanos / 1e9 % PING_PERIOD) / PING_PERIOD
            val progress = ScheduleCurves.easeOut(phase)
            val radius = size.minDimension / 2 + PING_REACH.toPx() * progress.toFloat()
            drawCircle(colour.copy(alpha = (PING_STRENGTH * (1 - progress)).toFloat()), radius = radius)
        },
    )
}

private const val PING_PERIOD = 1.6
private val PING_REACH = 7.dp
private const val PING_STRENGTH = 0.6

/**
 * "Platform" and the one platform pill (the iPhone's `PlatformTag`/`PlatformBadge`, TT-199, D82): the number, or a dash
 * until GO posts it, which pulses while the next train waits for it (TT-162, D55). Filled while the train is Boarding
 * (TT-233): accent ground, on-accent number.
 */
@Composable
fun PlatformTag(
    number: String?,
    modifier: Modifier = Modifier,
    size: Float = 15f,
    pillSize: Float = 14f,
    pulses: Boolean = false,
    showsLabel: Boolean = true,
    isFilled: Boolean = false,
    /** "Platform" over the pill, both at the end (Trip details' top card), instead of beside it. */
    stacked: Boolean = false,
    /** The pill's own measures; scaled from [pillSize] when null. */
    metrics: PillMetrics? = null,
) {
    val label = @Composable {
        if (showsLabel) {
            Text(stringResource(R.string.schedule_platform_label), style = TTFont.subhead.copy(fontSize = size.sp), color = TTColor.inkSecondary, maxLines = 1)
        }
    }
    val pill = metrics ?: PillMetrics.scaled(pillSize)
    if (stacked) {
        Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            label()
            PlatformBadge(number, pillSize, pill, pulses, isFilled)
        }
    } else {
        Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
            label()
            PlatformBadge(number, pillSize, pill, pulses, isFilled)
        }
    }
}

/** A platform pill's measures (the iPhone's `PlatformBadge.Metrics`). */
data class PillMetrics(val height: Dp, val minWidth: Dp, val padding: Dp, val radius: Dp, val dashWidth: Dp, val dashHeight: Dp) {
    companion object {
        /** The pill grown from its number's size, as on Schedule's cards. */
        fun scaled(size: Float) = PillMetrics(
            height = (size * 1.6f).dp,
            minWidth = (size * 2.45f).dp,
            padding = (size * 0.55f).dp,
            radius = (size * 0.38f).dp,
            dashWidth = size.dp,
            dashHeight = maxOf(2f, size * 0.15f).dp,
        )

        /** Trip details' top card (TT-274): 40 dp tall, at least 56 wide, 12 dp corners, an 18 by 3 dash. */
        val tripCard = PillMetrics(height = 40.dp, minWidth = 56.dp, padding = 12.dp, radius = 12.dp, dashWidth = 18.dp, dashHeight = 3.dp)
    }
}

@Composable
private fun PlatformBadge(number: String?, size: Float, metrics: PillMetrics, pulses: Boolean, isFilled: Boolean) {
    val dark = LocalTTDark.current
    val ground = when {
        isFilled -> TTColor.accent
        number != null -> TTColor.accent.copy(alpha = if (dark) 0.18f else 0.12f)
        else -> TTColor.inkTertiary.copy(alpha = if (dark) 0.25f else 0.14f)
    }
    val pulse = if (pulses && number == null) pulseAlpha() else 1f
    Box(
        Modifier
            .height(metrics.height)
            .defaultMinSize(minWidth = metrics.minWidth)
            .background(ground, RoundedCornerShape(metrics.radius))
            .padding(horizontal = metrics.padding),
        contentAlignment = Alignment.Center,
    ) {
        if (number != null) {
            Text(
                number,
                style = TTFont.badge.copy(fontSize = size.sp).monospacedDigit(),
                color = if (isFilled) TTColor.onAccent else TTColor.accent,
                maxLines = 1,
            )
        } else {
            val dash = if (dark) TTColor.inkSecondary else TTColor.inkTertiary
            Box(
                Modifier
                    .width(metrics.dashWidth)
                    .height(metrics.dashHeight)
                    .graphicsLayer { alpha = pulse }
                    .background(dash, CircleShape),
            )
        }
    }
}

/** The waiting dash's pulse: 1 to 0.4 and back over 0.8 s each way, from the frame clock; still without motion. */
@Composable
private fun pulseAlpha(): Float {
    if (!LocalPlaysLaunchMotion.current) return 1f
    var nanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { nanos = it } }
    val phase = (nanos / 1e9 % 1.6) / 1.6
    return (0.7 + 0.3 * sin(2 * PI * phase + PI / 2)).toFloat()
}

/**
 * Express on the timeline card (TT-157, D50): a 16 dp bolt in an 18 dp box, accent when the train runs express,
 * control-border with a slash when it does not, so every card keeps the same shape. The app's own glyph (D164).
 */
@Composable
fun ExpressBolt(isExpress: Boolean, modifier: Modifier = Modifier) {
    val tint = if (isExpress) TTColor.accent else TTColor.controlBorder
    Box(modifier.size(18.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(16.dp).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            val w = size.width
            val h = size.height
            fun p(x: Float, y: Float) = Offset(w * x / 24f, h * y / 24f)
            drawPath(boltPath(w, h), tint)
            if (!isExpress) {
                // The slash, with a gap cut out of the bolt on either side of it.
                drawLine(Color.Black, p(3f, 3f), p(21f, 21f), w * 0.22f, StrokeCap.Round, blendMode = BlendMode.Clear)
                drawLine(tint, p(3f, 3f), p(21f, 21f), w * 0.09f, StrokeCap.Round)
            }
        }
    }
}

/** The bolt (the iPhone's `bolt.fill`) on a 24-unit grid scaled to [w] by [h]: the app's own glyph (D164). */
fun boltPath(w: Float, h: Float): Path = Path().apply {
    fun p(x: Float, y: Float) = Offset(w * x / 24f, h * y / 24f)
    val points = listOf(p(13.5f, 1.5f), p(4f, 13.5f), p(11f, 13.5f), p(9.5f, 22.5f), p(20f, 9.5f), p(13f, 9.5f))
    moveTo(points[0].x, points[0].y)
    points.drop(1).forEach { lineTo(it.x, it.y) }
    close()
}

/** The filled bolt in one colour: Express on Trip details (D35). */
@Composable
fun BoltGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) { drawPath(boltPath(size.width, size.height), tint) }
}
