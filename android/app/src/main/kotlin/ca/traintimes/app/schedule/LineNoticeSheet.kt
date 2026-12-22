package ca.traintimes.app.schedule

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ca.traintimes.app.R
import ca.traintimes.app.design.CloseGlyph
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.monospacedDigit
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.ServiceDay
import kotlin.time.Instant
import kotlinx.coroutines.launch

/**
 * The line notices sheet (the iPhone's `LineNoticeSheet`, TT-132, TT-266): "Line notice" with the close button, then
 * each notice as an amber banner with its line, text, details, when it was reported and its own dismiss. A sheet with a
 * drag handle (D164 (f)); it closes itself once the last notice is dismissed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LineNoticeSheet(
    notices: List<LineNotice>,
    now: Instant,
    formatter: TimeFormatter,
    onDismissNotice: (String) -> Unit,
    onClose: () -> Unit,
) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet),
        containerColor = TTColor.surface,
    ) {
        LineNoticeContent(
            notices = notices,
            now = now,
            formatter = formatter,
            onDismissNotice = onDismissNotice,
            onClose = { scope.launch { sheet.hide() }.invokeOnCompletion { onClose() } },
        )
    }
}

/** The sheet's content, drawn alone in screenshot tests (a sheet's window is not). */
@Composable
fun LineNoticeContent(
    notices: List<LineNotice>,
    now: Instant,
    formatter: TimeFormatter,
    onDismissNotice: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().testTag("sheet.lineNotices")) {
        Row(
            Modifier.fillMaxWidth().padding(start = TTSpace.s5, end = TTSpace.s5 - 10.dp, bottom = TTSpace.s3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.schedule_line_notice),
                style = TTFont.navTitle,
                color = TTColor.ink,
                modifier = Modifier.weight(1f),
            )
            val closeLabel = stringResource(R.string.button_close)
            TTButton(
                feel = HapticMoment.PRESS,
                onClick = onClose,
                modifier = Modifier.size(TTSize.targetMin).testTag("notice.close").semantics { contentDescription = closeLabel },
            ) {
                Box(contentAlignment = Alignment.Center) { CloseGlyph(TTColor.ink, Modifier.size(TTSize.iconButtonGlyph)) }
            }
        }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = TTSpace.s5, end = TTSpace.s5, bottom = TTSpace.s4),
            verticalArrangement = Arrangement.spacedBy(TTSpace.s3),
        ) {
            notices.forEach { notice ->
                Banner(notice, reported(notice.reportedAt, now, formatter), onDismiss = { onDismissNotice(notice.id) })
            }
        }
    }
}

/** "Reported at 7:12 AM" today, else with the day: GO's notices start when they were posted, often days before (D91). */
@Composable
private fun reported(at: Instant, now: Instant, formatter: TimeFormatter): String =
    if (ServiceDay.calendarDayContaining(at) == ServiceDay.calendarDayContaining(now)) {
        stringResource(R.string.notice_reported, formatter.time(at))
    } else {
        stringResource(R.string.notice_reported_on, formatter.shortDate(at), formatter.time(at))
    }

@Composable
private fun Banner(notice: LineNotice, reported: String, onDismiss: () -> Unit) {
    val ink = TTColor.delayInk
    Row(
        Modifier
            .fillMaxWidth()
            .background(TTColor.delayFill, RoundedCornerShape(TTRadius.md))
            .padding(start = TTSpace.s4, end = TTSpace.s2, top = TTSpace.s3, bottom = TTSpace.s3),
        horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
    ) {
        Box(Modifier.height(TTSize.iconMD), contentAlignment = Alignment.Center) { WarningGlyph(ink, Modifier.size(TTSize.iconSM)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TTSpace.s1)) {
            Text(stringResource(R.string.notice_title, notice.lineName), style = TTFont.headline, color = ink)
            Text(notice.text, style = TTFont.footnote, color = ink)
            notice.details?.let { Text(it, style = TTFont.footnote, color = ink) }
            Text(reported, style = TTFont.footnote.monospacedDigit(), color = ink)
        }
        val label = stringResource(R.string.notice_dismiss)
        TTButton(
            feel = HapticMoment.PRESS,
            onClick = onDismiss,
            modifier = Modifier
                .size(TTSize.targetMin)
                .testTag("notice.dismiss")
                .semantics { contentDescription = label },
        ) {
            Box(contentAlignment = Alignment.Center) { CloseGlyph(ink, Modifier.size(TTSize.iconButtonGlyph)) }
        }
    }
}

/** The warning triangle (the iPhone's `exclamationmark.triangle`, semibold): an outlined triangle and its mark (D164). */
@Composable
fun WarningGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = size.minDimension * 0.11f
        val triangle = Path().apply {
            moveTo(w / 2, stroke)
            lineTo(w - stroke / 2, h - stroke / 2)
            lineTo(stroke / 2, h - stroke / 2)
            close()
        }
        drawPath(triangle, tint, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(tint, Offset(w / 2, h * 0.38f), Offset(w / 2, h * 0.64f), stroke, StrokeCap.Round)
        drawCircle(tint, radius = stroke * 0.6f, center = Offset(w / 2, h * 0.79f))
    }
}
