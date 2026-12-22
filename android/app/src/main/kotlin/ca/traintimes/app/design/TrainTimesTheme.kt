package ca.traintimes.app.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Light or dark with the phone, in the iPhone's tokens (TT-298): [TTColor] for the colours, and Material's own colours
 * and body text set from them, so a Material piece left at its defaults still looks like the app. The phone's font
 * size setting is kept out (D23): text is drawn at [TTFont]'s sizes on every phone.
 */
@Composable
fun TrainTimesTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (darkTheme) DarkColors else LightColors
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalTTColors provides colors,
        LocalTTDark provides darkTheme,
        LocalDensity provides Density(density.density, fontScale = 1f),
    ) {
        MaterialTheme(
            colorScheme = materialColors(colors, darkTheme),
            typography = Typography(bodyLarge = TTFont.body),
            content = content,
        )
    }
}

/** Whether the app draws dark, for the few things the iPhone draws differently in dark (a line tile's edge, D49). */
val LocalTTDark = staticCompositionLocalOf { false }

private fun materialColors(colors: TTColors, darkTheme: Boolean) =
    (if (darkTheme) darkColorScheme() else lightColorScheme()).copy(
        primary = colors.accent,
        onPrimary = colors.onAccent,
        primaryContainer = colors.accentSoft,
        onPrimaryContainer = colors.ink,
        background = colors.canvas,
        onBackground = colors.ink,
        surface = colors.surface,
        onSurface = colors.ink,
        surfaceVariant = colors.surfaceRaised,
        onSurfaceVariant = colors.inkSecondary,
        outline = colors.controlBorder,
        outlineVariant = colors.hairline,
        error = colors.cancelInk,
        errorContainer = colors.cancelFill,
        scrim = colors.scrim,
    )
