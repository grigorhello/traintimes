package ca.traintimes.app.tripdetails

import ca.traintimes.app.ride.OnBoard
import ca.traintimes.shared.onboard.RideEndSurface
import ca.traintimes.shared.onboard.WrongTrainSurface
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.alerts.AlertBellModel
import ca.traintimes.app.alerts.AlertRules
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.app.schedule.BoardingShown
import ca.traintimes.app.share.TrainSharing
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.alerts.AlertRuleState
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.TrainTag
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.TripStop
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.hasLeft
import ca.traintimes.shared.rules.isBoarding
import ca.traintimes.shared.rules.isUsable
import ca.traintimes.shared.rules.resolve
import ca.traintimes.shared.schedule.ScheduleRepository
import ca.traintimes.shared.share.SharedTrain
import kotlin.time.Instant
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Opens directions to a station (the iPhone's `MapsOpening`): on Android the rider's default maps app (D164 (g)). */
fun interface MapsOpening {
    fun openDirections(name: String, place: GeoPoint)
}

/**
 * Trip details (the iPhone's `TripDetailsViewModel`, TT-274, D142): one train's top card, fact lines and stops, its
 * status resolved by the shared rules at the sheet's clock. It lives as long as its sheet: [run] loads it and keeps it
 * current while the sheet shows (live status every 30 s, the countdown each second while it counts), and stops with it.
 * My trains (TT-306), Share (TT-311) and "I'm on board" with ride mode (TT-314) are here.
 */
class TripDetailsViewModel(
    val key: TripKey,
    val route: Route,
    private val repository: ScheduleRepository,
    private val clock: AppClock,
    private val haptics: HapticPlaying,
    private val maps: MapsOpening,
    private val boardingShown: BoardingShown = BoardingShown(),
    /** Trip details' own bells model (the iPhone's `bells.sibling()`, TT-306): My trains on this page; none without it. */
    val bells: AlertBellModel? = null,
    /** The alert My trains opened the page from (its `Jump`), held by id; else the one lookup's (D70). */
    private val alertId: String? = null,
    /** The header's share button (TT-311): Android's share sheet; none without it. */
    private val sharing: TrainSharing? = null,
    /** The ride (TT-314): "I'm on board" and ride mode; none without it. */
    val onBoard: OnBoard? = null,
) {
    data class State(
        val key: TripKey,
        val route: Route,
        val now: Instant,
        /** False until the first load is in: the page waits under the header. */
        val isLoaded: Boolean = false,
        val departure: Departure? = null,
        /** The day's trains on the route, for the next train under a cancelled one. */
        val departures: List<Departure> = emptyList(),
        val stops: List<TripStop> = emptyList(),
        val freshness: Freshness? = null,
        val hasPlatformSource: Boolean = false,
        val nextDepartureId: TripKey? = null,
        /** The My train sheet is up (D142). */
        val myTrainOpen: Boolean = false,
        /** The first ride's location sheet is up (D60, TT-314). */
        val rideIntroOpen: Boolean = false,
    ) {
        /** The train's own service day is today (3 AM to 3 AM). */
        val isToday: Boolean get() = key.serviceDay == ServiceDay.containing(now)

        /** The hero counts down: the next usable train today (My trains' and the ride's countdowns come later). */
        val showsCountdown: Boolean get() = departure != null && departure.id == nextDepartureId

        /** The sheet follows the clock each second while its countdown runs, also while the train stands past its time. */
        val followsClock: Boolean get() = departure?.let { it.id == nextDepartureId && !it.hasLeft(now) } ?: false

        /** The stop list shows live times only while the trip rests on fresh live data and every stop has an estimate. */
        val hasLiveStops: Boolean
            get() = departure?.expectedDeparture != null && stops.isNotEmpty() && stops.all { it.isSkipped || it.expected != null }

        /**
         * The departure station while directions to it help (TT-188, D64): the train has not left it (`BoardingRule`), it
         * calls there, and the station has a place.
         */
        val directionsStation: Station?
            get() {
                val departure = departure ?: return null
                if (!departure.isUsable || departure.hasLeft(now)) return null
                return stops.firstOrNull()?.station?.takeIf { it.place != null }
            }

        /**
         * The train the header's share button sends (the iPhone's `sharedTrain()`, TT-291, D160): one still to leave that
         * runs, with its scheduled departure and its arrival as expected now; null hides the button. The ride's comes
         * with ride mode (TT-314).
         */
        val sharedTrain: SharedTrain?
            get() {
                val departure = departure ?: return null
                if (!departure.isUsable || departure.hasLeft(now)) return null
                val trip = departure.trip
                return SharedTrain(key, route.from, route.to, trip.scheduledDeparture, departure.expectedArrival ?: trip.scheduledArrival, isRiding = false)
            }

        /** The top card; null before the trip is in. */
        fun hero(formatter: TimeFormatter): DepartureHero? {
            val departure = departure ?: return null
            val next = if (departure.isUsable || !isToday) {
                null
            } else {
                departures.firstOrNull { it.isUsable && it.departureTime > departure.departureTime && !it.hasLeft(now) }
            }
            return DepartureHero.of(
                departure, now,
                showsCountdown = showsCountdown,
                pillPulses = hasPlatformSource && freshness?.isLive == true,
                isToday = isToday,
                atDay = DepartureHero.atDay(key.serviceDay, ServiceDay.containing(now)),
                nextTrain = next?.let { formatter.time(it.departureTime) },
                formatter = formatter,
            )
        }

        /** The fact lines and the stops card; null before the trip is in. */
        fun details(formatter: TimeFormatter): TripDetails? {
            val departure = departure ?: return null
            val trip = departure.trip
            val isLive = hasLiveStops
            val isTrainCancelled = departure.status is TrainStatus.Cancelled
            // A late departure carries both times: the expected one in delay-ink, the scheduled one struck.
            val isDelayed = departure.expectedDeparture?.let { (it - trip.scheduledDeparture).inWholeSeconds >= 60 } ?: false
            val departureTime = TripDetails.time(departure.expectedDeparture, trip.scheduledDeparture, formatter)
            val arrivalTime = TripDetails.time(departure.expectedArrival, trip.scheduledArrival, formatter)
            val arrival = departure.expectedArrival ?: trip.scheduledArrival
            val last = stops.lastIndex
            var rows = stops.mapIndexed { index, stop ->
                val time = when (index) {
                    0 -> departureTime
                    last -> arrivalTime
                    else -> TripDetails.time(if (isLive) stop.expected else null, stop.scheduled, formatter)
                }
                TripDetails.Stop(
                    id = stop.id, name = stop.station.name, time = time, isEnd = index == 0 || index == last, isSkipped = stop.isSkipped,
                    lacksStepFree = stop.station.isStepFree == false && !stop.isSkipped && !isTrainCancelled,
                )
            }
            if (rows.size < 2) {
                // The stops did not load: the route's two stations.
                rows = listOf(
                    TripDetails.Stop(route.from.id, route.from.name, departureTime, isEnd = true, isSkipped = false),
                    TripDetails.Stop(route.to.id, route.to.name, arrivalTime, isEnd = true, isSkipped = false),
                )
            }
            return TripDetails(
                departure = if (isDelayed) departureTime else TripDetails.Time(departureTime.value),
                arrival = arrivalTime,
                isExpress = TrainTag.EXPRESS in trip.tags && !isTrainCancelled,
                bikes = if (isTrainCancelled) null else trip.bikes,
                rideLine = formatter.tripLength(departure.departureTime, arrival),
                isTrainCancelled = isTrainCancelled,
                hasDeparted = departure.isUsable && departure.hasLeft(now),
                stops = rows,
                skips = if (isTrainCancelled) emptyList() else TripDetails.skips(rows, route.line?.id),
                showsDirections = directionsStation != null,
            )
        }
    }

    private val _state = MutableStateFlow(State(key, route, clock.now()))
    val state: StateFlow<State> = _state.asStateFlow()

    private var trips: List<Trip> = emptyList()
    private var live: LiveSnapshot = LiveSnapshot.EMPTY
    private var stops: List<TripStop> = emptyList()
    private val feels = WatchedTrainFeel()

    /** While the sheet shows: a load, then live status again every 30 s; the countdown each second while it counts. */
    suspend fun run() = coroutineScope {
        launch {
            while (isActive) {
                // Live data left on screen ages first, so it never shows as live while the next fetch runs (D13).
                if (_state.value.isLoaded) resolve()
                load()
                delay(REFRESH_MS)
            }
        }
        launch {
            while (isActive) {
                delay(TICK_MS)
                if (_state.value.followsClock) resolve()
            }
        }
    }

    /** The day's trips on the route, today's live status and the trip's stops, then the status at the clock. */
    suspend fun load() {
        val day = key.serviceDay
        val isToday = day == ServiceDay.containing(clock.now())
        trips = runCatching { repository.trips(route, day) }.getOrDefault(emptyList())
        live = if (isToday) runCatching { repository.liveStatus(route, day) }.getOrDefault(LiveSnapshot.EMPTY) else LiveSnapshot.EMPTY
        stops = runCatching { repository.stops(key, route) }.getOrDefault(emptyList())
        resolve()
    }

    /** The trip's status from the last load at the current clock, and which train is next (the timeline cards' rule). */
    fun resolve() {
        val now = clock.now()
        val isToday = key.serviceDay == ServiceDay.containing(now)
        val freshness = if (isToday) Freshness.of(live, now) else Freshness.ScheduledOnly
        val departures = Departure.resolve(trips, if (isToday) live else LiveSnapshot.EMPTY, freshness, isToday)
        val departure = departures.firstOrNull { it.id == key }
        _state.value = _state.value.copy(
            now = now,
            isLoaded = true,
            departure = departure,
            departures = departures,
            stops = stops,
            freshness = freshness,
            hasPlatformSource = isToday && live.hasPlatformSource,
            // The next train is the first that has not left (`BoardingRule`): one standing past its time is still next.
            nextDepartureId = if (isToday) departures.firstOrNull { it.isUsable && !it.hasLeft(now) }?.id else null,
        )
        if (departure == null) return
        // An open sheet watches its train (D100): Warning as it turns late or cancelled, Rail joint as it starts boarding.
        feels.moment(departure, now)?.let(haptics::play)
        if (departure.isBoarding(now)) boardingShown.shown(departure, now, surface = "trip")
    }

    // My trains (TT-274, D142 on Android, TT-306)

    /** What the page's My trains button shows (the iPhone's `MyTrainControl`). */
    sealed interface MyTrainControl {
        /** Not in My trains: "Add to My trains". */
        data object Add : MyTrainControl

        /** In My trains: its days lit (a Repeat alert's), or none for one day; [isOff] while switched off. */
        data class Saved(val rule: AlertRule, val days: List<Int>, val isOff: Boolean) : MyTrainControl
    }

    /** The alert behind this train: the one My trains opened it from, else the one lookup's, switched on or off. */
    fun alertRule(snapshot: AlertRules.Snapshot): AlertRule? {
        alertId?.let { id -> snapshot.rules.firstOrNull { it.id == id }?.let { return it } }
        val trip = _state.value.departure?.trip ?: return null
        return snapshot.alert(trip, route)
    }

    /** None while the train is unknown, or once a train not in My trains has left or is cancelled. */
    fun myTrainControl(state: State, snapshot: AlertRules.Snapshot, bells: AlertBellModel.State): MyTrainControl? {
        if (this.bells == null) return null
        val departure = state.departure ?: return null
        val rule = alertRule(snapshot)
        if (rule == null) {
            val today = ServiceDay.containing(state.now)
            val left = state.key.serviceDay < today || (state.isToday && departure.hasLeft(state.now))
            return if (departure.isUsable && !left) MyTrainControl.Add else null
        }
        val days = bells.wanted?.takeIf { it.ruleId == rule.id }?.days
            ?: if (rule.kind == AlertRule.Kind.REPEATING) rule.weekdays else emptyList()
        val isOff = bells.switching?.takeIf { it.first == rule.id }?.let { !it.second } ?: rule.paused
        return MyTrainControl.Saved(rule, days, isOff)
    }

    /** "Add to My trains": the bell's tap (its feels and permission rule, D72); once kept and on, the My train sheet. */
    fun addToMyTrains() {
        val bells = bells ?: return
        val trip = _state.value.departure?.trip ?: return
        bells.tap(trip, route).invokeOnCompletion {
            val rule = bells.rules.alert(trip, route) ?: return@invokeOnCompletion
            if (rule.paused || bells.rules.state(rule) != AlertRuleState.ON) return@invokeOnCompletion
            openMyTrain(source = "add")
        }
    }

    /** "In My trains": the My train sheet (`my_train_sheet_opened`). */
    fun openMyTrain(source: String = "saved") {
        val bells = bells ?: return
        val rule = alertRule(bells.rules.snapshot.value) ?: return
        Analytics.track(AnalyticsEvent.myTrainSheetOpened(source, form = "button", repeats = rule.kind == AlertRule.Kind.REPEATING))
        _state.value = _state.value.copy(myTrainOpen = true)
    }

    fun closeMyTrain() {
        _state.value = _state.value.copy(myTrainOpen = false)
    }

    /** A day circle: D142's one-day rule, Tick, saved in turn. */
    fun tapMyTrainDay(day: Int) {
        val bells = bells ?: return
        val trip = _state.value.departure?.trip ?: return
        val rule = alertRule(bells.rules.snapshot.value) ?: return
        bells.tapDay(day, rule.id, trip, route)
    }

    /** The sheet's Turn on for a switched-off train: Rail joint once kept. */
    fun turnMyTrainOn() {
        val bells = bells ?: return
        val trip = _state.value.departure?.trip ?: return
        val rule = alertRule(bells.rules.snapshot.value) ?: return
        bells.setSwitch(true, rule.id, trip, route, feel = HapticFeel.RAIL_JOINT)
    }

    /** "Remove from My trains": Drop, `alert_removed` from Trip details, and the Removed capsule with Undo. */
    fun removeAlert() {
        val bells = bells ?: return
        val rule = alertRule(bells.rules.snapshot.value) ?: return
        bells.remove(rule, _state.value.departure?.trip, route)
        closeMyTrain()
    }

    // The ride (TT-171, D60, D63; TT-314)

    /**
     * "I'm on board" shows (the iPhone's `showsOnBoardButton`): a ride can start, this train is not the one ridden, and
     * today's train runs from 20 min before it leaves until it reaches your stop.
     */
    fun showsOnBoard(state: State, riding: TripKey?): Boolean {
        val onBoard = onBoard ?: return false
        if (!onBoard.canStart || riding == key || !state.isToday) return false
        val departure = state.departure ?: return false
        if (!departure.isUsable) return false
        val arrival = departure.expectedArrival ?: departure.trip.scheduledArrival
        return state.now >= departure.departureTime.plusSeconds(-BOARDING_LEAD_SECONDS) && state.now < arrival
    }

    /** "I'm on board": the first time Android will ask for location, the app's sheet first; else Rail joint and the ride. */
    fun onBoardTapped() {
        val onBoard = onBoard ?: return
        if (onBoard.asksForLocation) {
            _state.value = _state.value.copy(rideIntroOpen = true)
            return
        }
        haptics.play(HapticMoment.ON_BOARD)
        onBoard.launchStart(key, route)
    }

    /** The location sheet's Allow location: the ride starts and Android asks; Rail joint once it runs. */
    fun rideIntroAllowed() {
        _state.value = _state.value.copy(rideIntroOpen = false)
        onBoard?.launchStart(key, route) { started -> if (started) haptics.play(HapticMoment.ON_BOARD) }
    }

    /** Not now, or the sheet swiped away: no ride. */
    fun rideIntroClosed() {
        _state.value = _state.value.copy(rideIntroOpen = false)
    }

    /** End ride or Done (their Tap played): the ride ends and the sheet closes itself. */
    fun endRide() {
        onBoard?.end()
    }

    /** Not on it (its Tap played), the first 10 min of a ride that started by itself (TT-316, D177): ended and declined. */
    fun notOnIt() {
        onBoard?.notOnIt(RideEndSurface.RIDE)
    }

    /** The wrong train warning's "I’m fine" on the ride screen (TT-317): Tap, then the warning goes and the hero is back. */
    fun wrongTrainFine() {
        onBoard?.wrongTrainFine(WrongTrainSurface.RIDE)
    }

    /** Its "Trains from …": Tap, the ride ends (the sheet closes itself) and Schedule turns to the way back. */
    fun wrongTrainTrains() {
        onBoard?.wrongTrainTrains(WrongTrainSurface.RIDE)
    }

    /** The page shows its share button while the train can be shared. */
    val sharesTrains: Boolean get() = sharing != null

    /**
     * The share button (its Tap played): Android's share sheet with the train's words and link (`train_share_opened`;
     * `train_shared` once the sheet picks an app).
     */
    fun share(formatter: TimeFormatter) {
        val sharing = sharing ?: return
        val train = _state.value.sharedTrain ?: return
        val surface = if (train.isRiding) "ride" else "trip"
        Analytics.track(AnalyticsEvent.trainShareOpened(surface, riding = false))
        sharing.share(train.text(formatter), train.url, surface)
    }

    /** The fold row: every stop opens or folds again, with Tick (`trip_stops_toggled`). */
    fun stopsToggled(open: Boolean, stops: Int) {
        haptics.play(HapticMoment.DAY)
        Analytics.track(AnalyticsEvent.tripStopsToggled(open, stops))
    }

    /** The Directions button (its Tap played): the departure station in the rider's default maps app (D164 (g)). */
    fun openDirections() {
        val station = _state.value.directionsStation ?: return
        val place = station.place ?: return
        Analytics.track(AnalyticsEvent.directionsOpened())
        maps.openDirections(station.name, place)
    }

    companion object {
        /** Live status again every 30 s while the sheet shows (the iPhone's `foregroundRefreshSeconds`). */
        const val REFRESH_MS = 30_000L
        const val TICK_MS = 1_000L

        /** "I'm on board" shows from this long before the train leaves (the iPhone's `boardingLead`). */
        const val BOARDING_LEAD_SECONDS = 20 * 60.0
    }
}

/**
 * The one moment to play as an open sheet's train changes (the iPhone's `WatchedTrainFeels` for one train, D100): Warning
 * when it turns late or cancelled, Rail joint when it starts boarding, once each; the first look only marks it. Offline,
 * stale or timetable-only says nothing new, so coming back online does not warn again about a train already late.
 */
internal class WatchedTrainFeel {
    private data class Mark(val trouble: Int, val boarding: Boolean)

    private var seen: Mark? = null

    fun moment(departure: Departure, now: Instant): HapticMoment? {
        val old = seen
        val trouble = when (departure.status) {
            is TrainStatus.Cancelled -> 2
            is TrainStatus.Delayed -> 1
            TrainStatus.OnTime -> 0
            else -> old?.trouble ?: 0
        }
        // Once boarding it stays marked: a position that goes stale for a poll and comes back does not play it again.
        val mark = Mark(trouble, old?.boarding == true || departure.isBoarding(now))
        seen = mark
        if (old == null) return null
        return when {
            mark.trouble > old.trouble -> HapticMoment.LATE
            mark.boarding && !old.boarding -> HapticMoment.BOARDING
            else -> null
        }
    }
}
