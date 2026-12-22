package ca.traintimes.app.settings

import ca.traintimes.app.alerts.NotificationPermission
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.app.TestingSettings
import ca.traintimes.app.autoride.AutoRideDepartureReading
import ca.traintimes.app.autoride.AutoRideStore
import ca.traintimes.app.autoride.AutoRideStrip
import ca.traintimes.app.autoride.AutoRideWake
import ca.traintimes.app.autoride.AutoRideWatch
import ca.traintimes.app.autoride.FakeWakes
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.direction.DirectionPermission
import ca.traintimes.app.direction.DirectionStore
import ca.traintimes.app.direction.FakeDirectionLocation
import ca.traintimes.app.feedback.FeedbackNudge
import ca.traintimes.app.livecard.LockCardSwitch
import ca.traintimes.app.support.AlertFixtures
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.FakePermissions
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.wrongtrain.WrongTrainCheckResult
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.onboard.AutoRideDemo
import ca.traintimes.shared.onboard.DemoAutoRide
import ca.traintimes.shared.onboard.DemoAutoRideLocation
import ca.traintimes.shared.onboard.DemoDeparture
import ca.traintimes.shared.onboard.DemoTrainPositions
import ca.traintimes.shared.onboard.WrongTrainSource
import ca.traintimes.shared.schedule.DemoTrains
import ca.traintimes.shared.schedule.MockLive
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The Settings tab and its Testing page on Android (TT-307; the iPhone's `SettingsViewModelTests`, TT-105, TT-262). */
class SettingsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val preferences = MemoryPreferences()
    private val haptics = FakeHaptics()
    private val clock = ScheduleFixtures.clock(7, 21)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private lateinit var analytics: RecordingAnalytics

    @Before
    fun setUp() {
        analytics = RecordingAnalytics.install()
    }

    @After
    fun tearDown() = Analytics.reset()

    private fun model(
        enabled: Boolean = true,
        permissions: FakePermissions = FakePermissions(),
        rules: List<AlertRule> = emptyList(),
        lockCard: LockCardSwitch? = null,
    ): SettingsViewModel {
        val store = AlertFixtures.rules(scope, permissions = permissions)
        runBlocking { for (rule in rules) store.commit(rule) }
        val nudge = FeedbackNudge(preferences, clock, playsByItself = false)
        return SettingsViewModel(store, TestingSettings(preferences, enabled), nudge, haptics, clock, "1.0", "1", realClock = clock, lockCard = lockCard)
    }

    /** The Lock Screen card's switch, kept in memory. */
    private class FakeLockCard : LockCardSwitch {
        private var off = false
        override val isOff get() = off
        override fun setOff(off: Boolean) {
            this.off = off
        }
    }

    @Test
    fun theLockScreenCardsPageTurnsItOffAndOnWithItsFeelsAndEvents() {
        assertNull(model().state.value.lockCardOn)
        val card = FakeLockCard()
        val model = model(lockCard = card)
        assertEquals(true, model.state.value.lockCardOn)
        model.openLockCard()
        assertEquals(SettingsViewModel.Page.LOCK_CARD, model.state.value.page)
        model.tapLockCard()
        assertTrue(card.isOff)
        assertEquals(false, model.state.value.lockCardOn)
        model.tapLockCard()
        assertFalse(card.isOff)
        assertEquals(listOf(HapticFeel.TAP, HapticFeel.RAIL_JOINT), haptics.played.map { it.first })
        clock.now += 12.seconds
        model.back()
        assertEquals(SettingsViewModel.Page.MAIN, model.state.value.page)
        assertEquals(
            listOf(
                "feature_intro_opened" to mapOf("feature" to "lock_card", "source" to "row"),
                "setting_changed" to mapOf("setting" to "live_activity", "value" to "off", "from" to "intro"),
                "setting_changed" to mapOf("setting" to "live_activity", "value" to "on", "from" to "intro"),
                "feature_intro_closed" to mapOf("feature" to "lock_card", "steps_seen" to 1, "by_hand" to false, "seconds" to 12, "outcome" to "turned_on"),
            ),
            analytics.events.map { it.name to it.properties },
        )
    }

    /** Settings with Nearest station first's reader and store (TT-315). */
    private fun nearest(location: FakeDirectionLocation, store: DirectionStore, opened: MutableList<Unit> = mutableListOf()): SettingsViewModel {
        val rules = AlertFixtures.rules(scope)
        val nudge = FeedbackNudge(preferences, clock, playsByItself = false)
        return SettingsViewModel(
            rules, TestingSettings(preferences, true), nudge, haptics, clock, "1.0", "1", realClock = clock,
            direction = location, directionStore = store, route = { ScheduleFixtures.route }, openAppSettings = { opened += Unit },
        )
    }

    @Test
    fun nearestStationFirstsPageTurnsItOffAndOnWithItsFeelsAndEvents() {
        val store = DirectionStore(null)
        val model = nearest(FakeDirectionLocation(), store)
        assertEquals(SettingsViewModel.FeatureState.ON, model.state.value.nearestStation)
        model.openNearestStation()
        assertEquals(SettingsViewModel.Page.NEAREST_STATION, model.state.value.page)
        model.tapNearestStation()
        assertTrue(store.isOff)
        assertEquals(SettingsViewModel.FeatureState.OFF, model.state.value.nearestStation)
        model.tapNearestStation()
        assertFalse(store.isOff)
        assertEquals(listOf(HapticFeel.TAP, HapticFeel.RAIL_JOINT), haptics.played.map { it.first })
        clock.now += 5.seconds
        model.back()
        assertEquals(
            listOf(
                "feature_intro_opened" to mapOf("feature" to "nearest_station", "source" to "row"),
                "setting_changed" to mapOf("setting" to "auto_direction", "value" to "off", "from" to "intro"),
                "setting_changed" to mapOf("setting" to "auto_direction", "value" to "on", "from" to "intro"),
                "feature_intro_closed" to mapOf("feature" to "nearest_station", "steps_seen" to 3, "by_hand" to false, "seconds" to 5, "outcome" to "turned_on"),
            ),
            analytics.events.map { it.name to it.properties },
        )
    }

    @Test
    fun turningNearestStationFirstOnAsksAndroidOnceElseOpensItsSettings() {
        val notAsked = FakeDirectionLocation(DirectionPermission.NOT_ASKED)
        val store = DirectionStore(null).apply { isOff = true }
        val asking = nearest(notAsked, store)
        asking.tapNearestStation()
        assertEquals(DirectionPermission.ALLOWED, notAsked.permission)
        assertEquals(SettingsViewModel.FeatureState.ON, asking.state.value.nearestStation)
        // Refused, or allowed without Precise Location: the app's page in Android's Settings, Warning, and it stays off.
        haptics.played.clear()
        val opened = mutableListOf<Unit>()
        val coarse = nearest(FakeDirectionLocation(isPrecise = false), DirectionStore(null), opened)
        assertEquals(SettingsViewModel.FeatureState.NEEDS_LOCATION, coarse.state.value.nearestStation)
        assertEquals(SettingsViewModel.NearestLine.NEEDS_PRECISE, coarse.state.value.nearestLine)
        coarse.tapNearestStation()
        assertEquals(1, opened.size)
        assertEquals(listOf(HapticFeel.WARNING), haptics.played.map { it.first })
        val refused = nearest(FakeDirectionLocation(DirectionPermission.REFUSED), DirectionStore(null))
        assertEquals(SettingsViewModel.NearestLine.NEEDS_LOCATION, refused.state.value.nearestLine)
    }

    /** Settings with Ride starts by itself's store and strip (TT-316). */
    private fun autoRide(
        location: FakeDirectionLocation,
        store: AutoRideStore,
        demo: MutableList<DemoAutoRide> = mutableListOf(),
        wake: AutoRideWake? = null,
        openAppSettings: () -> Unit = {},
    ): SettingsViewModel {
        val rules = AlertFixtures.rules(scope)
        val nudge = FeedbackNudge(preferences, clock, playsByItself = false)
        return SettingsViewModel(
            rules, TestingSettings(preferences, true), nudge, haptics, clock, "1.0", "1", realClock = clock,
            direction = location, openAppSettings = openAppSettings, autoRideStore = store,
            autoRideStrip = AutoRideStrip(store) { !store.isOff }, demoAutoRide = { demo += it }, autoRideWake = wake,
        )
    }

    /** "Also when the app is closed" over [wakes] (TT-318): a watch with no train, since the switch is all Settings reads. */
    private fun closedWake(wakes: FakeWakes, store: AutoRideStore): AutoRideWake {
        val day = ServiceDay.calendarDayContaining(clock.now())
        val session = DemoDeparture.Session(day, clock)
        val plan = AutoRideDemo.plan(day)
        val watch = AutoRideWatch(
            ride = null,
            location = DemoAutoRideLocation(session, DemoAutoRide.BOARDS, scope = null, intervalMs = null),
            departures = AutoRideDepartureReading { _, _, _ -> null },
            positions = DemoTrainPositions(plan, clock),
            clock = clock,
            store = store,
            scope = scope,
            lookIntervalMs = null,
        )
        return AutoRideWake(wakes, watch, store, clock, trains = { emptyList() })
    }

    @Test
    fun theAppClosedSwitchExplainsBeforeAndroidAsksAndCountsEachChange() {
        val store = AutoRideStore(MemoryPreferences())
        val wakes = FakeWakes(background = false).apply { grantsOnAsk = true }
        val model = autoRide(FakeDirectionLocation(), store, wake = closedWake(wakes, store))
        model.openAutoRide()
        assertEquals(false, model.state.value.autoRideClosed)
        model.tapAutoRideClosed(true)
        // Google Play's rule: the app's own explanation first, Android asked only from its Continue.
        assertTrue(model.state.value.closedExplains)
        assertEquals(0, wakes.backgroundAsks)
        assertEquals(false, model.state.value.autoRideClosed)
        model.continueAutoRideClosed()
        assertFalse(model.state.value.closedExplains)
        assertEquals(1, wakes.backgroundAsks)
        assertEquals(true, model.state.value.autoRideClosed)
        // Its alarm is set: the wakes follow the alerted trains from now on.
        assertTrue(wakes.alarm != null)
        model.tapAutoRideClosed(false)
        assertEquals(false, model.state.value.autoRideClosed)
        assertFalse(store.closed)
        assertNull(wakes.alarm)
        assertEquals(
            listOf("on", "off"),
            analytics.events.filter { it.name == "setting_changed" && it.properties["setting"] == "auto_ride_closed" }
                .map { it.properties["value"] },
        )
        assertTrue(analytics.events.filter { it.properties["setting"] == "auto_ride_closed" }.all { it.properties["from"] == "intro" })
    }

    @Test
    fun notNowLeavesTheAppClosedSwitchOffWithNothingAsked() {
        val store = AutoRideStore(MemoryPreferences())
        val wakes = FakeWakes(background = false)
        val model = autoRide(FakeDirectionLocation(), store, wake = closedWake(wakes, store))
        model.tapAutoRideClosed(true)
        assertTrue(model.state.value.closedExplains)
        model.dismissAutoRideClosed()
        assertFalse(model.state.value.closedExplains)
        assertFalse(store.closed)
        assertEquals(0, wakes.backgroundAsks)
        assertEquals(false, model.state.value.autoRideClosed)
        assertTrue(analytics.events.none { it.properties["setting"] == "auto_ride_closed" })
    }

    @Test
    fun whereAndroidNoLongerAsksContinueOpensItsSettings() {
        val store = AutoRideStore(MemoryPreferences())
        val wakes = FakeWakes(background = false).apply { canAskBackground = false }
        var opened = 0
        val model = autoRide(FakeDirectionLocation(), store, wake = closedWake(wakes, store), openAppSettings = { opened += 1 })
        model.tapAutoRideClosed(true)
        model.continueAutoRideClosed()
        assertEquals(1, opened)
        assertEquals(0, wakes.backgroundAsks)
        // Allowed there, it reads on when the rider comes back.
        wakes.background = true
        model.appeared()
        assertEquals(true, model.state.value.autoRideClosed)
    }

    @Test
    fun withLocationAllTheTimeTheSwitchTurnsOnAtOnceAndHidesWhileRideStartsByItselfIsOff() {
        val store = AutoRideStore(MemoryPreferences())
        val wakes = FakeWakes(background = true)
        val model = autoRide(FakeDirectionLocation(), store, wake = closedWake(wakes, store))
        model.tapAutoRideClosed(true)
        assertFalse(model.state.value.closedExplains)
        assertEquals(true, model.state.value.autoRideClosed)
        model.tapAutoRide()
        assertTrue(store.isOff)
        assertNull(model.state.value.autoRideClosed)
        // Ride starts by itself off takes the wakes away too.
        assertNull(wakes.alarm)
        val none = autoRide(FakeDirectionLocation(), AutoRideStore(MemoryPreferences()))
        assertNull(none.state.value.autoRideClosed)
    }

    @Test
    fun rideStartsByItselfsPageTurnsItOffAndOnWithItsFeelsAndEvents() {
        val store = AutoRideStore(MemoryPreferences())
        store.stripDue = true
        val model = autoRide(FakeDirectionLocation(), store)
        assertEquals(SettingsViewModel.FeatureState.ON, model.state.value.autoRide)
        model.openAutoRide()
        assertEquals(SettingsViewModel.Page.AUTO_RIDE, model.state.value.page)
        model.tapAutoRide()
        assertTrue(store.isOff)
        // Turned off here answers the one-time strip too.
        assertTrue(store.stripAnswered)
        assertEquals(SettingsViewModel.FeatureState.OFF, model.state.value.autoRide)
        model.tapAutoRide()
        assertFalse(store.isOff)
        assertEquals(listOf(HapticFeel.TAP, HapticFeel.RAIL_JOINT), haptics.played.map { it.first })
        clock.now += 5.seconds
        model.back()
        assertEquals(
            listOf(
                "feature_intro_opened" to mapOf("feature" to "auto_ride", "source" to "row"),
                "setting_changed" to mapOf("setting" to "auto_ride", "value" to "off", "from" to "intro"),
                "setting_changed" to mapOf("setting" to "auto_ride", "value" to "on", "from" to "intro"),
                "feature_intro_closed" to mapOf("feature" to "auto_ride", "steps_seen" to 3, "by_hand" to false, "seconds" to 5, "outcome" to "turned_on"),
            ),
            analytics.events.map { it.name to it.properties },
        )
    }

    @Test
    fun twoNotOnItSayWhyItIsOffUntilTurnedOnAgain() {
        val store = AutoRideStore(MemoryPreferences())
        val now = clock.now()
        store.recordNotOnIt(now)
        store.recordNotOnIt(now)
        val model = autoRide(FakeDirectionLocation(), store)
        assertEquals(SettingsViewModel.FeatureState.OFF, model.state.value.autoRide)
        assertTrue(model.state.value.autoRideTurnedOff)
        model.tapAutoRide()
        assertEquals(SettingsViewModel.FeatureState.ON, model.state.value.autoRide)
        assertFalse(model.state.value.autoRideTurnedOff)
    }

    @Test
    fun theAutomaticRideDemoReadsOnWithoutPreciseLocationAndResetTurnsItOff() {
        val store = AutoRideStore(MemoryPreferences())
        val demo = mutableListOf<DemoAutoRide>()
        val model = autoRide(FakeDirectionLocation(isPrecise = false), store, demo)
        assertEquals(SettingsViewModel.FeatureState.NEEDS_LOCATION, model.state.value.autoRide)
        model.setDemoAutoRide(DemoAutoRide.BOARDS)
        assertEquals(DemoAutoRide.BOARDS, model.state.value.demoAutoRide)
        assertEquals(SettingsViewModel.FeatureState.ON, model.state.value.autoRide)
        assertTrue(model.state.value.isTestingActive)
        model.playDemoAutoRide()
        assertEquals(listOf(DemoAutoRide.BOARDS), demo)
        model.resetTesting()
        assertEquals(DemoAutoRide.OFF, model.state.value.demoAutoRide)
        assertEquals(listOf(DemoAutoRide.BOARDS, DemoAutoRide.OFF), demo)
        assertFalse(model.state.value.isTestingActive)
    }

    @Test
    fun demoPlaceIsOneOfTheRoutesTwoStationsAndResetTurnsItOff() {
        val model = nearest(FakeDirectionLocation(), DirectionStore(null))
        assertEquals(listOf("OA", "UN"), model.state.value.demoPlaces.map { it.id })
        assertNull(model.state.value.demoPlace)
        model.setDemoPlace("UN")
        assertEquals("UN", model.state.value.demoPlace)
        assertTrue(model.state.value.isTestingActive)
        model.resetTesting()
        assertNull(model.state.value.demoPlace)
        assertFalse(model.state.value.isTestingActive)
    }

    @Test
    fun wrongTrainTurnsTheDemoRidesWarningOnAndTheLastCheckShows() {
        val store = AlertFixtures.rules(scope)
        val nudge = FeedbackNudge(preferences, clock, playsByItself = false)
        val checks = MutableStateFlow<WrongTrainCheckResult?>(null)
        val model = SettingsViewModel(
            store, TestingSettings(preferences, true), nudge, haptics, clock, "1.0", "1", realClock = clock,
            demoRide = {}, lastWrongChecks = checks,
        )
        assertEquals(false, model.state.value.demoWrongTrain)
        assertTrue(model.state.value.hasWrongCheck)
        model.toggleDemoWrongTrain()
        assertEquals(true, model.state.value.demoWrongTrain)
        assertTrue(TestingSettings(preferences, true).demoWrongTrain())
        // A release build never reads it.
        assertFalse(TestingSettings(preferences, false).demoWrongTrain())
        val result = WrongTrainCheckResult(WrongTrainCheckResult.Outcome.STAYED, WrongTrainSource.ALERT, null, null, WrongTrainCheckResult.Why.WALKED_AWAY)
        checks.value = result
        assertEquals(result, model.state.value.lastWrong)
        // Without the Demo ride rows there is no Wrong train row.
        assertNull(model().state.value.demoWrongTrain)
        assertFalse(model().state.value.hasWrongCheck)
    }

    @Test
    fun aReleaseBuildNeverShowsOrReadsTesting() {
        val testing = TestingSettings(preferences, enabled = true)
        testing.setDemoTrains(DemoTrains.DELAYS)
        testing.setMockLive(MockLive.MIXED)
        testing.setMockTime(clock.now(), clock.now())
        val release = TestingSettings(preferences, enabled = false)
        assertEquals(DemoTrains.OFF, release.demoTrains())
        assertEquals(MockLive.OFF, release.mockLive())
        assertNull(release.mockTime())
        val state = model(enabled = false).state.value
        assertFalse(state.showsTesting)
        assertFalse(state.isTestingActive)
        assertTrue(model(enabled = true).state.value.isTestingActive)
    }

    @Test
    fun demoTrainsAndLiveDataAreOneAtATimeAndResetTurnsEverythingOff() {
        val model = model()
        assertTrue(model.state.value.showsTesting)
        model.setMockLive(MockLive.MIXED)
        assertEquals(MockLive.MIXED, model.state.value.mockLive)
        assertTrue(model.state.value.isTestingActive)
        model.setDemoTrains(DemoTrains.DELAYS)
        assertEquals(DemoTrains.DELAYS, model.state.value.demoTrains)
        assertEquals(MockLive.OFF, model.state.value.mockLive)
        model.setMockLive(MockLive.STALE)
        assertEquals(DemoTrains.OFF, model.state.value.demoTrains)
        model.setMockTime(true)
        model.resetTesting()
        assertFalse(model.state.value.isTestingActive)
        assertNull(model.state.value.mockTimeStart)
    }

    @Test
    fun mockTimeStartsNowStepsAndTakesItsQuickChoices() {
        val model = model()
        model.setMockTime(true)
        assertEquals(clock.now(), model.state.value.mockTimeStart)
        model.stepMockTime(1.days)
        model.stepMockTime((-15).minutes)
        assertEquals(ScheduleFixtures.at(7, 6) + 1.days, model.state.value.mockTimeStart)
        model.chooseMockTime(MockTimePreset.DAY_CHANGE)
        assertEquals(ScheduleFixtures.at(23, 58) + 1.days, model.state.value.mockTimeStart)
        model.chooseMockTime(MockTimePreset.EARLY)
        assertEquals(ScheduleFixtures.at(5, 0) + 1.days, model.state.value.mockTimeStart)
        model.setMockTime(false)
        assertNull(model.state.value.mockTimeStart)
    }

    @Test
    fun pagesGoBackOneAtATime() {
        val model = model()
        model.open(SettingsViewModel.Page.TESTING)
        model.open(SettingsViewModel.Page.HAPTICS)
        model.back()
        assertEquals(SettingsViewModel.Page.TESTING, model.state.value.page)
        model.back()
        assertEquals(SettingsViewModel.Page.MAIN, model.state.value.page)
    }

    @Test
    fun notificationsAsksAndroidOnceThenOpensItsSettings() {
        val permissions = FakePermissions(current = NotificationPermission.NOT_ASKED, answer = NotificationPermission.ALLOWED)
        val model = model(permissions = permissions)
        model.appeared()
        assertEquals(NotificationPermission.NOT_ASKED, model.state.value.permission)
        var opened = 0
        model.notificationsTapped { opened += 1 }
        assertEquals(1, permissions.asked)
        assertEquals(0, opened)
        assertEquals(NotificationPermission.ALLOWED, model.state.value.permission)
        assertEquals(HapticFeel.DONE, haptics.played.single().first)
        model.notificationsTapped { opened += 1 }
        assertEquals(1, permissions.asked)
        assertEquals(1, opened)
        assertEquals(mapOf("link" to "android_notifications"), analytics.events.last { it.name == "settings_link_opened" }.properties)
    }

    @Test
    fun theMyTrainsCardShowsWhileNotificationsCannotReachASwitchedOnAlert() {
        val usual = AlertRule.of("usual", AlertRule.Kind.REPEATING, AlertFixtures.trip("0732"), AlertFixtures.route, weekdays = listOf(1, 2, 3, 4, 5))
        val permissions = FakePermissions()
        val model = model(permissions = permissions, rules = listOf(usual))
        assertFalse(model.state.value.warnsNotificationsOff)
        permissions.current = NotificationPermission.OFF
        model.appeared()
        assertEquals(1, model.state.value.switchedOn)
        assertTrue(model.state.value.warnsNotificationsOff)
    }

    @Test
    fun linksAndTheFeedbackAnimation() {
        val model = model()
        model.linkOpened(SettingsLink.PRIVACY)
        model.linkOpened(SettingsLink.RATE)
        assertEquals(listOf("privacy", "rate"), analytics.events.map { it.properties["link"] })
        model.playFeedbackNudge()
        assertTrue(model.state.value.nudgeQueued)
    }
}
