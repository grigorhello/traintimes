package ca.traintimes.app.ride

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.CheckGlyph
import ca.traintimes.app.design.CloseGlyph
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LineTile
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.StripCard
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.monospacedDigit
import ca.traintimes.app.design.pinPath
import ca.traintimes.app.design.ttSheetCard
import ca.traintimes.shared.onboard.RefundSheet
import ca.traintimes.shared.onboard.RefundStrip
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The first ride's sheet (the iPhone's `RideIntroSheet`, a `PermissionAsk`, D60): why the app needs location, before
 * Android's own dialog. Allow location starts the ride, which asks; Not now and a swipe down close it, and no ride starts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RideIntroSheet(onAllow: () -> Unit, onLater: () -> Unit) {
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
        RideIntroContent(
            onAllow = { scope.launch { sheet.hide() }.invokeOnCompletion { onAllow() } },
            onLater = { scope.launch { sheet.hide() }.invokeOnCompletion { onLater() } },
        )
    }
}

/** The intro's content, drawn alone in screenshot tests. */
@Composable
fun RideIntroContent(onAllow: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s5).navigationBarsPadding().testTag("onboard.intro"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).background(TTColor.accentSoft, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            val accent = TTColor.accent
            Canvas(Modifier.size(32.dp)) { drawPath(pinPath(Offset.Zero, size.minDimension / 24f), accent) }
        }
        Spacer(Modifier.height(TTSpace.s2 + 14.dp))
        Text(
            stringResource(R.string.loc_title),
            style = TTFont.route.copy(letterSpacing = (-0.5).sp),
            color = TTColor.ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.loc_subtitle), style = TTFont.subhead, color = TTColor.inkSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(TTSpace.s6))
        PrimaryButton(
            text = stringResource(R.string.loc_allow),
            feel = HapticMoment.PRESS,
            onClick = onAllow,
            modifier = Modifier.fillMaxWidth().testTag("onboard.intro.continue"),
            minHeight = 52.dp,
        )
        TTButton(
            feel = HapticMoment.PRESS,
            onClick = onLater,
            modifier = Modifier.padding(top = TTSpace.s2, bottom = TTSpace.s3).height(TTSize.targetMin).testTag("onboard.intro.later"),
        ) {
            Text(stringResource(R.string.loc_later), style = TTFont.body, color = TTColor.inkSecondary, modifier = Modifier.padding(horizontal = TTSpace.s4))
        }
    }
}

/**
 * The money back strip (the iPhone's `DirectionStripCard.refund`, TT-289, D155, Live view board 63): "Arrived 18 min
 * late", "GO may refund your 5:13 PM trip yesterday.", See how and Not now, with the coin.
 */
@Composable
fun RefundStripCard(strip: RefundStrip, onSeeHow: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    StripCard(
        title = strip.title,
        line = strip.line,
        ok = stringResource(R.string.refund_strip_see_how),
        off = stringResource(R.string.refund_strip_not_now),
        tag = "refund.strip",
        feel = HapticMoment.PRESS,
        onOk = onSeeHow,
        onOff = onNotNow,
        modifier = modifier,
    ) { glyph ->
        Box(glyph.background(TTColor.accent, CircleShape), contentAlignment = Alignment.Center) {
            Text("$", style = TTFont.refundCoin, color = TTColor.onAccent)
        }
    }
}

/**
 * See how's sheet (the iPhone's `RefundSheetView`, TT-289, D155, board 64): the title with the close button, the lead, the
 * trip card (the line, the day, the route, how late, then Left at, Due at and Arrived), "Claim on GO’s site" (our page,
 * which forwards to GO's), "Copy trip details" ("Copied" with a check for 2 s, a Tick) and the small print.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefundSheetView(sheet: RefundSheet, onClaim: () -> Unit, onCopied: () -> Unit, onClose: () -> Unit) {
    val state = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val haptics = LocalHaptics.current
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = {
            haptics.play(HapticFeel.TAP)
            onClose()
        },
        sheetState = state,
        shape = RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet),
        containerColor = TTColor.canvas,
    ) {
        RefundSheetContent(
            sheet = sheet,
            onClaim = {
                openClaim(context)
                onClaim()
            },
            onCopy = {
                copy(context, sheet.copyText)
                onCopied()
            },
            onClose = { scope.launch { state.hide() }.invokeOnCompletion { onClose() } },
        )
    }
}

/** The sheet's content, drawn alone in screenshot tests. */
@Composable
fun RefundSheetContent(sheet: RefundSheet, onClaim: () -> Unit, onCopy: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHaptics.current
    var copiedAt by remember { mutableIntStateOf(0) }
    LaunchedEffect(copiedAt) {
        if (copiedAt == 0) return@LaunchedEffect
        delay(2_000)
        copiedAt = 0
    }
    Column(
        modifier.fillMaxWidth().padding(horizontal = TTSpace.s5).navigationBarsPadding().testTag("refund.sheet"),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = TTSpace.s2), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.refund_sheet_title),
                style = TTFont.route.copy(letterSpacing = (-0.5).sp),
                color = TTColor.ink,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            val label = stringResource(R.string.button_close)
            TTButton(
                feel = HapticMoment.PRESS,
                onClick = onClose,
                modifier = Modifier.size(TTSize.targetMin).testTag("refund.close").semantics { contentDescription = label },
            ) {
                Box(Modifier.background(TTColor.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                    CloseGlyph(TTColor.ink, Modifier.size(TTSize.iconButtonGlyph))
                }
            }
        }
        Text(sheet.lead, style = TTFont.subhead, color = TTColor.inkSecondary, modifier = Modifier.padding(top = TTSpace.s2, bottom = TTSpace.s4))
        Column(Modifier.fillMaxWidth().ttSheetCard(TTRadius.lg).padding(TTSpace.s4)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                sheet.line?.let { LineTile(it, small = true) }
                Column(Modifier.weight(1f)) {
                    Text(sheet.day, style = TTFont.footnote, color = TTColor.inkSecondary)
                    Text(sheet.route, style = TTFont.headline, color = TTColor.ink, maxLines = 1)
                }
                Text(
                    sheet.late,
                    style = TTFont.badgeLarge.monospacedDigit(),
                    color = TTColor.delayInk,
                    modifier = Modifier.background(TTColor.delayFill, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(TTSpace.s3))
            Fact(stringResource(R.string.refund_sheet_left), sheet.leftAt, late = false)
            Fact(stringResource(R.string.refund_sheet_due), sheet.dueAt, late = false)
            Fact(stringResource(R.string.refund_sheet_arrived), sheet.arrived, late = true)
        }
        Spacer(Modifier.height(TTSpace.s5))
        PrimaryButton(
            text = stringResource(R.string.refund_sheet_claim) + "  ↗",
            feel = HapticMoment.PRESS,
            onClick = onClaim,
            minHeight = 52.dp,
            modifier = Modifier.fillMaxWidth().testTag("refund.claim"),
        )
        TTButton(
            feel = null,
            onClick = {
                haptics.play(HapticFeel.TICK)
                copiedAt += 1
                onCopy()
            },
            modifier = Modifier.fillMaxWidth().padding(top = TTSpace.s2).height(52.dp).testTag("refund.copy"),
        ) {
            Row(
                Modifier.background(TTColor.inkTertiary.copy(alpha = 0.12f), CircleShape),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (copiedAt > 0) {
                    CheckGlyph(TTColor.accent, Modifier.size(16.dp))
                    Spacer(Modifier.width(TTSpace.s2))
                }
                Text(
                    stringResource(if (copiedAt > 0) R.string.refund_sheet_copied else R.string.refund_sheet_copy),
                    style = TTFont.headline,
                    color = TTColor.ink,
                )
            }
        }
        Text(
            sheet.smallPrint,
            style = TTFont.footnote,
            color = TTColor.inkSecondary,
            modifier = Modifier.padding(top = TTSpace.s4, bottom = TTSpace.s5),
        )
    }
}

@Composable
private fun Fact(label: String, value: String, late: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = TTFont.subhead, color = TTColor.inkSecondary, modifier = Modifier.weight(1f))
        Text(value, style = TTFont.subhead.monospacedDigit(), color = if (late) TTColor.delayInk else TTColor.ink)
    }
}

/** traintimes.ca/refund, which forwards to GO's claim page, in the rider's browser. */
private fun openClaim(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RefundSheet.CLAIM_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: RuntimeException) {
        // No browser: nothing opens.
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("trip", text))
}
