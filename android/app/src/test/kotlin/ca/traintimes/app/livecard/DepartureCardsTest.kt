package ca.traintimes.app.livecard

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.support.AlertFixtures
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.RecordingAnalytics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.shared.alerts.ActivityReport
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.livecard.CardKey
import ca.traintimes.shared.livecard.CardPush
import ca.traintimes.shared.livecard.CardState
import ca.traintimes.shared.livecard.CardWords
import ca.traintimes.shared.livecard.DepartureCardContent
import ca.traintimes.shared.livecard.covers
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.TrainStatus
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The card as Android draws it, with what it shows and what it cancels. */
class FakeCardSurface : CardSurface {
    data class Post(val key: CardKey, val content: DepartureCardContent, val staleAt: Instant?, val alerts: Boolean)

    override var canShow = true
    val posts = mutableListOf<Post>()
    val showing = mutableMapOf<String, DepartureCardContent>()
    val boards = mutableMapOf<String, String>()

    override fun show(key: CardKey, content: DepartureCardContent, leavesAt: Instant?, staleAt: Instant?, alerts: Boolean) {
        posts += Post(key, content, staleAt, alerts)
        showing[key.id] = content
    }

    override fun cancel(key: CardKey) {
        showing.remove(key.id)
    }

    override fun boardNow(key: CardKey, title: String) {
        boards[key.id] = title
    }

    override fun cancelBoard(key: CardKey) {
        boards.remove(key.id)
    }
}

/**
 * The departure card on Android (TT-310, D172; the iPhone's `DepartureActivityTests` and `DepartureQuestionTests`): the
 * server's pushes, Schedule's trains while the app is open, the card ending with its alert, a swipe, Yes and No, and
 * Settings' Lock Screen card off. Oakville to Union on the canvas's day, the 7:32 alerted.
 */
class DepartureCardsTest {
    private val clock = ScheduleFixtures.clock(7, 21)
    private val preferences = MemoryPreferences()
    private val store = LiveCardStore(preferences)
    private val surface = FakeCardSurface()
    private val reports = mutableListOf<ActivityReport>()
    private val formatter = TimeFormatter(TimeFormat.TWELVE_HOUR)
    private val route = ScheduleFixtures.route
    private val trip = AlertFixtures.trip("0732")
    private var rules = listOf(AlertRule.of("a1", AlertRule.Kind.THIS_TRIP, trip, route))
    private lateinit var analytics: RecordingAnalytics

    private val cards = DepartureCards(store, surface, CardWords.ENGLISH, { key -> rules.any { it.covers(key) } }, { reports += it }, { clock.now })
    private val key = CardKey.of(trip.key, route.from.id, route.to.id)

    @Before
    fun setUp() {
        analytics = RecordingAnalytics.install()
    }

    @After
    fun tearDown() = Analytics.reset()

    private fun departure(delay: Int = 0) = Departure(
        trip = trip,
        status = if (delay >= 3) TrainStatus.Delayed(delay, clock.now) else TrainStatus.OnTime,
        expectedDeparture = trip.scheduledDeparture + delay.minutes,
        expectedArrival = trip.scheduledArrival + delay.minutes,
    )

    private fun follow(delay: Int = 0) = cards.follow(route, listOf(departure(delay)), { rules.any { rule -> !rule.paused && rule.trip == it.trip.key } }, clock.now, formatter)

    private fun push(state: CardState, event: String = "update", seconds: Long = clock.now.epochSeconds, title: String? = null) = CardPush.of(
        buildMap {
            put("type", "card")
            put("event", event)
            put("tripId", key.tripId)
            put("serviceDate", key.serviceDate)
            put("originId", key.originId)
            put("destinationId", key.destinationId)
            put("state", state.encode())
            put("timestamp", seconds.toString())
            put("staleDate", (seconds + 1800).toString())
            title?.let { put("title", it) }
        },
    )!!

    private val counting = CardState(CardState.COUNTING_DOWN, "7:32 AM from Oakville", "Oakville", minutes = "11 min", platformNumber = "2")
    private val asking = CardState(CardState.DEPARTED, "7:32 AM departed", asks = true)

    @Test
    fun theAppShowsTheAlertedTrainFrom30MinutesBeforeSilently() {
        clock.now = ScheduleFixtures.at(6, 59)
        follow()
        assertTrue(surface.posts.isEmpty())
        clock.now = ScheduleFixtures.at(7, 21)
        follow(delay = 3)
        val post = surface.posts.single()
        assertEquals("14 min · Platform 2", post.content.title)
        assertEquals("7:35 AM from Oakville · 3 min late", post.content.text)
        assertEquals("14min", post.content.chip)
        assertFalse(post.alerts)
        // The same words again post nothing.
        follow(delay = 3)
        assertEquals(1, surface.posts.size)
        // No alert, no card.
        rules = emptyList()
        follow()
        assertEquals(1, surface.posts.size)
    }

    @Test
    fun theServersPushesShowAndBuzzOnlyForTheQuestion() {
        cards.receive(push(counting))
        assertEquals("11 min · Platform 2", surface.showing[key.id]?.title)
        assertFalse(surface.posts.last().alerts)
        // Time to board: its own heads-up; the card updates silently.
        cards.receive(push(counting.copy(phase = CardState.BOARDING, minutes = "5 min"), title = "Time to board the 7:32 AM train"))
        assertEquals("Time to board the 7:32 AM train", surface.boards[key.id])
        assertFalse(surface.posts.last().alerts)
        // An older push than the card shows is dropped.
        cards.receive(push(counting, seconds = clock.now.epochSeconds - 60))
        assertEquals("Boarding · Platform 2", surface.showing[key.id]?.title)
        // The question buzzes the card and takes time to board away.
        cards.receive(push(asking, seconds = clock.now.epochSeconds + 60, title = "On the 7:32 AM train?"))
        assertEquals("On board?", surface.showing[key.id]?.title)
        assertTrue(surface.posts.last().alerts)
        assertNull(surface.boards[key.id])
        // The end takes it away.
        cards.receive(push(asking, event = "end", seconds = clock.now.epochSeconds + 120))
        assertTrue(surface.showing.isEmpty())
        assertTrue(store.shown.isEmpty())
    }

    @Test
    fun noCardWithoutItsAlertOrWithNotificationsOff() {
        rules = listOf(AlertRule.of("a1", AlertRule.Kind.THIS_TRIP, trip, route, paused = true))
        cards.receive(push(counting))
        assertTrue(surface.posts.isEmpty())
        rules = listOf(AlertRule.of("a1", AlertRule.Kind.THIS_TRIP, trip, route))
        surface.canShow = false
        cards.receive(push(counting))
        assertTrue(surface.posts.isEmpty())
    }

    @Test
    fun theCardEndsWithItsAlertAndTheServerHearsIt() {
        cards.receive(push(counting))
        cards.alertsChanged()
        assertEquals(1, surface.showing.size)
        rules = emptyList()
        cards.alertsChanged()
        assertTrue(surface.showing.isEmpty())
        assertEquals(listOf(ActivityReport(key.tripId, key.serviceDate, "OA", "UN", removed = true)), reports)
    }

    @Test
    fun aSwipedCardStaysAwayForThatTrain() {
        cards.receive(push(counting))
        cards.swiped(key.id)
        assertTrue(surface.showing.isEmpty())
        assertEquals(listOf(ActivityReport(key.tripId, key.serviceDate, "OA", "UN", removed = true)), reports)
        cards.receive(push(counting, seconds = clock.now.epochSeconds + 60))
        follow()
        assertTrue(surface.showing.isEmpty())
        // A second delete intent, or one at the card's stale time, reports nothing.
        reports.clear()
        cards.swiped(key.id)
        assertTrue(reports.isEmpty())
    }

    @Test
    fun noEndsTheCardDeclinesTheTrainAndCountsOnce() {
        cards.receive(push(asking))
        assertEquals(key, cards.answered(key.id, yes = false))
        assertTrue(surface.showing.isEmpty())
        assertEquals(listOf(ActivityReport(key.tripId, key.serviceDate, "OA", "UN", handedOff = true)), reports)
        // A second tap counts nothing; the question never comes back that day.
        assertNull(cards.answered(key.id, yes = false))
        cards.receive(push(asking, seconds = clock.now.epochSeconds + 60, title = "On the 7:32 AM train?"))
        assertTrue(surface.showing.isEmpty())
        val answers = analytics.events.filter { it.name == "departure_question_answered" }
        assertEquals(listOf(mapOf("answer" to "no", "surface" to "card")), answers.map { it.properties })
    }

    @Test
    fun yesHandsTheTrainBackToOpen() {
        cards.receive(push(asking))
        assertEquals(key, cards.answered(key.id, yes = true))
        assertEquals("yes", analytics.events.single().properties["answer"])
        assertEquals(1, reports.size)
    }

    @Test
    fun lockScreenCardOffTakesEveryCardAwayAndStartsNone() {
        cards.receive(push(counting))
        cards.setOff(true)
        assertTrue(cards.isOff)
        assertTrue(surface.showing.isEmpty())
        cards.receive(push(counting, seconds = clock.now.epochSeconds + 60))
        follow()
        assertTrue(surface.showing.isEmpty())
        cards.setOff(false)
        follow()
        assertEquals(1, surface.showing.size)
        assertTrue(preferences.getBoolean(LiveCardStore.OFF_KEY, true).not())
    }

    @Test
    fun aCardPastItsStaleTimeGoes() {
        clock.now = ScheduleFixtures.at(7, 31)
        follow()
        assertEquals(1, surface.showing.size)
        // 10 min after it left, the window ends.
        clock.now = ScheduleFixtures.at(7, 43)
        follow()
        assertTrue(surface.showing.isEmpty())
    }

    @Test
    fun theDemoCardPlaysItsFourMomentsAndCountsNothing() {
        for (state in DemoCard.states) cards.showDemo(state, clock.now + 10.minutes)
        assertEquals(
            listOf("12 min · Platform –", "11 min · Platform 7", "Boarding · Platform 7", "On board?"),
            surface.posts.map { it.content.title },
        )
        assertEquals(listOf(false, false, false, true), surface.posts.map { it.alerts })
        assertEquals(DepartureCards.DEMO, cards.answered(DepartureCards.DEMO.id, yes = false))
        assertTrue(surface.showing.isEmpty())
        assertTrue(reports.isEmpty())
        assertTrue(analytics.events.isEmpty())
    }
}
