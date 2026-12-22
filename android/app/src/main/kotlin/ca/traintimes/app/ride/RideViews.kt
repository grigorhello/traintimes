package ca.traintimes.app.ride

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.BoltGlyph
import ca.traintimes.app.design.CheckGlyph
import ca.traintimes.app.design.ChevronGlyph
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LineTile
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.StatusLine
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TrainGlyph
import ca.traintimes.app.design.TripStatus
import ca.traintimes.app.design.WrongTrainCard
import ca.traintimes.app.design.monospacedDigit
import ca.traintimes.app.design.pinPath
import ca.traintimes.app.design.ttSheetCard
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.onboard.ArrivalWish
import ca.traintimes.shared.onboard.RideDetails
import ca.traintimes.shared.onboard.RideStrip
import kotlin.math.floor

/**
 * Ride mode (the iPhone's `RideContent`, TT-172, D63, D87, D106, D130; TT-314 on Android): the line and the chevron that
 * closes the sheet, "You’re on the 5:13 PM", the hero (your stop's kicker over the 64 sp minutes, ink until your stop is
 * next, the late line only when late; the arrival wish in "Now"'s place 5 s after your stop), the stop rail to your stop
 * (folded past seven rows, a tap opens it), and End ride, or Done at your stop.
 */
@Composable
fun RideContent(
    details: RideDetails,
    line: Line?,
    onClose: () -> Unit,
    onEnd: () -> Unit,
    onWishTap: () -> Unit,
    onStopsToggled: (open: Boolean, stops: Int) -> Unit,
    modifier: Modifier = Modifier,
    stopsOpen: Boolean = false,
    /** The wrong train warning's answers (TT-317): each plays its Tap in the model. */
    onWrongTrains: () -> Unit = {},
    onWrongFine: () -> Unit = {},
) {
    val wrong = details.wrongTrain
    Column(modifier.fillMaxWidth().testTag("sheet.ride")) {
        RideHeader(line, onClose)
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s2, bottom = TTSpace.s5),
        ) {
            // The line naming your train gives way while the wrong train warning stands (TT-250, D127): the warning asks
            // whether this is your train at all.
            if (wrong == null) {
                Row(
                    Modifier.padding(bottom = TTSpace.s3).testTag("trip.onTrain"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TrainGlyph(TTColor.accent, Modifier.size(26.dp))
                    Text(details.onTrain, style = TTFont.lineName.copy(letterSpacing = (-0.6).sp).monospacedDigit(), color = TTColor.ink, maxLines = 1)
                }
            }
            // The warning stands in the hero's place; the rail dims under it and takes no tap.
            if (wrong != null) {
                WrongTrainCard(wrong, onTrains = onWrongTrains, onFine = onWrongFine)
            } else {
                RideHero(details, onWishTap)
            }
            Spacer(Modifier.height(TTSpace.s3))
            Box(if (wrong != null) Modifier.alpha(WARNED_RAIL_ALPHA) else Modifier) {
                RideStops(details, stopsOpen, onStopsToggled, enabled = wrong == null)
            }
        }
        RideButton(details.button, onEnd, Modifier.padding(start = TTSpace.s5, end = TTSpace.s5, bottom = TTSpace.s5))
    }
}

/** The line's tile and name, and the chevron that closes the sheet (the ride runs on). */
@Composable
private fun RideHeader(line: Line?, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(60.dp).padding(horizontal = TTSpace.s5),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (line != null) {
            LineTile(line, small = true)
            Text(
                line.name,
                style = TTFont.headline,
                color = TTColor.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() }.testTag("trip.title"),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        val label = stringResource(R.string.button_close)
        TTButton(
            feel = HapticMoment.PRESS,
            onClick = onClose,
            modifier = Modifier.size(TTSize.targetMin).testTag("trip.close").semantics { contentDescription = label },
        ) {
            Box(Modifier.background(TTColor.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                ChevronGlyph(TTColor.ink, Modifier.size(TTSize.iconButtonGlyph), down = true)
            }
        }
    }
}

/** The hero card: the kicker, the minutes or the wish (with the express bolt), and the late line. */
@Composable
private fun RideHero(details: RideDetails, onWishTap: () -> Unit) {
    val tint = if (details.isClose) TTColor.accent else TTColor.ink
    val shape = RoundedCornerShape(TTRadius.xl)
    val ground = if (details.isTinted) {
        Modifier.background(TTColor.accentSoft, shape).border(1.dp, TTColor.accent.copy(alpha = 0.2f), shape)
    } else {
        Modifier.ttSheetCard()
    }
    Column(
        Modifier
            .fillMaxWidth()
            .then(ground)
            .padding(horizontal = TTSpace.s5, vertical = TTSpace.s4)
            .testTag("trip.ride"),
    ) {
        Text(details.kicker, style = TTFont.rideKicker.copy(letterSpacing = (-0.5).sp), color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.height(68.dp), verticalAlignment = Alignment.CenterVertically) {
            val wish = details.wish
            if (wish != null) {
                TTButton(feel = null, onClick = onWishTap, modifier = Modifier.testTag("ride.wish")) {
                    Text(wishText(wish), style = TTFont.rideWish.copy(letterSpacing = (-0.6).sp), color = TTColor.accent, maxLines = 1)
                }
            } else {
                Text(
                    details.countdown,
                    style = TTFont.rideMinutes.copy(letterSpacing = (-1.5).sp).monospacedDigit(),
                    color = tint,
                    maxLines = 1,
                    modifier = Modifier.testTag("ride.minutes"),
                )
                if (details.showsBolt) {
                    Spacer(Modifier.width(TTSpace.s2))
                    BoltGlyph(TTColor.accent, Modifier.size(34.dp))
                }
            }
        }
        details.late?.let { late ->
            StatusLine(
                TripStatus.Delayed(0),
                text = late,
                dot = 8.dp,
                style = TTFont.rideStatus,
                modifier = Modifier.padding(top = TTSpace.s2),
            )
        }
    }
}

/** The arrival wish's words (D103, D126): the app's strings by the wish's id. */
@Composable
fun wishText(wish: ArrivalWish): String = stringResource(wishString(wish.id))

fun wishString(id: String): Int = when (id) {
    "goodDay" -> R.string.wish_goodDay
    "greatDay" -> R.string.wish_greatDay
    "goodOne" -> R.string.wish_goodOne
    "enjoyDay" -> R.string.wish_enjoyDay
    "goodAfternoon" -> R.string.wish_goodAfternoon
    "enjoyAfternoon" -> R.string.wish_enjoyAfternoon
    "haveGoodOne" -> R.string.wish_haveGoodOne
    "takeCare" -> R.string.wish_takeCare
    "enjoyEvening" -> R.string.wish_enjoyEvening
    "goodEvening" -> R.string.wish_goodEvening
    "restWell" -> R.string.wish_restWell
    "goodNight" -> R.string.wish_goodNight
    "homeSafe" -> R.string.wish_homeSafe
    "sleepWell" -> R.string.wish_sleepWell
    "enjoyWeekend" -> R.string.wish_enjoyWeekend
    "happyFriday" -> R.string.wish_happyFriday
    else -> R.string.wish_goodDay
}

private val ROW = 50.dp
private val FOLD = 26.dp
private val MARKER = 20.dp

/**
 * The stop rail to your stop (D87, D106, D111, D139): a row per stop with its time, the stations the train passes as
 * rings, the rail grey ahead and accent behind the train, soft green from the train to your pin once your stop is next;
 * your stop's row tinted. Past seven rows it folds, and the card opens every row on a tap (Tick, `ride_stops_toggled`).
 */
@Composable
private fun RideStops(details: RideDetails, startsOpen: Boolean, onStopsToggled: (open: Boolean, stops: Int) -> Unit, enabled: Boolean = true) {
    var open by rememberSaveable { mutableStateOf(startsOpen) }
    val rows = details.rows(details.trainPosition, open)
    val heights = rows.map { if (it is RideDetails.Row.Fold) FOLD else ROW }
    val centers = heights.runningFold(0.dp) { top, height -> top + height }.zip(heights) { top, height -> top + height / 2 }
    fun centerOf(index: Int): Dp? = rows.indexOfFirst { it.stopIndex == index }.takeIf { it >= 0 }?.let { centers[it] }
    val trainY: Dp? = details.trainPosition?.let { position ->
        val at = floor(position).toInt()
        val from = centerOf(at) ?: return@let null
        val to = centerOf(at + 1) ?: from
        from + (to - from) * (position - at).toFloat()
    }
    val plays = LocalPlaysLaunchMotion.current
    val shownY by animateFloatAsState(trainY?.value ?: 0f, if (plays) tween(600) else tween(0), label = "train")
    val last = centers.lastOrNull() ?: 0.dp
    val first = centers.firstOrNull() ?: 0.dp
    val grey = TTColor.controlBorder.copy(alpha = 0.4f)
    val accent = TTColor.accent
    val content: @Composable () -> Unit = {
        Box(
            Modifier
                .fillMaxWidth()
                .ttSheetCard()
                .padding(horizontal = TTSpace.s4, vertical = TTSpace.s2),
        ) {
            Column(
                Modifier.fillMaxWidth().drawBehind {
                    val x = MARKER.toPx() / 2
                    val width = 2.dp.toPx()
                    drawLine(grey, Offset(x, first.toPx()), Offset(x, last.toPx()), width)
                    val reached = if (trainY == null) last.toPx() else shownY.dp.toPx()
                    drawLine(accent, Offset(x, first.toPx()), Offset(x, reached), width)
                    if (details.softensLastStretch && trainY != null) {
                        drawLine(accent.copy(alpha = 0.34f), Offset(x, reached), Offset(x, last.toPx()), width)
                    }
                },
            ) {
                for (row in rows) {
                    when (row) {
                        is RideDetails.Row.Fold -> FoldRow()
                        is RideDetails.Row.StopRow -> StopRow(row.stop, details)
                    }
                }
            }
            if (trainY != null) {
                Box(
                    Modifier.offset(x = MARKER / 2 - 15.dp, y = shownY.dp - 15.dp).size(30.dp).testTag("ride.train"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(26.dp).background(TTColor.surface, CircleShape))
                    TrainGlyph(TTColor.accent, Modifier.size(22.dp))
                }
            }
        }
    }
    if (details.folds) {
        TTButton(
            feel = null,
            enabled = enabled,
            onClick = {
                val count = details.foldedCount(details.trainPosition)
                open = !open
                onStopsToggled(open, count)
            },
            modifier = Modifier.testTag("ride.stops"),
        ) { content() }
    } else {
        content()
    }
}

@Composable
private fun StopRow(stop: RideDetails.Stop, details: RideDetails) {
    Box(Modifier.fillMaxWidth().height(ROW), contentAlignment = Alignment.CenterStart) {
        if (stop.isYours) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .offset(x = (-6).dp)
                    .background(TTColor.accentSoft, RoundedCornerShape(TTRadius.md)),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(MARKER), contentAlignment = Alignment.Center) { StopMarker(stop, details) }
            Spacer(Modifier.width(14.dp))
            Text(
                RideDetails.shortName(stop.name),
                style = if (stop.isYours) TTFont.headline else TTFont.body,
                color = when {
                    stop.isSkipped -> TTColor.inkTertiary
                    stop.isDone && !stop.isYours -> TTColor.inkSecondary
                    else -> TTColor.ink
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            stop.scheduled?.let {
                Text(
                    it,
                    style = TTFont.subhead.monospacedDigit().copy(textDecoration = TextDecoration.LineThrough),
                    color = TTColor.inkTertiary,
                    modifier = Modifier.padding(end = TTSpace.s2),
                )
            }
            stop.time?.let {
                Text(
                    it,
                    style = TTFont.subhead.monospacedDigit(),
                    color = if (stop.isLate) TTColor.delayInk else TTColor.inkSecondary,
                    modifier = Modifier.padding(end = TTSpace.s2),
                )
            }
        }
    }
}

/** A stop's mark on the rail: your pin (a check once there), a ring for a station passed, else a dot. */
@Composable
private fun StopMarker(stop: RideDetails.Stop, details: RideDetails) {
    val accent = TTColor.accent
    val grey = TTColor.controlBorder
    val surface = TTColor.surface
    when {
        stop.isYours && details.isComplete -> Box(Modifier.size(20.dp).background(accent, CircleShape), contentAlignment = Alignment.Center) {
            CheckGlyph(TTColor.onAccent, Modifier.size(12.dp))
        }
        stop.isYours -> Canvas(Modifier.size(20.dp)) {
            drawCircle(surface, radius = size.minDimension / 2)
            drawPath(pinPath(Offset.Zero, size.minDimension / 24f), accent)
        }
        stop.isSkipped -> Canvas(Modifier.size(14.dp)) {
            drawCircle(surface, radius = size.minDimension / 2)
            drawCircle(if (stop.isDone) accent else grey, radius = 5.dp.toPx() - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
        }
        else -> {
            val dot = when {
                stop.isFirst -> 12.dp
                stop.isNext -> 10.dp
                else -> 8.dp
            }
            val color = when {
                stop.isNext -> TTColor.ink
                stop.isDone || stop.isFirst -> accent
                else -> grey
            }
            Box(Modifier.size(dot + 4.dp).background(surface, CircleShape), contentAlignment = Alignment.Center) {
                Box(Modifier.size(dot).background(color, CircleShape))
            }
        }
    }
}

/** The fold: three small dots on the rail where stops are hidden. */
@Composable
private fun FoldRow() {
    Box(Modifier.width(MARKER).height(FOLD), contentAlignment = Alignment.Center) {
        Column(
            Modifier.background(TTColor.surface).padding(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(3) { Box(Modifier.size(3.dp).background(TTColor.inkTertiary, CircleShape)) }
        }
    }
}

/** End ride in quiet text, Done filled at your stop, Not on it in End ride's place after a start by itself. */
@Composable
private fun RideButton(button: RideDetails.Button, onEnd: () -> Unit, modifier: Modifier = Modifier) {
    when (button) {
        RideDetails.Button.DONE -> PrimaryButton(
            text = stringResource(R.string.onboard_done),
            feel = HapticMoment.PRESS,
            onClick = onEnd,
            minHeight = 52.dp,
            modifier = modifier.fillMaxWidth().testTag("trip.endRide"),
        )
        RideDetails.Button.END, RideDetails.Button.NOT_ON_IT -> TTButton(
            feel = HapticMoment.PRESS,
            onClick = onEnd,
            modifier = modifier.fillMaxWidth().height(52.dp).testTag(if (button == RideDetails.Button.END) "trip.endRide" else "trip.notOnIt"),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    stringResource(if (button == RideDetails.Button.END) R.string.onboard_end else R.string.onboard_notOnIt),
                    style = TTFont.headline,
                    color = TTColor.inkSecondary,
                )
            }
        }
    }
}

/**
 * The ride strip on Schedule (the iPhone's `RideStripView`, TT-172, D93, D130): the train you ride, the train's glyph, your
 * stop's kicker and the minutes, and a chevron; a tap opens the ride (`trip_opened`, `source` `ride`).
 */
@Composable
fun RideStripCard(strip: RideStrip, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    TTButton(feel = HapticMoment.PRESS, onClick = onOpen, modifier = modifier.fillMaxWidth().testTag("schedule.ride")) {
        Row(
            Modifier
                .background(TTColor.accentSoft, RoundedCornerShape(TTRadius.question))
                .padding(horizontal = TTSpace.s4, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
        ) {
            TrainGlyph(TTColor.accent, Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(strip.train, style = TTFont.badgeLarge.monospacedDigit(), color = TTColor.accent, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (strip.isLive) Box(Modifier.size(8.dp).background(TTColor.accent, CircleShape))
                    Text(strip.line, style = TTFont.headline, color = TTColor.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(strip.countdown, style = TTFont.stripMinutes.monospacedDigit(), color = TTColor.accent, maxLines = 1)
            ChevronGlyph(TTColor.inkTertiary, Modifier.size(13.dp))
        }
    }
}

/** The rail under the wrong train warning (the iPhone's 0.4). */
private const val WARNED_RAIL_ALPHA = 0.4f
