package ca.traintimes.app.welcome

import androidx.lifecycle.ViewModel
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The first launch (the iPhone's `WelcomeViewModel`, TT-206, D94): the welcome, then step 1 (your line) and step 2 (your
 * station on it). Two taps and no keyboard: before noon from the station to Union, from noon from Union. The station
 * search behind "Search stations" comes with the station picker (TT-303).
 */
class WelcomeViewModel(private val clock: AppClock, private val haptics: HapticPlaying) : ViewModel() {
    sealed interface Step {
        data object Welcome : Step
        data object Lines : Step
        /** Step 2 on a line; `fromMap` when its tile on the picture was tapped; `unionIsFirst` from noon (D94). */
        data class Station(val lineId: String, val fromMap: Boolean, val unionIsFirst: Boolean) : Step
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
            Step.Welcome -> null
        }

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

    /** The route to a station of step 2's line: from Union from noon, to Union before it. */
    fun route(to: Station): Route? {
        val step = _step.value as? Step.Station ?: return null
        val line = GoNetwork.line(step.lineId)?.line ?: return null
        return if (step.unionIsFirst) Route(GoNetwork.union, to, line) else Route(to, GoNetwork.union, line)
    }
}
