package ca.traintimes.shared.widgets

import ca.traintimes.shared.alerts.AlertDays
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TrainTag
import ca.traintimes.shared.schedule.ScheduleRepository
import kotlin.time.Instant

/**
 * Makes the widget file (the iPhone's `WidgetFileWriter.makeFile`, TT-182, D107): the open route, each placed widget's
 * routes and each switched-on alert's route (TT-257, D131), both ways, for 14 service days or to the feed's end, each
 * train with the switched-on alert behind it, and the alerts' days (TT-258, D132). It reads the real schedule and the
 * real clock, never Settings › Testing. Pure apart from the repository, so the app's writer only stores what it returns.
 */
object WidgetFileMaker {
    const val DAYS = 14

    /**
     * [alertFor]: the alert that covers a train on a route (D70's one lookup, `AlertRules.alert`). The open route is
     * written in its morning way (D107): as it shows before 12 PM, its reverse after, since Schedule's route is where the
     * rider last looked, not where the day starts. [morningWay] is the rider's own (Nearest station first's store,
     * TT-315, D116): when it joins the open route's two stations it wins, so a turn by itself never flips the widgets.
     */
    suspend fun make(
        repository: ScheduleRepository,
        now: Instant,
        openRoute: Route?,
        placed: List<Route>,
        rules: List<AlertRule>,
        morningWay: WidgetFile.RouteKey? = null,
        alertFor: (Trip, Route) -> AlertRule?,
    ): WidgetFile {
        val firstDay = ServiceDay.containing(now)
        var lastDay = firstDay.adding(DAYS - 1)
        repository.lastServiceDay()?.let { end -> if (end < lastDay) lastDay = end }
        val days = if (firstDay <= lastDay) (0..firstDay.daysTo(lastDay)).map(firstDay::adding) else emptyList()
        val switchedOn = rules.filter { !it.paused && it.isCurrent(firstDay) }
        val routes = mutableListOf<Route>()
        for (route in listOfNotNull(openRoute) + placed + switchedOn.map { it.route }) {
            if (routes.none { it.joinsSameStations(route) }) routes += route
        }
        val timetables = routes.map { route ->
            WidgetFile.Timetable(
                from = WidgetFile.Stop(route.from.id, route.from.name),
                to = WidgetFile.Stop(route.to.id, route.to.name),
                line = route.line?.let { WidgetFile.TrainLine(it.id, it.name, it.colorHex) },
                outbound = departures(repository, route, days, alertFor),
                inbound = departures(repository, Route(route.to, route.from, route.line), days, alertFor),
            )
        }
        val morning = openRoute?.let { route ->
            val key = WidgetFile.RouteKey(route.from.id, route.to.id)
            morningWay?.takeIf { it == key || it == key.reversed } ?: if (ServiceDay.isBeforeNoon(now)) key else key.reversed
        }
        return WidgetFile(
            firstDay = firstDay,
            lastDay = lastDay,
            openRoute = morning,
            routes = timetables,
            alerts = switchedOn.map { rule ->
                when (rule.kind) {
                    AlertRule.Kind.REPEATING -> WidgetFile.SavedDays(
                        rule.id,
                        rule.weekdays.sorted(),
                        words = AlertDays.cardWords(rule.weekdays) ?: Copy.text("alerts.days.once"),
                    )
                    AlertRule.Kind.THIS_TRIP ->
                        WidgetFile.SavedDays(rule.id, emptyList(), rule.trip?.serviceDay?.isoWeekday, Copy.text("alerts.days.once"))
                }
            },
        )
    }

    private suspend fun departures(
        repository: ScheduleRepository,
        route: Route,
        days: List<ServiceDay>,
        alertFor: (Trip, Route) -> AlertRule?,
    ): List<WidgetFile.Departure> = days.flatMap { day ->
        repository.trips(route, day).map { trip ->
            // The switched-on alert behind the train: one alert is one saved train in My trains.
            val alertId = alertFor(trip, route)?.takeUnless { it.paused }?.id
            WidgetFile.Departure(
                tripId = trip.key.tripId,
                serviceDay = trip.key.serviceDay,
                departure = trip.scheduledDeparture,
                arrival = trip.scheduledArrival,
                isExpress = TrainTag.EXPRESS in trip.tags,
                isAlerted = alertId != null,
                alertId = alertId,
            )
        }
    }.sortedWith(compareBy({ it.departure }, { it.tripId }))

    /** The same two stations, either way. */
    private fun Route.joinsSameStations(other: Route): Boolean =
        (from.id == other.from.id && to.id == other.to.id) || (from.id == other.to.id && to.id == other.from.id)
}
