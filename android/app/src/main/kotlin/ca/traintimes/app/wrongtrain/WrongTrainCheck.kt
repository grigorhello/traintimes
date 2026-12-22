package ca.traintimes.app.wrongtrain

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.autoride.AutoRideWatch
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.AutoRideRule
import ca.traintimes.shared.onboard.LiveStopsAhead
import ca.traintimes.shared.onboard.LiveStopsProviding
import ca.traintimes.shared.onboard.LocationFix
import ca.traintimes.shared.onboard.LocationProviding
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RideDetails
import ca.traintimes.shared.onboard.RideEngine
import ca.traintimes.shared.onboard.RideEvent
import ca.traintimes.shared.onboard.RidePhase
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.onboard.RideStartSource
import ca.traintimes.shared.onboard.TrainPositionHistoryProviding
import ca.traintimes.shared.onboard.WrongTrainReason
import ca.traintimes.shared.onboard.WrongTrainRule
import ca.traintimes.shared.onboard.WrongTrainSource
import ca.traintimes.shared.onboard.WrongTrainTimetable
import ca.traintimes.shared.onboard.WrongTrainWarning
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// The wrong train check (the iPhone's `WrongTrainCheck`, TT-251, D127; TT-317 on Android): what finds a wrong train for real
// trains and raises the warning. Terms as in `WrongTrainRule`: T the rider's train, O their station, D their stop, L T's
// expected departure from O, X another train.

/** The automatic ride's watch's side of the check (`AutoRideWatch(wrongTrain =)`). */
interface WrongTrainChecking {
    /** The watch armed on [ride] and reads [reader]: the check opens on it (source `alert`). */
    fun watchArmed(ride: Ride, plan: RidePlan, departure: Instant, reader: LocationProviding)

    /**
     * The watch on [ride] finished with [outcome], before it lets go of the location: the check takes the location over
     * while it stays open with no ride, and closes on a start (the watch proved T) or a stop (a gate went).
     */
    fun watchEnded(ride: Ride, outcome: AutoRideCheck.Outcome)

    /** The phone's first moving fix with the candidate the check follows on [ride], null when it follows none. */
    fun followingSince(ride: Ride): Instant?

    /** The check raised a warning for [ride]: the watch finishes `wrong_train`. */
    fun hasWarned(ride: Ride): Boolean

    /** The check is open: the watch leaves the location running when it finishes. */
    val keepsLocation: Boolean
}

/** How the last check ended (Settings › Testing › Last wrong train check, `wrong_train_checked`). In memory only; never a place. */
data class WrongTrainCheckResult(
    val outcome: Outcome,
    val source: WrongTrainSource,
    /** Whole seconds from the phone's first moving fix to the verdict, on [Outcome.WARNED] and [Outcome.WITH_TRAIN]. */
    val seconds: Int? = null,
    /** On [Outcome.WARNED]. */
    val reason: WrongTrainReason? = null,
    /** On [Outcome.NO_MATCH] and [Outcome.STAYED]. */
    val why: Why? = null,
) {
    enum class Outcome(val value: String) {
        /** The warning was raised. */
        WARNED("warned"),

        /** The phone moved with the rider's train. */
        WITH_TRAIN("with_train"),

        /** It moved, and no other train was proven. */
        NO_MATCH("no_match"),

        /** It never left the station in a train. */
        STAYED("stayed"),
    }

    /** Why a check that warned of nothing closed. */
    enum class Why(val value: String) {
        /** A fix 300 m or more from O off every track, or not at train speed. */
        WALKED_AWAY("walked_away"),

        /** L + 30 min at the station, 3 min of movement with nothing proven (6 while it followed a train), or the phone never near O once T had left. */
        LIMIT("limit"),

        /** The ride ended. */
        RIDE_ENDED("ride_ended"),

        /** T reached D. */
        ARRIVED("arrived"),
    }
}

/**
 * The wrong train check (TT-317, the iPhone's `WrongTrainCheck`): one per app as `TrainTimesApplication.wrongTrainCheck`. It
 * owns one [WrongTrainRule] for one train at a time, feeds it the phone's fixes, the trains leaving O, GO's timed positions
 * and the stops each train still has ahead, and raises or withdraws the warning. Its lifetime is its own, not the watch's.
 *
 * - **It opens** when the automatic ride's watch arms (`alert`), when a ride starts by a tap (`on_board`, `departure`;
 *   never one that started by itself, whose start proved T), or from [consider] for an alerted train on Schedule from
 *   L − 30 to L + 30 min the watch did not arm for.
 * - **Gates:** location allowed with Precise Location (it never asks), T with a track and not cancelled, no "I’m fine"
 *   today, no Mock time or demo; for an alert with no ride, Ride starts by itself not turned off and T not declined when it
 *   opens. A gate that fails closes it silently.
 * - **Fixes** come through the watch's and the engine's `fixTap` while they run; with neither it runs the shared updates
 *   itself ([location], the watch's handle on the ride's reader) and stops them when it closes. Nothing with a place is
 *   saved.
 * - **Looks** every 15 s; the train feed's 15 s copy from the phone's first moving fix until the verdict.
 * - **Closes** on `withTrain` (withdrawing a warning that was up), on walking away from O, at L + 30 min at the station,
 *   after 3 min of movement with nothing proven (6 while it follows a train), when T reaches D, when its ride ends, when a
 *   warning it raised ends, or when a gate fails.
 *
 * Everything runs on [scope]'s thread, the main one in the app.
 */
class WrongTrainCheck(
    private val presenter: WrongTrainRaising,
    /** The location the check runs itself with neither a watch nor a ride: the watch's handle on the ride's reader. */
    private val location: LocationProviding,
    private val timetable: WrongTrainTimetable,
    private val liveStops: LiveStopsProviding,
    private val positions: TrainPositionHistoryProviding,
    private val clock: AppClock,
    private val store: WrongTrainStore,
    private val scope: CoroutineScope,
    /** Null runs no loop: tests call [look]. */
    private val lookIntervalMs: Long? = LOOK_INTERVAL_MS,
    /** An alerted train's plan, for [consider] (the app's engine). */
    private val plans: suspend (Ride) -> RidePlan? = { null },
    /** A ride runs on the app's engine. */
    private val rideRuns: () -> Boolean = { false },
    private val isDeclined: (TripKey) -> Boolean = { false },
    private val autoRideOff: () -> Boolean = { false },
    /** Mock time is on, or a demo plays. */
    private val isTesting: () -> Boolean = { false },
    private val reportsStationary: Boolean = true,
) : WrongTrainChecking {
    private data class Open(
        val ride: Ride,
        val source: WrongTrainSource,
        val plan: RidePlan,
        /** L, as last read. */
        val departure: Instant,
        val rule: WrongTrainRule,
        /** The location fixes come through: the watch's, the ride's, or the check's own. */
        val reader: LocationProviding,
        /** The check started the updates itself and stops them when it closes. */
        val ownsUpdates: Boolean,
        /** T's and the candidates' trip ids: the positions read. */
        val trips: Set<String>,
        val firstMove: Instant? = null,
        val following: Instant? = null,
        val warned: WrongTrainWarning? = null,
        val lastGoodFix: Instant? = null,
        /** The last good fix's distance from O, so the first moving fix is one moving away from O. */
        val lastFromOrigin: Double? = null,
        val lastRestart: Instant? = null,
        val openedAt: Instant,
    )

    private val _lastCheck = MutableStateFlow<WrongTrainCheckResult?>(null)

    /** How the last check ended; in memory only. */
    val lastCheck: StateFlow<WrongTrainCheckResult?> = _lastCheck.asStateFlow()

    private var open: Open? = null
    private var opening = false
    private var watchIsArmed = false

    /** The reader of the watch last armed: a check on another train takes it over when that watch ends with no ride. */
    private var watchReader: LocationProviding? = null
    private var followedRide: Ride? = null
    private var lastConsider: Instant? = null

    /** Rides closed in this run without an event (a gate): [consider] does not open them again. */
    private val closedSilently = mutableSetOf<Ride>()
    private var loop: Job? = null
    private var follower: Job? = null

    var isLooking = false
        private set

    /** Each check gets a number, so a look that outlives its check changes nothing. */
    private var generation = 0

    /**
     * The automatic ride's watch still owes the server a report (D120 keeps location for it): a closing check leaves the
     * updates running and the watch stops them once the report went. Set by the app.
     */
    var locationHeld: ((LocationProviding) -> Boolean)? = null

    /** The train being checked; null while none. */
    val checked: Ride? get() = open?.ride

    /** How the open check is tied to T; null while none. */
    val source: WrongTrainSource? get() = open?.source

    // Opening

    /**
     * The activity, every few seconds while the app is in front, beside the watch's: an alerted train on Schedule from
     * L − 30 to L + 30 min the watch did not arm for (a ride under 8 min, or T has left and the rider may still be at O).
     * At most every 30 s.
     */
    suspend fun consider(candidates: List<AutoRideWatch.Candidate>) {
        if (open != null || opening || candidates.isEmpty()) return
        val now = clock.now()
        lastConsider?.let { if (now.secondsSince(it) < CONSIDER_EVERY_SECONDS) return }
        lastConsider = now
        if (isTesting() || !location.isAuthorized || !location.isPrecise || autoRideOff() || rideRuns()) return
        for (candidate in candidates) {
            val ride = candidate.ride
            if (now < candidate.departure.plusSeconds(-OPEN_LEAD_SECONDS) || now > candidate.departure.plusSeconds(STATION_TAIL_SECONDS)) continue
            if (ride in closedSilently || store.wasChecked(ride) || isDeclined(ride.tripKey)) continue
            val plan = plans(ride) ?: continue
            if (open != null || opening || rideRuns()) return
            begin(ride, WrongTrainSource.ALERT, plan, candidate.departure, reader = null)
            return
        }
    }

    override fun watchArmed(ride: Ride, plan: RidePlan, departure: Instant, reader: LocationProviding) {
        watchIsArmed = true
        watchReader = reader
        val current = open
        if (current != null && current.ride == ride) {
            release(current, reader)
            open = current.copy(reader = reader, ownsUpdates = false)
            return
        }
        if (current != null) {
            // A check on another train goes; a reader it ran that the watch does not read stops with it.
            release(current, reader)
            close(null)
        }
        if (isDeclined(ride.tripKey)) return
        scope.launch { begin(ride, WrongTrainSource.ALERT, plan, departure, reader) }
    }

    override fun watchEnded(ride: Ride, outcome: AutoRideCheck.Outcome) {
        watchIsArmed = false
        val current = open ?: return
        if (current.ride != ride) {
            // A check on another train (opened while this watch was armed) takes the watch's reader over, so its close
            // stops it.
            val reader = watchReader
            if (rideRuns() || reader == null) return
            release(current, reader)
            open = current.copy(reader = reader)
            takeUpdates()
            return
        }
        when (outcome) {
            // The ride started by itself: the phone moved with T's own positions.
            AutoRideCheck.Outcome.STARTED -> close(WrongTrainCheckResult.Outcome.WITH_TRAIN)
            AutoRideCheck.Outcome.STOPPED, AutoRideCheck.Outcome.NOT_ARMED -> close(null)
            // A No, "not on board" or "can't tell" leaves the check open (the missed train); a ride started meanwhile has
            // the updates.
            AutoRideCheck.Outcome.NOT_ON_BOARD, AutoRideCheck.Outcome.UNSURE, AutoRideCheck.Outcome.ANSWERED,
            AutoRideCheck.Outcome.WRONG_TRAIN,
            -> if (!rideRuns()) takeUpdates()
        }
    }

    /**
     * At launch: a ride the rider starts by a tap opens the check on it (or ties the open alert check to it), its arrival
     * and its end close it, and a ride that started by itself closes the check on its train.
     */
    fun follow(engine: RideEngine) {
        follower?.cancel()
        follower = scope.launch {
            engine.events.collect { event ->
                when (event) {
                    is RideEvent.Update -> {
                        val ride = engine.ride ?: return@collect
                        if (event.state.phase != RidePhase.ENDED) {
                            rideUpdated(ride, engine.startSource, engine.plan, event.state.phase)
                        } else {
                            rideEnded(ride)
                        }
                    }
                    is RideEvent.Phase -> if (event.phase == RidePhase.ENDED) engine.ride?.let(::rideEnded)
                }
            }
        }
    }

    /** A ride runs on [ride] (each engine update): the first update of a ride started by a tap opens the check on it. */
    fun rideUpdated(ride: Ride, source: RideStartSource?, plan: RidePlan?, phase: RidePhase) {
        if (followedRide != ride) {
            followedRide = ride
            rideStarted(ride, source, plan)
        }
        if (phase == RidePhase.AT_YOUR_STOP && open?.ride == ride) close(outcomeNow(), WrongTrainCheckResult.Why.ARRIVED)
    }

    private fun rideStarted(ride: Ride, source: RideStartSource?, plan: RidePlan?) {
        val tapped = when (source) {
            RideStartSource.ON_BOARD -> WrongTrainSource.ON_BOARD
            RideStartSource.DEPARTURE -> WrongTrainSource.DEPARTURE
            else -> null
        }
        open?.let { current ->
            // The ride has the updates now: a tapped ride runs on the ride's reader, so one the check ran itself stops.
            if (tapped != null) release(current, location)
            open = current.copy(ownsUpdates = false)
        }
        if (tapped == null) {
            // A ride that started by itself proved T; any other ride ends a check on another train.
            open?.let { current ->
                close(if (current.ride == ride && source == RideStartSource.AUTO) WrongTrainCheckResult.Outcome.WITH_TRAIN else null)
            }
            return
        }
        val now = clock.now()
        val current = open
        if (current != null && current.ride == ride) {
            current.rule.tie = if (now < current.departure) WrongTrainRule.Tie.RIDE_AT_ORIGIN else WrongTrainRule.Tie.RIDE_AFTER_LEFT
            open = current.copy(source = tapped)
            return
        }
        if (current != null) close(null)
        val first = plan?.stops?.firstOrNull() ?: return
        scope.launch { begin(ride, tapped, plan, first.departure, reader = null) }
    }

    /** The ride on [ride] ended: a check tied to it closes. */
    fun rideEnded(ride: Ride) {
        if (followedRide == ride) followedRide = null
        val current = open ?: return
        if (current.ride != ride || current.source == WrongTrainSource.ALERT) return
        close(outcomeNow(), WrongTrainCheckResult.Why.RIDE_ENDED)
    }

    private suspend fun begin(ride: Ride, source: WrongTrainSource, plan: RidePlan, departure: Instant, reader: LocationProviding?) {
        if (open != null || opening || plan.track == null || !passesGates(ride, source, reader ?: location)) return
        opening = true
        try {
            val day = ride.tripKey.serviceDay
            var stations: List<Station> = emptyList()
            timetable.trip(ride.tripKey)?.lineId?.let { stations = timetable.stationsOnLine(it) }
            val candidates = timetable.candidates(ride.originId, day)
            if (open != null || !passesGates(ride, source, reader ?: location)) return
            val now = clock.now()
            val tie = when {
                source == WrongTrainSource.ALERT -> WrongTrainRule.Tie.ALERT
                now < departure -> WrongTrainRule.Tie.RIDE_AT_ORIGIN
                else -> WrongTrainRule.Tie.RIDE_AFTER_LEFT
            }
            val rule = WrongTrainRule.of(plan, ride, tie, stations, reportsStationary) ?: return
            rule.setCandidates(candidates)
            generation += 1
            // With no watch armed and no ride the check runs the updates itself: a watch that ended meanwhile left its reader.
            val owns = !rideRuns() && !watchIsArmed
            open = Open(
                ride = ride, source = source, plan = plan, departure = departure, rule = rule, reader = reader ?: location,
                ownsUpdates = false, trips = candidates.map { it.trip.tripId }.toSet() + ride.tripId, openedAt = now,
            )
            if (owns) takeUpdates()
            startLoop()
            scope.launch { look() }
        } finally {
            opening = false
        }
    }

    /** The check runs the updates itself: with updates running this only swaps the callback, so the session goes on. */
    private fun takeUpdates() {
        val current = open ?: return
        open = current.copy(ownsUpdates = true)
        current.reader.startUpdates { receive(it) }
    }

    /** Updates the check started on another reader than the one taking over stop: nothing else would. */
    private fun release(current: Open, reader: LocationProviding) {
        if (!current.ownsUpdates || current.reader === reader) return
        current.reader.stopUpdates()
    }

    private fun passesGates(ride: Ride, source: WrongTrainSource, reader: LocationProviding): Boolean {
        if (!reader.isAuthorized || !reader.isPrecise || store.isFine(ride) || isTesting()) return false
        if (source == WrongTrainSource.ALERT && !rideRuns()) return !autoRideOff()
        return true
    }

    // Fixes

    /** A fix from the phone, through the watch's or the engine's `fixTap`, or the check's own updates. */
    fun receive(fix: LocationFix) {
        var current = open ?: return
        current.rule.observe(fix, clock.now())
        val last = current.rule.lastFix() ?: return
        if (last.at == current.lastGoodFix) return
        val leaving = last.fromOrigin >= STATION_RADIUS
        val away = current.lastFromOrigin?.let { last.fromOrigin > it } ?: false
        current = current.copy(lastGoodFix = last.at, lastFromOrigin = last.fromOrigin)
        val speed = last.speed
        if (current.firstMove == null && leaving && away && last.onTrack && speed != null && speed >= AutoRideRule.LEAVE_SPEED &&
            hasLeftOrigin(current, last.at)
        ) {
            current = current.copy(firstMove = last.at)
        }
        open = current
        // Walking away: seen at O, then 300 m or more from it off every track, or on one but not at train speed.
        if (current.firstMove == null && current.warned == null && last.wasAtStation && leaving) {
            val notATrain = !last.onTrack || (speed != null && speed < AutoRideRule.LEAVE_SPEED)
            if (notATrain) close(WrongTrainCheckResult.Outcome.STAYED, WrongTrainCheckResult.Why.WALKED_AWAY)
        }
    }

    /**
     * The first moving fix counts only once the phone has left O by train: from L − 15 min, after it was seen at O (as Y1),
     * and at a covered station (where the roof hides the platform) or on a ride started after T left (where the tap stands
     * in) by the time alone. A train running into O or a car on the way to it never starts the movement limits.
     */
    private fun hasLeftOrigin(check: Open, moment: Instant): Boolean {
        val from = check.departure.plusSeconds(-AutoRideRule.STATION_LEAD_SECONDS)
        if (moment < from) return false
        if (check.rule.tie == WrongTrainRule.Tie.RIDE_AFTER_LEFT || check.ride.originId in AutoRideRule.COVERED_STATIONS) return true
        val seen = check.rule.seenAtStation(clock.now()) ?: return false
        return seen >= from
    }

    // Looks

    private fun startLoop() {
        loop?.cancel()
        val interval = lookIntervalMs ?: return
        val generation = generation
        loop = scope.launch {
            while (isActive) {
                delay(interval)
                if (this@WrongTrainCheck.generation != generation) return@launch
                look()
            }
        }
    }

    /**
     * One look: T's stops ahead (L, cancelled), GO's positions, the stops ahead of the trains near the phone, the verdict,
     * the limits and the restart on paused fixes. Tests call it in place of the loop.
     */
    suspend fun look() {
        val started = open ?: return
        if (isLooking) return
        isLooking = true
        try {
            lookOnce(started)
        } finally {
            isLooking = false
        }
    }

    private suspend fun lookOnce(started: Open) {
        val generation = generation
        val ride = started.ride
        // A warning it raised ended (an answer, its expiry): the check is done. Before the gates, since "I’m fine" is one.
        if (started.warned != null && presenter.warning?.ride != ride) {
            close(WrongTrainCheckResult.Outcome.WARNED)
            return
        }
        if (!passesGates(ride, started.source, started.reader)) {
            close(null)
            return
        }
        val fast = started.warned == null && started.firstMove?.let { clock.now() < it.plusSeconds(FOLLOWING_SPAN_SECONDS) } == true
        val ownStops = liveStops.stopsAhead(ride.tripKey)
        val history = positions.positions(ride.tripKey.serviceDay, fast)
        var current = open?.takeIf { this.generation == generation } ?: return
        current.rule.setStops(ownStops, ride.tripId)
        if (ownStops != null && ownStops.isFresh) {
            if (ownStops.isCancelled) {
                close(null)
                return
            }
            ownStops.stops.firstOrNull { it.id == ride.originId }?.time?.let { current = current.copy(departure = it) }
        }
        val now = clock.now()
        for ((tripId, list) in history.timed) {
            if (tripId !in current.trips) continue
            for (read in list) current.rule.observe(read.position, tripId, read.readAt)
        }
        history.latest[ride.tripId]?.let { current.rule.observe(it.position, ride.tripId, it.readAt) }
        open = current
        val stops = mutableListOf<Pair<String, LiveStopsAhead?>>()
        for (candidate in current.rule.weighed()) stops += candidate.trip.tripId to liveStops.stopsAhead(candidate.trip)
        current = open?.takeIf { this.generation == generation } ?: return
        for ((tripId, live) in stops) current.rule.setStops(live, tripId)
        when (val verdict = current.rule.verdict(WrongTrainRule.Moment(now, current.departure))) {
            WrongTrainRule.Verdict.WithTrain -> {
                open = current
                if (presenter.warning?.ride == ride) presenter.withdraw()
                close(if (current.warned == null) WrongTrainCheckResult.Outcome.WITH_TRAIN else WrongTrainCheckResult.Outcome.WARNED)
                return
            }
            is WrongTrainRule.Verdict.Wrong -> {
                current = current.copy(following = null)
                open = current
                if (current.warned == null) {
                    val warning = warning(verdict.finding, current, now)
                    if (warning != null) {
                        val raised = open?.takeIf { this.generation == generation } ?: return
                        if (presenter.raise(warning, now, 1.0) != null) open = raised.copy(warned = warning)
                    }
                }
            }
            is WrongTrainRule.Verdict.Following -> open = current.copy(following = verdict.since)
            WrongTrainRule.Verdict.Quiet -> open = current.copy(following = null)
        }
        val checked = open?.takeIf { this.generation == generation } ?: return
        if (checked.warned == null) {
            val why = limit(checked, now)
            if (why != null) {
                close(outcomeNow(), why)
                return
            }
        }
        restartIfPaused(now)
    }

    /**
     * Which limit closes a check that raised nothing, if one has come. T reaching D closes a ride's check (its engine says
     * so); an alert's stays at the station up to L + 30 min, as the missed train needs. Only an alert's check closes once
     * T is due to have left and the phone is not at O; a ride's runs from its tap and ends with its ride or the movement
     * limits. No good fix yet is not "not at O": the updates get [LEFT_AFTER_SECONDS] from the moment that rule applies, or
     * from the opening, to start.
     */
    private fun limit(check: Open, now: Instant): WrongTrainCheckResult.Why? {
        check.firstMove?.let { firstMove ->
            val span = if (check.following == null) MOVING_SPAN_SECONDS else FOLLOWING_SPAN_SECONDS
            return if (now >= firstMove.plusSeconds(span)) WrongTrainCheckResult.Why.LIMIT else null
        }
        val isAlert = check.rule.tie == WrongTrainRule.Tie.ALERT
        val tailFrom = if (isAlert) check.departure else maxOf(check.departure, check.openedAt)
        if (now >= tailFrom.plusSeconds(STATION_TAIL_SECONDS)) return WrongTrainCheckResult.Why.LIMIT
        val leftAt = check.departure.plusSeconds(LEFT_AFTER_SECONDS)
        if (!isAlert || now < leftAt) return null
        // T is due to have left: an alert's check stays only while the phone is still at O.
        val last = check.rule.lastFix()
        if (last != null) {
            if (last.fromOrigin < STATION_RADIUS) return null
            // The first good fix after a gap (Union's roof, a pause) has no speed yet and may still be the first moving fix:
            // the next fix decides.
            if (last.onTrack && last.speed == null && now.secondsSince(last.at) < AutoRideRule.LEAVE_SPAN_SECONDS) return null
            return WrongTrainCheckResult.Why.LIMIT
        }
        return if (now >= maxOf(leftAt, check.openedAt).plusSeconds(LEFT_AFTER_SECONDS)) WrongTrainCheckResult.Why.LIMIT else null
    }

    /**
     * Android can hold fixes back for a phone it takes to be still: once T is due to have left, no good fix for 30 s starts
     * the updates again, at most once per 30 s. Never read as quiet or as with the train.
     */
    private fun restartIfPaused(now: Instant) {
        val current = open ?: return
        if (now < current.departure) return
        val quiet = current.lastGoodFix?.let { now.secondsSince(it) >= PAUSED_AFTER_SECONDS } ?: true
        val spaced = current.lastRestart?.let { now.secondsSince(it) >= PAUSED_AFTER_SECONDS } ?: true
        if (!quiet || !spaced || now.secondsSince(current.openedAt) < PAUSED_AFTER_SECONDS) return
        open = current.copy(lastRestart = now)
        current.reader.restartUpdates()
    }

    /** The warning for a finding: D's name, X's next stop (the timetable's name for it) and its time, and its expiry. */
    private suspend fun warning(finding: WrongTrainRule.Finding, check: Open, now: Instant): WrongTrainWarning? {
        val destination = check.plan.stops.lastOrNull()?.station ?: return null
        var nextId = finding.nextStopId
        val nextName: String?
        val trip = finding.trip
        if (trip != null) {
            val timetableTrip = timetable.trip(trip)
            if (nextId == null) nextId = check.rule.weighed().firstOrNull { it.trip == trip }?.stopsAfter?.firstOrNull()
            nextName = timetableTrip?.stops?.firstOrNull { it.station.id == nextId }?.station?.name
        } else {
            nextName = check.rule.behind?.name
        }
        if (nextId == null || nextName == null) return null
        val expires = finding.nextStopTime?.let {
            maxOf(it.plusSeconds(EXPIRES_AFTER_STOP_SECONDS), now.plusSeconds(EXPIRES_AFTER_STOP_SECONDS))
        } ?: now.plusSeconds(EXPIRES_WITHOUT_TIME_SECONDS)
        return WrongTrainWarning(
            ride = check.ride, reason = finding.reason, evidence = finding.evidence, source = check.source,
            stopName = RideDetails.shortName(destination.name), originId = check.ride.originId,
            nextStopId = nextId, nextStopName = RideDetails.shortName(nextName), nextStopTime = finding.nextStopTime,
            expires = expires, secondsAfter = maxOf(0, finding.seconds), isDemo = false,
        )
    }

    // The watch and the engine

    override fun followingSince(ride: Ride): Instant? = open?.takeIf { it.ride == ride }?.following

    override fun hasWarned(ride: Ride): Boolean = (open?.ride == ride && open?.warned != null) || presenter.warning?.ride == ride

    override val keepsLocation: Boolean get() = open != null || opening

    /**
     * The engine's `holdsEnding` for left the line: while the warning shows for [ride], or the check follows a train on
     * it, at most 6 min from the first moving fix.
     */
    fun holdsLeftTheLine(ride: Ride?): Boolean {
        ride ?: return false
        if (presenter.warning?.ride == ride) return true
        val open = open?.takeIf { it.ride == ride } ?: return false
        val following = open.following ?: return false
        return clock.now() < (open.firstMove ?: following).plusSeconds(FOLLOWING_SPAN_SECONDS)
    }

    // Closing

    private fun outcomeNow(): WrongTrainCheckResult.Outcome {
        val open = open ?: return WrongTrainCheckResult.Outcome.STAYED
        if (open.warned != null) return WrongTrainCheckResult.Outcome.WARNED
        return if (open.firstMove == null) WrongTrainCheckResult.Outcome.STAYED else WrongTrainCheckResult.Outcome.NO_MATCH
    }

    /** Closes the open check; [outcome] null closes it silently (a gate failed, another train took its place). */
    private fun close(outcome: WrongTrainCheckResult.Outcome?, why: WrongTrainCheckResult.Why? = null) {
        val closed = open ?: return
        open = null
        generation += 1
        loop?.cancel()
        loop = null
        if (outcome != null) {
            val now = clock.now()
            val seconds = when (outcome) {
                WrongTrainCheckResult.Outcome.WARNED -> closed.warned?.secondsAfter
                WrongTrainCheckResult.Outcome.WITH_TRAIN -> closed.firstMove?.let { maxOf(0, now.secondsSince(it).toInt()) } ?: 0
                else -> null
            }
            val result = WrongTrainCheckResult(
                outcome = outcome,
                source = closed.source,
                seconds = seconds,
                reason = if (outcome == WrongTrainCheckResult.Outcome.WARNED) closed.warned?.reason else null,
                why = if (outcome == WrongTrainCheckResult.Outcome.NO_MATCH || outcome == WrongTrainCheckResult.Outcome.STAYED) why else null,
            )
            _lastCheck.value = result
            if (store.firstCheck(closed.ride)) {
                Analytics.track(AnalyticsEvent.wrongTrainChecked(result.outcome.value, result.source.value, result.seconds))
            }
        } else {
            closedSilently += closed.ride
        }
        if (closed.ownsUpdates && !rideRuns() && !watchIsArmed && locationHeld?.invoke(closed.reader) != true) closed.reader.stopUpdates()
    }

    companion object {
        /** The app's check looks every 15 s. */
        const val LOOK_INTERVAL_MS = 15_000L

        /** An alerted train is checked from L − 30 min to L + 30 min. */
        const val OPEN_LEAD_SECONDS = 30 * 60.0
        const val STATION_TAIL_SECONDS = 30 * 60.0

        /** Once T is due to have left (L + 2 min), the check stays only while the last good fix is this close to O. */
        const val LEFT_AFTER_SECONDS = 2 * 60.0
        const val STATION_RADIUS = AutoRideRule.STATION_RADIUS

        /** The movement window from the first moving fix, and while the rule follows a train. */
        const val MOVING_SPAN_SECONDS = 3 * 60.0
        const val FOLLOWING_SPAN_SECONDS = 6 * 60.0

        /** The watch waits this long from the followed train's first moving fix before "On board?". */
        const val WATCH_WAITS_SECONDS = 3 * 60.0

        /** No good fix this long after T left: the updates are started again, at most this often. */
        const val PAUSED_AFTER_SECONDS = 30.0

        /** [consider] reads Schedule's alerted trains at most this often. */
        const val CONSIDER_EVERY_SECONDS = 30.0

        /** A warning ends 2 min after X's next stop, or 10 min after it was raised with no time. */
        const val EXPIRES_AFTER_STOP_SECONDS = 2 * 60.0
        const val EXPIRES_WITHOUT_TIME_SECONDS = 10 * 60.0
    }
}
