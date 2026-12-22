package ca.traintimes.app.livecard

import android.app.Notification
import android.content.Context
import org.robolectric.RuntimeEnvironment
import ca.traintimes.app.push.TrainNotifications
import ca.traintimes.shared.livecard.CardKey
import ca.traintimes.shared.livecard.DepartureCardContent
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The departure card's notification (TT-310, D164 (j)): from Android 16 QPR2 (API 36.1; Robolectric runs 37) a Live
 * Update (ongoing, a title, the standard style, not colourised, asking to be promoted, with its chip), before it the
 * same ongoing notification with no chip;
 * the question carries Yes and No; a swipe and a tap reach the app.
 */
@RunWith(RobolectricTestRunner::class)
class LiveCardNotificationTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val key = CardKey("LW-732", "20261105", "OA", "UN")
    private val counting = DepartureCardContent("11 min · Platform 2", "7:32 AM from Oakville · 3 min late", chip = "11min", asks = false)
    private val asking = DepartureCardContent("On board?", "7:32 AM departed", chip = null, asks = true)
    private val stale = Instant.fromEpochMilliseconds(System.currentTimeMillis() + 30 * 60_000)

    private fun build(content: DepartureCardContent, alerts: Boolean = false) = LiveCardNotifications.build(context, key, content, stale, alerts)

    @Test
    @Config(sdk = [37])
    fun fromAndroid16Qpr2ItIsALiveUpdateWithItsChip() {
        val notification = build(counting)
        assertTrue(notification.hasPromotableCharacteristics())
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING))
        assertEquals("11min", notification.shortCriticalText)
        assertEquals("11 min · Platform 2", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("7:32 AM from Oakville · 3 min late", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(TrainNotifications.LIVE_CARD, notification.channelId)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertTrue(notification.timeoutAfter > 0)
        assertTrue(notification.deleteIntent != null && notification.contentIntent != null)
        assertNull(notification.actions)
    }

    @Test
    @Config(sdk = [37])
    fun theQuestionAsksWithYesAndNoAndBuzzes() {
        val notification = build(asking, alerts = true)
        assertTrue(notification.hasPromotableCharacteristics())
        assertNull(notification.shortCriticalText)
        assertEquals(listOf("Yes", "No"), notification.actions.map { it.title.toString() })
        assertFalse(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
    }

    /** Android 16's first release (API 36.0) has no public Live Update API: the same card, ongoing, with no chip. */
    @Test
    @Config(sdk = [36])
    fun beforeAndroid16Qpr2ItIsAnOngoingNotificationWithNoChip() {
        val notification = build(counting)
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING))
        assertNull(notification.shortCriticalText)
        assertEquals("11 min · Platform 2", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
    }

    @Test
    @Config(sdk = [35])
    fun onAndroid15TooTheCardIsOngoing() {
        val notification = build(asking, alerts = true)
        assertEquals("On board?", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(listOf("Yes", "No"), notification.actions.map { it.title.toString() })
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
    }
}
