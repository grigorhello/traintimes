package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.GoTime
import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.toLocalDateTime

/**
 * The arrival wish (TT-223, D103, the Live view canvas's board 23, ending A): 5 s after the train reaches your stop, the
 * ride screen's "Now" rolls into a short warm line picked at random from a pool for the time of day in Toronto, never the
 * one shown last. Analytics compare the wishes (`arrival_wish_shown`, `arrival_wish_closed`). The iPhone's `ArrivalWish`;
 * the words are the strings `wish.<id>`.
 */
data class ArrivalWish(
    /** `goodDay`: the analytics value, and the string `wish.goodDay`. */
    val id: String,
    val period: Period,
) {
    enum class Period(val value: String) {
        MORNING("morning"),
        MIDDAY("midday"),
        EVENING("evening"),
        NIGHT("night"),
        ;

        companion object {
            fun of(value: String): Period? = entries.firstOrNull { it.value == value }
        }
    }

    /** How the wish left the screen. */
    enum class Close(val value: String) {
        /** Done tapped. */
        DONE("done"),

        /** The chevron, or the sheet swiped down. */
        DISMISSED("dismissed"),

        /** The app went to the background. */
        LEFT_APP("left_app"),

        /** The ride ended 2 min after your stop and the sheet closed itself. */
        AUTO("auto"),
    }

    /** The string key of the wish's words. */
    val key: String get() = "wish.$id"

    companion object {
        /** The wish takes "Now"'s place this long after the train reached your stop. */
        const val DELAY_SECONDS = 5.0

        /** `seconds` in `arrival_wish_closed` stops here: the ride ends 2 min after your stop. */
        const val MAX_SECONDS = 120

        /** Morning 3 AM to 11 AM, midday to 4 PM, evening to 9 PM, night to 3 AM, in Toronto. */
        fun period(at: Instant): Period = when (at.toLocalDateTime(GoTime.zone).hour) {
            in 3 until 11 -> Period.MORNING
            in 11 until 16 -> Period.MIDDAY
            in 16 until 21 -> Period.EVENING
            else -> Period.NIGHT
        }

        /** The wishes for that moment: the period's, with Friday's from 3 PM and the weekend's on Saturday and Sunday. */
        fun pool(at: Instant): List<String> {
            val pool = when (period(at)) {
                Period.MORNING -> mutableListOf("goodDay", "greatDay", "goodOne", "enjoyDay")
                Period.MIDDAY -> mutableListOf("goodAfternoon", "enjoyAfternoon", "haveGoodOne", "takeCare")
                Period.EVENING -> mutableListOf("enjoyEvening", "goodEvening", "restWell", "takeCare")
                Period.NIGHT -> mutableListOf("goodNight", "homeSafe", "sleepWell")
            }
            val local = at.toLocalDateTime(GoTime.zone)
            when (local.dayOfWeek) {
                DayOfWeek.FRIDAY -> if (local.hour >= 15) pool += listOf("enjoyWeekend", "happyFriday")
                DayOfWeek.SATURDAY, DayOfWeek.SUNDAY -> pool += "enjoyWeekend"
                else -> Unit
            }
            return pool
        }

        /** A wish from the pool at [at], never [last]; `index(n)` picks one of n (random in the app, fixed in tests). */
        fun pick(at: Instant, last: String?, index: (Int) -> Int): ArrivalWish {
            val all = pool(at)
            val fresh = all.filter { it != last }
            val choices = fresh.ifEmpty { all }
            val picked = choices[index(choices.size).coerceIn(0, choices.size - 1)]
            return ArrivalWish(picked, period(at))
        }
    }
}
