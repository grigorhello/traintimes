package ca.traintimes.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.text.format.DateFormat
import ca.traintimes.app.alerts.AlertRules
import ca.traintimes.app.alerts.AndroidNotificationPermissions
import ca.traintimes.app.app.ScheduleDependencies
import ca.traintimes.app.app.TestingSettings
import ca.traintimes.app.autoride.AutoRideHolding
import ca.traintimes.app.autoride.AutoRideStore
import ca.traintimes.app.autoride.AndroidWakes
import ca.traintimes.app.autoride.AutoRideStrip
import ca.traintimes.app.autoride.AutoRideWake
import ca.traintimes.app.autoride.AutoRideWatch
import ca.traintimes.app.autoride.DeclinedTrains
import ca.traintimes.app.autoride.ScheduleDepartureReading
import ca.traintimes.app.autoride.readsOn
import ca.traintimes.app.direction.AndroidDirectionLocation
import ca.traintimes.app.direction.DemoPlaceLocation
import ca.traintimes.app.direction.DirectionLocating
import ca.traintimes.app.direction.DirectionStore
import ca.traintimes.app.livecard.DepartureCards
import ca.traintimes.app.livecard.LiveCardNotifications
import ca.traintimes.app.livecard.LiveCardStore
import ca.traintimes.app.push.FirebasePush
import ca.traintimes.app.push.FirebasePushTokens
import ca.traintimes.app.push.TrainNotifications
import ca.traintimes.app.rating.RatingPrompt
import ca.traintimes.app.ride.AndroidRideLocation
import ca.traintimes.app.ride.LateRides
import ca.traintimes.app.ride.OnBoard
import ca.traintimes.app.ride.RideNotifications
import ca.traintimes.app.ride.wishString
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.widgets.WidgetConfigs
import ca.traintimes.app.widgets.WidgetFileWriter
import ca.traintimes.app.wrongtrain.WrongTrain
import ca.traintimes.app.wrongtrain.WrongTrainCheck
import ca.traintimes.app.wrongtrain.WrongTrainNotifier
import ca.traintimes.app.wrongtrain.WrongTrainStore
import ca.traintimes.shared.alerts.ActivityReport
import ca.traintimes.shared.alerts.HttpAlertServer
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.livecard.CardKey
import ca.traintimes.shared.livecard.covers
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.onboard.DemoAutoRide
import ca.traintimes.shared.onboard.DemoRide
import ca.traintimes.shared.onboard.NoTrainPositions
import ca.traintimes.shared.onboard.Ride
import ca.traintimes.shared.onboard.RideEndReason
import ca.traintimes.shared.onboard.RideEngine
import ca.traintimes.shared.onboard.RidePhase
import ca.traintimes.shared.onboard.RideStore
import ca.traintimes.shared.onboard.SavedRide
import ca.traintimes.shared.onboard.TrainPositionHistory
import ca.traintimes.shared.onboard.TrainPositionHistoryProviding
import kotlin.time.Instant
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * The app's process: the one alert rules store (the iPhone's `AlertRules`, made once in `RootView`), which the
 * activity's screens and FCM's service share, the notification channels, the departure card (TT-310), which FCM, the
 * card's answers and the activity share, and the widget file's writer (TT-309), which the app and Edit widget share.
 */
class TrainTimesApplication : Application() {
    val preferences: SharedPreferences by lazy { getSharedPreferences("traintimes", Context.MODE_PRIVATE) }
    val permissions: AndroidNotificationPermissions by lazy { AndroidNotificationPermissions(this, preferences) }
    val alerts: AlertRules by lazy {
        AlertRules(
            server = HttpAlertServer(ScheduleDependencies.Http),
            push = FirebasePushTokens(this),
            permissions = permissions,
            scope = MainScope(),
            preferences = preferences,
            usesTwentyFourHour = { DateFormat.is24HourFormat(this) },
            cardsOn = { !cardStore.isOff },
        )
    }

    private val cardStore: LiveCardStore by lazy { LiveCardStore(preferences) }

    /** The departure card (TT-310, D172): the server's pushes, Schedule's trains while open, and its answers. */
    val cards: DepartureCards by lazy {
        DepartureCards(
            store = cardStore,
            surface = LiveCardNotifications(this),
            words = LiveCardNotifications.words(this),
            covers = { key -> alerts.rules.any { it.covers(key) } },
            report = alerts::report,
            clock = { Instant.fromEpochMilliseconds(System.currentTimeMillis()) },
        ).also { cards -> cards.declined = { declinedTrains.decline(it, it.serviceDay) } }
    }

    val widgetFile: WidgetFileWriter by lazy {
        WidgetFileWriter(this, { ScheduleDependencies.feed(this) }, RouteStore(preferences), alerts, WidgetConfigs(preferences)) {
            directionStore.morningWay
        }
    }

    /** Nearest station first's store (TT-315, D116): the rider's "off", holds, the count and the widgets' morning way. */
    val directionStore: DirectionStore by lazy { DirectionStore(preferences) }

    /**
     * Nearest station first's location reader (TT-315): Android's location while a look lasts, with Settings › Testing's
     * Demo place over it in debug builds (the saved route's two stations). The look and Settings share it.
     */
    val directionLocation: DirectionLocating by lazy {
        val real = AndroidDirectionLocation(this, rideLocation)
        val testing = TestingSettings(preferences, enabled = BuildConfig.DEBUG)
        if (!testing.enabled) {
            real
        } else {
            DemoPlaceLocation(real, ScheduleDependencies.feed(this), { RouteStore(preferences).load() }, testing::demoPlace, MainScope())
        }
    }

    /** The ride's location (TT-314): Android's location while a ride runs, as a location foreground service. */
    val rideLocation: AndroidRideLocation by lazy { AndroidRideLocation(this, preferences) }

    /** The money back reminder's store (TT-314, D155). */
    val lateRides: LateRides by lazy {
        LateRides(preferences, SystemClock, demoCounts = { preferences.getString(DemoRide.LATE_SETTING, null) == ON })
    }

    /**
     * The ride (TT-314, the iPhone's `AppDelegate.ride` with `OnBoard`): the app's engine on GO's feed, saved on device so
     * it runs on after the app is closed, its card the location service's notification. The activity sets its feels.
     */
    val rideEngine: RideEngine by lazy {
        val feed = ScheduleDependencies.feed(this)
        RideEngine(
            data = feed,
            location = rideLocation,
            trains = feed.trains,
            clock = SystemClock,
            store = PreferencesRideStore(preferences),
            scope = rideScope,
        ).also { engine -> engine.decline = { declinedTrains.decline(it, it.serviceDay) } }
    }

    /** Ride starts by itself's store (TT-316, D177): the "off", the watched train, the reports owed, the one-time strip. */
    val autoRideStore: AutoRideStore by lazy { AutoRideStore(preferences) }

    /** Trains declined today: the card's No, Not on it, the undo by itself (the iPhone's `DetectionStore`). */
    val declinedTrains: DeclinedTrains by lazy { DeclinedTrains(preferences) }

    private val testing: TestingSettings by lazy { TestingSettings(preferences, enabled = BuildConfig.DEBUG) }

    /** Ride starts by itself reads on: location with Precise Location (or a Testing demo mode set), not turned off. */
    fun autoRideReadsOn(): Boolean = rideLocation.readsOn(autoRideStore, demo = testing.demoAutoRide() != DemoAutoRide.OFF)

    /**
     * Ride starts by itself (TT-316, D177, the iPhone's `AppDelegate.autoRide`): the watch on the alerted train in its
     * window, on the ride's own location reader, reading GO's live status and positions from the feed before Settings ›
     * Testing, and holding the question's buzz through the alert server.
     */
    val autoRide: AutoRideWatch by lazy {
        val feed = ScheduleDependencies.feed(this)
        AutoRideWatch(
            ride = rideEngine,
            location = rideLocation.forWatch,
            departures = ScheduleDepartureReading(feed),
            positions = feed.trains ?: NoTrainPositions,
            rivals = feed,
            holding = object : AutoRideHolding {
                override fun hasCard(ride: Ride) = cards.isShowing(ride)

                override suspend fun reportHold(report: ActivityReport) = alerts.reportNow(report)
            },
            clock = SystemClock,
            store = autoRideStore,
            scope = rideScope,
            onStarted = { ride, route ->
                cards.rideStarted(ride)
                onBoard.adoptAutoRide(ride, route)
            },
            isDeclined = declinedTrains::isDeclined,
            isTesting = { testing.mockTime() != null || onBoard.playsDemo },
            inFront = { activityStarted },
            wrongTrain = wrongTrainCheck,
        ).also { watch -> watch.fixTap = { wrongTrainCheck.receive(it) } }
    }

    /**
     * The wrong train check (TT-317, D127, the iPhone's `AppDelegate.wrongTrainCheck`): opened by the watch, by a ride
     * started by a tap and by the activity's look at Schedule's alerted trains; fed the ride's and the watch's fixes, GO's
     * timed positions and the stops each train has ahead; it holds the ride's "left the line" while it follows a train.
     */
    val wrongTrainCheck: WrongTrainCheck by lazy {
        val feed = ScheduleDependencies.feed(this)
        WrongTrainCheck(
            presenter = wrongTrain,
            location = rideLocation.forWatch,
            timetable = feed,
            liveStops = feed,
            positions = feed.trains as? TrainPositionHistoryProviding ?: TrainPositionHistoryProviding { _, _ -> TrainPositionHistory() },
            clock = SystemClock,
            store = wrongTrainStore,
            scope = rideScope,
            plans = { rideEngine.plan(it) },
            rideRuns = { rideEngine.state.let { it != null && it.phase != RidePhase.ENDED } },
            isDeclined = declinedTrains::isDeclined,
            autoRideOff = { autoRideStore.isOff },
            isTesting = { testing.mockTime() != null || onBoard.playsDemo },
        ).also { check ->
            check.follow(rideEngine)
            check.locationHeld = { autoRide.holdsLocation(it) }
            rideEngine.fixTap = check::receive
            rideEngine.holdsEnding = { reason -> reason == RideEndReason.LEFT_THE_LINE && check.holdsLeftTheLine(rideEngine.ride) }
        }
    }

    /** The activity is started (on screen): the watch's "in front", whatever analytics follows. */
    @Volatile
    var activityStarted = false

    /** Ride starts by itself's one-time strip on Schedule. */
    val autoRideStrip: AutoRideStrip by lazy { AutoRideStrip(autoRideStore, ::autoRideReadsOn) }

    /** The ride's, the watch's and the wakes' scope, on the main thread. */
    val rideScope = MainScope()

    /**
     * Android's wakes for "Also when the app is closed" (TT-318, D179): location all the time, the stations' geofences,
     * the next window's alarm. The activity registers its ask.
     */
    val wakes: AndroidWakes by lazy { AndroidWakes(this, preferences, rideLocation) }

    /**
     * "Also when the app is closed" (TT-318, D179, the iPhone's `AppDelegate.autoRideWake`): the watch armed with the app
     * closed, near an alerted train's station or as its card arrives. Null in builds without background location (D179).
     */
    val autoRideWake: AutoRideWake? by lazy {
        if (!BuildConfig.APP_CLOSED_RIDE) return@lazy null
        val feed = ScheduleDependencies.feed(this)
        val departures = ScheduleDepartureReading(feed)
        val wake = AutoRideWake(
            location = wakes,
            watch = autoRide,
            store = autoRideStore,
            clock = SystemClock,
            trains = { now -> AutoRideWake.alertedTrains(alerts.rules, feed, departures, { rideEngine.plan(it) }, now) },
            nextWindow = { now -> AutoRideWake.nextWindow(alerts.rules, feed, now) },
            prepare = { prepareRides().await() },
            inFront = { activityStarted },
        )
        // A watch that ends lets the stations it kept quiet be watched again (TT-318).
        rideScope.launch { autoRide.watching.drop(1).filter { it == null }.collect { wake.refresh() } }
        wake
    }

    /**
     * The ride saved on device runs on (TT-314), then Ride starts by itself picks up its train (TT-316); the wrong train
     * check follows the app's rides (TT-317). Once per process, from the activity or a wake with the app closed (TT-318).
     */
    private val ridesPrepared: Deferred<Unit> by lazy {
        autoRide.follow(rideEngine)
        wrongTrainCheck
        rideScope.async {
            onBoard.restore()
            autoRide.restore()
        }
    }

    fun prepareRides(): Deferred<Unit> = ridesPrepared

    /** The server's card for an alerted train started (FCM, high priority): the wake's look, if the switch is on. */
    fun cardArrived(key: CardKey): Job? {
        val wake = autoRideWake ?: return null
        val date = key.serviceDate.toIntOrNull() ?: return null
        return rideScope.launch { wake.cardArrived(Ride(key.tripId, date, key.originId, key.destinationId)) }
    }

    /** The ride's card, which the wrong train warning takes over (TT-317). */
    private val rideCard: RideNotifications by lazy { RideNotifications(this) }

    /** "I’m fine" today and the checks reported today (TT-317). */
    val wrongTrainStore: WrongTrainStore by lazy { WrongTrainStore(preferences) }

    /**
     * The wrong train warning (TT-317, D127, the iPhone's `AppDelegate.wrongTrain`): on the ride's card, or its own
     * notification with no card; it ends the ride through [onBoard], declines a train with no ride, and spoils the day for
     * the rating prompt. The activity sets its feels.
     */
    val wrongTrain: WrongTrain by lazy {
        WrongTrain(
            card = rideCard,
            notifier = WrongTrainNotifier(this),
            store = wrongTrainStore,
            clock = SystemClock,
            scope = rideScope,
            isActive = { activityStarted },
            formatter = ::deviceFormatter,
        ).also { warning ->
            warning.follow(rideEngine)
            warning.endRide = { onBoard.endWrongTrain(it) }
            warning.decline = { declinedTrains.decline(it.tripKey, it.tripKey.serviceDay) }
            warning.handOff = { cards.wrongTrainWarned(it) }
            warning.warned = {
                if (!it.isDemo) RatingPrompt(preferences, SystemClock, version = "", asksByItself = false).markBadDay()
            }
        }
    }

    private fun deviceFormatter() = TimeFormatter(TimeFormat.DEVICE, deviceUsesTwentyFourHour = DateFormat.is24HourFormat(this))

    val onBoard: OnBoard by lazy {
        OnBoard(
            app = rideEngine,
            clock = SystemClock,
            scope = rideScope,
            lateRides = lateRides,
            card = rideCard,
            preferences = preferences,
            wishText = { getString(wishString(it.id)) },
            formatter = ::deviceFormatter,
            askNotifications = { alerts.requestPermission() },
            rideEndedForRating = { ending, arrivedAt, scheduled ->
                RatingPrompt(preferences, SystemClock, version = "", asksByItself = false).rideEnded(ending.reason, arrivedAt, scheduled)
            },
            demoLate = { preferences.getString(DemoRide.LATE_SETTING, null) == ON },
            autoRideStore = autoRideStore,
            wrongTrain = wrongTrain,
            demoWrongTrain = { testing.demoWrongTrain() },
        )
    }

    override fun onCreate() {
        super.onCreate()
        FirebasePush.start(this)
        TrainNotifications.createChannels(this)
    }
}

/** The ride kept on device under `onboard.ride`, as the iPhone keeps it, so a ride runs on after the app is closed. */
class PreferencesRideStore(private val preferences: SharedPreferences) : RideStore {
    override fun read(): SavedRide? = preferences.getString(KEY, null)?.let(SavedRide::decoded)

    override fun write(saved: SavedRide) {
        preferences.edit().putString(KEY, saved.encoded()).apply()
    }

    override fun clear() {
        preferences.edit().remove(KEY).apply()
    }

    companion object {
        const val KEY = "onboard.ride"
    }
}

private const val ON = "on"
