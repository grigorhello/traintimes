package ca.traintimes.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import ca.traintimes.app.R
import ca.traintimes.app.design.LineTile
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTSpace
import ca.traintimes.shared.models.Route

/**
 * Schedule's place until Schedule is built (TT-304): the name and one line, and once the welcome has set it, the route
 * with its line's tile.
 */
@Composable
fun PlaceholderScreen(modifier: Modifier = Modifier, route: Route? = null) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TTColor.canvas)
            .safeDrawingPadding()
            .padding(TTSpace.s6)
            .testTag("schedule.placeholder"),
        verticalArrangement = Arrangement.spacedBy(TTSpace.s2, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (route != null) {
            route.line?.let { LineTile(it) }
            Text(
                text = stringResource(R.string.schedule_route_title, route.from.name, route.to.name),
                style = TTFont.route,
                color = TTColor.ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("schedule.route"),
            )
        } else {
            Text(text = stringResource(R.string.app_name), style = TTFont.appTitle, color = TTColor.ink)
        }
        Text(text = stringResource(R.string.placeholder_line), style = TTFont.body, color = TTColor.inkSecondary)
    }
}
