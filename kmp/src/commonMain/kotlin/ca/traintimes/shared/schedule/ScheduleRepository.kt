package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.LiveSnapshot
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.TripStop

/** Where Schedule's trains come from (the iPhone's `ScheduleRepository`): the GTFS feed in the app, fixtures in tests. */
interface ScheduleRepository {
    /** Direct trains that stop at both stations in order, for one service day. */
    suspend fun trips(route: Route, day: ServiceDay): List<Trip>

    /** Live status for the same route and day. */
    suspend fun liveStatus(route: Route, day: ServiceDay): LiveSnapshot

    /** The line-wide notices that apply to a line now; they never change a trip's status. */
    suspend fun lineNotices(line: Line): List<LineNotice>

    /**
     * Every stop of one trip from the route's origin to its destination, in order, with the live feed's estimates and
     * skipped stops where it reports them (Trip details, TT-118). A source with no stop data lists none.
     */
    suspend fun stops(trip: TripKey, route: Route): List<TripStop> = emptyList()

    /** The last service day the schedule covers; null when it has no end (the fixtures). The day strip stops there. */
    suspend fun lastServiceDay(): ServiceDay? = null
}

/** The stations a route is picked from (the iPhone's `StationRepository`). */
interface StationRepository {
    suspend fun stations(): List<Station>

    /** The route between two stations, with the line that serves both; no line when no train calls at both. */
    suspend fun route(from: Station, to: Station): Route
}
