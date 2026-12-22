package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TrainTag
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.support.Samples
import ca.traintimes.shared.support.utc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.serialization.json.Json

/**
 * TT-130 against real schedules: `go-gtfs-sample.zip`, the iPhone's sample, is the GO Transit feed published on Nov 4,
 * 2026 (valid Nov 4 to 27), cut down to the Lakeshore West and Kitchener trains on Sun Nov 8, Mon Nov 9 and Fri Nov 27,
 * plus one bus trip that calls at Oakville and Union. The iPhone's `GTFSTimetableTests`; its departures cases come with
 * shared logic part 2 (TT-313).
 */
class GtfsTimetableTest {
    private val sunday = ServiceDay(2026, 11, 8)
    private val monday = ServiceDay(2026, 11, 9)
    private val friday = ServiceDay(2026, 11, 27)

    private val timetable by lazy { GtfsTimetable(GtfsFeed.fromZip(Samples.gtfsZip(), Instant.fromEpochSeconds(0))) }

    private fun ids(trips: List<Trip>) = trips.map { it.key.tripId }

    private fun express(trips: List<Trip>) = trips.filter { TrainTag.EXPRESS in it.tags }.map { it.key.tripId }.toSet()

    @Test
    fun importsRailOnly() {
        assertEquals(listOf("LW", "KI"), timetable.feed.lines.map { it.id }, "Lines go by short name; the bus route is left out")
        assertEquals(listOf("Lakeshore West", "Kitchener"), timetable.feed.lines.map { it.name })
        assertFalse(timetable.feed.trips.any { it.id.contains("-56-") })
        assertEquals(29, timetable.stations.size, "Only stations a train calls at")
        assertFalse(timetable.stations.any { it.id == "02300" })
        assertEquals("Acton GO", timetable.stations.first().name)
        assertEquals("Union Station GO", timetable.stations.first { it.id == "UN" }.name)
        assertEquals(listOf("Kitchener", "Lakeshore West"), timetable.stations.first { it.id == "UN" }.lines)
        assertEquals(listOf("Lakeshore West"), timetable.stations.first { it.id == "OA" }.lines)
        assertEquals(friday, timetable.lastServiceDay)
    }

    /**
     * TT-200 (D83): metres along Lakeshore West from Union follow the order its trains call, past the branch at Aldershot
     * (West Harbour and Hamilton GO Centre before St. Catharines, which is nearer Union in a straight line).
     */
    @Test
    fun distanceFromUnionFollowsTheLine() {
        val stations = timetable.stations
        val ids = listOf("EX", "OA", "BU", "AL", "WR", "HA", "CF", "SCTH", "NI")
        val along = ids.map { id -> stations.firstOrNull { it.id == id }?.distanceFromUnion?.get("Lakeshore West") ?: -1.0 }
        assertEquals(along.sorted(), along)
        assertFalse(-1.0 in along)
        assertEquals(3265.0, along.first(), 50.0)
        assertNull(stations.first { it.id == "UN" }.distanceFromUnion["Lakeshore West"])
        assertNull(stations.first { it.id == "OA" }.distanceFromUnion["Kitchener"])
    }

    @Test
    fun lineBetweenStations() {
        assertEquals(Line("LW", "Lakeshore West", "#98002e"), timetable.line("OA", "UN"))
        assertEquals(Line("KI", "Kitchener", "#00853e"), timetable.line("BL", "UN"))
        assertNull(timetable.line("OA", "BL"), "No train calls at both")
        assertNull(timetable.line("OA", "XX"))
    }

    @Test
    fun directTrainsOnAWeekday() {
        val trips = timetable.trips("OA", "UN", monday)
        assertEquals(46, trips.size, "The bus trip between the same stops is not a train")
        assertEquals(TripKey(monday, "20261109-LW-1004"), trips.first().key)
        assertEquals(utc("2026-11-09T10:17:00Z"), trips.first().scheduledDeparture) // 5:17 AM
        assertEquals(utc("2026-11-09T11:00:00Z"), trips.first().scheduledArrival) // 6:00 AM
        assertEquals(Platform.Pending, trips.first().platform, "The static feed has no platforms")
        assertEquals("20261109-LW-1040", trips.last().key.tripId)
        assertEquals(utc("2026-11-10T05:15:00Z"), trips.last().scheduledArrival, "24:15:00 is 12:15 AM the next morning")
        assertEquals(trips.map { it.scheduledDeparture }.sorted(), trips.map { it.scheduledDeparture })
        val returning = timetable.trips("UN", "OA", monday)
        assertTrue(ids(returning).intersect(ids(trips).toSet()).isEmpty(), "One direction only")
    }

    /** Express trains skip stations most of the line's trains call at between the two stations. */
    @Test
    fun expressFollowsTheStoppingPattern() {
        // Hamilton and Aldershot trains run Clarkson to Union non-stop in the morning peak.
        assertEquals(
            setOf(
                "20261109-LW-1854", "20261109-LW-1756", "20261109-LW-1856", "20261109-LW-1256", "20261109-LW-1858",
                "20261109-LW-1758", "20261109-LW-1860", "20261109-LW-1258", "20261109-LW-1960",
            ),
            express(timetable.trips("OA", "UN", monday)),
        )
        // Off-peak Kitchener trains skip Etobicoke North, as about half the trains do: that alone is not express.
        assertEquals(
            setOf(
                "20261109-GT-3656", "20261109-GT-3856", "20261109-GT-3758", "20261109-GT-3958", "20261109-GT-3760",
                "20261109-GT-3860", "20261109-GT-3862", "20261109-GT-3776",
            ),
            express(timetable.trips("BE", "UN", monday)),
        )
        val bloor = timetable.trips("UN", "BL", monday)
        assertEquals(35, bloor.size)
        assertTrue(express(bloor).isEmpty(), "Nothing to skip between neighbouring stations")
    }

    @Test
    fun sundayHasItsOwnTimetable() {
        val trips = timetable.trips("OA", "UN", sunday)
        assertEquals(36, trips.size)
        assertEquals(utc("2026-11-08T13:01:00Z"), trips.first().scheduledDeparture) // 8:01 AM
        assertEquals(setOf("20261108-LW-1970", "20261108-LW-1978", "20261108-LW-1986", "20261108-LW-1990"), express(trips))
        assertTrue(timetable.trips("OA", "UN", ServiceDay(2026, 11, 10)).isEmpty())
    }

    @Test
    fun afterMidnightTrainsStayOnTheirServiceDay() {
        val trips = timetable.trips("UN", "WR", friday)
        assertEquals(20, trips.size)
        val last = trips.last()
        assertEquals(TripKey(friday, "20261127-LW-1641"), last.key)
        assertEquals(utc("2026-11-28T05:47:00Z"), last.scheduledDeparture, "24:47:00 is 12:47 AM on Nov 28")
        assertEquals(utc("2026-11-28T07:10:00Z"), last.scheduledArrival, "26:10:00 is 2:10 AM on Nov 28")
        assertEquals(friday, ServiceDay.containing(last.scheduledArrival))
        assertEquals(24 * 60 + 47, ServiceDay.minutesIntoServiceDay(last.scheduledDeparture), "Sorts after 11:59 PM")
    }

    @Test
    fun stopsOfOneTrain() {
        val stops = timetable.stops("20261109-LW-1858", "OA", "UN", monday)
        assertEquals(listOf("Oakville GO", "Clarkson GO", "Union Station GO"), stops.map { it.station.name })
        assertEquals(GeoPoint(43.455594, -79.682242), stops.first().station.place, "For Directions (TT-188)")
        assertEquals(
            listOf(utc("2026-11-09T12:28:00Z"), utc("2026-11-09T12:36:00Z"), utc("2026-11-09T13:02:00Z")),
            stops.map { it.scheduled },
        )
        assertTrue(timetable.stops("20261109-LW-1858", "OA", "UN", sunday).isEmpty())
    }

    /** TT-275 (D143): GO's `bikes_allowed` per trip (2 on rush hour trains) and `wheelchair_boarding` per station. */
    @Test
    fun bikesAndStepFreeAccessComeFromTheTimetable() {
        assertEquals(GtfsFeed.CURRENT_VERSION, timetable.feed.version)
        val trips = timetable.trips("OA", "UN", monday)
        assertEquals(Trip.Bikes.NOT_ALLOWED, trips.first { it.key.tripId == "20261109-LW-1858" }.bikes, "7:28 AM into Union: rush hour")
        assertEquals(Trip.Bikes.ALLOWED, trips.first { it.key.tripId == "20261109-LW-1028" }.bikes, "5:31 PM into Union")
        assertTrue(trips.all { it.bikes != null }, "GO says 1 or 2 on every rail trip")

        val stops = timetable.stops("20261109-LW-1028", "OA", "UN", monday)
        assertEquals(listOf("Long Branch GO", "Mimico GO"), stops.filter { it.station.isStepFree == false }.map { it.station.name })
        assertEquals(listOf("OA", "CL", "PO", "EX", "UN"), stops.filter { it.station.isStepFree == true }.map { it.station.id })
    }

    @Test
    fun storedFeedReadsBackTheSame() {
        val feed = GtfsFeed.fromZip(Samples.gtfsZip(), utc("2026-11-07T12:00:00Z"))
        assertEquals(feed, Json.decodeFromString<GtfsFeed>(Json.encodeToString(feed)))
    }

    @Test
    fun notAZip() {
        assertFailsWith<ZipArchive.ZipException.NotAZip> { ZipArchive("stop_id,stop_name".encodeToByteArray()) }
    }
}
