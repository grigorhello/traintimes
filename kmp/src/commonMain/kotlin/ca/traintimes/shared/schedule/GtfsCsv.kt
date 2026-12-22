package ca.traintimes.shared.schedule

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
 * a UTF-8 byte order mark, CRLF line ends and blank lines are skipped. A quoted field cannot span lines.
 */
object GtfsCsv {
    /** A test on one column: with it, a record is split only when its value there passes, so stop_times skips rows cheaply. */
    class Filter(val column: String, val keep: (String) -> Boolean)

    fun forEach(data: ByteArray, keeping: Filter? = null, body: (GtfsRecord) -> Unit) {
        var cursor = 0
        val end = data.size
        if (end >= 3 && data[0] == 0xEF.toByte() && data[1] == 0xBB.toByte() && data[2] == 0xBF.toByte()) cursor = 3

        var columns: Map<String, Int>? = null
        var filterIndex: Int? = null
        while (cursor < end) {
            val newline = find(data, NEWLINE, cursor, end) ?: end
            var lineEnd = newline
            if (lineEnd > cursor && data[lineEnd - 1] == RETURN) lineEnd -= 1
            val lineStart = cursor
            cursor = if (newline < end) newline + 1 else end
            if (lineEnd == lineStart) continue

            val header = columns
            if (header == null) {
                val names = fields(data, lineStart, lineEnd).map { it.trim() }
                val map = mutableMapOf<String, Int>()
                names.forEachIndexed { index, name -> if (name !in map) map[name] = index }
                columns = map
                filterIndex = keeping?.let { map[it.column] }
                continue
            }
            val index = filterIndex
            if (keeping != null && index != null && !keeping.keep(field(data, index, lineStart, lineEnd))) continue
            body(GtfsRecord(header, fields(data, lineStart, lineEnd)))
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
        val field = okio.Buffer()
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
