package ca.traintimes.shared.onboard

import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.support.Samples
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

/** TT-223, D103: the arrival wish's pools by time of day in Toronto and the seeded pick that never repeats the last wish. The rule part of the iPhone's `ArrivalWishTests`. */
class ArrivalWishTest {
    /** Wednesday Nov 25, 2026 at that time in Toronto, or another day of that week. */
    private fun at(hours: Int, minutes: Int = 0, day: Int = 25): Instant = ServiceDay(2026, 11, day).gtfsTime(hours * 3600 + minutes * 60)

    @Test
    fun thePoolFollowsTheTimeOfDay() {
        assertEquals(listOf("goodDay", "greatDay", "goodOne", "enjoyDay"), ArrivalWish.pool(at(7)))
        assertEquals(listOf("goodAfternoon", "enjoyAfternoon", "haveGoodOne", "takeCare"), ArrivalWish.pool(at(13)))
        assertEquals(listOf("enjoyEvening", "goodEvening", "restWell", "takeCare"), ArrivalWish.pool(at(18)))
        assertEquals(listOf("goodNight", "homeSafe", "sleepWell"), ArrivalWish.pool(at(22, 30)))

        val edges = listOf(
            at(2, 59) to ArrivalWish.Period.NIGHT, at(3) to ArrivalWish.Period.MORNING, at(10, 59) to ArrivalWish.Period.MORNING,
            at(11) to ArrivalWish.Period.MIDDAY, at(15, 59) to ArrivalWish.Period.MIDDAY, at(16) to ArrivalWish.Period.EVENING,
            at(20, 59) to ArrivalWish.Period.EVENING, at(21) to ArrivalWish.Period.NIGHT, at(1, day = 26) to ArrivalWish.Period.NIGHT,
        )
        for ((date, period) in edges) {
            assertEquals(period, ArrivalWish.period(date), "$date")
        }
    }

    @Test
    fun fridayAfternoonAndTheWeekendAddTheirWishes() {
        assertEquals(4, ArrivalWish.pool(at(14, 59, day = 27)).size, "Friday before 3 PM")
        assertEquals(
            listOf("goodAfternoon", "enjoyAfternoon", "haveGoodOne", "takeCare", "enjoyWeekend", "happyFriday"),
            ArrivalWish.pool(at(15, day = 27)),
        )
        assertEquals(listOf("enjoyWeekend", "happyFriday"), ArrivalWish.pool(at(18, day = 27)).takeLast(2))
        assertEquals(listOf("goodDay", "greatDay", "goodOne", "enjoyDay", "enjoyWeekend"), ArrivalWish.pool(at(10, day = 28)))
        assertEquals(listOf("goodNight", "homeSafe", "sleepWell", "enjoyWeekend"), ArrivalWish.pool(at(22, day = 29)))
    }

    @Test
    fun thePickIsSeededAndNeverTheLastWish() {
        assertEquals(ArrivalWish("goodDay", ArrivalWish.Period.MORNING), ArrivalWish.pick(at(7), null) { 0 })
        assertEquals("greatDay", ArrivalWish.pick(at(7), "goodDay") { 0 }.id)
        assertEquals("enjoyDay", ArrivalWish.pick(at(7), null) { it - 1 }.id)
        repeat(50) {
            assertNotEquals("homeSafe", ArrivalWish.pick(at(22), "homeSafe") { Random.nextInt(it) }.id)
        }
    }

    /** Every wish in every pool has its words in the handoff strings, with its emoji (D126). */
    @Test
    fun everyWishHasItsWords() {
        val strings = Samples.bytes("design/handoff/Localizable.strings").decodeToString()
        assertTrue(strings.contains("\"wish.goodDay\" = \"Have a good day ☀️\";"))
        val ids = (22..29).flatMap { day -> (0..23).flatMap { hour -> ArrivalWish.pool(at(hour, day = day)) } }.toSet()
        assertEquals(16, ids.size)
        for (id in ids) {
            assertTrue(strings.contains("\"${ArrivalWish(id, ArrivalWish.Period.MORNING).key}\" = "), id)
        }
    }
}
