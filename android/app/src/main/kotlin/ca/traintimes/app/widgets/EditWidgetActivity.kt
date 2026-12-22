package ca.traintimes.app.widgets

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import ca.traintimes.app.R
import ca.traintimes.app.TrainTimesApplication
import ca.traintimes.app.design.AndroidHaptics
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.app.design.play
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.RouteCard
import ca.traintimes.app.design.RouteCardPicking
import ca.traintimes.app.design.RouteStop
import ca.traintimes.app.design.SegmentedSwitch
import ca.traintimes.app.design.SwitchOption
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteForm
import ca.traintimes.shared.rules.StationSuggestions.Field
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.route.StationPickerPanel
import ca.traintimes.app.route.attachedShadow
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.schedule.GoNetworkStations
import ca.traintimes.shared.widgets.WidgetKind
import ca.traintimes.shared.widgets.WidgetMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Edit widget (the iPhone's `TrainWidgetIntent`, TT-183, D113; Android board 6 of the TT-301 canvas, D164 (l)): the
 * launcher opens it when a widget is placed and from the widget's long-press menu. Show (My trains or A route), From and
 * To, Turn around at 12 PM, and for Departures and the large one Also show. Done saves, draws the widget and writes the
 * widget file for its routes; Back on a widget just placed leaves it unplaced, as Android does.
 */
class EditWidgetActivity : ComponentActivity() {
    private val haptics by lazy { AndroidHaptics(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        val kind = TrainWidgets.kind(this, id)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || kind == null) {
            finish()
            return
        }
        val process = application as TrainTimesApplication
        val configs = WidgetConfigs(process.preferences)
        val model = EditWidgetModel(kind, configs.saved(id) ?: EditWidgetModel.fresh(RouteStore(process.preferences).load()), RecentRoutes(process.preferences), haptics)
        setContent {
            TrainTimesTheme {
                CompositionLocalProvider(LocalHaptics provides haptics) {
                    EditWidgetScreen(
                        model = model,
                        onDone = {
                            configs.save(id, model.config.value)
                            setResult(RESULT_OK, result)
                            // The widget is drawn at once from the file as it stands, and again once the file holds its
                            // routes (a timetable still to download must not hold the screen).
                            WidgetUpdates.refreshSoon(applicationContext)
                            process.widgetFile.update()
                            finish()
                        },
                        onBack = ::finish,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        haptics.shown(window.decorView)
    }

    override fun onStop() {
        haptics.hidden()
        super.onStop()
    }
}

/** The choices on Edit widget while it is open, and the two route forms its station pickers use. */
class EditWidgetModel(val kind: WidgetKind, start: WidgetConfig, recents: RecentRoutes, haptics: HapticPlaying) {
    private val _config = MutableStateFlow(start)
    val config: StateFlow<WidgetConfig> = _config.asStateFlow()

    /** From and To, and Also from and Also to, each picked in the app's own station picker. */
    val route = RouteForm(start.route?.let { WidgetConfig.routeOf(it.fromId, it.toId) }, GoNetworkStations, recents, haptics)
    val also = RouteForm(
        start.alsoFrom?.let { from -> start.alsoTo?.let { to -> WidgetConfig.routeOf(from, to) } },
        GoNetworkStations,
        recents,
        haptics,
    )

    /** Departures and the large show a second route (TT-258, D132); Next train has no room for one. */
    val offersAlso: Boolean get() = kind != WidgetKind.NEXT_TRAIN

    fun show(mode: WidgetMode) = _config.update { it.copy(show = mode) }

    fun turnAround(on: Boolean) = _config.update { it.copy(turnsAround = on) }

    fun alsoShow(also: WidgetConfig.Also) = _config.update { it.copy(also = also) }

    /** Takes in the stations both pickers hold. */
    fun picked() = _config.update {
        it.copy(
            from = route.state.value.from?.id,
            to = route.state.value.to?.id,
            alsoFrom = also.state.value.from?.id,
            alsoTo = also.state.value.to?.id,
        )
    }

    companion object {
        /** A widget just placed: My trains (D131), the open route ready for A route, turned around at 12 PM, the way back. */
        fun fresh(open: Route?) = WidgetConfig(from = open?.from?.id, to = open?.to?.id)
    }
}

/** A widget's saved choices, or null for a widget not set up yet. */
fun WidgetConfigs.saved(id: Int): WidgetConfig? = if (isSaved(id)) of(id) else null

@Composable
fun EditWidgetScreen(model: EditWidgetModel, onDone: () -> Unit, onBack: () -> Unit) {
    val config by model.config.collectAsState()
    val route by model.route.state.collectAsState()
    val also by model.also.state.collectAsState()
    val haptics = LocalHaptics.current
    LaunchedEffect(Unit) {
        model.route.loadStations()
        model.also.loadStations()
    }
    LaunchedEffect(route.from, route.to, also.from, also.to) { model.picked() }
    val picking = when {
        route.isPicking -> model.route
        also.isPicking -> model.also
        else -> null
    }
    BackHandler {
        haptics.play(HapticMoment.PRESS)
        if (picking != null) picking.closeStations() else onBack()
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(TTColor.canvas)
            .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TTSpace.s6)
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = TTSpace.s5)
            .testTag("widget.edit"),
        verticalArrangement = Arrangement.spacedBy(TTSpace.s4),
    ) {
        Text(
            text = stringResource(if (model.kind == WidgetKind.NEXT_TRAIN) R.string.widget_next_name else R.string.widget_departures_name),
            style = TTFont.largeTitle,
            color = TTColor.ink,
            modifier = Modifier.semantics { heading() },
        )
        if (picking != null) {
            val isAlso = picking === model.also
            Column(Modifier.weight(1f, fill = false)) {
                RouteFields(picking, isAlso)
                val state by picking.state.collectAsState()
                StationPickerPanel(
                    state = state,
                    onPick = { picking.pick(it) },
                    onPickRoute = picking::choose,
                    onCancel = picking::closeStations,
                    modifier = Modifier.weight(1f, fill = false).padding(bottom = TTSpace.s3).attachedShadow(),
                )
            }
            return@Column
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TTSpace.s4)) {
            Label(R.string.widget_edit_show)
            SegmentedSwitch(
                selected = config.show,
                options = listOf(
                    SwitchOption(WidgetMode.MY_TRAINS, stringResource(R.string.widget_edit_my_trains), "widget.edit.myTrains"),
                    SwitchOption(WidgetMode.ROUTE, stringResource(R.string.widget_edit_a_route), "widget.edit.route"),
                ),
                onSelect = model::show,
            )
            if (config.show == WidgetMode.MY_TRAINS) {
                Note(R.string.widget_edit_description)
            } else {
                RouteFields(model.route, isAlso = false)
                if (model.offersAlso) {
                    Label(R.string.widget_edit_also_show)
                    SegmentedSwitch(
                        selected = config.also,
                        options = listOf(
                            SwitchOption(WidgetConfig.Also.WAY_BACK, stringResource(R.string.widget_edit_also_way_back), "widget.edit.also.wayBack"),
                            SwitchOption(WidgetConfig.Also.ANOTHER, stringResource(R.string.widget_edit_also_another), "widget.edit.also.another"),
                            SwitchOption(WidgetConfig.Also.NOTHING, stringResource(R.string.widget_edit_also_nothing), "widget.edit.also.nothing"),
                        ),
                        onSelect = model::alsoShow,
                    )
                    if (config.also == WidgetConfig.Also.ANOTHER) RouteFields(model.also, isAlso = true)
                }
                // A widget showing two routes shows both ways all day, so Turn around is only for a route alone.
                if (!model.offersAlso || config.also == WidgetConfig.Also.NOTHING) {
                    Label(R.string.widget_edit_turn_around)
                    SegmentedSwitch(
                        selected = config.turnsAround,
                        options = listOf(
                            SwitchOption(false, stringResource(R.string.settings_state_off), "widget.edit.turnAround.off"),
                            SwitchOption(true, stringResource(R.string.settings_state_on), "widget.edit.turnAround.on"),
                        ),
                        onSelect = model::turnAround,
                    )
                    Note(R.string.widget_edit_turn_around_description)
                }
            }
        }
        PrimaryButton(
            text = stringResource(R.string.button_done),
            feel = HapticMoment.PRESS,
            onClick = onDone,
            modifier = Modifier.fillMaxWidth().padding(bottom = TTSpace.s4).testTag("widget.edit.done"),
        )
    }
}

/** A route's two stations on the app's route card; a tap on a name opens the station picker under it. */
@Composable
private fun RouteFields(form: RouteForm, isAlso: Boolean) {
    val state by form.state.collectAsState()
    val from = stringResource(if (isAlso) R.string.widget_edit_also_from else R.string.widget_edit_from)
    val to = stringResource(if (isAlso) R.string.widget_edit_also_to else R.string.widget_edit_to)
    val prefix = if (isAlso) "widget.edit.also" else "widget.edit"
    RouteCard(
        from = state.from?.name,
        to = state.to?.name,
        fromPlaceholder = from,
        toPlaceholder = to,
        fromTag = "$prefix.from",
        toTag = "$prefix.to",
        onTap = { form.open(if (it == RouteStop.FROM) Field.FROM else Field.TO) },
        picking = if (state.isPicking) {
            RouteCardPicking(
                stop = if (state.field == Field.FROM) RouteStop.FROM else RouteStop.TO,
                query = state.query,
                current = state.pickingStationName,
                placeholder = if (state.field == Field.FROM) from else to,
                cancelTag = "$prefix.cancel",
                cancelLabel = stringResource(R.string.button_cancel),
                onQuery = form::setQuery,
                onSubmit = { form.pickFirstMatch() },
                onCancel = form::closeStations,
            )
        } else {
            null
        },
    )
}

@Composable
private fun Label(text: Int) {
    Text(stringResource(text), style = TTFont.headline, color = TTColor.ink)
}

@Composable
private fun Note(text: Int) {
    Text(stringResource(text), style = TTFont.footnote, color = TTColor.inkSecondary)
}
