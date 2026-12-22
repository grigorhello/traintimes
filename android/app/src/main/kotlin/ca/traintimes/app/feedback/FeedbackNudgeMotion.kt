package ca.traintimes.app.feedback

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The Feedback button asking (the iPhone's `FeedbackNudgeMotion`, TT-228, D112, with the bounce of TT-252, D128): the
 * bubble's two lines pull back, a question mark is drawn inside it, the bubble tilts like a head asking and the button
 * fills solid and bounces bigger and smaller, then the mark is erased and the lines are written again. 2.6 s, drawn from
 * the frame clock by [frame]. No haptic (D95 rule 1).
 */
object FeedbackNudgeMotion {
    /** One frame of the play; every value is at rest in [REST]. */
    data class Frame(
        /** The round button's size (the labelled pill bounces less, [pillScale]). */
        val scale: Float = 1f,
        /** The solid accent over the soft one, 0 to 1. */
        val fill: Float = 0f,
        /** The glyph and label in the on-accent colour from 0.5: flipped at once where the fill is half way (D112). */
        val ink: Float = 0f,
        val tilt: Float = 0f,
        val glyphScale: Float = 1f,
        /** How much of each text line is drawn, from its left end. */
        val upper: Float = 1f,
        val lower: Float = 1f,
        /** The question mark's hook, drawn from [hookFrom] to [hookTo] along its path. */
        val hookFrom: Float = 0f,
        val hookTo: Float = 0f,
        /** The question mark's dot, 0 to 1 (it pops a little past 1). */
        val dot: Float = 0f,
    )

    const val BUTTON_SCALE = 1.15f
    /** The labelled pill moves this share of the round button's bounce. */
    const val PILL_SHARE = 0.45f
    const val TILT = -10f
    const val GLYPH_SCALE = 1.08f
    /** The whole play, to the last line written again. */
    const val DURATION_MS = 2_600L

    val REST = Frame()
    /** As it asks, about 1000 ms in: the moment the screenshots freeze. */
    val ASKING = Frame(BUTTON_SCALE, 1f, 1f, TILT, GLYPH_SCALE, 0f, 0f, 0f, 1f, 1f)

    fun pillScale(scale: Float): Float = 1 + (scale - 1) * PILL_SHARE

    /** The play's frame [ms] milliseconds in. */
    fun frame(ms: Long): Frame {
        if (ms <= 0 || ms >= DURATION_MS) return REST
        val t = ms / 1000.0
        return Frame(
            scale = SCALE.at(t),
            fill = FILL.at(t),
            ink = INK.at(t),
            tilt = TILT_TRACK.at(t),
            glyphScale = GLYPH_TRACK.at(t),
            upper = UPPER.at(t),
            lower = LOWER.at(t),
            hookFrom = HOOK_FROM.at(t),
            hookTo = HOOK_TO.at(t),
            dot = DOT.at(t),
        )
    }

    /** One step of a track: from the last value to [to] over [seconds], eased, or by a spring of [response] and [bounce]. */
    private class Step(val to: Float, val seconds: Double, val easing: Easing? = null, val response: Double = 0.0, val bounce: Double = 0.0, val jumps: Boolean = false)

    private class Track(val start: Float, vararg val steps: Step) {
        fun at(t: Double): Float {
            var from = start
            var begin = 0.0
            for (step in steps) {
                if (step.jumps) {
                    if (t < begin) return from
                    from = step.to
                    continue
                }
                val end = begin + step.seconds
                if (t < end) {
                    val local = t - begin
                    val progress = when {
                        step.response > 0 -> springStep(local, step.response, step.bounce)
                        else -> (step.easing ?: LINEAR).transform((local / step.seconds).toFloat()).toDouble()
                    }
                    return (from + (step.to - from) * progress).toFloat()
                }
                from = step.to
                begin = end
            }
            return from
        }
    }

    /** A spring's step response (SwiftUI's `Spring(duration:bounce:)`: the response and damping 1 − bounce). */
    private fun springStep(t: Double, response: Double, bounce: Double): Double {
        val omega = 2 * PI / response
        val zeta = 1 - bounce
        val damped = omega * sqrt(1 - zeta * zeta)
        return 1 - exp(-zeta * omega * t) * (cos(damped * t) + zeta * omega / damped * sin(damped * t))
    }

    private val LINEAR = Easing { it }
    /** The canvas's ease-out, (0.2, 0.9, 0.25, 1). */
    private val OUT = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f)
    private val EASE_IN = CubicBezierEasing(0.42f, 0f, 1f, 1f)
    private val EASE_OUT = CubicBezierEasing(0f, 0f, 0.58f, 1f)
    private val EASE_IN_OUT = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

    private fun spring(to: Float, seconds: Double, response: Double, bounce: Double) = Step(to, seconds, response = response, bounce = bounce)
    private fun eased(to: Float, seconds: Double, easing: Easing? = null) = Step(to, seconds, easing)
    private fun jump(to: Float) = Step(to, 0.0, jumps = true)

    // 0–1.0 the pop and its bounces; 1.0–1.88 one more beat while it asks; then back.
    private val SCALE = Track(
        1f,
        spring(BUTTON_SCALE, 1.0, 0.55, 0.7),
        eased(1.23f, 0.16, EASE_IN_OUT),
        spring(BUTTON_SCALE, 0.72, 0.42, 0.65),
        spring(1f, 0.64, 0.5, 0.35),
        eased(1f, 0.08),
    )
    // 0–300 the fill; back 1950–2400.
    private val FILL = Track(0f, eased(1f, 0.3, OUT), eased(1f, 1.65), eased(0f, 0.45, EASE_IN_OUT))
    // The colour flips where the fill is half way: 60 ms in, 2175 ms on the way back.
    private val INK = Track(0f, eased(0f, 0.06), jump(1f), eased(1f, 2.115), jump(0f))
    // 140–640 the lean; back 1900–2500.
    private val TILT_TRACK = Track(0f, eased(0f, 0.14), spring(TILT, 0.5, 0.45, 0.45), eased(TILT, 1.26), spring(0f, 0.6, 0.5, 0.35), eased(0f, 0.1))
    private val GLYPH_TRACK = Track(1f, eased(1f, 0.14), spring(GLYPH_SCALE, 0.5, 0.45, 0.45), eased(GLYPH_SCALE, 1.26), spring(1f, 0.6, 0.5, 0.35), eased(1f, 0.1))
    // The lines pull back (lower 0–160, upper 60–220) and are written again (upper 2200–2400, lower 2330–2520).
    private val UPPER = Track(1f, eased(1f, 0.06), eased(0f, 0.16, EASE_IN), eased(0f, 1.98), eased(1f, 0.2, EASE_OUT))
    private val LOWER = Track(1f, eased(0f, 0.16, EASE_IN), eased(0f, 2.17), eased(1f, 0.19, EASE_OUT))
    // The hook is drawn 180–540, erased from the same end 1900–2150, then both ends go back to the start together.
    private val HOOK_TO = Track(0f, eased(0f, 0.18), eased(1f, 0.36, OUT), eased(1f, 1.66), jump(0f))
    private val HOOK_FROM = Track(0f, eased(0f, 1.9), eased(1f, 0.25, EASE_IN_OUT), eased(1f, 0.05), jump(0f))
    // The dot pops in 520–820 and shrinks away 1850–1980.
    private val DOT = Track(0f, eased(0f, 0.52), spring(1f, 0.3, 0.3, 0.5), eased(1f, 1.03), eased(0f, 0.13, EASE_IN))
}
