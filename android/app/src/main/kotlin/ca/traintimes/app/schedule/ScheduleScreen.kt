package ca.traintimes.app.schedule

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.alerts.AlertBellModel
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.autoride.AutoRideStripCard
import ca.traintimes.app.autoride.LocalAutoRideStrip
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
import ca.traintimes.app.design.WrongTrainCard
import ca.traintimes.app.design.WrongTrainCardSize
import ca.traintimes.app.design.play
import ca.traintimes.app.direction.DirectionIntroSheet
import ca.traintimes.app.direction.DirectionLook
import ca.traintimes.app.direction.LocalDirectionLook
import ca.traintimes.app.feedback.FEEDBACK_PILL_CHROME
import ca.traintimes.app.feedback.FeedbackButton
import ca.traintimes.app.feedback.FeedbackNudgeWhileStill
import ca.traintimes.app.feedback.FeedbackOpenSource
import ca.traintimes.app.feedback.LocalFeedback
import ca.traintimes.app.feedback.restartsNudge
import ca.traintimes.app.rating.RatingPromptWhileStill
import ca.traintimes.app.ride.LocalOnBoard
import ca.traintimes.app.ride.RefundSheetView
import ca.traintimes.app.ride.RefundStripCard
import ca.traintimes.app.ride.RideStripCard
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
import ca.traintimes.shared.onboard.RefundSheet
import ca.traintimes.shared.onboard.RefundStrip
import ca.traintimes.shared.onboard.WrongTrainDisplay
import ca.traintimes.shared.rules.StationSuggestions.Field
import kotlin.time.Instant
import kotlinx.coroutines.delay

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
    /** The first train strip (TT-311), one per app; none without it. */
    firstTrain: FirstTrainStrip? = LocalFirstTrainStrip.current,
    /** False in screenshots, which draw the first turn's sheet themselves (the iPhone's `\.presentsIntroSheet`). */
    presentsIntroSheet: Boolean = true,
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

    // The first train strip (TT-288, D159): it waits for the cards on Today and the open's arrival to end, so it drops in
    // after the timeline has settled; once in, a later arrival leaves it where it is.
    val firstTrainState = firstTrain?.state?.collectAsState()?.value
    val hasTrain = bells?.rules?.snapshot?.collectAsState()?.value?.rules?.isNotEmpty() ?: false
    val stripReady = state.isToday && state.content == ScheduleViewModel.Content.Timeline &&
        (firstTrainState?.scheduleReady == true || !state.isArriving)
    LaunchedEffect(firstTrain, stripReady) { firstTrain?.setScheduleReady(stripReady) }
    // The ride (TT-314): its strip while one runs, else the money back strip after a late ride (D155), else the first
    // train strip; one at a time in the strip slot, as the iPhone's `RideStripSlot`.
    val onBoard = LocalOnBoard.current
    val active = onBoard?.active?.collectAsState()?.value
    val lateState = onBoard?.lateRides?.state?.collectAsState()?.value
    // The wrong train warning (TT-317, D127) comes first in the slot, with or without a ride.
    val wrongTrain = onBoard?.wrongTrainWarning?.collectAsState()?.value?.takeIf { !picking }
    val rideStrip = active?.strip(formatter)?.takeIf { !picking && wrongTrain == null }
    // Ride starts by itself's one-time strip (TT-316, D177) once the ride that started by itself is over.
    val autoRideStrip = LocalAutoRideStrip.current
    val autoRideVersion = autoRideStrip?.version?.collectAsState()?.value
    val autoRideDue = remember(autoRideStrip, autoRideVersion, active == null) { autoRideStrip?.isShown == true }
    val showsAutoRide = autoRideDue && rideStrip == null && wrongTrain == null && !picking
    val refund = lateState?.let { onBoard.lateRides.shown(it) }?.takeIf { rideStrip == null && wrongTrain == null && !showsAutoRide && !picking }
    LaunchedEffect(refund) { if (refund != null) onBoard.lateRides.stripAppeared() }
    val showsStrip = firstTrain != null && firstTrainState != null && firstTrain.isShown(hasTrain, firstTrainState) && !picking &&
        rideStrip == null && wrongTrain == null && !showsAutoRide && refund == null
    LaunchedEffect(showsStrip) { if (showsStrip) firstTrain.stripAppeared(hasTrain) }
    // "Pick my train": back to Now, then the next train's bell pops once, 400 ms after the sheet starts to go. Silent.
    var bellHints by remember { mutableStateOf(emptyMap<TripKey, Int>()) }
    var picksSeen by remember { mutableIntStateOf(firstTrainState?.pickRequest ?: 0) }
    LaunchedEffect(firstTrainState?.pickRequest) {
        val picks = firstTrainState?.pickRequest ?: return@LaunchedEffect
        if (picks == picksSeen) return@LaunchedEffect
        picksSeen = picks
        model.backToNow()
        delay(FirstTrainStrip.HINT_DELAY_MS)
        val next = model.state.value.nextDepartureId ?: return@LaunchedEffect
        bellHints = bellHints + (next to (bellHints[next] ?: 0) + 1)
    }

    // Nearest station first's look (TT-315) and its first turn's sheet.
    val look = LocalDirectionLook.current
    val intro = look?.intro?.collectAsState()?.value

    // The Feedback button asks once Schedule is still: loaded, its arrival played, nothing over it (TT-228, D112).
    val feedback = LocalFeedback.current
    val capsule = bells?.state?.collectAsState()?.value?.capsule
    val still = state.content != ScheduleViewModel.Content.Loading && !state.isArriving && !picking &&
        !state.noticesOpen && state.openedTrip == null && capsule == null && firstTrainState?.introOpen != true && intro == null
    FeedbackNudgeWhileStill(still)
    // The rating prompt asks after 2 s of the same stillness, at a good moment only (TT-287, D153).
    val snapshot = bells?.rules?.snapshot
    RatingPromptWhileStill(still) { state.ratingScreen(snapshot?.value) }

    // Nearest station first (TT-315, D116, D135): Schedule tells the look what is over it, and its touches; the look
    // brings the first turn's sheet and AUTO.
    val autoMark = look?.showsMark?.collectAsState()?.value ?: false
    val autoMarkPops = look?.markPops?.collectAsState()?.value ?: 0
    val busy = picking || state.noticesOpen || firstTrainState?.introOpen == true || lateState?.sheetOpen == true || rideStrip != null ||
        wrongTrain != null
    val inFront = state.openedTrip == null && feedback?.isOpen != true && bells?.state?.collectAsState()?.value?.sheet == null
    LaunchedEffect(look, inFront, busy, capsule != null, state.underSplash) {
        look ?: return@LaunchedEffect
        look.update(
            DirectionLook.Scene(
                isActive = look.scene.isActive,
                isInFront = inFront,
                isBusy = busy,
                hasBellCapsule = capsule != null,
                launchCovers = state.underSplash,
            ),
        )
    }
    DisposableEffect(look) { onDispose { look?.let { it.update(it.scene.copy(isInFront = false)) } } }

    // Android's back closes the picker first, with the X's Tap (D164 (f)).
    BackHandler(enabled = picking) {
        haptics.play(HapticMoment.PRESS)
        model.closePicker()
    }

    Box(modifier.fillMaxSize().background(TTColor.canvas).restartsNudge(feedback?.nudge).touchesLook(look)) {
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
                    turnPlay = state.turnPlay,
                    marksFrom = state.marksFrom,
                    autoMark = autoMark,
                    autoMarkPops = autoMarkPops,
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
            if (wrongTrain != null) {
                // A tap on the card itself opens the ride while one runs, as on the iPhone; its buttons answer.
                TTButton(
                    feel = HapticMoment.PRESS,
                    enabled = active != null,
                    pressScale = 1f,
                    onClick = {
                        val ride = active ?: return@TTButton
                        Analytics.track(AnalyticsEvent.tripOpened(source = "ride", isToday = true))
                        model.openRide(ride.key, ride.route)
                    },
                    modifier = Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s3 - 2.dp),
                ) {
                    WrongTrainCard(
                        display = WrongTrainDisplay.of(wrongTrain, formatter),
                        onTrains = { onBoard.wrongTrainTrains() },
                        onFine = { onBoard.wrongTrainFine() },
                        size = WrongTrainCardSize.STRIP,
                        tag = "schedule.wrongTrain",
                    )
                }
            }
            if (rideStrip != null) {
                RideStripCard(
                    strip = rideStrip,
                    onOpen = {
                        Analytics.track(AnalyticsEvent.tripOpened(source = "ride", isToday = true))
                        model.openRide(active.key, active.route)
                    },
                    modifier = Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s3 - 2.dp),
                )
            }
            if (showsAutoRide) {
                AutoRideStripCard(
                    onOk = { autoRideStrip?.ok() },
                    onTurnOff = { autoRideStrip?.turnOff() },
                    modifier = Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s3 - 2.dp),
                )
            }
            if (refund != null) {
                RefundStripCard(
                    strip = RefundStrip.of(refund, onBoard.lateRides.now, formatter),
                    onSeeHow = onBoard.lateRides::seeHow,
                    onNotNow = onBoard.lateRides::notNow,
                    modifier = Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s3 - 2.dp),
                )
            }
            // The one-time strip slot (the iPhone's `RideStripSlot`): the first train strip, dropping in (TT-288).
            val plays = LocalPlaysLaunchMotion.current
            AnimatedVisibility(
                visible = showsStrip,
                enter = if (plays) {
                    expandVertically(LaunchMotion.Spring(0.5, 0.86).spec<IntSize>(), expandFrom = Alignment.Top) +
                        fadeIn(tween(200)) + scaleIn(LaunchMotion.Spring(0.5, 0.86).spec(), initialScale = 0.97f) +
                        slideInVertically(LaunchMotion.Spring(0.5, 0.86).spec()) { -with(density) { 10.dp.roundToPx() } }
                } else {
                    fadeIn(tween(0))
                },
                exit = if (plays) shrinkVertically(tween(200), shrinkTowards = Alignment.Top) + fadeOut(tween(150)) else fadeOut(tween(0)),
            ) {
                FirstTrainStripCard(
                    onShowMe = { firstTrain?.showMe() },
                    onNotNow = { firstTrain?.notNow() },
                    modifier = Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s3 - 2.dp),
                )
            }
            ScheduleBody(model, state, formatter, Modifier.weight(1f).padding(top = TTSpace.s3), bells = bells, bellHint = { bellHints[it] ?: 0 })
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

    if (firstTrainState?.introOpen == true) FirstTrainSheet(firstTrain)

    if (look != null && intro != null && presentsIntroSheet) DirectionIntroSheet(look, intro, formatter, now())

    val lateRide = lateState?.entry?.ride
    if (lateState?.sheetOpen == true && lateRide != null) {
        RefundSheetView(
            sheet = RefundSheet.of(lateRide, formatter),
            onClaim = onBoard.lateRides::claimed,
            onCopied = onBoard.lateRides::copied,
            onClose = onBoard.lateRides::closeSheet,
        )
    }

    val opened = state.openedTrip
    // A ride opens on its own route, which may not be the one Schedule shows (TT-314).
    val route = state.openedRoute ?: state.route
    if (opened != null && route != null && tripDetails != null) {
        val trip = remember(opened, route) { tripDetails(opened, route) }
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

/**
 * The GO line's tile and its name in 26 sp bold, with the amber Notice chip and, in the early stage, the Feedback button
 * at the row's end (TT-202, D85). Beside the Feedback button the chip is its glyph alone, and the button is its glyph
 * alone beside the chip or wherever its word would cut the line's name short (TT-266, D138).
 */
@Composable
private fun LineRow(line: Line, hasNotices: Boolean, onNotice: () -> Unit) {
    val showsFeedback = LocalFeedback.current != null
    BoxWithConstraints(Modifier.fillMaxWidth().height(LineTileSize.size).padding(start = 2.dp)) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val nameStyle = TTFont.lineName.copy(letterSpacing = (-0.6).sp)
        val feedbackWord = stringResource(R.string.schedule_feedback)
        val compactFeedback = hasNotices || with(density) {
            val name = measurer.measure(line.name, nameStyle).size.width.toDp()
            val word = measurer.measure(feedbackWord, TTFont.badgeLarge.copy(letterSpacing = (-0.2).sp)).size.width.toDp()
            LineTileSize.size + LINE_ROW_GAP + name + LINE_ROW_GAP + FEEDBACK_PILL_CHROME + word > maxWidth
        }
        Row(
            Modifier.fillMaxWidth().height(LineTileSize.size),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LINE_ROW_GAP),
        ) {
            LineTile(line)
            Text(
                text = line.name,
                style = nameStyle,
                color = TTColor.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() }.testTag("schedule.line"),
            )
            if (hasNotices) NoticeChip(onNotice, compact = showsFeedback)
            if (showsFeedback) FeedbackButton(FeedbackOpenSource.SCHEDULE, "schedule.feedback", compact = compactFeedback)
        }
    }
}

/**
 * "Notice" in amber: a 30 dp capsule in a 44 dp tall target that takes only the chip's height in the row; beside the
 * Feedback button, its glyph alone in a 30 dp circle.
 */
@Composable
private fun NoticeChip(onClick: () -> Unit, compact: Boolean) {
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
                    .then(if (compact) Modifier.size(30.dp) else Modifier)
                    .background(TTColor.delayFill, CircleShape)
                    .padding(start = if (compact) 0.dp else 10.dp, end = if (compact) 0.dp else TTSpace.s3),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            ) {
                WarningGlyph(TTColor.delayInk, Modifier.size(TTSize.iconSM + 1.dp))
                if (!compact) {
                    Text(
                        text = stringResource(R.string.schedule_notice_chip),
                        style = TTFont.badgeLarge.copy(letterSpacing = (-0.2).sp),
                        color = TTColor.delayInk,
                    )
                }
            }
        }
    }
}

/** The canvas's 10 dp between the line row and the card, and between the tile and the name. */
private val LINE_ROW_GAP = 10.dp

/** Any finger on Schedule tells the look the rider is reading (the iPhone's `touched()`): a later answer asks. */
private fun Modifier.touchesLook(look: DirectionLook?): Modifier = if (look == null) this else pointerInput(look) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && look.listensForTouch) look.touched()
        }
    }
}
