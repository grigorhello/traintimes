package ca.traintimes.shared.models

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/**
 * A trip's track as a polyline (GTFS shapes.txt, TT-171), and where a place is along it: every fix, from the phone or the
 * train feed, becomes a distance along the line (Live-Spec, "one position, two sources"). The iPhone's `TrackShape`, pure
 * functions; distances are metres, measured on a flat local frame per segment, which is well within a metre over a GO
 * segment.
 */
class TrackShape(val points: List<GeoPoint>) {
    /** Metres along the line to each point; the first is 0. */
    val distances: List<Double>

    init {
        val measured = ArrayList<Double>(points.size)
        if (points.isNotEmpty()) measured += 0.0
        for (index in 1 until points.size) measured += measured[index - 1] + segment(points[index - 1], points[index]).length
        distances = measured
    }

    val length: Double get() = distances.lastOrNull() ?: 0.0

    data class Projection(
        /** Metres along the line from its start to the nearest point on it. */
        val along: Double,
        /** Metres from the place to that point. */
        val off: Double,
    )

    /** The nearest point on the line to [point], no earlier than [from] metres along it. */
    fun project(point: GeoPoint, from: Double = 0.0): Projection {
        val minimum = from
        if (points.size < 2) return Projection(0.0, points.firstOrNull()?.let { segment(it, point).length } ?: 0.0)
        var best = Projection(0.0, Double.POSITIVE_INFINITY)
        for (index in 0 until points.size - 1) {
            if (distances[index + 1] < minimum) continue
            val segment = segment(points[index], points[index + 1])
            val place = segment(points[index], point)
            val squared = segment.length * segment.length
            var fraction = if (squared > 0) (place.x * segment.x + place.y * segment.y) / squared else 0.0
            fraction = fraction.coerceIn(0.0, 1.0)
            var along = distances[index] + fraction * segment.length
            if (along < minimum) {
                along = minimum
                fraction = if (segment.length > 0) (minimum - distances[index]) / segment.length else 0.0
            }
            val off = hypot(place.x - fraction * segment.x, place.y - fraction * segment.y)
            if (off < best.off) best = Projection(along, off)
        }
        return best
    }

    /**
     * Each place's distance along the line, in order: a stop is never placed before the one before it, so a line that
     * passes near itself keeps its stops in calling order.
     */
    fun distancesOf(places: List<GeoPoint>): List<Double> {
        var minimum = 0.0
        return places.map { place ->
            minimum = project(place, minimum).along
            minimum
        }
    }

    /** The point [distance] metres along the line, clamped to its ends. */
    fun pointAt(distance: Double): GeoPoint {
        val first = points.firstOrNull() ?: return GeoPoint(0.0, 0.0)
        if (distance <= 0) return first
        val index = distances.indexOfFirst { it >= distance }
        if (index <= 0) return points.last()
        val start = distances[index - 1]
        val span = distances[index] - start
        val fraction = if (span > 0) (distance - start) / span else 0.0
        val a = points[index - 1]
        val b = points[index]
        return GeoPoint(
            latitude = a.latitude + (b.latitude - a.latitude) * fraction,
            longitude = a.longitude + (b.longitude - a.longitude) * fraction,
        )
    }

    override fun equals(other: Any?): Boolean = other is TrackShape && other.points == points
    override fun hashCode(): Int = points.hashCode()

    companion object {
        /** From the stored form: latitude, longitude, latitude, longitude, … (`GtfsFeed.Shape`). */
        fun fromFlat(flat: List<Double>): TrackShape =
            TrackShape((0 until flat.size - 1 step 2).map { GeoPoint(flat[it], flat[it + 1]) })

        /** Metres between two places (TT-175, the phone's speed). */
        fun distance(a: GeoPoint, b: GeoPoint): Double = segment(a, b).length

        /** The points that matter within [tolerance] metres (Douglas-Peucker), first and last kept. */
        fun simplified(points: List<GeoPoint>, tolerance: Double): List<GeoPoint> {
            if (points.size <= 2) return points
            val keep = BooleanArray(points.size)
            keep[0] = true
            keep[points.size - 1] = true
            val spans = ArrayDeque(listOf(0 to points.size - 1))
            while (spans.isNotEmpty()) {
                val (first, last) = spans.removeLast()
                if (last <= first + 1) continue
                val chord = segment(points[first], points[last])
                val squared = chord.length * chord.length
                var farthest = first
                var farthestDistance = 0.0
                for (index in (first + 1) until last) {
                    val place = segment(points[first], points[index])
                    val fraction = if (squared > 0) ((place.x * chord.x + place.y * chord.y) / squared).coerceIn(0.0, 1.0) else 0.0
                    val distance = hypot(place.x - fraction * chord.x, place.y - fraction * chord.y)
                    if (distance > farthestDistance) {
                        farthest = index
                        farthestDistance = distance
                    }
                }
                if (farthestDistance <= tolerance) continue
                keep[farthest] = true
                spans.addLast(first to farthest)
                spans.addLast(farthest to last)
            }
            return points.filterIndexed { index, _ -> keep[index] }
        }

        private class Segment(val x: Double, val y: Double) {
            val length: Double = hypot(x, y)
        }

        /** [b] seen from [a] in metres east (x) and north (y), on a flat frame at their mean latitude. */
        private fun segment(a: GeoPoint, b: GeoPoint): Segment {
            val metresPerDegree = 111_195.08
            val latitude = (a.latitude + b.latitude) / 2 * PI / 180
            return Segment(
                x = (b.longitude - a.longitude) * metresPerDegree * cos(latitude),
                y = (b.latitude - a.latitude) * metresPerDegree,
            )
        }
    }
}
