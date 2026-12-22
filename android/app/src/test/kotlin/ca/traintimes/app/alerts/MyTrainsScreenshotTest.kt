package ca.traintimes.app.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ca.traintimes.app.app.Tab
import ca.traintimes.app.app.TabBar
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.schedule.ScheduleScreen
import ca.traintimes.app.support.AlertFixtures
import ca.traintimes.app.support.FakePermissions
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.support.TripDetailsFixtures
import ca.traintimes.app.tripdetails.MyTrainSheetContent
import ca.traintimes.app.tripdetails.TripDetailsContent
import ca.traintimes.app.tripdetails.TripDetailsViewModel
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referencePhone
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

/**
 * My trains on Android (TT-306) against the Alerts canvas (boards 35 to 53), Schedule's bell boards, Trip details' My
 * trains boards (D142) and the Android permission board (D164 (h)): Schedule's cards with their bells and the capsule
 * over the tab bar, every capsule and the day panel, the tab with its cards, empty with suggestions, notifications off,
 * the notifications-off sheet, Trip details' Add and In My trains buttons, and the My train sheet. Light and dark.
 */
class MyTrainsScreenshotTest {
    @get:Rule
    val paparazzi = referencePhone()

    @get:Rule
    val main = MainDispatcherRule()

    private val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val route = AlertFixtures.route
    private val day = ScheduleFixtures.day

    private fun bells(permissions: FakePermissions = FakePermissions(), vararg rules: AlertRule): AlertBellModel {
        val store = AlertFixtures.rules(scope, permissions = permissions)
        runBlocking { for (rule in rules) store.commit(rule) }
        return AlertFixtures.bells(store, scope)
    }

    private val usual get() = AlertRule.of("usual", AlertRule.Kind.REPEATING, AlertFixtures.trip("0732"), route, weekdays = listOf(1, 2, 3, 4, 5))
    private val once get() = AlertRule.of("once", AlertRule.Kind.THIS_TRIP, AlertFixtures.trip("0821"), route)

    private fun tab(bells: AlertBellModel, minute: Int = 21) =
        AlertFixtures.tab(bells.rules, bells, clock = ScheduleFixtures.clock(7, minute)).also { runBlocking { it.load() } }

    private fun notificationsOff(): AlertBellModel {
        val permissions = FakePermissions()
        return bells(permissions, usual, once).also {
            permissions.current = NotificationPermission.OFF
            it.rules.refreshPermission()
        }
    }

    @Test fun scheduleLight() = shoot(dark = false) { ScheduleWithBells() }
    @Test fun scheduleDark() = shoot(dark = true) { ScheduleWithBells() }

    @Test fun capsulesLight() = shoot(dark = false) { Capsules() }
    @Test fun capsulesDark() = shoot(dark = true) { Capsules() }

    @Test fun tabLight() = shoot(dark = false) { Tab(tab(bells(FakePermissions(), usual, once))) }
    @Test fun tabDark() = shoot(dark = true) { Tab(tab(bells(FakePermissions(), usual, once))) }

    @Test fun emptyLight() = shoot(dark = false) { Tab(tab(bells())) }
    @Test fun emptyDark() = shoot(dark = true) { Tab(tab(bells())) }

    @Test fun notificationsOffLight() = shoot(dark = false) { Tab(tab(notificationsOff()), warns = true) }
    @Test fun notificationsOffDark() = shoot(dark = true) { Tab(tab(notificationsOff()), warns = true) }

    @Test fun notificationsSheetLight() = shoot(dark = false) { Sheet { NotificationsOffContent(onTurnOn = {}, onLater = {}) } }
    @Test fun notificationsSheetDark() = shoot(dark = true) { Sheet { NotificationsOffContent(onTurnOn = {}, onLater = {}) } }

    @Test fun tripAddLight() = trip(saved = false).let { (state, control) -> shoot(dark = false) { Trip(state, control) } }
    @Test fun tripAddDark() = trip(saved = false).let { (state, control) -> shoot(dark = true) { Trip(state, control) } }

    @Test fun tripSavedLight() = trip(saved = true).let { (state, control) -> shoot(dark = false) { Trip(state, control) } }
    @Test fun tripSavedDark() = trip(saved = true).let { (state, control) -> shoot(dark = true) { Trip(state, control) } }

    @Test fun myTrainSheetLight() = shoot(dark = false) { MyTrain() }
    @Test fun myTrainSheetDark() = shoot(dark = true) { MyTrain() }

    /** Schedule at 7:21 with the 7:32 in My trains, just tapped: In My trains with Repeat over the tab bar. */
    @Composable
    private fun ScheduleWithBells() {
        val bells = bells(FakePermissions(), AlertRule.of("a", AlertRule.Kind.THIS_TRIP, AlertFixtures.trip("0732"), route))
        val model = ScheduleFixtures.model(ScheduleFixtures.repository(), ScheduleFixtures.clock())
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                ScheduleScreen(model, now = { ScheduleFixtures.at(7, 21) }, bells = bells)
                AlertCapsuleStage(
                    capsule = AlertBellModel.Capsule(1, AlertBellModel.Kind.On, AlertFixtures.trip("0732"), route),
                    formatter = formatter,
                    today = day,
                    onAction = {},
                    onDone = {},
                    onDay = {},
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = TTSpace.s3),
                )
            }
            TabBar(Tab.SCHEDULE, onTab = {}, warns = false)
        }
    }

    /** Every capsule: In My trains with Repeat, Repeat on, Removed, Couldn't, Notifications are off, and the day panel. */
    @Composable
    private fun Capsules() {
        val trip = AlertFixtures.trip("0732")
        val kinds = listOf(
            AlertBellModel.Capsule(1, AlertBellModel.Kind.On, trip, route),
            AlertBellModel.Capsule(2, AlertBellModel.Kind.On, trip, route, repeats = listOf(1, 2, 3, 4, 5)),
            AlertBellModel.Capsule(3, AlertBellModel.Kind.Off, trip, route),
            AlertBellModel.Capsule(4, AlertBellModel.Kind.Removed, trip, route),
            AlertBellModel.Capsule(5, AlertBellModel.Kind.Failed(AlertBellModel.Failure.TURN_ON), trip, route),
            AlertBellModel.Capsule(6, AlertBellModel.Kind.NotificationsOff, trip, route),
            AlertBellModel.Capsule(7, AlertBellModel.Kind.On, trip, route, panelDays = listOf(1, 2, 3, 4)),
        )
        Column(
            Modifier.fillMaxSize().background(TTColor.canvas).padding(top = 64.dp),
            verticalArrangement = Arrangement.spacedBy(TTSpace.s4),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            for (capsule in kinds) AlertCapsuleView(capsule, formatter, day, onAction = {}, onDone = {}, onDay = {})
        }
    }

    @Composable
    private fun Tab(model: AlertsViewModel, warns: Boolean = false) {
        Column(Modifier.fillMaxSize()) {
            AlertsScreen(model, formatter, onSeeTrains = {}, onSeeSchedule = {}, modifier = Modifier.weight(1f), runs = false)
            TabBar(Tab.ALERTS, onTab = {}, warns = warns)
        }
    }

    /** Trip details for the 8:21: Add to My trains, or In My trains once kept every weekday. */
    private fun trip(saved: Boolean): Pair<TripDetailsViewModel.State, TripDetailsViewModel.MyTrainControl?> {
        val bells = if (saved) bells(FakePermissions(), AlertRule.of("w", AlertRule.Kind.REPEATING, AlertFixtures.trip("0821"), route, listOf(1, 2, 3, 4, 5))) else bells()
        val model = TripDetailsFixtures.model(key = TripDetailsFixtures.key("0821"), bells = bells)
        val state = model.state.value
        return state to model.myTrainControl(state, bells.rules.snapshot.value, bells.state.value)
    }

    @Composable
    private fun Trip(state: TripDetailsViewModel.State, control: TripDetailsViewModel.MyTrainControl?) {
        Sheet {
            TripDetailsContent(state, formatter, onClose = {}, onStopsToggled = { _, _ -> }, onDirections = {}, myTrain = control)
        }
    }

    @Composable
    private fun MyTrain() {
        val rule = AlertRule.of("w", AlertRule.Kind.REPEATING, AlertFixtures.trip("0821"), route, listOf(1, 2, 3, 4, 5))
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.background(TTColor.canvas, RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet)).padding(top = 22.dp)) {
                MyTrainSheetContent(
                    subtitle = "8:21 AM · Oakville GO to Union",
                    control = TripDetailsViewModel.MyTrainControl.Saved(rule, rule.weekdays, isOff = false),
                    ownDay = day.isoWeekday,
                    notificationsOff = false,
                    onDay = {},
                    onDone = {},
                    onTurnOn = {},
                    onRemove = {},
                    onTurnOnNotifications = {},
                    modifier = Modifier.padding(bottom = 24.dp),
                )
            }
        }
    }

    private fun shoot(dark: Boolean, content: @Composable () -> Unit) {
        if (dark) paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.dark)
        paparazzi.snapshot {
            TrainTimesTheme {
                CompositionLocalProvider(LocalPlaysLaunchMotion provides false) { content() }
            }
        }
    }
}

/** A sheet's content on its canvas under the room Material keeps for the drag handle (as Trip details' screenshots). */
@Composable
private fun Sheet(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier
                .padding(top = 48.dp)
                .background(TTColor.canvas, RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet))
                .padding(top = 22.dp, bottom = 24.dp),
        ) { content() }
    }
}
