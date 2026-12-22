package ca.traintimes.shared.realtime

import kotlin.time.Instant

/**
 * The parts of a GTFS-realtime feed the app reads (the iPhone's `GTFSRealtimeFeed`): the feed's time; from TripUpdates
 * (TT-131, D36), each trip's cancellation, skipped stops, delays and times; from Alerts (TT-132, D37), each service alert's
 * id, active periods, informed routes and text. Decoded by hand from the protobuf wire format with the iPhone's own
 * rules ([ProtobufReader], D163). Field numbers follow `gtfs-realtime.proto`. Feed types stay inside the GTFS repository,
 * and screens read `LiveSnapshot` and `LineNotice`.
 */
data class GtfsRealtimeFeed(
    /** When the producer wrote the feed. */
    val timestamp: Instant? = null,
    val tripUpdates: List<TripUpdate> = emptyList(),
    val alerts: List<Alert> = emptyList(),
) {
    data class TripUpdate(
        val tripId: String = "",
        /** The service date, "20261109". Null when the feed leaves it out. */
        val startDate: String? = null,
        /** CANCELED or DELETED. */
        val isCancelled: Boolean = false,
        val stopTimeUpdates: List<StopTimeUpdate> = emptyList(),
        val timestamp: Instant? = null,
        /** A delay in seconds for the whole trip (an experimental field), used only when no stop says more. */
        val delay: Int? = null,
    )

    data class StopTimeUpdate(
        val stopId: String? = null,
        val arrival: Event? = null,
        val departure: Event? = null,
        val relationship: Relationship = Relationship.SCHEDULED,
    ) {
        enum class Relationship {
            SCHEDULED,
            SKIPPED,

            /** NO_DATA or UNSCHEDULED: there is no estimate for this stop. */
            NO_DATA,
        }
    }

    data class Event(
        /** Seconds late; negative is early. */
        val delay: Int? = null,
        val time: Instant? = null,
    )

    /** A service alert (TT-132). */
    data class Alert(
        /** The feed entity's id. Dismissing a line notice hides this id only. */
        val id: String = "",
        /** When it applies; none means always. */
        val activePeriods: List<ActivePeriod> = emptyList(),
        val informedEntities: List<InformedEntity> = emptyList(),
        /** The English header text, else the first translation. */
        val header: String? = null,
        val description: String? = null,
    )

    data class ActivePeriod(
        /** Null: open-ended. */
        val start: Instant? = null,
        val end: Instant? = null,
    )

    /** What an alert is about: a route, a stop, a trip, or several of them together. */
    data class InformedEntity(
        val routeId: String? = null,
        val stopId: String? = null,
        /** The entity names a trip, so it is about that trip, not the whole line. */
        val hasTrip: Boolean = false,
    )

    sealed class DecodingException(message: String) : Exception(message) {
        class Truncated : DecodingException("truncated") {
            override fun equals(other: Any?): Boolean = other is Truncated
            override fun hashCode(): Int = 1
        }

        data class UnsupportedWireType(val wireType: Int) : DecodingException("unsupported wire type $wireType")
    }

    companion object {
        /** Decodes a `FeedMessage`. Fields the app does not read are skipped. */
        fun decode(data: ByteArray): GtfsRealtimeFeed {
            val message = ProtobufReader(data)
            var timestamp: Instant? = null
            val tripUpdates = mutableListOf<TripUpdate>()
            val alerts = mutableListOf<Alert>()
            while (true) {
                val field = message.next() ?: break
                when {
                    field.number == 1 && field.wireType == 2 -> { // header
                        val header = message.message()
                        while (true) {
                            val headerField = header.next() ?: break
                            if (headerField.number == 3 && headerField.wireType == 0) {
                                timestamp = date(header.varint())
                            } else {
                                header.skip(headerField)
                            }
                        }
                    }
                    field.number == 2 && field.wireType == 2 -> when (val entity = entity(message.message())) { // entity
                        is TripUpdate -> tripUpdates += entity
                        is Alert -> alerts += entity
                        else -> Unit
                    }
                    else -> message.skip(field)
                }
            }
            return GtfsRealtimeFeed(timestamp, tripUpdates, alerts)
        }

        /** A trip update, an alert, or null for anything else or a deleted entity. */
        private fun entity(reader: ProtobufReader): Any? {
            var id = ""
            var entity: Any? = null
            var isDeleted = false
            while (true) {
                val field = reader.next() ?: break
                when {
                    field.number == 1 && field.wireType == 2 -> id = reader.string()
                    field.number == 2 && field.wireType == 0 -> isDeleted = reader.varint() != 0uL
                    field.number == 3 && field.wireType == 2 -> entity = tripUpdate(reader.message())
                    field.number == 5 && field.wireType == 2 -> entity = alert(reader.message())
                    else -> reader.skip(field)
                }
            }
            if (isDeleted) return null
            return if (entity is Alert) entity.copy(id = id) else entity
        }

        private fun alert(reader: ProtobufReader): Alert {
            val periods = mutableListOf<ActivePeriod>()
            val entities = mutableListOf<InformedEntity>()
            var header: String? = null
            var description: String? = null
            while (true) {
                val field = reader.next() ?: break
                when {
                    field.number == 1 && field.wireType == 2 -> { // active_period
                        val range = reader.message()
                        var start: Instant? = null
                        var end: Instant? = null
                        while (true) {
                            val rangeField = range.next() ?: break
                            when {
                                rangeField.number == 1 && rangeField.wireType == 0 -> start = date(range.varint())
                                rangeField.number == 2 && rangeField.wireType == 0 -> end = date(range.varint())
                                else -> range.skip(rangeField)
                            }
                        }
                        periods += ActivePeriod(start, end)
                    }
                    field.number == 5 && field.wireType == 2 -> { // informed_entity
                        val selector = reader.message()
                        var routeId: String? = null
                        var stopId: String? = null
                        var hasTrip = false
                        while (true) {
                            val selectorField = selector.next() ?: break
                            when {
                                selectorField.number == 2 && selectorField.wireType == 2 -> routeId = selector.string()
                                selectorField.number == 4 && selectorField.wireType == 2 -> {
                                    hasTrip = true
                                    selector.skip(selectorField)
                                }
                                selectorField.number == 5 && selectorField.wireType == 2 -> stopId = selector.string()
                                else -> selector.skip(selectorField)
                            }
                        }
                        entities += InformedEntity(routeId, stopId, hasTrip)
                    }
                    field.number == 10 && field.wireType == 2 -> header = translated(reader.message())
                    field.number == 11 && field.wireType == 2 -> description = translated(reader.message())
                    else -> reader.skip(field)
                }
            }
            return Alert(activePeriods = periods, informedEntities = entities, header = header, description = description)
        }

        /** A `TranslatedString`: the English text, else the one with no language, else the first. */
        private fun translated(reader: ProtobufReader): String? {
            val texts = mutableListOf<Pair<String, String>>()
            while (true) {
                val field = reader.next() ?: break
                if (field.number != 1 || field.wireType != 2) {
                    reader.skip(field)
                    continue
                }
                val translation = reader.message()
                var text = ""
                var language = ""
                while (true) {
                    val translationField = translation.next() ?: break
                    when {
                        translationField.number == 1 && translationField.wireType == 2 -> text = translation.string()
                        translationField.number == 2 && translationField.wireType == 2 -> language = translation.string()
                        else -> translation.skip(translationField)
                    }
                }
                texts += text to language.lowercase()
            }
            val english = texts.firstOrNull { it.second == "en" || it.second.startsWith("en-") }
                ?: texts.firstOrNull { it.second.isEmpty() }
            return (english ?: texts.firstOrNull())?.first
        }

        private fun tripUpdate(reader: ProtobufReader): TripUpdate {
            var tripId = ""
            var startDate: String? = null
            var isCancelled = false
            val stops = mutableListOf<StopTimeUpdate>()
            var timestamp: Instant? = null
            var delay: Int? = null
            while (true) {
                val field = reader.next() ?: break
                when {
                    field.number == 1 && field.wireType == 2 -> { // trip
                        val trip = reader.message()
                        while (true) {
                            val tripField = trip.next() ?: break
                            when {
                                tripField.number == 1 && tripField.wireType == 2 -> tripId = trip.string()
                                tripField.number == 3 && tripField.wireType == 2 -> startDate = trip.string()
                                tripField.number == 4 && tripField.wireType == 0 -> {
                                    val relationship = trip.varint()
                                    isCancelled = relationship == 3uL || relationship == 7uL // CANCELED, DELETED
                                }
                                else -> trip.skip(tripField)
                            }
                        }
                    }
                    field.number == 2 && field.wireType == 2 -> stops += stopTimeUpdate(reader.message())
                    field.number == 4 && field.wireType == 0 -> timestamp = date(reader.varint())
                    field.number == 5 && field.wireType == 0 -> delay = int32(reader.varint())
                    else -> reader.skip(field)
                }
            }
            return TripUpdate(tripId, startDate, isCancelled, stops, timestamp, delay)
        }

        private fun stopTimeUpdate(reader: ProtobufReader): StopTimeUpdate {
            var stopId: String? = null
            var arrival: Event? = null
            var departure: Event? = null
            var relationship = StopTimeUpdate.Relationship.SCHEDULED
            while (true) {
                val field = reader.next() ?: break
                when {
                    field.number == 2 && field.wireType == 2 -> arrival = event(reader.message())
                    field.number == 3 && field.wireType == 2 -> departure = event(reader.message())
                    field.number == 4 && field.wireType == 2 -> stopId = reader.string()
                    field.number == 5 && field.wireType == 0 -> relationship = when (reader.varint()) {
                        0uL -> StopTimeUpdate.Relationship.SCHEDULED
                        1uL -> StopTimeUpdate.Relationship.SKIPPED
                        else -> StopTimeUpdate.Relationship.NO_DATA
                    }
                    else -> reader.skip(field)
                }
            }
            return StopTimeUpdate(stopId, arrival, departure, relationship)
        }

        private fun event(reader: ProtobufReader): Event {
            var delay: Int? = null
            var time: Instant? = null
            while (true) {
                val field = reader.next() ?: break
                when {
                    field.number == 1 && field.wireType == 0 -> delay = int32(reader.varint())
                    field.number == 2 && field.wireType == 0 -> time = date(reader.varint())
                    else -> reader.skip(field)
                }
            }
            return Event(delay, time)
        }

        /** int32 travels as a 64-bit two's complement varint, so -60 is ten bytes. */
        private fun int32(value: ULong): Int = value.toLong().toInt()

        /** POSIX seconds; 0 means unset. */
        private fun date(value: ULong): Instant? {
            val seconds = value.toLong()
            return if (seconds > 0) Instant.fromEpochSeconds(seconds) else null
        }
    }
}

/** Reads protobuf fields from bytes: varints, length-delimited values and nested messages. */
class ProtobufReader private constructor(private val bytes: ByteArray, private var index: Int, private val end: Int) {
    constructor(data: ByteArray) : this(data, 0, data.size)

    data class Field(val number: Int, val wireType: Int)

    /** The next field's key; null at the end. */
    fun next(): Field? {
        if (index >= end) return null
        val key = varint()
        return Field(number = (key shr 3).toInt(), wireType = (key and 7uL).toInt())
    }

    fun varint(): ULong {
        var result = 0uL
        var shift = 0
        while (index < end && shift < 64) {
            val byte = bytes[index].toInt() and 0xFF
            index += 1
            result = result or ((byte and 0x7F).toULong() shl shift)
            if (byte and 0x80 == 0) return result
            shift += 7
        }
        throw GtfsRealtimeFeed.DecodingException.Truncated()
    }

    /** A length-delimited field as a reader of its own. */
    fun message(): ProtobufReader {
        val range = lengthDelimited()
        return ProtobufReader(bytes, range.first, range.last + 1)
    }

    fun string(): String {
        val range = lengthDelimited()
        return bytes.decodeToString(range.first, range.last + 1)
    }

    fun skip(field: Field) {
        when (field.wireType) {
            0 -> varint()
            1 -> advance(8)
            2 -> lengthDelimited()
            5 -> advance(4)
            else -> throw GtfsRealtimeFeed.DecodingException.UnsupportedWireType(field.wireType)
        }
    }

    private fun lengthDelimited(): IntRange {
        val length = varint()
        if (length > (end - index).toULong()) throw GtfsRealtimeFeed.DecodingException.Truncated()
        val range = index until index + length.toInt()
        index += length.toInt()
        return range
    }

    private fun advance(count: Int) {
        if (end - index < count) throw GtfsRealtimeFeed.DecodingException.Truncated()
        index += count
    }
}
