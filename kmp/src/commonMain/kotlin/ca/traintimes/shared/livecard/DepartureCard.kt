package ca.traintimes.shared.livecard

import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.instantOfEpochSeconds
import kotlin.math.roundToLong
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The departure card's train (the iPhone's `Ride` as the alert server keys its watch, `server/src/api.ts`): the trip on
 * its service day between the rider's two stations.
 */
data class CardKey(val tripId: String, val serviceDate: String, val originId: String, val destinationId: String) {
    /** The server's key, `20261222|tripId|origin|destination`, and the phone's name for the card. */
    val id: String get() = "$serviceDate|$tripId|$originId|$destinationId"

    val tripKey: TripKey? get() = serviceDate.toIntOrNull()?.let { TripKey(ServiceDay.fromDateKey(it), tripId) }

    companion object {
        fun of(key: TripKey, originId: String, destinationId: String) = CardKey(key.tripId, key.serviceDay.gtfsDate, originId, destinationId)

        /** A key as [id] writes it; null for anything else. */
        fun parse(id: String): CardKey? {
            val parts = id.split('|')
            if (parts.size != 4 || parts.any { it.isEmpty() }) return null
            return CardKey(parts[1], parts[0], parts[2], parts[3])
        }
    }
}

/**
 * The card as the alert server writes it (`ContentState` in `server/src/activity.ts`, the iPhone's
 * `RideActivityAttributes.ContentState`), key for key, as far as Android reads it; the app writes the same for a card
 * it follows itself ([LiveDeparture.cardState]). Every word comes already made, so the server and the app agree.
 */
@Serializable
data class CardState(
    /** `countingDown`, `boarding` or `departed` before a ride. */
    val phase: String,
    /** "5:16 PM from Union"; once the train has left, "5:16 PM departed". */
    val title: String = "",
    /** "Union", inside the line; null once the train has left. */
    val station: String? = null,
    /** The expected departure in seconds since 1970; null once the train has left. */
    val countdownEnd: Long? = null,
    /** "11 min", or "Departing" once its time has come and it still stands there. */
    val minutes: String? = null,
    val now: String = "",
    /** "Platform", or "Boarding" while it boards; empty in the question. */
    val label: String = "",
    /** "3 min late" while the train counts down late. */
    val delay: String? = null,
    /** The posted platform, "7", Union's pair "7/8"; null while none is posted. */
    val platformNumber: String? = null,
    val late: Boolean = false,
    val position: Double = 0.0,
    val isClose: Boolean = false,
    val updated: String = "",
    /** The train has left with no ride on: the card asks "On board?" with Yes and No (TT-231, D110). */
    val asks: Boolean = false,
) {
    val isBoarding: Boolean get() = phase == BOARDING
    val isAsking: Boolean get() = phase == DEPARTED && asks

    /** The expected departure, for the notification's time. */
    val leavesAt: Instant? get() = countdownEnd?.let { instantOfEpochSeconds(it.toDouble()) }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val COUNTING_DOWN = "countingDown"
        const val BOARDING = "boarding"
        const val DEPARTED = "departed"

        private val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        /** The state a push or the phone's store carries; null when it is not one. */
        fun decode(text: String?): CardState? = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/**
 * One `type: card` data message from the alert server (TT-300, `cardData` in `server/src/fcm.ts`): the card's start, an
 * update or its end, with the state to show, when the card goes stale, and the alert's title when the update alerts
 * (time to board, the question).
 */
data class CardPush(
    val key: CardKey,
    val event: Event,
    val state: CardState,
    /** When the server wrote it: an older push than the card shows is dropped, as iOS drops one. */
    val sentAt: Instant?,
    /** When the card should leave by itself: the question's end. */
    val staleAt: Instant?,
    /** "Time to board the 4:29 PM train", "On the 4:29 PM train?": this update buzzes. */
    val alertTitle: String?,
) {
    enum class Event { START, UPDATE, END }

    /** Time to board: an alerting update that does not ask (the start's alert, "7:13 AM departs in 30 min", is the card's own first sound). */
    val boardsNow: Boolean get() = event == Event.UPDATE && alertTitle != null && !state.isAsking

    companion object {
        fun of(data: Map<String, String>): CardPush? {
            if (data["type"] != "card") return null
            val event = when (data["event"]) {
                "start" -> Event.START
                "update" -> Event.UPDATE
                "end" -> Event.END
                else -> return null
            }
            val key = CardKey(
                tripId = data["tripId"].orEmpty(),
                serviceDate = data["serviceDate"].orEmpty(),
                originId = data["originId"].orEmpty(),
                destinationId = data["destinationId"].orEmpty(),
            )
            if (CardKey.parse(key.id) == null) return null
            val state = CardState.decode(data["state"]) ?: return null
            fun seconds(name: String) = data[name]?.toDoubleOrNull()?.let(::instantOfEpochSeconds)
            return CardPush(key, event, state, seconds("timestamp"), seconds("staleDate"), data["title"]?.takeIf { it.isNotEmpty() })
        }
    }
}

/**
 * The words Android draws around the server's (D164 (j), (p)): Android draws the card itself from a title and a line,
 * so the platform pill and the minutes become words. The app passes its resources; tests pass [ENGLISH].
 */
data class CardWords(
    /** "Platform %s". */
    val platform: String,
    /** "Platform –", while none is posted. */
    val platformPending: String,
    /** "Boarding". */
    val boarding: String,
    /** "leaves in %s". */
    val leavesIn: String,
    /** "On board?". */
    val question: String,
    /** "Board", the status bar chip while the train boards. */
    val boardChip: String,
) {
    companion object {
        val ENGLISH = CardWords("Platform %s", "Platform –", "Boarding", "leaves in %s", "On board?", "Board")
    }
}

/**
 * What the Android card shows for a [CardState] (D164 (j), the Android differences canvas, board 4): the title, the line
 * under it and the status bar chip, with Yes and No while it asks.
 *
 * - Counting down: "11 min · Platform 7" over "5:16 PM from Union · 3 min late", chip "11min".
 * - Boarding: "Boarding · Platform 7" over "5:16 PM from Union · leaves in 1 min" ("· Departing" past its time), chip
 *   "Board".
 * - The question: "On board?" over "5:16 PM departed", the chip the mark alone.
 */
data class DepartureCardContent(
    val title: String,
    val text: String,
    /** The status bar chip's words, 7 characters at most so Android shows them whole; null shows the mark alone. */
    val chip: String?,
    val asks: Boolean,
) {
    companion object {
        private const val SEPARATOR = " · "
        /** Android shows a chip's words whole under 7 characters. */
        private const val CHIP_MAX = 7

        fun of(state: CardState, words: CardWords): DepartureCardContent {
            if (state.isAsking) return DepartureCardContent(words.question, state.title, chip = null, asks = true)
            if (state.phase == CardState.DEPARTED) return DepartureCardContent(state.title, "", chip = null, asks = false)
            val platform = state.platformNumber?.let { words.platform.replace("%s", it) } ?: words.platformPending
            val minutes = state.minutes
            val departing = minutes == Copy.text("schedule.departing")
            if (state.isBoarding) {
                val leaves = when {
                    minutes == null -> null
                    departing -> minutes
                    else -> words.leavesIn.replace("%s", minutes)
                }
                return DepartureCardContent(
                    title = words.boarding + SEPARATOR + platform,
                    text = listOfNotNull(state.title, leaves).joinToString(SEPARATOR),
                    chip = words.boardChip,
                    asks = false,
                )
            }
            return DepartureCardContent(
                title = listOfNotNull(minutes, platform).joinToString(SEPARATOR),
                text = listOfNotNull(state.title, state.delay).joinToString(SEPARATOR),
                chip = minutes?.takeUnless { departing }?.replace(" ", "")?.takeIf { it.length <= CHIP_MAX },
                asks = false,
            )
        }
    }
}

/** A card showing on the phone (TT-310): when its state was written and when it leaves, in seconds since 1970. */
@Serializable
data class ShownCard(val sentAt: Long, val staleAt: Long? = null) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = MapSerializer(String.serializer(), serializer())

        /** The cards showing by their key's id, as the phone keeps them. */
        fun encode(cards: Map<String, ShownCard>): String = json.encodeToString(serializer, cards)

        fun decode(text: String?): Map<String, ShownCard> = text?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
    }
}

/** A switched-on alert stands behind the card's train (the iPhone's `AlertRule.covers(_ ride:)`, TT-240, D118). */
fun AlertRule.covers(card: CardKey): Boolean {
    if (paused || origin.id != card.originId || destination.id != card.destinationId) return false
    val key = card.tripKey ?: return false
    return when (kind) {
        AlertRule.Kind.THIS_TRIP -> trip == key
        AlertRule.Kind.REPEATING -> key.serviceDay.isoWeekday in weekdays
    }
}

/** Seconds since 1970, as the card's JSON carries times. */
internal fun Instant.epochSecondsRounded(): Long = (toEpochMilliseconds() / 1000.0).roundToLong()
