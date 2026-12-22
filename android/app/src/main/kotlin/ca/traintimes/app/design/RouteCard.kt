package ca.traintimes.app.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * The route card (the iPhone's `RouteCard`, D48), as the first launch's step 2 draws it: the ring, the dots and the pin
 * beside From and To, each a name in headline or its placeholder in body ink-tertiary, and the X at the right on the
 * solid raised surface (no glass, D164). With the X the card squares its bottom corners for the list hanging under it.
 * The swap, the motion and the picker come with Schedule's header (TT-303).
 */
@Composable
fun RouteCard(
    from: String?,
    to: String?,
    fromPlaceholder: String,
    toPlaceholder: String,
    modifier: Modifier = Modifier,
    closeLabel: String? = null,
    onClose: (() -> Unit)? = null,
) {
    val joinsBelow = onClose != null
    val shape = if (joinsBelow) {
        RoundedCornerShape(topStart = TTRadius.lg, topEnd = TTRadius.lg)
    } else {
        RoundedCornerShape(TTRadius.lg)
    }
    val shadow = if (LocalTTDark.current || joinsBelow) Modifier else Modifier.dropShadow(
        shape,
        Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.06f), offset = DpOffset(0.dp, 1.dp)),
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(shadow)
            .background(TTColor.surface, shape)
            .padding(start = TTSpace.s4, end = TTSpace.s2),
        horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RouteMarkers(Modifier.padding(top = (RouteCardSize.row - 12.dp) / 2).width(20.dp).height(RouteCardSize.row * 2))
        Column(Modifier.weight(1f)) {
            RouteName(from, fromPlaceholder, "welcome.from")
            Hairline()
            RouteName(to, toPlaceholder, "welcome.to")
        }
        if (onClose != null) {
            TTButton(
                feel = HapticMoment.PRESS,
                onClick = onClose,
                modifier = Modifier
                    .size(TTSize.targetMin)
                    .testTag("welcome.close")
                    .semantics { closeLabel?.let { contentDescription = it } },
            ) {
                Box(Modifier.background(TTColor.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                    CloseGlyph(TTColor.ink, Modifier.size(TTSize.iconButtonGlyph))
                }
            }
        }
    }
}

object RouteCardSize {
    val row = 48.dp
}

@Composable
private fun RouteName(name: String?, placeholder: String, tag: String) {
    Box(Modifier.fillMaxWidth().height(RouteCardSize.row).testTag(tag), contentAlignment = Alignment.CenterStart) {
        if (name != null) {
            Text(name, style = TTFont.headline, color = TTColor.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text(placeholder, style = TTFont.body, color = TTColor.inkTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The ring, three dots and the pin (the iPhone's `RouteMarkers`, regular size), 6 dp apart. */
@Composable
fun RouteMarkers(modifier: Modifier = Modifier) {
    val ring = TTColor.inkSecondary
    val dot = TTColor.inkTertiary
    val pin = TTColor.accent
    Canvas(modifier) {
        val x = size.width / 2
        val gap = 6.dp.toPx()
        var y = 6.dp.toPx()
        drawCircle(ring, radius = (12.dp.toPx() - 2.5.dp.toPx()) / 2, center = Offset(x, y), style = Stroke(2.5.dp.toPx()))
        y += 6.dp.toPx() + gap
        repeat(3) {
            drawCircle(dot, radius = 1.5.dp.toPx(), center = Offset(x, y + 1.5.dp.toPx()))
            y += 3.dp.toPx() + gap
        }
        val unit = 20.dp.toPx() / 24
        val left = x - 10.dp.toPx()
        fun p(px: Float, py: Float) = Offset(left + px * unit, y + py * unit)
        val path = Path().apply {
            fillType = PathFillType.EvenOdd
            moveTo(p(12f, 22.5f).x, p(12f, 22.5f).y)
            cubicTo(p(12f, 22.5f).x, p(12f, 22.5f).y, p(19.5f, 15.9f).x, p(19.5f, 15.9f).y, p(19.5f, 9.8f).x, p(19.5f, 9.8f).y)
            val top = p(4.5f, 2.3f)
            arcTo(androidx.compose.ui.geometry.Rect(top, androidx.compose.ui.geometry.Size(15f * unit, 15f * unit)), 0f, -180f, false)
            cubicTo(p(4.5f, 15.9f).x, p(4.5f, 15.9f).y, p(12f, 22.5f).x, p(12f, 22.5f).y, p(12f, 22.5f).x, p(12f, 22.5f).y)
            close()
            addOval(androidx.compose.ui.geometry.Rect(p(9.2f, 7f), androidx.compose.ui.geometry.Size(5.6f * unit, 5.6f * unit)))
        }
        drawPath(path, pin)
    }
}

/** The X (the iPhone's `xmark`, semibold): two strokes corner to corner, the app's own glyph (D164). */
@Composable
fun CloseGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val inset = size.minDimension * 0.18f
        val stroke = Stroke(size.minDimension * 0.13f, cap = StrokeCap.Round)
        val path = Path().apply {
            moveTo(inset, inset)
            lineTo(size.width - inset, size.height - inset)
            moveTo(size.width - inset, inset)
            lineTo(inset, size.height - inset)
        }
        drawPath(path, tint, style = stroke)
    }
}
