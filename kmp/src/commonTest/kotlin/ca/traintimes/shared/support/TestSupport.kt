package ca.traintimes.shared.support

import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.plusSeconds
import ca.traintimes.shared.realtime.GtfsRealtimeStore
import ca.traintimes.shared.realtime.PlatformStore
import ca.traintimes.shared.realtime.TrainPositionProviding
import ca.traintimes.shared.schedule.GtfsFeed
import ca.traintimes.shared.schedule.GtfsFeedStore
import ca.traintimes.shared.schedule.GtfsScheduleRepository
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

/** A moment written in ISO 8601, as the iPhone's tests write them. */
fun utc(iso: String): Instant = Instant.parse(iso)

/** A clock that stands still. */
class FixedClock(private val now: Instant) : AppClock {
    override fun now(): Instant = now
}

/** A clock a test moves forward by hand (the iPhone's `TestClock`). */
class TestClock(private var now: Instant) : AppClock {
    override fun now(): Instant = now

    fun advance(minutes: Int = 0, seconds: Double = 0.0) {
        now = now.plusSeconds(minutes * 60 + seconds)
    }

    fun set(instant: Instant) {
        now = instant
    }
}

/** A moment on a service day, with seconds. */
fun ServiceDay.at(hour: Int, minute: Int, second: Int = 0): Instant = date(hour, minute).plusSeconds(second.toDouble())

/**
 * The iPhone's sample files, which both phones' tests read (D161): the GO feed sample and the GTFS-realtime samples in
 * `Tests/UnitTests/Core`, found from the directory the tests run in (`kmp/`).
 */
object Samples {
    private val root: Path by lazy {
        var directory: Path? = FileSystem.SYSTEM.canonicalize(".".toPath())
        while (directory != null) {
            if (FileSystem.SYSTEM.exists(directory / GTFS_ZIP)) return@lazy directory
            directory = directory.parent
        }
        error("No $GTFS_ZIP above the test's directory")
    }

    private const val GTFS_ZIP = "Tests/UnitTests/Core/GTFS/go-gtfs-sample.zip"

    fun bytes(path: String): ByteArray = FileSystem.SYSTEM.read(root / path) { readByteArray() }

    /** The GO feed published on Nov 4, 2026, cut down to Lakeshore West and Kitchener on Nov 8, 9 and 27, plus one bus trip. */
    fun gtfsZip(): ByteArray = bytes(GTFS_ZIP)

    /** A GTFS-realtime sample (`scripts/make-realtime-samples.py`): "tripupdates-0700", "alerts-0702" and so on. */
    fun realtime(name: String): ByteArray = bytes("Tests/UnitTests/Core/Realtime/$name.pb")
}

/** The GTFS-realtime feed a replay test serves next: one of the samples, or no connection (the iPhone's `FeedReplay`). */
class FeedReplay(sample: String) {
    private var next: Result<ByteArray> = Result.success(Samples.realtime(sample))
    var downloads = 0
        private set

    fun serve(sample: String) {
        next = Result.success(Samples.realtime(sample))
    }

    fun goOffline() {
        next = Result.failure(IllegalStateException("Not connected to the internet"))
    }

    fun download(): ByteArray {
        downloads += 1
        return next.getOrThrow()
    }
}

/**
 * The GTFS sample with live status, line notices and platforms from replays, all on the test's clock and its dispatcher.
 * A null replay is a feed the app does not read. A [feed] is kept as the store's copy on device (imported now, so no refresh
 * replaces it).
 */
fun replayingRepository(
    scope: CoroutineScope,
    clock: AppClock,
    live: FeedReplay? = null,
    alerts: FeedReplay? = null,
    platforms: PlatformStore? = null,
    trains: TrainPositionProviding? = null,
    fileSystem: FileSystem = FakeFileSystem(),
    feed: GtfsFeed? = null,
): GtfsScheduleRepository {
    val zip = Samples.gtfsZip()
    if (feed != null) {
        fileSystem.createDirectories("/gtfs".toPath())
        fileSystem.write("/gtfs/feed.json".toPath()) { writeUtf8(Json.encodeToString(GtfsFeed.serializer(), feed)) }
    }
    return GtfsScheduleRepository(
        store = GtfsFeedStore(fileSystem, "/gtfs".toPath(), clock, scope, EmptyCoroutineContext) { it.write(zip) },
        live = live?.let { replay -> GtfsRealtimeStore(clock, EmptyCoroutineContext) { replay.download() } },
        alerts = alerts?.let { replay -> GtfsRealtimeStore(clock, EmptyCoroutineContext) { replay.download() } },
        platforms = platforms,
        trains = trains,
        clock = clock,
    )
}
