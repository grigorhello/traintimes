package ca.traintimes.app.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.app.RouteShowing
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.app.route.RouteForm
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.LineNotice
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.rules.StationSuggestions.Field
import ca.traintimes.shared.rules.shown
import ca.traintimes.shared.schedule.ScheduleRepository
import ca.traintimes.shared.schedule.StationRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Schedule's header (the iPhone's `ScheduleViewModel`, TT-303): the route and its line, the day strip (7 past days,
 * Today, then the days the timetable covers, TT-160, D53), the line notices for the route's stations (TT-266, D138),
 * and the station picker under the route card (D54). The timeline under it is TT-304.
 */
class ScheduleViewModel(
    private val routes: RouteShowing,
    private val repository: ScheduleRepository,
    private val stations: StationRepository,
    private val dismissed: DismissedNotices,
    private val clock: AppClock,
    private val haptics: HapticPlaying,
) : ViewModel() {
    data class State(
        val route: Route? = null,
        val today: ServiceDay,
        val selectedDay: ServiceDay = today,
        /** The last day the timetable covers; null until it is read, when the strip shows `DAY_COUNT` days. */
        val lastServiceDay: ServiceDay? = null,
        /** Today's notices for the route's stations that the rider has not dismissed: the Notice chip. */
        val notices: List<LineNotice> = emptyList(),
        val noticesOpen: Boolean = false,
    ) {
        val isToday: Boolean get() = selectedDay == today

        /** The previous 7 days, oldest first, left of Today. */
        val pastDays: List<ServiceDay> get() = (PAST_DAY_COUNT downTo 1).map { today.adding(-it) }

        /** Today first, up to the timetable's last day. */
        val days: List<ServiceDay>
            get() {
                val count = if (lastServiceDay == null) DAY_COUNT else MAX_DAY_COUNT
                return listOf(today) + (1 until count).map { today.adding(it) }.filter { day -> lastServiceDay?.let { day <= it } ?: true }
            }

        val stripDays: List<ServiceDay> get() = pastDays + days

        /** A day's place counted from Today: 0 Today, 1 tomorrow, -1 yesterday (the tiles' `schedule.day.N`). */
        fun offset(day: ServiceDay): Int = today.daysTo(day)

        /** The notice chip shows on Today only: another day has no notices. */
        val shownNotices: List<LineNotice> get() = if (isToday) notices else emptyList()
    }

    private val _state = MutableStateFlow(State(route = routes.route.value, today = todayNow()))
    val state: StateFlow<State> = _state.asStateFlow()

    private val _picker = MutableStateFlow<RouteForm?>(null)

    /** The station picker under the route card; open while its `isPicking` is true. */
    val picker: StateFlow<RouteForm?> = _picker.asStateFlow()

    private var loading: Job? = null

    init {
        viewModelScope.launch {
            routes.route.collect { route ->
                _state.update { it.copy(route = route, notices = if (route == it.route) it.notices else emptyList()) }
                load()
            }
        }
    }

    private fun todayNow(): ServiceDay = ServiceDay.calendarDayContaining(clock.now())

    /** The timetable's last day and today's notices for the route, read apart, so a missing feed leaves the strip as is. */
    fun load() {
        val route = _state.value.route ?: return
        loading?.cancel()
        loading = viewModelScope.launch {
            val last = runCatching { repository.lastServiceDay() }.getOrNull()
            _state.update { it.copy(lastServiceDay = last ?: it.lastServiceDay) }
            val line = route.line ?: return@launch
            val notices = runCatching { repository.lineNotices(line) }.getOrDefault(emptyList())
            if (_state.value.route != route) return@launch
            // Filtered only now, so a notice dismissed while this load ran stays hidden.
            val visible = LineNotice.shown(notices, route, clock.now()).filter { notice -> notice.allIds.none { it in dismissed } }
            _state.update { it.copy(notices = visible) }
        }
    }

    /** Midnight passed while the app ran: a rider on Today moves to the new Today. */
    fun rollOverIfNeeded() {
        val today = todayNow()
        val state = _state.value
        if (today == state.today) return
        _state.update { it.copy(today = today, selectedDay = if (state.isToday) today else it.selectedDay) }
        load()
    }

    /** A day tile tapped: Tick at the tap (D100), then the day. */
    fun dayTapped(day: ServiceDay) {
        haptics.play(HapticMoment.DAY)
        select(day)
    }

    /** Today is the way back to now and is not counted; another day sends `day_changed` with its offset. */
    fun select(day: ServiceDay) {
        val state = _state.value
        if (day == state.selectedDay) return
        if (day != state.today) Analytics.track(AnalyticsEvent.dayChanged(state.offset(day)))
        _state.update { it.copy(selectedDay = day) }
    }

    fun swap() = routes.swap()

    // Station picker (D54)

    /** A station row tapped: the picker opens for that field, or moves to it while open. */
    fun openPicker(field: Field) {
        _picker.value?.takeIf { it.state.value.isPicking }?.let {
            it.open(field)
            return
        }
        val form = RouteForm(_state.value.route, stations, routes.recents, haptics)
        // The stations first, then the picker, so the list arrives whole.
        viewModelScope.launch {
            form.loadStations()
            form.open(field)
            _picker.value = form
        }
    }

    fun closePicker() {
        _picker.value?.closeStations()
    }

    /** A station row: a pick that completes the route shows it at once. */
    fun pick(station: Station) {
        val form = _picker.value ?: return
        if (form.pick(station)) apply(form)
    }

    /** The keyboard's Done: the first match, as a tap on it. */
    fun pickFirstMatch() {
        val form = _picker.value ?: return
        if (form.pickFirstMatch()) apply(form)
    }

    /** A Recent route row. */
    fun choose(route: Route) {
        _picker.value?.choose(route)
        routes.show(route)
    }

    private fun apply(form: RouteForm) {
        viewModelScope.launch { form.route()?.let(routes::show) }
    }

    // Line notices (TT-132, TT-266)

    fun openNotices() {
        if (_state.value.shownNotices.isEmpty()) return
        Analytics.screen(AnalyticsScreen.LINE_NOTICES)
        _state.update { it.copy(noticesOpen = true) }
    }

    fun closeNotices() = _state.update { it.copy(noticesOpen = false) }

    /** Hides the notice and the copies merged into it until a notice with a new id arrives; the sheet goes with the last. */
    fun dismissNotice(id: String) {
        val notice = _state.value.notices.firstOrNull { it.id == id }
        (notice?.allIds ?: listOf(id)).forEach(dismissed::dismiss)
        _state.update { state ->
            val left = state.notices.filterNot { it.id == id }
            state.copy(notices = left, noticesOpen = state.noticesOpen && left.isNotEmpty())
        }
    }

    companion object {
        const val PAST_DAY_COUNT = 7
        /** The strip's days from Today before the timetable's last day is known. */
        const val DAY_COUNT = 14
        /** At most this many days from Today, however far the timetable runs. */
        const val MAX_DAY_COUNT = 42
    }
}
