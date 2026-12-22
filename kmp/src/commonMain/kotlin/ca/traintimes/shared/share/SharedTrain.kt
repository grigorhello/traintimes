package ca.traintimes.shared.share

import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.StationNames
import ca.traintimes.shared.models.TripKey
import kotlin.time.Instant

/**
 * A train shared from Trip details or the ride screen (the iPhone's `SharedTrain`, TT-291, D160; TT-311 on Android): the
 * words the share sheet sends, and the link to the train's page on traintimes.ca (TT-290, D158). The link holds the
 * train, its service day and the two stations, nothing about the rider or the phone; a friend with the app opens it as
 * that train's Trip details.
 */
data class SharedTrain(
    val key: TripKey,
    val originId: String,
    val destinationId: String,
    /** The stations as the app names them in a sentence, "Clarkson", "Union" (`StationNames.short`). */
    val origin: String,
    val destination: String,
    /** The scheduled departure from the origin: the train's name, "the 5:13 PM" (D9). */
    val departure: Instant,
    /** The arrival at the destination as expected now: the live time when late, else the timetable's. */
    val arrival: Instant,
    /** Shared from the ride screen: "I’m on the 5:13 PM train."; before the ride, "I’m taking the 5:13 PM from Clarkson." */
    val isRiding: Boolean,
) {
    constructor(key: TripKey, from: Station, to: Station, departure: Instant, arrival: Instant, isRiding: Boolean) : this(
        key = key,
        originId = from.id,
        destinationId = to.id,
        origin = StationNames.short(from.name),
        destination = StationNames.short(to.name),
        departure = departure,
        arrival = arrival,
        isRiding = isRiding,
    )

    /** The message before the link, every time from the one formatter. */
    fun text(formatter: TimeFormatter): String = if (isRiding) {
        Copy.text("share.on_train", formatter.time(departure), destination, formatter.time(arrival))
    } else {
        Copy.text("share.before", formatter.time(departure), origin, destination, formatter.time(arrival))
    }

    /** `https://traintimes.ca/ride/?t=<trip id>&d=<yyyymmdd>&f=<stop>&to=<stop>`, the page TT-290 serves. */
    val url: String get() = SharedTrainLink.url(key, originId, destinationId)
}

/**
 * The shared train's link (TT-290, D158), made by [SharedTrain] and read back by the app it opens in (the iPhone's
 * `NotificationLink(sharedTrain:today:)`, D160): traintimes.ca or www, `/ride/`, the four values.
 */
object SharedTrainLink {
    const val HOST = "traintimes.ca"
    const val PATH = "/ride/"

    /** Where a shared link goes. */
    sealed interface Target {
        /** Trip details for the train, over Schedule on the sharer's two stations. */
        data class Trip(val key: TripKey, val originId: String, val destinationId: String) : Target

        /** A past day's train: Schedule on its route at Now, as a widget's route does. */
        data class Route(val originId: String, val destinationId: String) : Target
    }

    fun url(key: TripKey, originId: String, destinationId: String): String =
        "https://$HOST$PATH?" + listOf("t" to key.tripId, "d" to key.serviceDay.gtfsDate, "f" to originId, "to" to destinationId)
            .joinToString("&") { (name, value) -> "$name=${encode(value)}" }

    /** Where [link] goes on [today]; null for any link that is not a whole shared train's. */
    fun target(link: String, today: ServiceDay): Target? {
        val rest = link.removePrefix("https://").takeIf { it != link } ?: return null
        val authority = rest.substringBefore('/').substringBefore('?').lowercase()
        if (authority != HOST && authority != "www.$HOST") return null
        val path = "/" + rest.substringAfter('/', "").substringBefore('?').substringBefore('#')
        if (path !in setOf("/ride", PATH, "${PATH}index.html")) return null
        val items = LinkedHashMap<String, String>()
        rest.substringAfter('?', "").substringBefore('#').split('&').filter { it.isNotEmpty() }.forEach { pair ->
            val name = decode(pair.substringBefore('='))
            val value = decode(pair.substringAfter('=', ""))
            if (value.isNotEmpty() && name !in items) items[name] = value
        }
        val tripId = items["t"] ?: return null
        val date = items["d"]?.takeIf { it.length == 8 && it.all(Char::isDigit) } ?: return null
        val day = validDay(date.toInt()) ?: return null
        val originId = items["f"] ?: return null
        val destinationId = items["to"] ?: return null
        return if (day < today) Target.Route(originId, destinationId) else Target.Trip(TripKey(day, tripId), originId, destinationId)
    }

    /** A real calendar date, 20261220; null for 20261341. */
    private fun validDay(dateKey: Int): ServiceDay? {
        val day = ServiceDay.fromDateKey(dateKey)
        return runCatching { day.adding(0) }.getOrNull()?.takeIf { it == day }
    }

    private const val SAFE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    private fun encode(text: String): String = buildString {
        for (byte in text.encodeToByteArray()) {
            val char = byte.toInt().toChar()
            if (byte >= 0 && char in SAFE) append(char) else append('%').append((byte.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
        }
    }

    private fun decode(text: String): String {
        val bytes = ArrayList<Byte>(text.length)
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (char == '%' && index + 3 <= text.length) {
                val value = text.substring(index + 1, index + 3).toIntOrNull(16)
                if (value != null) {
                    bytes.add(value.toByte())
                    index += 3
                    continue
                }
            }
            if (char == '+') bytes.add(' '.code.toByte()) else char.toString().encodeToByteArray().forEach(bytes::add)
            index += 1
        }
        return bytes.toByteArray().decodeToString()
    }
}
