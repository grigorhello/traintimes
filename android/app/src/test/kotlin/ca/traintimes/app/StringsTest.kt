package ca.traintimes.app

import ca.traintimes.app.ui.referencePhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The written strings read back as the iPhone's copy says them (TT-298): values, escapes, emoji and line breaks. */
class StringsTest {
    @get:Rule
    val paparazzi = referencePhone()

    private val resources get() = paparazzi.context.resources

    @Test
    fun valuesTakeTheirPlaces() {
        assertEquals("Oakville to Union", resources.getString(R.string.schedule_route_title, "Oakville", "Union"))
        assertEquals("Reported Nov 5 at 7:21 AM", resources.getString(R.string.notice_reported_on, "Nov 5", "7:21 AM"))
        assertEquals("1 h 15 min", resources.getString(R.string.duration_hours_minutes, 1, 15))
        assertEquals("40 %", resources.getString(R.string.weather_value_percent, 40))
    }

    @Test
    fun textComesThroughWhole() {
        assertEquals("Have a good day ☀️", resources.getString(R.string.wish_goodDay))
        assertEquals("Welcome to\nTrain Times", resources.getString(R.string.welcome_title))
        assertEquals("We’ll use it next time. Change it in Settings.", resources.getString(R.string.maps_question_message))
        assertEquals(
            "First train 5:43 AM, arrives\u00A06:24 AM",
            resources.getString(R.string.widget_first_train_arrives, "5:43 AM", "6:24 AM"),
        )
        assertTrue(resources.getString(R.string.haptics_footnote).contains("Sounds & Haptics"))
    }
}
