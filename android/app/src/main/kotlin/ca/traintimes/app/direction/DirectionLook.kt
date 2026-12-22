package ca.traintimes.app.direction

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.NoHaptics
import ca.traintimes.app.design.SwapMotion
import ca.traintimes.app.design.play
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.StationNames
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.onboard.RideArrival
import ca.traintimes.shared.onboard.RideEngine
import ca.traintimes.shared.rules.DirectionReading
import ca.traintimes.shared.rules.DirectionRule
import ca.traintimes.shared.rules.isBoarding
import ca.traintimes.shared.schedule.StationRepository
import kotlin.math.roundToInt
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Who chose a route that Schedule shows (the iPhone's `RouteChoice`, TT-234, D116). */
enum class RouteChoice {
    /** The rider, by hand: the station picker, a Recent row, the swap button. Kept until 10 min out of view. */
    BY_HAND,

    /** One train's link: a notification, the departure card, a widget's train row, My trains' See trains. */
    TRAIN_LINK,

    /** A widget's route link: the look may still turn it. */
    WIDGET_ROUTE,
}

/** Told each time the rider's choice puts a route on Schedule (`ScheduleViewModel.choices`): the look. */
interface RouteChoiceFollowing {
    fun chose(route: Route, by: RouteChoice)

    /** What Nearest station first stands at as the rider swaps by hand, for `route_swapped`'s `auto` (TT-265, D135). */
    val swapAuto: String? get() = null
}

/** Who turns the route without the swap button (the iPhone's `RouteTurnKind`, TT-235). */
enum class RouteTurnKind {
    /** The look, from the rider's place, or a ride that ended at the stop. */
    BY_ITSELF,

    /** The asking capsule's Switch. */
    SWITCHED,

    /** The Turned capsule's Undo: the route goes back, and the arrow on From goes. */
    UNDONE,
}

/** What the look needs from Schedule (the iPhone's `RouteTurning`): its route, whether Today shows, and the silent turn. */
interface RouteTurning {
    val route: Route?
    val isToday: Boolean

    /** Today's next usable train on the route that shows: the first turn's sheet names it, and waits when it leaves soon. */
    val nextTrain: Departure?

    /**
     * Turns the route round with no haptic and no event (`ScheduleViewModel.turn`): the other direction's trains are read
     * first, while the old ones show; [stillMay] is asked once they are in, right before the route turns, and false leaves
     * everything as it is. False when nothing turned.
     */
    suspend fun turn(kind: RouteTurnKind, stillMay: () -> Boolean): Boolean
}

/** A ride the look reads (the iPhone's `DirectionRideSource`): the app's ride engine. */
interface DirectionRideSource {
    /** A ride runs, or one is saved and not restored yet: no look. */
    val holdsRide: Boolean

    /** The last ride that ended at your stop by the phone's own fix: proof of where the rider is. */
    val arrival: RideArrival?
}

/** The app's ride engine as the look's proof (the iPhone's `RideEngine: DirectionRideSource`). */
class EngineRideSource(private val engine: RideEngine) : DirectionRideSource {
    override val holdsRide: Boolean get() = engine.holdsRide
    override val arrival: RideArrival? get() = engine.arrival
}

/** Automatic direction's capsule on Schedule (the iPhone's `DirectionCapsule`), where the bell capsule shows, when it is not up. */
data class DirectionCapsule(val id: Int, val kind: Kind) {
    sealed interface Kind {
        /** "Now from Union" with Undo, 5 s. */
        data class Turned(val station: String) : Kind

        /** "Trains from Union?" with Switch, 5 s. */
        data class Asks(val station: String) : Kind

        /** "Won’t switch by itself for an hour", 2.5 s, no action. */
        data object Kept : Kind
    }

    val hasAction: Boolean get() = kind != Kind.Kept
}

/** The direction capsule's model: what shows, its timer and the finger's hold (the bell capsule's 5 s and 2.5 s). */
class DirectionCapsuleModel(private val scope: CoroutineScope, private val actionMs: Long = 5_000, private val plainMs: Long = 2_500) {
    private val _shown = MutableStateFlow<DirectionCapsule?>(null)
    val shown: StateFlow<DirectionCapsule?> = _shown.asStateFlow()
    private var hide: Job? = null
    private var nextId = 0

    fun show(kind: DirectionCapsule.Kind) {
        nextId += 1
        val capsule = DirectionCapsule(nextId, kind)
        _shown.value = capsule
        scheduleHide(capsule)
    }

    /** A finger on the capsule keeps it up; lifting it starts the time again. */
    fun hold(holding: Boolean) {
        hide?.cancel()
        if (!holding) _shown.value?.let(::scheduleHide)
    }

    fun dismiss() {
        hide?.cancel()
        _shown.value = null
    }

    private fun scheduleHide(capsule: DirectionCapsule) {
        hide?.cancel()
        hide = scope.launch {
            delay(if (capsule.hasAction) actionMs else plainMs)
            if (_shown.value?.id == capsule.id) _shown.value = null
        }
    }
}

/**
 * The first turn's sheet (TT-265, D135): the two stations, the other one's distance, and the next train's line under
 * Got it, "Next train from Union 5:02 PM · in 11 min", formatted and counted on Schedule's clock by the view.
 */
data class DirectionIntro(val id: Int, val near: String, val far: String, val farKm: Int?, val next: NextTrain?) {
    data class NextTrain(val station: String, val departs: Instant)
}

/**
 * Automatic direction's look (the iPhone's `DirectionLook`, TT-234, TT-235, TT-265, D116, D135; TT-315 on Android): once
 * per visit, when Schedule is in front on Today with nothing over it, one look at the location decides whether the route
 * should leave from its other station. The route turns by itself only when the answer is in before the trains can be
 * read (by the splash's lift on a cold start, within 1 s on coming back) and the other direction's trains are in by then
 * too; a later answer, one after a touch on Schedule, or one that may be on the train asks instead; after 10 s the reader
 * stops. A ride that ended at your stop turns the route with no reading. A route chosen by hand is kept until the app has
 * been out of view for more than 10 min, and Undo holds for an hour.
 *
 * "Now from …" shows on the app's first 8 turns by itself. The first turn brings the first turn's sheet instead, AUTO
 * landing on the switch button 300 ms after the names and the sheet 250 ms later; a touch first, something over
 * Schedule, the setting off or a next train within 3 min show "Now from …" and keep the sheet for the next turn.
 *
 * A visit is a cold start or a return from the background. Schedule passes its [Scene] on every change ([update]), its
 * touches ([touched]); the activity passes the background ([wentToBackground]) and awaits [cameBack] before Schedule's own
 * arrival. It never asks for location. One per activity, kept across a rotation.
 */
class DirectionLook(
    private val schedule: RouteTurning,
    private val location: DirectionLocating,
    private val stations: StationRepository,
    private val store: DirectionStore,
    private val clock: AppClock,
    scope: CoroutineScope? = null,
    private val ride: DirectionRideSource? = null,
    /** The track between the route's two stations for the train check; null with none (fixtures). */
    private val track: suspend (Route, ServiceDay) -> DirectionRule.Track? = { _, _ -> null },
    private val quickMs: Long = (DirectionRule.QUICK_SECONDS * 1000).toLong(),
    private val limitMs: Long = (DirectionRule.LIMIT_SECONDS * 1000).toLong(),
    private val capsuleDelayMs: Long = 1_000,
    private val markDelayMs: Long = ((SwapMotion.REST_TIME + 0.3) * 1000).toLong(),
    private val introDelayMs: Long = ((SwapMotion.REST_TIME + 0.55) * 1000).toLong(),
    /** A cold start plays the launch splash; where it does not, a cold start follows the coming-back rule. */
    private val playsSplash: Boolean = true,
    capsuleActionMs: Long = 5_000,
    capsulePlainMs: Long = 2_500,
) : ViewModel(), RouteChoiceFollowing {
    /** What Schedule tells the look. */
    data class Scene(
        /** The app is in front (started). */
        val isActive: Boolean = false,
        /** Schedule's tab shows with no sheet of the app's over it (Trip details, Feedback, the notifications sheet). */
        val isInFront: Boolean = false,
        /** Something of Schedule's own is up: the station picker, the notices, a strip's sheet, the ride strip. */
        val isBusy: Boolean = false,
        /** A bell's capsule or its day panel is up. */
        val hasBellCapsule: Boolean = false,
        /** The launch splash still covers Schedule. */
        val launchCovers: Boolean = false,
    ) {
        val isClear: Boolean get() = isActive && isInFront && !isBusy && !hasBellCapsule
    }

    /** The last look, for Settings › Testing: how long it waited and what it did. No place. */
    data class LastLook(val waited: Double, val outcome: DirectionRule.Outcome)

    private val scope: CoroutineScope = scope ?: viewModelScope

    /** The ride's feels; the activity sets Android's. */
    var haptics: HapticPlaying = NoHaptics

    val capsule = DirectionCapsuleModel(this.scope, capsuleActionMs, capsulePlainMs)

    var lastLook: LastLook? = null
        private set

    /** A look is running: Schedule listens for a tap on itself meanwhile. */
    var isLooking = false
        private set

    private val _intro = MutableStateFlow<DirectionIntro?>(null)

    /** The first turn's sheet, up until Got it, a swipe down or a tap outside it. */
    val intro: StateFlow<DirectionIntro?> = _intro.asStateFlow()

    /** The first turn is made and its sheet is on its way: a tap on Schedule shows "Now from …" instead. */
    var awaitsIntro = false
        private set

    private val _showsMark = MutableStateFlow(false)

    /** The switch button carries AUTO: the setting reads on, the app has turned the route once, and no choice holds it. */
    val showsMark: StateFlow<Boolean> = _showsMark.asStateFlow()

    private val _markPops = MutableStateFlow(0)

    /** Bumped when the first turn's mark lands, so the button pops it once. */
    val markPops: StateFlow<Int> = _markPops.asStateFlow()

    /** The scene Schedule last passed; the activity reads it back on coming back. */
    var scene = Scene()
        private set

    private var isCold = true
    private var hadRoute = schedule.route != null
    private var beginsVisit = false
    private var visitDone = false
    private var run: Run? = null
    private var runs = 0
    private val jobs = mutableListOf<Job>()
    private var turned: Route? = null
    private var turnsMade = 0
    private var turnsBeforeVisit: Int? = null
    private var usedArrival: RideArrival? = null
    private var pendingCapsule: DirectionCapsule.Kind? = null
    private var capsuleJob: Job? = null
    private val waiters = mutableListOf<CompletableDeferred<Unit>>()
    private var turning: Turning? = null
    private var turnings = 0
    private var turningTimer: Job? = null
    private var markJob: Job? = null
    private var riseJob: Job? = null
    private var markWaits = false
    private var followsLift = false
    private var introRoute: Route? = null
    private var introKm: Int? = null
    private var kmJob: Job? = null
    private var introShowsCapsule = false
    private var introForced = false
    private var intros = 0
    private var introRoseAt: Instant? = null

    /** A turn that waits for its trains. */
    private class Turning(val id: Int, val route: Route, val underSplash: Boolean, val ends: DirectionRule.Ends?, val startedAt: Instant)

    /** A look in progress. */
    private class Run(val id: Int, val route: Route, val startedAt: Instant, var underSplash: Boolean) {
        var mayTurn = true
        var ends: DirectionRule.Ends? = null
        var track: DirectionRule.Track? = null
        var reading: DirectionReading? = null
    }

    init {
        refreshMark()
    }

    /** Nearest station first reads on: location allowed with Precise Location, unless the rider turned it off. */
    val isOn: Boolean get() = location.readsOn(store)

    /** Schedule listens for a tap on itself: a look runs, or the first turn's sheet is on its way. */
    val listensForTouch: Boolean get() = isLooking || awaitsIntro

    /** `route_swapped`'s `auto`: off, held by the rider's own choice, or on. */
    override val swapAuto: String
        get() {
            if (!isOn) return "off"
            val now = clock.now()
            val undone = schedule.route?.let { store.holdsUndo(it, now) } ?: false
            return if (store.holdsChoice(now) || undone) "held" else "on"
        }

    // Schedule's side

    /**
     * Schedule's scene changed: starts the visit's look once nothing is over Schedule on Today, lets a ride's proof turn the
     * route, stops a look when the app leaves the front, and ends the direction capsule when a bell's takes the stage.
     */
    fun update(scene: Scene) {
        val lifted = this.scene.launchCovers && !scene.launchCovers
        this.scene = scene
        if (scene.hasBellCapsule) {
            capsuleJob?.cancel()
            pendingCapsule = null
            capsule.dismiss()
        }
        if (lifted) {
            // The splash lifted: the trains can be read from here, so a later answer asks.
            run?.takeIf { it.underSplash }?.let {
                it.underSplash = false
                it.mayTurn = false
                resumeWaiters()
            }
            // The other direction's trains were not in by the lift: the launch plays as it is and the capsule asks.
            turning?.takeIf { it.underSplash }?.let { turnIsLate(it.id, afterLift = true) }
            pendingCapsule?.let {
                pendingCapsule = null
                showSoon(it)
            }
            if (followsLift) startFollowing()
        }
        // The sheet goes with the setting, and under anything the app puts over Schedule.
        if (!isOn || (_intro.value != null && !scene.isInFront)) dropIntro()
        refreshMark()
        if (!scene.isActive) {
            if (run != null) finish(DirectionRule.Outcome.Nothing(DirectionRule.Reason.LEFT))
            dropTurning()
            return
        }
        if (beginsVisit) {
            beginsVisit = false
            hadRoute = schedule.route != null
            turnsBeforeVisit = turnsMade
        }
        proveIfDue()
        startIfDue()
    }

    /** A drag or a tap on Schedule itself: the rider is reading, so an answer from here on asks. */
    fun touched() {
        if (awaitsIntro) skipIntro()
        turning?.let { return turnIsLate(it.id) }
        val run = run?.takeIf { it.mayTurn } ?: return
        run.mayTurn = false
        run.underSplash = false
        resumeWaiters()
    }

    /** The app went to the background: the visit is over. A running look is cancelled and the capsule goes. */
    fun wentToBackground() {
        store.leftView(clock.now())
        scene = scene.copy(isActive = false)
        if (run != null) finish(DirectionRule.Outcome.Nothing(DirectionRule.Reason.LEFT))
        dropTurning()
        dropIntro()
        capsuleJob?.cancel()
        pendingCapsule = null
        capsule.dismiss()
        isCold = false
        beginsVisit = true
        visitDone = false
        turned = null
    }

    /**
     * Back in the app: the activity awaits this before Schedule's own arrival, 1 s at most, so there is one arrival and one
     * Now play. True when the route turned, whose own load, jump and Now play are then the arrival's. The cold start does
     * not wait: its look runs under the splash.
     */
    suspend fun cameBack(scene: Scene = this.scene.copy(isActive = true)): Boolean {
        val made = turnsMade
        update(scene)
        val before = turnsBeforeVisit ?: made
        turnsBeforeVisit = null
        if (turnsMade != before) return true
        if (isCold || !(run?.mayTurn == true || turning != null)) return false
        val waiter = CompletableDeferred<Unit>()
        waiters += waiter
        waiter.await()
        return turnsMade != before
    }

    /** The Turned capsule's Undo: the route turns back, and not again between these two stations for an hour. */
    fun undo() {
        if (capsule.shown.value?.kind !is DirectionCapsule.Kind.Turned) return
        val route = schedule.route ?: return
        haptics.play(HapticMoment.UNDO)
        turned = null
        store.startUndoHour(route, clock.now())
        capsule.show(DirectionCapsule.Kind.Kept)
        scope.launch {
            schedule.turn(RouteTurnKind.UNDONE) { true }
            refreshMark()
        }
        refreshMark()
    }

    /**
     * The asking capsule's Switch: the route turns, with no capsule after. A first one earns AUTO, and brings the first
     * turn's sheet when it was never seen, with no capsule as it goes.
     */
    fun switchRoute() {
        if (capsule.shown.value?.kind !is DirectionCapsule.Kind.Asks) return
        haptics.play(HapticMoment.SWAP)
        capsule.dismiss()
        val earns = !store.hasMark
        scope.launch {
            if (!schedule.turn(RouteTurnKind.SWITCHED) { true }) return@launch
            val route = schedule.route
            if (offersIntro && route != null) {
                follow(earnsMark = earns, intro = route)
            } else if (earns) {
                follow(earnsMark = true, intro = null)
            }
        }
    }

    /** A finger on the capsule keeps it up. */
    fun holdCapsule(holding: Boolean) = capsule.hold(holding)

    // The first turn's sheet and AUTO (TT-265, D135)

    /** The sheet's Got it ([gotIt]), or a swipe down or a tap outside it: seen for good, Tap, and "Now from …" with Undo. */
    fun closeIntro(gotIt: Boolean) {
        val intro = _intro.value ?: return
        haptics.play(HapticMoment.INTRO_DONE)
        endIntro(intro, showsCapsule = true, outcome = if (gotIt) "got_it" else "dismissed")
    }

    /** Settings › Testing › First-turn intro: the next turn by itself brings the sheet again, seen or not. */
    fun showIntroNext() {
        introForced = true
    }

    val introQueued: Boolean get() = introForced

    /** Screenshots: the sheet up at once over [route], as a turn leaves it. */
    fun showIntro(intro: DirectionIntro, over: Route) {
        introRoute = over
        _intro.value = intro
    }

    /** The rider turned Nearest station first off in Settings: a sheet on its way goes, and so does AUTO. */
    fun turnedOffInSettings() {
        dropIntro()
        refreshMark()
    }

    /** Settings changed what the setting reads: AUTO follows. */
    fun settingChanged() = refreshMark()

    private val offersIntro: Boolean get() = isOn && (introForced || !store.introSeen)

    private fun follow(earnsMark: Boolean, intro: Route?, ends: DirectionRule.Ends? = null, showsCapsule: Boolean = false) {
        if (earnsMark) markWaits = true
        if (intro != null) {
            introRoute = intro
            introKm = ends?.let { km(it.from, it.to) }
            introShowsCapsule = showsCapsule
            awaitsIntro = true
            if (ends == null) measure(intro)
        }
        refreshMark()
        if (!markWaits && !awaitsIntro) return
        if (scene.launchCovers) followsLift = true else startFollowing()
    }

    private fun km(from: GeoPoint, to: GeoPoint): Int = (TrackShape.distance(from, to) / 1000).roundToInt()

    /** A turn with no reading: the two places come from the station list by id, before the sheet rises. */
    private fun measure(route: Route) {
        kmJob?.cancel()
        kmJob = scope.launch {
            val list = runCatching { stations.stations() }.getOrNull() ?: return@launch
            val from = list.firstOrNull { it.id == route.from.id }?.place ?: return@launch
            val to = list.firstOrNull { it.id == route.to.id }?.place ?: return@launch
            if (introRoute == route && _intro.value == null) introKm = km(from, to)
        }
    }

    private fun startFollowing() {
        followsLift = false
        if (markWaits) {
            markJob?.cancel()
            markJob = scope.launch {
                delay(markDelayMs)
                landMark(pops = true)
            }
        }
        if (awaitsIntro) {
            riseJob?.cancel()
            riseJob = scope.launch {
                delay(introDelayMs)
                riseIntro()
            }
        }
    }

    private fun landMark(pops: Boolean) {
        markJob?.cancel()
        markJob = null
        if (!markWaits) return
        markWaits = false
        store.earnMark()
        refreshMark()
        if (pops && _showsMark.value) _markPops.value += 1
    }

    /** The sheet rises unless Schedule has changed, the setting reads off or the next train leaves within 3 min. */
    private fun riseIntro() {
        riseJob = null
        if (!awaitsIntro) return
        val route = introRoute ?: return
        awaitsIntro = false
        val now = clock.now()
        val next = schedule.nextTrain
        val hurries = next?.let { it.isBoarding(now) || it.departureTime.secondsSince(now) <= HURRY_SECONDS } ?: false
        if (!scene.isClear || !schedule.isToday || schedule.route != route || !isOn || hurries) {
            introRoute = null
            return showTurnedCapsule(route)
        }
        introForced = false
        intros += 1
        val near = StationNames.short(route.from.name)
        introRoseAt = clock.now()
        Analytics.track(AnalyticsEvent.featureIntroOpened(NEAREST_STATION, source = "first_turn"))
        _intro.value = DirectionIntro(
            id = intros,
            near = near,
            far = StationNames.short(route.to.name),
            farKm = introKm,
            next = next?.let { DirectionIntro.NextTrain(near, it.departureTime) },
        )
    }

    /** A touch before the sheet rose: "Now from …" now, and the sheet waits for the next turn. */
    private fun skipIntro() {
        riseJob?.cancel()
        riseJob = null
        awaitsIntro = false
        if (followsLift && !markWaits) followsLift = false
        val route = introRoute ?: return
        introRoute = null
        showTurnedCapsule(route)
    }

    /** The sheet on its way or up goes with no capsule: the background, a route chosen by the rider, the setting off. */
    private fun dropIntro() {
        riseJob?.cancel()
        riseJob = null
        followsLift = false
        awaitsIntro = false
        if (markWaits) landMark(pops = false)
        val intro = _intro.value
        if (intro != null) endIntro(intro, showsCapsule = false, outcome = "dismissed") else introRoute = null
    }

    private fun endIntro(intro: DirectionIntro, showsCapsule: Boolean, outcome: String) {
        _intro.value = null
        store.introSeen = true
        val seconds = introRoseAt?.let { clock.now().secondsSince(it).toInt() } ?: 0
        introRoseAt = null
        if (intro.id > 0) Analytics.track(AnalyticsEvent.featureIntroClosed(NEAREST_STATION, seconds, outcome, stepsSeen = 3))
        val route = introRoute
        introRoute = null
        if (showsCapsule && route != null) showTurnedCapsule(route)
    }

    /** "Now from …" with Undo at once, where the turn asked for it and Schedule still shows that route. */
    private fun showTurnedCapsule(route: Route) {
        if (!introShowsCapsule) return
        introShowsCapsule = false
        if (!scene.isActive || scene.hasBellCapsule || schedule.route != route) return
        capsuleJob?.cancel()
        pendingCapsule = null
        capsule.show(DirectionCapsule.Kind.Turned(StationNames.short(route.from.name)))
    }

    private fun refreshMark() {
        val now = clock.now()
        val held = store.holdsChoice(now) || (schedule.route?.let { store.holdsUndo(it, now) } ?: false)
        _showsMark.value = isOn && store.hasMark && !markWaits && !held
    }

    // The rider's choice

    override fun chose(route: Route, by: RouteChoice) {
        val now = clock.now()
        dropIntro()
        when (by) {
            RouteChoice.BY_HAND -> {
                if (run != null) finish(DirectionRule.Outcome.Nothing(DirectionRule.Reason.CHOSEN_BY_HAND))
                dropTurning()
                store.choseByHand(now)
                store.setMorningWay(route, now)
                capsuleJob?.cancel()
                pendingCapsule = null
                val turned = turned
                if (turned != null && route.from.id == turned.to.id && route.to.id == turned.from.id) {
                    // The swap button back from a turn the app made is the Undo.
                    store.startUndoHour(route, now)
                    capsule.show(DirectionCapsule.Kind.Kept)
                } else {
                    capsule.dismiss()
                }
                this.turned = null
            }
            RouteChoice.TRAIN_LINK -> {
                if (run != null) finish(DirectionRule.Outcome.Nothing(DirectionRule.Reason.CHOSEN_BY_LINK))
                dropTurning()
                visitDone = true
                store.choseByHand(now)
                capsuleJob?.cancel()
                pendingCapsule = null
                capsule.dismiss()
                turned = null
            }
            RouteChoice.WIDGET_ROUTE -> {
                // Applied before the look, which may turn it: a look that ran for the old route starts again, and the
                // arrival goes on waiting for the new one.
                val restarts = run != null || turning != null
                if (run != null) finish(DirectionRule.Outcome.Nothing(DirectionRule.Reason.RESTARTED), keepsWaiters = true)
                dropTurning(keepsWaiters = true)
                capsuleJob?.cancel()
                pendingCapsule = null
                capsule.dismiss()
                turned = null
                visitDone = false
                startIfDue()
                if (restarts && run == null) resumeWaiters()
            }
        }
        refreshMark()
    }

    // The look

    /**
     * A ride that ended at your stop is proof with no reading: once Schedule shows with nothing over it, the route turns
     * to leave from that stop when it is the route's To, within an hour of the ride's end. The Undo hour stops it.
     */
    private fun proveIfDue() {
        val arrival = ride?.arrival ?: return
        if (arrival == usedArrival) return
        val now = clock.now()
        if (now.secondsSince(arrival.at) > DirectionRule.PROOF_LASTS_SECONDS) {
            usedArrival = arrival
            return
        }
        val route = schedule.route
        if (!scene.isClear || !schedule.isToday || ride.holdsRide || route == null) return
        usedArrival = arrival
        if (!isOn || route.to.id != arrival.stopId || store.holdsUndo(route, now)) return
        if (run != null) finish(DirectionRule.Outcome.Nothing(DirectionRule.Reason.RIDE_PROOF))
        dropTurning(keepsWaiters = true)
        visitDone = true
        lastLook = LastLook(0.0, DirectionRule.Outcome.Turn)
        turn(route, underSplash = playsSplash && scene.launchCovers, withinMs = quickMs, startedAt = now, ends = null)
    }

    private fun startIfDue() {
        if (run != null || visitDone || !scene.isClear || !schedule.isToday) return
        visitDone = true
        val now = clock.now()
        val route = schedule.route
        if (!hadRoute || route == null) return note(DirectionRule.Reason.NO_ROUTE)
        if (!isOn) return note(DirectionRule.Reason.OFF)
        if (ride?.holdsRide == true) return note(DirectionRule.Reason.RIDING)
        if (store.holdsChoice(now)) return note(DirectionRule.Reason.CHOSEN_BY_HAND)
        if (store.holdsUndo(route, now)) return note(DirectionRule.Reason.UNDONE)
        start(route)
    }

    private fun start(route: Route) {
        runs += 1
        val id = runs
        val underSplash = isCold && playsSplash && scene.launchCovers
        run = Run(id, route, clock.now(), underSplash)
        isLooking = true
        val day = ServiceDay.containing(clock.now())
        jobs += scope.launch {
            // The places come from the station list by id: a saved route carries none.
            val list = runCatching { stations.stations() }.getOrNull()
            val from = list?.firstOrNull { it.id == route.from.id }?.place
            val to = list?.firstOrNull { it.id == route.to.id }?.place
            if (from == null || to == null) return@launch finish(DirectionRule.Outcome.Nothing(DirectionRule.Reason.NO_PLACES), id)
            val rails = runCatching { track(route, day) }.getOrNull()
            ready(DirectionRule.Ends(route.from.id, from, route.to.id, to), rails, id)
        }
        if (!underSplash) {
            jobs += scope.launch {
                delay(quickMs)
                quickPassed(id)
            }
        }
        jobs += scope.launch {
            delay(limitMs)
            finish(DirectionRule.Outcome.Nothing(DirectionRule.Reason.NO_READING), id)
        }
        location.start { reading -> read(reading, id) }
    }

    private fun read(reading: DirectionReading, id: Int) {
        val run = run?.takeIf { it.id == id } ?: return
        run.reading = reading
        decide()
    }

    private fun ready(ends: DirectionRule.Ends, track: DirectionRule.Track?, id: Int) {
        val run = run?.takeIf { it.id == id } ?: return
        run.ends = ends
        run.track = track
        decide()
    }

    private fun quickPassed(id: Int) {
        val run = run?.takeIf { it.id == id } ?: return
        run.mayTurn = false
        resumeWaiters()
    }

    /** The first reading that gives an answer decides; one that says nothing waits for the next. */
    private fun decide() {
        val run = run ?: return
        val ends = run.ends ?: return
        val reading = run.reading ?: return
        val verdict = DirectionRule.verdict(ends, reading, run.track)
        val outcome = DirectionRule.outcome(verdict, run.mayTurn) ?: return
        finish(outcome)
    }

    /** [keepsWaiters]: the look starts again at once, so [cameBack] goes on waiting. */
    private fun finish(outcome: DirectionRule.Outcome, id: Int? = null, keepsWaiters: Boolean = false) {
        val run = run ?: return
        if (id != null && run.id != id) return
        this.run = null
        isLooking = false
        val running = jobs.toList()
        jobs.clear()
        location.stop()
        var result = outcome
        // An answer that arrives while something is over Schedule, or the route or the day has changed, is dropped.
        val acts = result == DirectionRule.Outcome.Turn || result == DirectionRule.Outcome.Ask
        if (acts && (!scene.isClear || !schedule.isToday || schedule.route != run.route)) {
            result = DirectionRule.Outcome.Nothing(DirectionRule.Reason.COVERED)
        }
        val waited = clock.now().secondsSince(run.startedAt)
        lastLook = LastLook(waited, result)
        when (result) {
            DirectionRule.Outcome.Turn -> {
                // The arrival goes on waiting until the trains are in and the route turns, or the turn is late.
                turn(run.route, run.underSplash, quickMs - (waited * 1000).toLong(), run.startedAt, run.ends)
                running.forEach { it.cancel() }
                return
            }
            DirectionRule.Outcome.Ask -> ask(run.route)
            is DirectionRule.Outcome.Nothing -> Unit
        }
        if (!keepsWaiters) resumeWaiters()
        running.forEach { it.cancel() }
    }

    /** "Trains from Union?" with Switch. Under the splash the question waits for the lift. */
    private fun ask(route: Route) {
        val question = DirectionCapsule.Kind.Asks(StationNames.short(route.to.name))
        if (scene.launchCovers) pendingCapsule = question else capsule.show(question)
    }

    private fun note(reason: DirectionRule.Reason) {
        lastLook = LastLook(0.0, DirectionRule.Outcome.Nothing(reason))
    }

    /**
     * The route turns by itself: Schedule reads the other direction's trains first, while the old ones show, and turns
     * the route in the step that puts them on screen, then "Now from Union" 1 s later. Later than [withinMs] (or the lift
     * under the splash), after a touch, or with no timetable, the answer counts as late: nothing moves and the capsule asks.
     */
    private fun turn(route: Route, underSplash: Boolean, withinMs: Long, startedAt: Instant, ends: DirectionRule.Ends?) {
        turnings += 1
        val id = turnings
        turning = Turning(id, route, underSplash, ends, startedAt)
        turningTimer?.cancel()
        turningTimer = if (underSplash) {
            null
        } else {
            scope.launch {
                delay(withinMs.coerceAtLeast(0))
                turnIsLate(id)
            }
        }
        scope.launch {
            val made = schedule.turn(RouteTurnKind.BY_ITSELF) { makesTurn(id) }
            // Not made with the turn still waiting: there was no timetable to read.
            if (!made) turnIsLate(id)
        }
    }

    /**
     * Schedule has the other direction's trains and asks, right before it turns the route: yes while the turn still waits
     * and Schedule is as the look found it. The turn is counted; "Now from …" follows on the first 8, or the first turn's
     * sheet comes first.
     */
    private fun makesTurn(id: Int): Boolean {
        val turning = turning?.takeIf { it.id == id } ?: return false
        val route = turning.route
        if (!scene.isClear || !schedule.isToday || schedule.route != route) {
            lastLook = LastLook(clock.now().secondsSince(turning.startedAt), DirectionRule.Outcome.Nothing(DirectionRule.Reason.COVERED))
            dropTurning()
            return false
        }
        turnsMade += 1
        val turnedTo = Route(route.to, route.from, route.line)
        turned = turnedTo
        dropTurning()
        val counted = store.turnsCounted
        val earns = !store.hasMark
        store.countTurn()
        val shows = counted < DirectionRule.CAPSULE_TURNS
        if (offersIntro) {
            follow(earnsMark = earns, intro = turnedTo, ends = turning.ends, showsCapsule = shows)
        } else {
            if (earns) follow(earnsMark = true, intro = null)
            if (shows) showSoon(DirectionCapsule.Kind.Turned(StationNames.short(route.to.name)))
        }
        return true
    }

    /** The trains did not come in time: nothing moves, and the capsule asks if Schedule is still as the look found it. */
    private fun turnIsLate(id: Int, afterLift: Boolean = false) {
        val turning = turning?.takeIf { it.id == id } ?: return
        val route = turning.route
        val stands = scene.isClear && schedule.isToday && schedule.route == route
        lastLook = LastLook(
            clock.now().secondsSince(turning.startedAt),
            if (stands) DirectionRule.Outcome.Ask else DirectionRule.Outcome.Nothing(DirectionRule.Reason.COVERED),
        )
        dropTurning()
        if (!stands) return
        if (afterLift) showSoon(DirectionCapsule.Kind.Asks(StationNames.short(route.to.name))) else ask(route)
    }

    private fun dropTurning(keepsWaiters: Boolean = false) {
        if (turning == null) return
        turning = null
        turningTimer?.cancel()
        turningTimer = null
        if (!keepsWaiters) resumeWaiters()
    }

    private fun showSoon(kind: DirectionCapsule.Kind) {
        if (scene.launchCovers) {
            pendingCapsule = kind
            return
        }
        capsuleJob?.cancel()
        capsuleJob = scope.launch {
            delay(capsuleDelayMs)
            if (scene.isActive && !scene.hasBellCapsule) capsule.show(kind)
        }
    }

    private fun resumeWaiters() {
        val waiting = waiters.toList()
        waiters.clear()
        waiting.forEach { it.complete(Unit) }
    }

    override fun onCleared() {
        location.stop()
    }

    companion object {
        /** The next train leaves within this: the rider has no time for the sheet. */
        const val HURRY_SECONDS = 180.0

        /** Nearest station first's name in `feature_intro_*` and the Settings row. */
        const val NEAREST_STATION = "nearest_station"
    }
}
