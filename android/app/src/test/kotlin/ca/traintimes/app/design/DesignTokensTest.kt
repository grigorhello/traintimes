package ca.traintimes.app.design

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import ca.traintimes.app.HandoffFiles
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Android sizes are the iPhone's (TT-298): every text style, space, radius and size in Shared/DesignTokens.swift,
 * by name, with its points as sp or dp. A token added on one side only fails here.
 */
class DesignTokensTest {
    private val swift = HandoffFiles.designTokens.readText()

    @Test
    fun textStylesMatchTheIPhone() {
        val iPhone = Regex("""static let (\w+)\s*=\s*Font\.system\(size: ([\d.]+), weight: \.(\w+)""")
            .findAll(swift).associate { it.groupValues[1] to "${it.groupValues[2].toFloat()} ${it.groupValues[3]}" }
        val android = fields(TTFont).mapValues { (_, value) ->
            val style = value as TextStyle
            "${style.fontSize.value} ${weights.getValue(style.fontWeight!!)}"
        }
        assertEquals(iPhone.toSortedMap(), android.toSortedMap())
    }

    @Test
    fun spacesMatchTheIPhone() = assertSizes("TTSpace", TTSpace)

    @Test
    fun radiiMatchTheIPhone() = assertSizes("TTRadius", TTRadius)

    @Test
    fun sizesMatchTheIPhone() = assertSizes("TTSize", TTSize)

    /** Every `name: CGFloat = n` in the Swift enum against the object's dp values. */
    private fun assertSizes(name: String, tokens: Any) {
        val body = swift.substringAfter("enum $name {").substringBefore("\n}")
        val iPhone = Regex("""(\w+): CGFloat = ([\d.]+)""").findAll(body)
            .associate { it.groupValues[1] to it.groupValues[2].toFloat() }
        // A dp token is a Float underneath: the object's fields hold the numbers.
        assertEquals(name, iPhone.toSortedMap(), fields(tokens).mapValues { it.value as Float }.toSortedMap())
    }

    private fun fields(tokens: Any): Map<String, Any> = tokens.javaClass.declaredFields
        .filter { !it.isSynthetic && it.name != "INSTANCE" && !it.name.startsWith("$") }
        .associate { field -> field.isAccessible = true; field.name to checkNotNull(field.get(null)) }

    private val weights = mapOf(
        FontWeight.Light to "light",
        FontWeight.Normal to "regular",
        FontWeight.Medium to "medium",
        FontWeight.SemiBold to "semibold",
        FontWeight.Bold to "bold",
        FontWeight.ExtraBold to "heavy",
    )
}
