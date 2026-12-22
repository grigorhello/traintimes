package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.realtime.TrainPosition
import kotlin.math.abs
import kotlin.time.Instant

/**
 * Rides start by themselves (TT-242, D120): whether the phone left the rider's station with the alerted train. Pure: the
 * automatic ride's watch feeds it the phone's fixes and GO's positions of the trip and of its rivals as they come, and asks
 * for a verdict on each fix and each look. Its numbers are its own constants. The iPhone's `AutoRideRule`, case for case.
 *
 * All five must hold for a start:
 * - **Y1 · At the station.** A good fix within 300 m of the origin point, measured at or after L − 15 min; a stationary
 *   fix there counts while it is the latest, up to `RideEngine.STATIONARY_TIMEOUT_SECONDS`. At a covered station (Union's
 *   shed), and for a watch armed at or after L, the covered form: the first good fix after L − 60 s is 150 m or less off
 *   the track, 300 to 1,500 m along, and the next good fix is farther along.
 * - **Y2 · Leaves with it.** From Tp (the first good fix 300 m or more along) for 45 s: every good fix 150 m or less off
 *   the track, their median 60 m or less, 25 km/h or more from 30 s on, no standstill under 2 m/s longer than 10 s (a
 *   pause counts: a stationary update where the system sends one, a gap over 10 s where it does not; a gap over 20 s
 *   always), and 600 m or more past the stop at the end. A failure starts the 45 s again.
 * - **Y3 · GO agrees.** Two positions of the trip with their vehicle's own time, at or after Tp, 20 s or more apart, each
 *   90 s old or less when read, where the phone (interpolated to that moment) and the train are within 400 m along the
 *   track and that gap changes by 100 m or less between the two.
 * - **Y4 · No rival.** No other trip leaving within 180 s on the same track, until the tracks part, its position is
 *   800 m or more from the phone, or it stays more than 400 m from the phone at two positions 20 s apart while Y3 holds.
 * - **Y5 · Room.** 5 min or more to the rider's stop, and no answer yet.
 *
 * Not on board, after the train left, on fresh good fixes only: the phone stayed within 300 m of the station for 60 s (or a
 * held stationary fix there) while GO places the train 800 m or more along; or it was 300 m or more off the track for 60 s;
 * or it was never at the station and, as the train left, more than 1,500 m from it and 300 m off the track.
 *
 * No verdict before the train has left (`leftAt`). Until `min(leftAt + 180 s, L + 6 min)` it waits; after that it is
 * unsure, with the first reason that applies, and a start is still allowed while all five hold.
 *
 * The undo by itself (TT-243, D120, [undoVerdict]): the ride engine runs the same rule on its own fixes and the feed's
 * positions for the first 10 min of a ride that started by itself, and ends it when the phone stayed, went 300 m or more
 * off the line for 60 s on fresh moving fixes, or fell behind: at two positions with their vehicle's time, 20 s or more
 * apart and each 90 s old or less, the train more than 600 m ahead of the phone along the track at the position's own
 * time. Never on missing fixes, a pause or a stationary fix.
 */
class AutoRideRule private constructor(
    val originId: String,
    /** The watch armed at or after L (an app opened on the moving train): the covered form counts at any station. */
    private val armedLate: Boolean,
    /** The good fixes placed on the track, with Y1, Y2 and the phone's place at a moment. */
    private val fixes: PlacedFixes,
) {
    sealed interface Verdict {
        data object Starts : Verdict
        data object NotOnBoard : Verdict
        data object Waiting : Verdict
        data class Unsure(val reason: AutoRideCheck.Reason) : Verdict
    }

    /** The undo by itself's verdict (TT-243, D120): the ride keeps going, or why it ends. */
    enum class Undo { KEEPS, STAYED, OFF_THE_LINE, FALLING_BEHIND }

    /** What the watch knows at the moment it asks. */
    data class Moment(
        val now: Instant,
        /** L: the train's expected departure from the rider's station, as last read. */
        val departure: Instant,
        /** When the train left, as the watch stamped it; null while it has not. */
        val leftAt: Instant?,
        /** The expected arrival at the rider's stop. */
        val arrival: Instant,
        /** Yes, No or a ride for this trip came first. */
        val answered: Boolean = false,
    )

    /** A good fix's place, kept [KEEPS_FIXES_SECONDS] for the rivals' tracks. */
    private class Place(val at: Instant, val point: GeoPoint, val along: Double, val off: Double)

    /** One of GO's positions, placed on this trip's track. */
    private class Sighting(
        val reportedAt: Instant,
        val readAt: Instant,
        val point: GeoPoint,
        val along: Double,
        val hasVehicleTime: Boolean,
    ) {
        val isFresh: Boolean get() = readAt.secondsSince(reportedAt) <= FEED_MAX_AGE_SECONDS
    }

    private val shape: TrackShape get() = fixes.shape
    private val originAlong: Double get() = fixes.originAlong
    private val marks: List<PlacedFixes.Mark> get() = fixes.marks
    private val places = mutableListOf<Place>()
    private val sightings = mutableListOf<Sighting>()
    private var rivals: List<RivalTrain> = emptyList()
    private val rivalSightings = mutableMapOf<String, MutableList<Sighting>>()

    /** Rivals whose track the phone was seen leaving, by trip id. */
    private val parted = mutableSetOf<String>()

    // Observations

    /** A fix from the phone as it came at [now]; only good ones count. */
    fun observe(fix: LocationFix, now: Instant) {
        // Fixes come in order; one measured before the last is dropped.
        val mark = fixes.add(fix, now) ?: return
        val place = Place(mark.at, mark.point, mark.along, mark.off)
        places += place
        places.removeAll { now.secondsSince(it.at) > KEEPS_FIXES_SECONDS }
        for (rival in rivals) {
            if (rival.trip.tripId !in parted && hasParted(rival, place)) parted += rival.trip.tripId
        }
    }

    /** GO's position of the trip, read at [readAt]. A position already seen is dropped. */
    fun observe(position: TrainPosition, readAt: Instant) {
        if (sightings.any { it.reportedAt == position.reportedAt }) return
        sightings += sighting(position, readAt)
        sightings.sortBy { it.reportedAt }
    }

    /** The trains leaving the station close to this one ([RivalTrainsProviding]), as last read. */
    fun setRivals(trains: List<RivalTrain>) {
        rivals = trains
        for (rival in trains) {
            if (rival.trip.tripId !in parted && places.any { hasParted(rival, it) }) parted += rival.trip.tripId
        }
    }

    /** GO's position of a rival, read at [readAt]. */
    fun observe(position: TrainPosition, rival: String, readAt: Instant) {
        val list = rivalSightings.getOrPut(rival) { mutableListOf() }
        if (list.any { it.reportedAt == position.reportedAt }) return
        list += sighting(position, readAt)
        list.sortBy { it.reportedAt }
    }

    private fun sighting(position: TrainPosition, readAt: Instant) = Sighting(
        reportedAt = position.reportedAt, readAt = readAt, point = position.coordinate,
        along = shape.project(position.coordinate).along - originAlong, hasVehicleTime = position.hasVehicleTime,
    )

    // The verdict

    fun verdict(moment: Moment): Verdict {
        val leftAt = moment.leftAt
        if (leftAt == null || moment.answered) return Verdict.Waiting
        val room = hasRoom(moment)
        val y1 = isAtStation(moment)
        val tp = fixes.tp()
        val y2 = tp?.let { leavesWith(it) } ?: false
        val y3 = tp?.let { agrees(it) } ?: false
        val y4 = tp?.let { hasNoRival(moment, it, y3) } ?: false
        if (room && y1 && y2 && y3 && y4) return Verdict.Starts
        if (isNotOnBoard(moment, leftAt, y1)) return Verdict.NotOnBoard
        val deadline = minOf(leftAt.plusSeconds(DECIDE_SPAN_SECONDS), moment.departure.plusSeconds(DECIDE_CAP_SECONDS))
        if (moment.now < deadline) return Verdict.Waiting
        if (!room) return Verdict.Unsure(AutoRideCheck.Reason.SHORT)
        if (!y1) return Verdict.Unsure(AutoRideCheck.Reason.NO_STATION)
        if (tp != null && !y2) return Verdict.Unsure(AutoRideCheck.Reason.WEAK_FIXES)
        // No good fix since the train left (missing or not accurate enough): the phone failed, not GO's feed. A stationary
        // fix that still held when it left is a phone standing still, as Y1 and "stayed" read it, not a failure.
        val held = marks.lastOrNull()?.let { it.isStationary && it.at.plusSeconds(RideEngine.STATIONARY_TIMEOUT_SECONDS) >= leftAt } ?: false
        if (tp == null && !held && marks.none { it.at >= leftAt }) return Verdict.Unsure(AutoRideCheck.Reason.WEAK_FIXES)
        if (!y3) return Verdict.Unsure(AutoRideCheck.Reason.NO_FEED)
        return Verdict.Unsure(AutoRideCheck.Reason.RIVAL)
    }

    // Y5

    private fun hasRoom(moment: Moment): Boolean = moment.arrival.secondsSince(moment.now) >= ROOM_SECONDS

    // Y1

    private val isCovered: Boolean get() = originId in COVERED_STATIONS

    private fun isAtStation(moment: Moment): Boolean {
        if ((armedLate || isCovered) && coveredForm(moment)) return true
        // The system sends nothing while the phone is still: its stationary fix holds while it is the latest.
        if (isCovered) return false
        val seen = fixes.seenAtStation(moment.now) ?: return false
        return seen >= moment.departure.plusSeconds(-STATION_LEAD_SECONDS)
    }

    private fun coveredForm(moment: Moment): Boolean =
        fixes.coveredStart(moment.departure.plusSeconds(-COVERED_LEAD_SECONDS)) != null

    // Y2

    private fun leavesWith(tp: Instant): Boolean = fixes.leaves(tp) { it.along >= LEAVE_PAST }

    // Y3

    private class Gap(val at: Instant, val gap: Double)

    /** The phone's gaps to the trip's usable positions from Tp on, oldest first. */
    private fun gaps(tp: Instant): List<Gap> = sightings.mapNotNull { sighting ->
        if (!sighting.hasVehicleTime || !sighting.isFresh || sighting.reportedAt < tp) return@mapNotNull null
        val phone = fixes.phoneAlong(sighting.reportedAt) ?: return@mapNotNull null
        Gap(sighting.reportedAt, phone - sighting.along)
    }

    private fun agrees(tp: Instant): Boolean {
        val gaps = gaps(tp).filter { abs(it.gap) <= FEED_GAP }
        for ((index, a) in gaps.withIndex()) {
            for (b in gaps.subList(index + 1, gaps.size)) {
                if (b.at.secondsSince(a.at) >= FEED_SPAN_SECONDS && abs(b.gap - a.gap) <= FEED_DRIFT) return true
            }
        }
        return false
    }

    // Y4

    private fun hasNoRival(moment: Moment, tp: Instant, agrees: Boolean): Boolean = rivals.all { rival ->
        if (abs(rival.departure.secondsSince(moment.departure)) > RIVAL_WINDOW_SECONDS || !isOnSameTrack(rival)) {
            true
        } else {
            isResolved(rival, tp, agrees)
        }
    }

    private fun isOnSameTrack(rival: RivalTrain): Boolean =
        shape.project(rival.shape.pointAt(rival.originAlong + RIVAL_LEAD)).off <= RIVAL_TRACK

    /** A good fix past the station, on this trip's track and off the rival's. */
    private fun hasParted(rival: RivalTrain, place: Place): Boolean {
        if (place.along < LEAVE_ALONG || place.off > RIVAL_TRACK) return false
        return rival.shape.project(place.point, rival.originAlong).off >= RIVAL_PARTED
    }

    private fun isResolved(rival: RivalTrain, tp: Instant, agrees: Boolean): Boolean {
        if (rival.trip.tripId in parted) return true
        val fresh = rivalSightings[rival.trip.tripId].orEmpty().filter { it.isFresh && it.reportedAt >= tp }
        // Its position far from the phone.
        for (sighting in fresh) {
            val phone = fixes.phoneAlong(sighting.reportedAt) ?: continue
            if (TrackShape.distance(shape.pointAt(phone + originAlong), sighting.point) >= RIVAL_AWAY) return true
        }
        // Behind or ahead of the phone along the track at two positions 20 s apart, while this trip agrees.
        if (!agrees) return false
        val apart = fresh.filter { sighting ->
            val phone = fixes.phoneAlong(sighting.reportedAt) ?: return@filter false
            abs(phone - sighting.along) > FEED_GAP
        }
        val first = apart.firstOrNull() ?: return false
        return apart.last().reportedAt.secondsSince(first.reportedAt) >= FEED_SPAN_SECONDS
    }

    // Not on board

    private fun isNotOnBoard(moment: Moment, leftAt: Instant, atStation: Boolean): Boolean {
        val last = marks.lastOrNull() ?: return false
        val isFresh = moment.now.secondsSince(last.at) < GOOD_AGE_SECONDS
        if (stayed(moment.now, leftAt)) return true
        // Went elsewhere: off the track for 60 s.
        if (isFresh && fixes.spans(leftAt) { it.off >= ELSEWHERE_OFF }) return true
        // Never at the station, and far from it and off the track as the train left.
        if (!atStation) {
            val atLeft = marks.lastOrNull { it.at <= leftAt.plusSeconds(GOOD_AGE_SECONDS) }
            if (atLeft != null && leftAt.secondsSince(atLeft.at) <= STAY_SPAN_SECONDS &&
                atLeft.fromOrigin > ELSEWHERE_FAR && atLeft.off >= ELSEWHERE_OFF
            ) {
                return true
            }
        }
        return false
    }

    /**
     * Stayed: within 300 m of the station for 60 s, or a stationary fix there that still holds, while GO places the train
     * 800 m along. Not on board's check, and the undo by itself's (TT-243).
     */
    private fun stayed(now: Instant, after: Instant): Boolean {
        val last = marks.lastOrNull() ?: return false
        val isFresh = now.secondsSince(last.at) < GOOD_AGE_SECONDS
        val held = last.isStationary && last.fromOrigin <= STAY_RADIUS &&
            now.secondsSince(last.at) <= RideEngine.STATIONARY_TIMEOUT_SECONDS
        if (!(held || (isFresh && fixes.spans(after) { it.fromOrigin <= STAY_RADIUS }))) return false
        val train = sightings.lastOrNull { it.isFresh } ?: return false
        return now.secondsSince(train.readAt) <= FEED_MAX_AGE_SECONDS && train.along >= STAY_TRAIN_ALONG
    }

    // The undo by itself (TT-243, D120)

    /**
     * Whether the ride that started by itself ends now, and why: the phone stayed, went off the line, or fell behind the
     * train. Only on what the phone and the feed said: missing fixes, a pause or a stationary fix never undo off the line
     * or behind (on a smooth train the system may send nothing while the feed moves on, TT-220).
     */
    fun undoVerdict(now: Instant): Undo {
        if (stayed(now, Instant.DISTANT_PAST)) return Undo.STAYED
        val last = marks.lastOrNull()
        if (last != null && now.secondsSince(last.at) < GOOD_AGE_SECONDS &&
            fixes.spans(Instant.DISTANT_PAST) { it.off >= ELSEWHERE_OFF && !it.isStationary }
        ) {
            return Undo.OFF_THE_LINE
        }
        if (isFallingBehind()) return Undo.FALLING_BEHIND
        return Undo.KEEPS
    }

    /**
     * At two of the trip's positions with their vehicle's time, 20 s or more apart and each 90 s old or less when read, the
     * train is more than 600 m ahead of the phone along the track at the position's own time, the phone's moving fixes
     * interpolated to it. The phone's place now is never set against a position: a 45 s old position of a train at
     * 100 km/h is 1.2 km behind it.
     */
    private fun isFallingBehind(): Boolean {
        val behind = sightings.mapNotNull { sighting ->
            if (!sighting.hasVehicleTime || !sighting.isFresh) return@mapNotNull null
            val phone = fixes.movingPhoneAlong(sighting.reportedAt) ?: return@mapNotNull null
            if (sighting.along - phone > BEHIND_GAP) sighting.reportedAt else null
        }
        val first = behind.firstOrNull() ?: return false
        return behind.last().secondsSince(first) >= FEED_SPAN_SECONDS
    }

    companion object {
        /** A good fix: this accurate or better, and younger than [GOOD_AGE_SECONDS] when it came. */
        const val GOOD_ACCURACY = 100.0
        const val GOOD_AGE_SECONDS = 10.0

        /** Speed is the along-track distance over the good fixes of the last 8 s. */
        const val SPEED_SPAN_SECONDS = 8.0

        /** Tp: the first good fix this far along. */
        const val LEAVE_ALONG = 300.0

        /** Y1: within this distance of the origin point, from this long before L. */
        const val STATION_RADIUS = 300.0
        const val STATION_LEAD_SECONDS = 15 * 60.0

        /** Y1's covered form: the first good fix after L − 60 s. */
        const val COVERED_LEAD_SECONDS = 60.0
        const val COVERED_OFF = 150.0
        val COVERED_ALONG = 300.0..1500.0

        /** Stations whose platforms are under a roof GPS does not see through: the covered form is their only Y1. */
        val COVERED_STATIONS = setOf("UN")

        /** Y2. */
        const val LEAVE_SPAN_SECONDS = 45.0
        const val LEAVE_OFF = 150.0
        const val LEAVE_MEDIAN_OFF = 60.0
        const val LEAVE_SPEED = 25.0 / 3.6
        const val LEAVE_SPEED_FROM_SECONDS = 30.0
        const val STAND_SPEED = 2.0
        const val STAND_LIMIT_SECONDS = 10.0

        /** A gap between good fixes this long is a pause where no stationary update comes, and this long always. */
        const val PAUSE_GAP_SECONDS = 10.0
        const val BREAK_GAP_SECONDS = 20.0
        const val LEAVE_PAST = 600.0

        /** Y3. */
        const val FEED_SPAN_SECONDS = 20.0
        const val FEED_MAX_AGE_SECONDS = 90.0
        const val FEED_GAP = 400.0
        const val FEED_DRIFT = 100.0

        /** Y4: another train leaving this close to the alerted one could be the one the phone is on. */
        const val RIVAL_WINDOW_SECONDS = 180.0

        /** Y4's same track: the rival's point this far past the station within [RIVAL_TRACK] of this trip's track. */
        const val RIVAL_LEAD = 600.0
        const val RIVAL_TRACK = 150.0
        const val RIVAL_PARTED = 250.0
        const val RIVAL_AWAY = 800.0

        /** Y5. */
        const val ROOM_SECONDS = 5 * 60.0

        /** Not on board. */
        const val STAY_RADIUS = 300.0
        const val STAY_SPAN_SECONDS = 60.0
        const val STAY_TRAIN_ALONG = 800.0
        const val ELSEWHERE_OFF = 300.0
        const val ELSEWHERE_FAR = 1500.0

        /** The deadline: `min(leftAt + DECIDE_SPAN, L + DECIDE_CAP)`. */
        const val DECIDE_SPAN_SECONDS = 180.0
        const val DECIDE_CAP_SECONDS = 6 * 60.0

        /** The undo by itself's falling behind: the train this far ahead of the phone along the track (TT-243). */
        const val BEHIND_GAP = 600.0

        /** A look this long after the one before it means the app was suspended between them ([leftAt]). */
        const val LOOK_GAP_SECONDS = 30.0

        /** Raw fixes, with their places, are kept this long. */
        const val KEEPS_FIXES_SECONDS = 3 * 60.0

        /** Null for a plan with no track: it cannot be checked, and the watch does not arm. */
        fun of(plan: RidePlan, originId: String, armedLate: Boolean, reportsStationary: Boolean): AutoRideRule? {
            val track = plan.track ?: return null
            val first = track.stopDistances.firstOrNull() ?: return null
            return AutoRideRule(originId, armedLate, PlacedFixes(track.shape, first, reportsStationary))
        }

        /**
         * When the watch stamps the train's departure (`leftAt`): at its first look that reads departed, or the later of
         * the look before and L when that look is more than 30 s earlier (the app was suspended); L with no fresh position.
         */
        fun leftAt(look: Instant, previous: Instant?, departure: Instant, sighted: Boolean): Instant {
            if (!sighted) return departure
            if (previous != null && look.secondsSince(previous) > LOOK_GAP_SECONDS) return maxOf(previous, departure)
            return look
        }
    }
}
