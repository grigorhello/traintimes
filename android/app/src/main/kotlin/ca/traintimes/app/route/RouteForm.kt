package ca.traintimes.app.route

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.rules.StationSuggestions
import ca.traintimes.shared.rules.StationSuggestions.Field
import ca.traintimes.shared.schedule.StationRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The route form and its inline station picker (the iPhone's `RouteFormViewModel`, TT-161, D54): one per picker opened
 * on Schedule, where a pick that completes the route applies at once (`route` given), and one behind the first launch's
 * "Search stations", where "Show trains" applies it. The lists are `StationSuggestions` in `kmp/`.
 */
class RouteForm(
    route: Route?,
    private val repository: StationRepository,
    private val recents: RecentRoutes,
    private val haptics: HapticPlaying,
) {
    data class State(
        val from: Station? = null,
        val to: Station? = null,
        val stations: List<Station> = emptyList(),
        val isPicking: Boolean = false,
        val field: Field = Field.FROM,
        val query: String = "",
        val recents: List<Route> = emptyList(),
        val current: Route? = null,
    ) {
        /** What the picker lists now. */
        val lists: StationSuggestions by lazy { StationSuggestions(stations, recents, current, from, to, field, query) }
        val isSameStation: Boolean get() = from != null && from.id == to?.id
        val canShowTrains: Boolean get() = from != null && to != null && !isSameStation
        val canSwap: Boolean get() = from != null || to != null
        /** The picked field's station, the search field's grey hint. */
        val pickingStationName: String? get() = (if (this.field == Field.FROM) from else to)?.name
    }

    private val current = route
    private val _state = MutableStateFlow(State(from = route?.from, to = route?.to, recents = recents.routes, current = route))
    val state: StateFlow<State> = _state.asStateFlow()

    /** On Schedule a pick that completes the route shows it at once; on first use "Show trains" does. */
    val appliesAtOnce: Boolean get() = current != null

    suspend fun loadStations() {
        if (_state.value.stations.isNotEmpty()) return
        val list = runCatching { repository.stations() }.getOrDefault(emptyList())
        _state.update { it.copy(stations = list) }
    }

    /** The first launch's step 2 hands over with Union already in its row. */
    fun preset(from: Station?, to: Station?) = _state.update { it.copy(from = from, to = to) }

    fun open(field: Field) = _state.update { it.copy(field = field, query = "", isPicking = true) }

    fun closeStations() = _state.update { it.copy(isPicking = false, query = "") }

    fun setQuery(text: String) = _state.update { it.copy(query = text) }

    /**
     * Fills the picked field. From picked with To still empty moves on to To. Returns true when the pick completed a
     * route that applies at once (Schedule). The other field's station cannot be picked.
     */
    fun pick(station: Station): Boolean {
        val state = _state.value
        if (state.lists.isTaken(station)) return false
        if (state.field == Field.FROM) {
            if (state.to == null) {
                _state.update { it.copy(from = station, field = Field.TO, query = "") }
                return false
            }
            _state.update { it.copy(from = station, isPicking = false, query = "") }
        } else {
            _state.update { it.copy(to = station, isPicking = false, query = "") }
        }
        return appliesAtOnce && _state.value.canShowTrains
    }

    /** A Recent route: both stations at once. */
    fun choose(route: Route) = _state.update { it.copy(from = route.from, to = route.to, isPicking = false, query = "") }

    /** The keyboard's Done: the first station the text finds. */
    fun pickFirstMatch(): Boolean {
        val station = _state.value.lists.firstMatch ?: return false
        return pick(station)
    }

    /** The form's swap button (first use); Schedule's swaps the route itself. */
    fun swap() {
        Analytics.track(AnalyticsEvent.routeSwapped())
        haptics.play(HapticMoment.SWAP)
        _state.update { it.copy(from = it.to, to = it.from) }
    }

    /** The picked route with the line that serves both stations; null until it can show trains. */
    suspend fun route(): Route? {
        val state = _state.value
        if (!state.canShowTrains) return null
        val from = state.from ?: return null
        val to = state.to ?: return null
        return runCatching { repository.route(from, to) }.getOrDefault(Route(from, to, null))
    }
}
