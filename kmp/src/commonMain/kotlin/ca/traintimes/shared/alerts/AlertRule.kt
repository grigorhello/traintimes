package ca.traintimes.shared.alerts

import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.Trip
import ca.traintimes.shared.models.TripKey
import kotlin.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * One train in My trains (the iPhone's `AlertRule`, TT-141, D40, D70): this trip on its day, or its usual train on
 * the chosen weekdays (ISO, Monday 1). Its JSON is the alert server's rule body, word for word (`server/src/api.ts`).
 */
@Serializable
data class AlertRule(
    val id: String,
    val kind: Kind,
    val tripId: String,
    /** The trip's service day as `yyyyMMdd`. */
    val serviceDate: String,
    /** The line id, "" when the route has none. */
    val line: String,
    @Serializable(with = IsoInstantSerializer::class) val scheduledDeparture: Instant,
    val origin: Stop,
    val destination: Stop,
    /** Repeat's days, ISO weekdays; empty for one trip. */
    val weekdays: List<Int> = emptyList(),
    /** Switched off: kept with its days, but nothing rings. */
    val paused: Boolean = false,
) {
    @Serializable
    enum class Kind {
        @SerialName("trip") THIS_TRIP,
        @SerialName("repeat") REPEATING,
    }

    @Serializable
    data class Stop(val id: String, val name: String)

    /** The trip it was saved from; null if the stored date is not a date. */
    val trip: TripKey?
        get() {
            val key = serviceDate.takeIf { it.length == 8 }?.toIntOrNull() ?: return null
            return TripKey(ServiceDay.fromDateKey(key), tripId)
        }

    /**
     * The route it was saved on, its stations from the network where known (Directions, the station picker's lines),
     * else as saved; its line from the network, else from the id it carries.
     */
    val route: Route
        get() {
            fun station(stop: Stop) = GoNetwork.stations.firstOrNull { it.id == stop.id } ?: Station(stop.id, stop.name)
            val network = GoNetwork.lines.firstOrNull { it.line.id == line }?.line
            return Route(station(origin), station(destination), network ?: line.takeIf { it.isNotEmpty() }?.let { Line(it, it, null) })
        }

    /** A Repeat alert is always current; a one-trip alert until its day has passed. */
    fun isCurrent(today: ServiceDay): Boolean = kind == Kind.REPEATING || (trip?.serviceDay ?: today) >= today

    /** The next day it rings from [now]: its own day for one trip, else the next of its days whose train is still ahead. */
    fun nextRingDay(today: ServiceDay, now: Instant): ServiceDay {
        val minutes = ServiceDay.minutesIntoServiceDay(scheduledDeparture)
        if (kind != Kind.REPEATING) return maxOf(trip?.serviceDay ?: today, today)
        return (0..7).map(today::adding).firstOrNull { day ->
            day.isoWeekday in weekdays && (day != today || day.date(minutesIntoDay = minutes) > now)
        } ?: today
    }

    /** The same usual train: line, stations and time of day. */
    fun isSameUsualTrain(other: AlertRule): Boolean =
        line == other.line && origin.id == other.origin.id && destination.id == other.destination.id &&
            ServiceDay.minutesIntoServiceDay(scheduledDeparture) == ServiceDay.minutesIntoServiceDay(other.scheduledDeparture)

    /** It rings for [trip] on [route]: that trip, or a Repeat alert's usual train on one of its days (D70). */
    fun covers(trip: Trip, route: Route): Boolean =
        covers(trip.key, trip.scheduledDeparture, route.line?.id ?: "", route.from.id, route.to.id)

    /** It rings for the train [other] was saved from. */
    fun coversTrainOf(other: AlertRule): Boolean {
        val key = other.trip ?: return false
        return covers(key, other.scheduledDeparture, other.line, other.origin.id, other.destination.id)
    }

    /** A Repeat alert for this train's time on this route, whatever its days. */
    fun isUsualTrain(trip: Trip, route: Route): Boolean =
        kind == Kind.REPEATING && origin.id == route.from.id && destination.id == route.to.id && line == (route.line?.id ?: "") &&
            ServiceDay.minutesIntoServiceDay(scheduledDeparture) == ServiceDay.minutesIntoServiceDay(trip.scheduledDeparture)

    private fun covers(key: TripKey, departure: Instant, line: String, from: String, to: String): Boolean {
        if (origin.id != from || destination.id != to) return false
        return when (kind) {
            Kind.THIS_TRIP -> trip == key
            Kind.REPEATING -> key.serviceDay.isoWeekday in weekdays && this.line == line &&
                ServiceDay.minutesIntoServiceDay(scheduledDeparture) == ServiceDay.minutesIntoServiceDay(departure)
        }
    }

    companion object {
        /** A new alert for [trip] on [route]; Repeat keeps [weekdays], one trip none. */
        fun of(id: String, kind: Kind, trip: Trip, route: Route, weekdays: List<Int> = emptyList(), paused: Boolean = false) = AlertRule(
            id = id,
            kind = kind,
            tripId = trip.key.tripId,
            serviceDate = trip.key.serviceDay.gtfsDate,
            line = route.line?.id ?: "",
            scheduledDeparture = trip.scheduledDeparture,
            origin = Stop(route.from.id, route.from.name),
            destination = Stop(route.to.id, route.to.name),
            weekdays = if (kind == Kind.REPEATING) weekdays else emptyList(),
            paused = paused,
        )
    }
}

/** What an alert's card and bell show (the iPhone's `AlertRuleState`). */
@Serializable
enum class AlertRuleState { SETTING_UP, ON, NOTIFICATIONS_OFF, COULD_NOT_SAVE, REVIEW_NEEDED }

/** One rule's state as the server reports it (`GET …/rules`). */
@Serializable
data class AlertRuleStatus(val id: String, val state: State, val noMatchingTrainOn: String? = null) {
    @Serializable
    enum class State {
        @SerialName("on") ON,
        @SerialName("reviewNeeded") REVIEW_NEEDED,
    }
}

/** An `Instant` as ISO 8601, "2026-12-22T12:13:00Z", as the iPhone's encoder writes it. */
object IsoInstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("ca.traintimes.Instant", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
}
