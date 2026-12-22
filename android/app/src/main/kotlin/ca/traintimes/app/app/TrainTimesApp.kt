package ca.traintimes.app.app

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import ca.traintimes.app.alerts.AlertCapsuleStage
import ca.traintimes.app.alerts.AlertsScreen
import ca.traintimes.app.alerts.AlertsViewModel
import ca.traintimes.app.alerts.NotificationPermission
import ca.traintimes.app.alerts.NotificationsOffSheet
import ca.traintimes.app.alerts.NotificationsSheetSource
import ca.traintimes.app.alerts.runCapsuleAction
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.schedule.ScheduleScreen
import ca.traintimes.app.schedule.ScheduleViewModel
import ca.traintimes.app.tripdetails.TripDetailsViewModel
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LaunchPace
import ca.traintimes.app.welcome.LaunchSplash
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.app.welcome.WelcomeFlow
import ca.traintimes.app.welcome.WelcomeViewModel
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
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
    /**
     * Makes Trip details' model for the train a card tap opened (TT-305), with the alert My trains opened it from
     * (TT-306); nothing opens without it.
     */
    tripDetails: ((TripKey, Route, String?) -> TripDetailsViewModel)? = null,
    /** My trains (TT-306): the tab bar, the bells and their capsule; Schedule alone without it. */
    alerts: AlertsViewModel? = null,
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
            val scheduleTrip = tripDetails?.let { make -> { key: TripKey, route: Route -> make(key, route, null) } }
            if (alerts == null) {
                LaunchedEffect(Unit) { Analytics.screen(AnalyticsScreen.SCHEDULE) }
                ScheduleScreen(schedule, tripDetails = scheduleTrip)
            } else {
                Tabs(app, schedule, alerts, scheduleTrip, tripDetails)
            }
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

/**
 * Schedule and My trains under the tab bar (D164 (c)), each keeping its place while the other shows. Schedule's tab
 * tapped again goes back to Now (`back_to_now` from `tab`); Android's back on My trains returns to Schedule (D164 (f)).
 * The bells' capsule shows over either, above the bar, and their notifications-off sheet (D71, D157).
 */
@Composable
private fun Tabs(
    app: AppModel,
    schedule: ScheduleViewModel,
    alerts: AlertsViewModel,
    scheduleTrip: ((TripKey, Route) -> TripDetailsViewModel)?,
    tripDetails: ((TripKey, Route, String?) -> TripDetailsViewModel)?,
) {
    val tab by app.tab.collectAsState()
    val bells = alerts.bells
    val bellState by bells.state.collectAsState()
    val snapshot by alerts.rules.snapshot.collectAsState()
    val today = schedule.state.collectAsState().value.today
    val context = LocalContext.current
    val formatter = remember(context) {
        TimeFormatter(TimeFormat.DEVICE, deviceUsesTwentyFourHour = runCatching { DateFormat.is24HourFormat(context) }.getOrDefault(false))
    }
    val holder = rememberSaveableStateHolder()
    LaunchedEffect(tab) {
        // A notification's tap that opened Trip details over Schedule has named that screen already.
        if (tab == Tab.SCHEDULE && schedule.state.value.openedTrip != null) return@LaunchedEffect
        Analytics.screen(if (tab == Tab.SCHEDULE) AnalyticsScreen.SCHEDULE else AnalyticsScreen.ALERTS)
    }
    BackHandler(enabled = tab == Tab.ALERTS) { app.showTab(Tab.SCHEDULE) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars)) {
            holder.SaveableStateProvider(tab) {
                when (tab) {
                    Tab.SCHEDULE -> ScheduleScreen(schedule, tripDetails = scheduleTrip, bells = bells)
                    Tab.ALERTS -> AlertsScreen(
                        model = alerts,
                        formatter = formatter,
                        onSeeTrains = { jump ->
                            app.showTab(Tab.SCHEDULE)
                            schedule.land(jump.route, jump.day)
                        },
                        onSeeSchedule = { app.showTab(Tab.SCHEDULE) },
                        tripDetails = tripDetails,
                    )
                }
            }
            AlertCapsuleStage(
                capsule = bellState.capsule,
                formatter = formatter,
                today = today,
                onAction = { bells.runCapsuleAction(context) },
                onDone = bells::closePanel,
                onDay = bells::toggleDay,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = TTSpace.s3),
            )
        }
        TabBar(
            selected = tab,
            onTab = { picked ->
                if (picked == Tab.SCHEDULE && tab == Tab.SCHEDULE) {
                    Analytics.track(AnalyticsEvent.backToNow("tab"))
                    schedule.backToNow()
                } else {
                    app.showTab(picked)
                }
            },
            warns = snapshot.permission == NotificationPermission.OFF && snapshot.switchedOnCount(today) > 0,
        )
    }
    if (bellState.sheet != null) {
        NotificationsOffSheet(bells, if (tab == Tab.SCHEDULE) NotificationsSheetSource.SCHEDULE else NotificationsSheetSource.ALERTS_TAB)
    }
}
