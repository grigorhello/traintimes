package ca.traintimes.app.ui

import ca.traintimes.app.design.TrainTimesTheme
import org.junit.Rule
import org.junit.Test

class PlaceholderScreenTest {
    @get:Rule
    val paparazzi = referencePhone()

    @Test
    fun light() {
        paparazzi.snapshot {
            TrainTimesTheme { PlaceholderScreen() }
        }
    }

    @Test
    fun dark() {
        paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.dark)
        paparazzi.snapshot {
            TrainTimesTheme { PlaceholderScreen() }
        }
    }
}
