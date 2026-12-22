package ca.traintimes.app.design

import androidx.compose.animation.core.CubicBezierEasing
import ca.traintimes.app.welcome.LaunchMotion.Spring
import ca.traintimes.shared.schedule.TimelineMetrics
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** The curves Schedule's motion is drawn with: SwiftUI's ease-out and ease-in-out, as the iPhone draws them. */
object ScheduleCurves {
    private val out = CubicBezierEasing(0f, 0f, 0.58f, 1f)
    private val inOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

    fun easeOut(x: Double): Double = out.transform(x.coerceIn(0.0, 1.0).toFloat()).toDouble()

    fun easeInOut(x: Double): Double = inOut.transform(x.coerceIn(0.0, 1.0).toFloat()).toDouble()

    /** The iPhone's `TTMotion` springs Schedule plays, as response and damping. */
    val cascade = Spring(0.44, 0.62)
    val drawIn = Spring(0.28, 1.0)
    val stepUp = Spring(0.55, 0.78)
    val nowGlide = Spring(0.35, 0.85)
    val liftBack = Spring(0.35, 0.45)
    val leadTime = Spring(0.45, 0.72)

    /** The card press's spring back (`TTMotion.cardPressBack`). */
    val cardPressBack = Spring(0.32, 0.78)

    /** The cascade's stagger: 60 ms, then 40 ms a card, from the sixth card on together. */
    fun cascadeDelay(order: Int): Double = 0.06 + 0.04 * min(order, 5)
}

/**
 * The cards cascading in when a new set of trains shows (the iPhone's `CascadeMotion`, TT-164, D61): each 20 dp up at
 * 0.96 of its size, fading in over 0.12 s and springing into place, 40 ms after the one above it. Rail marks only fade.
 */
object CascadeMotion {
    data class Pose(val opacity: Float = 1f, val offsetY: Float = 0f, val scale: Float = 1f)

    val REST = Pose()
    const val RISE = -20f
    const val START_SCALE = 0.96f
    const val FADE = 0.12
    val DURATION = ScheduleCurves.cascadeDelay(5) + 0.9

    fun pose(elapsed: Double, order: Int, moves: Boolean = true): Pose {
        if (elapsed >= DURATION) return REST
        val time = elapsed - ScheduleCurves.cascadeDelay(order)
        val opacity = when {
            time <= 0 -> 0f
            time >= FADE -> 1f
            else -> ScheduleCurves.easeOut(time / FADE).toFloat()
        }
        if (!moves) return Pose(opacity)
        val progress = if (time > 0) ScheduleCurves.cascade.at(time).toFloat() else 0f
        return Pose(opacity, RISE * (1 - progress), START_SCALE + (1 - START_SCALE) * progress)
    }
}

/**
 * The Now line playing once when the timeline shows (the iPhone's `NowPulse`, TT-164, D80): the rule draws across from
 * the rail, the dot swells to 1.7 and back over 0.6 s while a ring spreads to 3.4 times and fades, a second ring 0.3 s
 * later, and "Now" pops to 1.15.
 */
object NowPulse {
    data class Pose(
        val dotScale: Float = 1f,
        val ringScale: Float = 1f,
        val ringOpacity: Float = 0f,
        val echoScale: Float = 1f,
        val echoOpacity: Float = 0f,
        val ruleReveal: Float = 1f,
        val labelScale: Float = 1f,
        /** The line, dot and label gliding down onto a departing train's ring (D86); 0 at rest. */
        val offsetY: Float = 0f,
    )

    val REST = Pose()
    private const val RING = 0.6
    private const val ECHO_DELAY = 0.3
    const val DURATION = ECHO_DELAY + RING
    private const val PEAK = 1.7
    private const val PEAK_AT = 0.35
    private const val RING_END = 3.4
    const val RING_START_OPACITY = 0.6
    private const val LABEL_PEAK = 1.15
    private const val LABEL_DURATION = 0.45

    fun pose(elapsed: Double): Pose {
        if (elapsed < 0 || elapsed >= DURATION) return REST
        var dot = 1.0
        var ring = 1.0 to 0.0
        if (elapsed < RING) {
            val fraction = elapsed / RING
            dot = if (fraction < PEAK_AT) {
                1 + (PEAK - 1) * ScheduleCurves.easeOut(fraction / PEAK_AT)
            } else {
                PEAK - (PEAK - 1) * ScheduleCurves.easeOut((fraction - PEAK_AT) / (1 - PEAK_AT))
            }
            ring = ring(fraction)
        }
        val echoAt = (elapsed - ECHO_DELAY) / RING
        val echo = if (echoAt in 0.0..<1.0) ring(echoAt) else 1.0 to 0.0
        val label = if (elapsed < LABEL_DURATION) 1 + (LABEL_PEAK - 1) * sin(PI * elapsed / LABEL_DURATION) else 1.0
        return Pose(
            dotScale = dot.toFloat(),
            ringScale = ring.first.toFloat(),
            ringOpacity = ring.second.toFloat(),
            echoScale = echo.first.toFloat(),
            echoOpacity = echo.second.toFloat(),
            ruleReveal = min(1.0, ScheduleCurves.drawIn.at(elapsed)).toFloat(),
            labelScale = label.toFloat(),
        )
    }

    private fun ring(fraction: Double): Pair<Double, Double> {
        val spread = ScheduleCurves.easeOut(fraction)
        return (1 + (RING_END - 1) * spread) to RING_START_OPACITY * (1 - spread)
    }
}

/**
 * A train leaving Today's timeline at the minute tick or a poll (the iPhone's `DeparturePlay`, TT-203, D86): the Now line
 * glides onto its ring and the dot swells with one ring; the card presses to 0.96 and rises 88 dp, going flat and grey,
 * while its ring follows 30 dp up and fills to a small dot; "Departed" cross-fades in; the next card lifts to 1.03 as its
 * time grows to 34 sp and its countdown starts. Still by about 1.05 s.
 */
object DeparturePlay {
    /** A card's pose: on top of its place, how flat and grey it has gone (`look`, 1 departed), its status swap. */
    data class Card(
        val offsetY: Float = 0f,
        val scale: Float = 1f,
        val look: Float = 0f,
        val statusIn: Float = 0f,
        val statusOut: Float = 1f,
        val timeScale: Float = 1f,
        val countdown: Float = 1f,
        /** A departing lead's old countdown, held from the tick and faded with its status. */
        val leadOut: Float = 0f,
    ) {
        companion object {
            fun rest(departed: Boolean) =
                if (departed) Card(scale = TimelineMetrics.DEPARTED_SCALE.toFloat(), look = 1f, statusIn = 1f, statusOut = 0f) else Card()
        }
    }

    data class Rail(val offsetY: Float = 0f, val fill: Float = 1f)

    const val DELAY = 0.06
    private const val LOOK = 0.26
    private const val STATUS_OUT = 0.14
    private const val STATUS_IN_DELAY = 0.16
    private const val STATUS_IN = 0.2
    private const val RULE_DELAY = 0.34
    private const val NEXT_DELAY = 0.3
    private const val NEXT_UP = 0.12
    private const val NEXT_LIFT = 1.03
    private const val COUNTDOWN = 0.2
    const val GLINT_DELAY = 0.35
    private const val DOT_PEAK = 1.6
    private const val DOT_OUT = 0.16
    private const val DOT_BACK = 0.3
    private const val RING_END = 3.2
    private const val RING = 0.58
    const val DURATION = 1.1
    private const val LEAD_TIME_RATIO = 34.0 / 32.0

    private fun easeOut(time: Double, duration: Double) = ScheduleCurves.easeOut(time / duration)

    private fun stepUp(elapsed: Double): Double = if (elapsed > DELAY) ScheduleCurves.stepUp.at(elapsed - DELAY) else 0.0

    fun departing(elapsed: Double, wasLead: Boolean): Card {
        if (elapsed >= DURATION) return Card.rest(departed = true)
        val progress = stepUp(elapsed)
        val look = easeOut(elapsed - DELAY, LOOK)
        val out = 1 - easeOut(elapsed, STATUS_OUT)
        return Card(
            offsetY = (TimelineMetrics.DEPARTED_LIFT * (1 - progress)).toFloat(),
            scale = (1 - (1 - TimelineMetrics.DEPARTED_SCALE) * progress).toFloat(),
            look = look.toFloat(),
            statusOut = out.toFloat(),
            leadOut = if (wasLead) out.toFloat() else 0f,
            statusIn = easeOut(elapsed - STATUS_IN_DELAY, STATUS_IN).toFloat(),
            timeScale = if (wasLead) (1 + (LEAD_TIME_RATIO - 1) * (1 - look)).toFloat() else 1f,
        )
    }

    fun next(elapsed: Double): Card {
        if (elapsed >= DURATION) return Card()
        val time = elapsed - NEXT_DELAY
        val small = 1 / LEAD_TIME_RATIO
        if (time <= 0) return Card(timeScale = small.toFloat(), countdown = 0f)
        val scale = if (time < NEXT_UP) {
            1 + (NEXT_LIFT - 1) * easeOut(time, NEXT_UP)
        } else {
            NEXT_LIFT - (NEXT_LIFT - 1) * ScheduleCurves.liftBack.at(time - NEXT_UP)
        }
        return Card(
            scale = scale.toFloat(),
            timeScale = (small + (1 - small) * ScheduleCurves.leadTime.at(time)).toFloat(),
            countdown = easeOut(time, COUNTDOWN).toFloat(),
        )
    }

    fun rail(elapsed: Double): Rail {
        if (elapsed >= DURATION) return Rail()
        val progress = stepUp(elapsed)
        return Rail((TimelineMetrics.DEPARTED_RAIL_LIFT * (1 - progress)).toFloat(), progress.coerceIn(0.0, 1.0).toFloat())
    }

    /** The Now line, dot and label, after a move of [glide] dp. */
    fun now(elapsed: Double, glide: Float): NowPulse.Pose {
        if (elapsed >= DURATION) return NowPulse.REST
        val dot = elapsed - DELAY
        val dotScale = when {
            dot > 0 && dot < DOT_OUT -> 1 + (DOT_PEAK - 1) * easeOut(dot, DOT_OUT)
            dot >= DOT_OUT && dot < DOT_OUT + DOT_BACK -> DOT_PEAK - (DOT_PEAK - 1) * ScheduleCurves.easeInOut((dot - DOT_OUT) / DOT_BACK)
            else -> 1.0
        }
        val spread = if (dot > 0 && dot < RING) easeOut(dot, RING) else null
        return NowPulse.Pose(
            dotScale = dotScale.toFloat(),
            ringScale = spread?.let { 1 + (RING_END - 1) * it }?.toFloat() ?: 1f,
            ringOpacity = spread?.let { NowPulse.RING_START_OPACITY * (1 - it) }?.toFloat() ?: 0f,
            ruleReveal = if (elapsed <= RULE_DELAY) 0f else min(1.0, ScheduleCurves.drawIn.at(elapsed - RULE_DELAY)).toFloat(),
            offsetY = (-glide * (1 - ScheduleCurves.nowGlide.at(elapsed))).toFloat(),
        )
    }
}
