package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.support.utc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Instant

/**
 * TT-130 rules the November feed cannot show: a holiday, DST days, calendar.txt, quoted fields and parent stations. GO
 * publishes each date's trips separately, so these feeds are written by hand to the GTFS reference. The iPhone's
 * `GTFSFeedTests`.
 */
class GtfsFeedTest {
    private fun timetable(files: Map<String, String>) =
        GtfsTimetable(GtfsFeed.import(Instant.fromEpochSeconds(0)) { files[it]?.encodeToByteArray() })

    private fun feed(trips: String, stopTimes: String, calendar: String? = null, calendarDates: String? = null): Map<String, String> {
        val files = mutableMapOf(
            // A raw string cannot hold the doubled quotes ("" inside a quoted field), so this one is escaped.
            "routes.txt" to "route_id,route_short_name,route_long_name,route_type,route_color\n" +
                "R1,LW,\"Lakeshore \"\"West\"\"\",2,98002e\n" +
                "B1,56,Oakville / Oshawa,3,",
            "stops.txt" to """
                stop_id,stop_name,location_type,parent_station
                OA,Oakville GO,1,
                OA-1,"Oakville GO, platform 1",0,OA
                UN,Union Station GO,1,
            """.trimIndent(),
            "trips.txt" to trips,
            "stop_times.txt" to stopTimes,
        )
        calendar?.let { files["calendar.txt"] = it }
        calendarDates?.let { files["calendar_dates.txt"] = it }
        return files
    }

    /** A weekday service with Christmas Day taken out and a holiday service put in. */
    @Test
    fun holidayFollowsCalendarDates() {
        val timetable = timetable(
            feed(
                trips = """
                    route_id,service_id,trip_id
                    R1,WEEKDAY,weekday
                    R1,HOLIDAY,holiday
                    B1,WEEKDAY,bus
                """.trimIndent(),
                stopTimes = """
                    trip_id,arrival_time,departure_time,stop_id,stop_sequence
                    weekday,7:32:00,7:32:00,OA-1,1
                    weekday,8:05:00,8:05:00,UN,2
                    holiday,09:00:00,09:00:00,OA,1
                    holiday,09:40:00,09:40:00,UN,2
                    bus,10:00:00,10:00:00,OA,1
                    bus,11:00:00,11:00:00,UN,2
                """.trimIndent(),
                calendar = """
                    service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date
                    WEEKDAY,1,1,1,1,1,0,0,20261221,20261231
                """.trimIndent(),
                calendarDates = """
                    service_id,date,exception_type
                    WEEKDAY,20261225,2
                    HOLIDAY,20261225,1
                """.trimIndent(),
            ),
        )
        fun trips(day: Int) = timetable.trips("OA", "UN", ServiceDay(2026, 12, day)).map { it.key.tripId }
        assertEquals(listOf("weekday"), trips(24))
        assertEquals(listOf("holiday"), trips(25), "Christmas Day runs the holiday service only")
        assertEquals(emptyList(), trips(26), "Saturday")
        assertEquals(listOf("weekday"), trips(31))
        assertEquals(utc("2026-12-24T12:32:00Z"), timetable.trips("OA", "UN", ServiceDay(2026, 12, 24)).first().scheduledDeparture)
        assertEquals(ServiceDay(2026, 12, 31), timetable.lastServiceDay)
        assertEquals(listOf("weekday", "holiday"), timetable.feed.trips.map { it.id }, "Rail only")
        assertEquals(listOf("OA", "UN"), timetable.stations.map { it.id }, "A platform counts as its station")
        assertEquals(listOf("Oakville GO", "Union Station GO"), timetable.stations.map { it.name })
        assertEquals("Lakeshore \"West\"", timetable.feed.lines.first().name, "Quoted fields keep their commas and quotes")
    }

    /** GTFS times count from noon minus 12 h, so DST days keep their wall-clock times and late trains their service day. */
    @Test
    fun dstDays() {
        val timetable = timetable(
            feed(
                trips = """
                    route_id,service_id,trip_id
                    R1,SPRING,spring
                    R1,FALL,fall
                    R1,HALLOWEEN,late
                """.trimIndent(),
                stopTimes = """
                    trip_id,arrival_time,departure_time,stop_id,stop_sequence
                    spring,06:00:00,06:00:00,OA,1
                    spring,06:40:00,06:40:00,UN,2
                    fall,06:00:00,06:00:00,OA,1
                    fall,06:40:00,06:40:00,UN,2
                    late,25:30:00,25:30:00,OA,1
                    late,26:10:00,26:10:00,UN,2
                """.trimIndent(),
                calendarDates = """
                    service_id,date,exception_type
                    SPRING,20270314,1
                    FALL,20261101,1
                    HALLOWEEN,20261031,1
                """.trimIndent(),
            ),
        )
        val spring = assertNotNull(timetable.trips("OA", "UN", ServiceDay(2027, 3, 14)).firstOrNull())
        assertEquals(utc("2027-03-14T10:00:00Z"), spring.scheduledDeparture, "6:00 AM EDT on the spring-forward day")
        val fall = assertNotNull(timetable.trips("OA", "UN", ServiceDay(2026, 11, 1)).firstOrNull())
        assertEquals(utc("2026-11-01T11:00:00Z"), fall.scheduledDeparture, "6:00 AM EST on the fall-back day")
        val halloween = ServiceDay(2026, 10, 31)
        val late = assertNotNull(timetable.trips("OA", "UN", halloween).firstOrNull())
        assertEquals(utc("2026-11-01T05:30:00Z"), late.scheduledDeparture, "1:30 AM EDT, before the clocks go back")
        assertEquals(utc("2026-11-01T06:10:00Z"), late.scheduledArrival, "1:10 AM EST, after they go back")
        assertEquals(halloween, ServiceDay.containing(late.scheduledArrival))
    }

    @Test
    fun aFeedWithoutTrainsIsRejected() {
        val noRail = assertFailsWith<GtfsFeed.ImportException> {
            timetable(
                feed(
                    trips = "route_id,service_id,trip_id\nB1,WEEKDAY,bus",
                    stopTimes = "trip_id,arrival_time,departure_time,stop_id,stop_sequence\nbus,10:00:00,10:00:00,OA,1\nbus,11:00:00,11:00:00,UN,2",
                    calendarDates = "service_id,date,exception_type\nWEEKDAY,20261109,1",
                ),
            )
        }
        assertEquals(GtfsFeed.ImportException.NoRail(), noRail)
        val missing = assertFailsWith<GtfsFeed.ImportException> { timetable(mapOf("routes.txt" to "route_id,route_type\nR1,2")) }
        assertEquals(GtfsFeed.ImportException.MissingFile("trips.txt"), missing)
    }

    /** TT-275 (D143): `bikes_allowed` and `wheelchair_boarding` at 0, empty or left out say nothing. */
    @Test
    fun unknownBikesAndStepFreeAccessSayNothing() {
        val timetable = timetable(
            feed(
                trips = "route_id,service_id,trip_id,bikes_allowed\nR1,WEEKDAY,t0,0\nR1,WEEKDAY,t1,",
                stopTimes = """
                    trip_id,arrival_time,departure_time,stop_id,stop_sequence
                    t0,10:00:00,10:00:00,OA-1,1
                    t0,10:40:00,10:40:00,UN,2
                    t1,11:00:00,11:00:00,OA-1,1
                    t1,11:40:00,11:40:00,UN,2
                """.trimIndent(),
                calendarDates = "service_id,date,exception_type\nWEEKDAY,20261109,1",
            ),
        )
        val monday = ServiceDay(2026, 11, 9)
        assertEquals(listOf(null, null), timetable.trips("OA", "UN", monday).map { it.bikes })
        assertEquals(listOf(null, null), timetable.stops("t0", "OA", "UN", monday).map { it.station.isStepFree })
    }

    @Test
    fun stopTimes() {
        assertEquals(90_600, GtfsFeed.seconds("25:10:00"))
        assertEquals(27_120, GtfsFeed.seconds("7:32:00"))
        assertNull(GtfsFeed.seconds(""))
        assertNull(GtfsFeed.seconds("07:32"))
    }
}
