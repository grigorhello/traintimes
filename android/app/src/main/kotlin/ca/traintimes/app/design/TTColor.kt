package ca.traintimes.app.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The colour tokens (TT-298): the iPhone's `Resources/Colors.xcassets`, value for value, light and dark. Read them in
 * a composable as on the iPhone, `TTColor.accent`; [TrainTimesTheme] picks the set. `TTColorTest` fails when a value
 * here differs from the iPhone's or a colour is missing on either side: add a new colour to both in the same PR.
 */
@Immutable
class TTColors(
    val canvas: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val hairline: Color,
    val controlBorder: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val accent: Color,
    val accentPressed: Color,
    val onAccent: Color,
    val accentSoft: Color,
    /** Green, the accent: "On time" reads as good news (TT-156, D49). */
    val ontimeInk: Color,
    val ontimeFill: Color,
    val delayInk: Color,
    val delayFill: Color,
    val cancelInk: Color,
    val cancelFill: Color,
    val scheduledInk: Color,
    val scheduledFill: Color,
    /** The frosted tint over the timetable while the station picker is open (TT-161, D54). */
    val veil: Color,
    /** The dim under the first turn's sheet (TT-265, D135). */
    val scrim: Color,
    /** The alert capsule's glass (TT-191, D71), its action pill and a day tile that is off. */
    val capsuleGlass: Color,
    val capsulePill: Color,
    val capsuleTile: Color,
    /** The weather glyphs (TT-226): only the sun, moon, drops and flakes carry colour. */
    val weatherSun: Color,
    val weatherCloud: Color,
    val weatherRain: Color,
    val weatherSnow: Color,
    val weatherMoon: Color,
)

/** The colours in light. */
val LightColors = TTColors(
    canvas = Color(0xFFF6F7FB),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFEDEFF5),
    hairline = Color(0xFFE2E6EE),
    controlBorder = Color(0xFF7C8AA0),
    ink = Color(0xFF111827),
    inkSecondary = Color(0xFF475569),
    inkTertiary = Color(0xFF5E6E85),
    accent = Color(0xFF0C7B53),
    accentPressed = Color(0xFF095F40),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFDDF3E9),
    ontimeInk = Color(0xFF0C7B53),
    ontimeFill = Color(0xFFDDF3E9),
    delayInk = Color(0xFF92400E),
    delayFill = Color(0xFFFEF3C7),
    cancelInk = Color(0xFFB91C1C),
    cancelFill = Color(0xFFFEE2E2),
    scheduledInk = Color(0xFF475569),
    scheduledFill = Color(0xFFEDEFF5),
    veil = Color(0x9EE2E6EE),
    scrim = Color(0x52111827),
    capsuleGlass = Color(0xE0FFFFFF),
    capsulePill = Color(0x12111827),
    capsuleTile = Color(0x0F111827),
    weatherSun = Color(0xFFF0A000),
    weatherCloud = Color(0xFF8A96AB),
    weatherRain = Color(0xFF2E86F0),
    weatherSnow = Color(0xFF45AEEA),
    weatherMoon = Color(0xFF8A96AB),
)

/** The colours in dark. */
val DarkColors = TTColors(
    canvas = Color(0xFF0C111B),
    surface = Color(0xFF161E2C),
    surfaceRaised = Color(0xFF222B3B),
    hairline = Color(0xFF2A3446),
    controlBorder = Color(0xFF6B7891),
    ink = Color(0xFFF4F7FB),
    inkSecondary = Color(0xFFB8C3D4),
    inkTertiary = Color(0xFF8C99AD),
    accent = Color(0xFF6EE7B7),
    accentPressed = Color(0xFFA7F3D0),
    onAccent = Color(0xFF0B1F17),
    accentSoft = Color(0xFF163A2C),
    ontimeInk = Color(0xFF6EE7B7),
    ontimeFill = Color(0xFF163A2C),
    delayInk = Color(0xFFFDE68A),
    delayFill = Color(0xFF422D12),
    cancelInk = Color(0xFFFCA5A5),
    cancelFill = Color(0xFF431C24),
    scheduledInk = Color(0xFFB8C3D4),
    scheduledFill = Color(0xFF222B3B),
    veil = Color(0x660C111B),
    scrim = Color(0x8F000000),
    capsuleGlass = Color(0xDB283040),
    capsulePill = Color(0x21FFFFFF),
    capsuleTile = Color(0x1AFFFFFF),
    weatherSun = Color(0xFFFFD24A),
    weatherCloud = Color(0xFFB4BECF),
    weatherRain = Color(0xFF5CB0FF),
    weatherSnow = Color(0xFFA8DDFF),
    weatherMoon = Color(0xFFE6E9F2),
)

/** The colours [TrainTimesTheme] provides. */
val LocalTTColors = staticCompositionLocalOf { LightColors }

/** The current colours, light or dark with the phone: `TTColor.ink`, as the iPhone writes it. */
val TTColor: TTColors
    @Composable
    @ReadOnlyComposable
    get() = LocalTTColors.current
