package ca.traintimes.app.alerts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalResources
import ca.traintimes.app.R
import ca.traintimes.app.schedule.CardBell
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Trip

/**
 * The bells of a list of cards (Schedule's timeline, the My trains tab's suggestions): each from the one lookup
 * (`AlertRules.alert`, D70) and the bells' own state, redrawn as either changes. [tag] names a bell for UI tests.
 */
@Composable
fun rememberCardBells(bells: AlertBellModel, formatter: TimeFormatter, tag: (Trip) -> String): (Trip, Route) -> CardBell {
    val snapshot by bells.rules.snapshot.collectAsState()
    val state by bells.state.collectAsState()
    val resources = LocalResources.current
    return { trip, route ->
        val face = bells.bell(trip, route, snapshot, state)
        val time = formatter.time(trip.scheduledDeparture)
        CardBell(
            face = face,
            label = resources.getString(if (face == BellFace.ON) R.string.alert_bell_label_on else R.string.alert_bell_label, time),
            shakes = state.shakes[trip.key] ?: 0,
            tag = tag(trip),
            onTap = { bells.tap(trip, route) },
        )
    }
}
