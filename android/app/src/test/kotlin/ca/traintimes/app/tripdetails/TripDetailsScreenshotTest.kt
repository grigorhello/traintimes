package ca.traintimes.app.tripdetails

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.support.TripDetailsFixtures
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referencePhone
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.schedule.FixtureScheduleRepository.Scenario
import org.junit.Rule
import org.junit.Test

/**
 * Trip details at rest (TT-305) against the Trip details canvas (boards 1 to 10) and the Android sheet board (D164):
 * the 7:32 on time and counting down, the same train 9 min late, an express that skips stations with no bikes, the
 * 7:32 after it left, cancelled with the next train named, and the stops opened. Light and dark.
 */
class TripDetailsScreenshotTest {
    @get:Rule
    val paparazzi = referencePhone()

    private fun onTime() = TripDetailsFixtures.model().state.value

    private fun late() = TripDetailsFixtures.model(repository = ScheduleFixtures.repository(Scenario.DELAYED)).state.value

    private fun express() = TripDetailsFixtures.express().state.value

    private fun departed() = TripDetailsFixtures.model(clock = ScheduleFixtures.clock(7, 50)).state.value

    private fun cancelled() = TripDetailsFixtures.model(repository = ScheduleFixtures.repository(Scenario.CANCELLED)).state.value

    @Test fun onTimeLight() = shoot(dark = false) { Sheet(onTime()) }
    @Test fun onTimeDark() = shoot(dark = true) { Sheet(onTime()) }

    @Test fun lateLight() = shoot(dark = false) { Sheet(late()) }
    @Test fun lateDark() = shoot(dark = true) { Sheet(late()) }

    @Test fun expressLight() = shoot(dark = false) { Sheet(express()) }
    @Test fun expressDark() = shoot(dark = true) { Sheet(express()) }

    @Test fun departedLight() = shoot(dark = false) { Sheet(departed()) }
    @Test fun departedDark() = shoot(dark = true) { Sheet(departed()) }

    @Test fun cancelledLight() = shoot(dark = false) { Sheet(cancelled()) }
    @Test fun cancelledDark() = shoot(dark = true) { Sheet(cancelled()) }

    @Test fun stopsOpenLight() = shoot(dark = false) { Sheet(late(), stopsOpen = true) }
    @Test fun stopsOpenDark() = shoot(dark = true) { Sheet(late(), stopsOpen = true) }

    /** The share button before close (TT-311, D160): only for a train still to leave. */
    @Test fun shareLight() = shoot(dark = false) { Sheet(onTime(), onShare = {}) }
    @Test fun shareDark() = shoot(dark = true) { Sheet(onTime(), onShare = {}) }

    private fun shoot(dark: Boolean, content: @Composable () -> Unit) {
        if (dark) paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.dark)
        paparazzi.snapshot {
            TrainTimesTheme {
                CompositionLocalProvider(LocalPlaysLaunchMotion provides false) { content() }
            }
        }
    }
}

/** The sheet's content on its canvas under the room Material keeps for the drag handle; the sheet itself is Material's. */
@Composable
private fun Sheet(state: TripDetailsViewModel.State, stopsOpen: Boolean = false, onShare: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
        Box(
            Modifier
                .padding(top = 48.dp)
                .fillMaxSize()
                .background(TTColor.canvas, RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet))
                .padding(top = 22.dp),
        ) {
            TripDetailsContent(
                state = state,
                formatter = TimeFormatter(TimeFormat.TWELVE_HOUR),
                onClose = {},
                onStopsToggled = { _, _ -> },
                onDirections = {},
                stopsOpen = stopsOpen,
                onShare = onShare,
            )
        }
    }
}
