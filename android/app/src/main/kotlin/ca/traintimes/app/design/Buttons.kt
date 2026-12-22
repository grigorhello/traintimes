package ca.traintimes.app.design

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp

/** The press of every button (the iPhone's `pressScale`): 0.97, eased over 200 ms. */
const val PRESS_SCALE = 0.97f

/**
 * Every button and tappable control in the app (D147 on Android, D164): the feel at the tap, then the action, and the
 * press as a scale, never a ripple. `feel` is [HapticMoment.PRESS] for a plain button, [HapticMoment.CHOICE] for an
 * option picked, and null only where the action plays its own feel, so one tap never plays two.
 * `scripts/check-android-button-haptics.sh` fails CI on a tap made any other way in the app's sources.
 */
@Composable
fun TTButton(
    feel: HapticMoment?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    pressScale: Float = PRESS_SCALE,
    role: Role = Role.Button,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.(pressed: Boolean) -> Unit,
) {
    val haptics = LocalHaptics.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressScale else 1f,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "press",
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = role) {
                feel?.let(haptics::play)
                onClick()
            },
        contentAlignment = contentAlignment,
        propagateMinConstraints = true,
    ) {
        content(pressed)
    }
}

/**
 * The primary button (the iPhone's `.ttPrimary`, and `.ttGlassPrimary` without the glass, D164): headline in on-accent
 * on an accent capsule, 48 tall at least, the pressed accent while held.
 */
@Composable
fun PrimaryButton(
    text: String,
    feel: HapticMoment?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    minHeight: Dp = TTSize.targetMin + TTSpace.s1,
    enabled: Boolean = true,
) {
    TTButton(feel = feel, onClick = onClick, modifier = modifier, enabled = enabled) { pressed ->
        Box(
            modifier = Modifier
                .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
                .background(if (pressed) TTColor.accentPressed else TTColor.accent, CircleShape)
                .defaultMinSize(minHeight = minHeight)
                .padding(horizontal = TTSpace.s5),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = text, style = TTFont.headline, color = TTColor.onAccent, textAlign = TextAlign.Center)
        }
    }
}

/** A text button (the iPhone's `.ttText`): body in accent, 44 tall. */
@Composable
fun TextButton(text: String, feel: HapticMoment?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TTButton(feel = feel, onClick = onClick, modifier = modifier.defaultMinSize(minHeight = TTSize.targetMin)) {
        Text(text = text, style = TTFont.body, color = TTColor.accent, modifier = Modifier.padding(horizontal = TTSpace.s2))
    }
}
