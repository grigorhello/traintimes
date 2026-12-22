package ca.traintimes.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import ca.traintimes.app.alerts.AlertsViewModel
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.analytics.PostHogAnalytics
import ca.traintimes.app.app.AppModel
import ca.traintimes.app.app.ScheduleDependencies
import ca.traintimes.app.app.Tab
import ca.traintimes.app.app.TestingSettings
import ca.traintimes.app.app.TrainTimesApp
import ca.traintimes.app.design.AndroidHaptics
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.feedback.FeedbackAccess
import ca.traintimes.app.feedback.FeedbackContext
import ca.traintimes.app.feedback.FeedbackNudge
import ca.traintimes.app.feedback.FeedbackViewModel
import ca.traintimes.app.push.NotificationLink
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.schedule.DismissedNotices
import ca.traintimes.app.schedule.ScheduleViewModel
import ca.traintimes.app.settings.SettingsViewModel
import ca.traintimes.app.tripdetails.AndroidMaps
import ca.traintimes.app.tripdetails.TripDetailsViewModel
import ca.traintimes.app.welcome.LaunchPace
import ca.traintimes.app.welcome.WelcomeViewModel
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.feedback.HttpFeedbackSender
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.schedule.GoNetworkStations

class MainActivity : ComponentActivity() {
    private val haptics by lazy { AndroidHaptics(this) }
    private val process by lazy { application as TrainTimesApplication }
    private val preferences by lazy { process.preferences }
    private val app: AppModel by viewModels { factory { AppModel(RouteStore(preferences), haptics, RecentRoutes(preferences)) } }
    private val welcome: WelcomeViewModel by viewModels {
        factory { WelcomeViewModel(SystemClock, haptics, GoNetworkStations, app.recents) }
    }
    /** A cold start with a saved route opens Schedule under the launch splash: its arrival plays from the lift. */
    private var opensUnderSplash = false
    /** The schedule, live status and clock every screen reads (Demo trains and Mock time wrapped in, TT-304). */
    private val data by lazy { ScheduleDependencies.app(applicationContext, testing) }
    /** Settings › Testing (TT-307): debug builds only, so a release build reads every setting off. */
    private val testing by lazy { TestingSettings(preferences, enabled = BuildConfig.DEBUG) }
    /** The Feedback button's nudge, one per app (TT-228, D112), and the sheet it opens. */
    private val nudge by lazy { FeedbackNudge(preferences, SystemClock, playsByItself = true) }
    private val feedback by lazy { FeedbackAccess(nudge) }
    private val schedule: ScheduleViewModel by viewModels {
        factory {
            ScheduleViewModel(
                routes = app,
                repository = data.repository,
                stations = GoNetworkStations,
                dismissed = DismissedNotices(preferences),
                clock = data.clock,
                haptics = haptics,
                playsArrival = true,
                splashCovers = opensUnderSplash,
            )
        }
    }

    /** My trains (TT-306): the tab, and the bells Schedule's cards share with it. */
    private val alerts: AlertsViewModel by viewModels {
        factory { AlertsViewModel(process.alerts, data.repository, data.clock, haptics, shownRoute = { app.route.value }) }
    }

    /** The Settings tab (TT-307). */
    private val settings: SettingsViewModel by viewModels {
        factory {
            val info = packageManager.getPackageInfo(packageName, 0)
            SettingsViewModel(
                rules = process.alerts,
                testing = testing,
                nudge = nudge,
                haptics = haptics,
                clock = data.clock,
                version = info.versionName.orEmpty(),
                build = info.longVersionCode.toString(),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Analytics.tracker == null) PostHogAnalytics.start(this)?.let(Analytics::start)
        process.permissions.attach(this)
        val pace = LaunchPace(preferences)
        // A notification's tap opens its train at once: no splash over it.
        val coldStart = savedInstanceState == null && NotificationLink.of(intent) == null
        opensUnderSplash = coldStart && app.route.value != null
        setContent {
            TrainTimesTheme {
                CompositionLocalProvider(LocalHaptics provides haptics) {
                    TrainTimesApp(
                        app = app,
                        welcome = welcome,
                        schedule = schedule,
                        pace = pace,
                        coldStart = coldStart,
                        tripDetails = { key, route, alertId ->
                            TripDetailsViewModel(
                                key, route, data.repository, data.clock, haptics, AndroidMaps(this), schedule.boardingShown,
                                bells = alerts.bells.sibling(),
                                alertId = alertId,
                            )
                        },
                        alerts = alerts,
                        settings = settings,
                        feedback = feedback,
                        feedbackModel = {
                            FeedbackViewModel(HttpFeedbackSender(ScheduleDependencies.Http), FeedbackContext.of(applicationContext), haptics)
                        },
                    )
                }
            }
        }
        if (savedInstanceState == null) openNotification(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openNotification(intent)
    }

    /**
     * A notification's tap (the iPhone's `AppRouter.open`, TT-144, D39): a train's change opens its Trip details over
     * Schedule on its route and day; a usual train's change opens My trains (`notification_opened`, `trip_opened`).
     */
    private fun openNotification(intent: Intent?) {
        val link = NotificationLink.of(intent) ?: return
        NotificationLink.consume(intent)
        Analytics.track(AnalyticsEvent.notificationOpened(kind = "alert"))
        when (link) {
            is NotificationLink.Alerts -> app.showTab(Tab.ALERTS)
            is NotificationLink.Train -> {
                app.showTab(Tab.SCHEDULE)
                val route = routeOf(link.originId, link.destinationId) ?: return
                val today = ServiceDay.containing(data.clock.now())
                Analytics.track(AnalyticsEvent.tripOpened(source = "notification", isToday = link.key.serviceDay == today))
                Analytics.screen(AnalyticsScreen.TRIP_DETAILS)
                schedule.land(route, link.key.serviceDay, open = link.key)
            }
        }
    }

    /** The route between two stations by id: the saved one when it is that route, else from the network. */
    private fun routeOf(originId: String, destinationId: String): Route? {
        app.route.value?.takeIf { it.from.id == originId && it.to.id == destinationId }?.let { return it }
        val from = GoNetwork.stations.firstOrNull { it.id == originId } ?: return null
        val to = GoNetwork.stations.firstOrNull { it.id == destinationId } ?: return null
        return Route(from, to, GoNetwork.lineServing(originId, destinationId))
    }

    // Only while on screen (D154, D95): analytics that say the rider saw something, and every feel.
    override fun onStart() {
        super.onStart()
        haptics.shown(window.decorView)
        Analytics.sceneChanged(onScreen = true)
        // Midnight may have passed while the app was away; then Schedule's arrival, its clock and live status (TT-304).
        if (app.route.value != null) schedule.rollOverIfNeeded()
        schedule.cameToForeground()
        schedule.startLive()
        alerts.cameToForeground()
        nudge.cameToForeground()
    }

    override fun onStop() {
        schedule.stopLive()
        schedule.wentToBackground()
        nudge.wentToBackground()
        haptics.hidden()
        Analytics.sceneChanged(onScreen = false)
        super.onStop()
    }
}

private inline fun <T : ViewModel> factory(crossinline make: () -> T) = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <V : ViewModel> create(modelClass: Class<V>): V = make() as V
}
