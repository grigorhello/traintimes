package ca.traintimes.app.design

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One choice on a [SegmentedSwitch]: its value, its word and its test tag. */
data class SwitchOption<T>(val value: T, val label: String, val tag: String)

/**
 * The iPhone's `GlassSwitch` without the glass (TT-168, D57; D164 (b)): a recessed raised-surface track with one solid
 * thumb that glides to the chosen option; the chosen word in accent and semibold. Its feel is the iPhone's `SwitchClick`:
 * one Click 140 ms after the tap, as the thumb arrives, none when the tapped option was already chosen.
 */
@Composable
fun <T> SegmentedSwitch(selected: T, options: List<SwitchOption<T>>, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHaptics.current
    val dark = LocalTTDark.current
    val index = options.indexOfFirst { it.value == selected }.coerceAtLeast(0)
    BoxWithConstraints(
        modifier.fillMaxWidth().height(TRACK).background(TTColor.surfaceRaised, CircleShape).padding(INSET),
    ) {
        val segment = maxWidth / options.size.coerceAtLeast(1)
        val thumbX by animateDpAsState(segment * index, spring(dampingRatio = 0.86f, stiffness = 520f), label = "thumb")
        Box(
            Modifier
                .offset(x = thumbX)
                .width(segment)
                .fillMaxHeight()
                .shadow(if (dark) 0.dp else 3.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                .background(if (dark) TTColor.ink.copy(alpha = 0.18f) else TTColor.surface, CircleShape),
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEach { option ->
                val isSelected = option.value == selected
                TTButton(
                    // The Click comes as the thumb arrives, below.
                    feel = null,
                    onClick = {
                        if (option.value != selected) haptics.play(HapticFeel.CLICK, CLICK_DELAY_MS)
                        onSelect(option.value)
                    },
                    pressScale = 1f,
                    role = Role.Tab,
                    modifier = Modifier.weight(1f).fillMaxHeight().testTag(option.tag).semantics { this.selected = isSelected },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = option.label,
                            // Six options (Live data) share the row in a smaller size, so "Changing" is never cut.
                            fontSize = when {
                                options.size > 5 -> 12.sp
                                options.size > 4 -> 13.sp
                                else -> 15.sp
                            },
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) TTColor.accent else TTColor.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = if (options.size > 5) 1.dp else 3.dp),
                        )
                    }
                }
            }
        }
    }
}

/** The iPhone's `SwitchClick.delay`: the Click as the thumb arrives. */
const val CLICK_DELAY_MS = 140L

private val TRACK = 40.dp
private val INSET = 3.dp
