package ca.traintimes.app.autoride

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.RecordingAnalytics
import kotlin.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TT-316 (D120, D177): two Not on it within 14 days turn Ride starts by itself off; the one-time strip shows once. */
class AutoRideStoreTest {
    @After
    fun tearDown() = Analytics.reset()

    private val day = Instant.parse("2026-12-22T22:00:00Z")

    @Test
    fun twoNotOnItWithinFourteenDaysTurnItOff() {
        val store = AutoRideStore(MemoryPreferences())
        assertFalse(store.recordNotOnIt(day))
        assertFalse(store.isOff)
        assertTrue(store.recordNotOnIt(day.plusDays(13)))
        assertTrue(store.isOff)
        assertEquals(day.plusDays(13), store.turnedOffAt)
        store.turnOn()
        assertFalse(store.isOff)
        assertNull(store.turnedOffAt)
        // The count went with it.
        assertFalse(store.recordNotOnIt(day.plusDays(14)))
    }

    @Test
    fun notOnItFifteenDaysApartNeverTurnsItOff() {
        val store = AutoRideStore(MemoryPreferences())
        store.recordNotOnIt(day)
        assertFalse(store.recordNotOnIt(day.plusDays(15)))
        assertFalse(store.isOff)
    }

    @Test
    fun theStripShowsOnceDueWhileItReadsOnUntilAnswered() {
        val analytics = RecordingAnalytics.install()
        val store = AutoRideStore(MemoryPreferences())
        var readsOn = true
        val strip = AutoRideStrip(store) { readsOn }
        assertFalse(strip.isShown)
        store.stripDue = true
        assertTrue(strip.isShown)
        readsOn = false
        assertFalse(strip.isShown)
        readsOn = true
        strip.ok()
        assertFalse(strip.isShown)
        assertTrue(analytics.events.isEmpty())
    }

    @Test
    fun turnOffFromTheStripTurnsItOffOnce() {
        val analytics = RecordingAnalytics.install()
        val store = AutoRideStore(MemoryPreferences())
        store.stripDue = true
        val strip = AutoRideStrip(store) { !store.isOff }
        strip.turnOff()
        assertTrue(store.isOff)
        assertFalse(strip.isShown)
        val event = analytics.events.single { it.name == "setting_changed" }.properties
        assertEquals("auto_ride", event["setting"])
        assertEquals("off", event["value"])
    }

    private fun Instant.plusDays(days: Int) = Instant.fromEpochSeconds(epochSeconds + days * 24L * 3600)
}
