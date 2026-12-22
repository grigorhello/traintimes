package ca.traintimes.app.welcome

import android.content.SharedPreferences
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bloom's numbers (the iPhone's `LaunchMotion`, TT-206, D94; its pace TT-227, D102): the lines draw out of the mark, the
 * rings and tiles pop, the name rises; then it becomes the welcome, or with a saved route folds back into Schedule.
 */
object LaunchMotion {
    enum class Pace { FULL, QUICK }

    /** The first 8 played splashes play at the full pace, then quick (D102). */
    const val FULL_LAUNCHES = 8
    const val COUNT_KEY = "launch.bloomCount"

    fun paceAfter(played: Int): Pace = if (played < FULL_LAUNCHES) Pace.FULL else Pace.QUICK

    /** Seconds, as the iPhone writes them. */
    data class Timing(
        val markDelay: Double,
        val drawStart: Double,
        val stagger: Double,
        val drawDuration: Double,
        val ringsStart: Double,
        val ringsDuration: Double,
        val tileStart: Double,
        val nameDelay: Double,
        val bloomMs: Long,
        val foldDuration: Double,
        val markFadeDuration: Double,
        val markFadeDelay: Double,
        val foldTotalMs: Long,
    ) {
        companion object {
            val QUICK = Timing(0.08, 0.22, 0.05, 0.56, 0.56, 0.16, 0.6, 0.76, 1300, 0.3, 0.2, 0.24, 460)
            val FULL = Timing(0.1, 0.28, 0.07, 0.72, 0.72, 0.2, 0.78, 0.98, 2100, 0.36, 0.24, 0.28, 520)
        }
    }

    fun timing(pace: Pace): Timing = if (pace == Pace.FULL) Timing.FULL else Timing.QUICK

    /** The picture glides 64 dp down as it becomes the welcome; the mark eases from 96 to 76. */
    const val GLIDE = 64f

    // The glint: a white dash runs from a tip to the hub every 1.3 s, 2.4 s after the welcome settled.
    const val GLINT_DURATION = 0.91
    const val GLINT_EVERY = 1.3
    const val GLINT_FIRST = 2.4
    const val GLINT_LENGTH = 16f

    val drawCurve: Easing = CubicBezierEasing(0.3f, 0.6f, 0.2f, 1f)
    val foldCurve: Easing = CubicBezierEasing(0.7f, 0f, 0.84f, 0f)

    /** The iPhone's springs (response, damping) as a curve over time from 0 to 1. */
    data class Spring(val response: Double, val damping: Double) {
        /** Where a spring from 0 to 1 stands `t` seconds in. */
        fun at(t: Double): Double {
            if (t <= 0) return 0.0
            val w0 = 2 * PI / response
            if (damping >= 1) return 1 - exp(-w0 * t) * (1 + w0 * t)
            val wd = w0 * sqrt(1 - damping * damping)
            return 1 - exp(-damping * w0 * t) * (cos(wd * t) + damping * w0 / wd * sin(wd * t))
        }

        /** The same spring for Compose: stiffness (2π / response)². */
        fun <T> spec(): FiniteAnimationSpec<T> =
            spring(dampingRatio = damping.toFloat(), stiffness = ((2 * PI / response) * (2 * PI / response)).toFloat())
    }

    /** `TTMotion.glide`: the picture's glide, the words, the tiles' flights. */
    val glide = Spring(0.45, 0.72)
    /** `TTMotion.cascade`: the mark's and the tiles' pop. */
    val cascade = Spring(0.44, 0.62)
    /** `PickerMotion.rowFall`: a station row falling in. */
    val rowFall = Spring(0.44, 0.56)

    /** Ease-out over a duration in seconds, as SwiftUI's `.easeOut`. */
    fun <T> easeOut(seconds: Double, delaySeconds: Double = 0.0): FiniteAnimationSpec<T> =
        tween((seconds * 1000).toInt(), (delaySeconds * 1000).toInt(), LinearOutSlowInEasing)

    /** `LaunchMotion.letGo`: a step fading out and in. */
    fun <T> letGo(): FiniteAnimationSpec<T> = tween(180, easing = LinearOutSlowInEasing)

    /** `PickerMotion.close`: the station list folding away on a pick. */
    fun <T> close(): FiniteAnimationSpec<T> = tween(220, easing = CubicBezierEasing(0.4f, 0f, 0.7f, 0.3f))

    /** `LaunchMotion.fade`. */
    fun <T> fade(): FiniteAnimationSpec<T> = tween(200, easing = FastOutSlowInEasing)

    /** A station row's delay in the picker's stagger (`PickerMotion.delay`). */
    fun rowDelay(order: Int): Double = 0.030 + 0.024 * min(order, 8)

    /** An eased fraction of a span `[start, start + duration]` at `t`, 0 before it and 1 after it. */
    fun span(t: Double, start: Double, duration: Double, easing: Easing): Float {
        val raw = ((t - start) / duration).coerceIn(0.0, 1.0).toFloat()
        return easing.transform(raw)
    }

    fun clamp01(value: Double): Float = max(0.0, min(1.0, value)).toFloat()
}

/** How many splashes played on this phone, for the pace (D102); kept with the app's preferences. */
class LaunchPace(private val preferences: SharedPreferences?) {
    val pace: LaunchMotion.Pace =
        preferences?.let { LaunchMotion.paceAfter(it.getInt(LaunchMotion.COUNT_KEY, 0)) } ?: LaunchMotion.Pace.QUICK

    val timing: LaunchMotion.Timing get() = LaunchMotion.timing(pace)

    /** Counts a played splash, up to the 8 full ones. */
    fun recordPlayed() {
        val preferences = preferences ?: return
        val count = preferences.getInt(LaunchMotion.COUNT_KEY, 0)
        if (count < LaunchMotion.FULL_LAUNCHES) preferences.edit().putInt(LaunchMotion.COUNT_KEY, count + 1).apply()
    }
}

/**
 * Bloom at one moment, drawn from the clock (the iPhone animates the same values with SwiftUI animations): each line's
 * drawn share, its rings, its tile's pop, the mark's scale and the name. Lines are in `GoLineColor.lines`' order, and
 * each starts by its distance from Barrie in the middle (`NetworkGeometry.order`).
 */
data class BloomPose(
    val draw: List<Float>,
    val rings: List<Float>,
    /** A tile's pop, 0 to 1 with the spring's overshoot: scale 0.6 to 1, opacity clamped. */
    val tiles: List<Float>,
    /** The mark's pop: scale 0.9 to 1. */
    val mark: Float,
    /** The name's rise and fade, 0 to 1. */
    val name: Float,
) {
    companion object {
        private val LINES = 0 until 7

        /** At rest, fully drawn: the welcome in snapshots and after Bloom. */
        val REST = BloomPose(List(7) { 1f }, List(7) { 1f }, List(7) { 1f }, 1f, 1f)

        /** `t` seconds into Bloom. */
        fun at(t: Double, timing: LaunchMotion.Timing): BloomPose = BloomPose(
            draw = LINES.map {
                LaunchMotion.span(t, timing.drawStart + timing.stagger * NetworkGeometry.order(it), timing.drawDuration, LaunchMotion.drawCurve)
            },
            rings = LINES.map {
                LaunchMotion.span(t, timing.ringsStart + timing.stagger * NetworkGeometry.order(it), timing.ringsDuration, LinearOutSlowInEasing)
            },
            tiles = LINES.map {
                LaunchMotion.cascade.at(t - timing.tileStart - timing.stagger * NetworkGeometry.order(it)).toFloat()
            },
            mark = LaunchMotion.cascade.at(t - timing.markDelay).toFloat(),
            name = LaunchMotion.glide.at(t - timing.nameDelay).toFloat(),
        )

        /** `t` seconds into the fold back into Schedule (a cold start with a saved route): all of it at once. */
        fun folding(t: Double, timing: LaunchMotion.Timing): BloomPose {
            val left = 1 - LaunchMotion.span(t, 0.0, timing.foldDuration, LaunchMotion.foldCurve)
            return BloomPose(List(7) { left }, List(7) { left }, List(7) { left }, 1f, left)
        }
    }
}
