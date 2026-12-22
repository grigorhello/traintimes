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
import ca.traintimes.app.app.TrainTimesApp
import ca.traintimes.app.design.AndroidHaptics
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.welcome.LaunchPace
import ca.traintimes.app.welcome.WelcomeViewModel
import ca.traintimes.shared.models.SystemClock

class MainActivity : ComponentActivity() {
    private val haptics by lazy { AndroidHaptics(this) }
    private val preferences by lazy { getSharedPreferences("traintimes", Context.MODE_PRIVATE) }
    private val app: AppModel by viewModels { factory { AppModel(RouteStore(preferences), haptics) } }
    private val welcome: WelcomeViewModel by viewModels { factory { WelcomeViewModel(SystemClock, haptics) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Analytics.tracker == null) PostHogAnalytics.start(this)?.let(Analytics::start)
        val pace = LaunchPace(preferences)
        val coldStart = savedInstanceState == null
        setContent {
            TrainTimesTheme {
                CompositionLocalProvider(LocalHaptics provides haptics) {
                    TrainTimesApp(app = app, welcome = welcome, pace = pace, coldStart = coldStart)
                }
            }
        }
    }

    // Only while on screen (D154, D95): analytics that say the rider saw something, and every feel.
    override fun onStart() {
        super.onStart()
        haptics.shown(window.decorView)
        Analytics.sceneChanged(onScreen = true)
    }

    override fun onStop() {
        haptics.hidden()
        Analytics.sceneChanged(onScreen = false)
        super.onStop()
    }
}

private inline fun <T : ViewModel> factory(crossinline make: () -> T) = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <V : ViewModel> create(modelClass: Class<V>): V = make() as V
}
