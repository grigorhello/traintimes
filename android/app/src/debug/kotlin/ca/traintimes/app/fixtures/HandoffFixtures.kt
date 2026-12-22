package ca.traintimes.app.fixtures

import android.content.Context
import java.io.InputStream

/**
 * The iPhone's fixtures and sample feeds, read the same way in previews, screenshot tests and debug builds (TT-298,
 * D20): `design/handoff/Fixtures.json`, the GO GTFS sample and the GTFS-realtime samples, copied into this build's
 * assets by the `handoffAssets` task. Release builds carry none of them, so only debug code reads them.
 */
object HandoffFixtures {
    const val FIXTURES = "Fixtures.json"
    const val GTFS_SAMPLE = "go-gtfs-sample.zip"

    /** Opens one by name: [FIXTURES], [GTFS_SAMPLE] or a GTFS-realtime sample, "alerts-0702.pb". */
    fun open(context: Context, name: String): InputStream = context.assets.open("handoff/$name")

    /** The fixtures as the iPhone's previews read them, before the models that parse them (TT-299). */
    fun fixturesJson(context: Context): String = open(context, FIXTURES).bufferedReader().use { it.readText() }
}
