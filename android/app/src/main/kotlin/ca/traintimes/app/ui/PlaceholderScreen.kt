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
import androidx.compose.ui.res.stringResource
import ca.traintimes.app.R
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTSpace

/** The app's only screen until the welcome (TT-302): the name and one line. */
@Composable
fun PlaceholderScreen(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TTColor.canvas)
            .safeDrawingPadding()
            .padding(TTSpace.s6),
        verticalArrangement = Arrangement.spacedBy(TTSpace.s2, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = stringResource(R.string.app_name), style = TTFont.appTitle, color = TTColor.ink)
        Text(text = stringResource(R.string.placeholder_line), style = TTFont.body, color = TTColor.inkSecondary)
    }
}
