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
import ca.traintimes.app.schedule.ScheduleScreen
import ca.traintimes.app.schedule.ScheduleViewModel
import ca.traintimes.app.tripdetails.TripDetailsViewModel
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LaunchPace
import ca.traintimes.app.welcome.LaunchSplash
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.app.welcome.WelcomeFlow
import ca.traintimes.app.welcome.WelcomeViewModel
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.TripKey

/**
 * The app's root (the iPhone's `RootView`, as far as Android has come): with no route the first launch, Bloom becoming
 * the welcome; with one Schedule (TT-303, TT-304), with Bloom folding over it on a cold start: its trains cascade in and
 * Now plays as it lifts.
 * Each screen is named for `$screen` as it shows.
 */
@Composable
fun TrainTimesApp(
    app: AppModel,
    welcome: WelcomeViewModel,
    schedule: ScheduleViewModel,
    pace: LaunchPace,
    coldStart: Boolean,
    modifier: Modifier = Modifier,
    /** Makes Trip details' model for the train a card tap opened (TT-305); nothing opens without it. */
    tripDetails: ((TripKey, Route) -> TripDetailsViewModel)? = null,
) {
    val route by app.route.collectAsState()
    val plays = LocalPlaysLaunchMotion.current
    // Bloom folds over Schedule once, on a cold start that opened with a saved route.
    var splash by remember { mutableStateOf(coldStart && plays && route != null) }
    Box(modifier.fillMaxSize()) {
        if (route == null) {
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
            ScheduleScreen(schedule, tripDetails = tripDetails)
            if (splash) {
                LaunchSplash(
                    timing = pace.timing,
                    onBloomPlayed = pace::recordPlayed,
                    onFold = {
                        val ready = schedule.state.value.content != ScheduleViewModel.Content.Loading
                        Analytics.track(AnalyticsEvent.launchSplashEnded(scheduleReady = ready, full = pace.pace == LaunchMotion.Pace.FULL))
                        schedule.setSplashCovers(false)
                    },
                    onFinish = {
                        schedule.setSplashCovers(false)
                        splash = false
                    },
                )
            }
        }
    }
}
