package ca.traintimes.app.schedule

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import ca.traintimes.app.R
import ca.traintimes.app.alerts.AlertBellModel
import ca.traintimes.app.alerts.rememberCardBells
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.schedule.TimelineMetrics
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Everything under the day strip (TT-115, TT-304): the timeline in a full-height scroll, or the loading skeleton, a day
 * with no direct trains, two stations with no direct connection, or a timetable that could not download. The scroll
 * goes where the view model asks (Now about 5 min below the top on Today, the first train on another day), a jump or a
 * glide; a frame that comes 250 ms late during the open's arrival or a scroll by hand is reported (TT-293, D156).
 */
@Composable
internal fun ScheduleBody(
    model: ScheduleViewModel,
    state: ScheduleViewModel.State,
    formatter: TimeFormatter,
    modifier: Modifier = Modifier,
    bells: AlertBellModel? = null,
    /** How many times each train's bell was pointed at (the first train strip's "Pick my train", TT-311). */
    bellHint: (TripKey) -> Int = { 0 },
) {
    val scroll = rememberScrollState()
    val plays = LocalPlaysLaunchMotion.current
    val density = LocalDensity.current
    val latest by rememberUpdatedState(state)

    // A scroll request is played once: back from the My trains tab the timeline keeps its place (TT-306).
    var playedScroll by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(state.cues.scroll) {
        if (state.cues.scroll == 0 || state.cues.scroll == playedScroll) return@LaunchedEffect
        playedScroll = state.cues.scroll
        // Two frames, so the new trains are laid out and the scroll knows its length.
        withFrameNanos {}
        withFrameNanos {}
        val target = with(density) { latest.opening.dp.roundToPx() }
        if (!plays || latest.cues.scrollJumps) scroll.scrollTo(target) else scroll.animateScrollTo(target, LaunchMotion.Spring(0.5, 0.86).spec())
    }
    HitchWatch(model, state.isArriving, scroll, plays)

    val content = state.content
    Box(modifier.fillMaxSize()) {
        when (content) {
            ScheduleViewModel.Content.Timeline -> Column(Modifier.fillMaxSize().verticalScroll(scroll).testTag("schedule.timeline")) {
                val cards = remember(state, formatter) { state.cards(formatter) }
                // Cards waiting for another day's trains take no taps and show nothing (D61).
                // The bells (TT-306): none on a cancelled train.
                val route = state.route
                val trips = remember(state.departures) { state.departures.associate { it.id to it.trip } }
                val bell = bells?.let { rememberCardBells(it, formatter) { trip -> "schedule.bell.${trip.key.tripId}" } }
                ScheduleTimeline(
                    state = state,
                    cards = if (state.awaitsNewTrains) emptyList() else cards,
                    formatter = formatter,
                    onOpen = model::openTrip,
                    bell = { card ->
                        if (bell == null || route == null || card.isCancelled) null else trips[card.id]?.let { bell(it, route).copy(hint = bellHint(card.id)) }
                    },
                )
                Spacer(Modifier.navigationBarsPadding().height(TTSpace.s5))
            }
            ScheduleViewModel.Content.Loading -> LoadingTimeline(state, formatter)
            is ScheduleViewModel.Content.NoTrains -> NoTrains(state, content, onShowDay = model::showNextDayWithTrains)
            ScheduleViewModel.Content.NoConnection -> {
                val uri = LocalUriHandler.current
                EmptyStateCard(
                    glyph = { WarningGlyph(TTColor.inkSecondary, it) },
                    title = stringResource(R.string.schedule_no_connection_title),
                    message = stringResource(R.string.schedule_no_connection_body),
                    action = stringResource(R.string.schedule_no_connection_action),
                    feel = HapticMoment.PRESS,
                    onAction = { openTripPlanner(uri) },
                    modifier = Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s3),
                )
            }
            ScheduleViewModel.Content.Failed -> EmptyStateCard(
                glyph = { WifiGlyph(TTColor.inkSecondary, it, exclaims = true) },
                title = stringResource(R.string.timetable_failed_title),
                message = stringResource(R.string.timetable_failed_body),
                action = stringResource(R.string.button_try_again),
                feel = HapticMoment.PRESS,
                onAction = model::retry,
                modifier = Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s3).testTag("schedule.failed"),
            )
        }
    }
}

/** Frame gaps of 250 ms or more while the open's arrival plays or the rider drags the timeline (TT-293, D156). */
@Composable
private fun HitchWatch(model: ScheduleViewModel, isArriving: Boolean, scroll: ScrollState, plays: Boolean) {
    val dragged by scroll.interactionSource.collectIsDraggedAsState()
    val watching = plays && (isArriving || dragged)
    LaunchedEffect(watching) {
        if (!watching) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { it }
            model.frameGap((frame - last) / 1_000_000, scrolling = dragged)
            last = frame
        }
    }
}

/**
 * The status row under the day strip (D49): only while the timetable loads, live status is stale, or Schedule is
 * offline; a live or timetable-only day says nothing.
 */
@Composable
internal fun FreshnessLine(row: ScheduleViewModel.StatusRow, formatter: TimeFormatter, modifier: Modifier = Modifier) {
    val text = when (row) {
        ScheduleViewModel.StatusRow.Loading -> stringResource(R.string.freshness_loading)
        is ScheduleViewModel.StatusRow.Stale -> stringResource(R.string.freshness_stale, formatter.time(row.lastReported))
        is ScheduleViewModel.StatusRow.Offline ->
            row.lastUpdated?.let { stringResource(R.string.freshness_offline, formatter.time(it)) } ?: stringResource(R.string.schedule_offline)
    }
    Row(modifier.testTag("schedule.freshness"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s1)) {
        if (row is ScheduleViewModel.StatusRow.Offline) WifiGlyph(TTColor.inkSecondary, Modifier.size(TTSize.iconSM), slashed = true)
        Text(text, style = TTFont.footnote.copy(fontFeatureSettings = "tnum"), color = TTColor.inkSecondary, maxLines = 1)
    }
}

/** "No direct trains on Sunday" with "Show Monday", and the trip planner footnote. */
@Composable
private fun NoTrains(state: ScheduleViewModel.State, content: ScheduleViewModel.Content.NoTrains, onShowDay: () -> Unit) {
    val route = state.route ?: return
    Column(
        Modifier.fillMaxWidth().padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s6).testTag("schedule.noTrains"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TTSpace.s3),
    ) {
        EmptyStateCard(
            glyph = { CalendarGlyph(TTColor.inkSecondary, it) },
            title = stringResource(R.string.schedule_no_trains_title, content.day.weekdayName),
            message = stringResource(R.string.schedule_no_trains_body, route.from.name, route.to.name, content.day.shortLabel),
            action = content.nextDay?.let { stringResource(R.string.schedule_no_trains_show_day, it.weekdayName) },
            // "Show Monday" ticks as a day tap.
            feel = null,
            onAction = onShowDay,
        )
        Text(
            stringResource(R.string.schedule_no_trains_footnote),
            style = TTFont.footnote,
            color = TTColor.inkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = TTSpace.s3),
        )
    }
}

/**
 * A card with an icon, a title, a line and an optional text action (the iPhone's `EmptyStateCard`): a 30 dp glyph in
 * ink-secondary, the title in headline, the line in subhead, all centred.
 */
@Composable
internal fun EmptyStateCard(
    glyph: @Composable (Modifier) -> Unit,
    title: String,
    message: String,
    action: String?,
    feel: HapticMoment?,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .cardSurface()
            .padding(horizontal = TTSpace.s4, vertical = TTSpace.s8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TTSpace.s2),
    ) {
        glyph(Modifier.padding(bottom = TTSpace.s2).size(TTSize.iconMD + TTSpace.s2))
        Text(title, style = TTFont.headline, color = TTColor.ink, textAlign = TextAlign.Center)
        Text(message, style = TTFont.subhead, color = TTColor.inkSecondary, textAlign = TextAlign.Center)
        action?.let { label ->
            TTButton(feel = feel, onClick = onAction, modifier = Modifier.height(TTSize.targetMin).testTag("emptyState.action")) {
                Box(contentAlignment = Alignment.Center) {
                    Text(label, style = TTFont.body, color = TTColor.accent, modifier = Modifier.padding(horizontal = TTSpace.s2))
                }
            }
        }
    }
}

/** The card surface: a 18 dp radius, the 1 dp shadow in light. */
@Composable
private fun Modifier.cardSurface(): Modifier {
    val shape = RoundedCornerShape(TTRadius.lg)
    val shadow = if (LocalTTDark.current) this else dropShadow(shape, Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.06f), offset = DpOffset(0.dp, 1.dp)))
    return shadow.background(TTColor.surface, shape)
}

/**
 * The timeline while the first timetable loads (the iPhone's `ScheduleLoadingTimeline`, TT-115): the rail, gridlines
 * every 15 min, Now 5 min below the top and three skeleton cards that pulse gently.
 */
@Composable
private fun LoadingTimeline(state: ScheduleViewModel.State, formatter: TimeFormatter) {
    val plays = LocalPlaysLaunchMotion.current
    val pulse = if (plays) {
        val transition = rememberInfiniteTransition(label = "skeleton")
        val value by transition.animateFloat(1f, 0.6f, infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "dim")
        value
    } else {
        1f
    }
    val now = state.now
    val nowY = TimelineMetrics.NOW_OFFSET_FROM_TOP_MINUTES * TimelineMetrics.POINTS_PER_MINUTE
    val step = TimelineMetrics.GRIDLINE_EVERY_MINUTES * 60L
    val top = now.plusSeconds(-TimelineMetrics.NOW_OFFSET_FROM_TOP_MINUTES * 60.0)
    val first = ceil(top.epochSeconds.toDouble() / step).toLong() * step
    val gridlines = generateSequence(first) { it + step }
        .map { kotlin.time.Instant.fromEpochSeconds(it) }
        .map { it to nowY + it.secondsSince(now) / 60 * TimelineMetrics.POINTS_PER_MINUTE }
        .takeWhile { it.second <= LOADING_HEIGHT }
        .toList()
    val hairline = TTColor.hairline
    val accent = TTColor.accent
    val surface = TTColor.surface
    Box(Modifier.fillMaxWidth().height(LOADING_HEIGHT.dp).testTag("schedule.loading")) {
        Canvas(Modifier.matchParentSize()) {
            val railX = RAIL_X.toPx()
            val line = RAIL_WIDTH.toPx()
            val right = size.width - TTSpace.s5.toPx()
            for ((_, y) in gridlines) drawLine(hairline, Offset(railX, y.dp.toPx()), Offset(right, y.dp.toPx()), 1.dp.toPx())
            drawLine(hairline, Offset(railX, 0f), Offset(railX, size.height), line)
            drawLine(accent, Offset(railX, nowY.dp.toPx()), Offset(right, nowY.dp.toPx()), line)
            for (y in SKELETON_MARKERS) {
                val from = railX + 6.dp.toPx()
                drawLine(hairline, Offset(from, y.dp.toPx()), Offset(from + TimelineMetrics.CONNECTOR_LENGTH.dp.toPx(), y.dp.toPx()), line)
            }
        }
        for ((time, y) in gridlines) {
            if (abs(nowY - y) <= TimelineMetrics.PILL_LABEL_HIDE_DISTANCE) continue
            Box(Modifier.width(LABEL_COLUMN).height(24.dp).offset(y = y.dp - 12.dp), contentAlignment = Alignment.CenterEnd) {
                Text(formatter.railTime(time), style = TTFont.footnote.copy(fontFeatureSettings = "tnum"), color = TTColor.inkSecondary, maxLines = 1)
            }
        }
        SKELETON_MARKERS.forEachIndexed { index, y ->
            SkeletonCard(
                isNext = index == 0,
                modifier = Modifier.padding(start = CARD_X, end = TTSpace.s5).offset(y = (y - SKELETON_ANCHOR).dp).graphicsLayer { alpha = pulse },
            )
        }
        Canvas(Modifier.matchParentSize()) {
            val railX = RAIL_X.toPx()
            val line = RAIL_WIDTH.toPx()
            for (y in SKELETON_MARKERS) {
                val center = Offset(railX, y.dp.toPx())
                drawCircle(surface, 6.dp.toPx(), center)
                drawCircle(hairline, 6.dp.toPx() - line / 2, center, style = Stroke(line))
            }
            drawCircle(accent, 5.dp.toPx(), Offset(railX, nowY.dp.toPx()))
        }
        Box(Modifier.width(LABEL_COLUMN).height(24.dp).offset(y = nowY.dp - 12.dp), contentAlignment = Alignment.CenterEnd) {
            Text(stringResource(R.string.button_now), style = TTFont.footnote.copy(fontWeight = FontWeight.SemiBold), color = TTColor.accent, maxLines = 1)
        }
    }
}

/** A timeline card while the first timetable loads: the time, the arrival, the badge row as raised bars. */
@Composable
private fun SkeletonCard(isNext: Boolean, modifier: Modifier) {
    @Composable
    fun bar(width: Dp, height: Dp) = Box(Modifier.size(width, height).background(TTColor.surfaceRaised, RoundedCornerShape(TTRadius.sm)))
    Column(modifier.fillMaxWidth().cardSurface().padding(TTSpace.s4), verticalArrangement = Arrangement.spacedBy(TTSpace.s1)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = TTSpace.s1)) { bar(if (isNext) 150.dp else 130.dp, if (isNext) TTSpace.s8 else 30.dp) }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
                bar(96.dp, TTSpace.s3)
                bar(70.dp, 18.dp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
            Box(Modifier.size(90.dp, TTSpace.s6).background(TTColor.surfaceRaised, CircleShape))
            bar(70.dp, TTSpace.s3)
        }
    }
}

/** The calendar (the iPhone's `calendar` symbol): a rounded page with its top band and two rings. */
@Composable
private fun CalendarGlyph(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val stroke = w * 0.075f
        val top = w * 0.14f
        drawRoundRect(tint, Offset(stroke / 2, top), Size(w - stroke, w - top - stroke / 2), CornerRadius(w * 0.16f), style = Stroke(stroke))
        drawLine(tint, Offset(stroke, w * 0.36f), Offset(w - stroke, w * 0.36f), stroke)
        drawLine(tint, Offset(w * 0.3f, stroke / 2), Offset(w * 0.3f, top + w * 0.08f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.7f, stroke / 2), Offset(w * 0.7f, top + w * 0.08f), stroke, StrokeCap.Round)
    }
}

/**
 * The wifi arcs (the iPhone's `wifi.slash` and `wifi.exclamationmark`): three arcs and a dot, crossed out for offline or
 * with an exclamation mark beside them when the timetable could not download.
 */
@Composable
private fun WifiGlyph(tint: Color, modifier: Modifier, slashed: Boolean = false, exclaims: Boolean = false) {
    Canvas(modifier) {
        val w = size.width
        val stroke = w * 0.085f
        val arcsWidth = if (exclaims) w * 0.8f else w
        val center = Offset(arcsWidth / 2, w * 0.82f)
        for (radius in listOf(0.18f, 0.36f, 0.54f)) {
            val r = arcsWidth * radius
            drawArc(tint, 225f, 90f, false, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r), style = Stroke(stroke, cap = StrokeCap.Round))
        }
        drawCircle(tint, stroke * 0.8f, center)
        if (slashed) drawLine(tint, Offset(w * 0.12f, w * 0.12f), Offset(w * 0.88f, w * 0.88f), stroke, StrokeCap.Round)
        if (exclaims) {
            drawLine(tint, Offset(w * 0.94f, w * 0.3f), Offset(w * 0.94f, w * 0.62f), stroke, StrokeCap.Round)
            drawCircle(tint, stroke * 0.7f, Offset(w * 0.94f, w * 0.8f))
        }
    }
}

private const val TRIP_PLANNER = "https://www.gotransit.com/en/plan-your-trip"
private const val LOADING_HEIGHT = 560.0
private val SKELETON_MARKERS = listOf(112.0, 296.0, 457.0)
private const val SKELETON_ANCHOR = 34.0

/** The official GO trip planner, in the phone's browser; a phone with none leaves the tap as it is. */
private fun openTripPlanner(uri: androidx.compose.ui.platform.UriHandler) {
    try {
        uri.openUri(TRIP_PLANNER)
    } catch (_: IllegalArgumentException) {
        // No app opens web links.
    }
}
