package ca.traintimes.app.alerts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.rules.Freshness
import ca.traintimes.shared.rules.hasLeft
import ca.traintimes.shared.rules.isUsable
import ca.traintimes.shared.rules.resolve
import ca.traintimes.shared.schedule.ScheduleRepository
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The My trains tab (the iPhone's `AlertsViewModel`, TT-253, D129, D133): each alert as Schedule's card for its next
 * train, under its route; the bell switches it on or off; See trains shows its route and day on Schedule; a card opens
 * Trip details. With none, the next three trains of Schedule's route today with real bells. It also holds the one
 * [bells] model Schedule's cards and the tab share (D71).
 */
class AlertsViewModel(
    val rules: AlertRules,
    private val repository: ScheduleRepository,
    private val clock: AppClock,
    private val haptics: HapticPlaying,
    /** Schedule's route, for the empty tab's suggestions. */
    private val shownRoute: () -> Route?,
    bells: AlertBellModel? = null,
) : ViewModel() {
    val bells: AlertBellModel = bells ?: AlertBellModel(rules, haptics, viewModelScope)

    data class State(
        val today: ServiceDay,
        val now: Instant,
        val sections: List<Section> = emptyList(),
        val suggestions: Suggestions? = null,
        val isLoaded: Boolean = false,
        /** The train a card tap opened, with the alert behind it. */
        val opened: Opened? = null,
    ) {
        val isEmpty: Boolean get() = sections.isEmpty()
    }

    data class Section(val route: Route, val items: List<Item>)

    data class Item(val rule: AlertRule, val body: Body) {
        val id: String get() = rule.id
    }

    sealed interface Body {
        /** Its next train: today's until it has left, then the next day it rings. */
        data class Train(val departure: Departure, val day: ServiceDay) : Body
        /** No train on its days in the timetable (or none loaded yet). */
        data object NoTrain : Body
    }

    data class Suggestions(val route: Route, val departures: List<Departure>)

    data class Opened(val key: TripKey, val route: Route, val alertId: String?)

    /** See trains: Schedule shows [route] on [day]. */
    data class Jump(val route: Route, val day: ServiceDay, val key: TripKey?)

    private val _state = MutableStateFlow(State(today = ServiceDay.containing(clock.now()), now = clock.now()))
    val state: StateFlow<State> = _state.asStateFlow()

    /** Trips by route and day, read once per visit; today's live status with them. */
    private val trips = mutableMapOf<Pair<String, ServiceDay>, List<Trip>>()
    private val live = mutableMapOf<String, LiveSnapshot>()

    /** Loads on show and every 30 s while the tab is in front (the view runs it). */
    suspend fun run() {
        trips.clear()
        live.clear()
        while (true) {
            load()
            delay(REFRESH_MS)
            live.clear()
        }
    }

    suspend fun load() {
        val now = clock.now()
        val today = ServiceDay.containing(now)
        if (today != _state.value.today) trips.clear()
        // By time of day, as on the iPhone.
        val listed = listedRules(rules.rules, today, now).sortedWith(compareBy({ ServiceDay.minutesIntoServiceDay(it.scheduledDeparture) }, { it.id }))
        val sections = mutableListOf<Section>()
        for (rule in listed) {
            val route = rule.route
            val item = Item(rule, nextTrain(rule, route, today, now))
            val index = sections.indexOfFirst { it.route.from.id == route.from.id && it.route.to.id == route.to.id }
            if (index < 0) sections += Section(route, listOf(item)) else sections[index] = sections[index].copy(items = sections[index].items + item)
        }
        val suggestions = if (sections.isEmpty()) suggestions(today, now) else null
        _state.update { it.copy(today = today, now = now, sections = sections, suggestions = suggestions, isLoaded = true) }
    }

    /** A one-day alert whose train has left is hidden, never deleted here. */
    private fun listedRules(all: List<AlertRule>, today: ServiceDay, now: Instant): List<AlertRule> = all.filter { rule ->
        when (rule.kind) {
            AlertRule.Kind.REPEATING -> true
            AlertRule.Kind.THIS_TRIP -> {
                val day = rule.trip?.serviceDay ?: return@filter false
                day > today || (day == today && rule.scheduledDeparture.plusSeconds(HIDE_AFTER_SECONDS) > now)
            }
        }
    }

    private suspend fun nextTrain(rule: AlertRule, route: Route, today: ServiceDay, now: Instant): Body {
        val days = when (rule.kind) {
            AlertRule.Kind.THIS_TRIP -> listOfNotNull(rule.trip?.serviceDay)
            AlertRule.Kind.REPEATING -> (0..7).map(today::adding).filter { it.isoWeekday in rule.weekdays }
        }
        for (day in days) {
            val trip = trips(route, day).firstOrNull { rule.covers(it, route) || (rule.kind == AlertRule.Kind.THIS_TRIP && it.key.tripId == rule.tripId) }
                ?: continue
            val departure = resolve(trip, route, day, today, now)
            if (day == today && rule.kind == AlertRule.Kind.REPEATING && departure.hasLeft(now)) continue
            return Body.Train(departure, day)
        }
        return Body.NoTrain
    }

    private suspend fun suggestions(today: ServiceDay, now: Instant): Suggestions? {
        val route = shownRoute() ?: return null
        val departures = trips(route, today)
            .map { resolve(it, route, today, today, now) }
            .filter { it.isUsable && !it.hasLeft(now) }
            .take(SUGGESTIONS)
        return Suggestions(route, departures)
    }

    private suspend fun trips(route: Route, day: ServiceDay): List<Trip> {
        val key = "${route.from.id}>${route.to.id}" to day
        trips[key]?.let { return it }
        val read = attempt { repository.trips(route, day) } ?: return emptyList()
        trips[key] = read
        return read
    }

    private suspend fun resolve(trip: Trip, route: Route, day: ServiceDay, today: ServiceDay, now: Instant): Departure {
        if (day != today) return Departure.resolve(listOf(trip), LiveSnapshot.EMPTY, Freshness.ScheduledOnly, isToday = false).first()
        val key = "${route.from.id}>${route.to.id}"
        val snapshot = live[key] ?: (attempt { repository.liveStatus(route, today) } ?: LiveSnapshot.EMPTY).also { live[key] = it }
        return Departure.resolve(listOf(trip), snapshot, Freshness.of(snapshot, now), isToday = true).first()
    }

    /** Every return to the app: the permission read again, the server's states, and a bell left for Settings. */
    fun cameToForeground() {
        rules.refreshPermission()
        viewModelScope.launch { rules.refresh() }
        bells.cameBack()
    }

    // Taps

    /** A card's bell: the alert switched off or on again (Rail joint on, Tap off; Fail and the capsule on a failure). */
    fun tapBell(item: Item) {
        val train = item.body as? Body.Train ?: return
        val isOn = bells.isSwitchedOn(item.rule)
        bells.setSwitch(!isOn, item.rule.id, train.departure.trip, item.rule.route, feel = if (isOn) HapticFeel.TAP else HapticFeel.RAIL_JOINT)
    }

    /** A suggestion's bell: Schedule's bell on Schedule's route. */
    fun tapSuggestion(departure: Departure) {
        val route = _state.value.suggestions?.route ?: return
        bells.tap(departure.trip, route)
    }

    /** See trains: Tick, `alert_shown_in_schedule`, and where Schedule lands. */
    fun seeTrains(item: Item): Jump {
        haptics.play(HapticMoment.TAB)
        val state = _state.value
        val train = item.body as? Body.Train
        val day = train?.day ?: item.rule.nextRingDay(state.today, state.now)
        val routeChanged = shownRoute()?.let { it.from.id != item.rule.origin.id || it.to.id != item.rule.destination.id } ?: true
        Analytics.track(AnalyticsEvent.alertShownInSchedule(isToday = day == state.today, routeChanged = routeChanged, isOn = !item.rule.paused))
        return Jump(item.rule.route, day, train?.departure?.id)
    }

    /** The empty tab's See trains: Schedule as it is. */
    fun seeTrainsEmpty() {
        haptics.play(HapticMoment.TAB)
    }

    /** A card tapped: Trip details for its train, `trip_opened` from the tab. */
    fun open(item: Item) {
        val train = item.body as? Body.Train ?: return
        Analytics.track(AnalyticsEvent.tripOpened(source = "alerts", isToday = train.day == _state.value.today))
        Analytics.screen(AnalyticsScreen.TRIP_DETAILS)
        _state.update { it.copy(opened = Opened(train.departure.id, item.rule.route, item.rule.id)) }
    }

    fun openSuggestion(departure: Departure) {
        val route = _state.value.suggestions?.route ?: return
        Analytics.track(AnalyticsEvent.tripOpened(source = "alerts", isToday = true))
        Analytics.screen(AnalyticsScreen.TRIP_DETAILS)
        _state.update { it.copy(opened = Opened(departure.id, route, null)) }
    }

    fun closeTrip() {
        if (_state.value.opened == null) return
        Analytics.screen(AnalyticsScreen.ALERTS)
        _state.update { it.copy(opened = null) }
    }

    companion object {
        const val REFRESH_MS = 30_000L
        const val SUGGESTIONS = 3
        /** A one-day alert stays listed until 2 h after its scheduled time; its train has long left by then. */
        const val HIDE_AFTER_SECONDS = 2 * 3600.0
    }
}

private suspend fun <T> attempt(block: suspend () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
