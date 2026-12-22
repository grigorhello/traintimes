package ca.traintimes.shared.onboard

import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.schedule.ScheduleRepository
import ca.traintimes.shared.schedule.StationRepository
import kotlin.time.Instant

// The wrong train warning as every screen reads it (the iPhone's `WrongTrain.swift` values, TT-250, D127; TT-317 on
// Android). Terms as in `WrongTrainRule`: T the rider's train, O their station, D their stop, X the train they are in.

/** How T's ride started: "I'm on board", the departure question's Yes, or no ride yet (an alerted train, TT-251). */
enum class WrongTrainSource(val value: String) {
    ON_BOARD("on_board"),
    DEPARTURE("departure"),
    ALERT("alert"),
}

/** Where the rider answered: the ride's card, the ride screen, Schedule's strip or the notification. */
enum class WrongTrainSurface(val value: String) {
    CARD("card"),
    RIDE("ride"),
    SCHEDULE("schedule"),
    NOTIFICATION("notification"),
}

/** How the warning reached the rider: the app in front, the card with five buzzes, or the notification. */
enum class WrongTrainShown(val value: String) {
    APP("app"),
    CARD("card"),
    NOTIFICATION("notification"),
}

/** The first way a warning ended. */
enum class WrongTrainAnswer(val value: String) {
    FINE("fine"),
    TRAINS("trains"),
    END_RIDE("end_ride"),
    EXPIRED("expired"),
    WITHDRAWN("withdrawn"),
}

/** One warning, as every screen reads it. In memory only. */
data class WrongTrainWarning(
    /** T's ride. */
    val ride: Ride,
    val reason: WrongTrainReason,
    val evidence: WrongTrainEvidence,
    val source: WrongTrainSource,
    /** D as the ride's kicker names it, "Clarkson". */
    val stopName: String,
    /** O. */
    val originId: String,
    /** X's next stop, "OA" and "Oakville", and when X is expected there; no time when only the track told. */
    val nextStopId: String,
    val nextStopName: String,
    val nextStopTime: Instant?,
    /** With no answer by then the ride and its card end, on the raising engine's clock. */
    val expires: Instant,
    /** Whole seconds from the first moving fix to the warning; 0 on the demo. */
    val secondsAfter: Int,
    /** Settings › Testing's demo ride. */
    val isDemo: Boolean,
) {
    /** "Wrong train?". */
    val title: String get() = Copy.text("wrong.title")

    /** "Doesn’t stop at Clarkson", "Going away from Clarkson". */
    val reasonLine: String
        get() = Copy.text(if (reason == WrongTrainReason.WRONG_WAY) "wrong.why.away" else "wrong.why.skips", stopName)

    /** "Next stop Oakville · 5:38 PM", or "Next station Oakville" with no time. */
    fun nextLine(formatter: TimeFormatter): String {
        val time = nextStopTime ?: return Copy.text("wrong.next.station", nextStopName)
        return Copy.text("wrong.next", nextStopName, formatter.time(time))
    }

    /** "Trains from Oakville". */
    val trainsTitle: String get() = Copy.text("wrong.trains", nextStopName)

    /** The card's and the notification's line: "Doesn’t stop at Clarkson. Next stop Oakville, 5:38 PM." */
    fun notificationBody(formatter: TimeFormatter): String {
        val time = nextStopTime ?: return Copy.text("wrong.notif.body.station", reasonLine, nextStopName)
        return Copy.text("wrong.notif.body", reasonLine, nextStopName, formatter.time(time))
    }
}

/** The words the ride screen and Schedule's strip show (the iPhone's `WrongTrainDisplay`). */
data class WrongTrainDisplay(
    /** "Doesn’t stop at Clarkson". */
    val reason: String,
    /** "Next stop Oakville · 5:38 PM", with [nextStop] set semibold in it. */
    val next: String,
    val nextStop: String,
    /** "Trains from Oakville". */
    val trains: String,
) {
    companion object {
        fun of(warning: WrongTrainWarning, formatter: TimeFormatter) =
            WrongTrainDisplay(warning.reasonLine, warning.nextLine(formatter), warning.nextStopName, warning.trainsTitle)
    }
}

/** "Trains from Oakville": Schedule turns to the way back from X's next stop ([WrongTrainRoute]). [id] tells two taps apart. */
data class WrongTrainRouteRequest(
    val nextStopId: String,
    /** D. */
    val stopId: String,
    /** O. */
    val originId: String,
    val id: Long,
)

/**
 * The route "Trains from Oakville" shows (the iPhone's `WrongTrainRoute`): from X's next stop to D when a train between them
 * still leaves today on [now], else back to O. Null when a station is not in the schedule; never the saved route instead.
 */
object WrongTrainRoute {
    suspend fun route(request: WrongTrainRouteRequest, stations: StationRepository, repository: ScheduleRepository, now: Instant): Route? {
        val all = runCatching { stations.stations() }.getOrNull() ?: return null
        val next = all.firstOrNull { it.id == request.nextStopId } ?: return null
        val stop = all.firstOrNull { it.id == request.stopId }
        if (stop != null) {
            val toStop = runCatching { stations.route(next, stop) }.getOrNull()
            val trips = toStop?.let { runCatching { repository.trips(it, ServiceDay.containing(now)) }.getOrNull() }
            if (toStop != null && trips?.any { it.scheduledDeparture > now } == true) return toStop
        }
        val origin = all.firstOrNull { it.id == request.originId } ?: return null
        return runCatching { stations.route(next, origin) }.getOrNull()
    }
}
