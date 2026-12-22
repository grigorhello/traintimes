package ca.traintimes.app.tripdetails

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.alerts.AlertCapsuleStage
import ca.traintimes.app.alerts.NotificationPermission
import ca.traintimes.app.alerts.NotificationsOffSheet
import ca.traintimes.app.alerts.NotificationsSheetSource
import ca.traintimes.app.alerts.openNotificationSettings
import ca.traintimes.app.alerts.runCapsuleAction
import ca.traintimes.app.design.BoltGlyph
import ca.traintimes.app.design.CloseGlyph
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LineTile
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.PillMetrics
import ca.traintimes.app.design.PlatformTag
import ca.traintimes.app.design.ShareGlyph
import ca.traintimes.app.design.StatusLine
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TripStatus
import ca.traintimes.app.ride.RideContent
import ca.traintimes.app.ride.RideIntroSheet
import ca.traintimes.app.design.monospacedDigit
import ca.traintimes.app.design.pinPath
import ca.traintimes.app.design.play
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.onboard.RideDetails
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.StationNames
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Trip
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Trip details (the iPhone's `TripDetailsView`, TT-274, D142, on Android TT-305): the line's tile and name with the close
 * button, then the top card, the fact lines and the stops card, arriving in three beats after the sheet (D65). A sheet
 * with a drag handle (D164 (f)); Android's back, a swipe down or a tap above it close it with the close button's Tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailsSheet(model: TripDetailsViewModel, formatter: TimeFormatter, onClose: () -> Unit) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val haptics = LocalHaptics.current
    val state by model.state.collectAsState()
    LaunchedEffect(model) { model.run() }
    // My trains on the page (TT-306): its own bells model, as the iPhone's `bells.sibling()`.
    val bells = model.bells
    val snapshot = bells?.rules?.snapshot?.collectAsState()?.value
    val bellState = bells?.state?.collectAsState()?.value
    val control = if (snapshot != null && bellState != null) model.myTrainControl(state, snapshot, bellState) else null
    val today = ServiceDay.containing(state.now)
    val context = LocalContext.current
    // The ride (TT-314): while this train is ridden the sheet is the ride screen; it closes itself once the ride ends.
    val onBoard = model.onBoard
    val active = onBoard?.active?.collectAsState()?.value
    val riding = active?.takeIf { it.key == model.key }
    val rideDetails = riding?.details(formatter)
    var wasRiding by remember { mutableStateOf(false) }
    LaunchedEffect(riding != null) {
        if (riding != null) wasRiding = true else if (wasRiding) onClose()
    }
    if (riding != null) {
        DisposableEffect(onBoard) {
            onBoard.screenOpened()
            onDispose { onBoard.screenClosed() }
        }
    }
    val showsOnBoard = model.showsOnBoard(state, active?.key)
    ModalBottomSheet(
        onDismissRequest = {
            // The sheet cannot tell back from a swipe or a tap above it: each closes it with the Tap back plays (D164 (f)).
            haptics.play(HapticMoment.PRESS)
            onClose()
        },
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet),
        containerColor = TTColor.canvas,
    ) {
        Box {
            if (rideDetails != null) {
                RideContent(
                    details = rideDetails,
                    line = state.route.line,
                    onClose = { scope.launch { sheet.hide() }.invokeOnCompletion { onClose() } },
                    onEnd = if (rideDetails.button == RideDetails.Button.NOT_ON_IT) model::notOnIt else model::endRide,
                    onWishTap = onBoard::wishTapped,
                    onStopsToggled = onBoard::stopsToggled,
                    modifier = Modifier.navigationBarsPadding(),
                    onWrongTrains = model::wrongTrainTrains,
                    onWrongFine = model::wrongTrainFine,
                )
            } else {
                TripDetailsContent(
                    state = state,
                    formatter = formatter,
                    onClose = { scope.launch { sheet.hide() }.invokeOnCompletion { onClose() } },
                    onStopsToggled = model::stopsToggled,
                    onDirections = model::openDirections,
                    modifier = Modifier.navigationBarsPadding(),
                    myTrain = control,
                    onAddToMyTrains = model::addToMyTrains,
                    onOpenMyTrain = { model.openMyTrain() },
                    onShare = if (model.sharesTrains) { { model.share(formatter) } } else null,
                    onBoard = if (showsOnBoard) model::onBoardTapped else null,
                )
            }
            if (bells != null && bellState != null) {
                AlertCapsuleStage(
                    capsule = bellState.capsule?.takeIf { it.showsInTripDetails },
                    formatter = formatter,
                    today = today,
                    onAction = { bells.runCapsuleAction(context) },
                    onDone = bells::closePanel,
                    onDay = bells::toggleDay,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp),
                )
            }
        }
    }
    val saved = control as? TripDetailsViewModel.MyTrainControl.Saved
    val trip = state.departure?.trip
    if (state.myTrainOpen && saved != null && trip != null && bells != null) {
        MyTrainSheet(
            subtitle = stringResource(
                R.string.trip_my_train_subtitle,
                formatter.time(trip.scheduledDeparture),
                state.route.from.name,
                StationNames.short(state.route.to.name),
            ),
            control = saved,
            ownDay = (saved.rule.trip ?: trip.key).serviceDay.isoWeekday,
            notificationsOff = snapshot?.permission == NotificationPermission.OFF,
            onDay = model::tapMyTrainDay,
            onTurnOn = model::turnMyTrainOn,
            onRemove = model::removeAlert,
            onTurnOnNotifications = { openNotificationSettings(context) },
            onClose = model::closeMyTrain,
        )
    }
    if (bells != null && bellState?.sheet != null) NotificationsOffSheet(bells, NotificationsSheetSource.TRIP_DETAILS)
    if (state.rideIntroOpen) RideIntroSheet(onAllow = model::rideIntroAllowed, onLater = model::rideIntroClosed)
}

/** The sheet's content, drawn alone in screenshot tests (a sheet's window is not). [stopsOpen] opens the fold at first. */
@Composable
fun TripDetailsContent(
    state: TripDetailsViewModel.State,
    formatter: TimeFormatter,
    onClose: () -> Unit,
    onStopsToggled: (open: Boolean, stops: Int) -> Unit,
    onDirections: () -> Unit,
    modifier: Modifier = Modifier,
    stopsOpen: Boolean = false,
    /** My trains' button at the foot (TT-306); none without it. */
    myTrain: TripDetailsViewModel.MyTrainControl? = null,
    onAddToMyTrains: () -> Unit = {},
    onOpenMyTrain: () -> Unit = {},
    /** The header's share button (TT-311), shown while the train can be shared; none without it. */
    onShare: (() -> Unit)? = null,
    /** "I'm on board" at the foot (TT-314), with My trains as the round bell beside it; none without it. */
    onBoard: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().testTag("sheet.tripDetails")) {
        Header(state.route.line, onClose, onShare.takeIf { state.sharedTrain != null })
        val hero = state.hero(formatter)
        val details = state.details(formatter)
        if (hero != null && details != null) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s4, bottom = 40.dp),
            ) {
                DepartureHeroCard(hero, Modifier.stagedEntrance(0))
                if (!details.isTrainCancelled) {
                    Facts(details, Modifier.padding(horizontal = TTSpace.s5, vertical = 14.dp).stagedEntrance(1))
                } else {
                    Spacer(Modifier.height(TTSpace.s3))
                }
                StopsCard(details, stopsOpen, onStopsToggled, onDirections, Modifier.stagedEntrance(2))
            }
            if (onBoard != null) {
                OnBoardRow(
                    myTrain = myTrain,
                    onBoard = onBoard,
                    onAdd = onAddToMyTrains,
                    onOpen = onOpenMyTrain,
                    modifier = Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s2, bottom = TTSpace.s5),
                )
            } else myTrain?.let {
                MyTrainButton(
                    control = it,
                    today = ServiceDay.containing(state.now),
                    tripDay = state.key.serviceDay,
                    onAdd = onAddToMyTrains,
                    onOpen = onOpenMyTrain,
                    modifier = Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s2, bottom = TTSpace.s5),
                )
            }
        }
    }
}

/**
 * The line's tile and its name in 26 sp bold, the close button at the end on the raised surface (D164 (b)), and the share
 * button 8 dp before it while the train can be shared (TT-291, D160; where it is gone nothing else moves).
 */
@Composable
private fun Header(line: Line?, onClose: () -> Unit, onShare: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().height(HEADER_HEIGHT).padding(horizontal = TTSpace.s5),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (line != null) {
            LineTile(line)
            Text(
                text = line.name,
                style = TTFont.lineName.copy(letterSpacing = (-0.6).sp),
                color = TTColor.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() }.testTag("trip.title"),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onShare != null) {
                val shareLabel = stringResource(R.string.button_share)
                TTButton(
                    feel = HapticMoment.PRESS,
                    onClick = onShare,
                    modifier = Modifier.size(TTSize.targetMin).testTag("trip.share").semantics { contentDescription = shareLabel },
                ) {
                    Box(Modifier.background(TTColor.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                        ShareGlyph(TTColor.ink, Modifier.size(TTSize.iconButtonGlyph))
                    }
                }
            }
            val label = stringResource(R.string.button_close)
            TTButton(
                feel = HapticMoment.PRESS,
                onClick = onClose,
                modifier = Modifier.size(TTSize.targetMin).testTag("trip.close").semantics { contentDescription = label },
            ) {
                Box(Modifier.background(TTColor.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                    CloseGlyph(TTColor.ink, Modifier.size(TTSize.iconButtonGlyph))
                }
            }
        }
    }
}

// The top card

/**
 * The top card (the iPhone's `DepartureHeroCard`): the kicker (a struck scheduled time, then "7:32 AM departs in"), the
 * 56 sp number with the express bolt, the status line or "Next train 7:58 AM", and "Platform" over its pill at the end.
 */
@Composable
internal fun DepartureHeroCard(hero: DepartureHero, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .sheetCard()
            .padding(horizontal = TTSpace.s5, vertical = 18.dp)
            .testTag("trip.departure"),
        horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
    ) {
        Column(Modifier.weight(1f)) {
            Text(kicker(hero), style = TTFont.headline.monospacedDigit(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.height(60.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
                Text(
                    text = number(hero.number),
                    style = TTFont.tripDisplay.copy(letterSpacing = (-1.8).sp).monospacedDigit(),
                    color = numberColor(hero),
                    maxLines = 1,
                    // The big number's own side bearing pulls it off the kicker's edge: back by 2 dp, as on the iPhone.
                    modifier = Modifier.graphicsLayer { translationX = -2.dp.toPx() },
                )
                if (hero.showsBolt) BoltGlyph(TTColor.accent, Modifier.size(30.dp))
            }
            val status = hero.status
            val next = hero.nextTrain
            if (status != null) {
                StatusLine(status.look, text = statusText(status), dot = 9.dp, style = TTFont.headline, modifier = Modifier.padding(top = TTSpace.s2))
            } else if (next != null) {
                Text(
                    nextTrainLine(next),
                    style = TTFont.headline.monospacedDigit(),
                    maxLines = 1,
                    modifier = Modifier.padding(top = TTSpace.s2),
                )
            }
        }
        if (hero.showsPlatform) {
            PlatformTag(
                number = hero.platform,
                size = 13f,
                pillSize = 22f,
                pulses = hero.pillPulses,
                isFilled = hero.isBoarding,
                stacked = true,
                metrics = PillMetrics.tripCard,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** The struck scheduled time (ink-tertiary, regular) and a space, then the line: its clock time in ink, the words grey. */
@Composable
private fun kicker(hero: DepartureHero): AnnotatedString {
    val line = when (val kind = hero.line) {
        DepartureHero.Line.DepartsIn -> stringResource(R.string.depart_line, hero.time)
        is DepartureHero.Line.DepartsAt -> when (val day = kind.day) {
            DepartureHero.AtDay.Today -> stringResource(R.string.depart_atLine)
            DepartureHero.AtDay.Tomorrow -> stringResource(R.string.depart_atLine_tomorrow)
            is DepartureHero.AtDay.Weekday -> stringResource(R.string.depart_atLine_day, day.name)
            is DepartureHero.AtDay.Date -> stringResource(R.string.depart_atLine_day, stringResource(R.string.alerts_when_date, day.weekday, day.day))
        }
        DepartureHero.Line.DepartsAtAfterStruck -> stringResource(R.string.depart_atLine_after)
        DepartureHero.Line.Time -> hero.time
        DepartureHero.Line.None -> ""
    }
    val ink = TTColor.ink
    val grey = TTColor.inkSecondary
    val struck = TTColor.inkTertiary
    val timeInk = if (hero.runsLate) TTColor.delayInk else ink
    return buildAnnotatedString {
        hero.struck?.let {
            withStyle(SpanStyle(color = struck, textDecoration = TextDecoration.LineThrough, fontWeight = FontWeight.Normal)) { append(it) }
            if (line.isNotEmpty()) append(" ")
        }
        val at = line.indexOf(hero.time)
        withStyle(SpanStyle(color = grey)) {
            if (at < 0) {
                append(line)
            } else {
                append(line.substring(0, at))
                withStyle(SpanStyle(color = timeInk)) { append(hero.time) }
                append(line.substring(at + hero.time.length))
            }
        }
    }
}

@Composable
private fun number(number: DepartureHero.Number): String = when (number) {
    is DepartureHero.Number.Minutes -> number.text
    DepartureHero.Number.Departing -> stringResource(R.string.schedule_departing)
    is DepartureHero.Number.Clock -> number.time
    DepartureHero.Number.Departed -> stringResource(R.string.trip_departed)
    is DepartureHero.Number.Cancelled -> number.status.text
}

/** Ink while it counts; the late clock time in delay-ink; grey "Departed"; red "Cancelled" and "Stop skipped". */
@Composable
private fun numberColor(hero: DepartureHero): Color = when (hero.state) {
    DepartureHero.State.DEPARTED -> TTColor.inkSecondary
    DepartureHero.State.CANCELLED -> TTColor.cancelInk
    DepartureHero.State.RUNNING -> if (!hero.showsCountdown && hero.runsLate) TTColor.delayInk else TTColor.ink
}

@Composable
private fun statusText(status: DepartureHero.Status): String = when (status) {
    is DepartureHero.Status.Plain -> status.look.text
    is DepartureHero.Status.Late -> stringResource(R.string.onboard_late, TimeFormatter.duration(status.minutes))
    DepartureHero.Status.BoardingNow -> stringResource(R.string.trip_boarding_now)
}

/** "Next train 8:51 AM": the words grey, the time in ink. */
@Composable
private fun nextTrainLine(time: String): AnnotatedString {
    val text = stringResource(R.string.trip_next_train, time)
    val at = text.indexOf(time)
    val ink = TTColor.ink
    return buildAnnotatedString {
        withStyle(SpanStyle(color = TTColor.inkSecondary)) {
            if (at < 0) {
                append(text)
            } else {
                append(text.substring(0, at))
                withStyle(SpanStyle(color = ink)) { append(time) }
                append(text.substring(at + time.length))
            }
        }
    }
}

// The fact lines

/**
 * Two grey 13 sp lines between the cards, nothing boxed: the accent bolt and "Express" on an express train, then GO's
 * bikes word (D143) 16 dp after it; then the accessible coach. The first line goes when it has neither.
 */
@Composable
private fun Facts(details: TripDetails, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val bikes = details.bikes
        if (details.isExpress || bikes != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(TTSpace.s4), verticalAlignment = Alignment.CenterVertically) {
                if (details.isExpress) {
                    Fact(stringResource(R.string.tag_express), TTColor.accent, Modifier.testTag("trip.express")) { tint ->
                        BoltGlyph(tint, Modifier.size(13.dp))
                    }
                }
                if (bikes != null) {
                    val words = stringResource(if (bikes == Trip.Bikes.ALLOWED) R.string.trip_bikes_allowed else R.string.trip_no_bikes)
                    Fact(words, TTColor.inkSecondary, Modifier.testTag("trip.bikes")) { tint ->
                        BicycleGlyph(tint, struck = bikes == Trip.Bikes.NOT_ALLOWED, modifier = Modifier.size(FACT_GLYPH))
                    }
                }
            }
        }
        Fact(stringResource(R.string.trip_accessible_coach), TTColor.inkSecondary) { tint ->
            WheelchairGlyph(tint, Modifier.size(14.dp))
        }
    }
}

@Composable
private fun Fact(words: String, tint: Color, modifier: Modifier = Modifier, glyph: @Composable (Color) -> Unit) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(TTSpace.s2), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(FACT_GLYPH), contentAlignment = Alignment.Center) { glyph(tint) }
        Text(words, style = TTFont.caption, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// The stops card

/**
 * The grey ride line, then every station on one rail: the origin with the Directions button after its name, the skipped
 * stretches with the bolt on the rail, the fold from six stations, your stop with the pin. Times at the end, a late one
 * in delay-ink over the scheduled one struck.
 */
@Composable
private fun StopsCard(
    details: TripDetails,
    startsOpen: Boolean,
    onStopsToggled: (open: Boolean, stops: Int) -> Unit,
    onDirections: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(startsOpen) }
    val plays = LocalPlaysLaunchMotion.current
    val shown = details.rows(open).associateBy { it.key }
    Column(
        modifier
            .fillMaxWidth()
            .sheetCard()
            .padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s4, bottom = TTSpace.s2),
    ) {
        Text(
            details.rideLine,
            style = TTFont.caption.monospacedDigit(),
            color = TTColor.inkSecondary,
            modifier = Modifier.padding(bottom = 2.dp),
        )
        // Every row the open list has, in its order; the folded list is a part of it, so the fold only shows and hides rows.
        details.rows(open = true).forEach { full ->
            val row = shown[full.key]
            AnimatedVisibility(
                visible = row != null,
                enter = if (plays) fadeIn(LaunchMotion.easeOut(0.15)) + expandVertically(GROW.spec<IntSize>()) else fadeIn(tween(0)),
                exit = if (plays) fadeOut(tween(120)) + shrinkVertically(GROW.spec<IntSize>()) else fadeOut(tween(0)),
            ) {
                when (val drawn = row ?: full) {
                    is TripDetails.Row.StopRow -> StopRow(drawn.stop, drawn.index, details, onDirections)
                    is TripDetails.Row.SkipRow -> SkipRow(drawn.skip)
                    is TripDetails.Row.Fold -> FoldRow(drawn) {
                        val opens = !open
                        onStopsToggled(opens, details.stops.size)
                        open = opens
                    }
                }
            }
        }
    }
}

@Composable
private fun StopRow(stop: TripDetails.Stop, index: Int, details: TripDetails, onDirections: () -> Unit) {
    val isFirst = index == 0
    val isLast = index == details.stops.lastIndex
    val isTall = stop.lacksStepFree || (stop.time.scheduled != null && !details.isTrainCancelled)
    val height = when {
        isFirst -> 56.dp
        isTall -> 56.dp
        else -> STOP_ROW
    }
    Row(
        Modifier.fillMaxWidth().height(height).testTag("trip.stop.${stop.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
    ) {
        Box(Modifier.width(MARKER_COLUMN).fillMaxHeight().rail(top = !isFirst, bottom = !isLast), contentAlignment = Alignment.Center) {
            StopMarker(stop, isFirst, isLast)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
                Text(
                    stop.name,
                    style = (if (stop.isEnd) TTFont.headline else TTFont.body).copy(letterSpacing = (-0.4).sp),
                    color = nameInk(stop, details),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isFirst && details.showsDirections) DirectionsButton(onDirections)
            }
            if (stop.lacksStepFree) {
                Text(stringResource(R.string.trip_no_step_free), style = TTFont.caption, color = TTColor.inkSecondary, maxLines = 1)
            }
        }
        StopTime(stop, details)
    }
}

@Composable
private fun nameInk(stop: TripDetails.Stop, details: TripDetails): Color = when {
    stop.isSkipped || details.isTrainCancelled -> TTColor.inkTertiary
    details.hasDeparted -> TTColor.inkSecondary
    else -> TTColor.ink
}

/** The time; late, the expected one in delay-ink over the scheduled one struck. Cancelled or skipped: struck grey. */
@Composable
private fun StopTime(stop: TripDetails.Stop, details: TripDetails) {
    val isStruck = stop.isSkipped || details.isTrainCancelled
    val ink = when {
        isStruck -> TTColor.inkTertiary
        details.hasDeparted -> TTColor.inkSecondary
        stop.time.isLate -> TTColor.delayInk
        else -> TTColor.ink
    }
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            stop.time.value,
            style = (if (stop.isEnd) TTFont.headline else TTFont.body).copy(
                letterSpacing = (-0.4).sp,
                textDecoration = if (isStruck) TextDecoration.LineThrough else null,
            ).monospacedDigit(),
            color = ink,
            maxLines = 1,
        )
        val scheduled = stop.time.scheduled
        if (scheduled != null && !isStruck) {
            Text(
                scheduled,
                style = TTFont.caption.copy(textDecoration = TextDecoration.LineThrough).monospacedDigit(),
                color = TTColor.inkTertiary,
                maxLines = 1,
            )
        }
    }
}

/** The origin ring, a dot with a surface halo over the rail, the destination pin; a skipped stop is a cross on a disc. */
@Composable
private fun StopMarker(stop: TripDetails.Stop, isFirst: Boolean, isLast: Boolean) {
    val surface = TTColor.surface
    when {
        stop.isSkipped -> Box(Modifier.size(MARKER_COLUMN).background(surface, CircleShape), contentAlignment = Alignment.Center) {
            CloseGlyph(TTColor.cancelInk, Modifier.size(14.dp))
        }
        isFirst -> {
            val ring = TTColor.inkSecondary
            Canvas(Modifier.size(12.dp + 6.dp)) {
                drawCircle(surface)
                val stroke = 2.5.dp.toPx()
                drawCircle(ring, radius = (12.dp.toPx() - stroke) / 2, style = Stroke(stroke))
            }
        }
        isLast -> {
            val pin = TTColor.accent
            Canvas(Modifier.size(20.dp)) {
                drawCircle(surface, radius = size.minDimension / 2 - 3.dp.toPx())
                drawPath(pinPath(Offset.Zero, size.width / 24), pin)
            }
        }
        else -> {
            val dot = TTColor.controlBorder
            Canvas(Modifier.size(8.dp + 6.dp)) {
                drawCircle(surface)
                drawCircle(dot, radius = 4.dp.toPx())
            }
        }
    }
}

/** "Skips 4 stations": a 36 dp row with the accent rail and the bolt on a surface disc. */
@Composable
private fun SkipRow(skip: TripDetails.Skip) {
    Row(
        Modifier.fillMaxWidth().height(36.dp).testTag("trip.skips"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
    ) {
        Box(Modifier.width(MARKER_COLUMN).fillMaxHeight().rail(top = true, bottom = true, style = RailStyle.ACCENT), contentAlignment = Alignment.Center) {
            SkipDisc()
        }
        val words = if (skip.count == 1) stringResource(R.string.trip_skips_one) else stringResource(R.string.trip_skips, skip.count)
        Text(words, style = TTFont.caption, color = TTColor.inkSecondary, maxLines = 1)
    }
}

@Composable
private fun SkipDisc() {
    Box(Modifier.size(20.dp).background(TTColor.surface, CircleShape), contentAlignment = Alignment.Center) {
        BoltGlyph(TTColor.accent, Modifier.size(12.dp))
    }
}

/**
 * "3 more stops" with a chevron, or "Hide stops" with it turned up: a tap opens or folds the list (Tick and
 * `trip_stops_toggled` from the model, so the button plays no feel of its own). A skipped stretch inside the fold puts its
 * bolt on this row.
 */
@Composable
private fun FoldRow(fold: TripDetails.Row.Fold, onToggle: () -> Unit) {
    val turn by animateFloatAsState(
        targetValue = if (fold.isOpen) 180f else 0f,
        animationSpec = if (LocalPlaysLaunchMotion.current) GROW.spec() else tween(0),
        label = "chevron",
    )
    TTButton(feel = null, onClick = onToggle, pressScale = 1f, modifier = Modifier.fillMaxWidth().height(STOP_ROW).testTag("trip.stopsBetween")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s3)) {
            Box(Modifier.width(MARKER_COLUMN).fillMaxHeight().rail(top = true, bottom = true, style = RailStyle.DASHED), contentAlignment = Alignment.Center) {
                if (fold.hasSkip) SkipDisc()
            }
            val words = if (fold.isOpen) stringResource(R.string.trip_hide_stops) else stringResource(R.string.trip_more_stops, fold.hidden)
            Text(
                words,
                style = TTFont.body.copy(letterSpacing = (-0.4).sp),
                color = TTColor.inkSecondary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            ChevronGlyph(TTColor.inkTertiary, Modifier.size(14.dp).graphicsLayer { rotationZ = turn })
        }
    }
}

/** Directions to the departure station (TT-188, D64): a 32 dp accent-tinted round button 8 dp after its name. */
@Composable
private fun DirectionsButton(onClick: () -> Unit) {
    val label = stringResource(R.string.button_directions)
    TTButton(
        feel = HapticMoment.PRESS,
        onClick = onClick,
        modifier = Modifier.size(32.dp).testTag("trip.directions").semantics { contentDescription = label },
    ) {
        Box(Modifier.background(TTColor.accent.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
            DirectionsGlyph(TTColor.accent, Modifier.size(17.dp))
        }
    }
}

// The rail

private enum class RailStyle { PLAIN, ACCENT, DASHED }

/** The 2 dp rail down the marker column, from the row's middle up and down: grey, accent along a skip, dashed along the fold. */
@Composable
private fun Modifier.rail(top: Boolean, bottom: Boolean, style: RailStyle = RailStyle.PLAIN): Modifier {
    val colour = if (style == RailStyle.ACCENT) TTColor.accent else TTColor.controlBorder.copy(alpha = 0.38f)
    return drawBehind {
        val x = size.width / 2
        val width = RAIL_WIDTH.toPx()
        val effect = if (style == RailStyle.DASHED) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())) else null
        if (top) drawLine(colour, Offset(x, 0f), Offset(x, size.height / 2), width, StrokeCap.Butt, effect)
        if (bottom) drawLine(colour, Offset(x, size.height / 2), Offset(x, size.height), width, StrokeCap.Butt, effect)
    }
}

// Card surface and entrance

/** The canvas's sheet card (the iPhone's `ttSheetCard`): the surface with 26 dp corners, a 1 dp shadow in light, a hairline edge in dark. */
@Composable
private fun Modifier.sheetCard(): Modifier {
    val shape = RoundedCornerShape(TTRadius.xl)
    val edged = if (LocalTTDark.current) {
        border(0.5.dp, Color.White.copy(alpha = 0.08f), shape)
    } else {
        dropShadow(shape, Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.06f), offset = DpOffset(0.dp, 1.dp)))
    }
    return edged.background(TTColor.surface, shape)
}

/**
 * One beat of the sheet's staged entrance (the iPhone's `stagedEntrance`, TT-167, D65): the content rides 12 dp down
 * into place on `TTMotion.card` and fades in over 0.15 s, `TTMotion.stopDelay(beat)` after the sheet shows. Once per
 * appearance; at rest where nothing moves (screenshot tests).
 */
@Composable
private fun Modifier.stagedEntrance(beat: Int): Modifier {
    if (!LocalPlaysLaunchMotion.current) return this
    val fade = remember { Animatable(0f) }
    val rise = remember { Animatable(0f) }
    val lift = with(LocalDensity.current) { ENTRANCE_RISE.toPx() }
    LaunchedEffect(Unit) {
        delay(stopDelayMs(beat))
        launch { fade.animateTo(1f, LaunchMotion.easeOut(0.15)) }
        rise.animateTo(1f, CARD.spec())
    }
    return graphicsLayer {
        alpha = fade.value
        translationY = -lift * (1 - rise.value)
    }
}

/** When a beat starts: 24 ms apart, from the ninth on with the eighth (the iPhone's `TTMotion.stopDelay`). */
internal fun stopDelayMs(index: Int): Long = 24L * index.coerceIn(0, 8)

// Glyphs, the app's own (D164 (e))

/** `chevron.down`, semibold. */
@Composable
private fun ChevronGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.18f, h * 0.36f)
            lineTo(w * 0.5f, h * 0.68f)
            lineTo(w * 0.82f, h * 0.36f)
        }
        drawPath(path, tint, style = Stroke(w * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** `arrow.triangle.turn.up.right.diamond.fill`: a rounded diamond with the turn arrow cut out of it. */
@Composable
private fun DirectionsGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val w = size.width
        fun p(x: Float, y: Float) = Offset(w * x / 24f, size.height * y / 24f)
        val diamond = Path().apply {
            moveTo(p(12f, 1.5f).x, p(12f, 1.5f).y)
            lineTo(p(22.5f, 12f).x, p(22.5f, 12f).y)
            lineTo(p(12f, 22.5f).x, p(12f, 22.5f).y)
            lineTo(p(1.5f, 12f).x, p(1.5f, 12f).y)
            close()
        }
        drawPath(diamond, tint, style = Stroke(w * 0.08f, join = StrokeJoin.Round))
        drawPath(diamond, tint)
        val arrow = Path().apply {
            moveTo(p(8.5f, 16f).x, p(8.5f, 16f).y)
            lineTo(p(8.5f, 12.5f).x, p(8.5f, 12.5f).y)
            quadraticTo(p(8.5f, 10.5f).x, p(8.5f, 10.5f).y, p(10.5f, 10.5f).x, p(10.5f, 10.5f).y)
            lineTo(p(15f, 10.5f).x, p(15f, 10.5f).y)
            moveTo(p(12.8f, 8f).x, p(12.8f, 8f).y)
            lineTo(p(15.3f, 10.5f).x, p(15.3f, 10.5f).y)
            lineTo(p(12.8f, 13f).x, p(12.8f, 13f).y)
        }
        drawPath(arrow, Color.Black, style = Stroke(w * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Clear)
    }
}

/** `bicycle`, medium; with [struck] a bar at −45° haloed in the canvas colour so it cuts the glyph ("No bikes", D143). */
@Composable
private fun BicycleGlyph(tint: Color, struck: Boolean, modifier: Modifier = Modifier) {
    val halo = TTColor.canvas
    Canvas(modifier) {
        val u = size.width / 24f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        val line = Stroke(1.7f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(tint, radius = 4f * u, center = p(5.5f, 15.5f), style = line)
        drawCircle(tint, radius = 4f * u, center = p(18.5f, 15.5f), style = line)
        val frame = Path().apply {
            moveTo(p(5.5f, 15.5f).x, p(5.5f, 15.5f).y)
            lineTo(p(9f, 8.5f).x, p(9f, 8.5f).y)
            lineTo(p(12f, 15.5f).x, p(12f, 15.5f).y)
            close()
            moveTo(p(9f, 8.5f).x, p(9f, 8.5f).y)
            lineTo(p(16f, 8.5f).x, p(16f, 8.5f).y)
            lineTo(p(12f, 15.5f).x, p(12f, 15.5f).y)
            moveTo(p(16f, 8.5f).x, p(16f, 8.5f).y)
            lineTo(p(18.5f, 15.5f).x, p(18.5f, 15.5f).y)
            moveTo(p(7.5f, 6.5f).x, p(7.5f, 6.5f).y)
            lineTo(p(10.5f, 6.5f).x, p(10.5f, 6.5f).y)
            moveTo(p(15f, 6f).x, p(15f, 6f).y)
            lineTo(p(17.5f, 6f).x, p(17.5f, 6f).y)
            moveTo(p(16f, 8.5f).x, p(16f, 8.5f).y)
            lineTo(p(15.6f, 6f).x, p(15.6f, 6f).y)
        }
        drawPath(frame, tint, style = line)
        if (struck) {
            rotate(-45f) {
                val c = center
                drawLine(halo, Offset(c.x - size.width / 2 - 3.5.dp.toPx(), c.y), Offset(c.x + size.width / 2 + 3.5.dp.toPx(), c.y), 4.5.dp.toPx(), StrokeCap.Round)
                drawLine(tint, Offset(c.x - size.width / 2 - 2.dp.toPx(), c.y), Offset(c.x + size.width / 2 + 2.dp.toPx(), c.y), 1.5.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

/** `figure.roll`, medium: the accessible coach. */
@Composable
private fun WheelchairGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.width / 24f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        val line = Stroke(2.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(tint, radius = 2.4f * u, center = p(10.5f, 3.6f))
        val body = Path().apply {
            moveTo(p(10f, 8f).x, p(10f, 8f).y)
            lineTo(p(10f, 13.5f).x, p(10f, 13.5f).y)
            lineTo(p(16f, 13.5f).x, p(16f, 13.5f).y)
            lineTo(p(18.5f, 20f).x, p(18.5f, 20f).y)
            lineTo(p(20.5f, 19.3f).x, p(20.5f, 19.3f).y)
            moveTo(p(10f, 10.5f).x, p(10f, 10.5f).y)
            lineTo(p(14.5f, 10.5f).x, p(14.5f, 10.5f).y)
        }
        drawPath(body, tint, style = line)
        val wheel = Path().apply {
            addArc(androidx.compose.ui.geometry.Rect(p(3f, 9.5f), androidx.compose.ui.geometry.Size(12.5f * u, 12.5f * u)), 200f, 250f)
        }
        drawPath(wheel, tint, style = line)
    }
}

private val HEADER_HEIGHT = 44.dp
private val STOP_ROW = 44.dp
private val MARKER_COLUMN = 20.dp
private val RAIL_WIDTH = 2.dp
private val FACT_GLYPH = 16.dp
private val ENTRANCE_RISE = 12.dp

/** `TTMotion.card`: the page's beats riding into place. */
private val CARD = LaunchMotion.Spring(0.42, 0.72)

/** `TTMotion.grow`: the fold opening and closing. */
private val GROW = LaunchMotion.Spring(0.45, 0.60)
