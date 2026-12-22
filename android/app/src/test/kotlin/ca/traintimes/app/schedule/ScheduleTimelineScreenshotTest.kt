package ca.traintimes.app.schedule

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.support.FailingRepository
import ca.traintimes.app.support.LiveOverride
import ca.traintimes.app.support.LoadingRepository
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referencePhone
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.models.OriginFix
import ca.traintimes.shared.schedule.FixtureScheduleRepository.Scenario
import org.junit.Rule
import org.junit.Test

/**
 * Schedule's timeline at rest (TT-304) against the Schedule and Card states canvases with TT-301's Android choices, on
 * the canvas's fixture (Oakville to Union at 7:21 AM): on time with the next train's countdown, late, cancelled,
 * Boarding, a train that has left, offline, stale, loading, a day with no direct trains, a timetable that could not
 * download, and another day. Light and dark.
 */
class ScheduleTimelineScreenshotTest {
    @get:Rule
    val paparazzi = referencePhone()

    @get:Rule
    val main = MainDispatcherRule()

    private fun fixture(scenario: Scenario = Scenario.NORMAL) =
        ScheduleFixtures.model(ScheduleFixtures.repository(scenario), ScheduleFixtures.clock())

    /** 7:31: the 7:32 stands 120 m from Oakville with its platform posted. */
    private fun boarding(): ScheduleViewModel {
        val clock = ScheduleFixtures.clock(7, 31)
        val repository = LiveOverride(ScheduleFixtures.repository()) { live ->
            live.copy(updatedAt = clock.now(), originFixes = mapOf("LW-0732-20261105" to OriginFix(120.0, clock.now())))
        }
        return ScheduleFixtures.model(repository, clock)
    }

    /** 7:40: the 7:32 has left Oakville by GO's feed. */
    private fun departed(): ScheduleViewModel {
        val clock = ScheduleFixtures.clock(7, 40)
        val repository = LiveOverride(ScheduleFixtures.repository()) { live ->
            live.copy(updatedAt = clock.now(), leftOrigin = setOf("LW-0732-20261105"))
        }
        return ScheduleFixtures.model(repository, clock)
    }

    /** 7:30, with GO's last report from 7:21. */
    private fun stale() = ScheduleFixtures.model(ScheduleFixtures.repository(), ScheduleFixtures.clock(7, 30))

    private fun loading() = ScheduleFixtures.model(LoadingRepository(), ScheduleFixtures.clock())

    private fun failed() = ScheduleFixtures.model(FailingRepository(ScheduleFixtures.repository()), ScheduleFixtures.clock())

    /** Sunday 8 November: no direct trains, Monday has them. */
    private fun sunday() = fixture().apply { select(state.value.today.adding(3)) }

    private fun tomorrow() = fixture().apply { select(state.value.today.adding(1)) }

    @Test fun onTimeLight() = shoot(dark = false) { Screen(fixture()) }
    @Test fun onTimeDark() = shoot(dark = true) { Screen(fixture()) }

    @Test fun delayedLight() = shoot(dark = false) { Screen(fixture(Scenario.DELAYED)) }
    @Test fun delayedDark() = shoot(dark = true) { Screen(fixture(Scenario.DELAYED)) }

    @Test fun cancelledLight() = shoot(dark = false) { Screen(fixture(Scenario.CANCELLED)) }
    @Test fun cancelledDark() = shoot(dark = true) { Screen(fixture(Scenario.CANCELLED)) }

    @Test fun boardingLight() = shoot(dark = false) { Screen(boarding()) }
    @Test fun boardingDark() = shoot(dark = true) { Screen(boarding()) }

    @Test fun departedLight() = shoot(dark = false) { Screen(departed()) }
    @Test fun departedDark() = shoot(dark = true) { Screen(departed()) }

    @Test fun offlineLight() = shoot(dark = false) { Screen(fixture(Scenario.OFFLINE)) }
    @Test fun offlineDark() = shoot(dark = true) { Screen(fixture(Scenario.OFFLINE)) }

    @Test fun staleLight() = shoot(dark = false) { Screen(stale()) }
    @Test fun staleDark() = shoot(dark = true) { Screen(stale()) }

    @Test fun loadingLight() = shoot(dark = false) { Screen(loading()) }
    @Test fun loadingDark() = shoot(dark = true) { Screen(loading()) }

    @Test fun noTrainsLight() = shoot(dark = false) { Screen(sunday()) }
    @Test fun noTrainsDark() = shoot(dark = true) { Screen(sunday()) }

    @Test fun failedLight() = shoot(dark = false) { Screen(failed()) }
    @Test fun failedDark() = shoot(dark = true) { Screen(failed()) }

    @Test fun anotherDayLight() = shoot(dark = false) { Screen(tomorrow()) }
    @Test fun anotherDayDark() = shoot(dark = true) { Screen(tomorrow()) }

    private fun shoot(dark: Boolean, content: @Composable () -> Unit) {
        if (dark) paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.dark)
        paparazzi.snapshot {
            TrainTimesTheme {
                CompositionLocalProvider(LocalPlaysLaunchMotion provides false) { content() }
            }
        }
    }
}

@Composable
private fun Screen(model: ScheduleViewModel) {
    ScheduleScreen(model, now = { ScheduleFixtures.at(7, 21) })
}
