package ca.traintimes.app.welcome

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkGeometryTest {
    @Test
    fun theDesignHubIsTheHubAndTheTipsScaleWithTheWidth() {
        val geometry = NetworkGeometry(Offset(200f, 440f), scale = 2f)
        // Barrie runs straight up from the hub: 334 design points, 668 at twice the size.
        assertEquals(Offset(200f, 440f - 668f), geometry.tip(3))
        assertEquals(334f * 2, geometry.length(3), 0.01f)
    }

    @Test
    fun ringsNearTheHubAreLeftOut() {
        val geometry = NetworkGeometry(NetworkGeometry.DESIGN_HUB, scale = 1f)
        // Lakeshore West is 157 long: its ring 78 back from the tip is 79 from the hub, 42 back is 115 from it.
        assertEquals(listOf(Offset(80f, 412f), Offset(116f, 412f)), geometry.rings(0))
    }

    @Test
    fun bloomSitsAboveTheMiddleAndTheWelcomeLower() {
        val layout = WelcomeLayout(390f, 844f)
        assertEquals(Offset(195f, 400f), layout.splashHub)
        assertEquals(Offset(195f, 464f), layout.welcomeHub)
        assertEquals(1f, layout.scale)
    }
}
