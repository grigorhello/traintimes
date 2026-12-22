package ca.traintimes.app.route

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import ca.traintimes.app.R
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.RouteCard
import ca.traintimes.app.design.RouteCardPicking
import ca.traintimes.app.design.RouteStop
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.play
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.rules.StationSuggestions.Field
import kotlinx.coroutines.launch

/**
 * The route form behind the first launch's "Search stations" (the iPhone's `RouteFormView`, D54): "Choose a route", the
 * route card whose names open the picker under it, then "Show trains" and the footnote, which step aside while a field
 * is picked. Android's back closes the picker, then goes back a step.
 */
@Composable
fun RouteFormScreen(form: RouteForm, onShowTrains: (Route) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by form.state.collectAsState()
    val haptics = LocalHaptics.current
    val scope = rememberCoroutineScope()
    val plays = LocalPlaysLaunchMotion.current
    BackHandler {
        haptics.play(HapticMoment.PRESS)
        if (state.isPicking) form.closeStations() else onBack()
    }
    Column(
        modifier
            .fillMaxSize()
            .background(TTColor.canvas)
            .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TTSpace.s6)
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = TTSpace.s5),
        verticalArrangement = Arrangement.spacedBy(TTSpace.s4),
    ) {
        Text(
            text = stringResource(R.string.route_choose),
            style = TTFont.largeTitle,
            color = TTColor.ink,
            modifier = Modifier.semantics { heading() }.testTag("route.title"),
        )
        Column(Modifier.weight(1f, fill = false)) {
            RouteCard(
                from = state.from?.name,
                to = state.to?.name,
                fromPlaceholder = stringResource(R.string.route_choose_from),
                toPlaceholder = stringResource(R.string.route_choose_to),
                fromTag = "route.from",
                toTag = "route.to",
                onTap = { form.open(if (it == RouteStop.FROM) Field.FROM else Field.TO) },
                picking = if (state.isPicking) {
                    RouteCardPicking(
                        stop = if (state.field == Field.FROM) RouteStop.FROM else RouteStop.TO,
                        query = state.query,
                        current = state.pickingStationName,
                        placeholder = stringResource(if (state.field == Field.FROM) R.string.route_choose_from else R.string.route_choose_to),
                        cancelTag = "route.cancel",
                        cancelLabel = stringResource(R.string.button_cancel),
                        onQuery = form::setQuery,
                        onSubmit = { form.pickFirstMatch() },
                        onCancel = form::closeStations,
                    )
                } else {
                    null
                },
                swapTag = "route.swap",
                swapLabel = stringResource(R.string.route_swap),
                canSwap = state.canSwap,
                onSwap = form::swap,
            )
            AnimatedVisibility(
                visible = state.isPicking,
                enter = if (plays) expandVertically(LaunchMotion.Spring(0.46, 0.82).spec<IntSize>(), expandFrom = Alignment.Top) + fadeIn(tween(120)) else fadeIn(tween(0)),
                exit = if (plays) shrinkVertically(LaunchMotion.close<IntSize>(), shrinkTowards = Alignment.Top) + fadeOut(tween(88, delayMillis = 132)) else fadeOut(tween(0)),
                modifier = Modifier.weight(1f, fill = false).padding(bottom = TTSpace.s3),
            ) {
                StationPickerPanel(
                    state = state,
                    onPick = { form.pick(it) },
                    onPickRoute = form::choose,
                    onCancel = form::closeStations,
                    modifier = Modifier.attachedShadow(),
                )
            }
        }
        if (!state.isPicking) {
            if (state.isSameStation) {
                Text(
                    text = stringResource(R.string.route_same_station),
                    style = TTFont.footnote,
                    color = TTColor.cancelInk,
                    modifier = Modifier.testTag("route.sameStation"),
                )
            }
            // Silent at the tap: Rail joint answers as the first trains land (`HapticMoment.FIRST_TRAINS`, D100).
            PrimaryButton(
                text = stringResource(R.string.button_show_trains),
                feel = null,
                onClick = { scope.launch { form.route()?.let(onShowTrains) } },
                enabled = state.canShowTrains,
                modifier = Modifier.fillMaxWidth().testTag("route.showTrains"),
            )
            Text(
                text = stringResource(R.string.route_footnote),
                style = TTFont.footnote,
                color = TTColor.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = TTSpace.s3),
            )
        }
    }
}
