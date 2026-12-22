package ca.traintimes.shared.onboard

import ca.traintimes.shared.alerts.ActivityReport
import ca.traintimes.shared.alerts.IsoInstantSerializer
import ca.traintimes.shared.livecard.LiveDeparture
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.plusSeconds
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The train the automatic ride's watch follows, as kept on device (`autoRide.watch`, the iPhone's `AutoRideWatch.Saved`,
 * TT-242, D120; TT-316 on Android): its identity, the latest L, when it left, when the watch armed and the reports sent.
 * No plan (read again at restore) and no place.
 */
@Serializable
data class AutoRideWatched(
    val ride: Ride,
    val fromId: String,
    val fromName: String,
    val toId: String,
    val toName: String,
    val lineId: String? = null,
    val lineName: String? = null,
    @Serializable(with = IsoInstantSerializer::class) val scheduledDeparture: Instant,
    @Serializable(with = IsoInstantSerializer::class) val scheduledArrival: Instant,
    /** L and the expected arrival, as last read. */
    @Serializable(with = IsoInstantSerializer::class) val departure: Instant,
    @Serializable(with = IsoInstantSerializer::class) val arrival: Instant,
    @Serializable(with = IsoInstantSerializer::class) val leftAt: Instant? = null,
    @Serializable(with = IsoInstantSerializer::class) val armedAt: Instant,
    /** Armed at or after L, or with the app closed: the covered form counts at any station. */
    val armedLate: Boolean,
    /** How it armed (TT-318): from an open app, or with the app closed on a wake near the station or the card's arrival. */
    val armed: AutoRideCheck.Armed? = null,
    @Serializable(with = IsoInstantSerializer::class) val lastLook: Instant? = null,
    /** When the server confirmed `holds: true`. */
    @Serializable(with = IsoInstantSerializer::class) val holdReachedAt: Instant? = null,
    /** The outcome's report (`asked`, or `holds: false`) once one is due, and whether the server has it. */
    val outcome: ActivityReport? = null,
    val outcomeSent: Boolean = false,
    /** The first "can't tell" at the deadline, and when; it keeps watching for a later start until the question ends. */
    val unsure: AutoRideCheck.Reason? = null,
    @Serializable(with = IsoInstantSerializer::class) val unsureAt: Instant? = null,
) {
    val route: Route
        get() = Route(Station(fromId, fromName), Station(toId, toName), lineId?.let { Line(it, lineName.orEmpty(), null) })

    val trip: Trip get() = Trip(ride.tripKey, scheduledDeparture, scheduledArrival, Platform.Pending, emptyList())

    /** When the question ends (`LiveDeparture.endsAt`), with L as last read. */
    val endsAt: Instant get() = minOf(departure.plusSeconds(LiveDeparture.ASK_FOR_SECONDS), maxOf(arrival, departure))

    /** When the server lets the hold go by itself (`server/src/activity.ts`). */
    val holdEnds: Instant
        get() = minOf(departure.plusSeconds(HOLD_TAIL_SECONDS), endsAt.plusSeconds(-HOLD_MARGIN_SECONDS))

    /** The rule's deadline, or L + 6 min while the train has not left. */
    val deadline: Instant
        get() {
            val cap = departure.plusSeconds(AutoRideRule.DECIDE_CAP_SECONDS)
            val leftAt = leftAt ?: return cap
            return minOf(leftAt.plusSeconds(AutoRideRule.DECIDE_SPAN_SECONDS), cap)
        }

    fun report(holds: Boolean? = null, asked: Boolean? = null, handedOff: Boolean? = null): ActivityReport = ActivityReport(
        tripId = ride.tripId,
        serviceDate = ride.serviceDate.toString(),
        originId = ride.originId,
        destinationId = ride.destinationId,
        handedOff = handedOff,
        asked = asked,
        holds = holds,
    )

    fun encoded(): String = json.encodeToString(serializer(), this)

    companion object {
        /** The server lets the hold go by itself at `min(L + 7 min, endsAt − 90 s)`. */
        const val HOLD_TAIL_SECONDS = 7 * 60.0
        const val HOLD_MARGIN_SECONDS = 90.0

        /** [late]: armed with the app closed, so Y1's covered form counts at any station (the iPhone's `arm(…late:)`). */
        fun of(
            route: Route,
            trip: Trip,
            departure: Instant,
            arrival: Instant,
            armedAt: Instant,
            armed: AutoRideCheck.Armed = AutoRideCheck.Armed.OPEN,
            late: Boolean = false,
        ): AutoRideWatched = AutoRideWatched(
            ride = Ride(trip.key, route.from.id, route.to.id),
            fromId = route.from.id,
            fromName = route.from.name,
            toId = route.to.id,
            toName = route.to.name,
            lineId = route.line?.id,
            lineName = route.line?.name,
            scheduledDeparture = trip.scheduledDeparture,
            scheduledArrival = trip.scheduledArrival,
            departure = departure,
            arrival = arrival,
            armedAt = armedAt,
            armedLate = late || armedAt >= departure,
            armed = armed,
        )

        fun decoded(text: String?): AutoRideWatched? = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/**
 * A report an ended watch sent that the server has not confirmed (`autoRide.pending`, the iPhone's `AutoRideWatch.Pending`):
 * sent again every look until it has, or until the question ends ([until]). Kept on device, so a relaunch goes on.
 */
@Serializable
data class AutoRidePending(
    val report: ActivityReport,
    @Serializable(with = IsoInstantSerializer::class) val until: Instant,
) {
    companion object {
        private val list = ListSerializer(serializer())

        fun encoded(pending: List<AutoRidePending>): String = json.encodeToString(list, pending)

        fun decoded(text: String?): List<AutoRidePending> =
            text?.let { runCatching { json.decodeFromString(list, it) }.getOrNull() }.orEmpty()
    }
}

private val json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}
