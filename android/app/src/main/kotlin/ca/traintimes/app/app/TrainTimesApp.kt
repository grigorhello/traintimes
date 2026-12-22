package ca.traintimes.app.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.ui.PlaceholderScreen
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LaunchPace
import ca.traintimes.app.welcome.LaunchSplash
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.app.welcome.WelcomeFlow
import ca.traintimes.app.welcome.WelcomeViewModel

/**
 * The app's root (the iPhone's `RootView`, as far as Android has come): with no route the first launch, Bloom becoming
 * the welcome; with one Schedule, which is still the placeholder (TT-304), with Bloom folding over it on a cold start.
 * Each screen is named for `$screen` as it shows.
 */
@Composable
fun TrainTimesApp(
    app: AppModel,
    welcome: WelcomeViewModel,
    pace: LaunchPace,
    coldStart: Boolean,
    modifier: Modifier = Modifier,
) {
    val route by app.route.collectAsState()
    val plays = LocalPlaysLaunchMotion.current
    // Bloom folds over Schedule once, on a cold start that opened with a saved route.
    var splash by remember { mutableStateOf(coldStart && plays && route != null) }
    Box(modifier.fillMaxSize()) {
        val shown = route
        if (shown == null) {
            LaunchedEffect(Unit) { Analytics.screen(AnalyticsScreen.WELCOME) }
            WelcomeFlow(
                model = welcome,
                onRoute = app::setFirstRoute,
                startsOnSplash = coldStart && plays,
                timing = pace.timing,
                onBloomPlayed = pace::recordPlayed,
            )
        } else {
            LaunchedEffect(Unit) { Analytics.screen(AnalyticsScreen.SCHEDULE) }
            PlaceholderScreen(route = shown)
            if (splash) {
                LaunchSplash(
                    timing = pace.timing,
                    onBloomPlayed = pace::recordPlayed,
                    onFold = {
                        // The placeholder has no loading state: Schedule is ready under the splash until TT-304.
                        Analytics.track(AnalyticsEvent.launchSplashEnded(scheduleReady = true, full = pace.pace == LaunchMotion.Pace.FULL))
                    },
                    onFinish = { splash = false },
                )
            }
        }
    }
}
