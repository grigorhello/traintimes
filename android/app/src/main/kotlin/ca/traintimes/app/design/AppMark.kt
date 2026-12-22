package ca.traintimes.app.design

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import ca.traintimes.app.R

/**
 * The app mark (the iPhone's `AppMarkTile`): the symbol in on-accent on an accent square with the icon's corner, its
 * accent glow and a hairline drop under it. 96 dp on Bloom, 76 on the welcome.
 */
@Composable
fun AppMarkTile(size: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(size * 21.5f / 96)
    Image(
        painter = painterResource(R.drawable.train_times_symbol),
        contentDescription = null,
        colorFilter = ColorFilter.tint(TTColor.onAccent),
        modifier = modifier
            .size(size)
            .dropShadow(shape, Shadow(radius = 1.dp * 2, color = HairlineShadow, offset = DpOffset(0.dp, 1.dp)))
            .dropShadow(
                shape,
                Shadow(radius = size * 34f / 96, color = TTColor.accent.copy(alpha = 0.28f), offset = DpOffset(0.dp, size * 14f / 96)),
            )
            .background(TTColor.accent, shape),
    )
}

/** The iPhone's ink-900 at 10 %, the mark's hairline drop. */
private val HairlineShadow = Color(red = 17, green = 24, blue = 39, alpha = 26)

/** The symbol alone in a tint (the step 1 header's name button). */
@Composable
fun AppSymbol(size: Dp, tint: Color, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.train_times_symbol),
        contentDescription = null,
        colorFilter = ColorFilter.tint(tint),
        modifier = modifier.size(size),
    )
}
