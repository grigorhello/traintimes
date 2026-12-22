package ca.traintimes.app.schedule

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import ca.traintimes.app.R
import ca.traintimes.app.alerts.BellFace
import ca.traintimes.app.design.AlertBellButton
import ca.traintimes.app.design.CascadeMotion
import ca.traintimes.app.design.DeparturePlay
import ca.traintimes.app.design.ExpressBolt
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.NowPulse
import ca.traintimes.app.design.PlatformTag
import ca.traintimes.app.design.ScheduleCurves
import ca.traintimes.app.design.StatusLine
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TripStatus
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.schedule.TimelineLayout
import ca.traintimes.shared.schedule.TimelineMetrics

/**
 * Where the timeline's motion stands, from the frame clock (the iPhone's `ScheduleMotionClock`): the start of the cards'
 * cascade, of the Now line's play and of a departure's play. Only the moving parts read [time], in their draw or layer
 * blocks, so a frame never recomposes the whole day.
 */
@Stable
internal class TimelineMotion {
    var time by mutableDoubleStateOf(0.0)
    var cascadeAt by mutableStateOf<Double?>(null)
    var nowAt by mutableStateOf<Double?>(null)
    var departureAt by mutableStateOf<Double?>(null)

    /** The cues already started: a new count plays, a redraw does not. */
    var entranceSeen by mutableIntStateOf(0)
    var nowSeen = 0
    var departureSeen = 0

    fun elapsed(start: Double?): Double? = start?.let { time - it }

    /** Runs the frame clock from the next frame until [duration] has passed, then calls [done]. */
    suspend fun play(duration: Double, start: (Double) -> Unit, done: () -> Unit) {
        var started = 0.0
        withFrameNanos {
            time = it / 1e9
            started = time
            start(started)
        }
        while (time - started < duration) withFrameNanos { time = it / 1e9 }
        done()
    }
}

/**
 * The to-scale timeline (the iPhone's `ScheduleTimeline`, TT-113): rail, gridlines, Now line, markers and cards, placed by
 * the shared `TimelineLayout`. Across, it follows the canvas `.tl` geometry: labels end at 52 dp, the rail is centred on
 * 62 dp and cards start at 82 dp. The train marks are neutral, so the Now line is the only green line on the rail (D80).
 * A new set of trains cascades in, the Now line plays, and a train that leaves steps up flat and grey (D61, D80, D86).
 */
@Composable
internal fun ScheduleTimeline(
    state: ScheduleViewModel.State,
    cards: List<DepartureCard>,
    formatter: TimeFormatter,
    onOpen: (TripKey) -> Unit,
    modifier: Modifier = Modifier,
    /** Each card's bell (TT-306); none drawn without it. */
    bell: (DepartureCard) -> CardBell? = { null },
) {
    val layout = state.layout
    val cues = state.cues
    val plays = LocalPlaysLaunchMotion.current
    val motion = remember { TimelineMotion() }
    val places = remember(layout) { layout.cards.associateBy { it.id } }
    val orders = remember(layout, state.opening) { layout.cascadeOrder(scrolledTo = state.opening) }

    LaunchedEffect(cues.entrance, cues.holdsEntrance, plays) {
        if (!plays || cues.holdsEntrance || cues.entrance == motion.entranceSeen) return@LaunchedEffect
        val entrance = cues.entrance
        motion.play(CascadeMotion.DURATION, start = {
            motion.cascadeAt = it
            motion.entranceSeen = entrance
        }) { motion.cascadeAt = null }
    }
    LaunchedEffect(cues.nowPulse, plays) {
        if (!plays || cues.nowPulse == motion.nowSeen) return@LaunchedEffect
        motion.nowSeen = cues.nowPulse
        motion.play(NowPulse.DURATION, start = { motion.nowAt = it }) { motion.nowAt = null }
    }
    LaunchedEffect(cues.departure.request, plays) {
        if (!plays || cues.departure.request == motion.departureSeen) return@LaunchedEffect
        motion.departureSeen = cues.departure.request
        motion.play(DeparturePlay.DURATION, start = { motion.departureAt = it }) { motion.departureAt = null }
    }

    // New trains wait hidden for their cascade: under the splash, or for the frame it starts on.
    val pending = plays && (cues.holdsEntrance || cues.entrance != motion.entranceSeen)
    val opening = state.opening
    fun cascades(place: TimelineLayout.Card) = place.bottom >= opening - CASCADE_ABOVE && place.top <= opening + CASCADE_BELOW
    fun cascade(id: TripKey, moves: Boolean): CascadeMotion.Pose {
        val place = places[id] ?: return CascadeMotion.REST
        if (!cascades(place)) return CascadeMotion.REST
        val order = orders[id] ?: 0
        if (pending) return CascadeMotion.pose(0.0, order, moves)
        val elapsed = motion.elapsed(motion.cascadeAt) ?: return CascadeMotion.REST
        return CascadeMotion.pose(elapsed, order, moves)
    }
    val departure = cues.departure
    // A play asked for and not started yet is drawn at its first frame, so nothing shows at rest first.
    val departurePending = plays && departure.request != motion.departureSeen
    val nowPending = plays && cues.nowPulse != motion.nowSeen
    fun departureElapsed(): Double? = if (departurePending) 0.0 else motion.elapsed(motion.departureAt)
    fun rail(id: TripKey): DeparturePlay.Rail {
        val elapsed = departureElapsed()
        if (elapsed == null || id !in departure.departing) return DeparturePlay.Rail()
        return DeparturePlay.rail(elapsed)
    }
    fun nowPose(): NowPulse.Pose {
        departureElapsed()?.let { return DeparturePlay.now(it, departure.glide) }
        if (nowPending) return NowPulse.pose(0.0)
        motion.elapsed(motion.nowAt)?.let { return NowPulse.pose(it) }
        return NowPulse.REST
    }

    val hairline = TTColor.hairline
    val border = TTColor.controlBorder
    val delay = TTColor.delayInk
    val tertiary = TTColor.inkTertiary
    val cancel = TTColor.cancelInk
    val accent = TTColor.accent
    val surface = TTColor.surface
    val canvas = TTColor.canvas
    val ink = TTColor.ink

    Box(modifier.fillMaxWidth().height(layout.height.dp)) {
        // Under the cards: gridlines, the rail with its folds, delay bars, connectors and the Now rule.
        Canvas(Modifier.matchParentSize()) {
            val railX = RAIL_X.toPx()
            val line = RAIL_WIDTH.toPx()
            val right = size.width - TTSpace.s5.toPx()
            for (gridline in layout.gridlines) {
                val y = gridline.y.dp.toPx()
                drawLine(hairline, Offset(railX, y), Offset(right, y), 1.dp.toPx())
            }
            var start = 0f
            for (fold in layout.folds.sortedBy { it.dashed.start }) {
                val top = fold.dashed.start.dp.toPx()
                if (top > start) drawLine(hairline, Offset(railX, start), Offset(railX, top), line)
                start = maxOf(start, fold.dashed.endInclusive.dp.toPx())
                val dash = TTSpace.s1.toPx()
                drawLine(border, Offset(railX, top), Offset(railX, fold.dashed.endInclusive.dp.toPx()), line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
            }
            if (size.height > start) drawLine(hairline, Offset(railX, start), Offset(railX, size.height), line)
            for (card in cards) {
                val place = places[card.id] ?: continue
                val alpha = cascade(card.id, moves = false).opacity
                place.delayBar?.let { bar ->
                    val width = DELAY_BAR_WIDTH.toPx()
                    drawRoundRect(
                        delay,
                        topLeft = Offset(railX - width / 2, bar.start.dp.toPx()),
                        size = Size(width, (bar.endInclusive - bar.start).dp.toPx()),
                        cornerRadius = CornerRadius(width / 2),
                        alpha = alpha,
                    )
                }
                val pose = rail(card.id)
                val y = (place.railY.dp + pose.offsetY.dp).toPx()
                val from = if (card.isDeparted) railX else railX + (MARKER / 2).toPx()
                val length = (if (card.isDeparted) DEPARTED_CONNECTOR else TimelineMetrics.CONNECTOR_LENGTH.dp).toPx()
                val glints = card.isNext && !card.isCancelled
                drawLine(
                    if (card.isCancelled) cancel else if (glints && !plays) ink else tertiary,
                    Offset(from, y), Offset(from + length, y), line, alpha = alpha,
                )
            }
            layout.nowY?.let { nowY ->
                val pose = nowPose()
                val y = (nowY.dp + pose.offsetY.dp).toPx()
                drawLine(accent, Offset(railX, y), Offset(railX + (right - railX) * pose.ruleReveal, y), line)
            }
        }
        // The next train's line carries a glint that runs from the rail into its card, over and over (D80).
        if (plays) {
            cards.firstOrNull { it.isNext && !it.isCancelled }?.let { next ->
                places[next.id]?.let { place -> NextGlint(place.railY, ink, tertiary) }
            }
        }
        // Times in the label column, and each fold's pill in the card column.
        for (gridline in layout.gridlines) {
            if (!state.showsLabel(gridline)) continue
            LabelText(formatter.railTime(gridline.time), gridline.y, TTColor.inkSecondary)
        }
        for (fold in layout.folds) {
            val label = fold.label(formatter) ?: continue
            Box(
                Modifier.fillMaxWidth().padding(start = CARD_X, end = TTSpace.s5).height(LABEL_HEIGHT).offset(y = fold.pillY.dp - LABEL_HEIGHT / 2),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = TTFont.footnote.copy(fontFeatureSettings = "tnum"),
                    color = TTColor.inkSecondary,
                    modifier = Modifier.background(TTColor.surfaceRaised, CircleShape).padding(horizontal = TTSpace.s3, vertical = TTSpace.s1 - 1.dp),
                )
            }
        }
        // The cards.
        val departureElapsed = departureElapsed()
        for (card in cards) {
            val place = places[card.id] ?: continue
            val pose = when {
                departureElapsed == null -> DeparturePlay.Card.rest(card.isDeparted)
                card.id in departure.departing -> DeparturePlay.departing(departureElapsed, wasLead = departure.lead == card.id)
                card.id == departure.next -> DeparturePlay.next(departureElapsed)
                else -> DeparturePlay.Card.rest(card.isDeparted)
            }
            val moves = !state.isPastDay
            DepartureCardView(
                card = card,
                pose = pose,
                onOpen = { onOpen(card.id) },
                bell = bell(card),
                modifier = Modifier
                    .padding(start = CARD_X, end = TTSpace.s5)
                    .offset(y = place.top.dp)
                    .graphicsLayer {
                        val entrance = cascade(card.id, moves)
                        alpha = entrance.opacity
                        translationY = (entrance.offsetY + pose.offsetY).dp.toPx()
                        scaleX = entrance.scale * pose.scale
                        scaleY = entrance.scale * pose.scale
                    },
            )
        }
        // Over the cards: the markers, then the Now dot and label.
        Canvas(Modifier.matchParentSize()) {
            val railX = RAIL_X.toPx()
            val line = RAIL_WIDTH.toPx()
            for (card in cards) {
                val place = places[card.id] ?: continue
                val alpha = cascade(card.id, moves = false).opacity
                place.scheduledMarkerY?.let { ring(Offset(railX, it.dp.toPx()), MARKER.toPx(), delay, surface, line, alpha) }
                val pose = rail(card.id)
                val center = Offset(railX, (place.railY.dp + pose.offsetY.dp).toPx())
                when {
                    card.isCancelled -> {
                        val radius = (LEAD_MARKER / 2).toPx()
                        drawCircle(canvas, radius, center, alpha = alpha)
                        drawCircle(cancel, radius, center, alpha = alpha)
                        val arm = radius * 0.42f
                        val stroke = 1.8.dp.toPx()
                        drawLine(canvas, center + Offset(-arm, -arm), center + Offset(arm, arm), stroke, StrokeCap.Round, alpha = alpha)
                        drawLine(canvas, center + Offset(-arm, arm), center + Offset(arm, -arm), stroke, StrokeCap.Round, alpha = alpha)
                    }
                    card.isDeparted -> {
                        val size = (DEPARTED_DOT + (MARKER - DEPARTED_DOT) * (1 - pose.fill)).toPx()
                        ring(center, size, tertiary, surface, line, alpha)
                        drawCircle(tertiary, size / 2, center, alpha = alpha * pose.fill)
                    }
                    else -> ring(center, MARKER.toPx(), tertiary, surface, line, alpha)
                }
            }
            layout.nowY?.let { nowY ->
                val pose = nowPose()
                val center = Offset(railX, (nowY.dp + pose.offsetY.dp).toPx())
                val radius = (NOW_DOT / 2).toPx()
                if (pose.ringOpacity > 0) drawCircle(accent, radius * pose.ringScale, center, alpha = pose.ringOpacity, style = Stroke(line))
                if (pose.echoOpacity > 0) drawCircle(accent, radius * pose.echoScale, center, alpha = pose.echoOpacity, style = Stroke(line))
                drawCircle(accent, radius * pose.dotScale, center)
            }
        }
        layout.nowY?.let { nowY ->
            Box(
                Modifier
                    .width(LABEL_COLUMN)
                    .height(LABEL_HEIGHT)
                    .offset(y = nowY.dp - LABEL_HEIGHT / 2)
                    .graphicsLayer {
                        val pose = nowPose()
                        translationY = pose.offsetY.dp.toPx()
                        scaleX = pose.labelScale
                        scaleY = pose.labelScale
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(stringResource(R.string.button_now), style = TTFont.footnote.copy(fontWeight = FontWeight.SemiBold), color = TTColor.accent, maxLines = 1)
            }
        }
    }
}

/** A hollow marker: a surface disc in a 2 dp ring. */
private fun DrawScope.ring(center: Offset, size: Float, colour: Color, fill: Color, line: Float, alpha: Float) {
    drawCircle(fill, size / 2, center, alpha = alpha)
    drawCircle(colour, size / 2 - line / 2, center, alpha = alpha, style = Stroke(line))
}

/** The next train's connector: ink-tertiary with an 8 dp ink glint crossing it in 0.9 s of every 1.6 s. */
@Composable
private fun NextGlint(railY: Double, ink: Color, tertiary: Color) {
    val transition = rememberInfiniteTransition(label = "glint")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(GLINT_PERIOD_MS, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    Canvas(
        Modifier
            .offset(x = RAIL_X + MARKER / 2, y = railY.dp - RAIL_WIDTH / 2)
            .size(TimelineMetrics.CONNECTOR_LENGTH.dp, RAIL_WIDTH),
    ) {
        drawRect(tertiary)
        val travel = phase * GLINT_PERIOD_MS / GLINT_TRAVEL_MS
        if (travel >= 1f) return@Canvas
        val glint = GLINT_LENGTH.toPx()
        val x = -glint + (size.width + glint) * ScheduleCurves.easeInOut(travel.toDouble()).toFloat()
        drawRect(
            Brush.horizontalGradient(listOf(ink.copy(alpha = 0f), ink, ink.copy(alpha = 0f)), startX = x, endX = x + glint),
            topLeft = Offset(x.coerceAtLeast(0f), 0f),
            size = Size((x + glint).coerceAtMost(size.width) - x.coerceAtLeast(0f), size.height),
        )
    }
}

/** Footnote text right-aligned in the label column and centred on [y]: a gridline's time. */
@Composable
private fun LabelText(text: String, y: Double, colour: Color) {
    Box(Modifier.width(LABEL_COLUMN).height(LABEL_HEIGHT).offset(y = y.dp - LABEL_HEIGHT / 2), contentAlignment = Alignment.CenterEnd) {
        Text(text, style = TTFont.footnote.copy(fontFeatureSettings = "tnum"), color = colour, maxLines = 1)
    }
}

/**
 * One departure (the iPhone's `DepartureCardView`, TT-113, TT-157): three fixed rows, 118 dp in every state, so nothing
 * moves between states (D50). Row 1: the time, a late train's struck scheduled time, the Express bolt, and the bell's
 * room (the bell is TT-306). Row 2: platform and countdown, trip length. Row 3: status line, "Arrival" and its time.
 * Delayed: amber times. Cancelled: struck grey times, no bolt. Departed: flat, grey and pressed back (D86). A tap opens
 * Trip details with a Tap and the card's 0.98 press (D147).
 */
@Composable
internal fun DepartureCardView(
    card: DepartureCard,
    pose: DeparturePlay.Card,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    /** The bell at the time row's end (TT-306): a button of its own over the card; null draws none. */
    bell: CardBell? = null,
    /** My trains' fourth row under a hairline (TT-253, D129): the days row; [footerAccessory] at its right, a button. */
    footer: (@Composable () -> Unit)? = null,
    footerAccessory: (@Composable () -> Unit)? = null,
    tag: String = "schedule.card.${card.id.tripId}",
) {
    val shape = RoundedCornerShape(TTRadius.lg)
    val dark = LocalTTDark.current
    val look = pose.look
    val shadow = if (dark || look >= 1f) Modifier else Modifier.dropShadow(shape, Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.06f), offset = DpOffset(0.dp, 1.dp), alpha = 1 - look))
    TTButton(
        feel = HapticMoment.PRESS,
        onClick = onOpen,
        pressScale = CARD_PRESS,
        modifier = modifier.fillMaxWidth().height(if (footer == null) CARD_HEIGHT else CARD_HEIGHT + FOOTER_HEIGHT).testTag(tag),
    ) {
        Box(
            shadow
                .background(TTColor.surface, shape)
                .then(if (look > 0f) Modifier.background(TTColor.canvas.copy(alpha = look), shape).border(1.dp, TTColor.hairline.copy(alpha = look), shape) else Modifier),
            contentAlignment = Alignment.TopStart,
        ) {
            Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 10.dp, bottom = if (footer == null) 14.dp else FOOTER_BOTTOM), verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                TimeRow(card, pose, Modifier.departedLook(look))
                DetailRow(card, pose, Modifier.departedLook(look))
                Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    CardStatus(card, pose)
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.departedLook(look), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
                        Text(stringResource(R.string.schedule_arrival), style = TTFont.footnote, color = TTColor.inkSecondary, maxLines = 1)
                        Text(
                            card.arrivalTime,
                            style = TTFont.timeArrival.copy(fontFeatureSettings = "tnum", textDecoration = if (card.isCancelled) TextDecoration.LineThrough else null),
                            color = timeInk(card),
                            maxLines = 1,
                        )
                    }
                }
                if (footer != null) {
                    Column(Modifier.padding(top = FOOTER_TOP), verticalArrangement = Arrangement.spacedBy(FOOTER_GAP)) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(TTColor.hairline))
                        Box(Modifier.fillMaxWidth().height(FOOTER_ROW), contentAlignment = Alignment.CenterStart) { footer() }
                    }
                }
            }
            bell?.let {
                AlertBellButton(
                    face = it.face,
                    label = it.label,
                    onClick = it.onTap,
                    shakes = it.shakes,
                    tag = it.tag,
                    hint = it.hint,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = BELL_TOP).departedLook(look),
                )
            }
            footerAccessory?.let {
                Box(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = FOOTER_BOTTOM)) { it() }
            }
        }
    }
}

/**
 * A card's bell (TT-306): its face from the bells' model, the shakes of a refusal, and the tap; [hint] points at it once
 * per increase (the first train strip's "Pick my train", TT-311).
 */
data class CardBell(val face: BellFace, val label: String, val shakes: Int, val tag: String, val onTap: () -> Unit, val hint: Int = 0)

@Composable
private fun timeInk(card: DepartureCard): Color = when {
    card.isCancelled -> TTColor.inkTertiary
    card.isDelayed -> TTColor.delayInk
    else -> TTColor.ink
}

@Composable
private fun TimeRow(card: DepartureCard, pose: DeparturePlay.Card, modifier: Modifier) {
    Row(modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        val style = if (card.isNext) TTFont.timeLead else TTFont.timeRow
        Text(
            card.time,
            style = style.copy(fontFeatureSettings = "tnum", textDecoration = if (card.isCancelled) TextDecoration.LineThrough else null),
            color = timeInk(card),
            maxLines = 1,
            modifier = Modifier.graphicsLayer {
                scaleX = pose.timeScale
                scaleY = pose.timeScale
                transformOrigin = TransformOrigin(0f, 0.5f)
            },
        )
        card.scheduledTime?.let {
            Text(
                it,
                style = TTFont.footnote.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum", textDecoration = TextDecoration.LineThrough),
                color = TTColor.inkTertiary,
                maxLines = 1,
                modifier = Modifier.padding(start = TTSpace.s2),
            )
        }
        if (!card.isCancelled && card.isExpress) ExpressBolt(isExpress = true, modifier = Modifier.padding(start = TTSpace.s2))
        Spacer(Modifier.weight(1f))
        // The bell's room: its 48 dp target less the trailing padding it bleeds into, and the 8 dp gap; the bell is drawn
        // over the card as a button of its own (TT-306).
        Spacer(Modifier.width(BELL_ROOM))
    }
}

@Composable
private fun DetailRow(card: DepartureCard, pose: DeparturePlay.Card, modifier: Modifier) {
    Row(modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
        if (card.isCancelled) {
            if (card.hasNextUsableBelow) {
                Text(stringResource(R.string.schedule_next_usable_below), style = TTFont.subhead, color = TTColor.inkSecondary, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
        } else {
            PlatformTag(card.platform, pulses = card.awaitsPlatform, isFilled = card.isBoarding)
            card.relativeTime?.let { relative ->
                Row(Modifier.graphicsLayer { alpha = pose.countdown }, verticalAlignment = Alignment.CenterVertically) {
                    Text("·", style = TTFont.subhead, color = TTColor.inkTertiary, modifier = Modifier.padding(horizontal = TTSpace.s2))
                    Text(relative, style = TTFont.subhead.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), color = TTColor.ink, maxLines = 1)
                }
            } ?: card.dayWord?.let { day ->
                Text("·", style = TTFont.subhead, color = TTColor.inkTertiary, modifier = Modifier.padding(horizontal = TTSpace.s2))
                Text(day, style = TTFont.subhead, color = TTColor.inkSecondary, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
        }
        Text(card.tripLength, style = TTFont.footnote, color = TTColor.inkSecondary, maxLines = 1)
    }
}

/** The status line; a train that has just left cross-fades its old status into "Departed" (D86). */
@Composable
private fun CardStatus(card: DepartureCard, pose: DeparturePlay.Card) {
    if (!card.isDeparted || card.isCancelled || pose.statusIn >= 1f) {
        StatusLine(card.shownStatus)
        return
    }
    Box {
        StatusLine(if (card.isBoarding) TripStatus.Boarding else card.status, Modifier.graphicsLayer { alpha = pose.statusOut })
        StatusLine(TripStatus.Departed, Modifier.graphicsLayer { alpha = pose.statusIn })
    }
}

/** A departed card's content: half strength and grey, as far as [look] has gone (D86). */
private fun Modifier.departedLook(look: Float): Modifier = if (look <= 0f) this else drawWithCache {
    val paint = Paint().apply {
        colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1 - look) })
        alpha = 1 - 0.5f * look
    }
    onDrawWithContent {
        drawIntoCanvas { canvas ->
            canvas.saveLayer(size.toRect(), paint)
            drawContent()
            canvas.restore()
        }
    }
}

/** The right edge of the label column. */
internal val LABEL_COLUMN = (TimelineMetrics.LEFT_INSET + TimelineMetrics.LABEL_WIDTH).dp
internal val RAIL_X = LABEL_COLUMN + 10.dp
internal val RAIL_WIDTH = 2.dp
private val MARKER = 12.dp
private val LEAD_MARKER = 16.dp
private val DELAY_BAR_WIDTH = 4.dp
private val NOW_DOT = 10.dp
private val DEPARTED_DOT = 6.dp
/** The card column starts where the 14 dp connector from the 12 dp marker ends. */
internal val CARD_X = RAIL_X + MARKER / 2 + TimelineMetrics.CONNECTOR_LENGTH.dp
/** A departed train's line starts under its dot and runs on under the pressed-back card. */
private val DEPARTED_CONNECTOR = MARKER / 2 + TimelineMetrics.CONNECTOR_LENGTH.dp + TTSpace.s2
private val LABEL_HEIGHT = 24.dp
private val CARD_HEIGHT = 118.dp
private val ROW_GAP = 4.dp
private val BELL_ROOM = 48.dp - 10.dp + TTSpace.s2
/** The bell's 48 dp target centred on the 38 dp time row, which starts 14 dp down. */
private val BELL_TOP = 14.dp + 19.dp - 24.dp
private val FOOTER_TOP = 6.dp
private val FOOTER_GAP = 8.dp
private val FOOTER_ROW = 32.dp
private val FOOTER_BOTTOM = 10.dp
private val FOOTER_HEIGHT = ROW_GAP + FOOTER_TOP + 1.dp + FOOTER_GAP + FOOTER_ROW - (14.dp - FOOTER_BOTTOM)
private const val CARD_PRESS = 0.98f
private const val GLINT_PERIOD_MS = 1600
private const val GLINT_TRAVEL_MS = 900
private val GLINT_LENGTH = 8.dp
/** Cards this far above and below where the timeline opens play the cascade; the rest are off screen and at rest. */
private const val CASCADE_ABOVE = 400.0
private const val CASCADE_BELOW = 1400.0
