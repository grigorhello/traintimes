package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import ca.traintimes.shared.realtime.TrainPosition
import kotlin.math.abs
import kotlin.time.Instant

/** Why the rider is on the wrong train (TT-250, D127). */
enum class WrongTrainReason(val value: String) {
    /** X goes the other way. */
    WRONG_WAY("wrong_way"),

    /** X runs the same way and passes D without stopping. */
    SKIPS_STOP("skips_stop"),

    /** X is on another line. */
    OTHER_LINE("other_line"),
}

/** What told: GO's train positions, or only the track the phone follows. */
enum class WrongTrainEvidence(val value: String) {
    FEED("feed"),
    TRACK("track"),
}

/**
 * The wrong train warning, part 2 (TT-251, D127): whether the phone left the rider's station in another train that does
 * not go to the rider's stop. Pure, beside [AutoRideRule], whose proof it runs on the other trains leaving the station:
 * the wrong train check feeds it the phone's good fixes, the candidates, GO's timed positions and the stops each train
 * still has ahead, and asks for a verdict at each look. Its numbers are its own constants, and [AutoRideRule]'s where Y1
 * and Y2 are named. T is the rider's train, O their station, D their stop, L T's expected departure from O, X another
 * train. The iPhone's `WrongTrainRule`, case for case.
 *
 * All four, then it is [Verdict.Wrong]:
 * 1. **You left from your station.** Y1 for O (a covered station: the covered form, from X's departure), then Y2 on X's
 *    own track from O's place on it (covered: 600 m of travel within 120 s of the first fix after the roof). On a ride
 *    started after T left with no fix at O, the tap stands in for Y1.
 * 2. **With another train.** Three of X's timed positions in a row, 20 s or more apart, each 90 s old at most when read:
 *    at each one's own time the phone within 400 m of it along X's track and the gap changing by 100 m at most (500 m and
 *    150 m above 60 km/h). Exactly one train may match, a train to D included; with two, it waits.
 * 3. **Yours is somewhere else.** T's last two timed positions 800 m or more from the phone at their own times (450 m
 *    along a shared track), plus 45 s of T's speed while it moves; or T still stands at O (two timed positions within
 *    350 m of it and its fresh update still lists O); or the phone parted from T's track by 250 m; or T is not in the feed:
 *    X matched for 60 s, no position of T from the last 2 min within 800 m of the phone, and X and T leave O 2 min or more
 *    apart. Never the clock, an untimed position or an old one.
 * 4. **Not to your stop.** X's fresh update does not list D, and the timetable agrees. No fresh update: no warning.
 *
 * The reason is the first that fits: wrong way (X runs back along T's line), other line (the phone parted from T's track),
 * skips stop. On a ride started by a tap there is one proof with no feed, the wrong way by the track: after the phone was
 * at O, Y2 turned round on T's own track, each step between 25 and 160 km/h, 600 m backwards in all (never where T's track
 * starts at O). [Verdict.WithTrain] is Y3 for T, with no train leaving within 180 s on the same track the same way left
 * unresolved (Y4). Quiet: a train that also stops at D, T cancelled or skipping O or D, a phone that stands still, no fresh
 * update for X, untimed positions.
 */
class WrongTrainRule private constructor(
    val ride: Ride,
    /** How the rider is tied to T; the check changes it when a ride starts by a tap on T while it watches the alert. */
    var tie: Tie,
    /** The good fixes on T's track (Y1, Y3, the wrong way by the track, "parted"). */
    private val own: PlacedFixes,
    /** The nearest station of T's line behind O on T's track, the wrong way by the track's next station. */
    val behind: Station?,
) {
    /** How the rider is tied to T. */
    enum class Tie {
        /** An alert, no ride. */
        ALERT,

        /** A ride started by a tap before T left (or at O). */
        RIDE_AT_ORIGIN,

        /** A ride started by a tap after T left. */
        RIDE_AFTER_LEFT,
        ;

        val isRide: Boolean get() = this != ALERT
    }

    data class Finding(
        /** X; null for the wrong way by the track, which knows no train. */
        val trip: TripKey?,
        val reason: WrongTrainReason,
        val evidence: WrongTrainEvidence,
        val nextStopId: String?,
        val nextStopTime: Instant?,
        /** Whole seconds from the phone's first moving fix to the verdict. */
        val seconds: Int,
    )

    sealed interface Verdict {
        data object Quiet : Verdict

        /** The phone moves with a candidate but the proof is not complete; [since] is its first moving fix. */
        data class Following(val since: Instant) : Verdict

        data object WithTrain : Verdict

        data class Wrong(val finding: Finding) : Verdict
    }

    data class Moment(
        val now: Instant,
        /** L: T's expected departure from O, as last read. */
        val departure: Instant,
    )

    /** A good fix, kept [KEEPS_SECONDS] and placed on each candidate's track when it is weighed. */
    private class Raw(val at: Instant, val point: GeoPoint, val isStationary: Boolean)

    /** One of GO's positions. */
    private class Sighting(val reportedAt: Instant, val readAt: Instant, val point: GeoPoint, val hasVehicleTime: Boolean) {
        val isUsable: Boolean get() = hasVehicleTime && readAt.secondsSince(reportedAt) <= MATCH_MAX_AGE_SECONDS
    }

    /** Condition 2 for one candidate. */
    private class Match {
        /** Three positions in a row agree. */
        var matched = false

        /** When the match first held, at the third position of the run. */
        var since: Instant? = null

        /** The latest position. */
        var latest: Instant? = null

        /** One position at least is within the gap of the phone. */
        var near = false
    }

    private val raw = mutableListOf<Raw>()
    private var candidates: List<WrongTrainCandidate> = emptyList()
    private val sightings = mutableMapOf<String, List<Sighting>>()
    private val stops = mutableMapOf<String, LiveStopsAhead?>()

    /**
     * Each candidate's expected departure from O as its fresh TripUpdate last gave it (kept once O drops out of the stops
     * ahead): a late train is weighed at its real time, not its scheduled one.
     */
    private val liveDepartures = mutableMapOf<String, Instant>()

    // Observations

    /** A fix from the phone as it came at [now]; only good ones count. Fixes and positions older than [KEEPS_SECONDS] go. */
    fun observe(fix: LocationFix, now: Instant) {
        val mark = own.add(fix, now) ?: return
        raw += Raw(mark.at, mark.point, mark.isStationary)
        val from = now.plusSeconds(-KEEPS_SECONDS)
        raw.removeAll { it.at < from }
        own.drop(from)
        for (trip in sightings.keys.toList()) sightings[trip] = sightings.getValue(trip).filter { it.readAt >= from }
    }

    /** The trains leaving O (`WrongTrainTimetable.candidates`); T and trains with no stop after O are left out. */
    fun setCandidates(trains: List<WrongTrainCandidate>) {
        candidates = trains.filter { it.trip.tripId != ride.tripId && it.stopsAfter.isNotEmpty() }
    }

    /** GO's position of a trip, T's or a candidate's, read at [readAt]. A position already seen is dropped. */
    fun observe(position: TrainPosition, tripId: String, readAt: Instant) {
        val list = sightings[tripId].orEmpty()
        if (list.any { it.reportedAt == position.reportedAt && it.hasVehicleTime == position.hasVehicleTime }) return
        sightings[tripId] = (list + Sighting(position.reportedAt, readAt, position.coordinate, position.hasVehicleTime))
            .sortedBy { it.reportedAt }
            .filter { readAt.secondsSince(it.readAt) <= KEEPS_SECONDS }
    }

    /** The live feed's stops ahead for a trip, T's or a candidate's; null when the feed has none. */
    fun setStops(live: LiveStopsAhead?, tripId: String) {
        stops[tripId] = live
        if (live != null && live.isFresh) {
            live.stops.firstOrNull { it.id == ride.originId }?.time?.let { liveDepartures[tripId] = it }
        }
    }

    /** A candidate's departure from O: the feed's expected time when it gave one, else the timetable's. */
    private fun departure(candidate: WrongTrainCandidate): Instant = liveDepartures[candidate.trip.tripId] ?: candidate.departure

    /** The candidates the check should read the stops ahead of: those with a position near the phone. */
    fun weighed(): List<WrongTrainCandidate> = candidates.filter(::isNear)

    /** Whether the phone has a moving fix on T's track or a candidate's (the check reads the fast feed from then on). */
    val hasMoved: Boolean
        get() = raw.any { !it.isStationary } &&
            (own.tp() != null || own.tp(PlacedFixes.Direction.BACKWARD) != null || weighed().isNotEmpty())

    /** When the phone was last seen at O (its stationary fix held), null if never. */
    fun seenAtStation(now: Instant): Instant? = own.seenAtStation(now)

    /**
     * The phone's latest good fix as the check reads it: metres from O's point, whether it lies 150 m or less off T's track
     * or a candidate's, its straight-line speed over the last `AutoRideRule.SPEED_SPAN_SECONDS` (null with no earlier fix
     * in it), whether it was stationary, and whether the phone was ever seen at O.
     */
    data class LastFix(
        val at: Instant,
        val fromOrigin: Double,
        val onTrack: Boolean,
        val speed: Double?,
        val isStationary: Boolean,
        val wasAtStation: Boolean,
    )

    fun lastFix(): LastFix? {
        val last = own.marks.lastOrNull() ?: return null
        val onTrack = last.off <= AutoRideRule.LEAVE_OFF ||
            candidates.any { it.shape.project(last.point).off <= AutoRideRule.LEAVE_OFF }
        val earliest = raw.firstOrNull { last.at.secondsSince(it.at) <= AutoRideRule.SPEED_SPAN_SECONDS && it.at < last.at }
        val speed = earliest?.let { TrackShape.distance(it.point, last.point) / last.at.secondsSince(it.at) }
        return LastFix(
            at = last.at, fromOrigin = last.fromOrigin, onTrack = onTrack, speed = speed, isStationary = last.isStationary,
            wasAtStation = own.atStation != null,
        )
    }

    // The verdict

    private class Found(val candidate: WrongTrainCandidate, val fixes: PlacedFixes, val tp: Instant, val match: Match)

    fun verdict(moment: Moment): Verdict {
        if (isQuietForT) return Verdict.Quiet
        if (hasTrain(moment)) return Verdict.WithTrain
        wrongWayByTrack(moment)?.let { return Verdict.Wrong(it) }

        val matches = mutableListOf<Found>()
        var following: Instant? = null
        for (candidate in weighed()) {
            val fixes = placed(candidate)
            val tp = fixes.tp() ?: continue
            val covered = leftStation(moment, fixes, candidate) ?: continue
            val match = match(candidate, fixes, tp)
            val servesStop = servesDestination(candidate)
            val last = fixes.marks.lastOrNull()
            if (!servesStop && match.near && last != null && last.along >= AutoRideRule.LEAVE_ALONG && last.off <= AutoRideRule.LEAVE_OFF) {
                following = minOf(following ?: tp, tp)
            }
            if (!match.matched || !leaves(fixes, tp, covered.first)) continue
            matches += Found(candidate, fixes, tp, match)
        }
        val waiting: Verdict = following?.let { Verdict.Following(it) } ?: Verdict.Quiet
        if (matches.size > 1) return waiting
        val found = matches.firstOrNull() ?: return waiting
        if (servesDestination(found.candidate)) return Verdict.Quiet
        if (isElsewhere(moment, found.tp, found.candidate, found.fixes, found.match)) {
            finding(moment, found.candidate, found.fixes, found.tp)?.let { return Verdict.Wrong(it) }
        }
        return Verdict.Following(minOf(following ?: found.tp, found.tp))
    }

    // Quiet

    /** T cancelled, or O or D skipped for T, as the fresh feed says. */
    private val isQuietForT: Boolean
        get() {
            val live = stops[ride.tripId] ?: return false
            if (!live.isFresh) return false
            return live.isCancelled || ride.originId in live.skipped || ride.destinationId in live.skipped
        }

    /** The train also stops at D: the timetable lists it after O, or its fresh update does. */
    private fun servesDestination(candidate: WrongTrainCandidate): Boolean {
        if (ride.destinationId in candidate.stopsAfter) return true
        val live = stops[candidate.trip.tripId] ?: return false
        return live.isFresh && live.lists(ride.destinationId)
    }

    // Condition 1

    /** The candidate's fixes: the kept good fixes placed on its track from O's place on it. */
    private fun placed(candidate: WrongTrainCandidate): PlacedFixes {
        val fixes = PlacedFixes(candidate.shape, candidate.originAlong, own.reportsStationary)
        for (fix in raw) fixes.add(fix.point, fix.at, fix.isStationary)
        return fixes
    }

    private val isCovered: Boolean get() = ride.originId in AutoRideRule.COVERED_STATIONS

    /** How Y1 held: a fix at O or the tap ([first] null), or the covered form from this first fix after the roof. */
    private class AtStation(val first: PlacedFixes.Mark?)

    /** Y1 for O, null when it does not hold. */
    private fun leftStation(moment: Moment, fixes: PlacedFixes, candidate: WrongTrainCandidate): AtStation? {
        if (isCovered) {
            fixes.coveredStart(departure(candidate).plusSeconds(-AutoRideRule.COVERED_LEAD_SECONDS))?.let { return AtStation(it) }
        } else {
            val seen = own.seenAtStation(moment.now)
            if (seen != null && seen >= moment.departure.plusSeconds(-AutoRideRule.STATION_LEAD_SECONDS)) return AtStation(null)
        }
        // A ride started after T left with no fix at O: the tap stands in.
        if (tie == Tie.RIDE_AFTER_LEFT && own.atStation == null) return AtStation(null)
        return null
    }

    /** Y2 on the candidate's track: 600 m past O, or at a covered station 600 m of travel within 120 s of the first fix after the roof. */
    private fun leaves(fixes: PlacedFixes, tp: Instant, first: PlacedFixes.Mark?): Boolean {
        if (first == null) return fixes.leaves(tp) { it.along >= AutoRideRule.LEAVE_PAST }
        return fixes.leaves(tp) { mark ->
            mark.along - first.along >= COVERED_TRAVEL && mark.at.secondsSince(first.at) <= COVERED_WITHIN_SECONDS
        }
    }

    // Condition 2

    private fun isNear(candidate: WrongTrainCandidate): Boolean {
        val latest = raw.lastOrNull() ?: return false
        return sightings[candidate.trip.tripId].orEmpty().any { sighting ->
            val phone = own.phonePoint(sighting.reportedAt) ?: latest.point
            TrackShape.distance(phone, sighting.point) <= NEARBY
        }
    }

    private class Usable(val at: Instant, val along: Double, val gap: Double)

    private fun match(candidate: WrongTrainCandidate, fixes: PlacedFixes, tp: Instant): Match {
        // Its usable positions from Tp on with the phone's gap at each one's own time, newest first, 20 s apart or more.
        val usable = sightings[candidate.trip.tripId].orEmpty().mapNotNull { sighting ->
            if (!sighting.isUsable || sighting.reportedAt < tp) return@mapNotNull null
            val phone = fixes.phoneAlong(sighting.reportedAt) ?: return@mapNotNull null
            val along = candidate.shape.project(sighting.point).along - candidate.originAlong
            Usable(sighting.reportedAt, along, phone - along)
        }
        val result = Match()
        result.near = usable.any { abs(it.gap) <= FAST_GAP }
        val spaced = mutableListOf<Usable>()
        for (position in usable.asReversed()) {
            val last = spaced.lastOrNull()
            if (last == null || last.at.secondsSince(position.at) >= MATCH_SPAN_SECONDS) spaced += position
        }
        val newest = spaced.firstOrNull() ?: return result
        result.latest = newest.at
        // The run of positions that agree, from the newest back.
        var run = 1
        while (run < spaced.size) {
            val later = spaced[run - 1]
            val earlier = spaced[run]
            val speed = (later.along - earlier.along) / later.at.secondsSince(earlier.at)
            val fast = speed > FAST_SPEED
            val gap = if (fast) FAST_GAP else MATCH_GAP
            val drift = if (fast) FAST_DRIFT else MATCH_DRIFT
            if (abs(later.gap) > gap || abs(earlier.gap) > gap || abs(later.gap - earlier.gap) > drift) break
            run += 1
        }
        if (run >= MATCH_COUNT) {
            result.matched = true
            result.since = spaced[run - MATCH_COUNT].at
        }
        return result
    }

    // Condition 3

    private fun isElsewhere(moment: Moment, tp: Instant, candidate: WrongTrainCandidate, fixes: PlacedFixes, match: Match): Boolean {
        if (isFarFromT(tp) || standsAtOrigin(tp) || hasParted(fixes, tp)) return true
        // T is not in the feed.
        val since = match.since ?: return false
        val latest = match.latest ?: return false
        if (latest.secondsSince(since) < MISSING_MATCH_SECONDS) return false
        if (abs(departure(candidate).secondsSince(moment.departure)) < MISSING_APART_SECONDS) return false
        val recent = sightings[ride.tripId].orEmpty().filter { moment.now.secondsSince(it.readAt) <= MISSING_LOOK_SECONDS }
        val fallback = raw.lastOrNull()?.point
        return recent.none { sighting ->
            val phone = own.phonePoint(sighting.reportedAt) ?: fallback ?: return@none true
            TrackShape.distance(phone, sighting.point) < MISSING_FAR
        }
    }

    /** T's last two timed positions from Tp on, each 90 s old at most when read. */
    private fun lastTwoOfT(tp: Instant): Pair<Sighting, Sighting>? {
        val usable = sightings[ride.tripId].orEmpty().filter { it.isUsable && it.reportedAt >= tp }
        if (usable.size < 2) return null
        return usable[usable.size - 2] to usable[usable.size - 1]
    }

    /**
     * T's last two timed positions 800 m or more from the phone at their own times (450 m along a shared track), plus 45 s
     * of T's speed while it moves.
     */
    private fun isFarFromT(tp: Instant): Boolean {
        val (a, b) = lastTwoOfT(tp) ?: return false
        val span = b.reportedAt.secondsSince(a.reportedAt)
        if (span <= 0) return false
        val speed = abs(own.shape.project(b.point).along - own.shape.project(a.point).along) / span
        val lead = if (speed > AutoRideRule.STAND_SPEED) speed * ELSEWHERE_LEAD_SECONDS else 0.0
        return listOf(a, b).all { sighting ->
            val phone = own.phonePoint(sighting.reportedAt) ?: return@all false
            val placed = own.shape.project(phone)
            if (placed.off <= AutoRideRule.LEAVE_OFF) {
                abs(placed.along - own.shape.project(sighting.point).along) >= ELSEWHERE_ALONG + lead
            } else {
                TrackShape.distance(phone, sighting.point) >= ELSEWHERE_FAR + lead
            }
        }
    }

    /** T still stands at O: its last two timed positions within 350 m of O, and its fresh update still lists O. */
    private fun standsAtOrigin(tp: Instant): Boolean {
        val (a, b) = lastTwoOfT(tp) ?: return false
        val live = stops[ride.tripId] ?: return false
        if (!live.isFresh || live.isCancelled || !live.lists(ride.originId)) return false
        return listOf(a, b).all { TrackShape.distance(it.point, own.originPoint) <= STANDS_RADIUS }
    }

    /** A good fix past O on X's track, 250 m or more off T's track ahead of O. */
    private fun hasParted(fixes: PlacedFixes, tp: Instant): Boolean = fixes.marks.any { mark ->
        mark.at >= tp && mark.along >= AutoRideRule.LEAVE_ALONG && mark.off <= AutoRideRule.LEAVE_OFF &&
            own.shape.project(mark.point, own.originAlong).off >= PARTED_OFF
    }

    // Condition 4 and the finding

    private fun finding(moment: Moment, candidate: WrongTrainCandidate, fixes: PlacedFixes, tp: Instant): Finding? {
        val live = stops[candidate.trip.tripId] ?: return null
        if (!live.isFresh || live.isCancelled || live.stops.isEmpty() || live.lists(ride.destinationId) ||
            ride.destinationId in candidate.stopsAfter
        ) {
            return null
        }
        val reason = when {
            goesBack(candidate) -> WrongTrainReason.WRONG_WAY
            hasParted(fixes, tp) -> WrongTrainReason.OTHER_LINE
            else -> WrongTrainReason.SKIPS_STOP
        }
        val next = live.stops.firstOrNull { it.id != ride.originId }
        return Finding(
            trip = candidate.trip, reason = reason, evidence = WrongTrainEvidence.FEED, nextStopId = next?.id,
            nextStopTime = next?.time, seconds = moment.now.secondsSince(tp).toInt(),
        )
    }

    /** X runs back along T's line: its point past O lies on T's track behind O. */
    private fun goesBack(candidate: WrongTrainCandidate): Boolean {
        val projection = own.shape.project(candidate.shape.pointAt(candidate.originAlong + SAME_WAY_LEAD))
        return projection.off <= SAME_WAY_OFF && projection.along < own.originAlong - AutoRideRule.LEAVE_ALONG
    }

    /** X runs on T's track the same way from O. */
    private fun runsSameWay(candidate: WrongTrainCandidate): Boolean {
        val point = candidate.shape.pointAt(candidate.originAlong + SAME_WAY_LEAD)
        return own.shape.project(point, own.originAlong).off <= SAME_WAY_OFF
    }

    // The wrong way by the track

    private fun wrongWayByTrack(moment: Moment): Finding? {
        if (!tie.isRide || own.originAlong < BACK_PAST) return null
        val seen = own.seenAtStation(moment.now) ?: return null
        if (seen < moment.departure.plusSeconds(-AutoRideRule.STATION_LEAD_SECONDS)) return null
        val tp = own.tp(PlacedFixes.Direction.BACKWARD) ?: return null
        val backs = own.leaves(tp, PlacedFixes.Direction.BACKWARD, speedFrom = 0.0, maxSpeed = BACK_MAX_SPEED) { -it.along >= BACK_PAST }
        if (!backs) return null
        return Finding(
            trip = null, reason = WrongTrainReason.WRONG_WAY, evidence = WrongTrainEvidence.TRACK, nextStopId = behind?.id,
            nextStopTime = null, seconds = moment.now.secondsSince(tp).toInt(),
        )
    }

    // With your train

    /** Y3 for T from its Tp, and no twin left unresolved. */
    private fun hasTrain(moment: Moment): Boolean {
        val tp = own.tp() ?: return false
        if (!agrees(tp)) return false
        return candidates.all { candidate ->
            if (abs(departure(candidate).secondsSince(moment.departure)) > TWIN_WINDOW_SECONDS || !runsSameWay(candidate)) {
                true
            } else {
                isResolved(candidate, tp)
            }
        }
    }

    private class Gap(val at: Instant, val gap: Double)

    /** The phone's gap to T's usable positions from Tp on, along T's track. */
    private fun gapsToT(tp: Instant): List<Gap> = sightings[ride.tripId].orEmpty().mapNotNull { sighting ->
        if (!sighting.isUsable || sighting.reportedAt < tp) return@mapNotNull null
        val phone = own.phoneAlong(sighting.reportedAt) ?: return@mapNotNull null
        Gap(sighting.reportedAt, phone - (own.shape.project(sighting.point).along - own.originAlong))
    }

    /** [AutoRideRule]'s Y3 for T. */
    private fun agrees(tp: Instant): Boolean {
        val gaps = gapsToT(tp).filter { abs(it.gap) <= AutoRideRule.FEED_GAP }
        for ((index, a) in gaps.withIndex()) {
            for (b in gaps.subList(index + 1, gaps.size)) {
                if (b.at.secondsSince(a.at) >= AutoRideRule.FEED_SPAN_SECONDS && abs(b.gap - a.gap) <= AutoRideRule.FEED_DRIFT) return true
            }
        }
        return false
    }

    /**
     * [AutoRideRule]'s Y4 for a twin: the phone parted from its track, or its position is far from the phone, or behind or
     * ahead of it along T's track at two positions 20 s apart.
     */
    private fun isResolved(twin: WrongTrainCandidate, tp: Instant): Boolean {
        val parted = own.marks.any { mark ->
            mark.at >= tp && mark.along >= AutoRideRule.LEAVE_ALONG && mark.off <= AutoRideRule.RIVAL_TRACK &&
                twin.shape.project(mark.point, twin.originAlong).off >= AutoRideRule.RIVAL_PARTED
        }
        if (parted) return true
        val fresh = sightings[twin.trip.tripId].orEmpty().filter {
            it.readAt.secondsSince(it.reportedAt) <= AutoRideRule.FEED_MAX_AGE_SECONDS && it.reportedAt >= tp
        }
        for (sighting in fresh) {
            val phone = own.phonePoint(sighting.reportedAt) ?: continue
            if (TrackShape.distance(phone, sighting.point) >= AutoRideRule.RIVAL_AWAY) return true
        }
        val apart = fresh.filter { sighting ->
            val phone = own.phoneAlong(sighting.reportedAt) ?: return@filter false
            abs(phone - (own.shape.project(sighting.point).along - own.originAlong)) > AutoRideRule.FEED_GAP
        }
        val first = apart.firstOrNull() ?: return false
        return apart.last().reportedAt.secondsSince(first.reportedAt) >= AutoRideRule.FEED_SPAN_SECONDS
    }

    companion object {
        /** Fixes and positions are kept this long. */
        const val KEEPS_SECONDS = 5 * 60.0

        /** Condition 2. */
        const val MATCH_COUNT = 3
        const val MATCH_SPAN_SECONDS = 20.0
        const val MATCH_MAX_AGE_SECONDS = 90.0
        const val MATCH_GAP = 400.0
        const val MATCH_DRIFT = 100.0
        const val FAST_SPEED = 60.0 / 3.6
        const val FAST_GAP = 500.0
        const val FAST_DRIFT = 150.0

        /** Condition 1 at a covered station: travel from the first fix after the roof. */
        const val COVERED_TRAVEL = 600.0
        const val COVERED_WITHIN_SECONDS = 120.0

        /** Condition 3: T elsewhere. */
        const val ELSEWHERE_FAR = 800.0
        const val ELSEWHERE_ALONG = 450.0
        const val ELSEWHERE_LEAD_SECONDS = 45.0

        /** Condition 3: T still standing at O. */
        const val STANDS_RADIUS = 350.0

        /** Condition 3: the phone off T's track. */
        const val PARTED_OFF = 250.0

        /** Condition 3: T not in the feed. */
        const val MISSING_MATCH_SECONDS = 60.0
        const val MISSING_LOOK_SECONDS = 120.0
        const val MISSING_FAR = 800.0
        const val MISSING_APART_SECONDS = 120.0

        /** Trains leaving O this close to T on the same track the same way are its twins. */
        const val TWIN_WINDOW_SECONDS = 180.0

        /** Same way: X's point this far past O within [SAME_WAY_OFF] of T's track ahead of O. */
        const val SAME_WAY_LEAD = 600.0
        const val SAME_WAY_OFF = 150.0

        /** The wrong way by the track. */
        const val BACK_MAX_SPEED = 160.0 / 3.6
        const val BACK_PAST = 600.0

        /** The station behind O is a station of T's line this close to T's track (`RidePlan.ON_TRACK_DISTANCE`). */
        const val BEHIND_REACH = 750.0

        /** A candidate is weighed while one of its positions is this close to the phone. */
        const val NEARBY = 1500.0

        /** Null for a plan with no track: T cannot be checked. [lineStations] are T's line's stations with their places. */
        fun of(plan: RidePlan, ride: Ride, tie: Tie, lineStations: List<Station> = emptyList(), reportsStationary: Boolean): WrongTrainRule? {
            val track = plan.track ?: return null
            val first = track.stopDistances.firstOrNull() ?: return null
            val behind = lineStations
                .mapNotNull { station ->
                    val place = station.place
                    if (station.id == ride.originId || place == null) return@mapNotNull null
                    val projection = track.shape.project(place)
                    if (projection.off > BEHIND_REACH || projection.along >= first) null else station to projection.along
                }
                .maxByOrNull { it.second }?.first
            return WrongTrainRule(ride, tie, PlacedFixes(track.shape, first, reportsStationary), behind)
        }
    }
}
