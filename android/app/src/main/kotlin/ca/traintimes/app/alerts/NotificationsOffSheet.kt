package ca.traintimes.app.alerts

import android.content.Context
import android.content.Intent
import android.provider.Settings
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.BellGlyph
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TTButton
import kotlinx.coroutines.launch

/** Android's page for the app's notifications (D164 (h)): where a refused notification permission is turned back on. */
fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/**
 * The notifications-off sheet (the iPhone's `NotificationsOffSheet`, TT-294, D157; D164 (h)): a bell tapped while
 * notifications are off and Android no longer shows its dialog. Turn on in Settings opens the app's page in Android's
 * settings and the bell turns on when the rider comes back; Not now and a swipe down close it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsOffSheet(
    bells: AlertBellModel,
    source: NotificationsSheetSource,
    openSettings: (Context) -> Unit = ::openNotificationSettings,
) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    fun close(answer: NotificationsSheetAnswer) {
        scope.launch { sheet.hide() }.invokeOnCompletion { bells.closeNotificationsSheet(answer, source) }
    }
    ModalBottomSheet(
        onDismissRequest = { bells.closeNotificationsSheet(NotificationsSheetAnswer.DISMISSED, source) },
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet),
        containerColor = TTColor.surface,
    ) {
        NotificationsOffContent(
            onTurnOn = {
                openSettings(context)
                close(NotificationsSheetAnswer.SETTINGS)
            },
            onLater = { close(NotificationsSheetAnswer.NOT_NOW) },
        )
    }
}

/** The sheet's content (the iPhone's `PermissionAsk` shape), drawn alone in screenshot tests. */
@Composable
fun NotificationsOffContent(onTurnOn: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s5).navigationBarsPadding().testTag("notifications.sheet"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).background(TTColor.cancelFill, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            BellGlyph(TTColor.cancelInk, filled = true, slashed = true, weight = 2.1f, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(TTSpace.s2 + 14.dp))
        Text(
            stringResource(R.string.settings_notifications_status_off),
            style = TTFont.route.copy(letterSpacing = (-0.5).sp),
            color = TTColor.ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.notifications_sheet_line),
            style = TTFont.subhead,
            color = TTColor.inkSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(TTSpace.s6))
        PrimaryButton(
            text = stringResource(R.string.android_notifications_turn_on),
            feel = HapticMoment.PRESS,
            onClick = onTurnOn,
            modifier = Modifier.fillMaxWidth().testTag("notifications.turnOn"),
            minHeight = 52.dp,
        )
        TTButton(
            feel = HapticMoment.PRESS,
            onClick = onLater,
            modifier = Modifier.padding(top = TTSpace.s2, bottom = TTSpace.s3).height(TTSize.targetMin).testTag("notifications.later"),
        ) {
            Text(stringResource(R.string.loc_later), style = TTFont.body, color = TTColor.inkSecondary, modifier = Modifier.padding(horizontal = TTSpace.s4))
        }
    }
}

/**
 * "Notifications are off" on the My trains tab (the iPhone's `NotificationsOffCard`, TT-169, D58): "2 trains can't
 * notify you." with Turn on in Settings.
 */
@Composable
fun NotificationsOffCard(
    count: Int,
    onTurnOn: () -> Unit,
    modifier: Modifier = Modifier,
    /** Settings' copy has its own ids (TT-307). */
    cardTag: String = "alerts.notificationsOff",
    buttonTag: String = "alerts.turnOnInSettings",
) {
    Column(modifier.fillMaxWidth().background(TTColor.surface, RoundedCornerShape(TTRadius.lg)).testTag(cardTag)) {
        Row(Modifier.padding(TTSpace.s4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(TTSize.targetMin).background(TTColor.cancelFill, CircleShape), contentAlignment = Alignment.Center) {
                BellGlyph(TTColor.cancelInk, filled = true, slashed = true, weight = 2.1f, modifier = Modifier.size(18.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.settings_notifications_status_off), style = TTFont.headline, color = TTColor.ink)
                Text(
                    if (count == 1) stringResource(R.string.alerts_off_line) else stringResource(R.string.alerts_off_line_plural, count),
                    style = TTFont.footnote,
                    color = TTColor.inkSecondary,
                )
            }
        }
        PrimaryButton(
            text = stringResource(R.string.android_notifications_turn_on),
            feel = HapticMoment.PRESS,
            onClick = onTurnOn,
            modifier = Modifier.fillMaxWidth().padding(start = TTSpace.s4, end = TTSpace.s4, bottom = TTSpace.s4).testTag(buttonTag),
        )
    }
}
