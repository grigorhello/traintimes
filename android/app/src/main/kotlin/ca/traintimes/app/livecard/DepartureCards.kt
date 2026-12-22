package ca.traintimes.app.livecard

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.shared.alerts.ActivityReport
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.livecard.CardKey
import ca.traintimes.shared.livecard.CardPush
import ca.traintimes.shared.livecard.CardState
import ca.traintimes.shared.livecard.CardWords
import ca.traintimes.shared.livecard.DepartureCardContent
import ca.traintimes.shared.livecard.LiveDeparture
import ca.traintimes.shared.livecard.ShownCard
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.onboard.Ride
import kotlin.math.roundToLong
import kotlin.time.Instant

/** Settings' Lock Screen card switch (D136): the departure card itself in the app, a fake in tests. */
interface LockCardSwitch {
    val isOff: Boolean

    fun setOff(off: Boolean)
}

/** Where the card is drawn: Android's notifications (`LiveCardNotifications`), a fake in tests. */
interface CardSurface {
    /** Notifications may show and the Live card channel is not switched off. */
    val canShow: Boolean

    /**
     * Posts or updates the card. [alerts] buzzes this post (the question); otherwise only a card's first post makes a
     * sound, as the iPhone's start does. [staleAt] takes it away by itself.
     */
    fun show(key: CardKey, content: DepartureCardContent, leavesAt: Instant?, staleAt: Instant?, alerts: Boolean)

    fun cancel(key: CardKey)

    /** Time to board (TT-247, D124): the heads-up the server's alerting update names. */
    fun boardNow(key: CardKey, title: String)

    fun cancelBoard(key: CardKey)
}

/**
 * The departure card on Android (TT-310, D172; the iPhone's `RideLiveActivity` before departure, D74, D110, D118, D136):
 * an Android 16 Live Update for an alerted train from 30 min before it leaves to its question, "On board?" with Yes and
 * No. The alert server drives it with `type: card` FCM messages ([receive]); while the app is open Schedule's trains
 * drive it too ([follow]), silently. It stays only while a switched-on alert stands behind its train ([alertsChanged]),
 * stays away once swiped or answered ([swiped], [answered]), and Settings' Lock Screen card off stops it ([setOff]).
 * One per app (`TrainTimesApplication`); FCM's service calls it on its own thread, so every entry is synchronized.
 */
class DepartureCards(
    private val store: LiveCardStore,
    private val surface: CardSurface,
    private val words: CardWords,
    /** A switched-on alert in My trains covers the card's train (`AlertRule.covers`). */
    private val covers: (CardKey) -> Boolean,
    /** Sends a report to the alert server (`AlertRules.report`); failures are let go. */
    private val report: (ActivityReport) -> Unit,
    private val clock: () -> Instant,
) : LockCardSwitch {
    override val isOff: Boolean get() = store.isOff

    /** No on "On board?" declines its train today (TT-316): the automatic ride arms nothing for it. Set by the app. */
    var declined: (TripKey) -> Unit = {}

    /** The server's start, update or end (`TrainTimesMessagingService`). */
    @Synchronized
    fun receive(push: CardPush) {
        val key = push.key
        if (push.event == CardPush.Event.END) return forget(key)
        if (store.isOff || store.isClosed(key) || !surface.canShow || !covers(key)) return
        val now = clock()
        val staleAt = push.staleAt
        if (staleAt != null && staleAt <= now) return forget(key)
        val sentAt = push.sentAt ?: now
        val shown = store.shown
        if ((shown[key.id]?.sentAt ?: Long.MIN_VALUE) > sentAt.seconds) return
        surface.show(key, DepartureCardContent.of(push.state, words), push.state.leavesAt, staleAt, alerts = push.alertTitle != null && push.state.isAsking)
        if (push.boardsNow) push.alertTitle?.let { surface.boardNow(key, it) }
        if (push.state.isAsking) surface.cancelBoard(key)
        store.shown = shown + (key.id to ShownCard(sentAt.seconds, staleAt?.seconds))
    }

    /**
     * Schedule's trains while the app is open (the iPhone's `DepartureActivitySource`): the alerted train in its window on
     * Today's route gets the card, posted silently, and every card past its stale time goes. [now] is Schedule's clock.
     */
    @Synchronized
    fun follow(route: Route?, departures: List<Departure>, isAlerted: (Departure) -> Boolean, now: Instant, formatter: TimeFormatter) {
        sweep(now)
        if (route == null || store.isOff || !surface.canShow) return
        val live = LiveDeparture.earliest(departures, now, isAlerted) ?: return
        val key = CardKey.of(live.key, route.from.id, route.to.id)
        if (store.isClosed(key) || !covers(key)) return
        val state = live.cardState(route.from.name, now, formatter)
        val shown = store.shown
        if ((shown[key.id]?.sentAt ?: Long.MIN_VALUE) > now.seconds) return
        val content = DepartureCardContent.of(state, words)
        if (lastLocal[key.id] == content && key.id in shown) return
        surface.show(key, content, state.leavesAt, live.endsAt, alerts = false)
        if (state.isAsking) surface.cancelBoard(key)
        lastLocal[key.id] = content
        store.shown = shown + (key.id to ShownCard(now.seconds, live.endsAt.seconds))
    }

    /** My trains changed (TT-240, D118): a card no switched-on alert covers goes at once, and the server hears it. */
    @Synchronized
    fun alertsChanged() {
        for (id in store.shown.keys) {
            val key = CardKey.parse(id) ?: continue
            if (key.isDemo || covers(key)) continue
            forget(key)
            report(ActivityReport(key.tripId, key.serviceDate, key.originId, key.destinationId, removed = true))
        }
    }

    /** The rider swiped the card away (its delete intent): it stays away for that train (D164 (j)). */
    @Synchronized
    fun swiped(id: String) {
        val key = CardKey.parse(id) ?: return
        val shown = store.shown[id]
        forget(key)
        // Android also sends the delete intent when the card times out at its stale time: nothing to close then.
        if (shown == null || key.isDemo || (shown.staleAt ?: Long.MAX_VALUE) <= clock().seconds) return
        store.close(key, ServiceDay.containing(clock()))
        report(ActivityReport(key.tripId, key.serviceDate, key.originId, key.destinationId, removed = true))
    }

    /**
     * Yes or No on "On board?" (TT-231, D110): the card goes, the train's card stays away that day, the server sends
     * nothing more (`handedOff`), and `departure_question_answered` counts the answer once. Returns the train for Yes to
     * open; null for a second tap or a card that is not a train.
     */
    @Synchronized
    fun answered(id: String, yes: Boolean): CardKey? {
        val key = CardKey.parse(id) ?: return null
        forget(key)
        if (key.isDemo) return key
        if (store.isClosed(key)) return null
        store.close(key, ServiceDay.containing(clock()))
        report(ActivityReport(key.tripId, key.serviceDate, key.originId, key.destinationId, handedOff = true))
        Analytics.track(AnalyticsEvent.departureQuestionAnswered(yes, surface = "card"))
        if (!yes) key.tripKey?.let(declined)
        return key
    }

    /** The train's card is on the phone: the automatic ride's hold goes at once (TT-316, D177). */
    @Synchronized
    fun isShowing(ride: Ride): Boolean = CardKey.of(ride.tripKey, ride.originId, ride.destinationId).id in store.shown

    /**
     * A ride started by itself on the card's train (TT-316, D177): Android's card never becomes the ride, so it goes and
     * stays away that day; the watch tells the server (`handedOff`).
     */
    @Synchronized
    fun rideStarted(ride: Ride) {
        val key = CardKey.of(ride.tripKey, ride.originId, ride.destinationId)
        forget(key)
        store.close(key, ServiceDay.containing(clock()))
    }

    /**
     * A wrong train warning about the card's train with no ride (TT-317, D178): Android's card does not carry the warning,
     * so it goes and stays away that day, and the server hears the hand-off, so no "On board?" follows.
     */
    @Synchronized
    fun wrongTrainWarned(ride: Ride) {
        val key = CardKey.of(ride.tripKey, ride.originId, ride.destinationId)
        rideStarted(ride)
        report(ActivityReport(key.tripId, key.serviceDate, key.originId, key.destinationId, handedOff = true))
    }

    /** Settings' Lock Screen card (D136): off takes every card away at once and starts none; the server hears it. */
    @Synchronized
    override fun setOff(off: Boolean) {
        store.isOff = off
        if (off) for (id in store.shown.keys) CardKey.parse(id)?.let(::forget)
    }

    /** Settings › Testing's demo: posts [state] as the demo card, outside every rule. */
    @Synchronized
    fun showDemo(state: CardState, staleAt: Instant) {
        surface.show(DEMO, DepartureCardContent.of(state, words), state.leavesAt, staleAt, alerts = state.isAsking)
        store.shown = store.shown + (DEMO.id to ShownCard(clock().seconds, staleAt.seconds))
    }

    private val lastLocal = mutableMapOf<String, DepartureCardContent>()

    private fun sweep(now: Instant) {
        for ((id, card) in store.shown) {
            val staleAt = card.staleAt ?: continue
            if (staleAt <= now.seconds) CardKey.parse(id)?.let(::forget)
        }
    }

    private fun forget(key: CardKey) {
        surface.cancel(key)
        surface.cancelBoard(key)
        lastLocal.remove(key.id)
        val shown = store.shown
        if (key.id in shown) store.shown = shown - key.id
    }

    companion object {
        /** The demo card's key (Settings › Testing): never reported, counted or closed. */
        val DEMO = CardKey("demo", "demo", "UN", "CL")
    }
}

private val CardKey.isDemo: Boolean get() = serviceDate == DepartureCards.DEMO.serviceDate

private val Instant.seconds: Long get() = (toEpochMilliseconds() / 1000.0).roundToLong()

