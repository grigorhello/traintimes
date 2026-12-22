package ca.traintimes.app.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.BellGlyph
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.StripCard
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.play
import kotlinx.coroutines.launch

/**
 * The first train strip (TT-288, D159, Schedule canvas board 29): "Got a usual train?", "Tap its bell to see it on your
 * Lock Screen.", Show me and Not now, each a Tap.
 */
@Composable
fun FirstTrainStripCard(onShowMe: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    StripCard(
        title = stringResource(R.string.firsttrain_strip_title),
        line = stringResource(R.string.firsttrain_strip_line),
        ok = stringResource(R.string.firsttrain_strip_show_me),
        off = stringResource(R.string.firsttrain_strip_not_now),
        tag = "firstTrain.strip",
        feel = HapticMoment.PRESS,
        onOk = onShowMe,
        onOff = onNotNow,
        modifier = modifier,
    ) { BellGlyph(TTColor.accent, filled = true, modifier = it) }
}

/**
 * "Show me"'s sheet (the iPhone's `FirstTrainSheet`, Schedule canvas boards 30 to 33): "Your train on the Lock Screen",
 * the Lock Screen card's first step in words (its animated steps wait with the Lock Screen card's film, D172), Pick my
 * train and the quiet line. Android's back, a swipe down or a tap above it close it with the Tap (D164 (f)).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirstTrainSheet(strip: FirstTrainStrip) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val haptics = LocalHaptics.current
    ModalBottomSheet(
        onDismissRequest = {
            haptics.play(HapticMoment.PRESS)
            strip.closeIntro()
        },
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet),
        containerColor = TTColor.canvas,
    ) {
        FirstTrainSheetContent(onPick = { scope.launch { sheet.hide() }.invokeOnCompletion { strip.pickMyTrain() } })
    }
}

/** The sheet's content, drawn alone in screenshot tests. */
@Composable
fun FirstTrainSheetContent(onPick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = TTSpace.s5)
            .navigationBarsPadding()
            .padding(bottom = TTSpace.s5)
            .testTag("firstTrain.sheet"),
    ) {
        Text(
            stringResource(R.string.firsttrain_sheet_title),
            style = TTFont.introSheetTitle.copy(letterSpacing = (-0.5).sp),
            color = TTColor.ink,
            modifier = Modifier.padding(top = TTSpace.s2).semantics { heading() },
        )
        Spacer(Modifier.height(TTSpace.s6))
        Column(Modifier.testTag("intro.caption.1"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.intro_lock_1_title), style = TTFont.introHeadline, color = TTColor.ink)
            Text(stringResource(R.string.intro_lock_1_detail), style = TTFont.introDetail, color = TTColor.inkSecondary)
        }
        Spacer(Modifier.height(TTSpace.s6))
        PrimaryButton(
            text = stringResource(R.string.firsttrain_sheet_pick),
            // Its own Tap (D147); the sheet's going plays nothing more.
            feel = HapticMoment.PRESS,
            onClick = onPick,
            modifier = Modifier.fillMaxWidth().testTag("firstTrain.pick"),
        )
        Text(
            stringResource(R.string.android_firsttrain_sheet_quiet),
            style = TTFont.footnote,
            color = TTColor.inkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = TTSpace.s3),
        )
    }
}
