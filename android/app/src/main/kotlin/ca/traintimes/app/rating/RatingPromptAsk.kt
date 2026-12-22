package ca.traintimes.app.rating

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import ca.traintimes.app.feedback.LocalFeedback
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.rules.RatingRule
import ca.traintimes.shared.rules.RatingScreen
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/**
 * Schedule's ask for the rating prompt (the iPhone's `asksForRating`, TT-287, D153): once Schedule has been [still] for
 * 2 s (a touch starts the count again, as for the Feedback button), the store reads [screen] and, at a good moment or when
 * forced from Settings › Testing, asks Google Play for its review prompt. Nothing of ours shows before it.
 */
@Composable
fun RatingPromptWhileStill(still: Boolean, screen: () -> RatingScreen) {
    val access = LocalRatingPrompt.current ?: return
    val nudge = LocalFeedback.current?.nudge
    val activity = LocalActivity.current ?: return
    val latest by rememberUpdatedState(screen)
    LaunchedEffect(still, access) {
        if (!still || !access.prompt.mayAsk) return@LaunchedEffect
        val started = SystemClock.now()
        while (true) {
            val since = nudge?.stillSince(started) ?: started
            val wait = since + RatingRule.REST_MS.milliseconds - SystemClock.now()
            if (!wait.isPositive()) break
            delay(wait)
        }
        if (access.prompt.ask(latest()) != null) access.review.launch(activity)
    }
}
