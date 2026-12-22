package ca.traintimes.shared.alerts

import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.support.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** My trains' rules (the iPhone's `AlertRuleTests`, `AlertDaysTests`, `HTTPAlertServerTests`), as the Android app reads them. */
class AlertRuleTest {
    private val tuesday = ServiceDay(2026, 12, 22)
    private val route = Route(
        GoNetwork.stations.first { it.id == "OA" },
        GoNetwork.stations.first { it.id == "UN" },
        GoNetwork.lineServing("OA", "UN"),
    )

    private fun trip(day: ServiceDay, id: String = "t1", hour: Int = 7, minute: Int = 32) =
        Trip(TripKey(day, id), day.at(hour, minute), day.at(hour + 1, minute), Platform.Pending, emptyList())

    @Test
    fun aOneTripAlertCoversItsOwnTrainOnly() {
        val rule = AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip(tuesday), route)
        assertTrue(rule.covers(trip(tuesday), route))
        assertFalse(rule.covers(trip(tuesday.adding(1)), route))
        assertFalse(rule.covers(trip(tuesday, id = "t2"), route))
        assertFalse(rule.covers(trip(tuesday), Route(route.to, route.from, route.line)))
        assertEquals(tuesday, rule.trip?.serviceDay)
        assertEquals("20261222", rule.serviceDate)
    }

    @Test
    fun aRepeatAlertCoversItsUsualTrainOnItsDays() {
        val rule = AlertRule.of("a", AlertRule.Kind.REPEATING, trip(tuesday), route, weekdays = listOf(1, 2, 3, 4, 5))
        val wednesday = tuesday.adding(1)
        assertTrue(rule.covers(trip(wednesday, id = "other"), route))
        assertFalse(rule.covers(trip(tuesday.adding(4)), route), "Saturday is not one of its days")
        assertFalse(rule.covers(trip(wednesday, minute = 40), route), "another time of day")
        assertTrue(rule.isUsualTrain(trip(tuesday.adding(5)), route), "its train on any day")
    }

    @Test
    fun theNextRingDaySkipsTodayOnceTheTrainHasLeft() {
        val rule = AlertRule.of("a", AlertRule.Kind.REPEATING, trip(tuesday), route, weekdays = listOf(2, 4))
        assertEquals(tuesday, rule.nextRingDay(tuesday, tuesday.at(7, 0)))
        assertEquals(tuesday.adding(2), rule.nextRingDay(tuesday, tuesday.at(8, 0)))
        val once = AlertRule.of("b", AlertRule.Kind.THIS_TRIP, trip(tuesday.adding(3)), route)
        assertEquals(tuesday.adding(3), once.nextRingDay(tuesday, tuesday.at(8, 0)))
        assertFalse(once.copy(serviceDate = "20261221").isCurrent(tuesday))
        assertTrue(rule.isCurrent(tuesday.adding(30)))
    }

    @Test
    fun theRouteComesBackFromTheNetwork() {
        val rule = AlertRule.of("a", AlertRule.Kind.THIS_TRIP, trip(tuesday), route)
        assertEquals(route, rule.route)
    }

    @Test
    fun daysReadAsTheIPhoneWritesThem() {
        assertEquals("Mon to Fri", AlertDays.summary(listOf(5, 1, 2, 3, 4)))
        assertEquals("Every day", AlertDays.summary(AlertDays.WEEK))
        assertEquals("Sat and Sun", AlertDays.summary(listOf(6, 7)))
        assertEquals("Mon, Wed, Fri", AlertDays.summary(listOf(1, 3, 5)))
        assertNull(AlertDays.summary(emptyList()))
        assertEquals("Every Mon", AlertDays.cardWords(listOf(1)))
        assertEquals("5 days", AlertDays.cardWords(listOf(1, 2, 3, 5, 6)))
        assertEquals(listOf(1, 2, 3, 4, 5), AlertDays.repeatDays(tuesday))
        assertEquals(listOf(6), AlertDays.repeatDays(tuesday.adding(4)))
    }

    @Test
    fun aDayTileNeverLeavesNoneLit() {
        assertEquals(listOf(2, 4), AlertDays.toggled(4, emptyList(), ownDay = 2))
        assertEquals(listOf(2), AlertDays.toggled(2, listOf(2), ownDay = 2))
        assertEquals(listOf(4), AlertDays.toggled(2, listOf(2, 4), ownDay = 2))
        assertEquals(listOf(1, 2, 4), AlertDays.toggled(1, listOf(2, 4), ownDay = 2))
    }

    @Test
    fun theServerGetsTheIPhonesBodies() = runTest {
        val sent = mutableListOf<Triple<String, String, String?>>()
        var reply = HttpReply(200, "{}")
        val server = HttpAlertServer({ method, url, body -> sent += Triple(method, url, body); reply }, base = "https://alerts.test")
        val rule = AlertRule.of("r1", AlertRule.Kind.REPEATING, trip(tuesday), route, weekdays = listOf(1, 2))
        server.register(InstallationRegistration("fcm-token", "12h"), "inst")
        server.save(rule, "inst")
        server.delete("r1", "inst")
        assertEquals(Triple("PUT", "https://alerts.test/v1/installations/inst", """{"deviceToken":"fcm-token","timeFormat":"12h","environment":"production","platform":"android"}"""), sent[0])
        assertEquals("https://alerts.test/v1/installations/inst/rules/r1", sent[1].second)
        assertEquals(
            """{"id":"r1","kind":"repeat","tripId":"t1","serviceDate":"20261222","line":"LW","scheduledDeparture":"2026-12-22T12:32:00Z","origin":{"id":"OA","name":"Oakville GO"},"destination":{"id":"UN","name":"Union Station GO"},"weekdays":[1,2],"paused":false}""",
            sent[1].third,
        )
        assertEquals(Triple("DELETE", "https://alerts.test/v1/installations/inst/rules/r1", null), sent[2])

        // The departure card (TT-310): the start token and the Lock Screen card switch, then the card's reports.
        server.register(InstallationRegistration("fcm-token", "24h", startToken = "fcm-token", liveActivities = false), "inst")
        assertEquals(
            """{"deviceToken":"fcm-token","timeFormat":"24h","environment":"production","platform":"android","startToken":"fcm-token","liveActivities":false}""",
            sent[3].third,
        )
        server.reportActivity(ActivityReport("t1", "20261222", "UN", "CL", handedOff = true), "inst")
        assertEquals(
            Triple("PUT", "https://alerts.test/v1/installations/inst/activities", """{"tripId":"t1","serviceDate":"20261222","originId":"UN","destinationId":"CL","handedOff":true}"""),
            sent[4],
        )

        reply = HttpReply(200, """{"rules":[{"id":"r1","state":"reviewNeeded","noMatchingTrainOn":"20261223","extra":1}]}""")
        assertEquals(listOf(AlertRuleStatus("r1", AlertRuleStatus.State.REVIEW_NEEDED, "20261223")), server.rules("inst"))
        reply = HttpReply(404, "")
        assertFailsWith<AlertServerException.UnknownInstallation> { server.save(rule, "inst") }
        reply = HttpReply(500, "")
        assertFailsWith<AlertServerException.Status> { server.delete("r1", "inst") }
    }

    @Test
    fun storedRulesComeBackWithTheirStates() {
        val rule = AlertRule.of("r1", AlertRule.Kind.THIS_TRIP, trip(tuesday), route, paused = true)
        val text = HttpAlertServer.encodeStored(listOf(StoredRule(rule, AlertRuleState.ON)))
        assertEquals(listOf(StoredRule(rule, AlertRuleState.ON)), HttpAlertServer.decodeStored(text))
        assertEquals(emptyList(), HttpAlertServer.decodeStored("not json"))
        assertEquals(listOf("a", "b"), HttpAlertServer.decodeIds(HttpAlertServer.encodeIds(listOf("a", "b"))))
    }
}
