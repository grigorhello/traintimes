package ca.traintimes.app.wrongtrain

import android.content.SharedPreferences
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.NoHaptics
import ca.traintimes.app.design.play
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.onboard.DemoRide
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RideEndReason
import ca.traintimes.shared.onboard.RideEngine
import ca.traintimes.shared.onboard.RideEvent
import ca.traintimes.shared.onboard.RidePhase
import ca.traintimes.shared.onboard.WrongTrainAnswer
import ca.traintimes.shared.onboard.WrongTrainRouteRequest
import ca.traintimes.shared.onboard.WrongTrainShown
import ca.traintimes.shared.onboard.WrongTrainSource
import ca.traintimes.shared.onboard.WrongTrainSurface
import ca.traintimes.shared.onboard.WrongTrainWarning
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The warning on the ride's card (D164 (k), TT-317): [ca.traintimes.app.ride.RideNotifications] takes the card over with
 * "Wrong train?", its line, the "Check" chip and its two answers as actions. A fake in tests.
 */
interface WrongTrainShowing {
    /**
     * Puts [warning] on [ride]'s card ([body] its line), alerting when [alerts]; null gives the card back to the ride. False
     * when no card of that ride shows (no ride, or notifications off).
     */
    fun showWrong(ride: Ride, warning: WrongTrainWarning?, body: String, alerts: Boolean): Boolean
}

/** The warning's notification when no ride card can carry it, with the same two answers as actions. A fake in tests. */
interface WrongTrainNotifying {
    fun post(warning: WrongTrainWarning, body: String)

    fun remove()
}

/** What the check calls on the warning's presenter ([WrongTrain]); a recording fake in tests. */
interface WrongTrainRaising {
    val warning: WrongTrainWarning?

    /** Raises [warning] on an engine at [now] running [rate] times as fast as the real clock; null when nothing was raised. */
    fun raise(warning: WrongTrainWarning, now: Instant, rate: Double = 1.0): Job?

    fun withdraw()
}

/**
 * Today's trains the rider answered "I’m fine" for, and those whose check closed today (`wrong_train_checked` goes once a
 * train and day), as service date and trip id, under the iPhone's keys; earlier days are dropped. No place, no X. Null
 * preferences keep them in memory (tests).
 */
class WrongTrainStore(private val preferences: SharedPreferences?) {
    private val memory = mutableMapOf<String, Set<String>>()

    fun isFine(ride: Ride): Boolean = entry(ride) in read(FINE)

    fun storeFine(ride: Ride) {
        write(FINE, read(FINE).filter { day(it) >= ride.serviceDate }.toSet() + entry(ride))
    }

    /** Records that [ride]'s check closed today; true the first time. */
    fun firstCheck(ride: Ride): Boolean {
        val kept = read(CHECKED).filter { day(it) >= ride.serviceDate }.toSet()
        if (entry(ride) in kept) return false
        write(CHECKED, kept + entry(ride))
        return true
    }

    fun wasChecked(ride: Ride): Boolean = entry(ride) in read(CHECKED)

    private fun read(key: String): Set<String> =
        preferences?.getString(key, null)?.split(',')?.filter { it.isNotEmpty() }?.toSet() ?: memory[key].orEmpty()

    private fun write(key: String, entries: Set<String>) {
        if (preferences == null) memory[key] = entries else preferences.edit().putString(key, entries.sorted().joinToString(",")).apply()
    }

    private fun entry(ride: Ride) = "${ride.serviceDate}/${ride.tripId}"

    private fun day(entry: String): Int = entry.substringBefore('/').toIntOrNull() ?: 0

    companion object {
        const val FINE = "wrongTrain.fine"
        const val CHECKED = "wrongTrain.checked"
    }
}

/**
 * The wrong train warning's presenter (the iPhone's `WrongTrain`, TT-250, D127; TT-317 on Android): one per app, and the one
 * thing the check calls ([raise], [withdraw]). It decides how the warning reaches the rider (the app on screen: Alarm once
 * and the card changed silently; off screen with the ride's card: five alerting card updates [gapMs] apart; no card: the
 * notification with its two answers), keeps it until an answer, its expiry or the end of its ride, and reports each to
 * analytics. A warning lives in memory only.
 */
class WrongTrain(
    private val card: WrongTrainShowing?,
    private val notifier: WrongTrainNotifying?,
    private val store: WrongTrainStore,
    private val clock: AppClock,
    private val scope: CoroutineScope,
    /** The app is on screen (D154). */
    private val isActive: () -> Boolean = { Analytics.isOnScreen },
    private val gapMs: Long = DEFAULT_GAP_MS,
    private val formatter: () -> TimeFormatter = { TimeFormatter(TimeFormat.TWELVE_HOUR) },
) : WrongTrainRaising {
    /** The feels; the activity sets Android's. */
    var haptics: HapticPlaying = NoHaptics

    /** Ends T's ride for "Trains from …" and the expiry (`OnBoard.endWrongTrain`); unset, the app's engine ends it. */
    var endRide: ((Ride) -> Boolean)? = null

    /** Declines T for today after an answer or the expiry of a warning with no ride; a withdrawal does not. */
    var decline: ((Ride) -> Unit)? = null

    /** Told each warning as it is raised: the rating prompt holds back for the day (D153). */
    var warned: ((WrongTrainWarning) -> Unit)? = null

    /** A warning with no ride: its departure card goes and the server hears the hand-off, so no "On board?" follows. */
    var handOff: ((Ride) -> Unit)? = null

    private val _warning = MutableStateFlow<WrongTrainWarning?>(null)

    /** What every screen reads. */
    val warnings: StateFlow<WrongTrainWarning?> = _warning.asStateFlow()
    override val warning: WrongTrainWarning? get() = _warning.value

    private val _routeRequest = MutableStateFlow<WrongTrainRouteRequest?>(null)

    /** "Trains from …" was tapped: the activity shows the route, then calls [routeHandled]. */
    val routeRequest: StateFlow<WrongTrainRouteRequest?> = _routeRequest.asStateFlow()

    private var appEngine: RideEngine? = null
    private var appFollowing: Job? = null
    private var demoFollowing: Job? = null

    /** Each warning's number, so a late beat or expiry of an earlier one does nothing. */
    private var generation = 0
    private var raisedAt: Instant? = null
    private var presenting: Job? = null
    private var expiry: Job? = null

    /** The demo's "I’m fine", for its ride only: every demo ride of a day is the same [Ride], so it is never stored. */
    private var demoFine = false
    private var requests = 0L

    // Raising

    /**
     * Raises [warning]; [now] is the raising engine's time, [rate] its ride seconds per real second (the demo's 6). Nothing if
     * one already shows or the rider said "I’m fine" about that train today. Returns the job that shows it.
     */
    override fun raise(warning: WrongTrainWarning, now: Instant, rate: Double): Job? {
        if (this.warning != null || isFine(warning)) return null
        generation += 1
        val id = generation
        _warning.value = warning
        raisedAt = clock.now()
        warned?.invoke(warning)
        if (warning.source == WrongTrainSource.ALERT && !warning.isDemo) handOff?.invoke(warning.ride)
        val waitMs = (maxOf(0.0, warning.expires.secondsSince(now)) / maxOf(rate, 0.001) * 1000).toLong()
        expiry = scope.launch {
            delay(waitMs)
            expire(id)
        }
        val job = scope.launch { present(warning, id) }
        presenting = job
        return job
    }

    /** Takes the warning away silently; the ride carries on. */
    override fun withdraw() {
        if (warning == null) return
        finish(WrongTrainAnswer.WITHDRAWN)
    }

    // Answers

    /** "I’m fine" in the app: the warning goes, the card is the ride's own again and the train is not warned about today. */
    fun fine(surface: WrongTrainSurface) {
        val warning = warning ?: return
        rememberFine(warning.ride, warning.isDemo)
        finish(WrongTrainAnswer.FINE, surface)
    }

    /** "I’m fine" from the card's or the notification's action, by the train's ids, the warning held or not. */
    fun fine(ride: Ride, surface: WrongTrainSurface) {
        if (warning?.ride == ride) return fine(surface)
        val isDemo = ride.tripId == DemoRide.TRIP_ID
        rememberFine(ride, isDemo)
        // No ride for that train: the warning came with no ride.
        if (!isDemo && appEngine?.rideOrSaved != ride) decline?.invoke(ride)
        notifier?.remove()
        Analytics.track(AnalyticsEvent.wrongTrainAnswered(WrongTrainAnswer.FINE, surface, 0, isDemo))
    }

    /** "Trains from …": the ride ends (`wrong_train`), the warning goes, and Schedule turns to the way back. */
    fun trains(surface: WrongTrainSurface) {
        val warning = warning ?: return
        finish(WrongTrainAnswer.TRAINS, surface)
        end(warning.ride)
        _routeRequest.value = WrongTrainRouteRequest(warning.nextStopId, warning.ride.destinationId, warning.originId, ++requests)
    }

    /** "Trains from …" from an action by the train's ids: with no warning held the app's ride on that train ends. */
    fun trains(ride: Ride, nextStopId: String, originId: String, surface: WrongTrainSurface) {
        if (warning?.ride == ride) return trains(surface)
        val isDemo = ride.tripId == DemoRide.TRIP_ID
        val engine = appEngine
        if (!isDemo && engine != null && engine.rideOrSaved == ride) engine.end(RideEndReason.WRONG_TRAIN)
        notifier?.remove()
        Analytics.track(AnalyticsEvent.wrongTrainAnswered(WrongTrainAnswer.TRAINS, surface, 0, isDemo))
        _routeRequest.value = WrongTrainRouteRequest(nextStopId, ride.destinationId, originId, ++requests)
    }

    /** End ride (or Done) while the warning shows, before the engine ends. */
    fun endedByRider(ride: Ride?) {
        val warning = warning ?: return
        if (ride == null || warning.ride != ride) return
        finish(WrongTrainAnswer.END_RIDE)
    }

    /** The activity showed the route. */
    fun routeHandled(request: WrongTrainRouteRequest) {
        if (_routeRequest.value == request) _routeRequest.value = null
    }

    // Following rides

    /** The app's engine, from launch: its ride ending (arrived, cancelled, left the line) takes its warning away. */
    fun follow(engine: RideEngine) {
        appEngine = engine
        appFollowing?.cancel()
        appFollowing = following(engine, isDemo = false)
    }

    /** A demo ride started: its "I’m fine" is forgotten, so this ride warns again, and its ending takes its warning away. */
    fun followDemo(engine: RideEngine) {
        demoFine = false
        demoFollowing?.cancel()
        demoFollowing = following(engine, isDemo = true)
    }

    /** The demo stopped: a demo warning goes. */
    fun demoEnded() {
        demoFollowing?.cancel()
        demoFollowing = null
        if (warning?.isDemo == true) finish(WrongTrainAnswer.WITHDRAWN)
    }

    private fun following(engine: RideEngine, isDemo: Boolean): Job = scope.launch {
        engine.events.collect { event ->
            if (event != RideEvent.Phase(RidePhase.ENDED)) return@collect
            val warning = warning ?: return@collect
            if (warning.isDemo != isDemo) return@collect
            val ride = engine.ride
            if (!isDemo && ride != null && ride != warning.ride) return@collect
            finish(WrongTrainAnswer.WITHDRAWN)
        }
    }

    // Showing

    private suspend fun present(warning: WrongTrainWarning, id: Int) {
        if (!isCurrent(id)) return
        val formatter = formatter()
        val body = warning.notificationBody(formatter)
        if (isActive()) {
            // On screen: the app shows the warning, Alarm plays once, the card changes with no alert.
            haptics.play(HapticMoment.WRONG_TRAIN)
            Analytics.track(AnalyticsEvent.wrongTrainWarned(warning, WrongTrainShown.APP))
            card?.showWrong(warning.ride, warning, body, alerts = false)
            return
        }
        val shows = card?.showWrong(warning.ride, warning, body, alerts = true) ?: false
        if (shows) {
            Analytics.track(AnalyticsEvent.wrongTrainWarned(warning, WrongTrainShown.CARD))
            for (beat in 2..BUZZES) {
                delay(gapMs)
                if (!isCurrent(id)) break
                card.showWrong(warning.ride, warning, body, alerts = true)
            }
        } else {
            Analytics.track(AnalyticsEvent.wrongTrainWarned(warning, WrongTrainShown.NOTIFICATION))
            notifier?.post(warning, body)
        }
    }

    private fun isCurrent(id: Int): Boolean = generation == id && warning != null

    // Ending

    private fun expire(id: Int) {
        if (!isCurrent(id)) return
        val warning = warning ?: return
        finish(WrongTrainAnswer.EXPIRED)
        end(warning.ride)
    }

    /** The warning goes: the beats still to come stop, the card is the ride's own again, the notification goes, counted once. */
    private fun finish(answer: WrongTrainAnswer, surface: WrongTrainSurface? = null) {
        val warning = warning ?: return
        _warning.value = null
        generation += 1
        presenting?.cancel()
        presenting = null
        expiry?.cancel()
        expiry = null
        val seconds = raisedAt?.let { maxOf(0, clock.now().secondsSince(it).toInt()) } ?: 0
        raisedAt = null
        card?.showWrong(warning.ride, null, "", alerts = false)
        notifier?.remove()
        // A warning with no ride: an answer or its expiry declines T for today.
        if (warning.source == WrongTrainSource.ALERT && !warning.isDemo &&
            (answer == WrongTrainAnswer.FINE || answer == WrongTrainAnswer.EXPIRED || answer == WrongTrainAnswer.TRAINS)
        ) {
            decline?.invoke(warning.ride)
        }
        Analytics.track(AnalyticsEvent.wrongTrainAnswered(answer, surface, seconds, warning.isDemo))
    }

    private fun end(ride: Ride) {
        if (endRide?.invoke(ride) == true) return
        val engine = appEngine ?: return
        if (ride.tripId == DemoRide.TRIP_ID || engine.ride != ride) return
        engine.end(RideEndReason.WRONG_TRAIN)
    }

    private fun isFine(warning: WrongTrainWarning): Boolean = if (warning.isDemo) demoFine else store.isFine(warning.ride)

    private fun rememberFine(ride: Ride, isDemo: Boolean) {
        if (isDemo) demoFine = true else store.storeFine(ride)
    }

    companion object {
        /** The card's alerts while the app is off screen, 1.5 s apart (D127). */
        const val BUZZES = 5
        const val DEFAULT_GAP_MS = 1_500L
    }
}
