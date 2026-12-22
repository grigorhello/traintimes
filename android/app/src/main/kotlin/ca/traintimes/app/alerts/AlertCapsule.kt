package ca.traintimes.app.alerts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.BellGlyph
import ca.traintimes.app.design.CheckGlyph
import ca.traintimes.app.design.ExclamationGlyph
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.alerts.AlertDays
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.ServiceDay

/** The capsule's action: Repeat, Undo, Try again, or Turn on (the app's notification settings, D164 (h)). */
fun AlertBellModel.runCapsuleAction(context: android.content.Context) {
    when (state.value.capsule?.kind) {
        AlertBellModel.Kind.On -> repeatTapped()
        AlertBellModel.Kind.Off, AlertBellModel.Kind.Removed -> undo()
        is AlertBellModel.Kind.Failed -> tryAgain()
        AlertBellModel.Kind.NotificationsOff -> {
            openNotificationSettings(context)
            turnOnInSettings()
        }
        null -> Unit
    }
}

/** The capsule's one line (the iPhone's `Capsule.words`). */
@Composable
fun capsuleWords(capsule: AlertBellModel.Capsule, formatter: TimeFormatter, today: ServiceDay): String {
    val time = capsule.trip?.let { formatter.time(it.scheduledDeparture) }.orEmpty()
    return when (val kind = capsule.kind) {
        AlertBellModel.Kind.On -> if (capsule.repeats.isNotEmpty()) {
            stringResource(R.string.capsule_on_repeating, time, AlertDays.summary(capsule.repeats).orEmpty())
        } else {
            val day = capsule.trip?.key?.serviceDay
            if (day == null || day == today) {
                stringResource(R.string.capsule_on, time)
            } else {
                stringResource(R.string.capsule_on, stringResource(R.string.capsule_day_time, day.weekdayShort, time))
            }
        }
        AlertBellModel.Kind.Off -> stringResource(if (capsule.repeats.isNotEmpty()) R.string.capsule_off_all_days else R.string.capsule_off, time)
        is AlertBellModel.Kind.Failed -> stringResource(
            when (kind.failure) {
                AlertBellModel.Failure.TURN_ON -> R.string.capsule_failed_on
                AlertBellModel.Failure.CHANGE_DAYS -> R.string.capsule_failed_days
                AlertBellModel.Failure.TURN_OFF -> R.string.capsule_failed_off
            },
        )
        AlertBellModel.Kind.NotificationsOff -> stringResource(R.string.capsule_notifications_off)
        AlertBellModel.Kind.Removed -> stringResource(R.string.capsule_removed)
    }
}

/** The day panel's line: "7:32 AM · Mon to Fri", or the train's own day alone. */
@Composable
fun capsulePanelWords(capsule: AlertBellModel.Capsule, formatter: TimeFormatter, today: ServiceDay): String {
    val trip = capsule.trip ?: return ""
    val day = trip.key.serviceDay
    val days = AlertDays.summary(capsule.panelDays.orEmpty()) ?: when (day) {
        today -> stringResource(R.string.alerts_today_only)
        today.adding(1) -> stringResource(R.string.alert_days_tomorrow_only)
        else -> stringResource(R.string.alert_days_date_only, day.weekdayShort, day.day)
    }
    return stringResource(R.string.capsule_panel, formatter.time(trip.scheduledDeparture), days)
}

/**
 * Where the bell's capsule comes and goes (the iPhone's `GlassCapsuleStage`, D71): one at a time at the bottom of its
 * space, rising 12 dp from 0.94 as it fades in over 150 ms and leaving 8 dp down over 160 ms; a new one takes the old
 * one's place with a cross-fade, and Repeat grows the same capsule into the day panel.
 */
@Composable
fun AlertCapsuleStage(
    capsule: AlertBellModel.Capsule?,
    formatter: TimeFormatter,
    today: ServiceDay,
    onAction: () -> Unit,
    onDone: () -> Unit,
    onDay: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val plays = LocalPlaysLaunchMotion.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rise = with(density) { 12.dp.roundToPx() }
    val fall = with(density) { 8.dp.roundToPx() }
    AnimatedContent(
        targetState = capsule,
        contentKey = { it?.id },
        transitionSpec = {
            if (!plays) {
                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            } else if (initialState == null) {
                (fadeIn(tween(150)) + slideInVertically(LaunchMotion.Spring(0.45, 0.68).spec()) { rise } + scaleIn(initialScale = 0.94f)) togetherWith fadeOut(tween(0))
            } else if (targetState == null) {
                fadeIn(tween(0)) togetherWith (fadeOut(tween(160)) + slideOutVertically(tween(160)) { fall })
            } else {
                fadeIn(tween(180, delayMillis = 60)) togetherWith fadeOut(tween(120))
            }
        },
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier,
        label = "capsule",
    ) { shown ->
        if (shown != null) AlertCapsuleView(shown, formatter, today, onAction, onDone, onDay)
    }
}

/**
 * The bell's capsule (the iPhone's `AlertCapsuleView`, D71; D164 (b): the solid raised surface, no glass): 52 dp tall
 * and as wide as its words, a 20 dp glyph, one line in 15 sp semibold and at most one action as a pill. With the panel
 * open it is as wide as the screen less 16 dp a side, 120 dp tall: the panel's line, the tick that closes it and seven
 * day tiles.
 */
@Composable
fun AlertCapsuleView(
    capsule: AlertBellModel.Capsule,
    formatter: TimeFormatter,
    today: ServiceDay,
    onAction: () -> Unit,
    onDone: () -> Unit,
    onDay: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(CAPSULE_RADIUS)
    val dark = LocalTTDark.current
    val plays = LocalPlaysLaunchMotion.current
    val shadow = Shadow(radius = 15.dp, color = if (dark) Color.Black.copy(alpha = 0.45f) else TTColor.ink.copy(alpha = 0.14f), offset = DpOffset(0.dp, 10.dp))
    val open = capsule.panelDays != null
    Box(
        modifier
            .then(if (open) Modifier.fillMaxWidth().padding(horizontal = TTSpace.s4) else Modifier)
            .dropShadow(shape, shadow)
            .background(TTColor.surface, shape)
            .background(TTColor.capsuleGlass, shape)
            .then(if (plays) Modifier.animateContentSize(LaunchMotion.Spring(0.42, 1.0).spec()) else Modifier)
            .testTag(if (open) "alert.panel" else "alert.capsule"),
    ) {
        if (open) {
            Panel(capsule, capsulePanelWords(capsule, formatter, today), onDone, onDay)
        } else {
            Row(
                Modifier.height(CAPSULE_HEIGHT).padding(start = 18.dp, end = if (capsule.actionText == null) 18.dp else TTSpace.s1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CapsuleGlyph(capsule.kind, Modifier.padding(end = TTSpace.s2))
                Text(
                    capsuleWords(capsule, formatter, today),
                    style = CAPSULE_FONT,
                    color = TTColor.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                capsule.actionText?.let { action ->
                    TTButton(
                        feel = capsule.actionFeel,
                        onClick = onAction,
                        modifier = Modifier.padding(start = TTSpace.s3).height(TTSize.targetMin).testTag("alert.capsule.action"),
                    ) {
                        Box(Modifier.background(TTColor.capsulePill, CircleShape).padding(horizontal = TTSpace.s4), contentAlignment = Alignment.Center) {
                            Text(stringResource(action), style = CAPSULE_FONT, color = TTColor.accent, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapsuleGlyph(kind: AlertBellModel.Kind, modifier: Modifier) {
    val size = Modifier.size(GLYPH)
    Box(modifier.then(size), contentAlignment = Alignment.Center) {
        when (kind) {
            AlertBellModel.Kind.On -> BellGlyph(TTColor.accent, filled = true, modifier = Modifier.size(GLYPH))
            AlertBellModel.Kind.Off, AlertBellModel.Kind.Removed -> BellGlyph(TTColor.inkSecondary, filled = false, weight = 2.1f, modifier = Modifier.size(GLYPH))
            AlertBellModel.Kind.NotificationsOff -> BellGlyph(TTColor.cancelInk, filled = true, slashed = true, weight = 2.1f, modifier = Modifier.size(GLYPH))
            is AlertBellModel.Kind.Failed -> ExclamationGlyph(TTColor.cancelInk, Modifier.size(GLYPH))
        }
    }
}

/** The day panel: the line where the glyph ends up, the tick at the top right, and the seven tiles Monday first. */
@Composable
private fun Panel(capsule: AlertBellModel.Capsule, words: String, onDone: () -> Unit, onDay: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().height(PANEL_HEIGHT)) {
        Row(Modifier.fillMaxWidth().height(PANEL_ROW - TTSpace.s1), verticalAlignment = Alignment.Top) {
            Row(Modifier.weight(1f).height(PANEL_ROW).padding(start = TTSpace.s4), verticalAlignment = Alignment.CenterVertically) {
                CapsuleGlyph(AlertBellModel.Kind.On, Modifier.padding(end = TTSpace.s2))
                Text(words, style = CAPSULE_FONT.copy(fontFeatureSettings = "tnum"), color = TTColor.ink, maxLines = 1, modifier = Modifier.testTag("alert.panel.days"))
            }
            val label = stringResource(R.string.button_done)
            TTButton(
                feel = HapticMoment.PRESS,
                onClick = onDone,
                modifier = Modifier
                    .padding(top = TTSpace.s3, end = TTSpace.s2)
                    .size(TTSize.targetMin)
                    .testTag("alert.panel.done")
                    .semantics { contentDescription = label },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(Modifier.size(36.dp).background(TTColor.accent, CircleShape), contentAlignment = Alignment.Center) {
                        CheckGlyph(TTColor.onAccent, Modifier.size(18.dp))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = TTSpace.s3), horizontalArrangement = Arrangement.spacedBy(TTSpace.s1)) {
            for (day in AlertDays.WEEK) {
                DayTile(day, isOn = day in capsule.panelDays.orEmpty(), onTap = { onDay(day) }, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** A day tile (the iPhone's `DayTile`): 44 dp, 12 dp corners, the short name; on is solid accent with white words. */
@Composable
fun DayTile(day: Int, isOn: Boolean, onTap: () -> Unit, modifier: Modifier = Modifier, offFill: Color = TTColor.capsuleTile) {
    val fill = animateColorAsState(if (isOn) TTColor.accent else offFill, tween(if (isOn) 120 else 150), label = "tile")
    val name = AlertDays.fullName(day)
    // The panel's model ticks each day, on or off.
    TTButton(
        feel = null,
        onClick = onTap,
        pressScale = 0.92f,
        modifier = modifier
            .height(TTSize.targetMin)
            .testTag("alert.day.$day")
            .semantics {
                contentDescription = name
                selected = isOn
            },
    ) {
        Box(Modifier.background(fill.value, RoundedCornerShape(TTRadius.md)), contentAlignment = Alignment.Center) {
            Text(
                AlertDays.shortName(day),
                fontSize = 13.sp,
                fontWeight = if (isOn) FontWeight.SemiBold else FontWeight.Normal,
                letterSpacing = (-0.1).sp,
                color = if (isOn) TTColor.onAccent else TTColor.inkSecondary,
            )
        }
    }
}

internal val CAPSULE_HEIGHT = 52.dp
internal val CAPSULE_RADIUS = 26.dp
private val PANEL_HEIGHT = 120.dp
private val PANEL_ROW = 68.dp
internal val GLYPH = 20.dp
internal val CAPSULE_FONT = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
