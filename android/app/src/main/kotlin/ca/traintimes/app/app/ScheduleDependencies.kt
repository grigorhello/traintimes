package ca.traintimes.app.app

import android.content.Context
import android.content.SharedPreferences
import ca.traintimes.app.direction.DemoPlace
import ca.traintimes.shared.alerts.HttpReply
import ca.traintimes.shared.alerts.HttpSend
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.onboard.DemoAutoRide
import ca.traintimes.shared.onboard.DemoRide
import ca.traintimes.shared.realtime.GtfsRealtimeStore
import ca.traintimes.shared.realtime.HttpGet
import ca.traintimes.shared.realtime.PlatformStore
import ca.traintimes.shared.realtime.Relay
import ca.traintimes.shared.realtime.RelayTrainPositions
import ca.traintimes.shared.schedule.DemoScheduleRepository
import ca.traintimes.shared.schedule.DemoTrains
import ca.traintimes.shared.schedule.GtfsFeedStore
import ca.traintimes.shared.schedule.GtfsScheduleRepository
import ca.traintimes.shared.schedule.MockLive
import ca.traintimes.shared.schedule.MockTimeClock
import ca.traintimes.shared.schedule.MockTimeSetting
import ca.traintimes.shared.schedule.ScheduleRepository
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import okio.BufferedSink
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.source

/**
 * Where Schedule's data comes from on the phone (the iPhone's `ScheduleDependencies.app()`): GO's GTFS feed, kept in the
 * app's files, and GO's live trip updates, alerts, platforms and train positions through the alert server's relay (D88:
 * the app ships no key). Around them, Settings › Testing's Demo trains, Live data and Mock time ([TestingSettings], read
 * on each call, TT-307), which pass everything through while they are off, and always in a release build.
 */
object ScheduleDependencies {
    /** Where the feed's background refresh runs: it outlives the screen that asked. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Schedule's repository and clock. */
    class Schedule(val repository: ScheduleRepository, val clock: AppClock)

    fun app(context: Context, testing: TestingSettings): Schedule {
        val feed = feed(context)
        val clock = MockTimeClock(SystemClock, setting = testing::mockTime)
        val repository = DemoScheduleRepository(
            feed,
            clock,
            mode = testing::demoTrains,
            isMockTime = { testing.mockTime() != null },
            mockLive = testing::mockLive,
        )
        return Schedule(repository, clock)
    }

    @Volatile private var shared: GtfsScheduleRepository? = null

    /**
     * GO's schedule and live status as they are, before Settings › Testing: one per process, which Schedule wraps and the
     * widget file reads (TT-309; the iPhone's `ScheduleDependencies.widgetData`), so the feed is kept and refreshed once.
     */
    fun feed(context: Context): GtfsScheduleRepository = shared ?: synchronized(this) {
        shared ?: run {
            val http = Http
            val store = GtfsFeedStore(
                fileSystem = FileSystem.SYSTEM,
                directory = context.applicationContext.filesDir.toOkioPath() / "gtfs",
                clock = SystemClock,
                scope = scope,
                download = { sink -> http.download(GtfsFeedStore.FEED_URL, sink) },
            )
            GtfsScheduleRepository(
                store = store,
                live = GtfsRealtimeStore.relay(http),
                alerts = GtfsRealtimeStore.relay(http, Relay.ALERTS),
                platforms = PlatformStore.relay(http),
                trains = RelayTrainPositions.relay(http),
            ).also { shared = it }
        }
    }

    /** A plain GET on the IO threads, 10 s to connect and 30 s to read; and the alert server's writes (TT-306). */
    object Http : HttpGet, HttpSend {
        override suspend fun get(url: String): ByteArray = withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 30_000
                if (connection.responseCode !in 200..299) throw IOException("HTTP ${connection.responseCode}")
                connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }
        }

        /**
         * A GET whose body goes straight into [sink] as it arrives, for GO's 38 MB feed (TT-320): never held in memory. 10 s
         * to connect, 30 s for each read.
         */
        suspend fun download(url: String, sink: BufferedSink): Unit = withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 30_000
                if (connection.responseCode !in 200..299) throw IOException("HTTP ${connection.responseCode}")
                connection.inputStream.source().use { sink.writeAll(it) }
            } finally {
                connection.disconnect()
            }
        }

        /** A JSON request with its answer, any status; 10 s to connect and to read, as the iPhone's alert server calls. */
        override suspend fun send(method: String, url: String, body: String?): HttpReply = withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.requestMethod = method
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toByteArray()) }
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                HttpReply(status, stream?.use { it.readBytes().decodeToString() }.orEmpty())
            } finally {
                connection.disconnect()
            }
        }
    }
}

/**
 * Settings › Testing's Demo trains, Live data and Mock time (the iPhone's `DemoTrains.stored`, `MockLive.stored` and
 * `MockTime.stored`), under the iPhone's names: the modes' keys, and Mock time's start and the real moment it was set, in
 * seconds since 1970. [enabled] is false in a release build (`BuildConfig.DEBUG`): then the page never shows and every
 * setting reads off, whatever an older build left behind.
 */
class TestingSettings(private val preferences: SharedPreferences, val enabled: Boolean) {
    fun demoTrains(): DemoTrains =
        if (enabled) DemoTrains.of(preferences.getString(DemoTrains.SETTING, null)) else DemoTrains.OFF

    fun setDemoTrains(mode: DemoTrains) = preferences.edit().putString(DemoTrains.SETTING, mode.key).apply()

    fun mockLive(): MockLive = if (enabled) MockLive.of(preferences.getString(MockLive.SETTING, null)) else MockLive.OFF

    fun setMockLive(mode: MockLive) = preferences.edit().putString(MockLive.SETTING, mode.key).apply()

    /** Demo ride › Arrives late (TT-314, D155), kept in the iPhone's "on" form. */
    fun demoLate(): Boolean = enabled && preferences.getString(DemoRide.LATE_SETTING, null) == "on"

    fun setDemoLate(on: Boolean) = preferences.edit().putString(DemoRide.LATE_SETTING, if (on) "on" else null).apply()

    /** Demo ride › Wrong train (TT-317, D127): the demo ride warns 10 s in, kept in the iPhone's "on" form. */
    fun demoWrongTrain(): Boolean = enabled && preferences.getString(DemoRide.WRONG_TRAIN_SETTING, null) == "on"

    fun setDemoWrongTrain(on: Boolean) =
        preferences.edit().putString(DemoRide.WRONG_TRAIN_SETTING, if (on) "on" else null).apply()

    /** Demo place (TT-315, D116): one of the route's two stations by id, read as the phone standing there. */
    fun demoPlace(): String? = if (enabled) preferences.getString(DemoPlace.SETTING, null) else null

    fun setDemoPlace(stationId: String?) = preferences.edit().putString(DemoPlace.SETTING, stationId).apply()

    /** Automatic ride (TT-316, D177): what the demo phone does when the demo train leaves. */
    fun demoAutoRide(): DemoAutoRide =
        if (enabled) DemoAutoRide.of(preferences.getString(DemoAutoRide.SETTING, null)) else DemoAutoRide.OFF

    fun setDemoAutoRide(mode: DemoAutoRide) =
        preferences.edit().putString(DemoAutoRide.SETTING, mode.key.takeIf { mode != DemoAutoRide.OFF }).apply()

    fun mockTime(): MockTimeSetting? {
        if (!enabled || !preferences.contains(MockTimeSetting.START)) return null
        val start = Instant.fromEpochSeconds(preferences.getLong(MockTimeSetting.START, 0))
        val setAt = Instant.fromEpochSeconds(preferences.getLong(MockTimeSetting.SET_AT, 0))
        return MockTimeSetting(start, setAt)
    }

    /** Mock time from [start], running on from [now] (the real clock); null turns it off. */
    fun setMockTime(start: Instant?, now: Instant = SystemClock.now()) {
        val editor = preferences.edit()
        if (start == null) {
            editor.remove(MockTimeSetting.START).remove(MockTimeSetting.SET_AT)
        } else {
            editor.putLong(MockTimeSetting.START, start.epochSeconds).putLong(MockTimeSetting.SET_AT, now.epochSeconds)
        }
        editor.apply()
    }
}
