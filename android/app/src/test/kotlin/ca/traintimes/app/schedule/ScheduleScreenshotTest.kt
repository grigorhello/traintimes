package ca.traintimes.app.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import ca.traintimes.app.app.AppModel
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.support.FakeHaptics
import ca.traintimes.app.support.ScheduleFixtures
import ca.traintimes.app.support.MORNING
import ca.traintimes.app.support.MainDispatcherRule
import ca.traintimes.app.support.station
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referencePhone
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.rules.StationSuggestions.Field
import ca.traintimes.shared.schedule.GoNetworkStations
import ca.traintimes.shared.schedule.ScheduleRepository
import kotlin.time.Duration.Companion.minutes
import org.junit.Rule
import org.junit.Test

/**
 * Schedule's header at rest (TT-303) against the Schedule and Route and stations canvases with TT-301's Android
 * choices: the route on Today, the Notice chip, another day, the picker on To (Recent, Your stations, the line's
 * stations) and with a search typed, and the line notices sheet. Light and dark. The timeline under it (TT-304) shows
 * the canvas's trains on scheduled times.
 */
class ScheduleScreenshotTest {
    @get:Rule
    val paparazzi = referencePhone()

    @get:Rule
    val main = MainDispatcherRule()

    private val lakeshoreWest = GoNetwork.line("LW")!!.line

    private val notices = listOf(
        LineNotice(
            id = "n1",
            lineName = "Lakeshore West",
            text = "Delays of up to 15 min near Port Credit",
            details = "A signal problem near Port Credit GO is slowing trains in both directions.",
            reportedAt = MORNING.now() - 25.minutes,
        ),
        LineNotice(
            id = "n2",
            lineName = "Lakeshore West",
            text = "Elevator out of service at Oakville GO",
            reportedAt = MORNING.now() - 180.minutes,
            stations = setOf("OA"),
        ),
    )

    private fun model(notices: List<LineNotice> = emptyList()): ScheduleViewModel {
        val recents = RecentRoutes(null).apply {
            record(Route(station("PO"), GoNetwork.union, lakeshoreWest))
            record(Route(GoNetwork.union, station("OA"), lakeshoreWest))
        }
        val app = AppModel(RouteStore(null), FakeHaptics(), recents)
        app.setFirstRoute(Route(station("OA"), GoNetwork.union, lakeshoreWest))
        // The canvas's trains (the fixture's timetable runs on every day but Sunday), with these notices.
        val repository = object : ScheduleRepository by ScheduleFixtures.repository() {
            override suspend fun lineNotices(line: Line) = notices
        }
        return ScheduleViewModel(app, repository, GoNetworkStations, DismissedNotices(null), MORNING, FakeHaptics())
    }

    @Test fun todayLight() = shoot(dark = false) { Screen(model()) }
    @Test fun todayDark() = shoot(dark = true) { Screen(model()) }

    @Test fun noticeChipLight() = shoot(dark = false) { Screen(model(notices)) }
    @Test fun noticeChipDark() = shoot(dark = true) { Screen(model(notices)) }

    @Test fun anotherDayLight() = anotherDay().let { model -> shoot(dark = false) { Screen(model) } }
    @Test fun anotherDayDark() = anotherDay().let { model -> shoot(dark = true) { Screen(model) } }

    @Test fun pickerLight() = shoot(dark = false) { Screen(model().apply { openPicker(Field.TO) }) }
    @Test fun pickerDark() = shoot(dark = true) { Screen(model().apply { openPicker(Field.TO) }) }

    @Test fun pickerSearchLight() = shoot(dark = false) { Screen(searching()) }
    @Test fun pickerSearchDark() = shoot(dark = true) { Screen(searching()) }

    @Test fun noticesSheetLight() = shoot(dark = false) { Sheet(notices) }
    @Test fun noticesSheetDark() = shoot(dark = true) { Sheet(notices) }

    /** Thursday, with notices that Today would show. */
    private fun anotherDay() = model(notices).apply { select(state.value.today.adding(2)) }

    private fun searching() = model().apply {
        openPicker(Field.FROM)
        picker.value!!.setQuery("b")
    }

    private fun shoot(dark: Boolean, content: @Composable () -> Unit) {
        if (dark) paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.dark)
        paparazzi.snapshot {
            TrainTimesTheme {
                CompositionLocalProvider(LocalPlaysLaunchMotion provides false) { content() }
            }
        }
    }
}

@Composable
private fun Screen(model: ScheduleViewModel) {
    ScheduleScreen(model, now = { MORNING.now() })
}

/** The sheet's content on its surface; the sheet around it (drag handle, scrim) is Material's own. */
@Composable
private fun Sheet(notices: List<LineNotice>) {
    Box(Modifier.background(TTColor.surface).padding(top = TTSpace.s5)) {
        LineNoticeContent(
            notices = notices,
            now = MORNING.now(),
            formatter = TimeFormatter(TimeFormat.TWELVE_HOUR),
            onDismissNotice = {},
            onClose = {},
        )
    }
}
