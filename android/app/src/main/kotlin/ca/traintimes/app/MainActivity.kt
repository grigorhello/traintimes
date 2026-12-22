package ca.traintimes.app

import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import ca.traintimes.app.alerts.AlertsViewModel
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.analytics.PostHogAnalytics
import ca.traintimes.app.app.AppModel
import ca.traintimes.app.app.ScheduleDependencies
import ca.traintimes.app.app.Tab
import ca.traintimes.app.app.TestingSettings
import ca.traintimes.app.app.TrainTimesApp
import ca.traintimes.app.autoride.AutoRideWatch
import ca.traintimes.app.autoride.LocalAutoRideStrip
import ca.traintimes.app.design.AndroidHaptics
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.design.play
import ca.traintimes.app.direction.DirectionLook
import ca.traintimes.app.direction.EngineRideSource
import ca.traintimes.app.direction.LocalDirectionLook
import ca.traintimes.app.direction.RouteChoice
import ca.traintimes.app.direction.openAppSettings
import ca.traintimes.app.feedback.FeedbackAccess
import ca.traintimes.app.feedback.FeedbackContext
import ca.traintimes.app.feedback.FeedbackNudge
import ca.traintimes.app.feedback.FeedbackViewModel
import ca.traintimes.app.livecard.DemoCard
import ca.traintimes.app.livecard.LiveCardNotifications
import ca.traintimes.app.push.NotificationLink
import ca.traintimes.app.rating.LocalRatingPrompt
import ca.traintimes.app.rating.RatingAccess
import ca.traintimes.app.rating.RatingNotingFeedbackSender
import ca.traintimes.app.rating.RatingPrompt
import ca.traintimes.app.ride.LocalOnBoard
import ca.traintimes.app.ride.RideNotifications
import ca.traintimes.app.route.RecentRoutes
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.schedule.DismissedNotices
import ca.traintimes.app.schedule.FirstTrainStrip
import ca.traintimes.app.schedule.LocalFirstTrainStrip
import ca.traintimes.app.schedule.ScheduleViewModel
import ca.traintimes.app.settings.SettingsViewModel
import ca.traintimes.app.share.AndroidShareSheet
import ca.traintimes.app.tripdetails.AndroidMaps
import ca.traintimes.app.tripdetails.TripDetailsViewModel
import ca.traintimes.app.welcome.LaunchPace
import ca.traintimes.app.welcome.WelcomeViewModel
import ca.traintimes.app.widgets.PlacedWidgets
import ca.traintimes.app.widgets.WidgetConfigs
import ca.traintimes.app.widgets.WidgetsPlacedCount
import ca.traintimes.app.wrongtrain.WrongTrainCheck
import ca.traintimes.app.wrongtrain.WrongTrainNotice
import ca.traintimes.shared.alerts.AlertRuleState
import ca.traintimes.shared.feedback.HttpFeedbackSender
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.livecard.CardKey
import ca.traintimes.shared.livecard.LiveDeparture
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.onboard.RideStartSource
import ca.traintimes.shared.onboard.WrongTrainRoute
import ca.traintimes.shared.onboard.WrongTrainSurface
import ca.traintimes.shared.schedule.GoNetworkStations
import ca.traintimes.shared.share.SharedTrainLink
import ca.traintimes.shared.widgets.WidgetLink
import ca.traintimes.shared.widgets.WidgetMode
import kotlin.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val haptics by lazy { AndroidHaptics(this) }
    private val process by lazy { application as TrainTimesApplication }
    private val preferences by lazy { process.preferences }
    private val app: AppModel by viewModels { factory { AppModel(RouteStore(preferences), haptics, RecentRoutes(preferences)) } }
    private val welcome: WelcomeViewModel by viewModels {
        factory { WelcomeViewModel(SystemClock, haptics, GoNetworkStations, app.recents) }
    }
    /** A cold start with a saved route opens Schedule under the launch splash: its arrival plays from the lift. */
    private var opensUnderSplash = false
    /** The schedule, live status and clock every screen reads (Demo trains and Mock time wrapped in, TT-304). */
    private val data by lazy { ScheduleDependencies.app(applicationContext, testing) }
    /** Settings › Testing (TT-307): debug builds only, so a release build reads every setting off. */
    private val testing by lazy { TestingSettings(preferences, enabled = BuildConfig.DEBUG) }
    /** The Feedback button's nudge, one per app (TT-228, D112), and the sheet it opens. */
    private val nudge by lazy { FeedbackNudge(preferences, SystemClock, playsByItself = true) }
    private val feedback by lazy { FeedbackAccess(nudge) }
    /** The first train strip (TT-288, D159; TT-311) and the rating prompt (TT-287, D153; TT-311), one per app. */
    private val firstTrain by lazy { FirstTrainStrip(preferences, SystemClock) }
    private val versionName by lazy { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() }
    private val rating by lazy { RatingPrompt(preferences, SystemClock, versionName, asksByItself = true) }
    private val ratingAccess by lazy { RatingAccess(rating) }
    private val schedule: ScheduleViewModel by viewModels {
        factory {
            ScheduleViewModel(
                routes = app,
                repository = data.repository,
                stations = GoNetworkStations,
                dismissed = DismissedNotices(preferences),
                clock = data.clock,
                haptics = haptics,
                playsArrival = true,
                splashCovers = opensUnderSplash,
            )
        }
    }

    /**
     * Nearest station first's look (TT-315, D116), one per app: a look on each visit to Schedule on Today, turning the
     * route to leave from the closer station. Schedule's turns, and who chose each route, go through it.
     */
    private val look: DirectionLook by viewModels {
        factory {
            val feed = ScheduleDependencies.feed(applicationContext)
            DirectionLook(
                schedule = schedule,
                location = process.directionLocation,
                stations = feed,
                store = process.directionStore,
                clock = data.clock,
                ride = EngineRideSource(process.rideEngine),
                track = feed::directionTrack,
            )
        }
    }

    /** My trains (TT-306): the tab, and the bells Schedule's cards share with it. */
    private val alerts: AlertsViewModel by viewModels {
        factory { AlertsViewModel(process.alerts, data.repository, data.clock, haptics, shownRoute = { app.route.value }) }
    }

    /** The Settings tab (TT-307). */
    private val settings: SettingsViewModel by viewModels {
        factory {
            val info = packageManager.getPackageInfo(packageName, 0)
            SettingsViewModel(
                rules = process.alerts,
                testing = testing,
                nudge = nudge,
                haptics = haptics,
                clock = data.clock,
                version = info.versionName.orEmpty(),
                build = info.longVersionCode.toString(),
                lockCard = process.cards,
                demoCard = { DemoCard.play(process.cards) { Instant.fromEpochMilliseconds(System.currentTimeMillis()) } },
                firstTrain = firstTrain,
                rating = rating,
                demoRide = { process.onBoard.launchDemo() },
                direction = process.directionLocation,
                directionStore = process.directionStore,
                look = look,
                route = { app.route.value },
                openAppSettings = { openAppSettings(this) },
                autoRideStore = process.autoRideStore,
                autoRideStrip = process.autoRideStrip,
                demoAutoRide = process.onBoard::playAutoRideDemo,
                lastChecks = combine(process.onBoard.demoAutoRideCheck, process.autoRide.lastCheck) { demo, app -> demo ?: app },
                lastWrongChecks = process.wrongTrainCheck.lastCheck,
                autoRideWake = process.autoRideWake,
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Analytics.tracker == null) PostHogAnalytics.start(this)?.let(Analytics::start)
        process.permissions.attach(this)
        process.rideLocation.attach(this)
        process.wakes.attach(this)
        process.onBoard.haptics = haptics
        process.wrongTrain.haptics = haptics
        // Who chose each route, and the turns, go through the look (TT-315); its feels are the activity's.
        schedule.choices = look
        look.haptics = haptics
        val pace = LaunchPace(preferences)
        // A notification's, the departure card's, a widget's or a shared train's tap opens its train or route at once: no
        // splash over it.
        val coldStart = savedInstanceState == null && NotificationLink.of(intent) == null && widgetLink(intent) == null &&
            cardLink(intent) == null && sharedLink(intent) == null && !isRideLink(intent) && !isWrongTrainLink(intent)
        opensUnderSplash = coldStart && app.route.value != null
        setContent {
            TrainTimesTheme {
                CompositionLocalProvider(
                    LocalHaptics provides haptics,
                    LocalFirstTrainStrip provides firstTrain,
                    LocalRatingPrompt provides ratingAccess,
                    LocalOnBoard provides process.onBoard,
                    LocalDirectionLook provides look,
                    LocalAutoRideStrip provides process.autoRideStrip,
                ) {
                    TrainTimesApp(
                        app = app,
                        welcome = welcome,
                        schedule = schedule,
                        pace = pace,
                        coldStart = coldStart,
                        tripDetails = { key, route, alertId ->
                            TripDetailsViewModel(
                                key, route, data.repository, data.clock, haptics, AndroidMaps(this), schedule.boardingShown,
                                bells = alerts.bells.sibling(),
                                alertId = alertId,
                                sharing = AndroidShareSheet(this),
                                onBoard = process.onBoard,
                            )
                        },
                        alerts = alerts,
                        settings = settings,
                        feedback = feedback,
                        feedbackModel = {
                            FeedbackViewModel(
                                RatingNotingFeedbackSender(HttpFeedbackSender(ScheduleDependencies.Http), rating),
                                FeedbackContext.of(applicationContext),
                                haptics,
                            )
                        },
                    )
                }
            }
        }
        if (savedInstanceState == null) openLink(intent)
        // The ride saved on device runs on (TT-314), then Ride starts by itself picks up its train (TT-316), and the wrong
        // train check follows the app's rides (TT-317): once per process, so a wake with the app closed may have done it
        // already (TT-318).
        process.prepareRides()
        // "Trains from …" (TT-317, D127): Schedule turns to the way back from the wrong train's next stop.
        lifecycleScope.launch {
            process.wrongTrain.routeRequest.filterNotNull().collect { request ->
                val route = WrongTrainRoute.route(request, GoNetworkStations, data.repository, data.clock.now())
                process.wrongTrain.routeHandled(request)
                route ?: return@collect
                app.showTab(Tab.SCHEDULE)
                schedule.land(route, schedule.state.value.today)
            }
        }
        // A ride that started by itself with the app in front opens once, over a Schedule at rest (TT-243, D120).
        lifecycleScope.launch {
            process.autoRide.started.drop(1).filterNotNull().collect { started ->
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@collect
                val active = process.onBoard.active.value?.takeIf { it.ride == started.ride } ?: return@collect
                if (app.tab.value != Tab.SCHEDULE || schedule.state.value.openedTrip != null) return@collect
                process.onBoard.willOpenByItself()
                schedule.openRide(active.key, active.route)
            }
        }
        // An alert switched off or removed stops its train's watch.
        lifecycleScope.launch {
            process.alerts.snapshot.drop(1).collect { snapshot -> process.autoRide.alertsChanged { trip, route -> snapshot.isAlerted(trip, route) } }
        }
        lifecycleScope.launch {
            process.onBoard.openRequest.drop(1).collect {
                val active = process.onBoard.active.value ?: return@collect
                app.showTab(Tab.SCHEDULE)
                process.onBoard.willOpenByItself()
                schedule.openRide(active.key, active.route)
            }
        }
        // The widget file follows the open route and the alerts (TT-309): a change writes it again.
        lifecycleScope.launch { app.route.drop(1).collect { process.widgetFile.update() } }
        lifecycleScope.launch {
            process.alerts.snapshot.map { it.rules }.distinctUntilChanged().drop(1).collect {
                process.widgetFile.update()
                // A departure card ends with its alert (TT-240, D118).
                process.cards.alertsChanged()
                firstTrain.alertsChanged()
                // With the app closed, the stations of the alerted trains are watched (TT-318).
                process.autoRideWake?.refresh()
            }
        }
        // The first train in My trains, kept by the server, answers the first train strip for good (TT-288, D159); an
        // install that already has one never sees it.
        lifecycleScope.launch {
            process.alerts.snapshot.map { snapshot ->
                snapshot.rules.any { snapshot.state(it) in KEEPS_A_TRAIN }
            }.distinctUntilChanged().collect { if (it) firstTrain.trainKept() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openLink(intent)
    }

    private fun openLink(intent: Intent?) {
        openWrongTrain(intent)
        openRideLink(intent)
        openNotification(intent)
        openWidget(intent)
        openCard(intent)
        openSharedTrain(intent)
    }

    private fun isWrongTrainLink(intent: Intent?): Boolean =
        intent?.action == WrongTrainNotice.ACTION_TRAINS || intent?.action == WrongTrainNotice.ACTION_OPEN

    /**
     * The wrong train warning's notification (TT-317): its tap opens Schedule, where the strip shows the warning; "Trains
     * from …" on it or on the ride's card answers, and Schedule turns to the way back (`notification_opened`).
     */
    private fun openWrongTrain(intent: Intent?) {
        if (!isWrongTrainLink(intent) || intent == null) return
        val action = intent.action
        // Reopened from Recents: the answer was already given once.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) {
            intent.action = null
            return
        }
        val answer = WrongTrainNotice.answer(intent)
        intent.action = null
        if (action == WrongTrainNotice.ACTION_OPEN) {
            Analytics.track(AnalyticsEvent.notificationOpened(WrongTrainNotice.ANALYTICS_KIND))
            app.showTab(Tab.SCHEDULE)
            return
        }
        answer ?: return
        if (answer.surface == WrongTrainSurface.NOTIFICATION) {
            Analytics.track(AnalyticsEvent.notificationOpened(WrongTrainNotice.ANALYTICS_KIND, action = "trains"))
        }
        process.wrongTrain.trains(answer.ride, answer.nextStopId, answer.ride.originId, answer.surface)
    }

    /** A shared train's link (TT-290, D158) that Android handed to the app: `https://traintimes.ca/ride/…`. */
    private fun sharedLink(intent: Intent?): String? = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data?.toString()
        ?.takeIf { it.startsWith("https://") }

    /**
     * A friend's shared train (the iPhone's `RootView.openSharedTrain(_:)`, TT-291, D160; TT-311): its Trip details over
     * Schedule on the sharer's two stations and the train's day (`trip_opened`, source `shared_link`). A past day's train
     * opens Schedule on its route at Now; a train that day's timetable lacks, or a link that is not a whole train, opens
     * Schedule only.
     */
    private fun openSharedTrain(intent: Intent?) {
        val link = sharedLink(intent) ?: return
        intent?.data = null
        app.showTab(Tab.SCHEDULE)
        val today = ServiceDay.containing(data.clock.now())
        when (val target = SharedTrainLink.target(link, today)) {
            null -> schedule.closeTrip()
            is SharedTrainLink.Target.Route -> {
                schedule.closeTrip()
                val route = routeOf(target.originId, target.destinationId) ?: return
                schedule.land(route, today)
            }
            is SharedTrainLink.Target.Trip -> {
                val route = routeOf(target.originId, target.destinationId) ?: return schedule.closeTrip()
                lifecycleScope.launch {
                    val runs = runCatching { data.repository.trips(route, target.key.serviceDay) }.getOrDefault(emptyList())
                        .any { it.key == target.key }
                    if (!runs) {
                        schedule.closeTrip()
                        return@launch schedule.land(route, target.key.serviceDay)
                    }
                    Analytics.track(AnalyticsEvent.tripOpened(source = "shared_link", isToday = target.key.serviceDay == today))
                    Analytics.screen(AnalyticsScreen.TRIP_DETAILS)
                    schedule.land(route, target.key.serviceDay, open = target.key)
                }
            }
        }
    }

    /** The ride's card (TT-314): its tap. */
    private fun isRideLink(intent: Intent?): Boolean = intent?.action == RideNotifications.ACTION_RIDE

    /** The ride's card tapped: the ride opens over Schedule (`trip_opened`, source `ride`). */
    private fun openRideLink(intent: Intent?) {
        if (!isRideLink(intent)) return
        intent?.action = null
        lifecycleScope.launch {
            process.onBoard.restore()
            val active = process.onBoard.active.value ?: return@launch
            app.showTab(Tab.SCHEDULE)
            Analytics.track(AnalyticsEvent.tripOpened(source = "ride", isToday = true))
            schedule.openRide(active.key, active.route)
        }
    }

    /**
     * The ride opens by itself on every arrival (the iPhone's `RootView.openRideOnArrival()`, TT-256, D130): a 300 ms
     * beat after the splash lifts, with Schedule in front and nothing over it, counted in `ride_ended`'s `auto_opens`.
     */
    private var opensRide: Job? = null

    private fun openRideOnArrival() {
        opensRide?.cancel()
        opensRide = lifecycleScope.launch {
            process.onBoard.restore()
            delay(RIDE_OPEN_BEAT_MS)
            var waited = 0L
            while (schedule.isUnderSplash && waited < RIDE_OPEN_WAIT_MS) {
                delay(100)
                waited += 100
            }
            val active = process.onBoard.active.value ?: return@launch
            if (app.tab.value != Tab.SCHEDULE || schedule.state.value.openedTrip != null) return@launch
            process.onBoard.willOpenByItself()
            schedule.openRide(active.key, active.route)
        }
    }

    /** The departure card's tap or its Yes, with the card's train. */
    private fun cardLink(intent: Intent?): String? = when (intent?.action) {
        LiveCardNotifications.ACTION_OPEN, LiveCardNotifications.ACTION_YES -> intent.getStringExtra(LiveCardNotifications.EXTRA_KEY)
        else -> null
    }

    /**
     * The departure card (TT-310): a tap opens its train's Trip details over Schedule (`trip_opened`, `source`
     * `departure`); Yes answers "On board?" and starts the ride (source `departure`), which opens over Schedule (TT-314).
     */
    private fun openCard(intent: Intent?) {
        val id = cardLink(intent) ?: return
        val yes = intent?.action == LiveCardNotifications.ACTION_YES
        intent?.action = null
        val key = if (yes) process.cards.answered(id, yes = true) else CardKey.parse(id)
        val trip = key?.tripKey ?: return
        app.showTab(Tab.SCHEDULE)
        val route = routeOf(key.originId, key.destinationId) ?: return
        val today = ServiceDay.containing(data.clock.now())
        Analytics.track(AnalyticsEvent.tripOpened(source = "departure", isToday = trip.serviceDay == today))
        if (!yes) {
            Analytics.screen(AnalyticsScreen.TRIP_DETAILS)
            return schedule.land(route, trip.serviceDay, open = trip)
        }
        process.onBoard.launchStart(trip, route, RideStartSource.DEPARTURE) { started ->
            if (started) {
                haptics.play(HapticMoment.ON_BOARD)
                schedule.openRide(trip, route)
            } else {
                Analytics.screen(AnalyticsScreen.TRIP_DETAILS)
                schedule.land(route, trip.serviceDay, open = trip)
            }
        }
    }

    /**
     * The departure card from Schedule's trains while the app is in front (the iPhone's `DepartureActivitySource`):
     * Today's alerted train in its window, on each minute and live poll.
     */
    private var followsCards: Job? = null

    private fun followCards() {
        followsCards?.cancel()
        followsCards = lifecycleScope.launch {
            combine(schedule.state, process.alerts.snapshot) { state, snapshot -> state to snapshot }.collect { (state, snapshot) ->
                val route = state.route ?: return@collect
                if (!state.isToday || state.freshness == null) return@collect
                val formatter = TimeFormatter(TimeFormat.DEVICE, deviceUsesTwentyFourHour = DateFormat.is24HourFormat(this@MainActivity))
                process.cards.follow(route, state.departures, { snapshot.isAlerted(it.trip, route) }, state.now, formatter)
            }
        }
    }

    /**
     * Ride starts by itself (TT-316, D177, the iPhone's `RootView` loop): every 5 s while the app is in front, on any tab,
     * Schedule's alerted train in its window is offered to the watch, which arms for it when every gate passes.
     */
    private var watchesAutoRide: Job? = null

    private fun watchAutoRide() {
        watchesAutoRide?.cancel()
        watchesAutoRide = lifecycleScope.launch {
            while (true) {
                val watch = process.autoRide
                if (watch.mayArm) watch.consider(autoRideCandidates())
                process.wrongTrainCheck.consider(wrongTrainCandidates())
                delay(AUTO_RIDE_LOOK_MS)
            }
        }
    }

    private fun autoRideCandidates(): List<AutoRideWatch.Candidate> {
        val state = schedule.state.value
        val route = state.route ?: return emptyList()
        if (!state.isToday || state.freshness == null) return emptyList()
        val snapshot = process.alerts.snapshot.value
        val live = LiveDeparture.earliest(state.departures, state.now) { snapshot.isAlerted(it.trip, route) } ?: return emptyList()
        return listOf(AutoRideWatch.Candidate.of(route, live.departure))
    }

    /**
     * Schedule's alerted trains today from L − 30 to L + 30 min, for the wrong train check (TT-317): the iPhone reads every
     * alerted train of the day; Android reads those on the route Schedule shows (D178).
     */
    private fun wrongTrainCandidates(): List<AutoRideWatch.Candidate> {
        val state = schedule.state.value
        val route = state.route ?: return emptyList()
        if (!state.isToday || state.freshness == null) return emptyList()
        val snapshot = process.alerts.snapshot.value
        val now = state.now
        return state.departures
            .filter { snapshot.isAlerted(it.trip, route) }
            .filter { now >= it.departureTime.plusSeconds(-WrongTrainCheck.OPEN_LEAD_SECONDS) }
            .filter { now <= it.departureTime.plusSeconds(WrongTrainCheck.STATION_TAIL_SECONDS) }
            .map { AutoRideWatch.Candidate.of(route, it) }
    }

    /** A widget's `traintimes://` link, once. */
    private fun widgetLink(intent: Intent?): String? = intent?.data?.toString()?.takeIf { it.startsWith("${WidgetLink.SCHEME}://") }

    /**
     * A widget's tap (the iPhone's `AppRouter.open(_:source:)`, TT-183): a train opens its Trip details over Schedule on
     * its route and day, a route or a message opens Schedule on that route at Now, a My trains Departures outside its
     * trains opens My trains (`widget_opened`; `trip_opened` with source `link` after a train).
     */
    private fun openWidget(intent: Intent?) {
        val link = widgetLink(intent) ?: return
        intent?.data = null
        val target = WidgetLink.target(link) ?: return
        val widget = WidgetLink.widget(link)
        val mode = WidgetLink.mode(link) ?: WidgetMode.ROUTE
        val today = ServiceDay.containing(data.clock.now())
        val name = when (target) {
            is WidgetLink.Target.Trip -> "trip"
            is WidgetLink.Target.Route -> "route"
            WidgetLink.Target.Alerts -> "alerts"
        }
        if (widget != null) Analytics.track(AnalyticsEvent.widgetOpened(widget.key, name, mode.key))
        when (target) {
            WidgetLink.Target.Alerts -> app.showTab(Tab.ALERTS)
            is WidgetLink.Target.Route -> {
                app.showTab(Tab.SCHEDULE)
                val key = target.route ?: return schedule.backToNow()
                val route = routeOf(key.fromId, key.toId) ?: return
                schedule.land(route, today, choice = RouteChoice.WIDGET_ROUTE)
            }
            is WidgetLink.Target.Trip -> {
                app.showTab(Tab.SCHEDULE)
                val route = routeOf(target.originId, target.destinationId) ?: return
                Analytics.track(AnalyticsEvent.tripOpened(source = "link", isToday = target.key.serviceDay == today))
                Analytics.screen(AnalyticsScreen.TRIP_DETAILS)
                schedule.land(route, target.key.serviceDay, open = target.key)
            }
        }
    }

    /**
     * A notification's tap (the iPhone's `AppRouter.open`, TT-144, D39): a train's change opens its Trip details over
     * Schedule on its route and day; a usual train's change opens My trains (`notification_opened`, `trip_opened`).
     */
    private fun openNotification(intent: Intent?) {
        val link = NotificationLink.of(intent) ?: return
        NotificationLink.consume(intent)
        Analytics.track(AnalyticsEvent.notificationOpened(kind = "alert"))
        when (link) {
            is NotificationLink.Alerts -> app.showTab(Tab.ALERTS)
            is NotificationLink.Train -> {
                app.showTab(Tab.SCHEDULE)
                val route = routeOf(link.originId, link.destinationId) ?: return
                val today = ServiceDay.containing(data.clock.now())
                Analytics.track(AnalyticsEvent.tripOpened(source = "notification", isToday = link.key.serviceDay == today))
                Analytics.screen(AnalyticsScreen.TRIP_DETAILS)
                schedule.land(route, link.key.serviceDay, open = link.key)
            }
        }
    }

    /** The route between two stations by id: the saved one when it is that route, else from the network. */
    private fun routeOf(originId: String, destinationId: String): Route? {
        app.route.value?.takeIf { it.from.id == originId && it.to.id == destinationId }?.let { return it }
        val from = GoNetwork.stations.firstOrNull { it.id == originId } ?: return null
        val to = GoNetwork.stations.firstOrNull { it.id == destinationId } ?: return null
        return Route(from, to, GoNetwork.lineServing(originId, destinationId))
    }

    // Only while on screen (D154, D95): analytics that say the rider saw something, and every feel.
    override fun onStart() {
        super.onStart()
        process.activityStarted = true
        haptics.shown(window.decorView)
        Analytics.sceneChanged(onScreen = true)
        // Midnight may have passed while the app was away; then Schedule's arrival, its clock and live status (TT-304).
        if (app.route.value != null) schedule.rollOverIfNeeded()
        // The look first (1 s at most): when it turns the route, the turn's own jump and Now play are the arrival (D116).
        lifecycleScope.launch { schedule.cameToForeground(turned = look.cameBack()) }
        schedule.startLive()
        followCards()
        watchAutoRide()
        alerts.cameToForeground()
        nudge.cameToForeground()
        rating.opened()
        process.onBoard.sceneChanged(onScreen = true)
        // A late ride's money back strip is due from the next arrival (D155); a running ride opens by itself (D130).
        process.lateRides.arrived()
        if (!isRideLink(intent)) openRideOnArrival()
        // A widget placed or edited meanwhile gets its routes, and `widgets_placed` its counts (TT-309).
        process.widgetFile.update()
        // Location may have changed in Android's Settings meanwhile: Settings reads it again, and with the app closed the
        // wakes follow it (TT-318).
        settings.appeared()
        process.autoRideWake?.let { wake -> lifecycleScope.launch { wake.refresh() } }
        WidgetsPlacedCount(preferences).report(PlacedWidgets.all(this, WidgetConfigs(preferences)))
    }

    override fun onStop() {
        process.activityStarted = false
        process.widgetFile.update()
        schedule.stopLive()
        followsCards?.cancel()
        watchesAutoRide?.cancel()
        schedule.wentToBackground()
        look.wentToBackground()
        nudge.wentToBackground()
        rating.wentToBackground()
        opensRide?.cancel()
        process.onBoard.sceneChanged(onScreen = false)
        // A station the app was on screen for is watched again, now that the app is closed (TT-318).
        process.autoRideWake?.let { wake -> process.rideScope.launch { wake.refresh() } }
        haptics.hidden()
        Analytics.sceneChanged(onScreen = false)
        super.onStop()
    }
}

/** The ride opens by itself this long after the arrival, and waits at most this long for the splash (D130). */
private const val RIDE_OPEN_BEAT_MS = 300L
private const val RIDE_OPEN_WAIT_MS = 3_000L

/** Schedule's alerted train is offered to Ride starts by itself's watch this often while the app is in front. */
private const val AUTO_RIDE_LOOK_MS = 5_000L

/** My trains holds a train the server keeps: On, saved with notifications off, or waiting for review. */
private val KEEPS_A_TRAIN = setOf(AlertRuleState.ON, AlertRuleState.NOTIFICATIONS_OFF, AlertRuleState.REVIEW_NEEDED)

private inline fun <T : ViewModel> factory(crossinline make: () -> T) = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <V : ViewModel> create(modelClass: Class<V>): V = make() as V
}
