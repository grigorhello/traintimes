package ca.traintimes.app.feedback

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.schedule.ScheduleScreen
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.MemoryPreferences
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referencePhone
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.feedback.FeedbackKind
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.schedule.ScheduleRepository
import kotlin.time.Duration.Companion.minutes
import org.junit.Rule
import org.junit.Test

/**
 * Feedback on Android (TT-307) against the Settings canvas's feedback boards and TT-228's pill: the sheet as written,
 * after a failure and sent (with the reply line), and Schedule's Feedback button beside the line's name, asking, in its
 * full form and as the round button beside the Notice chip. Light and dark.
 */
class FeedbackScreenshotTest {
    @get:Rule
    val paparazzi = referencePhone()

    @get:Rule
    val main = MainDispatcherRule()

    private val written = FeedbackViewModel.State(
        kind = FeedbackKind.QUESTION,
        message = "Does the 7:58 express stop at Port Credit on Saturdays?",
        email = "rider@example.ca",
    )

    @Test fun sheetLight() = shoot(dark = false) { Sheet(FeedbackViewModel.State()) }
    @Test fun sheetDark() = shoot(dark = true) { Sheet(FeedbackViewModel.State()) }

    @Test fun writtenLight() = shoot(dark = false) { Sheet(written) }
    @Test fun writtenDark() = shoot(dark = true) { Sheet(written) }

    @Test fun failedLight() = shoot(dark = false) { Sheet(written.copy(phase = FeedbackViewModel.Phase.FAILED)) }
    @Test fun failedDark() = shoot(dark = true) { Sheet(written.copy(phase = FeedbackViewModel.Phase.FAILED)) }

    @Test fun sentLight() = shoot(dark = false) { Sheet(written.copy(phase = FeedbackViewModel.Phase.SENT)) }
    @Test fun sentDark() = shoot(dark = true) { Sheet(written.copy(phase = FeedbackViewModel.Phase.SENT)) }

    @Test fun scheduleLight() = shoot(dark = false, frozen = true) { Schedule(notices = false) }
    @Test fun scheduleDark() = shoot(dark = true, frozen = true) { Schedule(notices = false) }

    @Test fun scheduleRestingLight() = shoot(dark = false) { Schedule(notices = false) }

    @Test fun scheduleWithNoticeLight() = shoot(dark = false, frozen = true) { Schedule(notices = true) }
    @Test fun scheduleWithNoticeDark() = shoot(dark = true, frozen = true) { Schedule(notices = true) }

    @Composable
    private fun Schedule(notices: Boolean) {
        val notice = LineNotice(
            id = "n1",
            lineName = "Lakeshore West",
            text = "Delays of up to 15 min near Port Credit",
            reportedAt = ScheduleFixtures.at(7, 21) - 25.minutes,
        )
        val repository = object : ScheduleRepository by ScheduleFixtures.repository() {
            override suspend fun lineNotices(line: Line) = if (notices) listOf(notice) else emptyList()
        }
        ScheduleScreen(ScheduleFixtures.model(repository, ScheduleFixtures.clock()), now = { ScheduleFixtures.at(7, 21) })
    }

    private fun shoot(dark: Boolean, frozen: Boolean = false, content: @Composable () -> Unit) {
        if (dark) paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.dark)
        val feedback = FeedbackAccess(FeedbackNudge(MemoryPreferences(), ScheduleFixtures.clock(), playsByItself = false))
        paparazzi.snapshot {
            TrainTimesTheme {
                CompositionLocalProvider(
                    LocalPlaysLaunchMotion provides false,
                    LocalFeedback provides feedback,
                    LocalFeedbackFrozen provides frozen,
                ) { content() }
            }
        }
    }
}

/** The sheet's content on its canvas, under the room Material keeps for the drag handle (as Trip details' screenshots). */
@Composable
private fun Sheet(state: FeedbackViewModel.State) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier
                .padding(top = 48.dp)
                .background(TTColor.canvas, RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet))
                .padding(top = 22.dp, bottom = 24.dp),
        ) {
            FeedbackContent(state, onKind = {}, onMessage = {}, onEmail = {}, onSend = {}, onEmailInstead = {}, onClose = {})
        }
    }
}
