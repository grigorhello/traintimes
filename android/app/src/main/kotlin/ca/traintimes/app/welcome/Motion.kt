package ca.traintimes.app.welcome

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.delay

/**
 * Whether the first launch moves (the iPhone's `\.playsLaunchMotion`): false in screenshot tests and the UI test, which
 * draw the welcome at rest, its tiles in their rows.
 */
val LocalPlaysLaunchMotion = staticCompositionLocalOf { true }

/**
 * 0 or 1 as `on` says, moving to it `delayMs` after it changes on `spec`, or at once where nothing moves. It starts where
 * `on` starts, so a screen drawn at rest never moves.
 */
@Composable
fun animateOn(on: Boolean, spec: AnimationSpec<Float>, delayMs: Long = 0, plays: Boolean = LocalPlaysLaunchMotion.current): Float {
    val value = remember { Animatable(if (on) 1f else 0f) }
    LaunchedEffect(on) {
        val target = if (on) 1f else 0f
        if (!plays) {
            value.snapTo(target)
            return@LaunchedEffect
        }
        if (delayMs > 0) delay(delayMs)
        value.animateTo(target, spec)
    }
    return value.value
}
