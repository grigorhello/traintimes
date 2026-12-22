package ca.traintimes.app.app

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import ca.traintimes.app.direction.DirectionCapsule
import ca.traintimes.app.direction.DirectionCapsuleStage
import ca.traintimes.app.direction.LocalDirectionLook
import ca.traintimes.app.feedback.FeedbackAccess
import ca.traintimes.app.feedback.FeedbackSheet
import ca.traintimes.app.feedback.FeedbackViewModel
import ca.traintimes.app.feedback.LocalFeedback
import ca.traintimes.app.schedule.ScheduleScreen
import ca.traintimes.app.schedule.ScheduleViewModel
import ca.traintimes.app.settings.SettingsScreen
import ca.traintimes.app.settings.SettingsViewModel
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
    /** The Settings tab (TT-307). */
    settings: SettingsViewModel? = null,
    /** The app's feedback: the nudge and the sheet (TT-307); no Feedback button without it. */
    feedback: FeedbackAccess? = null,
    /** Makes the model of a feedback sheet as it opens. */
    feedbackModel: (() -> FeedbackViewModel)? = null,
) {
    CompositionLocalProvider(LocalFeedback provides feedback) {
        Root(app, welcome, schedule, pace, coldStart, modifier, tripDetails, alerts, settings)
        if (feedback?.isOpen == true && feedbackModel != null) {
            val model = remember(feedback.source) { feedbackModel() }
            FeedbackSheet(model, onClose = feedback::close)
        }
    }
}

@Composable
private fun Root(
    app: AppModel,
    welcome: WelcomeViewModel,
    schedule: ScheduleViewModel,
    pace: LaunchPace,
    coldStart: Boolean,
    modifier: Modifier,
    tripDetails: ((TripKey, Route, String?) -> TripDetailsViewModel)?,
    alerts: AlertsViewModel?,
    settings: SettingsViewModel?,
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
                Tabs(app, schedule, alerts, settings, scheduleTrip, tripDetails)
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
 * Schedule, My trains and Settings under the tab bar (D164 (c)), each keeping its place while another shows. Schedule's
 * tab tapped again goes back to Now (`back_to_now` from `tab`); Android's back on another tab returns to Schedule
 * (D164 (f)).
 * The bells' capsule shows over either, above the bar, and their notifications-off sheet (D71, D157).
 */
@Composable
private fun Tabs(
    app: AppModel,
    schedule: ScheduleViewModel,
    alerts: AlertsViewModel,
    settings: SettingsViewModel?,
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
        Analytics.screen(
            when (tab) {
                Tab.SCHEDULE -> AnalyticsScreen.SCHEDULE
                Tab.ALERTS -> AnalyticsScreen.ALERTS
                Tab.SETTINGS -> AnalyticsScreen.SETTINGS
            },
        )
    }
    BackHandler(enabled = tab != Tab.SCHEDULE) { app.showTab(Tab.SCHEDULE) }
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
                    Tab.SETTINGS -> settings?.let { SettingsScreen(it) }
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
            // Nearest station first's capsule (TT-315, D116) on the same stage, while no bell's capsule is up.
            LocalDirectionLook.current?.let { look ->
                val direction by look.capsule.shown.collectAsState()
                DirectionCapsuleStage(
                    capsule = direction.takeIf { tab == Tab.SCHEDULE && bellState.capsule == null },
                    onAction = { if (direction?.kind is DirectionCapsule.Kind.Turned) look.undo() else look.switchRoute() },
                    onHold = look::holdCapsule,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = TTSpace.s3),
                )
            }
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
