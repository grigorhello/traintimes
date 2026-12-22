package ca.traintimes.shared.rules

import ca.traintimes.shared.models.GeoPoint
import ca.traintimes.shared.models.TrackShape
import kotlin.math.max
import kotlin.math.min

/**
 * One look at where the phone is, for Automatic direction (TT-234, D116): a place, how far off it may be and how old it
 * is. It is compared with the route's two stations on the phone and then dropped: nothing of it is kept or sent.
 */
data class DirectionReading(
    val place: GeoPoint,
    /** The reading's accuracy radius, in metres. */
    val radius: Double,
    /** Seconds since the phone took it. */
    val age: Double,
)

/**
 * Automatic direction's rule (TT-234, D116): which of the route's two stations the rider is at, from one reading, and
 * whether the route may turn by itself or only ask. Pure: no location code, no clock of its own, no stored values. The
 * iPhone's `DirectionRule`, case for case.
 */
object DirectionRule {
    /** The other station must be at least this many times as far as the closer one. */
    const val RATIO = 1.5

    /** The closer station is within this, in metres, unless the reading is on its outer side. */
    const val REACH = 15_000.0

    /** An old reading may have moved this fast since, metres a second (a GO train's top speed, about 150 km/h). */
    const val SPEED = 42.0

    /** A reading within this of the track, in metres, may be on a train. */
    const val TRACK_REACH = 300.0

    /** … when it is also more than this before the station it names, in metres along the track. */
    const val TRACK_LEAD = 1_000.0

    /** Back in the app, an answer in this time turns the route; a later one asks. */
    const val QUICK_SECONDS = 1.0

    /** The look gives up after this. */
    const val LIMIT_SECONDS = 10.0

    /** A route chosen by hand is kept until the app has been out of view for more than this. */
    const val HAND_HOLD_SECONDS = 10 * 60.0

    /** After Undo the route is not turned between those two stations for this long. */
    const val UNDO_HOLD_SECONDS = 60 * 60.0

    /** A ride that ended at your stop turns the route for this long after it. */
    const val PROOF_LASTS_SECONDS = 60 * 60.0

    /** "Now from …" shows on this many of the app's turns; later turns are quiet, unless Reduce Motion is on (TT-236). */
    const val CAPSULE_TURNS = 8

    /** The route's two stations with their places. */
    data class Ends(val fromId: String, val from: GeoPoint, val toId: String, val to: GeoPoint)

    /** The track between the two stations, and how far along it each one is, by station id. */
    data class Track(val shape: TrackShape, val along: Map<String, Double>)

    /** What one reading says. */
    enum class Verdict {
        /** From is already the closer station: nothing to do, and nothing is said. */
        STAYS,

        /** The To station is the closer one: the route should leave from it. */
        TURNS,

        /** The To station is the closer one, but the reading is on the track well before it: maybe on the train, so the route only asks. */
        MAYBE_ON_TRAIN,

        /** In between the two stations or far from both, wherever in its circle the phone is: nothing to do, and the look ends. */
        NOWHERE,

        /** Too wide a circle to tell: the look waits for the next reading. */
        SKIPPED,
    }

    /** Why a look ended with nothing, for Settings › Testing › Last look. */
    enum class Reason(val value: String) {
        ALREADY_CLOSER("alreadyCloser"),
        IN_BETWEEN("inBetween"),
        NO_READING("noReading"),
        COVERED("covered"),
        NO_PLACES("noPlaces"),
        LEFT("left"),
        OFF("off"),
        RIDING("riding"),
        CHOSEN_BY_HAND("chosenByHand"),
        CHOSEN_BY_LINK("chosenByLink"),
        UNDONE("undone"),
        NO_ROUTE("noRoute"),
        RESTARTED("restarted"),
        RIDE_PROOF("rideProof"),
    }

    /** What a look did. */
    sealed interface Outcome {
        data object Turn : Outcome

        data object Ask : Outcome

        data class Nothing(val reason: Reason) : Outcome
    }

    /**
     * Which end the reading is at. The closer station is the answer when the other is at least 1.5 times as far and the
     * closer is within 15 km, or the reading is on its outer side (farther from the other station than the two are apart).
     * The reading's circle grows by 42 m for each second of its age, and it counts only when the whole circle gives one
     * answer: a station when the test passes with the radius added to the closer distance and taken off the farther;
     * nowhere (in between, or far from both) when it fails even with the radius taken off the closer and added to the
     * farther; otherwise the reading is skipped.
     */
    fun verdict(ends: Ends, reading: DirectionReading, track: Track?): Verdict {
        val radius = max(0.0, reading.radius) + max(0.0, reading.age) * SPEED
        val toFrom = TrackShape.distance(reading.place, ends.from)
        val toTo = TrackShape.distance(reading.place, ends.to)
        val apart = TrackShape.distance(ends.from, ends.to)
        if (!names(near = min(toFrom, toTo) + radius, far = max(0.0, max(toFrom, toTo) - radius), apart = apart)) {
            val atBest = names(near = max(0.0, min(toFrom, toTo) - radius), far = max(toFrom, toTo) + radius, apart = apart)
            return if (atBest) Verdict.SKIPPED else Verdict.NOWHERE
        }
        if (toTo >= toFrom) return Verdict.STAYS
        // Within 300 m of the track and more than 1 km before the station, on the other station's side: maybe on the train.
        val station = track?.along?.get(ends.toId)
        val other = track?.along?.get(ends.fromId)
        if (track != null && station != null && other != null) {
            val spot = track.shape.project(reading.place)
            val lead = if (other >= station) spot.along - station else station - spot.along
            if (spot.off <= TRACK_REACH && lead > TRACK_LEAD) return Verdict.MAYBE_ON_TRAIN
        }
        return Verdict.TURNS
    }

    /**
     * The test itself: the closer station is named when the other is at least 1.5 times as far and the closer is within
     * 15 km, or the place is on its outer side.
     */
    private fun names(near: Double, far: Double, apart: Double): Boolean = far >= RATIO * near && (near <= REACH || far > apart)

    /**
     * What the look does with a verdict: the route turns by itself only while [mayTurn] (the answer came before the trains
     * could be read); later, or maybe on the train, it asks. Null for a reading that is skipped.
     */
    fun outcome(verdict: Verdict, mayTurn: Boolean): Outcome? = when (verdict) {
        Verdict.SKIPPED -> null
        Verdict.NOWHERE -> Outcome.Nothing(Reason.IN_BETWEEN)
        Verdict.STAYS -> Outcome.Nothing(Reason.ALREADY_CLOSER)
        Verdict.TURNS -> if (mayTurn) Outcome.Turn else Outcome.Ask
        Verdict.MAYBE_ON_TRAIN -> Outcome.Ask
    }
}
