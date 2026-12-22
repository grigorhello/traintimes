package ca.traintimes.app.schedule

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
import ca.traintimes.app.alerts.AlertBellModel
import ca.traintimes.app.app.Tab
import ca.traintimes.app.app.TabBar
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.support.AlertFixtures
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referencePhone
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test

/**
 * The first train strip on Android (TT-311) against the Schedule canvas's boards 29 to 36 (TT-288, D159) with TT-301's
 * Android choices: Schedule at 7:21 with nothing in My trains and the strip under the status line, and the sheet that
 * Show me opens. Light and dark.
 */
class FirstTrainScreenshotTest {
    @get:Rule
    val paparazzi = referencePhone()

    @get:Rule
    val main = MainDispatcherRule()

    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @Test fun stripLight() = shoot(dark = false) { ScheduleWithStrip() }
    @Test fun stripDark() = shoot(dark = true) { ScheduleWithStrip() }

    @Test fun sheetLight() = shoot(dark = false) { Sheet() }
    @Test fun sheetDark() = shoot(dark = true) { Sheet() }

    @Composable
    private fun ScheduleWithStrip() {
        val bells: AlertBellModel = AlertFixtures.bells(AlertFixtures.rules(scope), scope)
        val strip = FirstTrainStrip(MemoryPreferences(), ScheduleFixtures.clock()).also { it.setScheduleReady(true) }
        val model = ScheduleFixtures.model(ScheduleFixtures.repository(), ScheduleFixtures.clock())
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                ScheduleScreen(model, now = { ScheduleFixtures.at(7, 21) }, bells = bells, firstTrain = strip)
            }
            TabBar(Tab.SCHEDULE, onTab = {}, warns = false)
        }
    }

    /** The sheet's content at the foot of the screen under the room Material keeps for the drag handle. */
    @Composable
    private fun Sheet() {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(TTColor.canvas, RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet))
                    .padding(top = 22.dp, bottom = 34.dp),
            ) {
                FirstTrainSheetContent(onPick = {})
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
