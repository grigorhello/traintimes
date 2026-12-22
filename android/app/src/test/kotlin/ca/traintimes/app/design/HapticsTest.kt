package ca.traintimes.app.design

import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticsTest {
    @Test
    fun theMomentsAreTheIPhones() {
        assertEquals(HapticFeel.TAP, HapticMoment.PRESS.feel)
        assertEquals(HapticFeel.TICK, HapticMoment.CHOICE.feel)
        assertEquals(HapticFeel.TICK, HapticMoment.DAY.feel)
        assertEquals(HapticFeel.RAIL_JOINT, HapticMoment.FIRST_TRAINS.feel)
        assertEquals(260L, HapticMoment.FIRST_TRAINS.delayMs)
        assertEquals(310L, HapticMoment.SWAP.delayMs)
        assertEquals(HapticFeel.BLOOM, HapticMoment.TILES.feel)
        assertEquals(23, HapticMoment.entries.size)
    }

    @Test
    fun railJointIsATickThenAThudOnAPixel() {
        val script = HapticScript.of(HapticFeel.RAIL_JOINT)
        assertEquals(
            listOf(HapticScript.Step(Composition.PRIMITIVE_TICK, 0.55f), HapticScript.Step(Composition.PRIMITIVE_THUD, 1f, 100)),
            script.steps,
        )
        assertEquals(HapticScript.Fallback.Predefined(VibrationEffect.EFFECT_DOUBLE_CLICK), script.fallback)
    }

    @Test
    fun theAlarmIsFiveClicksOrFiveBuzzes() {
        val script = HapticScript.of(HapticFeel.ALARM)
        assertEquals(5, script.steps.size)
        assertEquals(listOf(0, 180, 180, 180, 180), script.steps.map { it.delayMs })
        val buzz = script.fallback as HapticScript.Fallback.Buzz
        assertEquals(listOf(0L, 40L, 140L, 40L, 140L, 40L, 140L, 40L, 140L, 40L), buzz.timings)
    }

    @Test
    fun onlyTheArrivingNudgeAndTheAlarmIgnoreTouchFeedbackOff() {
        assertEquals(setOf(HapticFeel.ARRIVING, HapticFeel.ALARM), HapticFeel.entries.filter { it.playsWithTouchFeedbackOff }.toSet())
        assertFalse(HapticFeel.TAP.playsWithTouchFeedbackOff)
        assertTrue(HapticFeel.entries.all { HapticScript.of(it).steps.isNotEmpty() })
    }
}
