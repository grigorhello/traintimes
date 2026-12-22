package ca.traintimes.app.design

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.staticCompositionLocalOf
import java.lang.ref.WeakReference

/**
 * The approved feels by name (the iPhone's `HapticFeel`, D95), played on Android from TT-301's map (D164, board 7). The
 * numbers are starting points to tune on a Pixel.
 */
enum class HapticFeel {
    TICK, TAP, WAIT, CLICK, DROP, RAIL_JOINT, DONE, WARNING, FAIL, ARRIVING, BLOOM, ALARM;

    /** The arriving nudge and the wrong train alarm are no button's answer: they play with Android's Touch feedback off. */
    val playsWithTouchFeedbackOff: Boolean get() = this == ARRIVING || this == ALARM
}

/** Each moment's feel and time, word for word the iPhone's `HapticMoment` (D95, D100, D147). */
enum class HapticMoment(val feel: HapticFeel, val delayMs: Long = 0) {
    TAB(HapticFeel.TICK),
    DAY(HapticFeel.TICK),
    SWAP(HapticFeel.TAP, 310),
    REMOVE(HapticFeel.DROP),
    UNDO(HapticFeel.TAP),
    CONFIRMED(HapticFeel.DONE),
    LATE(HapticFeel.WARNING),
    FIRST_TRAINS(HapticFeel.RAIL_JOINT, 260),
    ON_BOARD(HapticFeel.RAIL_JOINT),
    BOARDING(HapticFeel.RAIL_JOINT),
    /** Bloom's quick pace; the welcome plays it at `LaunchMotion.timing.tileStart` (D102). */
    TILES(HapticFeel.BLOOM, 600),
    WRONG_TRAIN(HapticFeel.ALARM),
    FILM_SWIPE(HapticFeel.TICK),
    INTRO_OPEN(HapticFeel.TAP),
    INTRO_STEP(HapticFeel.TICK),
    FEATURE_ON(HapticFeel.RAIL_JOINT),
    FEATURE_OFF(HapticFeel.TAP),
    FEATURE_REFUSED(HapticFeel.WARNING),
    INTRO_DONE(HapticFeel.TAP),
    INTRO_GOT_IT(HapticFeel.TAP),
    MAPS_CHOSEN(HapticFeel.TICK),
    /** A plain button's tap (D147). */
    PRESS(HapticFeel.TAP),
    /** An option picked (D147). */
    CHOICE(HapticFeel.TICK),
}

/** What plays a feel: [AndroidHaptics] in the app, a fake in tests (the iPhone's `HapticPlaying`). */
interface HapticPlaying {
    fun play(feel: HapticFeel, afterMs: Long = 0)
}

/** Plays a moment's feel at its time. */
fun HapticPlaying.play(moment: HapticMoment) = play(moment.feel, moment.delayMs)

/** Plays nothing: previews, screenshot tests. */
object NoHaptics : HapticPlaying {
    override fun play(feel: HapticFeel, afterMs: Long) = Unit
}

/** The app's player, which every button reads (`TTButton`). */
val LocalHaptics = staticCompositionLocalOf<HapticPlaying> { NoHaptics }

/**
 * One feel as the phone plays it (D164, board 7): Pixel's primitives where the phone has them all, else the fallback.
 * `delayMs` is the pause before each primitive, after the one before it ends.
 */
data class HapticScript(val steps: List<Step>, val fallback: Fallback) {
    data class Step(val primitive: Int, val scale: Float, val delayMs: Int = 0)

    sealed interface Fallback {
        data class Predefined(val effect: Int) : Fallback
        /** A `HapticFeedbackConstants` on the window (Confirm, Reject); a predefined effect before Android 11. */
        data class Feedback(val constant: Int, val before30: Int) : Fallback
        /** On and off times in milliseconds, starting off. */
        data class Buzz(val timings: List<Long>) : Fallback
        data object None : Fallback
    }

    val primitives: IntArray get() = steps.map { it.primitive }.distinct().toIntArray()

    companion object {
        // The primitives and constants are read only on the phones that have them: `AndroidHaptics` checks.
        @SuppressLint("InlinedApi")
        fun of(feel: HapticFeel): HapticScript = when (feel) {
            HapticFeel.TICK -> one(Composition.PRIMITIVE_TICK, 0.5f, VibrationEffect.EFFECT_TICK)
            HapticFeel.TAP -> one(Composition.PRIMITIVE_LOW_TICK, 0.8f, VibrationEffect.EFFECT_TICK)
            HapticFeel.WAIT -> HapticScript(listOf(Step(Composition.PRIMITIVE_LOW_TICK, 0.4f)), Fallback.None)
            HapticFeel.CLICK -> one(Composition.PRIMITIVE_CLICK, 0.5f, VibrationEffect.EFFECT_CLICK)
            HapticFeel.DROP -> one(Composition.PRIMITIVE_CLICK, 0.7f, VibrationEffect.EFFECT_CLICK)
            HapticFeel.RAIL_JOINT -> HapticScript(
                listOf(Step(Composition.PRIMITIVE_TICK, 0.55f), Step(Composition.PRIMITIVE_THUD, 1f, 100)),
                Fallback.Predefined(VibrationEffect.EFFECT_DOUBLE_CLICK),
            )
            HapticFeel.DONE -> HapticScript(
                listOf(Step(Composition.PRIMITIVE_CLICK, 0.5f), Step(Composition.PRIMITIVE_CLICK, 0.9f, 120)),
                Fallback.Feedback(HapticFeedbackConstants.CONFIRM, VibrationEffect.EFFECT_CLICK),
            )
            HapticFeel.WARNING -> HapticScript(
                listOf(Step(Composition.PRIMITIVE_CLICK, 0.9f), Step(Composition.PRIMITIVE_CLICK, 0.5f, 150)),
                Fallback.Predefined(VibrationEffect.EFFECT_DOUBLE_CLICK),
            )
            HapticFeel.FAIL -> HapticScript(
                listOf(
                    Step(Composition.PRIMITIVE_CLICK, 1f),
                    Step(Composition.PRIMITIVE_CLICK, 0.7f, 80),
                    Step(Composition.PRIMITIVE_CLICK, 1f, 80),
                ),
                Fallback.Feedback(HapticFeedbackConstants.REJECT, VibrationEffect.EFFECT_DOUBLE_CLICK),
            )
            HapticFeel.ARRIVING -> HapticScript(
                listOf(Step(Composition.PRIMITIVE_SLOW_RISE, 0.8f), Step(Composition.PRIMITIVE_THUD, 1f)),
                Fallback.Buzz(listOf(0, 400)),
            )
            HapticFeel.BLOOM -> one(Composition.PRIMITIVE_TICK, 0.7f, VibrationEffect.EFFECT_TICK)
            HapticFeel.ALARM -> HapticScript(
                List(5) { Step(Composition.PRIMITIVE_CLICK, 1f, if (it == 0) 0 else 180) },
                Fallback.Buzz(listOf(0L) + List(5) { listOf(40L, 140L) }.flatten().dropLast(1)),
            )
        }

        private fun one(primitive: Int, scale: Float, effect: Int) =
            HapticScript(listOf(Step(primitive, scale)), Fallback.Predefined(effect))
    }
}

/**
 * The feels on the phone (TT-302, D164): two tiers, Pixel's primitives where the phone has them all and the fallback
 * column elsewhere; the app asks the phone and has no setting. A button's feel follows Android's Touch feedback; only
 * [HapticFeel.playsWithTouchFeedbackOff] plays with it off. Nothing plays while the app is not on screen (D95).
 */
class AndroidHaptics(context: Context) : HapticPlaying {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        app.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        app.getSystemService(Vibrator::class.java)
    }
    private var window = WeakReference<View>(null)

    /** Set by the activity as it comes on screen and goes. */
    var onScreen: Boolean = false
        private set

    fun shown(view: View) {
        window = WeakReference(view)
        onScreen = true
    }

    fun hidden() {
        onScreen = false
        window.clear()
        handler.removeCallbacksAndMessages(null)
    }

    override fun play(feel: HapticFeel, afterMs: Long) {
        if (afterMs > 0) handler.postDelayed({ playNow(feel) }, afterMs) else playNow(feel)
    }

    @SuppressLint("MissingPermission")  // VIBRATE is in the manifest.
    private fun playNow(feel: HapticFeel) {
        if (!onScreen) return
        if (!feel.playsWithTouchFeedbackOff && !touchFeedbackOn()) return
        val vibrator = vibrator?.takeIf { it.hasVibrator() } ?: return
        val script = HapticScript.of(feel)
        if (Build.VERSION.SDK_INT >= 31 && vibrator.areAllPrimitivesSupported(*script.primitives)) {
            val composition = VibrationEffect.startComposition()
            script.steps.forEach { composition.addPrimitive(it.primitive, it.scale, it.delayMs) }
            vibrate(vibrator, composition.compose(), feel)
            return
        }
        when (val fallback = script.fallback) {
            is HapticScript.Fallback.Predefined -> vibrate(vibrator, VibrationEffect.createPredefined(fallback.effect), feel)
            is HapticScript.Fallback.Feedback -> {
                val view = window.get()
                if (Build.VERSION.SDK_INT >= 30 && view != null) {
                    view.performHapticFeedback(fallback.constant)
                } else {
                    vibrate(vibrator, VibrationEffect.createPredefined(fallback.before30), feel)
                }
            }
            is HapticScript.Fallback.Buzz ->
                vibrate(vibrator, VibrationEffect.createWaveform(fallback.timings.toLongArray(), -1), feel)
            HapticScript.Fallback.None -> Unit
        }
    }

    @SuppressLint("MissingPermission")
    private fun vibrate(vibrator: Vibrator, effect: VibrationEffect, feel: HapticFeel) {
        if (Build.VERSION.SDK_INT >= 33) {
            val usage = when (feel) {
                HapticFeel.ALARM -> VibrationAttributes.USAGE_ALARM
                HapticFeel.ARRIVING -> VibrationAttributes.USAGE_NOTIFICATION
                else -> VibrationAttributes.USAGE_TOUCH
            }
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(usage))
        } else {
            vibrator.vibrate(effect)
        }
    }

    /** Android's Settings › Sound & vibration › Touch feedback, read as the phone's own buttons read it. */
    private fun touchFeedbackOn(): Boolean {
        @Suppress("DEPRECATION")
        val key = Settings.System.HAPTIC_FEEDBACK_ENABLED
        return Settings.System.getInt(app.contentResolver, key, 1) != 0
    }
}
