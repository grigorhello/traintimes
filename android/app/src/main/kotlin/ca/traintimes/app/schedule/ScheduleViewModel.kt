package ca.traintimes.app.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ca.traintimes.app.alerts.AlertRules
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.app.RouteShowing
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.app.direction.RouteChoice
import ca.traintimes.app.direction.RouteChoiceFollowing
import ca.traintimes.app.direction.RouteTurnKind
import ca.traintimes.app.direction.RouteTurning
import ca.traintimes.app.route.RouteForm
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.rules.RatingScreen
import ca.traintimes.shared.rules.BoardingRule
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.StationSuggestions.Field
import ca.traintimes.shared.rules.awaitsPlatform
import ca.traintimes.shared.rules.hasLeft
import ca.traintimes.shared.rules.isBoarding
import ca.traintimes.shared.rules.isUsable
import ca.traintimes.shared.rules.resolve
import ca.traintimes.shared.rules.shown
import ca.traintimes.shared.schedule.ScheduleRepository
import ca.traintimes.shared.schedule.StationRepository
import ca.traintimes.shared.schedule.TimelineInput
import ca.traintimes.shared.schedule.TimelineLayout
import ca.traintimes.shared.schedule.TimelineMetrics
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Schedule (the iPhone's `ScheduleViewModel`): the header (TT-303: the route and its line, the day strip, the line
 * notices and the station picker) and the timeline under it (TT-304): the day's trains with their live status, polled
 * every 30 s on Today, laid out to scale by the shared `TimelineLayout`, the Now line, departed trains stepped up (D86),
 * Boarding (D114), and the open's one calm arrival (D156). The view draws the cues it publishes: the cards' cascade, the
 * Now line's play, a departure's play and where to scroll.
 */
class ScheduleViewModel(
    private val routes: RouteShowing,
    private val repository: ScheduleRepository,
    private val stations: StationRepository,
    private val dismissed: DismissedNotices,
    private val clock: AppClock,
    private val haptics: HapticPlaying,
    /** The open's one arrival (D156): its status and the minute wait for it. Off where Schedule is drawn at rest. */
    private val playsArrival: Boolean = false,
    /** A cold start opens under the launch splash: the arrival plays from its lift. */
    splashCovers: Boolean = false,
    /** `boarding_shown` once per train, shared with Trip details (TT-305). */
    val boardingShown: BoardingShown = BoardingShown(),
) : ViewModel(), RouteTurning {
    data class State(
        val route: Route? = null,
        val today: ServiceDay,
        val selectedDay: ServiceDay = today,
        /** The last day the timetable covers; null until it is read, when the strip shows `DAY_COUNT` days. */
        val lastServiceDay: ServiceDay? = null,
        /** Today's notices for the route's stations that the rider has not dismissed: the Notice chip. */
        val notices: List<LineNotice> = emptyList(),
        val noticesOpen: Boolean = false,
        /** Schedule's clock: the minute the timeline shows, moved on each tick. */
        val now: Instant,
        val departures: List<Departure> = emptyList(),
        /** Null until the first timetable for the route is in. */
        val freshness: Freshness? = null,
        val hasPlatformSource: Boolean = false,
        /** No timetable on the phone and none could be downloaded (TT-206). */
        val timetableFailed: Boolean = false,
        /** Another day or route is loading: the old cards are hidden until the new ones cascade in. */
        val awaitsNewTrains: Boolean = false,
        /** It has taken over 400 ms: the skeleton shows. */
        val newTrainsAreSlow: Boolean = false,
        /** "Show Monday" on a day with no direct trains. */
        val nextDayWithTrains: ServiceDay? = null,
        val layout: TimelineLayout = TimelineLayout(),
        val cues: TimelineCues = TimelineCues(),
        /** The open's arrival plays: a frame gap now is a hitch (TT-293, D156). */
        val isArriving: Boolean = false,
        /** The card last tapped, for Trip details (TT-305). */
        val openedTrip: TripKey? = null,
        /** The route of a ride opened over Schedule (TT-314), which may not be the route Schedule shows; else Schedule's. */
        val openedRoute: Route? = null,
        /** The launch splash still covers Schedule (Automatic direction's scene, TT-315). */
        val underSplash: Boolean = false,
        /**
         * Bumped when the route turned without the swap button (TT-235, D116; TT-315): the route card plays the calm swap.
         * Held while the launch splash covers Schedule, and bumped as it lifts.
         */
        val turnPlay: Int = 0,
        /** The From marker is the location arrow: the app turned the route to leave from the rider's place (D116). */
        val marksFrom: Boolean = false,
    ) {
        val isToday: Boolean get() = selectedDay == today
        val isPastDay: Boolean get() = selectedDay < today

        /** The previous 7 days, oldest first, left of Today. */
        val pastDays: List<ServiceDay> get() = (PAST_DAY_COUNT downTo 1).map { today.adding(-it) }

        /** Today first, up to the timetable's last day. */
        val days: List<ServiceDay>
            get() {
                val count = if (lastServiceDay == null) DAY_COUNT else MAX_DAY_COUNT
                return listOf(today) + (1 until count).map { today.adding(it) }.filter { day -> lastServiceDay?.let { day <= it } ?: true }
            }

        val stripDays: List<ServiceDay> get() = pastDays + days

        /** A day's place counted from Today: 0 Today, 1 tomorrow, -1 yesterday (the tiles' `schedule.day.N`). */
        fun offset(day: ServiceDay): Int = today.daysTo(day)

        /** The notice chip shows on Today only: another day has no notices. */
        val shownNotices: List<LineNotice> get() = if (isToday) notices else emptyList()

        /** What fills the space under the day strip (TT-115). */
        val content: Content
            get() {
                val route = route ?: return Content.Loading
                if (route.line == null) return Content.NoConnection
                if (freshness == null && timetableFailed) return Content.Failed
                if (freshness == null || (awaitsNewTrains && newTrainsAreSlow)) return Content.Loading
                if (departures.isNotEmpty()) return Content.Timeline
                return Content.NoTrains(selectedDay, nextDayWithTrains)
            }

        /**
         * The next usable train on Today: the first not cancelled and not gone by the boarding rule (D114). A train
         * standing at its platform past its time stays the next one.
         */
        val nextDepartureId: TripKey?
            get() = if (!isToday) null else departures.firstOrNull { it.isUsable && !it.hasLeft(now) }?.id

        /**
         * What the rating rule reads at rest (the iPhone's `ratingScreen`, TT-287): Today's switched-on My trains on the
         * route by status; none on another day or without My trains.
         */
        fun ratingScreen(alerts: AlertRules.Snapshot?): RatingScreen {
            val route = route
            if (!isToday || route == null || alerts == null) return RatingScreen(isToday, freshness, emptyList())
            return RatingScreen(true, freshness, departures.filter { alerts.isAlerted(it.trip, route) }.map { it.status })
        }

        /** Every train on a past day; on Today, one that has left by the boarding rule (D86, D114). */
        fun hasDeparted(departure: Departure): Boolean = isPastDay || (isToday && departure.hasLeft(now))

        fun isBoarding(departure: Departure): Boolean = isToday && departure.isBoarding(now)

        /** The cards in departure order, times from the one formatter. */
        fun cards(formatter: TimeFormatter): List<DepartureCard> {
            val next = nextDepartureId
            return departures.mapIndexed { index, departure ->
                val isNext = departure.id == next
                DepartureCard.of(
                    departure,
                    isNext = isNext,
                    nextUsableBelow = departures.drop(index + 1).any { it.isUsable },
                    awaitsPlatform = freshness?.let { departure.awaitsPlatform(isNext, now, it, hasPlatformSource) } ?: false,
                    isDeparted = hasDeparted(departure),
                    isBoarding = isBoarding(departure),
                    now = now,
                    formatter = formatter,
                )
            }
        }

        /** A gridline's time hides near the "Now" label. */
        fun showsLabel(gridline: TimelineLayout.Gridline): Boolean =
            layout.nowY?.let { abs(gridline.y - it) > TimelineMetrics.PILL_LABEL_HIDE_DISTANCE } ?: true

        /** The status row (D49): only while the timetable loads, offline, or stale; live and timetable-only say nothing. */
        val statusRow: StatusRow?
            get() = when (val freshness = freshness) {
                null -> if (route == null || timetableFailed) null else StatusRow.Loading
                is Freshness.Stale -> StatusRow.Stale(freshness.lastReported)
                is Freshness.Offline -> StatusRow.Offline(freshness.lastUpdated)
                is Freshness.Live, Freshness.ScheduledOnly -> null
            }

        /** Where the timeline opens: Now about 5 min below the top on Today, the first train on another day. */
        val opening: Double get() = if (isToday) layout.initialScrollOffset else 0.0
    }

    sealed interface Content {
        data object Loading : Content
        data object Timeline : Content

        /** "No direct trains on Sunday", with "Show Monday" when a later day in the strip has trains. */
        data class NoTrains(val day: ServiceDay, val nextDay: ServiceDay?) : Content

        /** The stations share no line. */
        data object NoConnection : Content

        /** No timetable on the phone and the download failed: "Couldn’t load the timetable" with Try again. */
        data object Failed : Content
    }

    sealed interface StatusRow {
        data object Loading : StatusRow
        data class Stale(val lastReported: Instant) : StatusRow
        data class Offline(val lastUpdated: Instant?) : StatusRow
    }

    /** What the view plays: each count goes up once per play, so a redraw never plays one again. */
    data class TimelineCues(
        /** A new set of trains cascades in (D61). */
        val entrance: Int = 0,
        /** New trains wait under the launch splash: drawn hidden until their cascade starts at its lift. */
        val holdsEntrance: Boolean = false,
        /** The Now line plays (D80). */
        val nowPulse: Int = 0,
        /** Scroll to where the timeline opens: a jump, or a glide. */
        val scroll: Int = 0,
        val scrollJumps: Boolean = true,
        val departure: DepartureCue = DepartureCue(),
    )

    /** Trains that have just left, the train that was the next one, the new next one and how far Now moved (D86). */
    data class DepartureCue(
        val request: Int = 0,
        val departing: Set<TripKey> = emptySet(),
        val lead: TripKey? = null,
        val next: TripKey? = null,
        val glide: Float = 0f,
    ) {
        fun moves(id: TripKey) = id in departing || id == next
    }

    private val _state = MutableStateFlow(State(route = routes.route.value, today = todayNow(), now = clock.now(), underSplash = splashCovers))
    val state: StateFlow<State> = _state.asStateFlow()

    private val _picker = MutableStateFlow<RouteForm?>(null)

    /** The station picker under the route card; open while its `isPicking` is true. */
    val picker: StateFlow<RouteForm?> = _picker.asStateFlow()

    private data class Loaded(val day: ServiceDay, val route: Route, val trips: List<Trip>, val live: LiveSnapshot)

    /** What the last layout showed, to tell which trains have just left. */
    private data class Seen(val day: ServiceDay, val route: Route?, val present: Set<TripKey>, val departed: Set<TripKey>, val next: TripKey?)

    private var loaded: Loaded? = null
    private var hasLoaded = false
    private var isLoading = false
    private var seen: Seen? = null
    private var newTrainsTicket = 0
    private var loading: Job? = null
    private var live: Job? = null

    /** `train_departed` once per train per app run. */
    private val countedDepartures = mutableSetOf<TripKey>()

    // The arrival (TT-293, D156)
    private var splashCovers = splashCovers
    private var arrivalTicket = 0
    private var heldUpdate = false
    private var restsAtLift = false
    private var pulsesAtLift = false
    private var hitchSent = false
    /** The route turned by itself in this open (TT-315): `schedule_hitch`'s `turned`. */
    private var turnedThisOpen = false

    // Time out of view (TT-222)
    private var leftViewAt: Instant? = null

    // Automatic direction (TT-315, D116)

    /** Told who chose each route Schedule shows: Automatic direction's look; null where it has none. */
    var choices: RouteChoiceFollowing? = null
    private var turns = 0
    private var turnHeld = false

    init {
        viewModelScope.launch {
            routes.route.collect { route ->
                val previous = _state.value.route
                _state.update { it.copy(route = route, notices = if (route == it.route) it.notices else emptyList()) }
                if (route == null || route == previous && hasLoaded) return@collect
                if (!hasLoaded) loadIfNeeded() else showNewRoute()
            }
        }
    }

    private fun todayNow(): ServiceDay = ServiceDay.calendarDayContaining(clock.now())

    // Loading

    /** The first load, then one jump to Now; the cards cascade in and Now plays once, after the splash on a cold start. */
    private fun loadIfNeeded() {
        if (hasLoaded) return
        beginArrival()
        val made = turns
        viewModelScope.launch {
            loadNewTrains()
            // A turn made during the launch's first load is that launch's arrival (TT-235).
            if (turns != made) return@launch
            requestScroll(jumping = true)
            if (splashCovers) pulsesAtLift = true else pulseNow()
            playArrival()
        }
    }

    private fun showNewRoute() {
        endArrival()
        viewModelScope.launch {
            loadNewTrains()
            requestScroll(jumping = true)
        }
    }

    /** Pull to refresh, Demo trains or a Testing change: the cards keep their identity and the scroll stays. */
    fun refresh() {
        endArrival()
        viewModelScope.launch { load() }
    }

    /** Try again on the failed card: "Loading timetable" again while the download runs. */
    fun retry() {
        endArrival()
        _state.update { it.copy(timetableFailed = false) }
        viewModelScope.launch { load() }
    }

    /** The clock jumped (Mock time changed in Settings, TT-158): back to today and the present, as a relaunch would. */
    fun restart() {
        val today = todayNow()
        _state.update { it.copy(today = today, selectedDay = today, now = clock.now()) }
        if (!hasLoaded) return
        viewModelScope.launch {
            loadNewTrains()
            requestScroll(jumping = true)
        }
    }

    /** A load for another day or route: the old cards hide at once and the new ones cascade in once it lands. */
    private suspend fun loadNewTrains() {
        val ticket = ++newTrainsTicket
        _state.update { it.copy(awaitsNewTrains = true) }
        val slow = viewModelScope.launch {
            delay(SLOW_NEW_TRAINS_MS)
            if (ticket == newTrainsTicket) _state.update { it.copy(newTrainsAreSlow = true) }
        }
        try {
            load(newTrains = true)
        } finally {
            slow.cancel()
            if (ticket == newTrainsTicket) _state.update { it.copy(awaitsNewTrains = false, newTrainsAreSlow = false) }
        }
    }

    /**
     * The day's trains, the timetable's last day, today's notices and live status. [newTrains] asks for the cascade in
     * the same update that puts the trains on screen, so they never show at rest first.
     */
    private suspend fun load(newTrains: Boolean = false, playsDepartures: Boolean = false) {
        hasLoaded = true
        isLoading = true
        try {
            val route = _state.value.route ?: return
            val day = _state.value.selectedDay
            val isToday = day == _state.value.today
            val trips = runCatching { repository.trips(route, day) }.getOrElse {
                // No timetable on the phone yet and none could be downloaded (TT-130): never "no trains".
                if (day != _state.value.selectedDay || route != _state.value.route) return
                if (!_state.value.timetableFailed) Analytics.track(AnalyticsEvent.offlineShown(timetable = true))
                loaded = null
                _state.update { it.copy(timetableFailed = true, departures = emptyList(), freshness = null) }
                relayout()
                return
            }
            val last = runCatching { repository.lastServiceDay() }.getOrNull()
            val live = if (isToday) runCatching { repository.liveStatus(route, day) }.getOrDefault(LiveSnapshot.EMPTY) else LiveSnapshot.EMPTY
            val notices = if (isToday) route.line?.let { line -> runCatching { repository.lineNotices(line) }.getOrNull() } else null
            val nextDay = if (trips.isEmpty()) firstDayWithTrains(after = day, route) else null
            // A newer day or route was picked while this one loaded.
            if (day != _state.value.selectedDay || route != _state.value.route) return
            _state.update { state ->
                state.copy(
                    timetableFailed = false,
                    lastServiceDay = last ?: state.lastServiceDay,
                    nextDayWithTrains = nextDay,
                    // Filtered only now, so a notice dismissed while this load ran stays hidden.
                    notices = notices?.let { visibleNotices(it, route) } ?: state.notices,
                )
            }
            val replaces = newTrains || loaded == null
            // The arrival plays: the status of the trains it shows goes in once it has, in one pass.
            if (!replaces && holdsChanges) {
                loaded = Loaded(day, route, trips, live)
                heldUpdate = true
                return
            }
            loaded = Loaded(day, route, trips, live)
            _state.update { it.copy(now = clock.now()) }
            if (replaces) cascade()
            resolve(playsDepartures = playsDepartures && !newTrains)
        } finally {
            isLoading = false
        }
    }

    private fun visibleNotices(notices: List<LineNotice>, route: Route) =
        LineNotice.shown(notices, route, clock.now()).filter { notice -> notice.allIds.none { it in dismissed } }

    private suspend fun firstDayWithTrains(after: ServiceDay, route: Route): ServiceDay? {
        for (candidate in _state.value.days.filter { it > after }) {
            val trips = runCatching { repository.trips(route, candidate) }.getOrNull()
            if (!trips.isNullOrEmpty()) return candidate
        }
        return null
    }

    /** The statuses and the status row from the last load at Schedule's clock. */
    private fun resolve(playsDepartures: Boolean = false) {
        val loaded = loaded ?: return relayout()
        val state = _state.value
        val isToday = loaded.day == state.today
        val freshness = if (isToday) Freshness.of(loaded.live, state.now) else Freshness.ScheduledOnly
        val departures = Departure.resolve(loaded.trips, if (isToday) loaded.live else LiveSnapshot.EMPTY, freshness, isToday)
        if (freshness is Freshness.Offline && state.freshness !is Freshness.Offline) Analytics.track(AnalyticsEvent.offlineShown(timetable = false))
        _state.update {
            it.copy(departures = departures, freshness = freshness, hasPlatformSource = isToday && loaded.live.hasPlatformSource)
        }
        countBoarding()
        relayout(playsDepartures)
    }

    /** `boarding_shown` for each train on Today's timeline that is Boarding by the rule (D114), once per train. */
    private fun countBoarding() {
        val state = _state.value
        if (!state.isToday) return
        for (departure in state.departures) {
            if (departure.isBoarding(state.now)) boardingShown.shown(departure, state.now, surface = "schedule")
        }
    }

    private fun relayout(playsDepartures: Boolean = false) {
        val state = _state.value
        val previousNowY = state.layout.nowY
        val layout = TimelineLayout.of(TimelineInput(state.departures, now = if (state.isToday) state.now else null))
        if (layout != state.layout) _state.update { it.copy(layout = layout) }
        trackDepartures(playsDepartures, previousNowY)
    }

    /**
     * Which trains have just left Today's timeline since the last layout (D86, D114), for the step up. Only trains that
     * were on screen and not yet gone, usable and seen to leave play; `train_departed` goes for the one that was next.
     */
    private fun trackDepartures(plays: Boolean, previousNowY: Double?) {
        val state = _state.value
        if (!state.isToday) {
            seen = null
            return
        }
        val departed = state.departures.filter { it.hasLeft(state.now) }.map { it.id }.toSet()
        val next = state.nextDepartureId
        val seen = seen
        this.seen = Seen(state.selectedDay, state.route, state.departures.map { it.id }.toSet(), departed, next)
        if (!plays || seen == null || seen.day != state.selectedDay || seen.route != state.route) return
        val left = state.departures.filter {
            it.id in departed && it.id !in seen.departed && it.id in seen.present && it.isUsable && sawLeave(it, state.now)
        }
        left.firstOrNull { it.id == seen.next }?.let { lead ->
            val source = BoardingRule.phase(lead, state.now).source ?: return@let
            if (!countedDepartures.add(lead.id)) return@let
            val seconds = floor(state.now.secondsSince(lead.trip.scheduledDeparture)).toInt()
            Analytics.track(AnalyticsEvent.trainDeparted(source.value, seconds))
        }
        // A train steps up only once every train before it has, so only those that did are moved.
        val steppedUp = state.layout.cards.filter { it.isSteppedUp }.map { it.id }.toSet()
        val leaving = left.map { it.id }.filter { it in steppedUp }.toSet()
        if (leaving.isEmpty()) return
        val moved = (state.layout.nowY ?: 0.0) - (previousNowY ?: state.layout.nowY ?: 0.0)
        val glide = moved.coerceIn(0.0, 2 * TimelineMetrics.POINTS_PER_MINUTE).toFloat()
        _state.update {
            val cue = it.cues.departure
            it.copy(
                cues = it.cues.copy(
                    departure = DepartureCue(cue.request + 1, leaving, seen.next?.takeIf { lead -> lead in leaving }, next, glide),
                ),
            )
        }
    }

    /** GO's feeds said the train left (however long past its time), or the clock did within the last minute. */
    private fun sawLeave(departure: Departure, now: Instant): Boolean = when (BoardingRule.phase(departure, now).source) {
        BoardingRule.Source.MOVED, BoardingRule.Source.FEED -> true
        BoardingRule.Source.CLOCK -> now.secondsSince(departure.departureTime) < DEPARTURE_PLAY_WINDOW_SECONDS
        null -> false
    }

    // The clock and live status

    /** Once a minute: the Now line moves and "in N min" counts down; a train leaving on this tick plays its step up. */
    fun tick(playsDepartures: Boolean = true) {
        val current = clock.now()
        if (current == _state.value.now) return
        if (holdsChanges) {
            heldUpdate = true
            return
        }
        _state.update { it.copy(now = current) }
        countBoarding()
        relayout(playsDepartures)
    }

    /** One poll: the data on screen at the current clock, then today's live status again (TT-131). */
    fun pollOnce(playsDepartures: Boolean = true) {
        if (!hasLoaded || isLoading) return
        if (todayNow() != _state.value.today) {
            rollOverIfNeeded()
            return
        }
        viewModelScope.launch {
            if (holdsChanges) {
                heldUpdate = true
            } else {
                // Data left on screen while the app was away ages first, so it never shows as live during the fetch (D13).
                _state.update { it.copy(now = clock.now()) }
                resolve(playsDepartures)
            }
            if (_state.value.isToday) load(playsDepartures = playsDepartures)
        }
    }

    /**
     * While the app is in front: the minute on every minute boundary and live status every 30 s, the first of each on
     * coming back drawn at rest (trains that left meanwhile do not play).
     */
    fun startLive() {
        live?.cancel()
        live = viewModelScope.launch {
            launch {
                tick(playsDepartures = false)
                while (isActive) {
                    val seconds = 60 - (clock.now().toEpochMilliseconds() / 1000.0) % 60
                    delay((seconds * 1000).toLong().coerceAtLeast(1))
                    tick()
                    rollOverIfNeeded()
                }
            }
            launch {
                var plays = false
                while (isActive) {
                    pollOnce(playsDepartures = plays)
                    plays = true
                    delay(LIVE_POLL_MS)
                }
            }
        }
    }

    fun stopLive() {
        live?.cancel()
        live = null
    }

    /** Midnight passed while the app ran: a rider on Today moves to the new Today and the present. */
    fun rollOverIfNeeded() {
        val today = todayNow()
        val state = _state.value
        if (today == state.today) return
        val follows = state.selectedDay in state.today..today || state.selectedDay < today.adding(-PAST_DAY_COUNT)
        _state.update { it.copy(today = today, selectedDay = if (follows) today else it.selectedDay, now = clock.now()) }
        if (!hasLoaded) return
        if (!follows) return resolve()
        endArrival()
        viewModelScope.launch {
            load()
            requestScroll(jumping = true)
        }
    }

    // Days and Now

    /** A day tile tapped: Tick at the tap (D100), then the day. */
    fun dayTapped(day: ServiceDay) {
        haptics.play(HapticMoment.DAY)
        select(day)
    }

    /**
     * Another day shows scheduled times only from its first train; `day_changed` with its offset. Today, also when it is
     * already selected, is the way back to Now (D80).
     */
    fun select(day: ServiceDay) {
        val state = _state.value
        if (day == state.today) return backToNow()
        if (day == state.selectedDay) return
        endArrival()
        Analytics.track(AnalyticsEvent.dayChanged(state.offset(day)))
        _state.update { it.copy(selectedDay = day) }
        if (!hasLoaded) return
        viewModelScope.launch {
            loadNewTrains()
            requestScroll(jumping = true)
        }
    }

    /** "Show Monday" on a day with no direct trains: as the day's tile. */
    fun showNextDayWithTrains() {
        _state.value.nextDayWithTrains?.let(::dayTapped)
    }

    /**
     * Back to today and the present in one go (D49, D80): the Today tile, and the Schedule tab tapped again once Android
     * has a tab bar (TT-306). Now plays.
     */
    fun backToNow() {
        endArrival()
        val state = _state.value
        val jumping = !state.isToday
        if (jumping) {
            _state.update { it.copy(selectedDay = it.today) }
            if (hasLoaded) {
                viewModelScope.launch {
                    loadNewTrains()
                    requestScroll(jumping = true)
                    pulseNow()
                }
                return
            }
        }
        requestScroll(jumping = false)
        pulseNow()
    }

    /** The app went to the background: the moment is kept for [cameToForeground] (TT-222); the arrow on From goes. */
    fun wentToBackground() {
        if (leftViewAt == null) leftViewAt = clock.now()
        endArrival()
        if (_state.value.marksFrom) _state.update { it.copy(marksFrom = false) }
    }

    /**
     * Back in front. After more than 10 min away the timeline goes back to Now on Today (TT-222, `back_to_now` reopen);
     * a shorter time keeps the day and the scroll, and Now plays where it is (D80). Either way it is one arrival (D156).
     * [turned]: Automatic direction turned the route on this return, and the turn's load, jump and Now play were the
     * arrival (TT-315).
     */
    fun cameToForeground(turned: Boolean = false) {
        val away = leftViewAt?.let { clock.now().secondsSince(it) } ?: return
        leftViewAt = null
        hitchSent = false
        turnedThisOpen = turned
        if (!hasLoaded || turned) return
        beginArrival()
        if (away <= RETURN_TO_NOW_AFTER_SECONDS) {
            catchUp()
            pulseNow()
            return playArrival()
        }
        Analytics.track(AnalyticsEvent.backToNow("reopen"))
        val jumping = !_state.value.isToday
        if (!jumping) {
            catchUp()
            requestScroll(jumping = false)
            pulseNow()
            return playArrival()
        }
        _state.update { it.copy(today = todayNow(), selectedDay = todayNow()) }
        viewModelScope.launch {
            loadNewTrains()
            requestScroll(jumping = true)
            pulseNow()
            playArrival()
        }
    }

    /** The trains at the current clock before the arrival's scroll: what left while the app was away is drawn at rest. */
    private fun catchUp() {
        heldUpdate = false
        _state.update { it.copy(now = clock.now()) }
        resolve()
    }

    private fun requestScroll(jumping: Boolean) =
        _state.update { it.copy(cues = it.cues.copy(scroll = it.cues.scroll + 1, scrollJumps = jumping)) }

    private fun pulseNow() {
        if (!_state.value.isToday) return
        _state.update { it.copy(cues = it.cues.copy(nowPulse = it.cues.nowPulse + 1)) }
    }

    /** New trains cascade in; under the splash they wait, hidden, for its lift. */
    private fun cascade() {
        _state.update {
            if (splashCovers) it.copy(cues = it.cues.copy(holdsEntrance = true))
            else it.copy(cues = it.cues.copy(entrance = it.cues.entrance + 1, holdsEntrance = false))
        }
    }

    // The arrival (TT-293, D156)

    /** What would move the timeline waits while an arrival plays; under the splash nothing shows, so nothing waits. */
    private val holdsChanges: Boolean get() = _state.value.isArriving && !splashCovers

    private fun beginArrival() {
        if (!playsArrival) return
        arrivalTicket += 1
        restsAtLift = false
        _state.update { it.copy(isArriving = true) }
    }

    /** The arrival's scroll and cascade are asked for: it ends a moment after they start, the splash's lift on a cold start. */
    private fun playArrival() {
        if (!_state.value.isArriving) return
        if (splashCovers) {
            restsAtLift = true
            return
        }
        val ticket = arrivalTicket
        viewModelScope.launch {
            delay(ARRIVAL_REST_MS)
            if (arrivalTicket == ticket) endArrival()
        }
    }

    /** The arrival has played, or the rider took over: what waited goes in, in one pass. */
    fun endArrival() {
        if (!_state.value.isArriving) return
        arrivalTicket += 1
        restsAtLift = false
        _state.update { it.copy(isArriving = false) }
        if (!heldUpdate) return
        heldUpdate = false
        _state.update { it.copy(now = clock.now()) }
        resolve()
    }

    /** The launch splash still covers Schedule (the ride waits for it to lift before opening by itself, D130). */
    val isUnderSplash: Boolean get() = splashCovers

    /** The launch splash covers Schedule, or has lifted: held trains cascade in, Now plays and the arrival starts to rest. */
    fun setSplashCovers(covers: Boolean) {
        val lifted = splashCovers && !covers
        splashCovers = covers
        if (_state.value.underSplash != covers) _state.update { it.copy(underSplash = covers) }
        if (!lifted) return
        if (turnHeld) {
            turnHeld = false
            _state.update { it.copy(turnPlay = it.turnPlay + 1) }
        }
        if (_state.value.cues.holdsEntrance) cascade()
        if (pulsesAtLift) {
            pulsesAtLift = false
            pulseNow()
        }
        if (restsAtLift) {
            restsAtLift = false
            playArrival()
        }
    }

    // Cards

    /** A card tapped: Trip details for that train (TT-305), counted as `trip_opened` from Schedule. */
    fun openTrip(id: TripKey) {
        Analytics.track(AnalyticsEvent.tripOpened(source = "schedule", isToday = _state.value.isToday))
        Analytics.screen(AnalyticsScreen.TRIP_DETAILS)
        _state.update { it.copy(openedTrip = id, openedRoute = null) }
    }

    /**
     * The ride opens over Schedule (TT-314): the ride strip's tap, the ride's card, Settings' Demo ride or by itself on an
     * arrival; Trip details in ride mode on the ride's own [route], whatever route Schedule shows. `trip_opened` is the
     * caller's.
     */
    fun openRide(id: TripKey, route: Route) {
        Analytics.screen(AnalyticsScreen.TRIP_DETAILS)
        _state.update { it.copy(openedTrip = id, openedRoute = route) }
    }

    /**
     * A train's link (TT-306): My trains' See trains or a notification's tap shows [route] on [day], with [open]'s Trip
     * details over it when set (`trip_opened` is the caller's). Not a pick: no `route_set`. [choice] tells Automatic
     * direction who chose it: a train's link, or a widget's route link, which the look may still turn (D116).
     */
    fun land(route: Route, day: ServiceDay, open: TripKey? = null, choice: RouteChoice = RouteChoice.TRAIN_LINK) {
        endArrival()
        val before = _state.value
        val shown = maxOf(day, before.today)
        _state.update {
            it.copy(
                route = route,
                selectedDay = shown,
                openedTrip = open ?: it.openedTrip,
                openedRoute = if (open != null) null else it.openedRoute,
                notices = if (route == it.route) it.notices else emptyList(),
                marksFrom = it.marksFrom && route == it.route,
            )
        }
        if (route != before.route) routes.follow(route)
        choices?.chose(route, choice)
        if (!hasLoaded) return loadIfNeeded()
        if (route == before.route && shown == before.selectedDay) return requestScroll(jumping = false)
        viewModelScope.launch {
            loadNewTrains()
            requestScroll(jumping = true)
        }
    }

    /** Trip details closed (its close button, Android's back, a swipe down): Schedule is the screen again. */
    fun closeTrip() {
        if (_state.value.openedTrip == null) return
        Analytics.screen(AnalyticsScreen.SCHEDULE)
        _state.update { it.copy(openedTrip = null, openedRoute = null) }
    }

    /**
     * A frame on Schedule came 250 ms or more after the one before during the open's arrival or a scroll by hand
     * (TT-293, D156): `schedule_hitch`, once per open.
     */
    fun frameGap(ms: Long, scrolling: Boolean) {
        if (ms < HITCH_MS || hitchSent) return
        hitchSent = true
        val rounded = ((ms / 50.0).roundToInt() * 50)
        Analytics.track(AnalyticsEvent.scheduleHitch(if (scrolling) "scroll" else "arrival", rounded, _state.value.departures.size, turnedThisOpen))
    }

    /** The swap button (by hand): `route_swapped` with what Nearest station first stood at; the arrow on From goes. */
    fun swap() {
        val auto = choices?.swapAuto
        routes.swap(auto)
        _state.update { it.copy(marksFrom = false) }
        routes.route.value?.let { choices?.chose(it, RouteChoice.BY_HAND) }
    }

    // Station picker (D54)

    /** A station row tapped: the picker opens for that field, or moves to it while open. */
    fun openPicker(field: Field) {
        endArrival()
        _picker.value?.takeIf { it.state.value.isPicking }?.let {
            it.open(field)
            return
        }
        val form = RouteForm(_state.value.route, stations, routes.recents, haptics)
        // The stations first, then the picker, so the list arrives whole.
        viewModelScope.launch {
            form.loadStations()
            form.open(field)
            _picker.value = form
        }
    }

    fun closePicker() {
        _picker.value?.closeStations()
    }

    /** A station row: a pick that completes the route shows it at once. */
    fun pick(station: Station) {
        val form = _picker.value ?: return
        if (form.pick(station)) apply(form)
    }

    /** The keyboard's Done: the first match, as a tap on it. */
    fun pickFirstMatch() {
        val form = _picker.value ?: return
        if (form.pickFirstMatch()) apply(form)
    }

    /** A Recent route row. */
    fun choose(route: Route) {
        _picker.value?.choose(route)
        showByHand(route)
    }

    private fun apply(form: RouteForm) {
        viewModelScope.launch { form.route()?.let(::showByHand) }
    }

    private fun showByHand(route: Route) {
        if (route != _state.value.route) _state.update { it.copy(marksFrom = false) }
        routes.show(route)
        choices?.chose(route, RouteChoice.BY_HAND)
    }

    // Automatic direction's turn (the iPhone's `turn(_:while:)`, TT-235, D116; TT-315)

    override val route: Route? get() = _state.value.route

    override val isToday: Boolean get() = _state.value.isToday

    override val nextTrain: Departure?
        get() = _state.value.let { state -> state.departures.firstOrNull { it.id == state.nextDepartureId } }

    /**
     * Turns the route round with no haptic and no event: the other direction's trains are read first, while the old ones
     * show, [stillMay] is asked once they are in, and then in one step the route turns, its trains go on screen straight
     * from the timetable (live status fills in from the load after it), the cards cascade in, the timeline jumps to Now
     * and Now plays. A turn never empties the timeline. False when nothing turned; with no timetable to read, a turn by
     * itself is not made (Undo and Switch then turn through a load of new trains).
     */
    override suspend fun turn(kind: RouteTurnKind, stillMay: () -> Boolean): Boolean {
        val route = _state.value.route ?: return false
        val turned = Route(route.to, route.from, route.line)
        if (!hasLoaded) {
            if (!stillMay()) return false
            setTurned(turned, route, kind)
            return true
        }
        val day = _state.value.selectedDay
        val trips = runCatching { repository.trips(turned, day) }.getOrNull()
        val nextDay = if (trips != null && trips.isEmpty()) firstDayWithTrains(after = day, turned) else null
        // Another route or day was chosen while the trains were read: that choice stands.
        if (route != _state.value.route || day != _state.value.selectedDay) return false
        if (trips == null) {
            if (kind == RouteTurnKind.BY_ITSELF || !stillMay()) return false
            setTurned(turned, route, kind)
            loadNewTrains()
            requestScroll(jumping = true)
            pulseNow()
            return true
        }
        if (!stillMay()) return false
        // The turn is an arrival of its own, or this open's (D156): its live status waits until it has played.
        beginArrival()
        val old = loaded?.takeIf { it.day == day }
        setTurned(turned, route, kind)
        // An older load of new trains can neither hide these nor end a wait for them.
        newTrainsTicket += 1
        _state.update {
            it.copy(awaitsNewTrains = false, newTrainsAreSlow = false, timetableFailed = false, nextDayWithTrains = nextDay, now = clock.now())
        }
        loaded = Loaded(day, turned, trips, LiveSnapshot(updatedAt = old?.live?.updatedAt, isOffline = old?.live?.isOffline ?: false))
        cascade()
        resolve()
        requestScroll(jumping = true)
        if (splashCovers) pulsesAtLift = true else pulseNow()
        playArrival()
        load()
        return true
    }

    /** The route turned: saved and recorded, the card's calm swap (held under the splash) and, unless an Undo, the arrow. */
    private fun setTurned(turned: Route, from: Route, kind: RouteTurnKind) {
        turns += 1
        if (kind == RouteTurnKind.BY_ITSELF) turnedThisOpen = true
        if (splashCovers) turnHeld = true
        _state.update {
            it.copy(
                route = turned,
                notices = emptyList(),
                turnPlay = if (splashCovers) it.turnPlay else it.turnPlay + 1,
                marksFrom = kind != RouteTurnKind.UNDONE,
            )
        }
        routes.turn(turned)
    }

    // Line notices (TT-132, TT-266)

    fun openNotices() {
        if (_state.value.shownNotices.isEmpty()) return
        Analytics.screen(AnalyticsScreen.LINE_NOTICES)
        _state.update { it.copy(noticesOpen = true) }
    }

    fun closeNotices() = _state.update { it.copy(noticesOpen = false) }

    /** Hides the notice and the copies merged into it until a notice with a new id arrives; the sheet goes with the last. */
    fun dismissNotice(id: String) {
        val notice = _state.value.notices.firstOrNull { it.id == id }
        (notice?.allIds ?: listOf(id)).forEach(dismissed::dismiss)
        _state.update { state ->
            val left = state.notices.filterNot { it.id == id }
            state.copy(notices = left, noticesOpen = state.noticesOpen && left.isNotEmpty())
        }
    }

    companion object {
        const val PAST_DAY_COUNT = 7
        /** The strip's days from Today before the timetable's last day is known. */
        const val DAY_COUNT = 14
        /** At most this many days from Today, however far the timetable runs. */
        const val MAX_DAY_COUNT = 42

        /** Live status again every 30 s while Schedule shows (TT-131). */
        const val LIVE_POLL_MS = 30_000L
        /** Another day's trains taking longer than this show the skeleton. */
        const val SLOW_NEW_TRAINS_MS = 400L
        /** The arrival rests once its cascade has played (`CascadeMotion`'s 1.16 s and a beat). */
        const val ARRIVAL_REST_MS = 1_260L
        /** A train the clock says left longer ago than this is drawn at rest: the app was away when it left. */
        const val DEPARTURE_PLAY_WINDOW_SECONDS = 60.0
        /** Back after longer than this out of view, Schedule goes back to Now (TT-222). */
        const val RETURN_TO_NOW_AFTER_SECONDS = 600.0
        const val HITCH_MS = 250L
    }
}
