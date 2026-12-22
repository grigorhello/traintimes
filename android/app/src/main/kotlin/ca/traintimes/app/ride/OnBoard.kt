package ca.traintimes.app.ride

import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.autoride.AutoRideDepartureReading
import ca.traintimes.app.autoride.AutoRideStore
import ca.traintimes.app.autoride.AutoRideWatch
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.NoHaptics
import ca.traintimes.app.design.play
import ca.traintimes.app.wrongtrain.WrongTrain
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.onboard.ArrivalWish
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.AutoRideDemo
import ca.traintimes.shared.onboard.DemoAutoRide
import ca.traintimes.shared.onboard.DemoAutoRideLocation
import ca.traintimes.shared.onboard.DemoDeparture
import ca.traintimes.shared.onboard.DemoRide
import ca.traintimes.shared.onboard.DemoTrainPositions
import ca.traintimes.shared.onboard.NoTrainPositions
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RideCardContent
import ca.traintimes.shared.onboard.RideDetails
import ca.traintimes.shared.onboard.RideEndReason
import ca.traintimes.shared.onboard.RideEndSurface
import ca.traintimes.shared.onboard.RideEnding
import ca.traintimes.shared.onboard.RideEngine
import ca.traintimes.shared.onboard.RideEvent
import ca.traintimes.shared.onboard.RidePhase
import ca.traintimes.shared.onboard.RidePlan
import ca.traintimes.shared.onboard.RideStartSource
import ca.traintimes.shared.onboard.RideState
import ca.traintimes.shared.onboard.RideStrip
import ca.traintimes.shared.onboard.WrongTrainDisplay
import ca.traintimes.shared.onboard.WrongTrainSurface
import ca.traintimes.shared.onboard.WrongTrainWarning
import ca.traintimes.shared.onboard.handOffClock
import kotlin.random.Random
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The ride's card in the notification shade and its one arriving notification (D164 (k), TT-314): [RideNotifications] on
 * the phone, a fake in tests.
 */
interface RideCardSurface {
    /** Posts or updates the ride's card. */
    fun show(key: TripKey, content: RideCardContent)

    /** "Your stop is next", a minute before your stop, when the app is not on screen (the iPhone's arriving nudge, D93). */
    fun yourStopIsNext(key: TripKey)

    /** The ride ended: its card and its notification go. */
    fun end()
}

/**
 * The ride as the screens read it (the iPhone's `OnBoard`, TT-172, D63; TT-314 on Android): the app's ride engine, or a
 * demo ride's (Settings › Testing › Demo ride) while one plays. It starts a ride ("I'm on board", the departure card's
 * Yes), ends it (End ride, Done), publishes [active] each second while one runs, keeps the ride's card current, plays the
 * ride's feels while its screen shows (D106: a stop passing ticks 320 ms after, your stop becoming next taps once a ride;
 * arriving and your stop play the arriving feels with the app on screen, else the one notification), picks the arrival
 * wish 5 s after your stop (D103), and sends `ride_started`, `ride_ended` and the wish's events. A ride that ended late
 * goes to [lateRides] (D155). One per app.
 */
class OnBoard(
    /** The app's engine; null where no ride can start (fixture runs, screenshots). */
    private val app: RideEngine?,
    /** The real clock: the demo's runs from it. */
    private val clock: AppClock,
    private val scope: CoroutineScope,
    /** The ride's feels; the activity sets Android's when it is made. */
    var haptics: HapticPlaying = NoHaptics,
    val lateRides: LateRides = LateRides(null, clock),
    private val card: RideCardSurface? = null,
    /** The last wish shown, so the next ride's is another; null keeps nothing (tests). */
    private val preferences: SharedPreferences? = null,
    /** The card's words for a wish (the app's resources). */
    private val wishText: (ArrivalWish) -> String = { it.id },
    private val formatter: () -> TimeFormatter = { TimeFormatter(TimeFormat.TWELVE_HOUR) },
    /** Asks for notifications after a ride the rider started, for the arriving notification (the alert rules' ask). */
    private val askNotifications: suspend () -> Unit = {},
    /** A real ride ended: the rating prompt's ride moment. */
    private val rideEndedForRating: (RideEnding, Instant?, Instant?) -> Unit = { _, _, _ -> },
    /** The app is on screen: feels play and the wish counts as seen only then (D95, D154). */
    private val onScreen: () -> Boolean = { Analytics.isOnScreen },
    private val wishIndex: (Int) -> Int = { Random.nextInt(it.coerceAtLeast(1)) },
    /** The tick that keeps [active] current; null in tests, which call [refresh]. */
    private val tickMs: Long? = 1_000,
    /** Settings › Testing › Arrives late: the demo ride runs late enough for the money back strip. */
    private val demoLate: () -> Boolean = { false },
    /** Ride starts by itself's store (TT-316, D177): Not on it's count and the one-time strip; null in tests that have none. */
    private val autoRideStore: AutoRideStore? = null,
    /** The wrong train warning (TT-317, D127): the ride screen and the strip show it, End ride answers it. */
    val wrongTrain: WrongTrain? = null,
    /** Settings › Testing › Demo ride › Wrong train: the demo leaves Union at 5:13 PM and warns 10 s in. */
    private val demoWrongTrain: () -> Boolean = { false },
    private val wrongTrainDelayMs: Long = DemoRide.WRONG_TRAIN_DELAY_MS,
) {
    /** A ride that runs, at [now] on its engine's clock. */
    data class Active(
        val ride: Ride,
        val route: Route,
        val plan: RidePlan,
        val state: RideState,
        val now: Instant,
        val isDemo: Boolean,
        /** The arrival wish once it is due, 5 s after your stop. */
        val wish: ArrivalWish?,
        /** When Not on it stops showing: 10 min after a start by itself (TT-243, D120); null for any other ride. */
        val undoUntil: Instant? = null,
        /** The wrong train warning about this ride, in the hero's place (TT-317). */
        val wrongTrain: WrongTrainWarning? = null,
    ) {
        val key: TripKey get() = ride.tripKey

        /** The ride started by itself and its first 10 min run: End ride is Not on it. */
        val isUndoable: Boolean get() = undoUntil?.let { now < it } == true

        fun details(formatter: TimeFormatter): RideDetails? = RideDetails.of(plan, state, now, formatter, wish, isUndoable)
            ?.let { details -> wrongTrain?.let { details.copy(wrongTrain = WrongTrainDisplay.of(it, formatter)) } ?: details }

        fun strip(formatter: TimeFormatter): RideStrip? = RideStrip.of(plan, state, now, formatter)
    }

    private val _active = MutableStateFlow<Active?>(null)
    val active: StateFlow<Active?> = _active.asStateFlow()

    /** Bumped when a ride should open over Schedule by itself: Settings' Demo ride, or the departure card's Yes. */
    private val _openRequest = MutableStateFlow(0)
    val openRequest: StateFlow<Int> = _openRequest.asStateFlow()

    private var engine: RideEngine? = null
    private var isDemo = false
    private var route: Route? = null
    private var following: Job? = null

    /** The ride screen's watch (D106): opens, opens by itself and the seconds it showed with the app on screen. */
    private var opens = 0
    private var autoOpens = 0
    private var watchedSeconds = 0.0
    private var watchingSince: Instant? = null

    /** What the screen last showed, for the stop and your-stop feels; reset when the screen opens. */
    private var lastPassed: Int? = null
    private var tappedYourStop = false

    private var wish: WishSession? = null

    /** A ride can start on the app's engine (the GO feed's trips; none in fixture runs). */
    val canStart: Boolean get() = app?.canStart == true

    /** The wrong train warning, with or without a ride: Schedule's strip slot shows it first (TT-317). */
    val wrongTrainWarning: StateFlow<WrongTrainWarning?> = wrongTrain?.warnings ?: MutableStateFlow(null)

    /** The demo's warning, 10 s into a Wrong train demo ride. */
    private var demoWarning: Job? = null

    init {
        // The ride screen shows the warning in the hero's place as soon as it is raised, and the hero again once it goes.
        if (wrongTrain != null) scope.launch { wrongTrain.warnings.collect { refresh() } }
    }

    /** The first "I'm on board" shows the app's sheet first, then Android's location prompt (D60, D164). */
    val asksForLocation: Boolean get() = app?.asksForLocation == true

    /** The running ride's train, on any engine. */
    fun isRiding(key: TripKey): Boolean = _active.value?.key == key

    // Start, restore, end

    /**
     * "I'm on board" or the departure card's Yes: the app's engine starts the ride on [route] (asking for location), then
     * notifications are asked for if they never were. A demo ride stops. False when it did not start.
     */
    suspend fun start(key: TripKey, route: Route, source: RideStartSource = RideStartSource.ON_BOARD): Boolean {
        val engine = app ?: return false
        val ride = Ride(key, route.from.id, route.to.id)
        if (!engine.start(ride, source)) return false
        stopDemo()
        follow(engine, isDemo = false, route)
        sendStarted(source, engine.plan, demo = false)
        askNotifications()
        return true
    }

    /** At launch: the ride saved on device runs on. */
    suspend fun restore() {
        val engine = app ?: return
        if (this.engine != null) return
        engine.restore()
        val ride = engine.ride ?: return
        if (engine.state?.phase == RidePhase.ENDED) return
        follow(engine, isDemo = false, routeOf(ride))
    }

    /**
     * Settings › Testing › Demo ride: Union to Clarkson from 5:32 PM at 6× on its own engine and clock, and it opens over
     * Schedule. Late with Arrives late (D155). A running real ride stays on its engine meanwhile.
     */
    suspend fun playDemo() {
        stopDemo()
        val late = demoLate()
        val wrong = demoWrongTrain()
        val realStart = clock.now()
        val demoClock = DemoRide.clock(realStart, late && !wrong, clock, wrongTrain = wrong)
        val day = ServiceDay.calendarDayContaining(realStart)
        val engine = DemoRide.engine(
            day, demoClock, scope,
            tickIntervalMs = tickMs,
            fixIntervalMs = tickMs,
            lateBySeconds = if (late && !wrong) DemoRide.LATE_BY_SECONDS else 0.0,
        )
        if (!engine.start(DemoRide.ride(day), RideStartSource.ON_BOARD, asks = false)) return
        follow(engine, isDemo = true, DemoRide.route)
        sendStarted(RideStartSource.ON_BOARD, engine.plan, demo = true)
        _openRequest.value += 1
        if (wrong) warnDemo(engine)
    }

    /** The Wrong train demo (TT-317, D127): 10 s in, the demo ride is on the wrong train, raised at its 6×. */
    private fun warnDemo(engine: RideEngine) {
        val wrongTrain = wrongTrain ?: return
        demoWarning?.cancel()
        demoWarning = scope.launch {
            delay(wrongTrainDelayMs)
            val ride = engine.ride ?: return@launch
            if (this@OnBoard.engine !== engine || engine.state?.phase == RidePhase.ENDED) return@launch
            wrongTrain.raise(DemoRide.wrongTrainWarning(ride), engine.now, DemoRide.SPEED)
        }
    }

    /** [start] in OnBoard's own scope (a tap's), then [then] with whether it started. */
    fun launchStart(key: TripKey, route: Route, source: RideStartSource = RideStartSource.ON_BOARD, then: (Boolean) -> Unit = {}) {
        scope.launch { then(start(key, route, source)) }
    }

    /** [playDemo] in OnBoard's own scope (Settings › Testing's Play). */
    fun launchDemo() {
        scope.launch { playDemo() }
    }

    /** End ride, or Done at your stop; a wrong train warning about this ride is answered first. */
    fun end() {
        val engine = engine ?: app ?: return
        wrongTrain?.endedByRider(engine.rideOrSaved)
        engine.end()
    }

    // The wrong train warning (TT-317, D127)

    /**
     * "Trains from …" and the warning's expiry end [ride] as `wrong_train` (declined today, the sheet closes): the followed
     * engine's, the demo's included, or the app's saved one before its restore. False when no such ride runs.
     */
    fun endWrongTrain(ride: Ride): Boolean {
        val followed = engine
        if (followed != null && followed.ride == ride && followed.state?.phase != RidePhase.ENDED) {
            return followed.end(RideEndReason.WRONG_TRAIN) != null
        }
        val app = app ?: return false
        if (app.rideOrSaved != ride) return false
        return app.end(RideEndReason.WRONG_TRAIN) != null
    }

    /** "I’m fine" on Schedule's strip or the ride screen: Tap, then the warning goes. */
    fun wrongTrainFine(surface: WrongTrainSurface = WrongTrainSurface.SCHEDULE) {
        haptics.play(HapticMoment.UNDO)
        wrongTrain?.fine(surface)
    }

    /** "Trains from …" on Schedule's strip or the ride screen: Tap, the ride ends and Schedule turns to the way back. */
    fun wrongTrainTrains(surface: WrongTrainSurface = WrongTrainSurface.SCHEDULE) {
        haptics.play(HapticMoment.UNDO)
        wrongTrain?.trains(surface)
    }

    /** A demo ride plays: the app's automatic ride does not arm meanwhile. */
    val playsDemo: Boolean get() = isDemo

    // The automatic ride (TT-316, D177)

    /** The app's watch started [ride] by itself on the app's engine: followed here, no `ride_started` (the watch sent it). */
    fun adoptAutoRide(ride: Ride, route: Route) {
        val engine = app ?: return
        if (engine.ride != ride || engine.state?.phase == RidePhase.ENDED) return
        stopDemo()
        follow(engine, isDemo = false, route)
    }

    /**
     * Not on it (its Tap played): the ride that started by itself ends and its train is declined today (the engine's
     * decline). Two within 14 days turn Ride starts by itself off; the demo's never count, and decline its train only here.
     */
    fun notOnIt(surface: RideEndSurface = RideEndSurface.RIDE) {
        val engine = engine ?: return
        val demo = isDemo
        val ride = engine.end(RideEndReason.NOT_ON_IT, surface) ?: return
        if (demo) demoDeclined += ride.tripKey else autoRideStore?.recordNotOnIt(clock.now())
    }

    private val _demoAutoRide = MutableStateFlow<AutoRideWatch?>(null)

    /** Settings › Testing › Automatic ride's watch from its last Play; it stays after it ends, for Last check. */
    val demoAutoRide: StateFlow<AutoRideWatch?> = _demoAutoRide.asStateFlow()

    private val _demoAutoRideCheck = MutableStateFlow<AutoRideCheck?>(null)

    /** Settings › Testing › Last check: how the demo watch's last play ended; null before one did. */
    val demoAutoRideCheck: StateFlow<AutoRideCheck?> = _demoAutoRideCheck.asStateFlow()

    private var demoAutoRideLocation: DemoAutoRideLocation? = null
    private var demoAutoRideChecks: Job? = null
    private val demoDeclined = mutableSetOf<TripKey>()

    /**
     * Settings › Testing › Automatic ride's Play (the iPhone's Depart › Automatic ride): the 5:13 PM from Union, 3 min
     * late, from 5:14 PM at 10× on its own clock, watched by a demo watch on [mode]'s phone and positions. Boards: the
     * phone leaves with the train and the ride starts by itself, handed to a demo ride that opens over Schedule.
     */
    fun playAutoRideDemo(mode: DemoAutoRide) {
        stopAutoRideDemo()
        if (mode == DemoAutoRide.OFF) return
        val session = DemoDeparture.session(clock.now(), clock)
        val plan = AutoRideDemo.plan(session.day)
        val location = DemoAutoRideLocation(session, mode, scope, if (tickMs == null) null else AutoRideDemo.FIX_INTERVAL_MS)
        val watch = AutoRideWatch(
            ride = null,
            location = location,
            departures = AutoRideDepartureReading { _, _, now -> session.departure(now) },
            positions = if (mode == DemoAutoRide.NO_FEED) NoTrainPositions else DemoTrainPositions(plan, session.clock),
            clock = session.clock,
            store = AutoRideStore(null),
            scope = scope,
            isDemo = true,
            lookIntervalMs = if (tickMs == null) null else AutoRideDemo.LOOK_INTERVAL_MS,
            startRide = { handOffDemo(session) },
            isDeclined = { it in demoDeclined },
            rideRuns = { _active.value != null },
        )
        demoAutoRideLocation = location
        _demoAutoRide.value = watch
        demoAutoRideChecks?.cancel()
        demoAutoRideChecks = scope.launch { watch.lastCheck.collect { check -> if (check != null) _demoAutoRideCheck.value = check } }
        val departure = session.departure(session.now) ?: return
        watch.watchDemo(AutoRideWatch.Candidate.of(session.route, departure), plan)
    }

    /** The demo watch stops (Settings › Testing's Reset, another Play). */
    fun stopAutoRideDemo() {
        _demoAutoRide.value?.stop()
        demoAutoRideLocation?.stopUpdates()
        demoAutoRideLocation = null
    }

    /** The demo watch's start: a demo ride from where the train is, at the demo ride's 6×, 3 min late, as started by itself. */
    private suspend fun handOffDemo(session: DemoDeparture.Session): Boolean {
        stopDemo()
        val engine = DemoRide.engine(
            session.day,
            DemoRide.handOffClock(session, clock.now(), clock),
            scope,
            tickIntervalMs = tickMs,
            fixIntervalMs = tickMs,
            lateBySeconds = DemoDeparture.DELAY_MINUTES * 60.0,
        )
        if (!engine.start(DemoRide.ride(session.day), RideStartSource.AUTO, asks = false)) return false
        follow(engine, isDemo = true, DemoRide.route)
        // The one-time strip is due at the first start by itself, the demo's too.
        autoRideStore?.stripDue = true
        _openRequest.value += 1
        return true
    }

    private fun stopDemo() {
        demoWarning?.cancel()
        demoWarning = null
        if (!isDemo) return
        wrongTrain?.demoEnded()
        engine?.end()
        following?.cancel()
        following = null
        engine = null
        isDemo = false
        _active.value = null
    }

    // Following an engine

    private fun follow(engine: RideEngine, isDemo: Boolean, route: Route?) {
        following?.cancel()
        this.engine = engine
        this.isDemo = isDemo
        this.route = route
        opens = 0
        autoOpens = 0
        watchedSeconds = 0.0
        watchingSince = null
        lastPassed = null
        tappedYourStop = false
        wish = null
        engine.onEnded = { ending -> ended(engine, ending, isDemo) }
        if (isDemo) wrongTrain?.followDemo(engine)
        following = scope.launch {
            launch { engine.events.collect { if (it is RideEvent.Phase) phase(it.phase) } }
            val interval = tickMs ?: return@launch
            while (isActive) {
                delay(interval)
                refresh()
            }
        }
        refresh()
    }

    /**
     * Reads the followed engine again: the screen's [active], the card, and the feels of a stop passing and your stop
     * becoming next while the screen shows.
     */
    fun refresh() {
        val engine = engine ?: return
        val ride = engine.ride
        val plan = engine.plan
        val state = engine.state
        if (ride == null || plan == null || state == null || state.phase == RidePhase.ENDED) {
            _active.value = null
            return
        }
        val now = engine.now
        val warning = wrongTrain?.warning?.takeIf { it.ride == ride && it.isDemo == isDemo }
        val active = Active(ride, route ?: routeOf(ride), plan, state, now, isDemo, wishFor(engine, ride, state), engine.autoUndoUntil, warning)
        _active.value = active
        val formatter = formatter()
        RideCardContent.of(plan, state, now, formatter, active.wish?.let(wishText))?.let { card?.show(ride.tripKey, it) }
        val details = active.details(formatter) ?: return
        if (watchingSince != null) feels(details)
        if (details.wish != null && watchingSince != null && onScreen()) wish?.shown(clock.now())
    }

    /** A stop passing ticks 320 ms after (D106); your stop becoming next taps once a ride, instead. Nothing on first sight. */
    private fun feels(details: RideDetails) {
        val last = lastPassed
        lastPassed = details.passed
        if (!onScreen() || details.isComplete) return
        if (details.yoursIsNext && !tappedYourStop) {
            tappedYourStop = true
            if (last != null) haptics.play(HapticFeel.TAP)
            return
        }
        if (last != null && details.passed > last) haptics.play(HapticFeel.TICK, PASS_DELAY_MS)
    }

    /** The arriving moments (D66, D93): the feels with the app on screen, else the one notification. */
    private fun phase(phase: RidePhase) {
        val key = engine?.ride?.tripKey ?: return
        when (phase) {
            RidePhase.ARRIVING -> if (onScreen()) haptics.play(HapticFeel.ARRIVING) else card?.yourStopIsNext(key)
            RidePhase.AT_YOUR_STOP -> if (onScreen()) haptics.play(HapticFeel.DONE)
            else -> Unit
        }
        refresh()
    }

    /** Every ending: `ride_ended` with the screen's watch, the wish closed, the card gone, a late ride kept. */
    private fun ended(engine: RideEngine, ending: RideEnding, isDemo: Boolean) {
        val now = clock.now()
        watchingSince?.let { watchedSeconds += now.secondsSince(it) }
        watchingSince = watchingSince?.let { now }
        Analytics.track(
            AnalyticsEvent.rideEnded(
                reason = ending.reason.analyticsKey,
                atStop = ending.atStop == true,
                watchedSeconds = watchedSeconds.toInt(),
                opens = opens,
                autoOpens = autoOpens,
                source = ending.source?.value,
                surface = ending.surface?.value,
            ),
        )
        if (ending.reason == RideEndReason.ARRIVED) wish?.closed(ArrivalWish.Close.AUTO, now)
        if (ending.reason == RideEndReason.BY_RIDER && ending.atStop == true) wish?.closed(ArrivalWish.Close.DONE, now)
        card?.end()
        val route = route ?: routeOf(ending.ride)
        lateRides.rideEnded(ending.ride, engine.plan, engine.arrivedAt, ending.reason, isDemo, route.line)
        if (!isDemo) rideEndedForRating(ending, engine.arrivedAt, engine.plan?.stops?.lastOrNull()?.arrival)
        _active.value = null
        if (isDemo) {
            following?.cancel()
            following = null
            this.engine = null
            this.isDemo = false
            // A real ride that ran meanwhile is followed again.
            val app = app ?: return
            val ride = app.ride ?: return
            if (app.state?.phase != RidePhase.ENDED) follow(app, isDemo = false, routeOf(ride))
        }
    }

    private fun sendStarted(source: RideStartSource, plan: RidePlan?, demo: Boolean) {
        Analytics.track(
            AnalyticsEvent.rideStarted(
                source = source.value,
                demo = demo,
                express = plan?.isExpress == true,
                skippedStations = plan?.skipped?.size ?: 0,
            ),
        )
    }

    // The ride screen

    /** The next [screenOpened] is the ride opening by itself on an arrival (D130), counted in `auto_opens`. */
    private var opensByItself = false

    /** The ride screen shows; the app on screen with it counts as watching. */
    private var screenIsOpen = false

    /** The ride is about to open over Schedule by itself (an arrival, Settings' Demo ride or the card's Yes). */
    fun willOpenByItself() {
        opensByItself = true
    }

    /** The ride screen opened: a tap on the strip, "I'm on board", or by itself after [willOpenByItself]. */
    fun screenOpened() {
        opens += 1
        if (opensByItself) autoOpens += 1
        opensByItself = false
        screenIsOpen = true
        lastPassed = null
        if (onScreen()) watchingSince = clock.now()
        refresh()
    }

    /** The ride screen closed (its chevron, back, a swipe down): the wish counts as dismissed. */
    fun screenClosed() {
        screenIsOpen = false
        stopWatching(ArrivalWish.Close.DISMISSED)
    }

    /** The app came on screen or left it: with the ride screen up, watching starts again or stops (the wish left). */
    fun sceneChanged(onScreen: Boolean) {
        if (!screenIsOpen) return
        if (onScreen) {
            if (watchingSince == null) watchingSince = clock.now()
            lastPassed = null
        } else {
            stopWatching(ArrivalWish.Close.LEFT_APP)
        }
    }

    private fun stopWatching(close: ArrivalWish.Close) {
        val since = watchingSince ?: return
        val now = clock.now()
        watchedSeconds += now.secondsSince(since)
        watchingSince = null
        wish?.closed(close, now)
    }

    /** A tap on the wish: Tick, counted. */
    fun wishTapped() {
        haptics.play(HapticFeel.TICK)
        wish?.tapped()
    }

    /** The ride screen's folded stop card: Tick and `ride_stops_toggled`. */
    fun stopsToggled(open: Boolean, stops: Int) {
        haptics.play(HapticFeel.TICK)
        Analytics.track(AnalyticsEvent.rideStopsToggled(open, stops))
    }

    // The wish

    /** 5 s after your stop on the real clock (30 s on the demo's 6× one), while the ride is at your stop. One per ride. */
    private fun wishFor(engine: RideEngine, ride: Ride, state: RideState): ArrivalWish? {
        if (state.phase != RidePhase.AT_YOUR_STOP) return null
        val arrivedAt = engine.arrivedAt ?: return null
        val startedAt = engine.startedAt ?: return null
        val speed = if (isDemo) DemoRide.SPEED else 1.0
        if (engine.now.secondsSince(arrivedAt) < ArrivalWish.DELAY_SECONDS * speed) return null
        val id = "${ride.tripId}|${ride.serviceDate}|${startedAt.epochSeconds}${if (isDemo) "|${System.identityHashCode(engine)}" else ""}"
        wish?.takeIf { it.id == id }?.let { return it.wish }
        val stored = preferences?.getString(LAST_WISH, null)?.split('|', limit = 2)
        val picked = if (stored != null && stored.size == 2 && stored[1] == id) {
            ArrivalWish(stored[0], ArrivalWish.period(arrivedAt))
        } else {
            ArrivalWish.pick(arrivedAt, stored?.firstOrNull(), wishIndex).also {
                preferences?.edit()?.putString(LAST_WISH, "${it.id}|$id")?.apply()
            }
        }
        wish = WishSession(id, picked, isDemo)
        return picked
    }

    /** One ride's wish: shown, tapped and closed once each (`arrival_wish_shown`, `arrival_wish_closed`). */
    private class WishSession(val id: String, val wish: ArrivalWish, val demo: Boolean) {
        private var shownAt: Instant? = null
        private var taps = 0
        private var closed = false

        fun shown(now: Instant) {
            if (shownAt != null) return
            shownAt = now
            Analytics.track(AnalyticsEvent.arrivalWishShown(wish.id, wish.period.value, demo))
        }

        fun tapped() {
            if (shownAt != null && !closed) taps += 1
        }

        fun closed(close: ArrivalWish.Close, now: Instant) {
            val shownAt = shownAt ?: return
            if (closed) return
            closed = true
            val seconds = now.secondsSince(shownAt).toInt().coerceIn(0, ArrivalWish.MAX_SECONDS)
            Analytics.track(AnalyticsEvent.arrivalWishClosed(wish.id, close.value, seconds, taps, demo))
        }
    }

    companion object {
        /** A stop passing ticks this long after the train mark reaches it (the iPhone's `RideMotion.passDelay`). */
        const val PASS_DELAY_MS = 320L
        const val LAST_WISH = "onboard.lastWish"

        /** The route a restored ride shows: its two stations from the network, the line serving both. */
        fun routeOf(ride: Ride): Route {
            if (ride.tripId == DemoRide.TRIP_ID) return DemoRide.route
            val from = GoNetwork.stations.first { it.id == ride.originId }
            val to = GoNetwork.stations.first { it.id == ride.destinationId }
            return Route(from, to, GoNetwork.lineServing(ride.originId, ride.destinationId))
        }
    }
}

/** `ride_ended`'s `reason` (docs/ANALYTICS.md): the iPhone's snake_case names. */
val RideEndReason.analyticsKey: String
    get() = when (this) {
        RideEndReason.BY_RIDER -> "by_rider"
        RideEndReason.ARRIVED -> "arrived"
        RideEndReason.LEFT_THE_LINE -> "left_the_line"
        RideEndReason.CANCELLED -> "cancelled"
        RideEndReason.NOT_ON_IT -> "not_on_it"
        RideEndReason.AUTO_UNDONE -> "auto_undone"
        RideEndReason.WRONG_TRAIN -> "wrong_train"
    }

/** The app's ride (TT-314): Schedule's strip and Trip details' ride mode read it; null in screenshots of other screens. */
val LocalOnBoard = staticCompositionLocalOf<OnBoard?> { null }
