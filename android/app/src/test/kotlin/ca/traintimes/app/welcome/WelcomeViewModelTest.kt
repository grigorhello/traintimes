package ca.traintimes.app.welcome

import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.support.EVENING
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.MORNING
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.rules.StationSuggestions.Field
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WelcomeViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val haptics = FakeHaptics()

    @Test
    fun searchStationsOpensTheRouteFormAndBackReturns() {
        val model = WelcomeViewModel(MORNING, haptics)
        model.chooseYourLine()
        model.searchStations()
        assertEquals(WelcomeViewModel.Step.Search, model.step.value)
        val form = model.routeForm.value!!
        assertNull(form.state.value.from)
        assertFalse(form.state.value.isPicking)
        model.backFromSearch()
        assertEquals(WelcomeViewModel.Step.Lines, model.step.value)
        assertNull(model.routeForm.value)
    }

    @Test
    fun aNameInStepTwoSearchesItsRowWithUnionKept() {
        val model = WelcomeViewModel(MORNING, haptics)
        model.chooseYourLine()
        model.pick("LW")
        // Before noon Union is the To station: a tap on From searches From.
        model.search(Field.FROM)
        val form = model.routeForm.value!!
        assertEquals(GoNetwork.union, form.state.value.to)
        assertNull(form.state.value.from)
        assertTrue(form.state.value.isPicking)
        assertEquals(Field.FROM, form.state.value.field)
        model.backFromSearch()
        assertEquals(WelcomeViewModel.Step.Station("LW", fromMap = false, unionIsFirst = false), model.step.value)
    }

    @Test
    fun startsOnTheWelcomeAndWalksTheTwoSteps() {
        val model = WelcomeViewModel(MORNING, haptics)
        assertEquals(WelcomeViewModel.Step.Welcome, model.step.value)
        assertNull(model.stepNumber)

        model.chooseYourLine()
        assertEquals(WelcomeViewModel.Step.Lines, model.step.value)
        assertEquals(1, model.stepNumber)

        model.pick("LW")
        assertEquals(WelcomeViewModel.Step.Station("LW", fromMap = false, unionIsFirst = false), model.step.value)
        assertEquals(2, model.stepNumber)
        assertEquals("Lakeshore West", model.chosenLine?.line?.name)

        model.backToLines()
        assertEquals(WelcomeViewModel.Step.Lines, model.step.value)
        model.backToWelcome()
        assertEquals(WelcomeViewModel.Step.Welcome, model.step.value)
    }

    @Test
    fun aLineTicksOnceAndAnUnknownLineDoesNothing() {
        val model = WelcomeViewModel(MORNING, haptics)
        model.pick("XX")
        assertEquals(WelcomeViewModel.Step.Welcome, model.step.value)
        assertEquals(emptyList<Pair<HapticFeel, Long>>(), haptics.played)

        model.pick("KI", fromMap = true)
        assertEquals(listOf(HapticFeel.TICK to 0L), haptics.played)
        assertEquals(true, (model.step.value as WelcomeViewModel.Step.Station).fromMap)
    }

    @Test
    fun beforeNoonTheRouteRunsToUnion() {
        val model = WelcomeViewModel(MORNING, haptics)
        model.pick("LW")
        val oakville = GoNetwork.line("LW")!!.stations.first { it.id == "OA" }
        val route = model.route(oakville)!!
        assertEquals("OA", route.from.id)
        assertEquals("UN", route.to.id)
        assertEquals("LW", route.line?.id)
    }

    @Test
    fun fromNoonTheRouteRunsFromUnion() {
        val model = WelcomeViewModel(EVENING, haptics)
        model.pick("LW")
        val oakville = GoNetwork.line("LW")!!.stations.first { it.id == "OA" }
        val route = model.route(oakville)!!
        assertEquals("UN", route.from.id)
        assertEquals("OA", route.to.id)
    }

    @Test
    fun noRouteOutsideStepTwo() {
        val model = WelcomeViewModel(MORNING, haptics)
        assertNull(model.route(GoNetwork.union))
    }
}
