package ca.traintimes.shared.schedule

import okio.Buffer
import okio.Source
import okio.buffer
import okio.use

/** One record of a GTFS file, read by column name. */
class GtfsRecord internal constructor(private val columns: Map<String, Int>, private val fields: List<String>) {
    /** The field in the named column; empty when the file has no such column or the record leaves it out. */
    operator fun get(column: String): String {
        val index = columns[column] ?: return ""
        return fields.getOrElse(index) { "" }
    }
}

/**
 * Reads GTFS CSV files (TT-130): a header row, then one record per line. Fields may be quoted, with "" for a quote mark;
 * a UTF-8 byte order mark, CRLF line ends and blank lines are skipped. A quoted field cannot span lines. A file is read a
 * chunk at a time (TT-320), so GO's stop_times.txt, mostly buses, never sits in memory whole.
 */
object GtfsCsv {
    /** A test on one column: with it, a record is split only when its value there passes, so stop_times skips rows cheaply. */
    class Filter(val column: String, val keep: (String) -> Boolean)

    /** Reads every record of [source], then closes it. */
    fun forEach(source: Source, keeping: Filter? = null, body: (GtfsRecord) -> Unit) {
        var columns: Map<String, Int>? = null
        var filterIndex: Int? = null
        forEachLine(source) { data, lineStart, lineEnd ->
            val header = columns
            if (header == null) {
                val names = fields(data, lineStart, lineEnd).map { it.trim() }
                val map = mutableMapOf<String, Int>()
                names.forEachIndexed { index, name -> if (name !in map) map[name] = index }
                columns = map
                filterIndex = keeping?.let { map[it.column] }
                return@forEachLine
            }
            val index = filterIndex
            if (keeping != null && index != null && !keeping.keep(field(data, index, lineStart, lineEnd))) return@forEachLine
            body(GtfsRecord(header, fields(data, lineStart, lineEnd)))
        }
    }

    /** A chunk of the file in memory; a line longer than this doubles it. */
    private const val CHUNK = 128 * 1024

    /**
     * Hands [line] each non-blank line of [source] without its line end, as bounds in a buffer that holds a chunk of the
     * file at a time; the byte order mark is skipped. Closes [source].
     */
    private inline fun forEachLine(source: Source, line: (data: ByteArray, start: Int, end: Int) -> Unit) {
        source.buffer().use { input ->
            var data = ByteArray(CHUNK)
            var length = 0
            var first = true
            while (true) {
                var exhausted = false
                while (length < data.size) {
                    val read = input.read(data, length, data.size - length)
                    if (read == -1) {
                        exhausted = true
                        break
                    }
                    length += read
                }
                var cursor = 0
                if (first) {
                    first = false
                    if (length >= 3 && data[0] == 0xEF.toByte() && data[1] == 0xBB.toByte() && data[2] == 0xBF.toByte()) cursor = 3
                }
                while (true) {
                    val newline = find(data, NEWLINE, cursor, length) ?: break
                    var lineEnd = newline
                    if (lineEnd > cursor && data[lineEnd - 1] == RETURN) lineEnd -= 1
                    if (lineEnd > cursor) line(data, cursor, lineEnd)
                    cursor = newline + 1
                }
                if (exhausted) {
                    // The last line, with no line end.
                    var lineEnd = length
                    if (lineEnd > cursor && data[lineEnd - 1] == RETURN) lineEnd -= 1
                    if (lineEnd > cursor) line(data, cursor, lineEnd)
                    return
                }
                // Keep the line that runs past the chunk at its start; a line as long as the chunk gets a larger one.
                if (cursor == 0) {
                    data = data.copyOf(data.size * 2)
                } else {
                    data.copyInto(data, 0, cursor, length)
                    length -= cursor
                }
            }
        }
    }

    private const val NEWLINE: Byte = 0x0A
    private const val RETURN: Byte = 0x0D
    private const val QUOTE: Byte = 0x22
    private const val COMMA: Byte = 0x2C

    /** One field of a line, without splitting the rest when the line has no quotes. */
    private fun field(data: ByteArray, index: Int, lineStart: Int, lineEnd: Int): String {
        if (find(data, QUOTE, lineStart, lineEnd) != null) return fields(data, lineStart, lineEnd).getOrElse(index) { "" }
        var start = lineStart
        repeat(index) {
            val comma = find(data, COMMA, start, lineEnd) ?: return ""
            start = comma + 1
        }
        val stop = find(data, COMMA, start, lineEnd) ?: lineEnd
        return data.decodeToString(start, stop)
    }

    /** The first [byte] at or after [start], before [end]. */
    private fun find(data: ByteArray, byte: Byte, start: Int, end: Int): Int? {
        var index = start
        while (index < end) {
            if (data[index] == byte) return index
            index++
        }
        return null
    }

    private fun fields(data: ByteArray, lineStart: Int, lineEnd: Int): List<String> {
        val result = mutableListOf<String>()
        // Fast path: no quotes, so fields are the runs between commas.
        if (find(data, QUOTE, lineStart, lineEnd) == null) {
            var start = lineStart
            while (true) {
                val stop = find(data, COMMA, start, lineEnd) ?: lineEnd
                result += data.decodeToString(start, stop)
                if (stop >= lineEnd) return result
                start = stop + 1
            }
        }
        val field = Buffer()
        var inQuotes = false
        var index = lineStart
        while (index < lineEnd) {
            val byte = data[index]
            if (inQuotes) {
                if (byte == QUOTE) {
                    if (index + 1 < lineEnd && data[index + 1] == QUOTE) {
                        field.writeByte(QUOTE.toInt())
                        index += 1
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.writeByte(byte.toInt())
                }
            } else if (byte == QUOTE) {
                inQuotes = true
            } else if (byte == COMMA) {
                result += field.readUtf8()
            } else {
                field.writeByte(byte.toInt())
            }
            index += 1
        }
        result += field.readUtf8()
        return result
    }
}
