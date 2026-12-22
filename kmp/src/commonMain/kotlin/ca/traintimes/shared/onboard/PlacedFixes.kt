package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.TrackShape
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.models.secondsSince
import kotlin.time.Instant

/**
 * The phone's good fixes placed on one trip's track, measured from the rider's station on it: `AutoRideRule`'s Y1 (at the
 * station) and Y2 (leaves with it), the phone's place along the track at a moment, and the spans "not on board" reads
 * (TT-242, D120). Shared with `WrongTrainRule`, which runs the same proof on another train's track (TT-251, D127); the
 * numbers stay `AutoRideRule`'s. The iPhone's `PlacedFixes`.
 */
class PlacedFixes(
    val shape: TrackShape,
    val originAlong: Double,
    /** The system sends a stationary update when the phone stops; without it a gap is a pause. */
    val reportsStationary: Boolean,
) {
    /** One good fix, placed on the track: along from the station, off the track, from the station's point. */
    data class Mark(
        val at: Instant,
        val point: GeoPoint,
        val along: Double,
        val off: Double,
        val fromOrigin: Double,
        val isStationary: Boolean,
    )

    /** Which way along the track Y2 is read: the train's way, or turned round (`WrongTrainRule`'s wrong way by the track). */
    enum class Direction(val sign: Double) {
        FORWARD(1.0),
        BACKWARD(-1.0),
    }

    val originPoint: GeoPoint = shape.pointAt(originAlong)

    private val list = mutableListOf<Mark>()
    val marks: List<Mark> get() = list

    /**
     * The latest good fix within `AutoRideRule.STATION_RADIUS` of the station's point, and when the next fix after it came:
     * kept when older fixes are dropped, so Y1 holds for a phone that stood at the station a while ago.
     */
    var atStation: Mark? = null
        private set
    var afterStation: Instant? = null
        private set

    /** Places a good fix that came at [now]; null for one that is not good, or measured before the last. */
    fun add(fix: LocationFix, now: Instant): Mark? {
        if (!isGood(fix)) return null
        return add(fix.coordinate, now.plusSeconds(-fix.age), fix.isStationary)
    }

    /** Places a good fix measured [at]; null for one measured before the last (fixes come in order). */
    fun add(point: GeoPoint, at: Instant, isStationary: Boolean): Mark? {
        val last = list.lastOrNull()
        if (last != null && at < last.at) return null
        val projection = shape.project(point)
        val mark = Mark(
            at = at, point = point, along = projection.along - originAlong, off = projection.off,
            fromOrigin = TrackShape.distance(point, originPoint), isStationary = isStationary,
        )
        list += mark
        if (mark.fromOrigin <= AutoRideRule.STATION_RADIUS) {
            atStation = mark
            afterStation = null
        } else if (atStation != null && afterStation == null) {
            afterStation = mark.at
        }
        return mark
    }

    /** Drops the marks measured before [date]; the station's mark is kept. */
    fun drop(before: Instant) {
        list.removeAll { it.at < before }
    }

    // Y1

    /**
     * When the phone was last seen at the station: its latest good fix there, or, for a stationary fix, until the next fix
     * or `RideEngine.STATIONARY_TIMEOUT_SECONDS` (the system sends nothing while the phone is still).
     */
    fun seenAtStation(now: Instant): Instant? {
        val station = atStation ?: return null
        if (!station.isStationary) return station.at
        return minOf(afterStation ?: now, station.at.plusSeconds(RideEngine.STATIONARY_TIMEOUT_SECONDS))
    }

    /**
     * Y1's covered form: the first good fix after [after] is `AutoRideRule.COVERED_OFF` or less off the track,
     * `AutoRideRule.COVERED_ALONG` along, and the next good fix is farther along. That first fix, or null.
     */
    fun coveredStart(after: Instant): Mark? {
        val index = list.indexOfFirst { it.at > after }
        if (index < 0 || index + 1 >= list.size) return null
        val first = list[index]
        val next = list[index + 1]
        if (first.off > AutoRideRule.COVERED_OFF || first.along !in AutoRideRule.COVERED_ALONG || next.along <= first.along) return null
        return first
    }

    // Y2

    /**
     * Tp: the start of the latest run of good fixes `AutoRideRule.LEAVE_ALONG` or more along the way (a phone that came in
     * along the track and stood at the station starts a new run when it leaves).
     */
    fun tp(direction: Direction = Direction.FORWARD): Instant? {
        val sign = direction.sign
        val lastBelow = list.indexOfLast { sign * it.along < AutoRideRule.LEAVE_ALONG }
        if (lastBelow < 0) return list.firstOrNull()?.at
        val start = lastBelow + 1
        return if (start < list.size) list[start].at else null
    }

    /**
     * Y2 from [from]: `AutoRideRule.LEAVE_SPAN_SECONDS` of good fixes, every one `AutoRideRule.LEAVE_OFF` or less off the
     * track, their median `AutoRideRule.LEAVE_MEDIAN_OFF` or less, `AutoRideRule.LEAVE_SPEED` or more from [speedFrom] on
     * (and [maxSpeed] at most), no standstill longer than `AutoRideRule.STAND_LIMIT_SECONDS` (a pause counts), and
     * [reached] at the end. A failure starts the span again. Speeds are read along [direction], so going the other way
     * reads as standing.
     */
    fun leaves(
        from: Instant,
        direction: Direction = Direction.FORWARD,
        speedFrom: Double = AutoRideRule.LEAVE_SPEED_FROM_SECONDS,
        maxSpeed: Double? = null,
        reached: (Mark) -> Boolean,
    ): Boolean {
        val first = list.indexOfFirst { it.at >= from }
        if (first < 0) return false
        var start = first
        var standingSince: Instant? = null
        var index = first - 1
        while (++index < list.size) {
            val mark = list[index]
            // A gap: a pause where the system sends no stationary update, and a break always.
            if (index > start) {
                val gap = mark.at.secondsSince(list[index - 1].at)
                if (gap > AutoRideRule.BREAK_GAP_SECONDS || (!reportsStationary && gap > AutoRideRule.PAUSE_GAP_SECONDS)) {
                    start = index
                    standingSince = null
                    continue
                }
            }
            // Standing: a stationary update (which holds until the next fix), or under 2 m/s over the last 8 s.
            val speed = speed(index, direction)
            val heldStill = index > start && list[index - 1].isStationary
            val stands = mark.isStationary || heldStill || (speed != null && speed < AutoRideRule.STAND_SPEED)
            if (stands) {
                val since = standingSince ?: if (heldStill) list[index - 1].at else mark.at
                standingSince = since
                if (mark.at.secondsSince(since) > AutoRideRule.STAND_LIMIT_SECONDS) {
                    // A standstill starts the span again, from the next fix that moves.
                    start = index + 1
                    standingSince = null
                    continue
                }
            } else {
                standingSince = null
            }
            val windowStart = list[start].at
            val tooSlow = mark.at.secondsSince(windowStart) >= speedFrom && speed != null && speed < AutoRideRule.LEAVE_SPEED
            val tooFast = maxSpeed != null && speed != null && speed > maxSpeed
            if (mark.off > AutoRideRule.LEAVE_OFF || tooSlow || tooFast) {
                start = index + 1
                standingSince = null
                continue
            }
            if (mark.at.secondsSince(windowStart) >= AutoRideRule.LEAVE_SPAN_SECONDS) {
                val offs = list.subList(start, index + 1).map { it.off }.sorted()
                if (median(offs) <= AutoRideRule.LEAVE_MEDIAN_OFF && reached(mark)) return true
                // Not yet: the window slides on by one fix.
                start += 1
            }
        }
        return false
    }

    /**
     * Metres a second along the track, read along [direction], over the last `AutoRideRule.SPEED_SPAN_SECONDS` of good
     * fixes; null with no earlier fix in them.
     */
    fun speed(index: Int, direction: Direction = Direction.FORWARD): Double? {
        val mark = list[index]
        var earliest: Mark? = null
        var cursor = index - 1
        while (cursor >= 0 && mark.at.secondsSince(list[cursor].at) <= AutoRideRule.SPEED_SPAN_SECONDS) {
            earliest = list[cursor]
            cursor -= 1
        }
        if (earliest == null || mark.at <= earliest.at) return null
        return direction.sign * (mark.along - earliest.along) / mark.at.secondsSince(earliest.at)
    }

    // The phone at a moment

    /**
     * The phone's place along the track at [time], between the good fixes either side of it
     * (`AutoRideRule.BREAK_GAP_SECONDS` apart at most).
     */
    fun phoneAlong(time: Instant): Double? {
        val (a, b) = around(time) ?: return null
        if (a == null) return b.along
        return a.along + (b.along - a.along) * time.secondsSince(a.at) / b.at.secondsSince(a.at)
    }

    /** The phone's point at [time], between the good fixes either side of it, as [phoneAlong] finds them. */
    fun phonePoint(time: Instant): GeoPoint? {
        val (a, b) = around(time) ?: return null
        if (a == null) return b.point
        val fraction = time.secondsSince(a.at) / b.at.secondsSince(a.at)
        return GeoPoint(
            latitude = a.point.latitude + (b.point.latitude - a.point.latitude) * fraction,
            longitude = a.point.longitude + (b.point.longitude - a.point.longitude) * fraction,
        )
    }

    /** The marks either side of [time]: (null, b) when b is at [time] itself. */
    private fun around(time: Instant): Pair<Mark?, Mark>? {
        val after = list.indexOfFirst { it.at >= time }
        if (after < 0) return null
        val b = list[after]
        if (b.at == time) return null to b
        if (after == 0) return null
        val a = list[after - 1]
        val span = b.at.secondsSince(a.at)
        if (span <= 0 || span > AutoRideRule.BREAK_GAP_SECONDS) return null
        return a to b
    }

    /**
     * [phoneAlong] between two fixes that are not stationary: a stationary one says the phone stood, which on a smooth
     * train can be the system taking it for still.
     */
    fun movingPhoneAlong(time: Instant): Double? {
        val after = list.indexOfFirst { it.at >= time }
        if (after < 0 || list[after].isStationary) return null
        if (list[after].at == time) return list[after].along
        if (after == 0 || list[after - 1].isStationary) return null
        return phoneAlong(time)
    }

    /**
     * Every good fix of the last `AutoRideRule.STAY_SPAN_SECONDS` after [leftAt] matches, and they cover the span with no
     * gap over `AutoRideRule.PAUSE_GAP_SECONDS`.
     */
    fun spans(after: Instant, matches: (Mark) -> Boolean): Boolean {
        val last = list.lastOrNull() ?: return false
        val from = last.at.plusSeconds(-AutoRideRule.STAY_SPAN_SECONDS)
        if (from < after.plusSeconds(-AutoRideRule.PAUSE_GAP_SECONDS)) return false
        val window = list.filter { it.at >= from }
        val first = window.firstOrNull() ?: return false
        if (first.at.secondsSince(from) > AutoRideRule.PAUSE_GAP_SECONDS) return false
        if (window.zipWithNext().any { (a, b) -> b.at.secondsSince(a.at) > AutoRideRule.PAUSE_GAP_SECONDS }) return false
        return window.all(matches)
    }

    companion object {
        /** A good fix: `AutoRideRule.GOOD_ACCURACY` or better, younger than `AutoRideRule.GOOD_AGE_SECONDS` when it came. */
        fun isGood(fix: LocationFix): Boolean =
            fix.horizontalAccuracy >= 0 && fix.horizontalAccuracy <= AutoRideRule.GOOD_ACCURACY && fix.age < AutoRideRule.GOOD_AGE_SECONDS

        fun median(sorted: List<Double>): Double {
            if (sorted.isEmpty()) return Double.POSITIVE_INFINITY
            val middle = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
        }
    }
}
