package ca.traintimes.shared.widgets

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import kotlin.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/**
 * The widget file (the iPhone's `WidgetFile`, TT-182, D107; Android TT-309, D171): what the app writes for its Home Screen
 * widgets to read. Timetable only (D13), the real clock and the real schedule, never Settings › Testing. Written whole
 * with a format version; a file of another version reads as not loaded. Android leaves out the iPhone's Time format (the
 * widget reads the phone's 12 or 24-hour setting as it draws), the Repeat alerts' usual times (WidgetKit's relevance,
 * which Android has no use for) and the stations (Edit widget runs in the app, with the app's station list).
 */
@Serializable
data class WidgetFile(
    val version: Int = CURRENT_VERSION,
    /** The service day the file starts on and the last one it covers: 14 days, or to the feed's end. */
    @Serializable(with = ServiceDaySerializer::class) val firstDay: ServiceDay,
    @Serializable(with = ServiceDaySerializer::class) val lastDay: ServiceDay,
    /** The route open in the app, as saved; a widget with no route of its own shows it. Null before the first route. */
    val openRoute: RouteKey? = null,
    /** The open route, each placed widget's route and each switched-on alert's route, both ways, once per pair of stations. */
    val routes: List<Timetable> = emptyList(),
    /** Each switched-on alert's days (TT-258, D132): the large widget's days row under its saved train. */
    val alerts: List<SavedDays> = emptyList(),
) {
    /** A direction between two stations, by id. */
    @Serializable
    data class RouteKey(val fromId: String, val toId: String) {
        val reversed: RouteKey get() = RouteKey(toId, fromId)
    }

    @Serializable
    data class Stop(val id: String, val name: String, val lines: List<String> = emptyList())

    @Serializable
    data class TrainLine(val id: String, val name: String, val colorHex: String? = null)

    /** One route's trains, From → To ([outbound]) and To → From ([inbound]), by absolute time across the file's days. */
    @Serializable
    data class Timetable(
        val from: Stop,
        val to: Stop,
        val line: TrainLine? = null,
        val outbound: List<Departure>,
        val inbound: List<Departure>,
    ) {
        val key: RouteKey get() = RouteKey(from.id, to.id)

        /** The trains and stations of one direction, when it joins the same two stations. */
        fun direction(key: RouteKey): Direction? = when (key) {
            this.key -> Direction(from, to, outbound)
            this.key.reversed -> Direction(to, from, inbound)
            else -> null
        }
    }

    data class Direction(val from: Stop, val to: Stop, val trains: List<Departure>)

    @Serializable
    data class Departure(
        val tripId: String,
        @Serializable(with = ServiceDaySerializer::class) val serviceDay: ServiceDay,
        @Serializable(with = EpochSecondsSerializer::class) val departure: Instant,
        @Serializable(with = EpochSecondsSerializer::class) val arrival: Instant,
        val isExpress: Boolean = false,
        /** A switched-on alert covers the train (D70): the bell, Your train. */
        val isAlerted: Boolean = false,
        /** That alert's id (TT-257, D131): one saved train is one alert, whatever its days, so My trains lists each once. */
        val alertId: String? = null,
    ) {
        val key: TripKey get() = TripKey(serviceDay, tripId)
    }

    /**
     * An alert's days as My trains' card says them (TT-253, D129): the ISO weekdays a Repeat alert rings on (1 is Monday),
     * a one-day alert's own weekday, and the words ("Mon to Fri", "Every Fri", "Once").
     */
    @Serializable
    data class SavedDays(val id: String, val weekdays: List<Int>, val onceDay: Int? = null, val words: String)

    /** The route's timetable, in either direction. */
    fun timetable(key: RouteKey): Timetable? = routes.firstOrNull { it.direction(key) != null }

    /** The same bytes for the same contents, so the writer can tell a change from a rewrite. */
    fun encoded(): String = json.encodeToString(serializer(), this)

    companion object {
        const val CURRENT_VERSION = 1
        const val FILE_NAME = "widgets.json"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        /** The file from its text; null when it is unreadable or of another version. */
        fun decode(text: String): WidgetFile? {
            val file = runCatching { json.decodeFromString(serializer(), text) }.getOrNull() ?: return null
            return file.takeIf { it.version == CURRENT_VERSION }
        }
    }
}

/**
 * What a widget shows (TT-257, D131): Edit widget's Show. My trains, the default, lists the trains whose bell is on, on
 * any route, and falls back to the route open in the app while there are none; A route shows Edit widget's From and To
 * (or the open route).
 */
@Serializable
enum class WidgetMode(val key: String) {
    @SerialName("my_trains") MY_TRAINS("my_trains"),
    @SerialName("route") ROUTE("route");

    companion object {
        fun of(key: String?): WidgetMode? = entries.firstOrNull { it.key == key }
    }
}

/** A route widget's second route (TT-258, D132): Edit widget's Also show on Departures and the large widget. */
sealed interface WidgetSecondRoute {
    /** The widget's route the other way: on top from 12 PM. */
    data object WayBack : WidgetSecondRoute

    /** Another route, below the widget's own. */
    data class Other(val route: WidgetFile.RouteKey) : WidgetSecondRoute
}

/** Android's three widgets (D164 (l)) by the names links and analytics use; no Lock Screen sizes. */
enum class WidgetKind(val key: String) {
    NEXT_TRAIN("next_train"),
    DEPARTURES("departures"),
    LARGE("large");

    companion object {
        fun of(key: String?): WidgetKind? = entries.firstOrNull { it.key == key }
    }
}

/** A service day as "2026-11-11". */
object ServiceDaySerializer : KSerializer<ServiceDay> {
    override val descriptor = PrimitiveSerialDescriptor("ca.traintimes.ServiceDay", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: ServiceDay) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): ServiceDay =
        ServiceDay.parse(decoder.decodeString()) ?: throw IllegalArgumentException("Not a service day")
}

/** A moment as whole seconds since 1970: a timetable's times are on the minute, and the file stays small. */
object EpochSecondsSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("ca.traintimes.EpochSeconds", PrimitiveKind.LONG)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeLong(value.epochSeconds)
    override fun deserialize(decoder: Decoder): Instant = Instant.fromEpochSeconds(decoder.decodeLong())
}
