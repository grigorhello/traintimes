package ca.traintimes.shared.widgets

import ca.traintimes.shared.widgets.WidgetFixtures.commuteFile
import ca.traintimes.shared.widgets.WidgetFixtures.entry
import ca.traintimes.shared.widgets.WidgetFixtures.file
import ca.traintimes.shared.widgets.WidgetFixtures.formatter
import ca.traintimes.shared.widgets.WidgetFixtures.fri
import ca.traintimes.shared.widgets.WidgetFixtures.wed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the widgets write (the iPhone's `WidgetContentTests`), with Android's minutes only in the last hour (D164 (l)). */
class WidgetContentTest {
    private fun small(entry: WidgetEntry) = NextTrainContent.of(entry, formatter)

    private fun smallTrain(entry: WidgetEntry) = assertIs<NextTrainContent.Body.Train>(small(entry).body).train

    @Test
    fun smallWritesMinutesOnlyInTheHourBeforeTheTrain() {
        val near = smallTrain(entry(wed, "06:49"))
        assertEquals("7:00", near.time.digits)
        assertEquals("AM", near.time.period)
        assertEquals("11 min", near.countdown)
        assertEquals(NextTrainContent.Footer(NextTrainContent.Footer.Label.THEN, "7:10 AM", NextTrainContent.Footer.Mark.EXPRESS), near.footer)

        // Union's 5:00 PM at 1:00 PM: the time alone, no minutes and no day.
        val far = smallTrain(entry(wed, "13:00"))
        assertEquals("5:00", far.time.digits)
        assertNull(far.countdown)
        assertNull(far.day)

        assertTrue(smallTrain(entry(wed, "06:59")).isLeavingNow)
    }

    @Test
    fun smallNamesYourTrainWithTheEarlierOne() {
        val train = smallTrain(entry(wed, "09:30"))
        assertTrue(train.isYourTrain)
        assertEquals("11:30", train.time.digits)
        assertEquals(NextTrainContent.Footer(NextTrainContent.Footer.Label.EARLIER, "9:45 AM", null), train.footer)
        val link = small(entry(wed, "09:30")).link
        assertEquals(WidgetKind.NEXT_TRAIN, WidgetLink.widget(link))
        assertIs<WidgetLink.Target.Trip>(WidgetLink.target(link))
    }

    @Test
    fun smallMarksTheLastTrainWithTheNextDaysFirst() {
        val train = smallTrain(entry(wed, "22:00", turnsAround = false))
        assertEquals("11:30", train.time.digits)
        // The 11:30 PM is not the last (the 12:40 AM is), so "Then"; at 11:31 PM the 12:40 AM is last.
        val last = smallTrain(entry(wed, "23:31", turnsAround = false))
        assertTrue(last.isLastTrain)
        assertEquals(NextTrainContent.Footer(NextTrainContent.Footer.Label.FIRST, "6:00 AM", null), last.footer)
        assertEquals("1 h 9 min", WidgetCountdown.minutes(WidgetFixtures.at(wed, "23:31"), WidgetFixtures.at(wed, "00:40")))
    }

    @Test
    fun smallMyTrainsWritesTheDayWhenTheTrainIsFarOff() {
        val morning = smallTrain(entry(wed, "07:00", file = commuteFile(), mode = WidgetMode.MY_TRAINS))
        assertTrue(morning.isYourTrain)
        assertEquals("58 min", morning.countdown)
        assertEquals(NextTrainContent.Footer(NextTrainContent.Footer.Label.THEN, "5:13 PM", null), morning.footer)
        val early = smallTrain(entry(wed, "06:00", file = commuteFile(), mode = WidgetMode.MY_TRAINS))
        assertNull(early.countdown)
        assertEquals("Today", early.day)
        val evening = smallTrain(entry(wed, "18:00", file = commuteFile(), mode = WidgetMode.MY_TRAINS))
        assertEquals("Tomorrow", evening.day)
    }

    @Test
    fun theWhenRule() {
        val train = assertIs<WidgetEntry.State.Trains>(entry(wed, "05:00").state).trains.first()
        fun at(time: String) = WidgetWhen.of(train, WidgetFixtures.at(wed, time), formatter, fullWeekday = false, isRoute = true)
        assertEquals(WidgetWhen.Now, at("05:59"))
        assertEquals(WidgetWhen.Countdown("2 min"), at("05:58"))
        assertEquals(WidgetWhen.Countdown("1 h"), at("05:00"))
        assertEquals(WidgetWhen.Time("6:00 AM"), at("04:59"))
        assertEquals("in 2 min", at("05:58").text)
        val saved = WidgetWhen.of(train, WidgetFixtures.at(wed, "04:59"), formatter, fullWeekday = false)
        assertEquals(WidgetWhen.Day("Today"), saved)
        val friday = assertIs<WidgetEntry.State.Trains>(entry(fri, "06:00").state).trains.first()
        assertEquals(WidgetWhen.Day("Fri"), WidgetWhen.of(friday, WidgetFixtures.at(wed, "08:00"), formatter, fullWeekday = false))
        assertEquals(WidgetWhen.Day("Friday"), WidgetWhen.of(friday, WidgetFixtures.at(wed, "08:00"), formatter, fullWeekday = true))
        assertEquals(WidgetWhen.Day("Tomorrow"), WidgetWhen.of(friday, WidgetFixtures.at(WidgetFixtures.thu, "08:00"), formatter, fullWeekday = true))
    }

    @Test
    fun mediumRouteShowsTheNextTrainAndTheNextLine() {
        val content = DeparturesContent.of(entry(wed, "06:49"), formatter)
        val rows = assertIs<DeparturesContent.Body.Rows>(content.body)
        assertEquals("Oakville", content.header?.from)
        assertEquals("Union", content.header?.to)
        assertEquals("7:00", rows.first.time.digits)
        assertEquals("7:40", rows.first.arrival)
        assertEquals(WidgetWhen.Countdown("11 min"), rows.first.`when`)
        val next = assertIs<DeparturesContent.Second.Next>(rows.second)
        assertEquals(listOf("7:10", "8:00", "9:45"), next.trains.map { it.time })
        assertEquals(WidgetKind.DEPARTURES, WidgetLink.widget(content.link))
        assertEquals(WidgetMode.ROUTE, WidgetLink.mode(content.link))
    }

    @Test
    fun mediumMyTrainsShowsASavedTrainOnEachRoute() {
        val content = DeparturesContent.of(entry(wed, "07:00", file = commuteFile(), mode = WidgetMode.MY_TRAINS), formatter)
        val rows = assertIs<DeparturesContent.Body.Rows>(content.body)
        assertTrue(rows.first.isSaved)
        assertEquals("Oakville", rows.first.header.from)
        val second = assertIs<DeparturesContent.Second.Row>(rows.second).row
        assertEquals("Union", second.header.from)
        assertEquals(WidgetWhen.Day("Today"), second.`when`)
        assertEquals(WidgetLink.Target.Alerts, WidgetLink.target(content.link))
    }

    @Test
    fun mediumMessages() {
        val tonight = DeparturesContent.of(entry(wed, "01:00", turnsAround = false), formatter)
        val message = assertIs<DeparturesContent.Body.Message>(tonight.body).message
        assertEquals("No more trains tonight", message.title)
        assertEquals("First train tomorrow 6:00\u00A0AM, arrives\u00A06:40\u00A0AM", message.detail?.plain)
        assertEquals("6:00\u00A0AM", message.detail?.pieces?.single { it.isStrong }?.text)
        val small = assertIs<NextTrainContent.Body.Message>(NextTrainContent.of(entry(wed, "01:00", turnsAround = false), formatter).body)
        assertEquals("First train 6:00\u00A0AM", small.message.detail?.plain)
        val none = assertIs<DeparturesContent.Body.Message>(DeparturesContent.of(entry(wed, "08:00", file = null), formatter).body)
        assertEquals("Open Train Times once", none.message.title)
        val noRoute = assertIs<DeparturesContent.Body.Message>(DeparturesContent.of(entry(wed, "08:00", file = file(openRoute = null)), formatter).body)
        assertEquals("Choose your route", noRoute.message.title)
    }

    @Test
    fun largeRouteShowsSixAndThePairThreeEach() {
        val route = assertIs<LargeContent.Body.Sections>(LargeContent.of(entry(wed, "06:49"), formatter).body)
        assertEquals(6, route.sections.single().rows.size)
        assertTrue(route.sections.single().rows.first().isLead)
        val pair = assertIs<LargeContent.Body.Sections>(LargeContent.of(entry(wed, "06:49", second = WidgetSecondRoute.WayBack), formatter).body)
        assertEquals(listOf(3, 3), pair.sections.map { it.rows.size })
        // Union's trains today, far off: their time stands in for minutes (board 6).
        assertEquals(WidgetWhen.Time("12:15 PM"), pair.sections[1].rows.first().`when`)
    }

    @Test
    fun largeMyTrainsListsTheSavedTrainsWithTheirDays() {
        val content = LargeContent.of(entry(wed, "07:00", file = commuteFile(), mode = WidgetMode.MY_TRAINS), formatter)
        val sections = assertIs<LargeContent.Body.Sections>(content.body)
        assertTrue(sections.title)
        assertEquals(2, sections.sections.size)
        val days = sections.sections.first().rows.first().days
        assertEquals("Weekdays", days?.words)
        assertEquals(LargeContent.Days.Dot.ON, days?.dots?.first())
        assertEquals(LargeContent.Days.Dot.RING, sections.sections[1].rows.first().days?.dots?.get(2))
        assertNull(sections.more)
    }
}
