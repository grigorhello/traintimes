package ca.traintimes.app.schedule

import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.shared.models.Departure
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.secondsSince
import kotlin.math.floor
import kotlin.time.Instant

/**
 * `boarding_shown` once per train (the iPhone's `BoardingShown`, TT-233, D114), from whichever screen shows it Boarding
 * first: Schedule's card or its Trip details. One per app, shared by both; a train's key names its day, so once per train
 * is once per train per day. In memory: a run of the app counts each train once.
 */
class BoardingShown {
    private val counted = mutableSetOf<TripKey>()

    /** [departure] shows Boarding on [surface] (`schedule` or `trip`) at [now]. */
    fun shown(departure: Departure, now: Instant, surface: String) {
        if (!counted.add(departure.id)) return
        val minutes = floor(departure.trip.scheduledDeparture.secondsSince(now) / 60).toInt()
        Analytics.track(AnalyticsEvent.boardingShown(minutesBefore = minutes, surface = surface))
    }
}
