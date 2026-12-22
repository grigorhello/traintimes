package ca.traintimes.app.livecard

import ca.traintimes.shared.formatter.Copy
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.livecard.CardState
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.delay

/**
 * Settings › Testing › Demo departure card (TT-310): the card's four moments from board 4 of the Android differences
 * canvas, [STEP_MS] apart, through the real notification, so the card can be seen on an emulator or a phone with no
 * alert server push. Its answers end it and count nothing.
 */
object DemoCard {
    const val STEP_MS = 4_000L

    /** The 5:16 PM from Union, 3 min late: platform not posted, posted, Boarding, then "On board?". */
    val states: List<CardState> by lazy {
        val title = Copy.text("depart.fromLine", "5:16 PM", "Union")
        val late = Copy.text("onboard.late", TimeFormatter.duration(3))
        listOf(
            CardState(CardState.COUNTING_DOWN, title, "Union", minutes = TimeFormatter.duration(12), delay = late, late = true),
            CardState(CardState.COUNTING_DOWN, title, "Union", minutes = TimeFormatter.duration(11), delay = late, platformNumber = "7", late = true),
            CardState(CardState.BOARDING, title, "Union", minutes = TimeFormatter.duration(1), platformNumber = "7", isClose = true),
            CardState(CardState.DEPARTED, Copy.text("depart.ask.line", "5:16 PM"), asks = true),
        )
    }

    suspend fun play(cards: DepartureCards, now: () -> Instant) {
        for ((index, state) in states.withIndex()) {
            if (index > 0) delay(STEP_MS)
            cards.showDemo(state, now() + 10.minutes)
        }
    }
}
