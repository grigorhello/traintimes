package ca.traintimes.app.welcome

import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.support.EVENING
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.MORNING
import ca.traintimes.shared.models.GoNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WelcomeViewModelTest {
    private val haptics = FakeHaptics()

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
