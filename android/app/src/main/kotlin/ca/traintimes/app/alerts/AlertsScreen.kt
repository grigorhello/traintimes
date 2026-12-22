package ca.traintimes.app.alerts

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.AppSymbol
import ca.traintimes.app.design.DeparturePlay
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LineTile
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.pinPath
import ca.traintimes.app.schedule.DepartureCard
import ca.traintimes.app.schedule.DepartureCardView
import ca.traintimes.app.feedback.FeedbackButton
import ca.traintimes.app.feedback.FeedbackNudgeWhileStill
import ca.traintimes.app.feedback.FeedbackOpenSource
import ca.traintimes.app.tripdetails.TripDetailsSheet
import ca.traintimes.app.tripdetails.TripDetailsViewModel
import ca.traintimes.app.tripdetails.dayWord
import ca.traintimes.shared.alerts.AlertDays
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.rules.hasLeft
import ca.traintimes.shared.rules.isBoarding

/**
 * The My trains tab (the iPhone's `AlertsView`, TT-253, D129, D133): "My trains", the notifications-off card while
 * alerts cannot reach the rider, then each route said as Schedule's marks over its alerts' cards (the days row and See
 * trains under a hairline); empty, the lead and the next three trains of Schedule's route with real bells.
 */
@Composable
fun AlertsScreen(
    model: AlertsViewModel,
    formatter: TimeFormatter,
    onSeeTrains: (AlertsViewModel.Jump) -> Unit,
    onSeeSchedule: () -> Unit,
    modifier: Modifier = Modifier,
    /** Makes Trip details' model for a card tap: the train, its route and the alert behind it. */
    tripDetails: ((TripKey, Route, String?) -> TripDetailsViewModel)? = null,
    /** False in screenshot tests, which draw a loaded state. */
    runs: Boolean = true,
) {
    val state by model.state.collectAsState()
    val snapshot by model.rules.snapshot.collectAsState()
    val context = LocalContext.current
    // The tab reloads on every change of the rules, and every 30 s while it shows.
    if (runs) {
        LaunchedEffect(snapshot.rules) { model.load() }
        LaunchedEffect(Unit) { model.run() }
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bell = rememberCardBells(model.bells, formatter) { trip -> "alerts.next.bell.${trip.key.tripId}" }
    val offCount = snapshot.switchedOnCount(state.today)
    val capsule = model.bells.state.collectAsState().value.capsule
    FeedbackNudgeWhileStill(still = runs && state.opened == null && capsule == null)
    Column(
        modifier
            .fillMaxSize()
            .background(TTColor.canvas)
            .verticalScroll(rememberScrollState())
            .padding(top = top + TTSpace.s3, start = TTSpace.s5, end = TTSpace.s5, bottom = TTSpace.s6)
            .testTag("alerts.root"),
        verticalArrangement = Arrangement.spacedBy(TTSpace.s3),
    ) {
        Row(Modifier.padding(bottom = TTSpace.s1), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.tab_alerts),
                style = TTFont.largeTitle.copy(letterSpacing = (-0.6).sp),
                color = TTColor.ink,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            // The Feedback button on the title, asking while the tab is still (TT-252, D128).
            FeedbackButton(FeedbackOpenSource.ALERTS_TAB, "alerts.feedbackButton", compact = false)
        }
        if (snapshot.permission == NotificationPermission.OFF && offCount > 0) {
            NotificationsOffCard(count = offCount, onTurnOn = { openNotificationSettings(context) })
        }
        if (state.isLoaded && state.isEmpty) {
            Empty(state, formatter, model, bell, onSeeSchedule)
        }
        for (section in state.sections) {
            AlertRouteLabel(section.route)
            for (item in section.items) {
                AlertCard(item, state, formatter, model, crossed = snapshot.permission == NotificationPermission.OFF, onSeeTrains = { onSeeTrains(model.seeTrains(item)) })
            }
        }
    }

    val opened = state.opened
    if (opened != null && tripDetails != null) {
        val trip = remember(opened) { tripDetails(opened.key, opened.route, opened.alertId) }
        TripDetailsSheet(trip, formatter, onClose = model::closeTrip)
    }
}

/** An alert's card: Schedule's card for its next train, its day after the platform, the days row and See trains. */
@Composable
private fun AlertCard(
    item: AlertsViewModel.Item,
    state: AlertsViewModel.State,
    formatter: TimeFormatter,
    model: AlertsViewModel,
    crossed: Boolean,
    onSeeTrains: () -> Unit,
) {
    val train = item.body as? AlertsViewModel.Body.Train ?: return NoTrainCard(item, onSeeTrains)
    val bellState by model.bells.state.collectAsState()
    val isOn = model.bells.isSwitchedOn(item.rule)
    val departure = train.departure
    val isToday = train.day == state.today
    val card = DepartureCard.of(
        departure,
        isNext = false,
        nextUsableBelow = false,
        awaitsPlatform = false,
        isDeparted = isToday && departure.hasLeft(state.now),
        isBoarding = isToday && departure.isBoarding(state.now),
        now = state.now,
        formatter = formatter,
    ).copy(dayWord = if (isToday) null else dayWord(train.day, state.today))
    val face = when {
        bellState.saving == departure.id -> BellFace.WAITING
        !isOn -> BellFace.OFF
        crossed -> BellFace.CROSSED
        else -> BellFace.ON
    }
    val time = formatter.time(departure.trip.scheduledDeparture)
    DepartureCardView(
        card = card,
        pose = DeparturePlay.Card.rest(card.isDeparted),
        onOpen = { model.open(item) },
        bell = ca.traintimes.app.schedule.CardBell(
            face = face,
            label = stringResource(if (isOn) R.string.alert_bell_label_on else R.string.alert_bell_label, time),
            shakes = bellState.shakes[departure.id] ?: 0,
            tag = "alerts.bell.${item.rule.tripId}",
            onTap = { model.tapBell(item) },
        ),
        footer = { DaysRow(item.rule, isOn, ownDay = train.day.isoWeekday) },
        footerAccessory = { SeeTrainsPill(onSeeTrains) },
        tag = "alerts.card.${item.rule.tripId}",
    )
}

/** An alert whose train is not in the timetable on its days: its time and route words, and See trains. */
@Composable
private fun NoTrainCard(item: AlertsViewModel.Item, onSeeTrains: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(TTColor.surface, androidx.compose.foundation.shape.RoundedCornerShape(ca.traintimes.app.design.TTRadius.lg))
            .padding(start = TTSpace.s4, end = 10.dp, top = TTSpace.s3, bottom = TTSpace.s3)
            .testTag("alerts.card.${item.rule.tripId}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.alerts_no_train), style = TTFont.subhead, color = TTColor.inkSecondary, modifier = Modifier.weight(1f))
        SeeTrainsPill(onSeeTrains)
    }
}

/** The days row (board 53): seven 8 dp dots, Monday first, lit in accent (a one-day alert's own day a ring), and its words. */
@Composable
private fun DaysRow(rule: AlertRule, isOn: Boolean, ownDay: Int) {
    val lit = if (isOn) TTColor.accent else TTColor.inkTertiary
    val off = TTColor.inkTertiary.copy(alpha = 0.3f)
    val words = when {
        !isOn -> stringResource(R.string.alerts_days_off)
        rule.kind == AlertRule.Kind.THIS_TRIP -> stringResource(R.string.alerts_days_once)
        else -> AlertDays.cardWords(rule.weekdays).orEmpty()
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 132.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (day in AlertDays.WEEK) {
                val modifier = Modifier.padding(start = if (day == 6) 4.dp else 0.dp).size(8.dp)
                when {
                    rule.kind == AlertRule.Kind.REPEATING && day in rule.weekdays -> Box(modifier.background(lit, CircleShape))
                    rule.kind == AlertRule.Kind.THIS_TRIP && day == ownDay -> Canvas(modifier) {
                        drawCircle(lit, radius = size.minDimension / 2 - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                    }
                    else -> Box(modifier.background(off, CircleShape))
                }
            }
        }
        Text(
            words,
            style = TTFont.subhead.copy(letterSpacing = (-0.2).sp),
            color = if (isOn) TTColor.ink else TTColor.inkSecondary,
            maxLines = 1,
            modifier = Modifier.padding(start = TTSpace.s2),
        )
    }
}

/** The 32 dp "See trains" pill (44 dp target) with the Schedule tab's glyph, accent on the raised fill; Tick in its model. */
@Composable
private fun SeeTrainsPill(onTap: () -> Unit) {
    TTButton(feel = null, onClick = onTap, modifier = Modifier.height(TTSize.targetMin).testTag("alerts.seeTrains")) {
        Row(
            Modifier.height(32.dp).background(TTColor.surfaceRaised, CircleShape).padding(start = 10.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AppSymbol(16.dp, TTColor.accent)
            Text(
                stringResource(R.string.alerts_see_trains),
                style = TTFont.subhead.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
                color = TTColor.accent,
                maxLines = 1,
            )
        }
    }
}

/** The route over its cards (board 53, option A): the origin ring, its name, three dots, the accent pin, the destination. */
@Composable
private fun AlertRouteLabel(route: Route) {
    val style = TTFont.subhead.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val accent = TTColor.accent
    val ring = TTColor.inkSecondary
    val dots = TTColor.inkTertiary
    Row(
        Modifier.fillMaxWidth().height(20.dp).padding(start = TTSpace.s4, end = 10.dp).semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(12.dp)) { drawCircle(ring, radius = size.minDimension / 2 - 1.25.dp.toPx(), style = Stroke(2.5.dp.toPx())) }
        Spacer(Modifier.width(6.dp))
        Text(route.from.name, style = style, color = TTColor.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Row(Modifier.padding(start = TTSpace.s2, end = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(3) { Box(Modifier.size(3.dp).background(dots, CircleShape)) }
        }
        Canvas(Modifier.size(18.dp)) { drawPath(pinPath(Offset.Zero, size.minDimension / 24f), accent) }
        Spacer(Modifier.width(3.dp))
        Text(route.to.name, style = style, color = TTColor.ink, maxLines = 1)
        Spacer(Modifier.weight(1f))
        route.line?.let { LineTile(it, small = true) }
    }
}

/** No alerts: the lead, then the next three trains of Schedule's route today with real bells; with none, See trains. */
@Composable
private fun Empty(
    state: AlertsViewModel.State,
    formatter: TimeFormatter,
    model: AlertsViewModel,
    bell: (ca.traintimes.shared.models.Trip, Route) -> ca.traintimes.app.schedule.CardBell,
    onSeeSchedule: () -> Unit,
) {
    Text(
        stringResource(R.string.alerts_empty_lead),
        style = TTFont.subhead,
        color = TTColor.inkSecondary,
        modifier = Modifier.padding(bottom = TTSpace.s1).testTag("alerts.empty"),
    )
    val suggestions = state.suggestions
    if (suggestions == null || suggestions.departures.isEmpty()) {
        TTButton(
            feel = null,
            onClick = {
                model.seeTrainsEmpty()
                onSeeSchedule()
            },
            modifier = Modifier.height(TTSize.targetMin).testTag("alerts.seeTrains"),
        ) {
            Text(stringResource(R.string.alerts_see_trains), style = TTFont.headline, color = TTColor.accent)
        }
        return
    }
    AlertRouteLabel(suggestions.route)
    for (departure in suggestions.departures) Suggestion(departure, suggestions.route, state, formatter, model, bell)
}

@Composable
private fun Suggestion(
    departure: Departure,
    route: Route,
    state: AlertsViewModel.State,
    formatter: TimeFormatter,
    model: AlertsViewModel,
    bell: (ca.traintimes.shared.models.Trip, Route) -> ca.traintimes.app.schedule.CardBell,
) {
    val card = DepartureCard.of(
        departure,
        isNext = false,
        nextUsableBelow = false,
        awaitsPlatform = false,
        isDeparted = false,
        isBoarding = departure.isBoarding(state.now),
        now = state.now,
        formatter = formatter,
    )
    DepartureCardView(
        card = card,
        pose = DeparturePlay.Card.rest(false),
        onOpen = { model.openSuggestion(departure) },
        bell = bell(departure.trip, route),
        tag = "alerts.next.${departure.trip.key.tripId}",
    )
}
