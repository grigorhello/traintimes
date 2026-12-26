package ca.traintimes.shared.schedule

import ca.traintimes.shared.support.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Instant
import okio.Buffer
import okio.ForwardingSource
import okio.Path.Companion.toPath
import okio.Source
import okio.fakefilesystem.FakeFileSystem
import okio.use

/**
 * TT-320: the feed is read from a file a chunk at a time, so a phone with a 192 MB heap never holds GO's zip or its
 * unzipped files whole. The import must come out the same as before.
 */
class GtfsStreamingTest {
    private val importedAt = Instant.fromEpochSeconds(1_762_000_000)

    @Test
    fun aZipInAFileImportsTheSameAsOneInMemory() {
        val fileSystem = FakeFileSystem()
        val path = "/feed.zip".toPath()
        fileSystem.write(path) { write(Samples.gtfsZip()) }

        val fromFile = fileSystem.openReadOnly(path).use { GtfsFeed.fromZip(ZipArchive(it), importedAt) }

        assertEquals(GtfsFeed.fromZip(Samples.gtfsZip(), importedAt), fromFile)
        fileSystem.checkNoOpenFiles()
    }

    /** Lines that run across chunks, one longer than a chunk, a byte order mark, CRLF, blank lines and quotes, read in dribs. */
    @Test
    fun linesAcrossChunksReadAsWritten() {
        val long = "x".repeat(300_000)
        val rows = (1..20_000).map { listOf("trip-$it", "\"Stop, $it\"", "${it % 7}") }
        val text = buildString {
            append("\uFEFFtrip_id,stop_name,sequence\r\n")
            rows.forEachIndexed { index, row ->
                append(row.joinToString(","))
                append(if (index % 2 == 0) "\r\n" else "\n")
                if (index == 7_000) append("\n\r\n")
                if (index == 12_000) append("long,$long,0\n")
            }
            append("last,\"Union \"\"GO\"\"\",9")
        }

        val read = mutableListOf<List<String>>()
        GtfsCsv.forEach(Dribble(Buffer().writeUtf8(text))) { read += listOf(it["trip_id"], it["stop_name"], it["sequence"]) }

        val expected = rows.map { listOf(it[0], it[1].trim('"'), it[2]) }.toMutableList()
        expected.add(12_001, listOf("long", long, "0"))
        expected += listOf("last", "Union \"GO\"", "9")
        assertEquals(expected.size, read.size)
        assertEquals(expected, read)
    }

    /** Only the rows that pass the filter are split; the rest are skipped as they stream past. */
    @Test
    fun aFilteredFileKeepsOnlyItsRows() {
        val text = "stop_id,trip_id\n" + (1..50_000).joinToString("\n") { "S$it,${if (it % 1_000 == 0) "rail" else "bus"}-$it" }
        val kept = mutableListOf<String>()
        GtfsCsv.forEach(Buffer().writeUtf8(text), GtfsCsv.Filter("trip_id") { it.startsWith("rail") }) { kept += it["stop_id"] }
        assertEquals((1..50).map { "S${it * 1_000}" }, kept)
    }

    /** An entry whose data does not come to its recorded size is damaged: read as a stream, it fails as before. */
    @Test
    fun aDamagedEntryReadsAsCorrupt() {
        val zip = Samples.gtfsZip()
        val name = "routes.txt".encodeToByteArray()
        // The central directory's record for routes.txt: its name 46 bytes after the record's signature.
        val record = (0..zip.size - name.size).first { at ->
            at >= 46 && name.indices.all { zip[at + it] == name[it] } &&
                zip[at - 46] == 0x50.toByte() && zip[at - 45] == 0x4B.toByte() && zip[at - 44] == 0x01.toByte()
        } - 46
        zip[record + 24] = (zip[record + 24] + 1).toByte()

        assertFailsWith<ZipArchive.ZipException.Corrupt> { ZipArchive(zip).data("routes.txt") }
        assertFailsWith<ZipArchive.ZipException.Corrupt> { GtfsFeed.fromZip(zip, importedAt) }
    }

    /** A source that hands out a few bytes at a time, as a slow disk or network might. */
    private class Dribble(source: Source) : ForwardingSource(source) {
        override fun read(sink: Buffer, byteCount: Long): Long = super.read(sink, minOf(byteCount, 7))
    }
}
