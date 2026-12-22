package ca.traintimes.app.tripdetails

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.alerts.NotificationsOffCard
import ca.traintimes.app.design.BellGlyph
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSpace
import ca.traintimes.shared.alerts.AlertDays
import ca.traintimes.shared.models.ServiceDay
import kotlinx.coroutines.launch

/** "Today", "Tomorrow", the weekday within the week ahead, else "Mon 5" (the iPhone's `AlertsViewModel.dayWord`). */
@Composable
fun dayWord(day: ServiceDay, today: ServiceDay): String = when (val ahead = today.daysTo(day)) {
    0 -> stringResource(R.string.alerts_when_today)
    1 -> stringResource(R.string.alerts_when_tomorrow)
    in 2..6 -> day.weekdayName
    else -> if (ahead < 0) day.weekdayName else stringResource(R.string.alerts_when_date, day.weekdayShort, day.day)
}

/**
 * Trip details' wide My trains button at the foot (the iPhone's `MyTrainButton`, TT-274, D142): "Add to My trains" on
 * the 56 dp accent capsule; once saved "In My trains" on a grey capsule with the seven day circles of a Repeat alert, or
 * its day, or "Off". The add form's feels are the bell's (its model plays them); the saved form taps and opens the sheet.
 */
@Composable
fun MyTrainButton(control: TripDetailsViewModel.MyTrainControl, today: ServiceDay, tripDay: ServiceDay, onAdd: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    when (control) {
        TripDetailsViewModel.MyTrainControl.Add -> TTButton(
            feel = null,
            onClick = onAdd,
            modifier = modifier.fillMaxWidth().height(56.dp).testTag("trip.myTrains").semantics { stateDescription = "add" },
        ) { pressed ->
            Row(
                Modifier.background(if (pressed) TTColor.accentPressed else TTColor.accent, CircleShape),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BellGlyph(TTColor.onAccent, filled = false, weight = 2f, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(TTSpace.s2))
                Text(stringResource(R.string.trip_my_trains_add), style = TTFont.headline.copy(letterSpacing = (-0.4).sp), color = TTColor.onAccent)
            }
        }
        is TripDetailsViewModel.MyTrainControl.Saved -> TTButton(
            feel = HapticMoment.PRESS,
            onClick = onOpen,
            modifier = modifier.fillMaxWidth().height(52.dp).testTag("trip.myTrains").semantics { stateDescription = if (control.isOff) "off" else "saved" },
        ) {
            Row(
                Modifier.background(TTColor.inkTertiary.copy(alpha = 0.12f), CircleShape).padding(horizontal = TTSpace.s5),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BellGlyph(if (control.isOff) TTColor.inkSecondary else TTColor.accent, filled = !control.isOff, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.trip_my_trains_in), style = TTFont.headline, color = TTColor.ink, maxLines = 1)
                Spacer(Modifier.weight(1f))
                when {
                    control.isOff -> Text(stringResource(R.string.alerts_days_off), style = TTFont.subhead, color = TTColor.inkSecondary)
                    control.days.isEmpty() -> Text(dayWord(tripDay, today), style = TTFont.subhead, color = TTColor.inkSecondary, maxLines = 1)
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (day in AlertDays.WEEK) {
                            val on = day in control.days
                            Box(
                                Modifier.size(19.dp).background(if (on) TTColor.accent else TTColor.inkTertiary.copy(alpha = 0.14f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(AlertDays.letter(day), style = TTFont.dayMark, color = if (on) TTColor.onAccent else TTColor.inkTertiary)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The My train sheet (the iPhone's `MyTrainSheetView`, TT-274, D142): "My train", the train's time and route, the seven
 * 42 dp day circles (a tap saves at once), what the rider gets (on Android so far the heads-up; the Lock Screen countdown
 * and the boarding buzz come with TT-310), or the notifications-off card while notifications are off; Done, or Turn on for
 * a train switched off; and Remove from My trains in cancel ink.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyTrainSheet(
    subtitle: String,
    control: TripDetailsViewModel.MyTrainControl.Saved,
    ownDay: Int,
    notificationsOff: Boolean,
    onDay: (Int) -> Unit,
    onTurnOn: () -> Unit,
    onRemove: () -> Unit,
    onTurnOnNotifications: () -> Unit,
    onClose: () -> Unit,
) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    fun hide(then: () -> Unit) {
        scope.launch { sheet.hide() }.invokeOnCompletion { then() }
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet),
        containerColor = TTColor.canvas,
    ) {
        MyTrainSheetContent(
            subtitle = subtitle,
            control = control,
            ownDay = ownDay,
            notificationsOff = notificationsOff,
            onDay = onDay,
            onDone = { hide(onClose) },
            onTurnOn = onTurnOn,
            onRemove = { hide(onRemove) },
            onTurnOnNotifications = onTurnOnNotifications,
            modifier = Modifier.navigationBarsPadding(),
        )
    }
}

/** The sheet's content, drawn alone in screenshot tests. */
@Composable
fun MyTrainSheetContent(
    subtitle: String,
    control: TripDetailsViewModel.MyTrainControl.Saved,
    ownDay: Int,
    notificationsOff: Boolean,
    onDay: (Int) -> Unit,
    onDone: () -> Unit,
    onTurnOn: () -> Unit,
    onRemove: () -> Unit,
    onTurnOnNotifications: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s2, bottom = TTSpace.s4).testTag("trip.myTrain.sheet")) {
        Text(stringResource(R.string.trip_my_train_title), style = TTFont.introSheetTitle, color = TTColor.ink)
        Text(subtitle, style = TTFont.caption.copy(fontFeatureSettings = "tnum"), color = TTColor.inkSecondary, modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            val lit = if (control.days.isEmpty()) listOf(ownDay) else control.days
            for (day in AlertDays.WEEK) DayCircle(day, isOn = day in lit, isOff = control.isOff, onTap = { onDay(day) })
        }
        if (notificationsOff) {
            NotificationsOffCard(count = 1, onTurnOn = onTurnOnNotifications, modifier = Modifier.padding(bottom = 26.dp))
        } else {
            Row(Modifier.padding(bottom = 26.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.size(width = 24.dp, height = 20.dp), contentAlignment = Alignment.Center) {
                    BellGlyph(TTColor.accent, filled = false, weight = 1.9f, modifier = Modifier.size(19.dp))
                }
                Text(stringResource(R.string.trip_my_train_heads_up), style = TTFont.subhead.copy(letterSpacing = (-0.2).sp), color = TTColor.ink)
            }
        }
        if (control.isOff) {
            // `turnMyTrainOn` plays Rail joint once kept.
            PrimaryButton(
                text = stringResource(R.string.trip_my_train_turn_on),
                feel = null,
                onClick = onTurnOn,
                modifier = Modifier.fillMaxWidth().testTag("trip.myTrain.turnOn"),
                minHeight = 56.dp,
            )
        } else {
            PrimaryButton(
                text = stringResource(R.string.button_done),
                feel = HapticMoment.PRESS,
                onClick = onDone,
                modifier = Modifier.fillMaxWidth().testTag("trip.myTrain.done"),
                minHeight = 56.dp,
            )
        }
        // `removeAlert` plays Drop.
        TTButton(
            feel = null,
            onClick = onRemove,
            modifier = Modifier.padding(top = 10.dp).fillMaxWidth().height(52.dp).testTag("trip.myTrain.remove"),
        ) {
            Box(Modifier.background(TTColor.inkTertiary.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.trip_my_train_remove), style = TTFont.headline, color = TTColor.cancelInk)
            }
        }
    }
}

/** A 42 dp day circle: accent with the letter in on-accent when lit, grey when not, all grey while the train is off. */
@Composable
private fun DayCircle(day: Int, isOn: Boolean, isOff: Boolean, onTap: () -> Unit) {
    val lit = isOn && !isOff
    val fill = animateColorAsState(if (lit) TTColor.accent else TTColor.inkTertiary.copy(alpha = 0.14f), tween(200), label = "day")
    val name = AlertDays.fullName(day)
    // `tapMyTrainDay` ticks.
    TTButton(
        feel = null,
        onClick = onTap,
        pressScale = 0.92f,
        modifier = Modifier.size(42.dp).testTag("trip.myTrain.day.$day").semantics {
            contentDescription = name
            selected = isOn
        },
    ) {
        Box(Modifier.background(fill.value, CircleShape), contentAlignment = Alignment.Center) {
            Text(AlertDays.letter(day), style = TTFont.headline.copy(fontSize = 15.sp), color = if (lit) TTColor.onAccent else if (isOn) TTColor.inkSecondary else TTColor.inkTertiary)
        }
    }
}

/**
 * The foot while "I'm on board" shows (the iPhone's `MyTrainBell` beside the on board button, D142): "I'm on board" on
 * the 56 dp accent capsule (its model plays Rail joint), and My trains as a 56 dp round bell, outlined to add, filled once
 * saved (`trip.myTrains`, the same value as the wide button).
 */
@Composable
fun OnBoardRow(
    myTrain: TripDetailsViewModel.MyTrainControl?,
    onBoard: () -> Unit,
    onAdd: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TTSpace.s3), verticalAlignment = Alignment.CenterVertically) {
        TTButton(feel = null, onClick = onBoard, modifier = Modifier.weight(1f).height(56.dp).testTag("trip.onboard")) { pressed ->
            Box(Modifier.background(if (pressed) TTColor.accentPressed else TTColor.accent, CircleShape), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.onboard_button), style = TTFont.headline.copy(letterSpacing = (-0.4).sp), color = TTColor.onAccent)
            }
        }
        if (myTrain != null) {
            val saved = myTrain is TripDetailsViewModel.MyTrainControl.Saved
            val label = stringResource(if (saved) R.string.trip_my_trains_in else R.string.trip_my_trains_add)
            TTButton(
                // Adding plays the bell's own feels; the saved bell taps and opens the sheet.
                feel = if (saved) HapticMoment.PRESS else null,
                onClick = if (saved) onOpen else onAdd,
                modifier = Modifier
                    .size(56.dp)
                    .testTag("trip.myTrains")
                    .semantics {
                        contentDescription = label
                        stateDescription = if (saved) "saved" else "add"
                    },
            ) {
                Box(Modifier.background(TTColor.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                    BellGlyph(if (saved) TTColor.accent else TTColor.ink, filled = saved, weight = 2f, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}
