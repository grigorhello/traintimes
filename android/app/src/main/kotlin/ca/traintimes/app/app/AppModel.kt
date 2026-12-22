package ca.traintimes.app.app

import androidx.lifecycle.ViewModel
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteStore
import ca.traintimes.shared.models.Route
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The route on screen and the ways the rider changes it (the iPhone's `ScheduleViewModel.show` and `swap`). */
interface RouteShowing {
    val route: StateFlow<Route?>
    val recents: RecentRoutes

    /** A route the rider picked: saved, put first in Recent and counted as `route_set`. */
    fun show(route: Route)

    /**
     * The swap button: From and To trade places, saved and recorded as a pick is; Tap as the names land. [auto] is what
     * Nearest station first stood at, for `route_swapped` (TT-315).
     */
    fun swap(auto: String? = null)

    /** A train's link (My trains' See trains, a notification): its route, saved and recorded, not counted as picked. */
    fun follow(route: Route) = show(route)

    /** Automatic direction turned the route (TT-315, D116): saved and recorded in Recent, silent, no event. */
    fun turn(route: Route) = follow(route)
}

/** The tabs (D164 (c)): Schedule, My trains and Settings (TT-307). */
enum class Tab { SCHEDULE, ALERTS, SETTINGS }

/**
 * The app's root state (the iPhone's `RootView`): the saved route, and with none the first launch (TT-206, D94).
 * `coldStartRoute` is the route the launch opened with, which plays Bloom's fold over Schedule once.
 */
class AppModel(
    private val store: RouteStore,
    private val haptics: HapticPlaying,
    override val recents: RecentRoutes = RecentRoutes(null),
) : ViewModel(), RouteShowing {
    private val _route = MutableStateFlow(store.load())
    override val route: StateFlow<Route?> = _route.asStateFlow()

    /** The first route, picked on the welcome: saved, counted, and Rail joint as the first trains land (D100). */
    fun setFirstRoute(route: Route) {
        if (_route.value != null) return
        set(route)
        Analytics.track(AnalyticsEvent.routeSet(route, isFirst = true))
        haptics.play(HapticMoment.FIRST_TRAINS)
    }

    override fun show(route: Route) {
        Analytics.track(AnalyticsEvent.routeSet(route, isFirst = _route.value == null))
        set(route)
    }

    override fun swap(auto: String?) {
        val route = _route.value ?: return
        haptics.play(HapticMoment.SWAP)
        Analytics.track(AnalyticsEvent.routeSwapped(auto))
        set(Route(from = route.to, to = route.from, line = route.line))
    }

    override fun follow(route: Route) {
        if (route != _route.value) set(route)
    }

    override fun turn(route: Route) {
        if (route != _route.value) set(route)
    }

    private val _tab = MutableStateFlow(Tab.SCHEDULE)
    val tab: StateFlow<Tab> = _tab.asStateFlow()

    fun showTab(tab: Tab) {
        _tab.value = tab
    }

    private fun set(route: Route) {
        store.save(route)
        recents.record(route)
        _route.value = route
    }
}
