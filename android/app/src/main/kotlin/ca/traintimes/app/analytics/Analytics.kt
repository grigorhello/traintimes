package ca.traintimes.app.analytics

import ca.traintimes.shared.models.Route

/**
 * One product analytics event (the iPhone's `AnalyticsEvent`, TT-208, D92): a snake_case name and flat properties, each
 * listed in `docs/ANALYTICS.md`. Anonymous: no name, email, token, installation id, location or typed text.
 */
data class AnalyticsEvent(val name: String, val properties: Map<String, Any> = emptyMap()) {
    /** Says the rider saw something (TT-285, D154): it goes only while the app is on screen. */
    val saysSeen: Boolean get() = name in SEEN_ON_SCREEN

    companion object {
        val SEEN_ON_SCREEN = setOf(
            "launch_splash_ended", "offline_shown", "boarding_shown", "train_departed", "weather_unavailable",
            "feedback_nudge_shown", "refund_strip_shown", "schedule_hitch", "first_train_strip_shown",
        )

        /** A route shown on Schedule by the rider's choice; here the first one, from the welcome (TT-206). */
        fun routeSet(route: Route, isFirst: Boolean): AnalyticsEvent = AnalyticsEvent(
            "route_set",
            buildMap {
                put("from", route.from.id)
                put("to", route.to.id)
                put("is_first", isFirst)
                route.line?.let { put("line", it.id) }
            },
        )

        /** The swap button, on Schedule's route card and on the route form (no `auto` on Android yet: TT-315). */
        fun routeSwapped(): AnalyticsEvent = AnalyticsEvent("route_swapped")

        /** Another day picked on the day strip: `offset` days from today, -1 is yesterday (TT-160). */
        fun dayChanged(offset: Int): AnalyticsEvent = AnalyticsEvent("day_changed", mapOf("offset" to offset))

        /** The Bloom splash lifts over Schedule on a cold start with a saved route (TT-227). */
        fun launchSplashEnded(scheduleReady: Boolean, full: Boolean) =
            AnalyticsEvent("launch_splash_ended", mapOf("schedule_ready" to scheduleReady, "full" to full))
    }
}

/** The screens `$screen` names, as the iPhone names them. */
enum class AnalyticsScreen(val id: String) {
    SCHEDULE("schedule"),
    /** The first launch (TT-206, D94): the welcome and its two steps. */
    WELCOME("welcome"),
    ROUTE_FORM("route_form"),
    ALERTS("alerts"),
    SETTINGS("settings"),
    TRIP_DETAILS("trip_details"),
    LINE_NOTICES("line_notices"),
}

/** Where the analytics go: PostHog in release builds ([PostHogAnalytics]), a recorder in tests, nothing elsewhere. */
interface AnalyticsTracking {
    fun track(event: AnalyticsEvent)
    fun screen(screen: AnalyticsScreen)
}

/**
 * The one tracker for the app (the iPhone's `Analytics`), silent until the app starts PostHog. Only while on screen
 * (TT-285, D154): `$screen` and every event that says the rider saw something go only while the activity is started;
 * nothing is kept to send later. Called on the main thread.
 */
object Analytics {
    /** Set by hand (tests) it follows no screen, so everything goes; [start] follows the activity. */
    var tracker: AnalyticsTracking? = null
        set(value) {
            field = value
            sceneOnScreen = null
            screenSent = null
        }

    /** The screen on top, as last named by [screen]. */
    var currentScreen: AnalyticsScreen? = null
        private set

    private var sceneOnScreen: Boolean? = null
    private var screenSent: AnalyticsScreen? = null

    /** The rider can see the app: true where nothing is followed. */
    val isOnScreen: Boolean get() = sceneOnScreen ?: true

    /** The launch's tracker, following the activity: nothing is on screen until it starts. */
    fun start(tracker: AnalyticsTracking) {
        this.tracker = tracker
        sceneOnScreen = false
    }

    fun track(event: AnalyticsEvent) {
        if (!isOnScreen && event.saysSeen) return
        tracker?.track(event)
    }

    fun screen(screen: AnalyticsScreen) {
        currentScreen = screen
        if (!isOnScreen) return
        screenSent = screen
        tracker?.screen(screen)
    }

    /**
     * The activity started or stopped. Coming on screen names the screen on top unless it was the last one sent, so a
     * return to the same screen names nothing, as on the iPhone.
     */
    fun sceneChanged(onScreen: Boolean) {
        if (sceneOnScreen == null) return
        sceneOnScreen = onScreen
        val current = currentScreen
        if (onScreen && current != null && current != screenSent) screen(current)
    }

    /** Back to a fresh launch, for tests. */
    fun reset() {
        tracker = null
        currentScreen = null
    }
}
