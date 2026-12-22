package ca.traintimes.shared.models

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Distances on GO's tracks (the iPhone's `TrackShape`, TT-171): metres measured on a flat local frame per segment, which
 * is well within a metre over a GO segment. Part 1 of the port (TT-299) needs the distance and the import's
 * simplification; the rest of the ride's track maths comes with shared logic part 2 (TT-313).
 */
object TrackShape {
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
        val length: Double get() = hypot(x, y)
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
