package ca.traintimes.app.welcome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LaunchMotionTest {
    @Test
    fun theFirstEightSplashesPlayAtTheFullPace() {
        assertEquals(LaunchMotion.Pace.FULL, LaunchMotion.paceAfter(0))
        assertEquals(LaunchMotion.Pace.FULL, LaunchMotion.paceAfter(7))
        assertEquals(LaunchMotion.Pace.QUICK, LaunchMotion.paceAfter(8))
        assertEquals(2100L, LaunchMotion.timing(LaunchMotion.Pace.FULL).bloomMs)
        assertEquals(1300L, LaunchMotion.timing(LaunchMotion.Pace.QUICK).bloomMs)
    }

    @Test
    fun withNoPreferencesThePaceIsQuick() {
        assertEquals(LaunchMotion.Pace.QUICK, LaunchPace(null).pace)
    }

    @Test
    fun bloomStartsFromTheLaunchStillAndEndsAtRest() {
        val timing = LaunchMotion.Timing.FULL
        val start = BloomPose.at(0.0, timing)
        assertEquals(List(7) { 0f }, start.draw)
        assertEquals(0f, start.mark)
        // Barrie, in the middle, draws first.
        val early = BloomPose.at(timing.drawStart + 0.2, timing)
        assertTrue(early.draw[3] > early.draw[0])
        val end = BloomPose.at(timing.bloomMs / 1000.0, timing)
        end.draw.forEach { assertEquals(1f, it, 0.001f) }
        end.tiles.forEach { assertTrue(abs(1f - it) < 0.02f) }
        assertTrue(abs(1f - end.name) < 0.02f)
    }

    @Test
    fun theFoldTakesEverythingBackButTheMark() {
        val timing = LaunchMotion.Timing.QUICK
        val folded = BloomPose.folding(timing.foldDuration, timing)
        folded.draw.forEach { assertEquals(0f, it, 0.001f) }
        assertEquals(1f, folded.mark)
    }

    @Test
    fun theSpringsSettleWhereTheIPhonesDo() {
        // TTMotion.glide (0.45 s, 0.72) has settled within 1 %, 0.6 s in.
        assertTrue(abs(1 - LaunchMotion.glide.at(0.6)) < 0.01)
        assertEquals(0.0, LaunchMotion.glide.at(0.0), 0.0)
    }
}
