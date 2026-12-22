package ca.traintimes.shared.share

import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.models.TripKey
import ca.traintimes.shared.support.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The iPhone's `SharedTrainTests` and `NotificationLinkTests`' shared-link cases, value for value (TT-291, D160). */
class SharedTrainTest {
    private val day = ServiceDay(2026, 12, 20)
    private val clarkson = Station("CL", "Clarkson GO")
    private val union = Station("UN", "Union Station GO")
    private val key = TripKey(day, "20261220-LW-1609")
    private val twelve = TimeFormatter(TimeFormat.TWELVE_HOUR)
    private val twentyFour = TimeFormatter(TimeFormat.TWENTY_FOUR_HOUR)

    private fun train(riding: Boolean, arrivalMinute: Int = 39) =
        SharedTrain(key, clarkson, union, day.at(17, 13), day.at(17, arrivalMinute), isRiding = riding)

    @Test
    fun beforeTheRideNamesTheTrainAndTheStation() {
        assertEquals("I’m taking the 5:13 PM from Clarkson. Arriving at Union at 5:39 PM.", train(false).text(twelve))
        assertEquals("I’m taking the 17:13 from Clarkson. Arriving at Union at 17:39.", train(false).text(twentyFour))
    }

    @Test
    fun onTheTrainSaysSoWithTheExpectedArrival() {
        assertEquals("I’m on the 5:13 PM train. Arriving at Union at 5:45 PM.", train(true, 45).text(twelve))
        assertEquals("I’m on the 17:13 train. Arriving at Union at 17:45.", train(true, 45).text(twentyFour))
    }

    @Test
    fun theLinkCarriesTheTrainTheDayAndBothStations() {
        assertEquals("https://traintimes.ca/ride/?t=20261220-LW-1609&d=20261220&f=CL&to=UN", train(false).url)
    }

    @Test
    fun aSharedLinkOpensTheTrainFromTodayOn() {
        val link = train(false).url
        val trip = SharedTrainLink.Target.Trip(key, "CL", "UN")
        assertEquals(trip, SharedTrainLink.target(link, today = day))
        assertEquals(trip, SharedTrainLink.target(link, today = day.adding(-1)))
        assertEquals(trip, SharedTrainLink.target("https://www.traintimes.ca/ride?t=20261220-LW-1609&d=20261220&f=CL&to=UN", day))
        assertEquals(trip, SharedTrainLink.target("https://traintimes.ca/ride/index.html?t=20261220-LW-1609&d=20261220&f=CL&to=UN", day))
    }

    @Test
    fun aPastDaysLinkOpensItsRoute() {
        assertEquals(SharedTrainLink.Target.Route("CL", "UN"), SharedTrainLink.target(train(false).url, today = day.adding(1)))
    }

    @Test
    fun aBrokenLinkOpensNothing() {
        val broken = listOf(
            "https://traintimes.ca/ride/?d=20261220&f=CL&to=UN",
            "https://traintimes.ca/ride/?t=X&d=2026-11-05&f=CL&to=UN",
            "https://traintimes.ca/ride/?t=X&d=20261341&f=CL&to=UN",
            "https://traintimes.ca/ride/?t=X&d=20261220&f=CL",
            "https://traintimes.ca/refund/?t=X&d=20261220&f=CL&to=UN",
            "https://example.com/ride/?t=X&d=20261220&f=CL&to=UN",
            "traintimes://ride/?t=X&d=20261220&f=CL&to=UN",
        )
        for (link in broken) assertNull(SharedTrainLink.target(link, day), link)
    }

    @Test
    fun valuesAreEncodedAndReadBack() {
        val odd = TripKey(day, "A B&C")
        val url = SharedTrainLink.url(odd, "CL", "UN")
        assertEquals("https://traintimes.ca/ride/?t=A%20B%26C&d=20261220&f=CL&to=UN", url)
        assertEquals(SharedTrainLink.Target.Trip(odd, "CL", "UN"), SharedTrainLink.target(url, day))
    }
}
