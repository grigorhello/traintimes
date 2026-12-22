package ca.traintimes.app.analytics

import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class AnalyticsTest {
    @After
    fun tearDown() = Analytics.reset()

    @Test
    fun aStartedTrackerSendsNothingSeenUntilTheAppIsOnScreen() {
        val recording = RecordingAnalytics()
        Analytics.start(recording)
        Analytics.screen(AnalyticsScreen.WELCOME)
        Analytics.track(AnalyticsEvent.launchSplashEnded(scheduleReady = true, full = false))
        assertEquals(emptyList<AnalyticsScreen>(), recording.screens)
        assertEquals(emptyList<AnalyticsEvent>(), recording.events)

        // Coming on screen names the screen on top, once.
        Analytics.sceneChanged(onScreen = true)
        assertEquals(listOf(AnalyticsScreen.WELCOME), recording.screens)
        Analytics.sceneChanged(onScreen = false)
        Analytics.sceneChanged(onScreen = true)
        assertEquals(listOf(AnalyticsScreen.WELCOME), recording.screens)
    }

    @Test
    fun workTheRiderDidGoesEvenOffScreen() {
        val recording = RecordingAnalytics()
        Analytics.start(recording)
        val line = GoNetwork.line("LW")!!
        val route = Route(line.stations.first { it.id == "OA" }, GoNetwork.union, line.line)
        Analytics.track(AnalyticsEvent.routeSet(route, isFirst = true))
        assertEquals(
            listOf(AnalyticsEvent("route_set", mapOf("from" to "OA", "to" to "UN", "is_first" to true, "line" to "LW"))),
            recording.events,
        )
    }

    @Test
    fun aTrackerSetByHandFollowsNoScreen() {
        val recording = RecordingAnalytics.install()
        Analytics.track(AnalyticsEvent.launchSplashEnded(scheduleReady = true, full = true))
        assertEquals(listOf("launch_splash_ended"), recording.events.map { it.name })
    }
}
