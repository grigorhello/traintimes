package ca.traintimes.app.design

import ca.traintimes.app.welcome.LaunchMotion.Spring
import kotlin.math.max
import kotlin.math.min

/** The iPhone's `TTMotion` springs Schedule's header uses (TT-165, D59), as response and damping. */
object TTMotion {
    val cross = Spring(0.55, 0.74)
    val turn = Spring(0.50, 0.58)
    val press = Spring(0.40, 0.50)
    val pop = Spring(0.35, 0.45)
    val glide = Spring(0.45, 0.72)
}

/**
 * The route card's swap (the iPhone's `SwapMotion`, TT-165, D59), a pure pose from the time since the tap: the two names
 * trade rows on arcs, pushed aside and lifted on a raised pill, the arrows turn half round, the button presses, the dots
 * light down the rail and the pin pops as the names land. Times in seconds, lengths in dp.
 */
object SwapMotion {
    const val DURATION = 1.0
    const val REACH = 18f
    const val LIFT = 0.06f
    const val PEAK_TIME = 0.13
    const val REST_TIME = 0.39
    const val PRESS_SCALE = 0.88f
    const val PIN_PEAK = 1.2f
    const val PIN_START = 0.25
    const val PIN_LAND = 0.35
    const val DOT_START = 0.04
    const val DOT_GAP = 0.07
    const val DOT_LENGTH = 0.32
    const val DOT_COUNT = 3

    data class NamePose(val y: Float = 0f, val x: Float = 0f, val scale: Float = 1f, val pill: Float = 0f)

    data class Pose(
        val from: NamePose = NamePose(),
        val to: NamePose = NamePose(),
        val arrowDegrees: Float = 0f,
        val buttonScale: Float = 1f,
        val dotLights: List<Float> = List(DOT_COUNT) { 0f },
        val pinScale: Float = 1f,
    )

    val REST = Pose()

    /** `elapsed` seconds after the tap, with the names already traded: each starts in the other's row (`step` away). */
    fun pose(elapsed: Double, step: Float): Pose {
        if (elapsed >= DURATION) return REST
        val t = max(0.0, elapsed)
        val moved = (1 - TTMotion.cross.at(t)).toFloat()
        val arc = arcShape(t).toFloat()
        fun name(start: Float, direction: Float) = NamePose(
            y = start * moved,
            x = direction * REACH * arc,
            scale = 1 + LIFT * arc,
            pill = arc,
        )
        return Pose(
            from = name(step, 1f),
            to = name(-step, -1f),
            arrowDegrees = (-180 * (1 - TTMotion.turn.at(t))).toFloat(),
            buttonScale = 1 - (1 - PRESS_SCALE) * (1 - TTMotion.press.at(t)).toFloat(),
            dotLights = List(DOT_COUNT) { dotLight(t - DOT_START - DOT_GAP * it).toFloat() },
            pinScale = pinScale(t),
        )
    }

    private fun arcShape(t: Double): Double = when {
        t <= 0 || t >= REST_TIME -> 0.0
        t < PEAK_TIME -> smooth(t / PEAK_TIME)
        else -> 1 - smooth((t - PEAK_TIME) / (REST_TIME - PEAK_TIME))
    }

    private fun dotLight(t: Double): Double {
        val peak = 0.35 * DOT_LENGTH
        return when {
            t <= 0 || t >= DOT_LENGTH -> 0.0
            t < peak -> easeOut(t / peak)
            else -> 1 - easeOut((t - peak) / (DOT_LENGTH - peak))
        }
    }

    private fun pinScale(t: Double): Float = when {
        t <= PIN_START -> 1f
        t < PIN_LAND -> 1 + (PIN_PEAK - 1) * easeOut((t - PIN_START) / (PIN_LAND - PIN_START)).toFloat()
        else -> PIN_PEAK - (PIN_PEAK - 1) * TTMotion.pop.at(t - PIN_LAND).toFloat()
    }

    private fun smooth(value: Double): Double {
        val x = min(1.0, max(0.0, value))
        return x * x * (3 - 2 * x)
    }

    private fun easeOut(value: Double): Double {
        val x = min(1.0, max(0.0, value))
        return 1 - (1 - x) * (1 - x)
    }
}
