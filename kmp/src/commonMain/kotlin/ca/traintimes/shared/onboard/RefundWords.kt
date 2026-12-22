package ca.traintimes.shared.onboard

import ca.traintimes.shared.alerts.IsoInstantSerializer
import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.StationNames
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The money back reminder's late ride as kept on the phone (the iPhone's `LateRides.Entry`, TT-289, D155): the ride, when
 * its strip became due (the next arrival after it), the Not nows, when the pause after one ends and whether it is over.
 */
@Serializable
data class LateRideEntry(
    val ride: LateRide,
    @Serializable(with = IsoInstantSerializer::class) val dueAt: Instant? = null,
    val notNows: Int = 0,
    @Serializable(with = IsoInstantSerializer::class) val pausedUntil: Instant? = null,
    val isOver: Boolean = false,
) {
    fun encoded(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decoded(text: String): LateRideEntry? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}

/**
 * The money back strip's words (the iPhone's `RefundStrip`, TT-289, D155, Live view board 63): "Arrived 18 min late" and
 * "GO may refund your 5:13 PM trip yesterday." (today, yesterday, else "on Tue, Dec 15").
 */
data class RefundStrip(val title: String, val line: String) {
    companion object {
        fun of(ride: LateRide, now: Instant, formatter: TimeFormatter): RefundStrip = RefundStrip(
            title = Copy.text("refund.strip.title", TimeFormatter.duration(ride.minutesLate)),
            line = Copy.text("refund.strip.line", formatter.time(ride.departs), dayWord(ride.day, now)),
        )

        fun dayWord(day: ServiceDay, now: Instant): String = when (day.daysTo(ServiceDay.calendarDayContaining(now))) {
            0 -> Copy.text("refund.day.today")
            1 -> Copy.text("refund.day.yesterday")
            else -> Copy.text("refund.day.on", day.shortLabel)
        }
    }
}

/**
 * The sheet behind See how (the iPhone's `RefundSheet`, TT-289, D155, Live view board 64): the trip's facts, the small
 * print with GO's last day, and the trip details Copy puts on the clipboard, one fact a line.
 */
data class RefundSheet(
    val line: Line?,
    /** "Tue, Dec 15". */
    val day: String,
    /** "Union to Clarkson". */
    val route: String,
    /** "18 min late". */
    val late: String,
    val leftAt: String,
    val dueAt: String,
    val arrived: String,
    val lead: String,
    val smallPrint: String,
    val copyText: String,
) {
    companion object {
        /** Our page, which forwards to GO's claim page (`website/refund/`). */
        const val CLAIM_URL = "https://traintimes.ca/refund"

        fun of(ride: LateRide, formatter: TimeFormatter): RefundSheet {
            val minutes = TimeFormatter.duration(ride.minutesLate)
            val leftAt = formatter.time(ride.departs)
            val dueAt = formatter.time(ride.due)
            val arrived = formatter.time(ride.arrived)
            val copy = listOf(
                ride.lineName?.let { Copy.text("refund.copy.train_line", it) } ?: Copy.text("refund.copy.train"),
                Copy.text("refund.copy.day", ride.day.shortLabel, ride.day.year),
                Copy.text("refund.copy.route", formName(ride.originName), formName(ride.destinationName)),
                Copy.text("refund.copy.scheduled", leftAt, dueAt),
                Copy.text("refund.copy.arrived", arrived, minutes),
            ).joinToString("\n")
            return RefundSheet(
                line = ride.line,
                day = ride.day.shortLabel,
                route = Copy.text("refund.sheet.route", StationNames.short(ride.originName), StationNames.short(ride.destinationName)),
                late = Copy.text("refund.sheet.late", minutes),
                leftAt = leftAt,
                dueAt = dueAt,
                arrived = arrived,
                lead = Copy.text("refund.sheet.lead", TimeFormatter.duration(LateRideRule.MINUTES_LATE)),
                // "Jan 14" never breaks across two lines.
                smallPrint = Copy.text("refund.sheet.small_print", formatter.shortDate(ride.claimBy.noon).replace(' ', '\u00A0')),
                copyText = copy,
            )
        }

        /** A station as GO's form lists it: "Union Station GO" is "Union Station", "Clarkson GO" is "Clarkson". */
        fun formName(name: String): String = if (name.endsWith(" GO") && name.length > 3) name.dropLast(3) else name
    }
}
