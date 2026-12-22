package ca.traintimes.shared.livecard

import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.Platform
import ca.traintimes.shared.models.StationNames
import ca.traintimes.shared.models.TrainStatus
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.rules.BoardingRule
import ca.traintimes.shared.rules.isUsable
import kotlin.time.Instant

/**
 * Before departure (the iPhone's `LiveDeparture`, TT-177, D69; TT-233, D114): an alerted train goes live 30 min before
 * its expected departure. It counts down, shows the platform once posted and a delay as the feed reports it, boards while
 * it stands at the rider's station ([BoardingRule]; with no position, the last 2 min), and once it has left asks
 * "On board?" until 10 min after its time, or until the rider's stop if that is sooner (TT-231, D110). The alert server
 * runs the same rule (`phaseAt` in `server/src/activity.ts`). One train at a time: of the alerted trains, the one that
 * leaves first.
 */
class LiveDeparture private constructor(val departure: Departure, val phase: Phase) {
    enum class Phase { COUNTING_DOWN, BOARDING, DEPARTED }

    val key: TripKey get() = departure.id

    /** The expected departure, else the scheduled one. */
    val leaves: Instant get() = departure.departureTime

    /** When the window ends: 10 min after the expected departure, or at the expected arrival at the rider's stop if sooner. */
    val endsAt: Instant get() = endsAt(departure)

    /** The posted platform; null while it is pending. */
    val platform: String? get() = (departure.trip.platform as? Platform.Published)?.name

    /** Minutes late, from the live status (D12: from 3 min); null on time or without live data. */
    val delayMinutes: Int? get() = (departure.status as? TrainStatus.Delayed)?.minutes

    /** Whole minutes until the train leaves, as the timeline's cards count them, and 1 at least. */
    fun minutes(now: Instant): Int = maxOf(1, (leaves.secondsSince(now) / 60).toInt())

    /** Its time has come and it has not left: it still stands at the station, so the minutes give way to "Departing". */
    fun isDeparting(now: Instant): Boolean = phase != Phase.DEPARTED && now >= leaves

    /**
     * The card at [now] (the iPhone's `ContentState(departure:from:now:deviceNow:formatter:)`): "5:13 PM from Clarkson" over
     * the minutes, "Platform" or "Boarding" with the posted platform, "3 min late" while late; once it has left, "5:13 PM
     * departed" and the question. The alert server writes the same words (`contentState` in `server/src/activity.ts`).
     */
    fun cardState(originName: String, now: Instant, formatter: TimeFormatter): CardState {
        val time = formatter.time(leaves)
        val asks = phase == Phase.DEPARTED
        val station = StationNames.short(originName)
        val late = !asks && delayMinutes != null
        return CardState(
            phase = when (phase) {
                Phase.COUNTING_DOWN -> CardState.COUNTING_DOWN
                Phase.BOARDING -> CardState.BOARDING
                Phase.DEPARTED -> CardState.DEPARTED
            },
            title = if (asks) Copy.text("depart.ask.line", time) else Copy.text("depart.fromLine", time, station),
            station = if (asks) null else station,
            countdownEnd = if (asks) null else leaves.epochSecondsRounded(),
            minutes = when {
                asks -> null
                isDeparting(now) -> Copy.text("schedule.departing")
                else -> TimeFormatter.duration(minutes(now))
            },
            label = when {
                asks -> ""
                phase == Phase.BOARDING -> Copy.text("depart.boardingLabel")
                else -> Copy.text("depart.platformLabel")
            },
            delay = if (late) delayMinutes?.let { Copy.text("onboard.late", TimeFormatter.duration(it)) } else null,
            platformNumber = if (asks) null else platform,
            late = late,
            isClose = phase == Phase.BOARDING,
            updated = Copy.text("live.updated", formatter.time(now)),
            asks = asks,
        )
    }

    companion object {
        /** The window opens this many seconds before the expected departure. */
        const val WINDOW_SECONDS = 30 * 60.0
        /** Boarding from this many seconds before the expected departure, when no position says where the train is. */
        const val BOARDING_LEAD_SECONDS = 2 * 60.0
        /** The question after departure stays this many seconds at most, then the window ends (TT-231, D110). */
        const val ASK_FOR_SECONDS = 10 * 60.0

        /** The departure's state at [now]; null outside its window, and for a train that does not run (cancelled, stop skipped). */
        fun of(departure: Departure, now: Instant): LiveDeparture? {
            if (!departure.isUsable) return null
            val until = departure.departureTime.secondsSince(now)
            if (until > WINDOW_SECONDS || now >= endsAt(departure)) return null
            val phase = when (BoardingRule.phase(departure, now)) {
                is BoardingRule.Phase.Departed -> Phase.DEPARTED
                BoardingRule.Phase.Boarding -> Phase.BOARDING
                // With no position to go by the last 2 min read Boarding, by the clock (D69); with one, only the train
                // standing at the station does.
                BoardingRule.Phase.Waiting ->
                    if (!BoardingRule.hasSighting(departure, now) && until <= BOARDING_LEAD_SECONDS) Phase.BOARDING else Phase.COUNTING_DOWN
            }
            return LiveDeparture(departure, phase)
        }

        fun endsAt(departure: Departure): Instant {
            val leaves = departure.departureTime
            val arrival = departure.expectedArrival ?: departure.trip.scheduledArrival
            return minOf(leaves.plusSeconds(ASK_FOR_SECONDS), maxOf(arrival, leaves))
        }

        /**
         * The live departure among [departures] at [now]: the alerted train in its window that leaves first; null when none
         * is. A train that has left (its question) gives way to one still to leave.
         */
        fun earliest(departures: List<Departure>, now: Instant, isAlerted: (Departure) -> Boolean): LiveDeparture? =
            departures
                .mapNotNull { of(it, now) }
                .filter { isAlerted(it.departure) }
                .minWithOrNull(compareBy({ if (it.phase == Phase.DEPARTED) 1 else 0 }, { it.leaves }, { it.key.tripId }))
    }
}
