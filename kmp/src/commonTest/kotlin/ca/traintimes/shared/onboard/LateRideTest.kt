package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.models.plusSeconds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The money back reminder's rule (TT-289, D155): which rides are late rides. The rule part of the iPhone's `LateRideTests`. */
class LateRideTest {
    /** Tue, Dec 15, 2026: the 5:13 PM from Union, due at Clarkson 5:39 PM. */
    private val day = ServiceDay(2026, 12, 15)
    private val departs = day.date(17, 13)
    private val due = day.date(17, 39)
    private val ride = Ride(TripKey(day, "T1713"), "UN", "CL")
    private val plan = RidePlan(
        listOf(
            RidePlan.Stop(Station(id = "UN", name = "Union Station GO"), departs, departs),
            RidePlan.Stop(Station(id = "CL", name = "Clarkson GO"), due, due),
        ),
        null,
    )

    private fun noted(
        lateBy: Double,
        reason: RideEndReason? = RideEndReason.ARRIVED,
        reached: Boolean = true,
        isDemo: Boolean = false,
        demoCounts: Boolean = false,
    ): LateRide? = LateRideRule.noted(
        ride, plan, if (reached) due.plusSeconds(lateBy) else null, reason, isDemo, demoCounts, due.plusSeconds(lateBy + 120),
    )

    private fun lateRide(minutes: Int = 18) = LateRide(
        tripId = "T1713", serviceDate = day.dateKey, originId = "UN", originName = "Union Station GO",
        destinationId = "CL", destinationName = "Clarkson GO", lineId = "LW", lineName = "Lakeshore West",
        departs = departs, due = due, arrived = due.plusSeconds(minutes * 60.0),
        notedAt = due.plusSeconds(minutes * 60.0 + 120), isDemo = false,
    )

    @Test
    fun fourteenMinutesIsNotLateFifteenIs() {
        assertNull(noted(14 * 60 + 59.0), "14 min 59 s rounds down to 14")
        assertEquals(15, noted(15 * 60.0)?.minutesLate)
        assertEquals(18, noted(18 * 60 + 40.0)?.minutesLate)
    }

    @Test
    fun onlyARideThatEndedAtYourStop() {
        assertNotNull(noted(18 * 60.0, RideEndReason.ARRIVED))
        assertNotNull(noted(18 * 60.0, RideEndReason.BY_RIDER), "Done or End ride at your stop")
        assertNull(noted(18 * 60.0, RideEndReason.BY_RIDER, reached = false), "End ride before your stop")
        for (reason in listOf(
            RideEndReason.NOT_ON_IT, RideEndReason.AUTO_UNDONE, RideEndReason.WRONG_TRAIN, RideEndReason.LEFT_THE_LINE,
            RideEndReason.CANCELLED,
        )) {
            assertNull(noted(18 * 60.0, reason), "$reason")
        }
        assertNull(noted(18 * 60.0, null))
    }

    @Test
    fun aDemoRideCountsOnlyWithArrivesLate() {
        assertNull(noted(18 * 60.0, isDemo = true, demoCounts = false))
        assertEquals(true, noted(18 * 60.0, isDemo = true, demoCounts = true)?.isDemo)
    }

    @Test
    fun claimByIsTheThirtiethDay() {
        assertEquals(ServiceDay(2027, 1, 14), lateRide().claimBy)
    }

    @Test
    fun theNotedRideCarriesItsStationsAndReadsBack() {
        val late = assertNotNull(noted(18 * 60.0))
        assertEquals(lateRide().copy(lineId = null, lineName = null), late)
        assertEquals(ride, late.ride)
    }
}
