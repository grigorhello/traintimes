package ca.traintimes.app.push

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The alert server's FCM data messages (TT-300, `server/src/fcm.ts`) as the app reads them. */
class PushAlertTest {
    @Test
    fun aTrainsChangeOpensItsTrip() {
        val alert = PushAlert.of(
            mapOf(
                "type" to "alert", "title" to "7:32 AM is 9 min late", "body" to "Oakville to Union", "category" to "trip.change",
                "tripId" to "LW-0732", "serviceDate" to "20261105", "originId" to "OA", "destinationId" to "UN",
            ),
        )!!
        assertEquals("7:32 AM is 9 min late", alert.title)
        assertEquals(NotificationLink.Train(TripKey(ServiceDay(2026, 11, 5), "LW-0732"), "OA", "UN", null), alert.link)
        assertEquals(false, alert.isDepartureQuestion)
    }

    @Test
    fun aUsualTrainsChangeOpensMyTrains() {
        val alert = PushAlert.of(mapOf("type" to "alert", "title" to "Your 7:32 AM changed", "ruleId" to "r1"))!!
        assertEquals(NotificationLink.Alerts("r1"), alert.link)
        assertEquals("rule|r1".hashCode(), alert.notificationId)
    }

    @Test
    fun cardsAndTheDepartureQuestionWait() {
        assertNull(PushAlert.of(mapOf("type" to "card", "title" to "x")))
        assertNull(PushAlert.of(mapOf("type" to "alert")))
        assertTrue(PushAlert.of(mapOf("type" to "alert", "title" to "On board?", "kind" to "departure"))!!.isDepartureQuestion)
    }
}
