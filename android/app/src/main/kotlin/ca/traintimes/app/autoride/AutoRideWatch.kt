package ca.traintimes.app.autoride

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.wrongtrain.WrongTrainCheck
import ca.traintimes.app.wrongtrain.WrongTrainChecking
import ca.traintimes.shared.alerts.ActivityReport
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.AutoRidePending
import ca.traintimes.shared.onboard.AutoRideRule
import ca.traintimes.shared.onboard.AutoRideWatched
import ca.traintimes.shared.onboard.LocationFix
import ca.traintimes.shared.onboard.LocationProviding
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RideEngine
import ca.traintimes.shared.onboard.RideEvent
import ca.traintimes.shared.onboard.RidePhase
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.onboard.RideStartSource
import ca.traintimes.shared.onboard.RivalTrainsProviding
import ca.traintimes.shared.realtime.TrainPosition
import ca.traintimes.shared.realtime.TrainPositionProviding
import ca.traintimes.shared.rules.BoardingRule
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.resolve
import ca.traintimes.shared.schedule.ScheduleRepository
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the watch reads about its train every look: the train as Schedule would resolve it, for L and whether it left. */
fun interface AutoRideDepartureReading {
    /** [trip] resolved with the live status of [ride]'s route at [now]; null when no fresh live status can be read. */
    suspend fun departure(trip: Trip, ride: Ride, now: Instant): Departure?
}

/**
 * The app's: GO's live status for the ride's own route, from the feed before Settings › Testing (`ScheduleDependencies.feed`),
 * so Demo trains, Live data and Mock time never reach it. Only fresh live status says L and whether the train left: an
 * offline or stale read resolves to the timetable, which would put a late train's L back. The watch keeps its last L.
 */
class ScheduleDepartureReading(private val repository: ScheduleRepository) : AutoRideDepartureReading {
    override suspend fun departure(trip: Trip, ride: Ride, now: Instant): Departure? {
        val route = Route(Station(ride.originId, ""), Station(ride.destinationId, ""), null)
        val live = try {
            repository.liveStatus(route, trip.key.serviceDay)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        val freshness = Freshness.of(live, now)
        if (!freshness.isLive) return null
        return Departure.resolve(listOf(trip), live, freshness, isToday = true).firstOrNull()
    }
}

/** Where the watch tells the alert server to hold the question's buzz, and the departure card on the phone. */
interface AutoRideHolding {
    /** The train's departure card is on the phone: the hold goes at once. */
    fun hasCard(ride: Ride): Boolean

    /** True once the server has the report. */
    suspend fun reportHold(report: ActivityReport): Boolean
}

/**
 * Rides start by themselves (the iPhone's `AutoRideWatch`, TT-242, TT-243, D120; TT-316 on Android, D177): for an alerted
 * train, from an app open in the 30 min before it leaves (or, with the app closed, a wake near its station or its card's
 * arrival, [AutoRideWake], TT-318) until it decides, the watch reads the phone's location and GO's
 * train positions, asks the alert server to hold the question's buzz, and starts the ride by itself when [AutoRideRule]
 * finds the phone left the station with the train. It never asks for anything, keeps no place and no fix on device, and
 * watches one train at a time. One per app (`TrainTimesApplication`); the Testing demo has its own, owned by `OnBoard`.
 * Ride starts by itself turned off ([AutoRideStore.isOff]) arms nothing and stops a watch. Everything runs on [scope]'s
 * thread, the main one in the app.
 */
class AutoRideWatch(
    /** The app's engine: plans, the start and whether a ride runs. Null for the demo, which starts through `OnBoard`. */
    private val ride: RideEngine?,
    private val location: LocationProviding,
    private val departures: AutoRideDepartureReading,
    private val positions: TrainPositionProviding,
    private val rivals: RivalTrainsProviding = RivalTrainsProviding { _, _ -> emptyList() },
    private val holding: AutoRideHolding? = null,
    private val clock: AppClock,
    private val store: AutoRideStore,
    private val scope: CoroutineScope,
    private val isDemo: Boolean = false,
    /** Null runs no loop: tests call [look] and [retryPending]. */
    private val lookIntervalMs: Long? = LOOK_INTERVAL_MS,
    /** The start: the demo's hand-off; null starts on the app's engine. */
    private val startRide: (suspend (Ride) -> Boolean)? = null,
    /** After a start on the app's engine, before [started] says so: `OnBoard` follows it. */
    private val onStarted: (Ride, Route) -> Unit = { _, _ -> },
    private val isDeclined: (TripKey) -> Boolean = { false },
    /** Mock time is on, or a demo ride plays: the engine's clock would not match real fixes. */
    private val isTesting: () -> Boolean = { false },
    /** The app is in front: an unsure outcome asks silently, since the card asks there. */
    private val inFront: () -> Boolean = { true },
    /** A ride runs (the demo's, through `OnBoard`); null reads the engine. */
    private val rideRuns: (() -> Boolean)? = null,
    private val reportsStationary: Boolean = true,
    /** The wrong train check (TT-317, D127): opened when the watch arms, told how it ended; null for the demo and tests. */
    private val wrongTrain: WrongTrainChecking? = null,
) {
    /** Each fix the watch reads, passed on to the wrong train check (set by the app). */
    var fixTap: ((LocationFix) -> Unit)? = null

    /** A train passed in: Schedule's alerted train in its window. */
    data class Candidate(val route: Route, val trip: Trip, val departure: Instant, val arrival: Instant) {
        val ride: Ride get() = Ride(trip.key, route.from.id, route.to.id)

        companion object {
            fun of(route: Route, departure: Departure) = Candidate(
                route, departure.trip, departure.departureTime, departure.expectedArrival ?: departure.trip.scheduledArrival,
            )
        }
    }

    /** The ride that started by itself, and when. */
    data class Started(val ride: Ride, val at: Instant)

    private val _started = MutableStateFlow<Started?>(null)
    val started: StateFlow<Started?> = _started.asStateFlow()

    /** How the last watch ended (Settings › Testing › Last check); in memory only. */
    private val _lastCheck = MutableStateFlow<AutoRideCheck?>(null)
    val lastCheck: StateFlow<AutoRideCheck?> = _lastCheck.asStateFlow()

    /** The train being watched. */
    private val _watched = MutableStateFlow<AutoRideWatched?>(null)
    val watching: StateFlow<AutoRideWatched?> = _watched.asStateFlow()
    private var watched: AutoRideWatched?
        get() = _watched.value
        set(value) {
            _watched.value = value
        }

    private var rule: AutoRideRule? = null
    private var loop: Job? = null
    private var follower: Job? = null
    private var isConsidering = false
    private var isStarting = false
    var isLooking = false
        private set
    private var pending: List<AutoRidePending> = if (isDemo) emptyList() else store.pending
    private var retries: Job? = null
    private var isRetrying = false

    /** Each watch gets a number, so a look that outlives its watch changes nothing. */
    private var generation = 0

    // Arming

    /** No train is watched: the app looks for candidates only then. */
    val mayArm: Boolean get() = watched == null

    /**
     * Every few seconds while the app is in front: the alerted trains on screen. It arms for the first that passes every
     * gate; one blocked by a gate counts once as `not_armed`. Ride starts by itself turned off is one of the gates.
     */
    suspend fun consider(candidates: List<Candidate>) {
        if (watched != null || isConsidering) return
        isConsidering = true
        try {
            val now = clock.now()
            for (candidate in candidates) {
                val ride = candidate.ride
                if (!isInWindow(candidate, now) || store.wasWatched(ride) || isDeclined(ride.tripKey) || isRiding) continue
                val blocked = candidate.arrival.secondsSince(candidate.departure) < SHORTEST_RIDE_SECONDS ||
                    !location.isAuthorized || !location.isPrecise || isTesting() || store.isOff
                val plan = if (blocked) null else this.ride?.plan(ride)
                if (watched != null || isRiding) return
                if (plan?.track == null) {
                    notArmed(ride, AutoRideCheck.Armed.OPEN)
                    continue
                }
                arm(candidate, plan, now, AutoRideCheck.Armed.OPEN)
                return
            }
        } finally {
            isConsidering = false
        }
    }

    /** The train's window is open: from L − 30 min to L + 2 min. */
    fun isInWindow(candidate: Candidate, now: Instant): Boolean =
        now >= candidate.departure.plusSeconds(-ARM_LEAD_SECONDS) && now <= candidate.departure.plusSeconds(ARM_TAIL_SECONDS)

    /**
     * [AutoRideWake], with the app closed (TT-243, D120; TT-318 on Android): an alerted train in its window, from a wake
     * near its station or its card arriving. The same gates as [consider]; one that blocks counts once as `not_armed`.
     * Armed this way, Y1's covered form counts at any station (TT-242's rule for a late arm). True when it armed.
     */
    fun armClosed(candidate: Candidate, plan: RidePlan, armed: AutoRideCheck.Armed): Boolean {
        val ride = candidate.ride
        val now = clock.now()
        if (watched != null || isConsidering || !isInWindow(candidate, now) || store.wasWatched(ride) ||
            isDeclined(ride.tripKey) || isRiding
        ) {
            return false
        }
        val blocked = candidate.arrival.secondsSince(candidate.departure) < SHORTEST_RIDE_SECONDS || isTesting() ||
            store.isOff || !location.isAuthorized || !location.isPrecise || plan.track == null
        if (blocked) {
            notArmed(ride, armed)
            return false
        }
        arm(candidate, plan, now, armed, late = true)
        return watched != null
    }

    /** A wake with the app closed came after an alerted train's window, with no watch for it: `not_armed`, once. */
    fun missed(ride: Ride, armed: AutoRideCheck.Armed) {
        if (watched?.ride == ride || store.wasWatched(ride)) return
        notArmed(ride, armed)
    }

    /** The Testing demo: its train, with no gate. */
    fun watchDemo(candidate: Candidate, plan: RidePlan) {
        if (watched != null) return
        arm(candidate, plan, clock.now(), AutoRideCheck.Armed.OPEN)
    }

    private val isRiding: Boolean
        get() {
            rideRuns?.let { return it() }
            val state = ride?.state ?: return false
            return state.phase != RidePhase.ENDED
        }

    private fun notArmed(ride: Ride, armed: AutoRideCheck.Armed) {
        if (!store.check(ride, AutoRideCheck.Outcome.NOT_ARMED)) return
        val check = AutoRideCheck(AutoRideCheck.Outcome.NOT_ARMED, armed = armed)
        _lastCheck.value = check
        Analytics.track(AnalyticsEvent.autoRideChecked(check, isDemo))
    }

    private fun arm(candidate: Candidate, plan: RidePlan, now: Instant, armed: AutoRideCheck.Armed, late: Boolean = false) {
        begin(AutoRideWatched.of(candidate.route, candidate.trip, candidate.departure, candidate.arrival, now, armed, late), plan)
    }

    private fun begin(saved: AutoRideWatched, plan: RidePlan) {
        val rule = AutoRideRule.of(plan, saved.ride.originId, saved.armedLate, reportsStationary) ?: return
        generation += 1
        this.rule = rule
        watched = saved
        save()
        location.startUpdates { receive(it) }
        if (!isDemo) wrongTrain?.watchArmed(saved.ride, plan, saved.departure, location)
        startLoop()
        scope.launch { look() }
    }

    // Following

    /** At launch: a ride the rider starts, or one that starts while the watch waits, ends it as answered. */
    fun follow(engine: RideEngine) {
        follower?.cancel()
        follower = scope.launch {
            engine.events.collect { event ->
                if (event is RideEvent.Update && event.state.phase != RidePhase.ENDED) someRideRuns()
            }
        }
    }

    private fun someRideRuns() {
        if (watched == null || isStarting) return
        finish(AutoRideCheck.Outcome.ANSWERED)
    }

    /** My trains changed: an alert switched off or removed stops the watch (its DELETE or pause lets the hold go). */
    fun alertsChanged(isAlerted: (Trip, Route) -> Boolean) {
        val watched = watched ?: return
        if (isDemo || isAlerted(watched.trip, watched.route)) return
        finish(AutoRideCheck.Outcome.STOPPED, report = false)
    }

    /** The demo was turned off, or the watch must stop for a reason of its own. */
    fun stop() {
        if (watched == null) return
        finish(AutoRideCheck.Outcome.STOPPED)
    }

    // Relaunch

    /**
     * At launch, after the ride's restore: the watch picks up its train. A ride saved meanwhile means it started (or the
     * rider started one): answered. Past its deadline it lets the hold go and ends as unsure.
     */
    suspend fun restore() {
        if (pending.isNotEmpty()) {
            startRetries()
            scope.launch { retryPending() }
        }
        val saved = store.saved
        val ride = ride
        if (watched != null || saved == null || ride == null) return
        if (ride.holdsRide) {
            watched = saved
            finish(AutoRideCheck.Outcome.ANSWERED)
            return
        }
        val plan = if (clock.now() < saved.deadline) ride.plan(saved.ride) else null
        if (plan?.track == null) {
            watched = saved
            send(saved.report(holds = false), saved.endsAt)
            finish(AutoRideCheck.Outcome.UNSURE, reason = saved.unsure, report = false)
            return
        }
        begin(saved, plan)
    }

    // Fixes and looks

    private fun receive(fix: LocationFix) {
        fixTap?.invoke(fix)
        if (watched == null) return
        rule?.observe(fix, clock.now()) ?: return
        decide()
    }

    private fun startLoop() {
        loop?.cancel()
        val interval = lookIntervalMs ?: return
        val generation = generation
        loop = scope.launch {
            while (isActive) {
                delay(interval)
                if (this@AutoRideWatch.generation != generation) return@launch
                look()
            }
        }
    }

    /**
     * One look: the train's live status (L, whether it left), GO's positions of it and its rivals, the hold's reports, and
     * the verdict. Tests call it in place of the loop.
     */
    suspend fun look() {
        var saved = watched ?: return
        if (isLooking) return
        isLooking = true
        try {
            val generation = generation
            // Stopped: a gate that went while it watched, Ride starts by itself turned off among them, and for a watch
            // armed with the app closed, "Also when the app is closed" turned off.
            if (isTesting() || (!isDemo && (!location.isAuthorized || !location.isPrecise || store.isOff)) ||
                (!isDemo && saved.armed?.isClosed == true && !store.closed)
            ) {
                finish(AutoRideCheck.Outcome.STOPPED)
                return
            }
            if (isDeclined(saved.ride.tripKey) || (isRiding && !isStarting)) {
                finish(AutoRideCheck.Outcome.ANSWERED)
                return
            }
            val departure = departures.departure(saved.trip, saved.ride, clock.now())
            val position = positions.position(saved.ride.tripKey)
            val rivalTrains = rivals.rivals(saved.ride, saved.departure)
            val rivalPositions = mutableListOf<Pair<String, TrainPosition>>()
            for (rival in rivalTrains) positions.position(rival.trip)?.let { rivalPositions += rival.trip.tripId to it }
            if (this.generation != generation || watched == null) return
            val now = clock.now()
            saved = watched ?: saved
            if (departure != null) {
                saved = saved.copy(
                    departure = departure.departureTime,
                    arrival = departure.expectedArrival ?: departure.trip.scheduledArrival,
                )
            }
            // When it left: the first look that reads it departed (BoardingRule).
            if (saved.leftAt == null) {
                val departed = departure?.let { BoardingRule.phase(it, now).isDeparted } ?: (now >= saved.departure)
                if (departed) {
                    val sighted = departure?.let { BoardingRule.hasSighting(it, now) } ?: false
                    saved = saved.copy(leftAt = AutoRideRule.leftAt(now, saved.lastLook, saved.departure, sighted))
                }
            }
            saved = saved.copy(lastLook = now)
            watched = saved
            save()
            position?.let { rule?.observe(it, now) }
            rule?.setRivals(rivalTrains)
            for ((trip, rivalPosition) in rivalPositions) rule?.observe(rivalPosition, trip, now)
            reportHold(now)
            if (this.generation != generation || watched == null) return
            decide()
            val current = watched
            if (this.generation != generation || current == null) return
            if (clock.now() >= current.endsAt) finish(AutoRideCheck.Outcome.UNSURE, reason = current.unsure)
        } finally {
            isLooking = false
        }
    }

    // The verdict

    private fun decide() {
        val saved = watched ?: return
        val rule = rule ?: return
        if (isStarting) return
        // The wrong train check warned about this train (TT-317): no "On board?" and no hold's release; the warning's
        // hand-off ends the server's part.
        if (wrongTrain?.hasWarned(saved.ride) == true) {
            finish(AutoRideCheck.Outcome.WRONG_TRAIN, report = false)
            return
        }
        val now = clock.now()
        val moment = AutoRideRule.Moment(now, saved.departure, saved.leftAt, saved.arrival, answered = isDeclined(saved.ride.tripKey))
        when (val verdict = rule.verdict(moment)) {
            AutoRideRule.Verdict.Starts -> scope.launch { start() }
            AutoRideRule.Verdict.NotOnBoard -> {
                if (waitsForWrongTrain(saved.ride, now)) return
                // The silent question until it ends.
                queueOutcome(saved.report(asked = true))
                finish(AutoRideCheck.Outcome.NOT_ON_BOARD)
            }
            is AutoRideRule.Verdict.Unsure -> {
                if (saved.unsure != null || waitsForWrongTrain(saved.ride, now)) return
                val seconds = saved.leftAt?.let { maxOf(0, now.secondsSince(it).toInt()) }
                // Last check shows it at once; the watch goes on for a later start until the question ends.
                val armed = saved.armed ?: AutoRideCheck.Armed.OPEN
                _lastCheck.value = AutoRideCheck(AutoRideCheck.Outcome.UNSURE, verdict.reason, seconds, saved.holdReachedAt, armed)
                // In front the card asks silently; in the background the server buzzes.
                watched = saved.copy(
                    unsure = verdict.reason,
                    unsureAt = now,
                    outcome = if (inFront()) saved.report(asked = true) else saved.report(holds = false),
                    outcomeSent = false,
                )
                save()
                scope.launch { reportHold(clock.now()) }
            }
            AutoRideRule.Verdict.Waiting -> Unit
        }
    }

    /**
     * Both lead to "On board?": while the wrong train check follows another train with the phone (TT-317, D127), the watch
     * waits, at most 3 min from that train's first moving fix, then goes on as before.
     */
    private fun waitsForWrongTrain(ride: Ride, now: Instant): Boolean {
        if (isDemo) return false
        val since = wrongTrain?.followingSince(ride) ?: return false
        return now < since.plusSeconds(WrongTrainCheck.WATCH_WAITS_SECONDS)
    }

    private suspend fun start() {
        val saved = watched ?: return
        if (isStarting) return
        if (isRiding) {
            finish(AutoRideCheck.Outcome.ANSWERED)
            return
        }
        isStarting = true
        val generation = generation
        val started = try {
            startRide?.invoke(saved.ride) ?: (ride?.start(saved.ride, RideStartSource.AUTO, asks = false) ?: false)
        } finally {
            isStarting = false
        }
        val current = this.generation == generation && watched != null
        if (!started) {
            // The rider's Yes was starting a ride meanwhile.
            if (current && isRiding) finish(AutoRideCheck.Outcome.ANSWERED)
            return
        }
        // A ride that started runs even when the watch ended while it started (its question ended, the alert went): it is
        // still followed, its card closed and the hand-off sent, or the ride would run unseen.
        val now = clock.now()
        // The one-time strip on Schedule after this ride; the demo's start marks it through `OnBoard`.
        if (!isDemo) store.stripDue = true
        val seconds = saved.leftAt?.let { maxOf(0, now.secondsSince(it).toInt()) } ?: 0
        Analytics.track(AnalyticsEvent.rideStartedByItself(isDemo, seconds))
        if (!isDemo) {
            onStarted(saved.ride, saved.route)
            // Android's card never becomes the ride: the server hears the hand-off from here, so it sends no question.
            send(saved.report(handedOff = true), maxOf(saved.endsAt, now.plusSeconds(HAND_OFF_GRACE_SECONDS)))
        }
        _started.value = Started(saved.ride, now)
        if (current) finish(AutoRideCheck.Outcome.STARTED)
    }

    // The hold

    private fun queueOutcome(report: ActivityReport) {
        val saved = watched ?: return
        watched = saved.copy(outcome = report, outcomeSent = false)
        save()
    }

    /**
     * The hold's reports from the watch's own loop: `holds: true` at once with the train's card on the phone, else from
     * L − 2 min; L + 6 min with the train still standing lets it go; an outcome's report replaces it. Each is sent again on
     * the next look until the server has it, or the server's own end of the hold has passed.
     */
    private suspend fun reportHold(now: Instant) {
        val holding = holding ?: return
        if (isDemo) return
        var saved = watched ?: return
        val generation = generation
        if (saved.outcome == null && saved.leftAt == null && now >= saved.departure.plusSeconds(RELEASE_AFTER_SECONDS) &&
            saved.holdReachedAt != null
        ) {
            saved = saved.copy(outcome = saved.report(holds = false), outcomeSent = false)
            watched = saved
            save()
        }
        val outcome = saved.outcome
        if (outcome != null) {
            if (saved.outcomeSent || now >= saved.endsAt) return
            val sent = holding.reportHold(outcome)
            val current = watched
            if (this.generation != generation || current == null || !sent) return
            watched = current.copy(outcomeSent = true)
            save()
            return
        }
        if (saved.holdReachedAt != null || now >= saved.holdEnds) return
        val hasCard = holding.hasCard(saved.ride)
        if (!hasCard && now < saved.departure.plusSeconds(-HOLD_LEAD_SECONDS)) return
        val sent = holding.reportHold(saved.report(holds = true))
        val current = watched
        if (this.generation != generation || current == null || !sent) return
        watched = current.copy(holdReachedAt = clock.now())
        save()
    }

    /** A report the watch sends as it ends: now, and again each look until the server has it or [until] has passed. */
    private fun send(report: ActivityReport, until: Instant) {
        if (isDemo || holding == null || clock.now() >= until) return
        pending = pending.filterNot {
            it.report.tripId == report.tripId && it.report.serviceDate == report.serviceDate && it.report.originId == report.originId
        } + AutoRidePending(report, until)
        store.pending = pending
        startRetries()
        scope.launch { retryPending() }
    }

    /** Sends each waiting report once; one the server has, or whose time has passed, is dropped. Tests call it. */
    suspend fun retryPending() {
        val holding = holding ?: return
        if (isRetrying) return
        isRetrying = true
        try {
            val tried = mutableSetOf<ActivityReport>()
            while (true) {
                val next = pending.firstOrNull { it.report !in tried } ?: break
                tried += next.report
                val done = clock.now() >= next.until || holding.reportHold(next.report)
                if (done) {
                    pending = pending - next
                    store.pending = pending
                }
            }
        } finally {
            isRetrying = false
        }
        stopUpdatesIfIdle()
    }

    private fun startRetries() {
        val interval = lookIntervalMs ?: return
        if (retries?.isActive == true) return
        retries = scope.launch {
            while (isActive) {
                delay(interval)
                if (pending.isEmpty()) break
                retryPending()
            }
        }
    }

    /**
     * Reports an ended watch still owes the server keep location going (D120): the wrong train check leaves the reader
     * running when it closes meanwhile, if it is the watch's, which [stopUpdatesIfIdle] stops once the reports went.
     */
    fun holdsLocation(reader: LocationProviding): Boolean = pending.isNotEmpty() && reader === location

    /**
     * With no train watched and nothing left to tell the server, the location stops; after a start the ride has the
     * updates, while the demo's phone is the watch's own. Reports still owed keep it going, so the app is not let go
     * before they went.
     */
    private fun stopUpdatesIfIdle() {
        // The wrong train check keeps them while it is open (TT-317), as a ride does after a start.
        if (watched != null || pending.isNotEmpty() || wrongTrain?.keepsLocation == true) return
        if (isDemo || !isRiding) location.stopUpdates()
    }

    // The end

    private fun finish(outcome: AutoRideCheck.Outcome, reason: AutoRideCheck.Reason? = null, report: Boolean = true) {
        val saved = watched ?: return
        // An unsure outcome counts from when it could not tell, not from when the question ended.
        val now = if (outcome == AutoRideCheck.Outcome.UNSURE) saved.unsureAt ?: clock.now() else clock.now()
        val seconds = saved.leftAt?.let { maxOf(0, now.secondsSince(it).toInt()) }
        val check = AutoRideCheck(
            outcome,
            reason = if (outcome == AutoRideCheck.Outcome.UNSURE) reason else null,
            secondsAfter = seconds,
            holdReachedAt = saved.holdReachedAt,
            armed = saved.armed ?: AutoRideCheck.Armed.OPEN,
        )
        _lastCheck.value = check
        if (store.check(saved.ride, outcome) || isDemo) Analytics.track(AnalyticsEvent.autoRideChecked(check, isDemo))
        // An outcome's report not yet confirmed goes on being sent; stopped with the hold on lets it go. A start says the
        // last word (the hand-off), so an earlier "can't tell" is not sent after it.
        if (report) {
            val unsent = saved.outcome?.takeIf { !saved.outcomeSent }
            if (outcome != AutoRideCheck.Outcome.STARTED && unsent != null) {
                send(unsent, saved.endsAt)
            } else if (outcome == AutoRideCheck.Outcome.STOPPED && saved.outcome == null && saved.holdReachedAt != null) {
                send(saved.report(holds = false), saved.endsAt)
            }
        }
        generation += 1
        loop?.cancel()
        loop = null
        rule = null
        watched = null
        if (!isDemo) store.saved = null
        // The wrong train check takes the location over while it stays open with no ride (TT-317).
        if (!isDemo) wrongTrain?.watchEnded(saved.ride, outcome)
        stopUpdatesIfIdle()
    }

    private fun save() {
        if (!isDemo) store.saved = watched
    }

    companion object {
        /** The app's watch looks every 15 s. */
        const val LOOK_INTERVAL_MS = 15_000L

        /** It arms from 30 min before L to 2 min after it. */
        const val ARM_LEAD_SECONDS = 30 * 60.0
        const val ARM_TAIL_SECONDS = 2 * 60.0

        /** A ride shorter than this could never start (Y5's 5 min plus the 3 min deadline): its question is not held. */
        const val SHORTEST_RIDE_SECONDS = 8 * 60.0

        /** With no departure card on the phone, the hold goes from this long before L. */
        const val HOLD_LEAD_SECONDS = 2 * 60.0

        /** A train still standing this long after L: the hold is let go, and the watch keeps watching. */
        const val RELEASE_AFTER_SECONDS = 6 * 60.0

        /** A hand-off is sent for at least this long, even when the question's own end has just passed. */
        const val HAND_OFF_GRACE_SECONDS = 60.0
    }
}

/**
 * Ride starts by itself reads on (the iPhone's `DirectionLocating.readsOn(_:demo:)`): location allowed with Precise
 * Location, or a Demo Automatic ride mode set, unless the rider turned it off.
 */
fun LocationProviding.readsOn(store: AutoRideStore, demo: Boolean = false): Boolean =
    (demo || (isAuthorized && isPrecise)) && !store.isOff
