package ca.traintimes.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ca.traintimes.app.alerts.NotificationPermission
import ca.traintimes.app.app.Tab
import ca.traintimes.app.app.TabBar
import ca.traintimes.app.app.TestingSettings
import ca.traintimes.app.autoride.AutoRideDepartureReading
import ca.traintimes.app.autoride.AutoRideStore
import ca.traintimes.app.autoride.AutoRideWake
import ca.traintimes.app.autoride.AutoRideWatch
import ca.traintimes.app.autoride.FakeWakes
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.direction.DirectionPermission
import ca.traintimes.app.direction.DirectionStore
import ca.traintimes.app.direction.FakeDirectionLocation
import ca.traintimes.app.feedback.FeedbackAccess
import ca.traintimes.app.feedback.FeedbackNudge
import ca.traintimes.app.feedback.LocalFeedback
import ca.traintimes.app.livecard.LockCardSwitch
import ca.traintimes.app.support.AlertFixtures
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.FakePermissions
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referencePhone
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.AutoRideDemo
import ca.traintimes.shared.onboard.DemoAutoRide
import ca.traintimes.shared.onboard.DemoAutoRideLocation
import ca.traintimes.shared.onboard.DemoDeparture
import ca.traintimes.shared.onboard.DemoTrainPositions
import kotlinx.coroutines.flow.flowOf
import ca.traintimes.shared.schedule.DemoTrains
import ca.traintimes.shared.schedule.MockLive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

/**
 * The Settings tab on Android (TT-307) against the Settings canvas (boards 51 to 54, as far as Android has come) with
 * TT-301's Android choices: the main page with its Feedback button and the tab bar's third tab, with the My trains card
 * while notifications are off, Settings › Testing at rest and in use (Demo trains, Mock time), the Haptics page, and the
 * Lock Screen card's row and page (TT-310). Light and dark.
 */
class SettingsScreenshotTest {
    @get:Rule
    val paparazzi = referencePhone()

    @get:Rule
    val main = MainDispatcherRule()

    private val preferences = MemoryPreferences()
    private val clock = ScheduleFixtures.clock(7, 21)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val nudge = FeedbackNudge(preferences, clock, playsByItself = false)

    private fun model(
        permissions: FakePermissions = FakePermissions(),
        rules: List<AlertRule> = emptyList(),
        lockCard: LockCardSwitch? = null,
        location: FakeDirectionLocation? = null,
        autoRide: AutoRideStore? = null,
        autoRideWake: AutoRideWake? = null,
    ): SettingsViewModel {
        val store = AlertFixtures.rules(scope, permissions = permissions)
        runBlocking { for (rule in rules) store.commit(rule) }
        store.refreshPermission()
        return SettingsViewModel(
            store, TestingSettings(preferences, enabled = true), nudge, FakeHaptics(), clock, "1.0", "1", realClock = clock, lockCard = lockCard,
            direction = location, directionStore = location?.let { DirectionStore(null) }, route = { ScheduleFixtures.route },
            autoRideStore = autoRide, demoAutoRide = autoRide?.let { { _: DemoAutoRide -> } },
            lastChecks = autoRide?.let { flowOf(AutoRideCheck(AutoRideCheck.Outcome.STARTED, secondsAfter = 64, armed = AutoRideCheck.Armed.OPEN)) },
            autoRideWake = autoRideWake,
        )
    }

    /** Ride starts by itself's page (TT-316): on, or off after two Not on it. */
    private fun autoRidePage(turnedOff: Boolean) = model(location = FakeDirectionLocation(), autoRide = autoRideStore(turnedOff)).apply { openAutoRide() }

    private fun autoRideStore(turnedOff: Boolean) = AutoRideStore(MemoryPreferences()).apply {
        if (turnedOff) repeat(2) { recordNotOnIt(clock.now()) }
    }

    /** Settings › Testing with the Automatic ride demo on Boards and the last check (TT-316). */
    private fun demoAutoRide() = model(location = FakeDirectionLocation(), autoRide = autoRideStore(false)).apply {
        open(SettingsViewModel.Page.TESTING)
        setDemoAutoRide(DemoAutoRide.BOARDS)
    }

    @Test fun autoRideOnLight() = autoRidePage(turnedOff = false).let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun autoRideOnDark() = autoRidePage(turnedOff = false).let { model -> shoot(dark = true) { Settings(model) } }
    @Test fun autoRideTurnedOffLight() = autoRidePage(turnedOff = true).let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun autoRideTurnedOffDark() = autoRidePage(turnedOff = true).let { model -> shoot(dark = true) { Settings(model) } }
    /** Ride starts by itself's page with "Also when the app is closed" over its button (TT-318), on with location all the time. */
    private fun appClosedPage(): SettingsViewModel {
        val store = autoRideStore(false).apply { closed = true }
        val day = ServiceDay.calendarDayContaining(clock.now())
        val session = DemoDeparture.Session(day, clock)
        val watch = AutoRideWatch(
            ride = null,
            location = DemoAutoRideLocation(session, DemoAutoRide.BOARDS, scope = null, intervalMs = null),
            departures = AutoRideDepartureReading { _, _, _ -> null },
            positions = DemoTrainPositions(AutoRideDemo.plan(day), clock),
            clock = clock,
            store = store,
            scope = scope,
            lookIntervalMs = null,
        )
        val wake = AutoRideWake(FakeWakes(background = true), watch, store, clock, trains = { emptyList() })
        return model(location = FakeDirectionLocation(), autoRide = store, autoRideWake = wake).apply { openAutoRide() }
    }

    @Test fun appClosedOnLight() = appClosedPage().let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun appClosedOnDark() = appClosedPage().let { model -> shoot(dark = true) { Settings(model) } }

    /** The app's explanation before Android's ask for location all the time (TT-318, D179). */
    @Test fun appClosedSheetLight() = shoot(dark = false) { AtFoot { AppClosedContent(onContinue = {}, onLater = {}) } }
    @Test fun appClosedSheetDark() = shoot(dark = true) { AtFoot { AppClosedContent(onContinue = {}, onLater = {}) } }

    @Test fun demoAutoRideLight() = demoAutoRide().let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun demoAutoRideDark() = demoAutoRide().let { model -> shoot(dark = true) { Settings(model) } }

    /** Nearest station first's page (TT-315): on, or allowed by the rider with Android's location refused. */
    private fun nearestPage(location: FakeDirectionLocation) = model(location = location).apply { openNearestStation() }

    private class LockCard(override val isOff: Boolean) : LockCardSwitch {
        override fun setOff(off: Boolean) = Unit
    }

    private fun lockCardPage(off: Boolean) = model(lockCard = LockCard(off)).apply { openLockCard() }

    private fun notificationsOff(): SettingsViewModel {
        val permissions = FakePermissions()
        val usual = AlertRule.of("usual", AlertRule.Kind.REPEATING, AlertFixtures.trip("0732"), AlertFixtures.route, weekdays = listOf(1, 2, 3, 4, 5))
        return model(permissions, listOf(usual)).also { permissions.current = NotificationPermission.OFF }
    }

    private fun testing(active: Boolean) = model().apply {
        open(SettingsViewModel.Page.TESTING)
        if (active) {
            setDemoTrains(DemoTrains.DELAYS)
            setMockTime(true)
        }
    }

    @Test fun mainLight() = shoot(dark = false) { Settings(model()) }
    @Test fun mainDark() = shoot(dark = true) { Settings(model()) }

    @Test fun notificationsOffLight() = notificationsOff().let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun notificationsOffDark() = notificationsOff().let { model -> shoot(dark = true) { Settings(model) } }

    @Test fun testingLight() = testing(active = false).let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun testingDark() = testing(active = false).let { model -> shoot(dark = true) { Settings(model) } }

    @Test fun testingActiveLight() = testing(active = true).let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun testingActiveDark() = testing(active = true).let { model -> shoot(dark = true) { Settings(model) } }

    @Test fun liveDataLight() = model().apply { open(SettingsViewModel.Page.TESTING); setMockLive(MockLive.BOARDING) }.let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun liveDataDark() = model().apply { open(SettingsViewModel.Page.TESTING); setMockLive(MockLive.BOARDING) }.let { model -> shoot(dark = true) { Settings(model) } }

    // The Lock Screen card (TT-310): its row on the main page, and its page on and off.
    @Test fun lockCardRowLight() = model(lockCard = LockCard(false)).let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun lockCardRowDark() = model(lockCard = LockCard(false)).let { model -> shoot(dark = true) { Settings(model) } }
    @Test fun lockCardOnLight() = lockCardPage(off = false).let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun lockCardOnDark() = lockCardPage(off = false).let { model -> shoot(dark = true) { Settings(model) } }
    @Test fun lockCardOffLight() = lockCardPage(off = true).let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun lockCardOffDark() = lockCardPage(off = true).let { model -> shoot(dark = true) { Settings(model) } }

    @Test fun featuresLight() = model(lockCard = LockCard(false), location = FakeDirectionLocation()).let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun featuresDark() = model(lockCard = LockCard(false), location = FakeDirectionLocation()).let { model -> shoot(dark = true) { Settings(model) } }
    @Test fun nearestStationOnLight() = nearestPage(FakeDirectionLocation()).let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun nearestStationOnDark() = nearestPage(FakeDirectionLocation()).let { model -> shoot(dark = true) { Settings(model) } }
    @Test fun nearestStationNeedsLocationLight() =
        nearestPage(FakeDirectionLocation(DirectionPermission.REFUSED)).let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun nearestStationNeedsLocationDark() =
        nearestPage(FakeDirectionLocation(DirectionPermission.REFUSED)).let { model -> shoot(dark = true) { Settings(model) } }
    @Test fun demoPlaceLight() = demoPlace().let { model -> shoot(dark = false) { Settings(model) } }
    @Test fun demoPlaceDark() = demoPlace().let { model -> shoot(dark = true) { Settings(model) } }

    /** Settings › Testing with Demo place at Union (TT-315), Last look and First-turn intro over the time section. */
    private fun demoPlace() = model(location = FakeDirectionLocation()).apply {
        open(SettingsViewModel.Page.TESTING)
        setDemoPlace("UN")
    }

    @Test fun hapticsLight() = shoot(dark = false) { Box(Modifier.fillMaxSize()) { SettingsHapticsPage(onBack = {}) } }
    @Test fun hapticsDark() = shoot(dark = true) { Box(Modifier.fillMaxSize()) { SettingsHapticsPage(onBack = {}) } }

    /** The tab as the app draws it: the page over the tab bar, Settings selected. */
    @Composable
    private fun Settings(model: SettingsViewModel) {
        Column(Modifier.fillMaxSize()) {
            SettingsScreen(model, modifier = Modifier.weight(1f))
            TabBar(Tab.SETTINGS, onTab = {}, warns = false)
        }
    }

    /** A bottom sheet's content over the dimmed page, as Android draws the sheet. */
    @Composable
    private fun AtFoot(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(TTColor.surface, RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet))
                    .padding(top = 22.dp, bottom = 34.dp),
            ) {
                content()
            }
        }
    }

    private fun shoot(dark: Boolean, content: @Composable () -> Unit) {
        if (dark) paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.dark)
        val feedback = FeedbackAccess(nudge)
        paparazzi.snapshot {
            TrainTimesTheme {
                CompositionLocalProvider(LocalPlaysLaunchMotion provides false, LocalFeedback provides feedback) { content() }
            }
        }
    }
}
