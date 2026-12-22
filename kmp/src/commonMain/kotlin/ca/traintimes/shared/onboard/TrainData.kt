package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.realtime.TrainPosition
import kotlin.time.Instant

// What the automatic ride and the wrong train check read beside the ride's own plan (TT-242, TT-251): the other trains
// leaving the rider's station, a trip by id, the stops a trip still has ahead in the live feed, and the last timed positions
// of every train. The iPhone's `RivalTrains.swift` and `WrongTrainData.swift`.

/**
 * Another train leaving the rider's station close to the alerted one (TT-242, D120): `AutoRideRule`'s Y4 waits until the
 * phone is shown to be on the alerted train and not on this one.
 */
data class RivalTrain(
    val trip: TripKey,
    /** When it leaves the station: the live feed's expected departure where it has one, else the timetable's. */
    val departure: Instant,
    /** Its track, and how far along it the station is. */
    val shape: TrackShape,
    val originAlong: Double,
)

/** The trains that could stand beside the alerted one: `GtfsScheduleRepository`; none in fixture runs and the demo. */
fun interface RivalTrainsProviding {
    /**
     * Every other rail trip, any line, leaving [ride]'s origin on its service day within [AutoRideRule.RIVAL_WINDOW_SECONDS]
     * of [departure] (live expected departures where the TripUpdates feed has them, else scheduled), that has a track.
     */
    suspend fun rivals(ride: Ride, departure: Instant): List<RivalTrain>
}

/**
 * Every rail trip leaving a station on a service day (`GtfsTimetable.departures`), with its track where the feed has one
 * and the station's distance along it (TT-242). The iPhone's `StationDeparture`.
 */
data class StationDeparture(
    val trip: TripKey,
    val departure: Instant,
    val shape: TrackShape?,
    /** The station's distance along [shape]; null with no track or no place for the station. */
    val along: Double?,
)

/**
 * A train the rider may have taken by mistake: a rail trip leaving the rider's station on the day that does not end there,
 * with its track (`GtfsTimetable.candidates`). The rider's own train is left out by `WrongTrainRule`.
 */
data class WrongTrainCandidate(
    val trip: TripKey,
    val lineId: String,
    /** Its scheduled departure from the station. */
    val departure: Instant,
    val shape: TrackShape,
    /** The station's distance along [shape], placed as `GtfsTimetable.ridePlan` places a ride's first stop. */
    val originAlong: Double,
    /** The stations it calls at after the station, in order; one at least. */
    val stopsAfter: List<String>,
)

/**
 * A trip by id from the timetable (`GtfsTimetable.trip`): its stops in calling order with their scheduled times, its line,
 * and its track over all of its stops with each stop placed on it, null where the feed has no track or a stop no place.
 */
data class TimetableTrip(
    val key: TripKey,
    val lineId: String,
    val stops: List<Stop>,
    val track: RidePlan.Track?,
) {
    data class Stop(val station: Station, val arrival: Instant, val departure: Instant)
}

/**
 * The stops a trip still has ahead in GO's TripUpdates feed (D89: GO lists every stop still ahead and drops each one once
 * the train has left it), from [LiveStopsProviding].
 */
data class LiveStopsAhead(
    /** The stops listed, in calling order; skipped ones are left out. */
    val stops: List<Stop>,
    /** The stops the feed says the train skips. */
    val skipped: Set<String> = emptySet(),
    val isCancelled: Boolean = false,
    /** The feed is under 3 min old (`Freshness`). */
    val isFresh: Boolean,
) {
    data class Stop(
        val id: String,
        /** The feed's expected time there (departure, else arrival); null where it gives none. */
        val time: Instant?,
    )

    fun lists(station: String): Boolean = stops.any { it.id == station }
}

/** The timetable's side of the wrong train check: `GtfsScheduleRepository`. */
interface WrongTrainTimetable {
    /** Every rail trip with a track leaving [station] on [day] that does not end there. */
    suspend fun candidates(station: String, day: ServiceDay): List<WrongTrainCandidate>

    suspend fun trip(key: TripKey): TimetableTrip?

    /** The stations of line [lineId] with their places (`GoNetwork`'s order, the timetable's places). */
    suspend fun stationsOnLine(lineId: String): List<Station>
}

/** The live feed's word on a trip's stops ahead: `GtfsScheduleRepository`. */
fun interface LiveStopsProviding {
    /** Null with no feed, or when the feed has no update for the trip. */
    suspend fun stopsAhead(trip: TripKey): LiveStopsAhead?
}

/** One of GO's positions with when the app read it: its freshness is the read time minus the vehicle's time. */
data class ReadPosition(val position: TrainPosition, val readAt: Instant)

/** Every train's last positions on a service day (`RelayTrainPositions`). */
data class TrainPositionHistory(
    /** The last `RelayTrainPositions.HISTORY_COUNT` positions with the vehicle's own time, per trip id, oldest first. */
    val timed: Map<String, List<ReadPosition>> = emptyMap(),
    /** The latest position of any kind, per trip id. */
    val latest: Map<String, ReadPosition> = emptyMap(),
)

/** The train feed's history (TT-251), beside `TrainPositionProviding`'s one position. */
fun interface TrainPositionHistoryProviding {
    /** [fast]: from a copy of GO's feed at most 15 s old, reused for 10 s (`/v1/trains?fresh=15`), while the phone moves. */
    suspend fun positions(day: ServiceDay, fast: Boolean): TrainPositionHistory
}

/**
 * How the automatic ride's last watch ended (TT-242, D120): Settings › Testing › Last check and `auto_ride_checked`. Kept in
 * memory only; never a place. The iPhone's `AutoRideCheck`.
 */
data class AutoRideCheck(
    val outcome: Outcome,
    /** On [Outcome.UNSURE] only. */
    val reason: Reason? = null,
    /** Whole seconds from the train leaving to the outcome; null when it had not left. */
    val secondsAfter: Int? = null,
    /** When the server confirmed the hold of the question's buzz; null when none was sent or confirmed. */
    val holdReachedAt: Instant? = null,
    /** How the watch was armed, or would have been (`not_armed`). */
    val armed: Armed? = null,
) {
    enum class Outcome(val value: String) {
        /** The ride started by itself. */
        STARTED("started"),

        /** The phone stayed at the station or went elsewhere. */
        NOT_ON_BOARD("not_on_board"),

        /** It could not tell before the question ended ([reason] says why). */
        UNSURE("unsure"),

        /** Yes, No or "I’m on board" came first. */
        ANSWERED("answered"),

        /** The alert went, location or Precise Location went, or Mock time or a demo came on. */
        STOPPED("stopped"),

        /** An alerted train in its window that a gate kept from arming. */
        NOT_ARMED("not_armed"),

        /** The wrong train check warned about this train (TT-251, D127). */
        WRONG_TRAIN("wrong_train"),
    }

    /** Why the rule could not tell, the first that applies (`AutoRideRule`). */
    enum class Reason(val value: String) {
        /** Less than 5 min to the rider's stop. */
        SHORT("short"),

        /** The phone was never seen at the station. */
        NO_STATION("no_station"),

        /** Leaving with the train kept failing on accuracy, gaps or standstills. */
        WEAK_FIXES("weak_fixes"),

        /** Fewer than two of GO's positions of the train. */
        NO_FEED("no_feed"),

        /** Another train on the same track was still beside it. */
        RIVAL("rival"),
    }

    /**
     * How the watch was armed (TT-243, D120): with the app in front ([OPEN]), or with the app closed by a significant-change
     * wake ([WAKE]) or by the train's card arriving ([CARD]).
     */
    enum class Armed(val value: String) {
        OPEN("open"),
        WAKE("wake"),
        CARD("card"),
        ;

        /** Armed with the app closed: the watch reads background fixes, and Y1's covered form counts at any station. */
        val isClosed: Boolean get() = this != OPEN
    }
}
