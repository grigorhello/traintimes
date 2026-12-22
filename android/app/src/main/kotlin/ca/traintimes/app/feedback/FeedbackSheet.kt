package ca.traintimes.app.feedback

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import ca.traintimes.app.R
import ca.traintimes.app.design.CheckGlyph
import ca.traintimes.app.design.CloseGlyph
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.SegmentedSwitch
import ca.traintimes.app.design.SwitchOption
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.play
import ca.traintimes.shared.feedback.FeedbackKind
import kotlinx.coroutines.launch

/**
 * The feedback sheet (the iPhone's `FeedbackSheet`, TT-202, D85): close and Send at the top, so the keyboard never covers
 * Send; Feedback or Question, the message, an optional reply email and the note; then the thanks. Back, a swipe down
 * and a tap above it close it with a Tap (D164 (f)).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackSheet(model: FeedbackViewModel, onClose: () -> Unit) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val haptics = LocalHaptics.current
    val state by model.state.collectAsState()
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = {
            haptics.play(HapticMoment.PRESS)
            onClose()
        },
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet),
        containerColor = TTColor.canvas,
    ) {
        FeedbackContent(
            state = state,
            onKind = model::setKind,
            onMessage = model::setMessage,
            onEmail = model::setEmail,
            onSend = { scope.launch { model.send() } },
            onEmailInstead = { emailUs(context) },
            onClose = { scope.launch { sheet.hide() }.invokeOnCompletion { onClose() } },
            modifier = Modifier.navigationBarsPadding().imePadding(),
        )
    }
}

/** The sheet's content, for the sheet and for screenshots. */
@Composable
fun FeedbackContent(
    state: FeedbackViewModel.State,
    onKind: (FeedbackKind) -> Unit,
    onMessage: (String) -> Unit,
    onEmail: (String) -> Unit,
    onSend: () -> Unit,
    onEmailInstead: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().testTag("sheet.feedback")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = TTSpace.s4), verticalAlignment = Alignment.CenterVertically) {
            val label = stringResource(R.string.button_close)
            TTButton(
                feel = HapticMoment.PRESS,
                onClick = onClose,
                modifier = Modifier.size(TTSize.targetMin).testTag("feedback.close").semantics { contentDescription = label },
            ) {
                Box(Modifier.background(TTColor.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                    CloseGlyph(TTColor.ink, Modifier.size(TTSize.iconButtonGlyph))
                }
            }
            Spacer(Modifier.weight(1f))
            if (state.phase != FeedbackViewModel.Phase.SENT) SendButton(state, onSend)
        }
        AnimatedContent(
            targetState = state.phase == FeedbackViewModel.Phase.SENT,
            transitionSpec = { fadeIn(tween(250)).togetherWith(fadeOut(tween(250))) },
            label = "feedback.phase",
        ) { sent ->
            if (sent) Sent(state.expectsReply, onClose) else Form(state, onKind, onMessage, onEmail, onSend, onEmailInstead)
        }
    }
}

/** Send, or Try again after a failure; a spinner while sending. Tap at the tap; Done or Fail when the answer comes. */
@Composable
private fun SendButton(state: FeedbackViewModel.State, onSend: () -> Unit) {
    val sending = state.phase == FeedbackViewModel.Phase.SENDING
    TTButton(feel = HapticMoment.PRESS, onClick = onSend, enabled = state.canSend, modifier = Modifier.testTag("feedback.send")) { pressed ->
        Box(
            Modifier
                .graphicsLayer { alpha = if (state.canSend || sending) 1f else 0.4f }
                .heightIn(min = 40.dp)
                .defaultMinSize(minWidth = 52.dp + TTSpace.s4 * 2)
                .background(if (pressed) TTColor.accentPressed else TTColor.accent, CircleShape)
                .padding(horizontal = TTSpace.s4),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(if (state.phase == FeedbackViewModel.Phase.FAILED) R.string.feedback_try_again else R.string.feedback_send),
                style = TTFont.headline,
                color = TTColor.onAccent.copy(alpha = if (sending) 0f else 1f),
            )
            if (sending) CircularProgressIndicator(Modifier.size(18.dp), color = TTColor.onAccent, strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun Form(
    state: FeedbackViewModel.State,
    onKind: (FeedbackKind) -> Unit,
    onMessage: (String) -> Unit,
    onEmail: (String) -> Unit,
    onSend: () -> Unit,
    onEmailInstead: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s1, bottom = TTSpace.s6),
        verticalArrangement = Arrangement.spacedBy(TTSpace.s4),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.feedback_title),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6).sp,
                color = TTColor.ink,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.feedback_subtitle), style = TTFont.subhead, color = TTColor.inkSecondary)
        }
        SegmentedSwitch(
            selected = state.kind,
            options = listOf(
                SwitchOption(FeedbackKind.FEEDBACK, stringResource(R.string.feedback_kind_feedback), "feedback.kind.feedback"),
                SwitchOption(FeedbackKind.QUESTION, stringResource(R.string.feedback_kind_question), "feedback.kind.question"),
            ),
            onSelect = onKind,
        )
        Field(
            text = state.message,
            onText = onMessage,
            placeholder = stringResource(if (state.kind == FeedbackKind.FEEDBACK) R.string.feedback_placeholder_feedback else R.string.feedback_placeholder_question),
            tag = "feedback.message",
            singleLine = false,
            modifier = Modifier.height(176.dp),
        )
        Field(
            text = state.email,
            onText = onEmail,
            placeholder = stringResource(R.string.feedback_email),
            tag = "feedback.email",
            singleLine = true,
            ink = if (state.isEmailValid) TTColor.ink else TTColor.cancelInk,
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Send),
            onSubmit = onSend,
            modifier = Modifier.height(56.dp),
        )
        Text(
            stringResource(R.string.android_feedback_note),
            style = TTFont.footnote,
            color = TTColor.inkSecondary,
            modifier = Modifier.padding(horizontal = TTSpace.s1),
        )
        if (state.phase == FeedbackViewModel.Phase.FAILED) {
            Column(Modifier.padding(horizontal = TTSpace.s1), verticalArrangement = Arrangement.spacedBy(TTSpace.s1)) {
                Text(stringResource(R.string.feedback_failed), style = TTFont.subhead, color = TTColor.cancelInk)
                TTButton(feel = HapticMoment.PRESS, onClick = onEmailInstead, modifier = Modifier.heightIn(min = TTSize.targetMin).testTag("feedback.emailInstead")) {
                    Box(contentAlignment = Alignment.CenterStart) {
                        Text(stringResource(R.string.feedback_email_instead), style = TTFont.subhead.copy(fontWeight = FontWeight.SemiBold), color = TTColor.accent)
                    }
                }
            }
        }
    }
}

/** A text box on the sheet card, its placeholder in ink-tertiary while it is empty. */
@Composable
private fun Field(
    text: String,
    onText: (String) -> Unit,
    placeholder: String,
    tag: String,
    singleLine: Boolean,
    modifier: Modifier = Modifier,
    ink: Color = TTColor.ink,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    onSubmit: (() -> Unit)? = null,
) {
    val field = rememberTextFieldState(text)
    // The model keeps the words (capped at the server's 2000): the field follows its edits and takes back a cut.
    LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collect(onText) }
    LaunchedEffect(text) { if (field.text.toString() != text) field.edit { replace(0, length, text) } }
    Box(modifier.fillMaxWidth().sheetCard().padding(horizontal = TTSpace.s4, vertical = if (singleLine) 0.dp else TTSpace.s3 + 2.dp)) {
        BasicTextField(
            state = field,
            textStyle = TTFont.body.copy(color = ink),
            cursorBrush = SolidColor(TTColor.accent),
            keyboardOptions = keyboard,
            onKeyboardAction = onSubmit?.let { submit -> KeyboardActionHandler { submit() } },
            lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.Default,
            modifier = Modifier.fillMaxSize().testTag(tag),
            decorator = { inner ->
                Box(Modifier.fillMaxSize(), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
                    if (field.text.isEmpty()) Text(placeholder, style = TTFont.body, color = TTColor.inkTertiary)
                    inner()
                }
            },
        )
    }
}

/** The thanks: a check in a soft accent circle, "Thank you 🙏", the line, and Done. */
@Composable
private fun Sent(expectsReply: Boolean, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(start = TTSpace.s5, end = TTSpace.s5, top = 72.dp, bottom = TTSpace.s6),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TTSpace.s3),
    ) {
        Box(Modifier.padding(bottom = TTSpace.s1).size(64.dp).background(TTColor.accentSoft, CircleShape), contentAlignment = Alignment.Center) {
            CheckGlyph(TTColor.accent, Modifier.size(28.dp))
        }
        Text(
            stringResource(R.string.feedback_sent_title),
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.6).sp,
            color = TTColor.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(if (expectsReply) R.string.feedback_sent_reply else R.string.feedback_sent_body),
            style = TTFont.subhead,
            color = TTColor.inkSecondary,
            textAlign = TextAlign.Center,
        )
        PrimaryButton(
            text = stringResource(R.string.feedback_done),
            feel = HapticMoment.PRESS,
            onClick = onClose,
            minHeight = 52.dp,
            modifier = Modifier.fillMaxWidth().padding(top = TTSpace.s4).testTag("feedback.done"),
        )
    }
}

/** The sheet card: the surface in an 18 dp radius, a soft shadow in light, a hairline edge in dark. */
@Composable
private fun Modifier.sheetCard(): Modifier {
    val shape = RoundedCornerShape(TTRadius.lg)
    val edged = if (LocalTTDark.current) {
        border(0.5.dp, Color.White.copy(alpha = 0.08f), shape)
    } else {
        dropShadow(shape, Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.06f), offset = DpOffset(0.dp, 1.dp)))
    }
    return edged.background(TTColor.surface, shape)
}

/** "Email us instead": the phone's mail app, addressed to support; with none, the address is copied (Android says so). */
private fun emailUs(context: Context) {
    val intent = Intent(Intent.ACTION_SENDTO, "mailto:${FeedbackViewModel.SUPPORT_EMAIL}?subject=Train%20Times".toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText(FeedbackViewModel.SUPPORT_EMAIL, FeedbackViewModel.SUPPORT_EMAIL))
    }
}
