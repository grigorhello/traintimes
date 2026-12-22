package ca.traintimes.shared.widgets

import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.widgets.WidgetFixtures.at
import ca.traintimes.shared.widgets.WidgetFixtures.commuteFile
import ca.traintimes.shared.widgets.WidgetFixtures.departure
import ca.traintimes.shared.widgets.WidgetFixtures.entry
import ca.traintimes.shared.widgets.WidgetFixtures.file
import ca.traintimes.shared.widgets.WidgetFixtures.fri
import ca.traintimes.shared.widgets.WidgetFixtures.oakvilleToUnion
import ca.traintimes.shared.widgets.WidgetFixtures.thu
import ca.traintimes.shared.widgets.WidgetFixtures.times
import ca.traintimes.shared.widgets.WidgetFixtures.wed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The widget entries (the iPhone's `WidgetEntryBuilderTests` and `MyTrainsWidgetTests`), at fixed Toronto times. */
class WidgetEntryBuilderTest {
    private fun trains(entry: WidgetEntry): WidgetEntry.State.Trains = assertIs<WidgetEntry.State.Trains>(entry.state)

    // States

    @Test
    fun noFileIsNotLoaded() {
        assertEquals(WidgetEntry.State.NotLoaded, entry(wed, "08:00", file = null).state)
    }

    @Test
    fun theFileRoundTripsAndAnotherVersionIsNotRead() {
        val original = file()
        assertEquals(original, WidgetFile.decode(original.encoded()))
        assertNull(WidgetFile.decode(original.copy(version = 2).encoded()))
        assertNull(WidgetFile.decode("not json"))
    }

    @Test
    fun aRouteNotInTheFileIsNotLoadedAndNoRouteAsksForOne() {
        assertEquals(WidgetEntry.State.NotLoaded, entry(wed, "08:00", route = WidgetFile.RouteKey("OA", "BU")).state)
        assertEquals(WidgetEntry.State.NoRoute, entry(wed, "08:00", file = file(openRoute = null)).state)
    }

    @Test
    fun outOfDateAfterTheFilesLastDay() {
        val state = assertIs<WidgetEntry.State.OutOfDate>(entry(fri.adding(1), "08:00").state)
        assertEquals("UN", state.header.to.id)
        assertIs<WidgetEntry.State.Trains>(entry(fri, "08:00").state)
    }

    @Test
    fun noMoreTrainsTonightAfterTheLastTrainUntil3AM() {
        val state = assertIs<WidgetEntry.State.NoMoreTrainsTonight>(entry(wed, "01:00", turnsAround = false).state)
        assertEquals("OA", state.header.from.id)
        assertEquals(at(wed, "00:40"), state.since)
        assertEquals(at(thu, "06:00"), state.next?.departure)
        assertEquals(listOf("06:00", "07:00", "07:10"), times(trains(entry(thu, "03:00", turnsAround = false)).trains))
    }

    @Test
    fun noTrainsToday() {
        val state = assertIs<WidgetEntry.State.NoTrainsToday>(entry(thu, "08:00", file = file(days = listOf(wed, fri)), turnsAround = false).state)
        assertEquals(fri, state.next?.key?.serviceDay)
        assertEquals(at(fri, "06:00"), state.next?.departure)
    }

    // Direction

    @Test
    fun turnsAroundAt12PM() {
        val morning = trains(entry(wed, "11:59"))
        assertEquals("OA", morning.header.from.id)
        assertEquals(listOf("12:30", "23:30", "00:40"), times(morning.trains))
        val noon = trains(entry(wed, "12:00"))
        assertEquals("UN", noon.header.from.id)
        assertEquals(listOf("12:15", "17:00", "18:00"), times(noon.trains))
        assertEquals("traintimes://route?destinationId=OA&originId=UN", noon.header.link)
        assertEquals(listOf("12:30", "23:30", "00:40"), times(trains(entry(wed, "12:00", turnsAround = false)).trains))
    }

    @Test
    fun aWidgetRouteTurnsAroundFromItsOwnWay() {
        assertEquals("UN", trains(entry(wed, "08:00", route = oakvilleToUnion.reversed)).header.from.id)
        assertEquals("OA", trains(entry(wed, "13:00", route = oakvilleToUnion.reversed)).header.from.id)
    }

    @Test
    fun at1230AMLateTrainsMergeWithTheNextDays() {
        val night = trains(entry(wed, "00:30", turnsAround = false))
        assertEquals(listOf(wed, thu, thu), night.trains.map { it.key.serviceDay })
        assertEquals(listOf("00:40", "06:00", "07:00"), times(night.trains))
    }

    // Labels

    @Test
    fun yourTrainFromExactly2HoursBefore() {
        val before = trains(entry(wed, "09:29"))
        assertNull(before.yourTrain)
        val due = trains(entry(wed, "09:30"))
        assertEquals(listOf("09:45", "10:15", "11:30"), times(due.trains))
        assertEquals(2, due.yourTrain)
        assertEquals(0, due.earlier)
        val next = trains(entry(wed, "10:20"))
        assertEquals(0, next.yourTrain)
        assertNull(next.earlier)
    }

    @Test
    fun yourTrainIsKeptAmongTheThree() {
        val busy = file(outbound = listOf("08:00", "08:10", "08:20", "08:30", "08:40", "08:50").map { departure(wed, it, alerted = it == "08:40" || it == "08:50") })
        val kept = trains(entry(wed, "07:55", file = busy))
        assertEquals(listOf("08:00", "08:10", "08:40"), times(kept.trains))
        assertEquals(2, kept.yourTrain)
        assertEquals(listOf("08:10", "08:20", "08:30"), times(kept.later))
    }

    @Test
    fun arrivesFirstAndLastTrain() {
        assertEquals(1, trains(entry(wed, "06:30")).arrivesFirst)
        assertNull(trains(entry(wed, "07:05")).arrivesFirst)
        assertNull(trains(entry(wed, "21:59", turnsAround = false)).lastTrain)
        val late = trains(entry(wed, "22:00", turnsAround = false))
        assertEquals(1, late.lastTrain)
        assertEquals(at(thu, "06:00"), late.nextDayFirst?.departure)
    }

    @Test
    fun links() {
        val train = trains(entry(wed, "08:30")).trains.first()
        assertEquals("traintimes://trip?destinationId=UN&originId=OA&serviceDate=20261111&tripId=LW-0945-20261111", train.link)
        assertEquals(
            WidgetLink.Target.Trip(TripKey(wed, "LW-0945-20261111"), "OA", "UN"),
            WidgetLink.target(train.link),
        )
        val tagged = WidgetLink.tagged(train.link, WidgetKind.DEPARTURES, WidgetMode.MY_TRAINS)
        assertEquals(WidgetKind.DEPARTURES, WidgetLink.widget(tagged))
        assertEquals(WidgetMode.MY_TRAINS, WidgetLink.mode(tagged))
        assertEquals(WidgetLink.target(train.link), WidgetLink.target(tagged))
        assertEquals(WidgetLink.Target.Route(oakvilleToUnion), WidgetLink.target(WidgetLink.route(oakvilleToUnion)))
        assertEquals(WidgetLink.Target.Alerts, WidgetLink.target(WidgetLink.alerts()))
        assertNull(WidgetLink.target("https://traintimes.ca/ride/"))
    }

    // My trains

    @Test
    fun myTrainsAreOnePerAlertSoonestFirst() {
        val mine = assertIs<WidgetEntry.State.MyTrains>(entry(wed, "07:00", file = commuteFile(), mode = WidgetMode.MY_TRAINS).state)
        assertEquals(listOf("07:58", "17:13"), times(mine.saved.map { it.train }))
        assertEquals(listOf("08:06", "08:28", "08:58"), times(mine.saved.first().after))
        assertEquals("Weekdays", mine.saved.first().days?.words)
        // After the morning's saved train, Thursday's comes after this evening's.
        val later = assertIs<WidgetEntry.State.MyTrains>(entry(wed, "09:00", file = commuteFile(), mode = WidgetMode.MY_TRAINS).state)
        assertEquals(listOf(wed, thu), later.saved.map { it.train.key.serviceDay })
    }

    @Test
    fun withNoSavedTrainMyTrainsShowsTheOpenRoute() {
        val entry = entry(wed, "07:00", file = commuteFile(saved = false), mode = WidgetMode.MY_TRAINS)
        assertEquals("OA", trains(entry).header.from.id)
        assertEquals(WidgetMode.MY_TRAINS, entry.mode)
    }

    // Two routes

    @Test
    fun theWayBackSitsUnderTheRouteUntil12PM() {
        val morning = assertIs<WidgetEntry.State.TwoRoutes>(entry(wed, "07:00", second = WidgetSecondRoute.WayBack).state)
        assertEquals(listOf("OA", "UN"), morning.ways.map { it.header.from.id })
        assertEquals(listOf("07:10", "08:00", "09:45", "10:15", "11:30", "12:30"), times(morning.ways.first().trains))
        val afternoon = assertIs<WidgetEntry.State.TwoRoutes>(entry(wed, "13:00", second = WidgetSecondRoute.WayBack).state)
        assertEquals(listOf("UN", "OA"), afternoon.ways.map { it.header.from.id })
        // A second route that is the first one shows the route alone.
        assertIs<WidgetEntry.State.Trains>(entry(wed, "07:00", route = oakvilleToUnion, second = WidgetSecondRoute.Other(oakvilleToUnion)).state)
    }

    // Updates

    @Test
    fun minutesOnlyInTheHourBeforeATrain() {
        // At 7:47 PM nothing leaves within the hour (Union's 6:00 PM has gone, the 11:00 PM is far): no minute updates.
        assertFalse(entry(wed, "19:47").updatesEachMinute)
        assertTrue(entry(wed, "06:30").updatesEachMinute)
    }

    @Test
    fun theNextUpdateIsTheNextMinuteWhileMinutesShow() {
        val now = at(wed, "06:30") + kotlin.time.Duration.parse("17s")
        assertEquals(at(wed, "06:31"), WidgetEntryBuilder.nextUpdate(file(), null, true, now = now))
    }

    @Test
    fun theNextUpdateIsTheHourBeforeTheNextTrainOtherwise() {
        // 1:00 PM, turned around: Union's 5:00 PM is next, so its minutes start at 4:00 PM, but 3 h on comes first.
        assertEquals(at(wed, "16:00"), WidgetEntryBuilder.nextUpdate(file(), null, true, now = at(wed, "13:00")))
        // 12:30 PM after the 12:15: the next change is the 5:00 PM's hour, 3 h 30 min on, so the horizon wins.
        assertEquals(at(wed, "15:30"), WidgetEntryBuilder.nextUpdate(file(), null, true, now = at(wed, "12:30")))
        // 11:00 AM: the 11:30 is in its hour, minute by minute.
        assertEquals(at(wed, "11:01"), WidgetEntryBuilder.nextUpdate(file(), null, true, now = at(wed, "11:00")))
        // 9:00 PM, Union's 11:00 PM: its hour starts at 10:00 PM, also when the last train is marked.
        assertEquals(at(wed, "22:00"), WidgetEntryBuilder.nextUpdate(file(), null, true, now = at(wed, "21:00")))
        // The service day ends at 3 AM.
        assertEquals(at(thu, "03:00"), WidgetEntryBuilder.nextUpdate(file(), null, true, now = at(wed, "01:30")))
    }

    @Test
    fun theNextWholeMinute() {
        assertEquals(at(wed, "08:01"), WidgetEntryBuilder.nextWholeMinute(at(wed, "08:00")))
        assertEquals(at(wed, "08:01"), WidgetEntryBuilder.nextWholeMinute(at(wed, "08:00") + kotlin.time.Duration.parse("59s")))
    }
}
