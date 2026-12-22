package ca.traintimes.app.welcome

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * The network's picture (the iPhone's `NetworkGeometry`, TT-206): seven lines out of Union at the hub, drawn on a
 * 390-wide design and scaled to the screen's width, in `GoLineColor.lines`' order (Lakeshore West to Lakeshore East).
 * Points are in dp.
 */
class NetworkGeometry(val hub: Offset, val scale: Float) {
    fun point(p: Offset): Offset = Offset(hub.x + (p.x - DESIGN_HUB.x) * scale, hub.y + (p.y - DESIGN_HUB.y) * scale)

    /** The line's far end, where its tile sits. */
    fun tip(index: Int): Offset = point(LINES[index].last())

    /** The line from the hub out, its corners rounded on a 16 dp radius. */
    fun path(index: Int, density: Float = 1f): Path {
        val points = LINES[index].map { point(it) * density }
        val path = Path()
        path.moveTo(points[0].x, points[0].y)
        for (k in 1 until points.size - 1) {
            val (p0, p1, p2) = Triple(points[k - 1], points[k], points[k + 1])
            val l1 = (p1 - p0).getDistance()
            val l2 = (p2 - p1).getDistance()
            val u1 = (p1 - p0) / l1
            val u2 = (p2 - p1) / l2
            val r = min(CORNER_RADIUS * scale * density, min(l1 / 2, l2 / 2))
            val inPoint = p1 - u1 * r
            val outPoint = p1 + u2 * r
            path.lineTo(inPoint.x, inPoint.y)
            path.quadraticTo(p1.x, p1.y, outPoint.x, outPoint.y)
        }
        path.lineTo(points.last().x, points.last().y)
        return path
    }

    /** The line's length in dp, for the glint's dash. */
    fun length(index: Int): Float =
        LINES[index].zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }.sum() * scale

    /** The rings 42 and 78 dp back from the tip, left out within 70 dp of the hub. */
    fun rings(index: Int): List<Offset> {
        val reversed = LINES[index].reversed()
        return RINGS_BACK.mapNotNull { back ->
            var distance = back
            for ((a, b) in reversed.zipWithNext()) {
                val l = hypot(b.x - a.x, b.y - a.y)
                if (distance <= l) {
                    val p = Offset(a.x + (b.x - a.x) * distance / l, a.y + (b.y - a.y) * distance / l)
                    return@mapNotNull if ((p - DESIGN_HUB).getDistance() > 70f) point(p) else null
                }
                distance -= l
            }
            null
        }
    }

    companion object {
        val DESIGN_HUB = Offset(195f, 400f)

        val LINES: List<List<Offset>> = listOf(
            listOf(Offset(195f, 412f), Offset(38f, 412f)),
            listOf(Offset(195f, 388f), Offset(132f, 388f), Offset(62f, 318f), Offset(38f, 318f)),
            listOf(Offset(195f, 390f), Offset(100f, 295f), Offset(100f, 184f)),
            listOf(Offset(195f, 400f), Offset(195f, 66f)),
            listOf(Offset(195f, 390f), Offset(290f, 295f), Offset(290f, 184f)),
            listOf(Offset(195f, 388f), Offset(258f, 388f), Offset(328f, 318f), Offset(352f, 318f)),
            listOf(Offset(195f, 412f), Offset(352f, 412f)),
        )

        /** A line's place in Bloom's stagger: Barrie in the middle first, then outward. */
        fun order(index: Int): Int = abs(index - 3)

        private const val CORNER_RADIUS = 16f
        private val RINGS_BACK = listOf(42f, 78f)
    }
}

/**
 * Where the picture sits on a screen `width` × `height` dp, drawn edge to edge (D164): Bloom's hub 22 dp above the
 * screen's middle, where Android's own splash left the icon; the welcome's 64 dp lower.
 */
data class WelcomeLayout(val width: Float, val height: Float) {
    val scale: Float get() = width / 390f
    val splashHub: Offset get() = Offset(width / 2, height / 2 - 22f)
    val welcomeHub: Offset get() = splashHub + Offset(0f, LaunchMotion.GLIDE)
}
