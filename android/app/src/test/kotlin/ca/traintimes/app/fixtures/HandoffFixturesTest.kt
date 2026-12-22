package ca.traintimes.app.fixtures

import ca.traintimes.app.HandoffFiles
import ca.traintimes.app.ui.referencePhone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.zip.ZipInputStream

/**
 * The iPhone's fixtures and sample feeds reach the Android tests (from the repo) and previews and screenshot tests
 * (from the debug build's assets), byte for byte the same (TT-298).
 */
class HandoffFixturesTest {
    @get:Rule
    val paparazzi = referencePhone()

    private val realtimeSamples = listOf(
        "tripupdates-0700.pb", "tripupdates-0701.pb", "tripupdates-0702.pb",
        "alerts-0702.pb", "alerts-0705.pb", "alerts-go-dec.pb", "alerts-go-real.pb",
    )

    @Test
    fun testsReadTheFixtures() {
        val fixtures = Json.parseToJsonElement(HandoffFiles.fixtures.readText()).jsonObject
        val route = fixtures.getValue("route").jsonObject
        assertEquals("OA", route.getValue("from").jsonObject.getValue("id").jsonPrimitive.content)
        assertEquals("UN", route.getValue("to").jsonObject.getValue("id").jsonPrimitive.content)
        assertTrue(fixtures.getValue("trains").jsonArray.isNotEmpty())
    }

    @Test
    fun testsReadTheSampleFeeds() {
        val names = ZipInputStream(HandoffFiles.gtfsSample.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.map { it.name }.toList()
        }
        assertTrue(names.toString(), names.containsAll(listOf("stops.txt", "trips.txt", "stop_times.txt")))
        for (name in realtimeSamples) assertTrue(name, HandoffFiles.realtime(name).length() > 0)
    }

    @Test
    fun previewsReadTheSameFiles() {
        val context = paparazzi.context
        assertEquals(HandoffFiles.fixtures.readText(), HandoffFixtures.fixturesJson(context))
        fun asset(name: String) = HandoffFixtures.open(context, name).use { it.readBytes() }
        assertArrayEquals(HandoffFiles.gtfsSample.readBytes(), asset(HandoffFixtures.GTFS_SAMPLE))
        for (name in realtimeSamples) assertArrayEquals(name, HandoffFiles.realtime(name).readBytes(), asset(name))
    }
}
