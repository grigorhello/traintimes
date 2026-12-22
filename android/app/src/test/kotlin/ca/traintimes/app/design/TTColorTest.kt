package ca.traintimes.app.design

import androidx.compose.ui.graphics.toArgb
import ca.traintimes.app.HandoffFiles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/** The Android colours are the iPhone's (TT-298): every colour set in Resources/Colors.xcassets, light and dark. */
class TTColorTest {
    private val tokens = mapOf(
        "Canvas" to TTColors::canvas,
        "Surface" to TTColors::surface,
        "SurfaceRaised" to TTColors::surfaceRaised,
        "Hairline" to TTColors::hairline,
        "ControlBorder" to TTColors::controlBorder,
        "Ink" to TTColors::ink,
        "InkSecondary" to TTColors::inkSecondary,
        "InkTertiary" to TTColors::inkTertiary,
        "Accent" to TTColors::accent,
        "AccentPressed" to TTColors::accentPressed,
        "OnAccent" to TTColors::onAccent,
        "AccentSoft" to TTColors::accentSoft,
        "OntimeInk" to TTColors::ontimeInk,
        "OntimeFill" to TTColors::ontimeFill,
        "DelayInk" to TTColors::delayInk,
        "DelayFill" to TTColors::delayFill,
        "CancelInk" to TTColors::cancelInk,
        "CancelFill" to TTColors::cancelFill,
        "ScheduledInk" to TTColors::scheduledInk,
        "ScheduledFill" to TTColors::scheduledFill,
        "Veil" to TTColors::veil,
        "Scrim" to TTColors::scrim,
        "CapsuleGlass" to TTColors::capsuleGlass,
        "CapsulePill" to TTColors::capsulePill,
        "CapsuleTile" to TTColors::capsuleTile,
        "WeatherSun" to TTColors::weatherSun,
        "WeatherCloud" to TTColors::weatherCloud,
        "WeatherRain" to TTColors::weatherRain,
        "WeatherSnow" to TTColors::weatherSnow,
        "WeatherMoon" to TTColors::weatherMoon,
    )

    private val colorSets = HandoffFiles.colors.listFiles { file -> file.name.endsWith(".colorset") }!!
        .associate { it.name.removeSuffix(".colorset") to it }

    @Test
    fun everyIPhoneColourHasItsToken() {
        assertEquals(colorSets.keys.sorted(), tokens.keys.sorted())
    }

    @Test
    fun lightMatchesTheIPhone() {
        for ((name, token) in tokens) {
            val iPhone = argb(colorSets.getValue(name), dark = false)
            assertEquals("$name in light", hex(iPhone), hex(token(LightColors).toArgb()))
        }
    }

    @Test
    fun darkMatchesTheIPhone() {
        for ((name, token) in tokens) {
            val iPhone = argb(colorSets.getValue(name), dark = true)
            assertEquals("$name in dark", hex(iPhone), hex(token(DarkColors).toArgb()))
        }
    }

    /** The colour set's sRGB value for one appearance, as ARGB: components "0x0C", alpha "0.880". */
    private fun argb(colorSet: File, dark: Boolean): Int {
        val colors = Json.parseToJsonElement(File(colorSet, "Contents.json").readText()).jsonObject.getValue("colors")
        val entry = colors.jsonArray.map { it.jsonObject }.single { color ->
            val appearances = color["appearances"]?.jsonArray.orEmpty()
                .map { it.jsonObject["value"]?.jsonPrimitive?.content }
            ("dark" in appearances) == dark
        }
        val color = entry.getValue("color").jsonObject
        assertEquals("${colorSet.name} colour space", "srgb", color.getValue("color-space").jsonPrimitive.content)
        val components = color.getValue("components").jsonObject
        fun channel(key: String) = component(components, key)
        val alpha = (components.getValue("alpha").jsonPrimitive.content.toDouble() * 255).roundToInt()
        return (alpha shl 24) or (channel("red") shl 16) or (channel("green") shl 8) or channel("blue")
    }

    private fun component(components: JsonObject, key: String): Int {
        val value = components.getValue(key).jsonPrimitive.content
        return when {
            value.startsWith("0x") -> value.removePrefix("0x").toInt(16)
            "." in value -> (value.toDouble() * 255).roundToInt()
            else -> value.toInt()
        }
    }

    private fun hex(argb: Int) = "#%08X".format(argb)
}
