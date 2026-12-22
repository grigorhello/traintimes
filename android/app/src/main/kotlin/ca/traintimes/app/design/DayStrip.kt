package ca.traintimes.app.design

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import ca.traintimes.app.R
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.models.ServiceDay
import kotlinx.coroutines.launch

/**
 * The day strip (the iPhone's, D49, D53): 60 × 48 dp tiles 8 dp apart, the past days, Today and the days after it,
 * opening with Today first so the past week is a swipe to the right. The selected day's accent tile is drawn once under
 * the tiles and glides to a new day on `TTMotion.glide` (TT-164, D61); the tapped tile presses to 0.90 and springs back.
 * Today not selected reads "Today" in accent. A tile's tag is `schedule.day.N`, N counted from Today (-1 yesterday).
 * `leading` is the weather tile's place (TT-312).
 */
@Composable
fun DayStrip(
    days: List<ServiceDay>,
    today: ServiceDay,
    selected: ServiceDay,
    onTap: (ServiceDay) -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    val plays = LocalPlaysLaunchMotion.current
    val density = LocalDensity.current
    val pitch = DayCellSize.width + TTSpace.s2
    val pitchPx = with(density) { pitch.toPx() }
    val todayIndex = days.indexOf(today).coerceAtLeast(0)
    val scroll = rememberScrollState(initial = (todayIndex * pitchPx).toInt())
    val selectedIndex = days.indexOf(selected).coerceAtLeast(0)
    val glide = remember { Animatable(selectedIndex.toFloat()) }
    LaunchedEffect(selectedIndex) {
        if (plays) glide.animateTo(selectedIndex.toFloat(), TTMotion.glide.spec()) else glide.snapTo(selectedIndex.toFloat())
    }
    val accent = TTColor.accent
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        Row(
            Modifier
                .horizontalScroll(scroll)
                .padding(horizontal = TTSpace.s5, vertical = SHADOW_ROOM)
                .drawBehind {
                    val radius = TTRadius.md.toPx()
                    drawRoundRect(
                        accent,
                        topLeft = Offset(glide.value * pitchPx, 0f),
                        size = androidx.compose.ui.geometry.Size(DayCellSize.width.toPx(), DayCellSize.height.toPx()),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                },
            horizontalArrangement = Arrangement.spacedBy(TTSpace.s2),
        ) {
            days.forEach { day ->
                val offset = today.daysTo(day)
                DayCell(
                    weekday = if (day == today) stringResource(R.string.button_today) else day.weekdayShort,
                    day = day.day.toString(),
                    isSelected = day == selected,
                    isToday = day == today,
                    onTap = { onTap(day) },
                    modifier = Modifier.testTag("schedule.day.$offset"),
                )
            }
        }
    }
}

object DayCellSize {
    val width = 60.dp
    val height = 48.dp
}

private val SHADOW_ROOM = 4.dp

/** One day (the iPhone's `DayCell`): its weekday in footnote over its date in headline, on the surface. */
@Composable
private fun DayCell(weekday: String, day: String, isSelected: Boolean, isToday: Boolean, onTap: () -> Unit, modifier: Modifier) {
    val plays = LocalPlaysLaunchMotion.current
    val press = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val showsToday = isToday && !isSelected
    val shape = RoundedCornerShape(TTRadius.md)
    val shadow = if (LocalTTDark.current || isSelected) Modifier else Modifier.dropShadow(
        shape,
        Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.06f), offset = DpOffset(0.dp, 1.dp)),
    )
    // A day ticks in Schedule's model (`dayTapped`).
    TTButton(
        feel = null,
        onClick = {
            if (plays) {
                scope.launch {
                    press.snapTo(DAY_PRESS)
                    press.animateTo(1f, TTMotion.press.spec())
                }
            }
            onTap()
        },
        modifier = modifier
            .size(DayCellSize.width, DayCellSize.height)
            .graphicsLayer {
                scaleX = press.value
                scaleY = press.value
            },
    ) {
        val fill = if (isSelected) Color.Transparent else TTColor.surface
        val ink = when {
            isSelected -> TTColor.onAccent
            showsToday -> TTColor.accent
            else -> TTColor.ink
        }
        Column(
            Modifier.then(shadow).background(fill, shape).padding(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = weekday,
                style = if (showsToday) TTFont.footnote.copy(fontWeight = FontWeight.SemiBold) else TTFont.footnote,
                color = if (isSelected) TTColor.onAccent else if (showsToday) TTColor.accent else TTColor.inkSecondary,
                maxLines = 1,
            )
            Text(text = day, style = TTFont.headline.monospacedDigit(), color = ink)
        }
    }
}

/** `DayPressMotion.pressed`: a tapped tile presses to 0.90 and springs back on `TTMotion.press`. */
private const val DAY_PRESS = 0.90f
