package ca.traintimes.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.PostHogAnalytics
import ca.traintimes.app.app.AppModel
import ca.traintimes.app.app.ScheduleDependencies
import ca.traintimes.app.app.TestingSettings
import ca.traintimes.app.app.TrainTimesApp
import ca.traintimes.app.design.AndroidHaptics
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.schedule.DismissedNotices
import ca.traintimes.app.schedule.ScheduleViewModel
import ca.traintimes.app.tripdetails.AndroidMaps
import ca.traintimes.app.tripdetails.TripDetailsViewModel
import ca.traintimes.app.welcome.LaunchPace
import ca.traintimes.app.welcome.WelcomeViewModel
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.schedule.GoNetworkStations

class MainActivity : ComponentActivity() {
    private val haptics by lazy { AndroidHaptics(this) }
    private val preferences by lazy { getSharedPreferences("traintimes", Context.MODE_PRIVATE) }
    private val app: AppModel by viewModels { factory { AppModel(RouteStore(preferences), haptics, RecentRoutes(preferences)) } }
    private val welcome: WelcomeViewModel by viewModels {
        factory { WelcomeViewModel(SystemClock, haptics, GoNetworkStations, app.recents) }
    }
    /** A cold start with a saved route opens Schedule under the launch splash: its arrival plays from the lift. */
    private var opensUnderSplash = false
    /** The schedule, live status and clock every screen reads (Demo trains and Mock time wrapped in, TT-304). */
    private val data by lazy { ScheduleDependencies.app(applicationContext, TestingSettings(preferences)) }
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

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Analytics.tracker == null) PostHogAnalytics.start(this)?.let(Analytics::start)
        val pace = LaunchPace(preferences)
        val coldStart = savedInstanceState == null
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
                        tripDetails = { key, route ->
                            TripDetailsViewModel(key, route, data.repository, data.clock, haptics, AndroidMaps(this), schedule.boardingShown)
                        },
                    )
                }
            }
        }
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
    }

    override fun onStop() {
        schedule.stopLive()
        schedule.wentToBackground()
        haptics.hidden()
        Analytics.sceneChanged(onScreen = false)
        super.onStop()
    }
}

private inline fun <T : ViewModel> factory(crossinline make: () -> T) = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <V : ViewModel> create(modelClass: Class<V>): V = make() as V
}
