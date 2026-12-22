package ca.traintimes.shared.formatter

import ca.traintimes.shared.support.Samples
import kotlin.test.Test
import kotlin.test.assertEquals

class CopyTest {
    /** Every template the shared code writes is `design/handoff/Localizable.strings`' own, word for word. */
    @Test
    fun templatesMatchTheHandoffStrings() {
        val strings = Samples.bytes("design/handoff/Localizable.strings").decodeToString()
        val entry = Regex("^\"([^\"]+)\" = \"((?:[^\"\\\\]|\\\\.)*)\";", RegexOption.MULTILINE)
        val handoff = entry.findAll(strings).associate { it.groupValues[1] to it.groupValues[2].replace("\\\"", "\"").replace("\\U00A0", "\u00A0") }
        for ((key, template) in Copy.templates) assertEquals(handoff[key], template, key)
    }

    @Test
    fun formatsPositionalAndNumberedArguments() {
        assertEquals("No trains for 48 min · next 6:40 PM", Copy.text("schedule.no_trains_gap", "48 min", "6:40 PM"))
        assertEquals("1 h 20 min", Copy.format("%1\$d h %2\$d min", listOf(1, 20)))
        assertEquals("20 then 1", Copy.format("%2\$d then %1\$d", listOf(1, 20)))
        assertEquals("100%", Copy.format("%d%%", listOf(100)))
    }
}
