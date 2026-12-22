package ca.traintimes.app.welcome

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.support.EVENING
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.MORNING
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referencePhone
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.rules.StationSuggestions.Field
import org.junit.Rule
import org.junit.Test

/**
 * The first launch at rest, against the Route and stations canvas's boards 1 to 5 (TT-206) with TT-301's Android
 * choices: the welcome, step 1, step 2 before and after noon, a moment of Bloom, and the route form behind "Search
 * stations" (TT-303). Light and dark.
 */
class WelcomeScreenshotTest {
    @get:Rule
    val paparazzi = referencePhone()

    @get:Rule
    val main = MainDispatcherRule()

    @Test fun welcomeLight() = shoot(dark = false) { Flow(model()) }
    @Test fun welcomeDark() = shoot(dark = true) { Flow(model()) }

    @Test fun linesLight() = shoot(dark = false) { Flow(model().apply { chooseYourLine() }) }
    @Test fun linesDark() = shoot(dark = true) { Flow(model().apply { chooseYourLine() }) }

    @Test fun stationMorningLight() = shoot(dark = false) { Flow(model().apply { pick("MI") }) }
    @Test fun stationMorningDark() = shoot(dark = true) { Flow(model().apply { pick("MI") }) }

    /** From noon Union is filled in first; Lakeshore West's fifteen stations scroll. */
    @Test fun stationEveningLight() = shoot(dark = false) { Flow(model(EVENING).apply { pick("LW") }) }
    @Test fun stationEveningDark() = shoot(dark = true) { Flow(model(EVENING).apply { pick("LW") }) }

    /** Bloom 0.8 s in at the full pace: Barrie drawn furthest, the tiles popping, the name not in yet. */
    @Test fun bloomLight() = shoot(dark = false) { Bloom(0.8) }
    @Test fun bloomDark() = shoot(dark = true) { Bloom(0.8) }

    // The route form behind "Search stations" (TT-303): from step 1, and from a name in step 2 with Union kept.
    @Test fun searchLight() = shoot(dark = false) { Flow(model().apply { chooseYourLine(); searchStations() }) }
    @Test fun searchDark() = shoot(dark = true) { Flow(model().apply { chooseYourLine(); searchStations() }) }

    @Test fun searchFromStepTwoLight() = shoot(dark = false) { Flow(model().apply { pick("LW"); search(Field.FROM) }) }
    @Test fun searchFromStepTwoDark() = shoot(dark = true) { Flow(model().apply { pick("LW"); search(Field.FROM) }) }

    private fun model(clock: AppClock = MORNING) = WelcomeViewModel(clock, FakeHaptics())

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
private fun Flow(model: WelcomeViewModel) {
    WelcomeFlow(model = model, onRoute = {}, startsOnSplash = false)
}

@Composable
private fun Bloom(seconds: Double) {
    BoxWithConstraints(Modifier.fillMaxSize().background(TTColor.canvas)) {
        BloomStage(
            layout = WelcomeLayout(maxWidth.value, maxHeight.value),
            pose = BloomPose.at(seconds, LaunchMotion.Timing.FULL),
            drawsTiles = true,
        )
    }
}
