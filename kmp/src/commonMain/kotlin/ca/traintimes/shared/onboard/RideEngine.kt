package ca.traintimes.shared.onboard

import ca.traintimes.shared.alerts.IsoInstantSerializer
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.realtime.TrainPositionProviding
import ca.traintimes.shared.realtime.orNull
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where a ride is (Live-Spec, the six moments): the rows of the ride card, the Live Activity and the taps follow it. */
enum class RidePhase(val value: String) {
    /** Between two stations, your stop not next. */
    RIDING("riding"),

    /** Stopped at a station before yours, the origin included. */
    AT_STATION("atStation"),

    /** Your stop is the next one. */
    YOUR_STOP_NEXT("yourStopNext"),

    /** About a minute before your stop: the arriving tap (TT-173). */
    ARRIVING("arriving"),

    /** At your stop. */
    AT_YOUR_STOP("atYourStop"),
    ENDED("ended"),
}

/** What placed the train (Live-Spec): the phone, GO's train data, or the timetable. */
enum class RidePositionSource(val value: String) {
    PHONE("phone"),
    TRAIN_FEED("trainFeed"),
    TIMETABLE("timetable"),
}

enum class RideEndReason(val value: String) {
    /** End ride. */
    BY_RIDER("byRider"),

    /** 2 min after your stop (TT-223, D103). */
    ARRIVED("arrived"),

    /** 1 km off the line for 3 min. */
    LEFT_THE_LINE("leftTheLine"),

    /** The trip was cancelled. */
    CANCELLED("cancelled"),

    /** "Not on it" on a ride that started by itself, in its first 10 min (TT-243, D120). */
    NOT_ON_IT("notOnIt"),

    /** The ride that started by itself undid itself: the phone clearly did not go with the train ([AutoRideRule.undoVerdict]). */
    AUTO_UNDONE("autoUndone"),

    /** The wrong train warning (TT-250, D127): "Trains from …", or the warning ran out with no answer. */
    WRONG_TRAIN("wrongTrain"),
}

/** Where "Not on it" was tapped (TT-243, D120): the card, or the ride screen. */
enum class RideEndSurface(val value: String) {
    CARD("card"),
    RIDE("ride"),
}

/** Everything the ride's views show (TT-172 onward). */
data class RideState(
    val phase: RidePhase,
    /** The station the train is at; null between stations. */
    val currentStop: Station?,
    /** The first stop ahead; null at your stop. */
    val nextStop: Station?,
    /** Stops from the next one to yours, yours included; 0 at your stop. */
    val stopsLeft: Int,
    /** Whole minutes to your stop, rounded up; 0 there. */
    val minutesToYourStop: Int,
    /** When the train is expected at your stop: the timetable corrected by the measured offset, else by the feed's delay. */
    val expectedArrival: Instant,
    val source: RidePositionSource,
    /** When the phone or the train feed last placed the train; null before the first fix. */
    val lastUpdate: Instant?,
    val endReason: RideEndReason? = null,
)

/** What the ride's other parts react to: the arriving tap on a phase (TT-173), the Live card on an update (TT-174). */
sealed interface RideEvent {
    data class Phase(val phase: RidePhase) : RideEvent

    /** The state changed. */
    data class Update(val state: RideState) : RideEvent
}

/** A ride ended, for `ride_ended` (the app adds the ride screen's watch numbers). */
data class RideEnding(
    val ride: Ride,
    val reason: RideEndReason,
    /** How the ride started; null for a ride saved before it was kept. */
    val source: RideStartSource?,
    /** The train was at your stop; null when the ride ended before a launch's restore, with no state. */
    val atStop: Boolean?,
    val surface: RideEndSurface?,
)

/** The ride as kept on device while it lasts, to restore it at launch. The iPhone's `SavedRide`. */
@Serializable
data class SavedRide(
    val ride: Ride,
    @Serializable(with = IsoInstantSerializer::class) val startedAt: Instant,
    /** Seconds late, as last measured. */
    val offset: Double? = null,
    @Serializable(with = IsoInstantSerializer::class) val arrivedAt: Instant? = null,
    /** The timetable, not the phone or the feed, placed the arrival; a measured position takes it back. */
    val arrivalGuessed: Boolean? = null,
    val announcedArriving: Boolean? = null,
    @Serializable(with = IsoInstantSerializer::class) val lastUpdate: Instant? = null,
    /** How the ride started (TT-242); null in a ride saved before it was kept. */
    val startSource: RideStartSource? = null,
) {
    fun encoded(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decoded(text: String): SavedRide? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}

/** Where the ride is kept on device (`onboard.ride`): the app's preferences, [MemoryRideStore] in tests. */
interface RideStore {
    fun read(): SavedRide?

    fun write(saved: SavedRide)

    fun clear()
}

/** A [RideStore] in memory. */
class MemoryRideStore(var saved: SavedRide? = null) : RideStore {
    override fun read(): SavedRide? = saved

    override fun write(saved: SavedRide) {
        this.saved = saved
    }

    override fun clear() {
        saved = null
    }
}

/**
 * The On board ride engine (TT-171, Live-Spec "one position, two sources"), the iPhone's `RideEngine` rule for rule. A ride
 * starts for one trip, service date, origin and destination when the rider asks, or by itself on an alerted train the phone
 * left the station with ([AutoRideRule], TT-242, D120), which asks for nothing. A start the rider asked for asks for When In
 * Use location; nothing asks at launch (D60 rule 4 as revised by D116 and D120).
 *
 * Position, phone first: a fix about once a second, each placed along the trip's track. After 60 s with no fix, the train
 * feed's position, then the timetable corrected by the last measured offset or the feed's delay. Phases follow the
 * position: at a station within 200 m of it, your stop next once the last station before it is behind, and arriving once
 * your stop is a minute away. The ride ends with End ride, by itself 2 min after your stop (D103), 1 km off the line for
 * 3 min, or when the trip is cancelled. A ride that started by itself also ends with "Not on it" in its first 10 min, or by
 * itself, silently, when the phone clearly did not go with the train ([AutoRideRule.undoVerdict], TT-243, D120). It is saved
 * on device ([RideStore]) and restored at launch. No reading is kept past its use and none is uploaded.
 *
 * Call it from one thread, the app's main one. [tickIntervalMs] null runs no timer: tests call [update] and [refresh]
 * themselves. [store] null keeps no ride on device (previews and fixture runs). [reportsStationary]: the system sends a
 * stationary fix when the phone stops.
 */
class RideEngine(
    private val data: RideDataProviding?,
    private val location: LocationProviding,
    private val trains: TrainPositionProviding? = null,
    private val clock: AppClock,
    private val store: RideStore?,
    private val scope: CoroutineScope? = null,
    private val tickIntervalMs: Long? = 1000,
    private val reportsStationary: Boolean = true,
) {
    var ride: Ride? = null
        private set
    var plan: RidePlan? = null
        private set

    private val stateFlow = MutableStateFlow<RideState?>(null)

    /** The ride's state, as the screens read it. */
    val states: StateFlow<RideState?> = stateFlow.asStateFlow()
    var state: RideState?
        get() = stateFlow.value
        private set(value) {
            stateFlow.value = value
        }

    /**
     * When this ride started, and when the train reached your stop; both stay after the ride ends, until the next one
     * starts, so the arrival wish keeps its ride and its time while the sheet closes.
     */
    var startedAt: Instant? = null
        private set
    var arrivedAt: Instant? = null
        private set

    /**
     * The last ride that ended at your stop after the phone's own fix placed the train there (TT-234, D116): proof of where
     * the rider is, with no new reading, for Automatic direction. In memory only; the next ride clears it.
     */
    var arrival: RideArrival? = null
        private set

    /** How this ride started (TT-242, D120), saved with it; null for a ride saved before the app kept it. */
    var startSource: RideStartSource? = null
        private set

    /** Each fix as it comes, before the engine's own filter (TT-251, D127): the wrong train check reads the ride's fixes. */
    var fixTap: ((LocationFix) -> Unit)? = null

    /**
     * Asked before the ride ends as left the line (TT-251, D127): true while the wrong train warning shows for this ride or
     * the check follows another train on it. The other endings are never held.
     */
    var holdsEnding: ((RideEndReason) -> Boolean)? = null

    /** Every ending, for `ride_ended`. */
    var onEnded: ((RideEnding) -> Unit)? = null

    /**
     * Not on it, the undo by itself and the wrong train's ending decline the train for today (`DetectionStore.silence` on the
     * iPhone), so nothing asks about it again. Not called without a [store].
     */
    var decline: ((TripKey) -> Unit)? = null

    private val eventFlow = MutableSharedFlow<RideEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The ride's events, from the moment a collector subscribes. */
    val events: SharedFlow<RideEvent> = eventFlow.asSharedFlow()

    /** The location this ride reads when it is not [location]: the automatic ride's watch's own for a start with the app closed. */
    private var rideLocation: LocationProviding? = null
    private var saved: SavedRide? = null
    private var status = RideStatus.NONE
    private var fix: MeasuredPosition? = null
    private var feedPosition: MeasuredPosition? = null
    private var tracksLocation = false
    private var locationStartedAt = Instant.DISTANT_PAST
    private var offLineSince: Instant? = null

    /**
     * Progress as a rank: 2i at stop i, 2i + 1 between stops i and i + 1. [measuredRank] is the furthest the phone or the
     * feed placed the train, so a noisy fix never moves it back; a measured position does take back the timetable's guess.
     */
    private var rank = 0
    private var measuredRank = 0

    /** The furthest along the track the phone or the feed placed the train (TT-220). */
    private var measuredAlong = Double.NEGATIVE_INFINITY

    /** The undo by itself's rule (TT-243, D120), in the first 10 min of a ride that started by itself; null otherwise. */
    private var undoRule: AutoRideRule? = null

    /** The phone's own fix placed the train at your stop in this ride: what makes its end there a proof ([arrival]). */
    private var phoneReachedYourStop = false

    /** The last phase sent as [RideEvent.Phase]. */
    private var announcedPhase: RidePhase? = null
    private var loop: Job? = null

    /** A start is awaiting its plan: another one returns false, so the automatic start and the rider's Yes never both begin. */
    private var isStarting = false

    /** A ride can start: the app has the GO feed's trips (fixture runs have none). */
    val canStart: Boolean get() = data != null

    /** The stops a ride on that train would have, without starting it (the departure card keeps the ride's stop count). */
    suspend fun plan(ride: Ride): RidePlan? = orNull { data?.ridePlan(ride) }

    /** The rider has not answered the When In Use prompt yet: the first "I'm on board" shows the app's sheet first. */
    val asksForLocation: Boolean get() = location.canAsk

    /** The engine's clock, which the ride's countdowns are read against. */
    val now: Instant get() = clock.now()

    /** A ride runs, or one is saved on device and not restored yet (TT-234, D116): Automatic direction does not look. */
    val holdsRide: Boolean
        get() {
            val current = state
            if (current != null && current.phase != RidePhase.ENDED) return true
            return store?.read() != null
        }

    /** The ride, or before a launch's restore the one saved on device (TT-250, D127). */
    val rideOrSaved: Ride? get() = ride ?: store?.read()?.ride

    // Start, restore, end

    /**
     * Starts a ride. One the rider asked for ([asks]) asks for When In Use location here; without it the ride runs on the
     * timetable. An automatic start ([asks] false) never asks. [rideLocation]: the automatic ride's watch's own reader, for
     * a start with the app closed; the ride keeps it until the next launch's restore. False when the trip does not run that
     * day between those stations, or while another start awaits its plan.
     */
    suspend fun start(
        ride: Ride,
        source: RideStartSource = RideStartSource.ON_BOARD,
        asks: Boolean = true,
        rideLocation: LocationProviding? = null,
    ): Boolean {
        if (isStarting) return false
        isStarting = true
        try {
            val data = data ?: return false
            val plan = orNull { data.ridePlan(ride) }
            if (plan == null || plan.stops.size < 2) return false
            val reader = rideLocation ?: location
            val allowed = if (asks) reader.requestWhenInUse() else reader.isAuthorized
            val status = data.rideStatus(ride)
            stopTracking()
            this.rideLocation = rideLocation
            begin(ride, plan, SavedRide(ride, clock.now(), startSource = source), status, allowed)
            return true
        } finally {
            isStarting = false
        }
    }

    /** Picks up the ride saved on device, at launch. Never asks for location: a saved ride was allowed when it started. */
    suspend fun restore() {
        if (ride != null) return
        val saved = store?.read() ?: return
        val data = data
        val plan = data?.let { orNull { it.ridePlan(saved.ride) } }
        if (data == null || plan == null || plan.stops.size < 2) {
            store.clear()
            return
        }
        val status = data.rideStatus(saved.ride)
        // End ride while the plan and status loaded removed the saved ride.
        if (ride != null || store.read() == null) return
        // The app's own location again, also for a ride that started on the watch's with the app closed (TT-243).
        rideLocation = null
        // A ride 2 min past your stop is over: it ends at once on the timetable, and location does not start again.
        val offset = status.delay ?: saved.offset ?: 0.0
        val reachedAt = saved.arrivedAt ?: plan.stops.last().arrival.plusSeconds(offset)
        val isOver = clock.now().secondsSince(reachedAt) >= END_AFTER_ARRIVAL_SECONDS
        begin(saved.ride, plan, saved, status, location.isAuthorized && !isOver)
    }

    /** End ride. Before a launch's restore has finished there is no state yet: the saved ride goes, so it does not come back. */
    fun end() {
        if (state == null) {
            store?.clear()
            return
        }
        end(RideEndReason.BY_RIDER)
    }

    /** The location the running ride reads. */
    private val reader: LocationProviding get() = rideLocation ?: location

    /** When "Not on it" stops showing (TT-243, D120): 10 min after a start by itself; null for any other ride or once it ended. */
    val autoUndoUntil: Instant?
        get() {
            val startedAt = startedAt ?: return null
            val current = state ?: return null
            if (startSource != RideStartSource.AUTO || current.phase == RidePhase.ENDED) return null
            return startedAt.plusSeconds(UNDO_WINDOW_SECONDS)
        }

    private fun begin(ride: Ride, plan: RidePlan, saved: SavedRide, status: RideStatus, tracksLocation: Boolean) {
        this.ride = ride
        this.plan = plan
        this.saved = saved
        this.status = status
        state = null
        startedAt = saved.startedAt
        startSource = saved.startSource
        arrivedAt = saved.arrivedAt
        fix = null
        feedPosition = null
        offLineSince = null
        rank = 0
        measuredRank = 0
        measuredAlong = Double.NEGATIVE_INFINITY
        phoneReachedYourStop = false
        // A new ride: the last one's proof no longer says where the rider is.
        arrival = null
        announcedPhase = null
        // The undo by itself watches the first 10 min of a ride that started by itself (TT-243, D120).
        undoRule = if (saved.startSource == RideStartSource.AUTO && clock.now() < saved.startedAt.plusSeconds(UNDO_WINDOW_SECONDS)) {
            AutoRideRule.of(plan, ride.originId, armedLate = false, reportsStationary = reportsStationary)
        } else {
            null
        }
        // Without a track a fix cannot place the train, so the phone is not used.
        this.tracksLocation = tracksLocation && plan.track != null
        locationStartedAt = clock.now()
        if (this.tracksLocation) reader.startUpdates { receive(it) }
        save()
        update()
        if (state?.phase == RidePhase.ENDED) return
        startLoop()
    }

    /**
     * Ends the ride for [reason]; End ride is [end]. [surface]: where Not on it was tapped. Before a launch's restore has
     * finished there is no state yet: the saved ride is read for how it started, the ending is reported and the saved ride
     * goes. Not on it, the undo by itself and the wrong train's ending decline the train for today. Returns the ride it
     * ended, null when none ran.
     */
    fun end(reason: RideEndReason, surface: RideEndSurface? = null): Ride? {
        val current = state
        if (current == null) {
            val saved = store?.read() ?: return null
            onEnded?.invoke(RideEnding(saved.ride, reason, saved.startSource, atStop = null, surface = surface))
            store.clear()
            declineIfUndone(saved.ride, reason)
            return saved.ride
        }
        if (current.phase == RidePhase.ENDED) return null
        stopTracking()
        val atStop = current.phase == RidePhase.AT_YOUR_STOP
        val ended = current.copy(phase = RidePhase.ENDED, endReason = reason)
        state = ended
        val ride = ride
        // Ended at your stop after the phone's own fix placed the train at it: Automatic direction's proof (TT-234, D116).
        if (atStop && phoneReachedYourStop && ride != null) arrival = RideArrival(ride.destinationId, clock.now())
        if (ride != null) onEnded?.invoke(RideEnding(ride, reason, startSource, atStop, surface))
        store?.clear()
        saved = null
        undoRule = null
        if (ride != null) declineIfUndone(ride, reason)
        emit(RideEvent.Phase(RidePhase.ENDED))
        emit(RideEvent.Update(ended))
        return ride
    }

    /** Not on it, the undo by itself and the wrong train's ending (TT-250, D127): the train is declined for today. */
    private fun declineIfUndone(ride: Ride, reason: RideEndReason) {
        if (reason != RideEndReason.NOT_ON_IT && reason != RideEndReason.AUTO_UNDONE && reason != RideEndReason.WRONG_TRAIN) return
        if (store == null) return
        decline?.invoke(ride.tripKey)
    }

    private fun stopTracking() {
        loop?.cancel()
        loop = null
        if (tracksLocation) reader.stopUpdates()
        tracksLocation = false
    }

    private fun startLoop() {
        val interval = tickIntervalMs ?: return
        val scope = scope ?: return
        loop = scope.launch {
            var ticks = 0
            while (isActive) {
                // The live status every 15 s; the timer itself moves the countdown and the timetable position.
                if (ticks % 15 == 0) refresh()
                update()
                ticks += 1
                delay(interval)
            }
        }
    }

    // Inputs

    /**
     * A fix from the phone, placed at the time the system measured it. A fix more than 1 km off the line does not place the
     * train and starts the off-the-line count, from the scheduled departure on. A fix older than 60 s says nothing about now.
     */
    fun receive(fix: LocationFix) {
        fixTap?.invoke(fix)
        // The undo by itself counts only good fixes, by its own rule (TT-243).
        if (state?.phase != RidePhase.ENDED) undoRule?.observe(fix, clock.now())
        val plan = plan ?: return
        val track = plan.track ?: return
        if (state?.phase == RidePhase.ENDED || fix.age >= FIX_TIMEOUT_SECONDS) return
        if (fix.horizontalAccuracy < 0 || fix.horizontalAccuracy > WORST_ACCURACY) return
        val now = clock.now()
        val projection = track.shape.project(fix.coordinate)
        if (projection.off > OFF_LINE_DISTANCE) {
            if (now >= plan.stops[0].departure) offLineSince = offLineSince ?: now
        } else {
            offLineSince = null
            this.fix = MeasuredPosition(projection.along, now.plusSeconds(-fix.age), fix.isStationary)
        }
        update()
    }

    /** The trip's live status and the train feed's position, which places the train while the phone has no fix. */
    suspend fun refresh() {
        val ride = ride ?: return
        val data = data ?: return
        if (state?.phase == RidePhase.ENDED) return
        val status = data.rideStatus(ride)
        val position = trains?.let { orNull { it.position(ride.tripKey) } }
        if (this.ride != ride || state?.phase == RidePhase.ENDED) return
        this.status = status
        if (position != null) undoRule?.observe(position, clock.now())
        val track = plan?.track
        if (position != null && track != null) {
            val projection = track.shape.project(position.coordinate)
            feedPosition = if (projection.off <= OFF_LINE_DISTANCE) MeasuredPosition(projection.along, position.reportedAt, false) else null
        }
        update()
    }

    // The rules

    /** Works out the position, the phase and the countdown at the clock's time, and ends the ride when a rule says so. */
    fun update() {
        val plan = plan ?: return
        var saved = saved ?: return
        if (state?.phase == RidePhase.ENDED) return
        val now = clock.now()
        val last = plan.stops.size - 1

        val source = source(now)
        val measured = when (source) {
            RidePositionSource.PHONE -> fix
            RidePositionSource.TRAIN_FEED -> feedPosition
            RidePositionSource.TIMETABLE -> null
        }
        // Until the phone's first fix the timetable only fills the card in: it moves nothing for good, makes no arrival,
        // and sends no phase.
        val isProvisional = source == RidePositionSource.PHONE && measured == null
        val shown: Int
        val track = plan.track
        if (measured != null && track != null) {
            // Never behind the furthest point measured: a placement well behind it is old and is left out, a little behind
            // counts as that point (TT-220).
            val isBehind = measured.along < measuredAlong - BEHIND_TOLERANCE
            val along = max(measured.along, measuredAlong)
            val placed = rank(along, track.stopDistances)
            // The phone's own fix, not the train feed or the timetable, is at your stop: the ride's proof (TT-234, D116).
            if (source == RidePositionSource.PHONE && rank(measured.along, track.stopDistances) >= 2 * last) {
                phoneReachedYourStop = true
            }
            // Once the train was measured at your stop the offset stays what it was on arrival.
            if (!isBehind && placed >= measuredRank && (saved.arrivedAt == null || saved.arrivalGuessed == true)) {
                measuredRank = placed
                measuredAlong = along
                // A stationary fix stands for now, since the system sends nothing more while the train does not move.
                val time = if (measured.isStationary) now else measured.at
                saved = saved.copy(offset = offset(placed, along, time, now, plan))
                // Measured at your stop: an arrival the timetable placed is now the train's, and the offset stays.
                if (placed >= 2 * last && saved.arrivalGuessed == true) saved = saved.copy(arrivalGuessed = null)
            }
            // The phone and the feed correct the timetable, back too: an arrival it guessed is taken back.
            rank = measuredRank
            if (rank < 2 * last && saved.arrivalGuessed == true) saved = saved.copy(arrivedAt = null, arrivalGuessed = null)
            if (!isBehind) saved = saved.copy(lastUpdate = measured.at)
            shown = rank
        } else {
            val offset = status.delay ?: saved.offset ?: 0.0
            shown = maxOf(rank, measuredRank, rank(now.plusSeconds(-offset), plan.stops))
            if (!isProvisional) rank = shown
        }

        val offset = (if (measured != null) saved.offset else null) ?: status.delay ?: saved.offset ?: 0.0
        val expectedArrival = plan.stops[last].arrival.plusSeconds(offset)
        if (shown >= 2 * last && saved.arrivedAt == null && !isProvisional) {
            saved = if (measured == null) {
                // The timetable places the arrival at its expected time, never before the ride started, so a ride restored
                // long after ends at once.
                saved.copy(arrivedAt = maxOf(saved.startedAt, minOf(now, expectedArrival)), arrivalGuessed = true)
            } else {
                saved.copy(arrivedAt = now)
            }
        }

        val index = if (saved.arrivedAt != null) last else min(shown / 2, last)
        val isAtStop = saved.arrivedAt != null || shown % 2 == 0
        val phase = when {
            index == last -> RidePhase.AT_YOUR_STOP
            isAtStop -> RidePhase.AT_STATION
            index + 1 == last -> {
                val isClose = !isProvisional && expectedArrival.secondsSince(now) <= ARRIVING_LEAD_SECONDS
                if (isClose || state?.phase == RidePhase.ARRIVING) RidePhase.ARRIVING else RidePhase.YOUR_STOP_NEXT
            }
            else -> RidePhase.RIDING
        }
        // The arriving tap comes once a ride (D60), also when a correction brings the train back before it.
        val announces = !isProvisional && phase != announcedPhase &&
            !(phase == RidePhase.ARRIVING && saved.announcedArriving == true)
        if (announces && phase == RidePhase.ARRIVING) saved = saved.copy(announcedArriving = true)

        val before = this.saved
        if (saved != before) {
            // Kept on device when the arrival, the arriving tap or the offset moves; not on every fix.
            val offsetMoved = abs((saved.offset ?: 0.0) - (before?.offset ?: 0.0)) >= 30 || (saved.offset == null) != (before?.offset == null)
            this.saved = saved
            if (offsetMoved || saved.arrivedAt != before?.arrivedAt || saved.announcedArriving != before?.announcedArriving) save()
        }

        val current = RideState(
            phase = phase,
            currentStop = if (isAtStop) plan.stops[index].station else null,
            nextStop = if (index < last) plan.stops[index + 1].station else null,
            stopsLeft = last - index,
            minutesToYourStop = if (phase == RidePhase.AT_YOUR_STOP) 0 else max(0, ceil(expectedArrival.secondsSince(now) / 60).toInt()),
            expectedArrival = expectedArrival,
            source = source,
            lastUpdate = saved.lastUpdate,
        )

        arrivedAt = saved.arrivedAt
        val offLine = offLineSince
        val reached = saved.arrivedAt
        val ending = when {
            status.isCancelled -> RideEndReason.CANCELLED
            offLine != null && now.secondsSince(offLine) >= OFF_LINE_DURATION_SECONDS &&
                holdsEnding?.invoke(RideEndReason.LEFT_THE_LINE) != true -> RideEndReason.LEFT_THE_LINE
            reached != null && now.secondsSince(reached) >= END_AFTER_ARRIVAL_SECONDS -> RideEndReason.ARRIVED
            isUndone(now, saved.startedAt) -> RideEndReason.AUTO_UNDONE
            else -> null
        }
        if (ending != null) {
            state = current
            end(ending)
            return
        }
        val changed = current != state
        if (changed) state = current
        if (announces) {
            announcedPhase = phase
            emit(RideEvent.Phase(phase))
        }
        if (changed) emit(RideEvent.Update(current))
    }

    /** The undo by itself (TT-243, D120): in the first 10 min of a ride that started by itself, the phone did not go with the train. */
    private fun isUndone(now: Instant, startedAt: Instant): Boolean {
        val rule = undoRule ?: return false
        if (now >= startedAt.plusSeconds(UNDO_WINDOW_SECONDS)) {
            undoRule = null
            return false
        }
        return rule.undoVerdict(now) != AutoRideRule.Undo.KEEPS
    }

    /**
     * The phone while it has a fix less than 60 s old (or a stationary one, which the system does not repeat), and for the
     * first 60 s of the ride while the first fix comes; then the train feed while its position is fresh; then the timetable.
     * A held stationary fix gives way to the feed once the feed places the train further on (TT-220).
     */
    private fun source(now: Instant): RidePositionSource {
        val freshFeed = feedPosition?.takeIf { now.secondsSince(it.at) < FEED_TIMEOUT_SECONDS }
        if (tracksLocation) {
            val fix = fix
            if (fix != null) {
                val age = now.secondsSince(fix.at)
                if (age < FIX_TIMEOUT_SECONDS) return RidePositionSource.PHONE
                if (fix.isStationary && age < STATIONARY_TIMEOUT_SECONDS) {
                    if (freshFeed != null && freshFeed.along > fix.along + BEHIND_TOLERANCE) return RidePositionSource.TRAIN_FEED
                    return RidePositionSource.PHONE
                }
            } else if (now.secondsSince(locationStartedAt) < FIX_TIMEOUT_SECONDS) {
                return RidePositionSource.PHONE
            }
        }
        if (freshFeed != null) return RidePositionSource.TRAIN_FEED
        return RidePositionSource.TIMETABLE
    }

    private fun emit(event: RideEvent) {
        eventFlow.tryEmit(event)
    }

    private fun save() {
        saved?.let { store?.write(it) }
    }

    /** A placing of the train along its track, and when it was made. */
    private class MeasuredPosition(val along: Double, val at: Instant, val isStationary: Boolean)

    companion object {
        const val FIX_TIMEOUT_SECONDS = 60.0

        /** A stationary fix holds this long, since the system sends nothing while the phone does not move. */
        const val STATIONARY_TIMEOUT_SECONDS = 10 * 60.0
        const val FEED_TIMEOUT_SECONDS = 90.0

        /** A train this close to a station is at it: a GO train and its platform are about 300 m long. */
        const val STATION_RADIUS = 200.0

        /** The timetable has no dwell times, so a train placed by it is at a station this long either side of its time. */
        const val TIMETABLE_DWELL_SECONDS = 30.0
        const val ARRIVING_LEAD_SECONDS = 60.0

        /** The ride ends this long after your stop, and the ride screen closes itself (TT-223, D103). */
        const val END_AFTER_ARRIVAL_SECONDS = 2 * 60.0
        const val OFF_LINE_DISTANCE = 1000.0
        const val OFF_LINE_DURATION_SECONDS = 3 * 60.0

        /** A fix less precise than this does not place the train (Precise Location off gives 1 to 20 km). */
        const val WORST_ACCURACY = 200.0

        /** A placement this far behind the furthest one measured does not move the train back (TT-220). */
        const val BEHIND_TOLERANCE = 500.0
        const val STORAGE_KEY = "onboard.ride"

        /** "Not on it" shows, and the ride may undo itself, this long after a start by itself (TT-243, D120). */
        const val UNDO_WINDOW_SECONDS = 10 * 60.0

        /**
         * The rank of a train [along] metres down the track: at the nearest stop within 200 m, else between the stops either
         * side; before the origin it waits at it, past your stop it is there.
         */
        fun rank(along: Double, stops: List<Double>): Int {
            if (stops.isEmpty()) return 0
            val last = stops.size - 1
            val nearest = stops.indices.minBy { abs(stops[it] - along) }
            if (abs(stops[nearest] - along) <= STATION_RADIUS) return 2 * nearest
            if (along <= stops[0]) return 0
            if (along >= stops[last]) return 2 * last
            val before = stops.indexOfLast { it < along }.coerceAtLeast(0)
            return 2 * before + 1
        }

        /**
         * The rank the timetable gives at [time] (the clock less the offset): at a station from [TIMETABLE_DWELL_SECONDS]
         * before its time to as long after, at the origin until it leaves, at your stop from its time on.
         */
        fun rank(time: Instant, stops: List<RidePlan.Stop>): Int {
            val last = stops.size - 1
            if (time >= stops[last].arrival) return 2 * last
            for (index in 0 until last) {
                val opens = if (index == 0) Instant.DISTANT_PAST else stops[index].arrival.plusSeconds(-TIMETABLE_DWELL_SECONDS)
                val closes = stops[index].departure.plusSeconds(if (index == 0) 0.0 else TIMETABLE_DWELL_SECONDS)
                if (time < opens) return 2 * index - 1
                if (time <= closes) return 2 * index
            }
            return 2 * last - 1
        }

        /**
         * How late the train is, from where it was placed: at a station it is late only once it is still there after its
         * departure time (GO trains never leave early); between stations, against the timetable's time for that point.
         */
        fun offset(rank: Int, along: Double, time: Instant, now: Instant, plan: RidePlan): Double? {
            val distances = plan.track?.stopDistances ?: return null
            val index = rank / 2
            if (rank % 2 != 1 || index + 1 >= plan.stops.size) {
                return max(0.0, now.secondsSince(plan.stops[min(index, plan.stops.size - 1)].departure))
            }
            val from = plan.stops[index]
            val to = plan.stops[index + 1]
            val span = distances[index + 1] - distances[index]
            val fraction = if (span > 0) ((along - distances[index]) / span).coerceIn(0.0, 1.0) else 0.0
            val scheduled = from.departure.plusSeconds(to.arrival.secondsSince(from.departure) * fraction)
            return time.secondsSince(scheduled)
        }
    }
}
