package ca.traintimes.app.welcome

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteForm
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.rules.StationSuggestions.Field
import ca.traintimes.shared.schedule.GoNetworkStations
import ca.traintimes.shared.schedule.StationRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The first launch (the iPhone's `WelcomeViewModel`, TT-206, D94): the welcome, then step 1 (your line) and step 2 (your
 * station on it). Two taps and no keyboard: before noon from the station to Union, from noon from Union. "Search
 * stations" on step 1, and a tap on a name in step 2's route card, open the route form with its station picker (TT-303).
 */
class WelcomeViewModel(
    private val clock: AppClock,
    private val haptics: HapticPlaying,
    private val stations: StationRepository = GoNetworkStations,
    private val recents: RecentRoutes = RecentRoutes(null),
) : ViewModel() {
    sealed interface Step {
        data object Welcome : Step
        data object Lines : Step
        /** Step 2 on a line; `fromMap` when its tile on the picture was tapped; `unionIsFirst` from noon (D94). */
        data class Station(val lineId: String, val fromMap: Boolean, val unionIsFirst: Boolean) : Step
        /** The route form with its picker (`routeForm`). */
        data object Search : Step
    }

    private val _step = MutableStateFlow<Step>(Step.Welcome)
    val step: StateFlow<Step> = _step.asStateFlow()

    val lines: List<GoNetwork.LineStations> get() = GoNetwork.lines

    /** The line of step 2. */
    val chosenLine: GoNetwork.LineStations?
        get() = (_step.value as? Step.Station)?.let { GoNetwork.line(it.lineId) }

    /** Step 1 or 2 of 2, for the step mark. */
    val stepNumber: Int?
        get() = when (_step.value) {
            Step.Lines -> 1
            is Step.Station -> 2
            Step.Welcome, Step.Search -> null
        }

    private val _routeForm = MutableStateFlow<RouteForm?>(null)

    /** The route form behind "Search stations", made when it opens. */
    val routeForm: StateFlow<RouteForm?> = _routeForm.asStateFlow()

    /** The step the route form opened from, which Android's back returns to. */
    private var beforeSearch: Step = Step.Lines

    fun chooseYourLine() {
        _step.value = Step.Lines
    }

    /** A line from the list or the picture: one Tick (D100), then its stations. */
    fun pick(lineId: String, fromMap: Boolean = false) {
        if (GoNetwork.line(lineId) == null) return
        haptics.play(HapticMoment.DAY)
        _step.value = Step.Station(lineId, fromMap, GoNetwork.unionIsFirst(clock.now()))
    }

    fun backToLines() {
        _step.value = Step.Lines
    }

    fun backToWelcome() {
        _step.value = Step.Welcome
    }

    /** "Search stations" on step 1: the route form as on first use before TT-206. */
    fun searchStations() = openSearch(from = null, to = null, field = null)

    /** A name in step 2's route card: the route form with Union where step 2 had it, searching the tapped row. */
    fun search(field: Field) {
        val step = _step.value as? Step.Station ?: return
        val union = GoNetwork.union
        openSearch(from = if (step.unionIsFirst) union else null, to = if (step.unionIsFirst) null else union, field = field)
    }

    /** Android's back on the route form: the step it opened from. */
    fun backFromSearch() {
        if (_step.value != Step.Search) return
        _step.value = beforeSearch
        _routeForm.value = null
    }

    private fun openSearch(from: Station?, to: Station?, field: Field?) {
        val form = RouteForm(route = null, repository = stations, recents = recents, haptics = haptics)
        form.preset(from, to)
        beforeSearch = _step.value
        _routeForm.value = form
        _step.value = Step.Search
        viewModelScope.launch {
            form.loadStations()
            field?.let(form::open)
        }
    }

    /** The route to a station of step 2's line: from Union from noon, to Union before it. */
    fun route(to: Station): Route? {
        val step = _step.value as? Step.Station ?: return null
        val line = GoNetwork.line(step.lineId)?.line ?: return null
        return if (step.unionIsFirst) Route(GoNetwork.union, to, line) else Route(to, GoNetwork.union, line)
    }
}
