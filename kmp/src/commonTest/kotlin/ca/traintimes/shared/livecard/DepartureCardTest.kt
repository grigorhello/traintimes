package ca.traintimes.shared.livecard

import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.OriginFix
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.support.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/**
 * The departure card (TT-310, D172): its words for every moment on the Android differences canvas's board 4, the
 * server's push as `server/src/fcm.ts` writes it, and the 30 min window the app follows itself while it runs (the
 * iPhone's `LiveDepartureTests` and `ContentState(departure:…)`, and the server's `contentState`, word for word).
 */
class DepartureCardTest {
    private val day = ServiceDay(2026, 12, 22)
    private val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)
    private val words = CardWords.ENGLISH

    private fun at(hour: Int, minute: Int, second: Int = 0) = day.at(hour, minute, second)

    /** The 5:13 PM from Union to Clarkson (26 min), with what the feeds say. */
    private fun train(
        delay: Int = 0,
        status: TrainStatus = if (delay >= 3) TrainStatus.Delayed(delay, at(17, 0)) else TrainStatus.OnTime,
        platform: Platform = Platform.Published("7"),
        metres: Double? = null,
        seen: Instant? = null,
        hasLeftOrigin: Boolean = false,
        id: String = "LW-513",
        minute: Int = 13,
    ): Departure {
        val scheduled = at(17, minute)
        val live = status is TrainStatus.OnTime || status is TrainStatus.Delayed
        return Departure(
            trip = Trip(TripKey(day, id), scheduled, scheduled.plusSeconds(26 * 60.0), platform, emptyList()),
            status = status,
            expectedDeparture = if (live) scheduled.plusSeconds(delay * 60.0) else null,
            expectedArrival = if (live) scheduled.plusSeconds((26 + delay) * 60.0) else null,
            originFix = metres?.let { OriginFix(it, seen ?: at(17, 0)) },
            hasLeftOrigin = hasLeftOrigin,
        )
    }

    private fun card(departure: Departure, now: Instant): CardState =
        assertNotNull(LiveDeparture.of(departure, now)).cardState("Union Station GO", now, formatter)

    private fun content(state: CardState) = DepartureCardContent.of(state, words)

    // The words (board 4)

    @Test
    fun aLateTrainCountsDownWithItsPlatformAndDelay() {
        val state = card(train(delay = 3), at(17, 5))
        val content = content(state)
        assertEquals("11 min · Platform 7", content.title)
        assertEquals("5:16 PM from Union · 3 min late", content.text)
        assertEquals("11min", content.chip)
        assertFalse(content.asks)
    }

    @Test
    fun aPlatformNotPostedYetReadsADash() {
        val content = content(card(train(platform = Platform.Pending), at(17, 1)))
        assertEquals("12 min · Platform –", content.title)
        assertEquals("5:13 PM from Union", content.text)
        assertEquals("12min", content.chip)
    }

    @Test
    fun boardingSaysWhenItLeaves() {
        // No position: the last 2 min board by the clock (D69).
        val content = content(card(train(delay = 3), at(17, 14, 30)))
        assertEquals("Boarding · Platform 7", content.title)
        assertEquals("5:16 PM from Union · leaves in 1 min", content.text)
        assertEquals("Board", content.chip)
    }

    @Test
    fun aTrainStandingThereSaysDepartingPastItsTime() {
        // GO's feed places it at the station past its time: still boarding (TT-233), "Departing" in the minutes' place.
        val content = content(card(train(metres = 40.0, seen = at(17, 13, 30)), at(17, 14)))
        assertEquals("Boarding · Platform 7", content.title)
        assertEquals("5:13 PM from Union · Departing", content.text)
        assertEquals("Board", content.chip)
    }

    @Test
    fun onceItHasLeftItAsksWithYesAndNo() {
        val state = card(train(), at(17, 14))
        assertTrue(state.isAsking)
        val content = content(state)
        assertEquals("On board?", content.title)
        assertEquals("5:13 PM departed", content.text)
        assertNull(content.chip)
        assertTrue(content.asks)
    }

    @Test
    fun theEndPushLastLookIsItsLine() {
        val content = content(CardState(phase = CardState.DEPARTED, title = "Departed 5:13 PM"))
        assertEquals("Departed 5:13 PM", content.title)
        assertFalse(content.asks)
    }

    // The window (the iPhone's LiveDeparture)

    @Test
    fun theWindowOpensThirtyMinutesBeforeTheExpectedDeparture() {
        assertNull(LiveDeparture.of(train(delay = 5), at(16, 47, 59)))
        assertEquals(LiveDeparture.Phase.COUNTING_DOWN, LiveDeparture.of(train(delay = 5), at(16, 48))?.phase)
    }

    @Test
    fun aCancelledTrainNeverGoesLive() {
        assertNull(LiveDeparture.of(train(status = TrainStatus.Cancelled(at(17, 0))), at(17, 5)))
    }

    @Test
    fun theQuestionEndsTenMinutesAfterItsTimeOrAtYourStop() {
        assertEquals(LiveDeparture.Phase.DEPARTED, LiveDeparture.of(train(), at(17, 22, 59))?.phase)
        assertNull(LiveDeparture.of(train(), at(17, 23)))
        assertEquals(at(17, 23), LiveDeparture.endsAt(train()))
    }

    @Test
    fun theTrainStillToLeaveComesBeforeOneThatLeft() {
        val left = train(id = "LW-503", minute = 3)
        val next = train(id = "LW-513")
        val live = LiveDeparture.earliest(listOf(left, next), at(17, 5)) { true }
        assertEquals("LW-513", live?.key?.tripId)
        assertNull(LiveDeparture.earliest(listOf(left, next), at(17, 5)) { false })
    }

    @Test
    fun theStateIsTheServersWordForWord() {
        // `contentState` in server/src/activity.ts for the same train at 5:05 PM.
        val state = card(train(delay = 3), at(17, 5))
        assertEquals(CardState.COUNTING_DOWN, state.phase)
        assertEquals("5:16 PM from Union", state.title)
        assertEquals("Union", state.station)
        assertEquals("11 min", state.minutes)
        assertEquals("Platform", state.label)
        assertEquals("3 min late", state.delay)
        assertEquals("7", state.platformNumber)
        assertTrue(state.late)
        assertEquals("Updated 5:05 PM", state.updated)
        assertEquals(at(17, 16), state.leavesAt)
    }

    // The server's push (`cardData` in server/src/fcm.ts)

    private fun push(event: String = "update", state: CardState, title: String? = null) = buildMap {
        put("type", "card")
        put("event", event)
        put("tripId", "LW-513")
        put("serviceDate", "20261222")
        put("originId", "UN")
        put("destinationId", "CL")
        put("state", state.encode())
        put("timestamp", "1766441100")
        put("staleDate", "1766442180")
        if (title != null) {
            put("title", title)
            put("body", "")
        }
    }

    @Test
    fun aPushCarriesItsTrainStateAndTimes() {
        val sent = card(train(delay = 3), at(17, 5))
        val push = assertNotNull(CardPush.of(push(state = sent)))
        assertEquals(CardKey("LW-513", "20261222", "UN", "CL"), push.key)
        assertEquals("20261222|LW-513|UN|CL", push.key.id)
        assertEquals(CardPush.Event.UPDATE, push.event)
        assertEquals(sent, push.state)
        assertEquals(Instant.fromEpochSeconds(1766441100), push.sentAt)
        assertEquals(Instant.fromEpochSeconds(1766442180), push.staleAt)
        assertNull(push.alertTitle)
    }

    @Test
    fun theServersOwnJsonReads() {
        val json = """{"phase":"departed","title":"5:13 PM departed","now":"","label":"","late":false,"position":0,""" +
            """"isClose":false,"updated":"Updated 5:14 PM","asks":true,"someday":"a new key"}"""
        val state = assertNotNull(CardState.decode(json))
        assertTrue(state.isAsking)
        assertEquals("5:13 PM departed", state.title)
    }

    @Test
    fun anAlertingUpdateBuzzesOnce() {
        val boarding = CardPush.of(push(state = card(train(), at(17, 8)), title = "Time to board the 5:13 PM train"))
        assertEquals(true, boarding?.boardsNow)
        val question = CardPush.of(push(state = card(train(), at(17, 14)), title = "On the 5:13 PM train?"))
        assertEquals(false, question?.boardsNow)
        assertEquals("On the 5:13 PM train?", question?.alertTitle)
        // The start's alert is the card's own first sound, never Time to board.
        val start = CardPush.of(push(event = "start", state = card(train(), at(16, 43)), title = "5:13 PM departs in 30 min"))
        assertEquals(false, start?.boardsNow)
    }

    @Test
    fun anythingElseIsNotACard() {
        assertNull(CardPush.of(mapOf("type" to "alert", "title" to "Late")))
        assertNull(CardPush.of(push(event = "pause", state = card(train(), at(17, 5)))))
        assertNull(CardPush.of(push(state = card(train(), at(17, 5))) + ("state" to "{")))
        assertNull(CardPush.of(push(state = card(train(), at(17, 5))) - "tripId"))
    }

    // The card ends with its alert (TT-240, D118)

    @Test
    fun aSwitchedOnAlertStandsBehindTheCard() {
        val route = Route(Station("UN", "Union Station GO"), Station("CL", "Clarkson GO"), Line("LW", "Lakeshore West", null))
        val trip = train().trip
        val card = CardKey.of(trip.key, "UN", "CL")
        assertTrue(AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip, route).covers(card))
        assertFalse(AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip, route, paused = true).covers(card))
        assertTrue(AlertRule.of("r", AlertRule.Kind.REPEATING, trip, route, weekdays = listOf(day.isoWeekday)).covers(card))
        assertFalse(AlertRule.of("r", AlertRule.Kind.REPEATING, trip, route, weekdays = listOf(day.adding(1).isoWeekday)).covers(card))
        assertFalse(AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip, route).covers(card.copy(destinationId = "OA")))
        assertEquals(card, CardKey.parse(card.id))
    }
}
