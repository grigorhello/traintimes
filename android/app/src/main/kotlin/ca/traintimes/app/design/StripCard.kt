package ca.traintimes.app.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The canvas's sheet card (the iPhone's `ttSheetCard`): the surface, a 1 dp shadow in light, a hairline edge in dark. */
@Composable
fun Modifier.ttSheetCard(radius: Dp = TTRadius.xl): Modifier {
    val shape = RoundedCornerShape(radius)
    val edged = if (LocalTTDark.current) {
        border(0.5.dp, Color.White.copy(alpha = 0.08f), shape)
    } else {
        dropShadow(shape, Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.06f), offset = DpOffset(0.dp, 1.dp)))
    }
    return edged.background(TTColor.surface, shape)
}

/**
 * A one-time strip in Schedule's strip slot (the iPhone's `DirectionStripCard`): a 20 dp glyph and the title in 20 sp
 * bold, the line under it, then the accent answer filling the row and the outlined one at its end, each 44 dp tall, on the
 * sheet card with 22 dp corners. [tag] names the card; its buttons are `<tag>.ok` and `<tag>.off`.
 */
@Composable
fun StripCard(
    title: String,
    line: String,
    ok: String,
    off: String,
    tag: String,
    feel: HapticMoment?,
    onOk: () -> Unit,
    onOff: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: @Composable (Modifier) -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .ttSheetCard(TTRadius.question)
            .padding(horizontal = TTSpace.s4, vertical = 14.dp)
            .testTag(tag),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { glyph(Modifier.size(20.dp)) }
            Text(
                title,
                style = TTFont.question.copy(letterSpacing = (-0.5).sp),
                color = TTColor.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
        }
        Text(
            line,
            style = TTFont.subhead.copy(letterSpacing = (-0.2).sp),
            color = TTColor.inkSecondary,
            modifier = Modifier.padding(top = 6.dp),
        )
        Row(Modifier.padding(top = TTSpace.s3), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TTButton(feel = feel, onClick = onOk, modifier = Modifier.weight(1f).height(TTSize.targetMin).testTag("$tag.ok")) { pressed ->
                Box(Modifier.background(if (pressed) TTColor.accentPressed else TTColor.accent, CircleShape), contentAlignment = Alignment.Center) {
                    Text(ok, style = TTFont.headline.copy(letterSpacing = (-0.4).sp), color = TTColor.onAccent, maxLines = 1)
                }
            }
            TTButton(feel = feel, onClick = onOff, modifier = Modifier.height(TTSize.targetMin).testTag("$tag.off")) {
                Box(Modifier.border(1.dp, TTColor.controlBorder, CircleShape), contentAlignment = Alignment.Center) {
                    Text(
                        off,
                        style = TTFont.headline.copy(letterSpacing = (-0.4).sp),
                        color = TTColor.ink,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = TTSpace.s5),
                    )
                }
            }
        }
    }
}
