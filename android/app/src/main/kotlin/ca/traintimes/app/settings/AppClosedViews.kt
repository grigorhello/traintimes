package ca.traintimes.app.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.SegmentedSwitch
import ca.traintimes.app.design.SwitchOption
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.pinPath
import kotlinx.coroutines.launch

/**
 * "Also when the app is closed" (the iPhone's toggle over Ride starts by itself's button, TT-243; TT-318, D179): the words
 * and an Off and On switch, which plays its own Click.
 */
@Composable
fun AppClosedSwitch(on: Boolean, onSelect: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = TTSpace.s1).testTag("settings.autoRideClosed"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.settings_auto_ride_closed), style = TTFont.body, color = TTColor.ink, modifier = Modifier.weight(1f))
        SegmentedSwitch(
            selected = on,
            options = listOf(
                SwitchOption(false, stringResource(R.string.settings_state_off), "settings.autoRideClosed.off"),
                SwitchOption(true, stringResource(R.string.settings_state_on), "settings.autoRideClosed.on"),
            ),
            onSelect = onSelect,
            modifier = Modifier.width(132.dp),
        )
    }
}

/**
 * The app's explanation before Android is asked for location all the time (Google Play's prominent disclosure, D179): what
 * is used, when, and why, then Continue (Android's ask, or the app's location page in Android's Settings) and Not now.
 * A swipe down is Not now.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppClosedSheet(onContinue: () -> Unit, onLater: () -> Unit) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val haptics = LocalHaptics.current
    ModalBottomSheet(
        onDismissRequest = {
            haptics.play(HapticFeel.TAP)
            onLater()
        },
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet),
        containerColor = TTColor.surface,
    ) {
        AppClosedContent(
            onContinue = { scope.launch { sheet.hide() }.invokeOnCompletion { onContinue() } },
            onLater = { scope.launch { sheet.hide() }.invokeOnCompletion { onLater() } },
        )
    }
}

/** The explanation's content, drawn alone in screenshot tests. */
@Composable
fun AppClosedContent(onContinue: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s5).navigationBarsPadding()
            .testTag("settings.autoRideClosed.sheet"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).background(TTColor.accentSoft, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            val accent = TTColor.accent
            Canvas(Modifier.size(32.dp)) { drawPath(pinPath(Offset.Zero, size.minDimension / 24f), accent) }
        }
        Spacer(Modifier.height(TTSpace.s2 + 14.dp))
        Text(
            stringResource(R.string.android_app_closed_title),
            style = TTFont.route.copy(letterSpacing = (-0.5).sp),
            color = TTColor.ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.android_app_closed_body), style = TTFont.subhead, color = TTColor.inkSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(TTSpace.s3))
        Text(stringResource(R.string.android_app_closed_next), style = TTFont.subhead, color = TTColor.ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(TTSpace.s6))
        PrimaryButton(
            text = stringResource(R.string.android_app_closed_continue),
            feel = HapticMoment.PRESS,
            onClick = onContinue,
            modifier = Modifier.fillMaxWidth().testTag("settings.autoRideClosed.continue"),
            minHeight = 52.dp,
        )
        TTButton(
            feel = HapticMoment.PRESS,
            onClick = onLater,
            modifier = Modifier.padding(top = TTSpace.s2, bottom = TTSpace.s3).height(TTSize.targetMin).testTag("settings.autoRideClosed.later"),
        ) {
            Text(stringResource(R.string.loc_later), style = TTFont.body, color = TTColor.inkSecondary, modifier = Modifier.padding(horizontal = TTSpace.s4))
        }
    }
}
