package ca.traintimes.app.app

import androidx.lifecycle.ViewModel
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.app.route.RouteStore
import ca.traintimes.shared.models.Route
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The app's root state (the iPhone's `RootView`): the saved route, and with none the first launch (TT-206, D94).
 * `coldStartRoute` is the route the launch opened with, which plays Bloom's fold over Schedule once.
 */
class AppModel(private val store: RouteStore, private val haptics: HapticPlaying) : ViewModel() {
    private val _route = MutableStateFlow(store.load())
    val route: StateFlow<Route?> = _route.asStateFlow()

    /** The first route, picked on the welcome's step 2: saved, counted, and Rail joint as the first trains land (D100). */
    fun setFirstRoute(route: Route) {
        if (_route.value != null) return
        store.save(route)
        _route.value = route
        Analytics.track(AnalyticsEvent.routeSet(route, isFirst = true))
        haptics.play(HapticMoment.FIRST_TRAINS)
    }
}
