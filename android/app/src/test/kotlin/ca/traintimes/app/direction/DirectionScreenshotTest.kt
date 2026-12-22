package ca.traintimes.app.direction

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
import ca.traintimes.app.app.AppModel
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.schedule.DismissedNotices
import ca.traintimes.app.schedule.ScheduleScreen
import ca.traintimes.app.schedule.ScheduleViewModel
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referencePhone
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.schedule.GoNetworkStations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test

/**
 * Nearest station first on Android (TT-315) against the Route and stations canvas (boards 21 to 26) with TT-301's
 * Android choices: Schedule just after the route turned by itself (the arrow on From, AUTO under the swap arrows and
 * "Now from Oakville"), the three capsules, and the first turn's sheet over Schedule. Light and dark.
 */
class DirectionScreenshotTest {
    @get:Rule
    val paparazzi = referencePhone()

    @get:Rule
    val main = MainDispatcherRule()

    private val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)

    /**
     * The canvas's fixture opened on Union to Oakville at 7:21 AM with the phone read as at Oakville: the look turns the
     * route at once (no waits here), lands AUTO and says so.
     */
    private fun turned(meetsIntro: Boolean = false): Pair<ScheduleViewModel, DirectionLook> {
        val repository = ScheduleFixtures.repository()
        val clock = ScheduleFixtures.clock()
        val haptics = FakeHaptics()
        val app = AppModel(RouteStore(null), haptics, RecentRoutes(null))
        app.setFirstRoute(Route(ScheduleFixtures.route.to, ScheduleFixtures.route.from, ScheduleFixtures.route.line))
        val model = ScheduleViewModel(app, repository, GoNetworkStations, DismissedNotices(null), clock, haptics)
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val location = DemoPlaceLocation(NoDirectionLocation, repository, { model.state.value.route }, { "OA" }, scope)
        val store = DirectionStore(null).apply { introSeen = !meetsIntro }
        val look = DirectionLook(
            model, location, repository, store, clock,
            scope = scope, playsSplash = false, capsuleDelayMs = 0, markDelayMs = 0, introDelayMs = 0,
        )
        model.choices = look
        look.update(DirectionLook.Scene(isActive = true, isInFront = true))
        return model to look
    }

    @Test fun turnedLight() = shootTurned(dark = false)
    @Test fun turnedDark() = shootTurned(dark = true)

    @Test fun capsulesLight() = shoot(dark = false) { Capsules() }
    @Test fun capsulesDark() = shoot(dark = true) { Capsules() }

    @Test fun introLight() = shootIntro(dark = false)
    @Test fun introDark() = shootIntro(dark = true)

    private fun shootTurned(dark: Boolean) {
        val (model, look) = turned()
        val capsule = look.capsule.shown.value
        shoot(dark) { Turned(model, look, capsule) }
    }

    private fun shootIntro(dark: Boolean) {
        val (model, look) = turned(meetsIntro = true)
        val intro = checkNotNull(look.intro.value)
        shoot(dark) { Intro(model, look, intro) }
    }

    @Composable
    private fun Turned(model: ScheduleViewModel, look: DirectionLook, capsule: DirectionCapsule?) {
        CompositionLocalProvider(LocalDirectionLook provides look) {
            Box(Modifier.fillMaxSize()) {
                ScheduleScreen(model, now = { ScheduleFixtures.at(7, 21) })
                capsule?.let { DirectionCapsuleView(it, onAction = {}, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = TTSpace.s5)) }
            }
        }
    }

    @Composable
    private fun Intro(model: ScheduleViewModel, look: DirectionLook, intro: DirectionIntro) {
        CompositionLocalProvider(LocalDirectionLook provides look) {
            Box(Modifier.fillMaxSize()) {
                ScheduleScreen(model, now = { ScheduleFixtures.at(7, 21) }, presentsIntroSheet = false)
                Box(Modifier.fillMaxSize().background(TTColor.scrim))
                DirectionIntroContent(
                    intro,
                    formatter,
                    now = ScheduleFixtures.at(7, 21),
                    onGotIt = {},
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .background(TTColor.canvas, RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet))
                        .padding(top = TTSpace.s5),
                )
            }
        }
    }

    @Composable
    private fun Capsules() {
        Column(
            Modifier.fillMaxSize().background(TTColor.canvas).padding(TTSpace.s5),
            verticalArrangement = Arrangement.spacedBy(TTSpace.s5),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DirectionCapsuleView(DirectionCapsule(1, DirectionCapsule.Kind.Turned("Union")), onAction = {})
            DirectionCapsuleView(DirectionCapsule(2, DirectionCapsule.Kind.Asks("Union")), onAction = {})
            DirectionCapsuleView(DirectionCapsule(3, DirectionCapsule.Kind.Kept), onAction = {})
            DirectionCapsuleView(DirectionCapsule(4, DirectionCapsule.Kind.Turned("Mount Pleasant")), onAction = {})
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
