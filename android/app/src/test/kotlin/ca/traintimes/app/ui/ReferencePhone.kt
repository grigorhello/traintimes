package ca.traintimes.app.ui

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import com.android.resources.NightMode

/**
 * The one phone every screenshot test draws on (D161): a Pixel 9, in light and dark. Make the rule with
 * [referencePhone], and call `paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.dark)` first in a
 * dark test. References are recorded by CI (CLAUDE.md, Android).
 */
object ReferencePhone {
    val light: DeviceConfig = DeviceConfig.PIXEL_9
    val dark: DeviceConfig = DeviceConfig.PIXEL_9.copy(nightMode = NightMode.NIGHT)

    /** A sheet longer than the screen, such as the design tokens (TT-298): the phone's width, as tall as it needs. */
    val sheetLight: DeviceConfig = light.copy(screenHeight = SHEET_HEIGHT)
    val sheetDark: DeviceConfig = dark.copy(screenHeight = SHEET_HEIGHT)
}

/** Room for the longest sheet, in pixels; the image is cut to the sheet's own height. */
private const val SHEET_HEIGHT = 12_000
private const val THEME = "android:Theme.Material.Light.NoActionBar"

fun referencePhone(): Paparazzi = Paparazzi(deviceConfig = ReferencePhone.light, theme = THEME)

/**
 * The reference phone for a sheet: drawn at the phone's full resolution and cut to the content's height, so a long
 * sheet stays readable. A dark test calls `paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.sheetDark,
 * renderingMode = RenderingMode.SHRINK)` first.
 */
fun referenceSheet(): Paparazzi = Paparazzi(
    deviceConfig = ReferencePhone.sheetLight,
    theme = THEME,
    renderingMode = RenderingMode.SHRINK,
    useDeviceResolution = true,
)
