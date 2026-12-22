package ca.traintimes.app.schedule

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.alerts.AlertBellModel
import ca.traintimes.app.design.DayStrip
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LineTile
import ca.traintimes.app.design.LineTileSize
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.RouteCard
import ca.traintimes.app.design.RouteCardPicking
import ca.traintimes.app.design.RouteStop
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.play
import ca.traintimes.app.route.RouteForm
import ca.traintimes.app.route.StationPickerPanel
import ca.traintimes.app.route.attachedShadow
import ca.traintimes.app.tripdetails.TripDetailsSheet
import ca.traintimes.app.tripdetails.TripDetailsViewModel
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.app.welcome.animateOn
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.rules.StationSuggestions.Field
import kotlin.time.Instant

/**
 * Schedule (the iPhone's `ScheduleView`, TT-156, D49): its header (TT-303) over the timeline (TT-304). The
 * header is the line row (tile, name, the amber Notice chip), the route card (a name opens the picker on it, the arrows
 * swap) and the day strip. While a station is picked the list hangs under the card as one surface with it, over a flat
 * veil (D164 (b)) that a tap, the X, a swipe down on the list or Android's back cancels.
 */
@Composable
fun ScheduleScreen(
    model: ScheduleViewModel,
    modifier: Modifier = Modifier,
    now: () -> Instant = { SystemClock.now() },
    /** Makes Trip details' model for a tapped card (TT-305); the tap opens nothing without it. */
    tripDetails: ((TripKey, Route) -> TripDetailsViewModel)? = null,
    /** The cards' bells (TT-306); none drawn without them. Their capsule and sheet are drawn by the app's root. */
    bells: AlertBellModel? = null,
) {
    val state by model.state.collectAsState()
    val form by model.picker.collectAsState()
    val pickerState = form?.state?.collectAsState()?.value
    val picking = pickerState?.isPicking == true
    val haptics = LocalHaptics.current
    val density = LocalDensity.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var cardBottom by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    // Every time on Schedule from the one formatter, in the phone's 12 or 24-hour setting (D17).
    val formatter = remember(context) {
        TimeFormatter(TimeFormat.DEVICE, deviceUsesTwentyFourHour = runCatching { DateFormat.is24HourFormat(context) }.getOrDefault(false))
    }

    // Android's back closes the picker first, with the X's Tap (D164 (f)).
    BackHandler(enabled = picking) {
        haptics.play(HapticMoment.PRESS)
        model.closePicker()
    }

    Box(modifier.fillMaxSize().background(TTColor.canvas)) {
        Column(Modifier.fillMaxSize().padding(top = top + TTSpace.s3)) {
            Column(Modifier.padding(horizontal = TTSpace.s5)) {
                state.route?.line?.let { line ->
                    LineRow(line, hasNotices = state.shownNotices.isNotEmpty(), onNotice = model::openNotices)
                    Spacer(Modifier.height(LINE_ROW_GAP))
                }
                RouteCard(
                    from = state.route?.from?.name,
                    to = state.route?.to?.name,
                    fromPlaceholder = stringResource(R.string.route_choose_from),
                    toPlaceholder = stringResource(R.string.route_choose_to),
                    fromTag = "schedule.from",
                    toTag = "schedule.to",
                    onTap = { model.openPicker(if (it == RouteStop.FROM) Field.FROM else Field.TO) },
                    picking = if (picking) picking(form!!, pickerState, model) else null,
                    swapTag = "schedule.swap",
                    swapLabel = stringResource(R.string.route_swap),
                    onSwap = model::swap,
                    castsShadow = !picking,
                    modifier = Modifier.onGloballyPositioned { cardBottom = it.boundsInRoot().bottom.toInt() },
                )
            }
            // The day strip fades out under the picker's veil.
            val strip = animateOn(!picking, LaunchMotion.easeOut(0.22))
            DayStrip(
                days = state.stripDays,
                today = state.today,
                selected = state.selectedDay,
                onTap = model::dayTapped,
                modifier = Modifier.padding(top = TTSpace.s3 - 4.dp).graphicsLayer { alpha = strip },
            )
            state.statusRow?.let { row ->
                FreshnessLine(row, formatter, Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s2).graphicsLayer { alpha = strip })
            }
            ScheduleBody(model, state, formatter, Modifier.weight(1f).padding(top = TTSpace.s3), bells = bells)
        }

        // The picker: the veil from the card's bottom edge, and the list hanging under the card.
        val cardBottomDp = with(density) { cardBottom.toDp() }
        val veil = animateOn(picking, LaunchMotion.easeOut(if (picking) 0.22 else 0.2))
        if (veil > 0f) {
            TTButton(
                // A tap outside the panel is silent (D147); it cancels with no change.
                feel = null,
                onClick = model::closePicker,
                pressScale = 1f,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = cardBottomDp)
                    .graphicsLayer { alpha = veil }
                    .testTag("schedule.veil"),
            ) {
                Box(Modifier.background(TTColor.veil))
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = cardBottomDp)
                .imePadding()
                .navigationBarsPadding()
                .padding(start = TTSpace.s5, end = TTSpace.s5, bottom = TTSpace.s3),
        ) {
            val plays = LocalPlaysLaunchMotion.current
            AnimatedVisibility(
                visible = picking,
                enter = if (plays) expandVertically(LaunchMotion.Spring(0.46, 0.82).spec<IntSize>(), expandFrom = Alignment.Top) + fadeIn(tween(120)) else fadeIn(tween(0)),
                exit = if (plays) shrinkVertically(LaunchMotion.close<IntSize>(), shrinkTowards = Alignment.Top) + fadeOut(tween(88, delayMillis = 132)) else fadeOut(tween(0)),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                val shown = pickerState ?: return@AnimatedVisibility
                StationPickerPanel(
                    state = shown,
                    onPick = model::pick,
                    onPickRoute = model::choose,
                    onCancel = model::closePicker,
                    modifier = Modifier.attachedShadow(),
                )
            }
        }
    }

    if (state.noticesOpen) {
        LineNoticeSheet(
            notices = state.shownNotices,
            now = now(),
            formatter = formatter,
            onDismissNotice = model::dismissNotice,
            onClose = model::closeNotices,
        )
    }

    val opened = state.openedTrip
    val route = state.route
    if (opened != null && route != null && tripDetails != null) {
        val trip = remember(opened) { tripDetails(opened, route) }
        TripDetailsSheet(trip, formatter, onClose = model::closeTrip)
    }
}

/** The tapped row as the search field, with the X in the swap button's place. */
@Composable
private fun picking(form: RouteForm, state: RouteForm.State, model: ScheduleViewModel) = RouteCardPicking(
    stop = if (state.field == Field.FROM) RouteStop.FROM else RouteStop.TO,
    query = state.query,
    current = state.pickingStationName,
    placeholder = stringResource(if (state.field == Field.FROM) R.string.route_choose_from else R.string.route_choose_to),
    cancelTag = "schedule.cancel",
    cancelLabel = stringResource(R.string.button_cancel),
    onQuery = form::setQuery,
    onSubmit = model::pickFirstMatch,
    onCancel = model::closePicker,
)

/** The GO line's tile and its name in 26 sp bold, with the amber Notice chip at the row's end. */
@Composable
private fun LineRow(line: Line, hasNotices: Boolean, onNotice: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(LineTileSize.size).padding(start = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LINE_ROW_GAP),
    ) {
        LineTile(line)
        Text(
            text = line.name,
            style = TTFont.lineName.copy(letterSpacing = (-0.6).sp),
            color = TTColor.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() }.testTag("schedule.line"),
        )
        if (hasNotices) NoticeChip(onNotice)
    }
}

/** "Notice" in amber: a 30 dp capsule in a 44 dp tall target that takes only the chip's height in the row. */
@Composable
private fun NoticeChip(onClick: () -> Unit) {
    val label = stringResource(R.string.schedule_line_notice)
    TTButton(
        feel = HapticMoment.PRESS,
        onClick = onClick,
        modifier = Modifier.height(TTSize.targetMin).testTag("schedule.lineNotice").semantics { contentDescription = label },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Row(
                Modifier
                    .height(30.dp)
                    .background(TTColor.delayFill, CircleShape)
                    .padding(start = 10.dp, end = TTSpace.s3),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                WarningGlyph(TTColor.delayInk, Modifier.size(TTSize.iconSM + 1.dp))
                Text(
                    text = stringResource(R.string.schedule_notice_chip),
                    style = TTFont.badgeLarge.copy(letterSpacing = (-0.2).sp),
                    color = TTColor.delayInk,
                )
            }
        }
    }
}

/** The canvas's 10 dp between the line row and the card, and between the tile and the name. */
private val LINE_ROW_GAP = 10.dp
