package ca.traintimes.app.ui

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode

/**
 * The one phone every screenshot test draws on (D161): a Pixel 9, in light and dark. Make the rule with
 * [referencePhone], and call `paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.dark)` first in a
 * dark test. References are recorded by CI (CLAUDE.md, Android).
 */
object ReferencePhone {
    val light: DeviceConfig = DeviceConfig.PIXEL_9
    val dark: DeviceConfig = DeviceConfig.PIXEL_9.copy(nightMode = NightMode.NIGHT)
}

fun referencePhone(): Paparazzi = Paparazzi(
    deviceConfig = ReferencePhone.light,
    theme = "android:Theme.Material.Light.NoActionBar",
)
