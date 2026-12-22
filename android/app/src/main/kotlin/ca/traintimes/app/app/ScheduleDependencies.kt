package ca.traintimes.app.app

import android.content.Context
import ca.traintimes.shared.models.SystemClock
import ca.traintimes.shared.realtime.GtfsRealtimeStore
import ca.traintimes.shared.realtime.HttpGet
import ca.traintimes.shared.realtime.Relay
import ca.traintimes.shared.schedule.GtfsFeedStore
import ca.traintimes.shared.schedule.GtfsScheduleRepository
import ca.traintimes.shared.schedule.ScheduleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Where Schedule's data comes from on the phone (the iPhone's `ScheduleDependencies.app()`): GO's GTFS feed, kept in the
 * app's files, and GO's live alerts through the alert server's relay (D88: the app ships no key). TT-303 reads the
 * timetable's last day and the line notices from it; TT-304 adds the trains.
 */
object ScheduleDependencies {
    /** Where the feed's background refresh runs: it outlives the screen that asked. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun app(context: Context): ScheduleRepository {
        val http = Http
        val store = GtfsFeedStore(
            fileSystem = FileSystem.SYSTEM,
            directory = context.filesDir.toOkioPath() / "gtfs",
            clock = SystemClock,
            scope = scope,
            download = { http.get(GtfsFeedStore.FEED_URL) },
        )
        return GtfsScheduleRepository(store = store, alerts = GtfsRealtimeStore.relay(http, Relay.ALERTS))
    }

    /** A plain GET on the IO threads, 10 s to connect and 30 s to read. */
    private object Http : HttpGet {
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
    }
}
