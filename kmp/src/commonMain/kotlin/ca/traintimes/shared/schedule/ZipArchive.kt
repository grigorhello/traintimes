package ca.traintimes.shared.schedule

import okio.Buffer
import okio.Inflater
import okio.buffer
import okio.inflate
import okio.use

/**
 * Reads the files in a ZIP archive: the central directory, then each entry stored or deflated. Enough for the GO GTFS
 * download (TT-130); no ZIP64, encryption or split archives.
 */
class ZipArchive(private val bytes: ByteArray) {
    sealed class ZipException(message: String) : Exception(message) {
        class NotAZip : ZipException("not a zip")
        class Unsupported(what: String) : ZipException("unsupported: $what")
        class Corrupt(what: String) : ZipException("corrupt: $what")
    }

    private class Entry(val method: Int, val compressedSize: Long, val size: Long, val headerOffset: Int)

    /** Keyed by file name without its folder, so a feed zipped inside a folder reads the same. */
    private val entries: Map<String, Entry>

    init {
        // The end of central directory record: the last 22 bytes, before a comment of up to 64 KB.
        if (bytes.size < 22) throw ZipException.NotAZip()
        val lowest = maxOf(0, bytes.size - 22 - 0xFFFF)
        var end = bytes.size - 22
        while (end >= lowest && u32(end) != 0x0605_4B50L) end -= 1
        if (end < lowest) throw ZipException.NotAZip()

        var offset = u32(end + 16).toInt()
        val found = mutableMapOf<String, Entry>()
        repeat(u16(end + 10)) {
            if (offset + 46 > bytes.size || u32(offset) != 0x0201_4B50L) throw ZipException.Corrupt("central directory")
            val nameLength = u16(offset + 28)
            if (offset + 46 + nameLength > bytes.size) throw ZipException.Corrupt("central directory")
            val path = bytes.decodeToString(offset + 46, offset + 46 + nameLength)
            val name = path.split('/').lastOrNull { it.isNotEmpty() }
            if (!path.endsWith("/") && name != null) {
                found[name] = Entry(
                    method = u16(offset + 10),
                    compressedSize = u32(offset + 20),
                    size = u32(offset + 24),
                    headerOffset = u32(offset + 42).toInt(),
                )
            }
            offset += 46 + nameLength + u16(offset + 30) + u16(offset + 32)
        }
        entries = found
    }

    /** The file's contents; null when the archive has no file of that name. */
    fun data(name: String): ByteArray? {
        val entry = entries[name] ?: return null
        if (entry.size == 0xFFFF_FFFFL || entry.compressedSize == 0xFFFF_FFFFL) throw ZipException.Unsupported("ZIP64")
        val header = entry.headerOffset
        if (header + 30 > bytes.size || u32(header) != 0x0403_4B50L) throw ZipException.Corrupt(name)
        val start = header + 30 + u16(header + 26) + u16(header + 28)
        val compressedSize = entry.compressedSize.toInt()
        if (start + compressedSize > bytes.size) throw ZipException.Corrupt(name)

        return when (entry.method) {
            0 -> bytes.copyOfRange(start, start + compressedSize)
            8 -> {
                if (entry.size == 0L) return ByteArray(0)
                // Raw DEFLATE (RFC 1951), the ZIP entry format.
                val output = try {
                    Buffer().write(bytes, start, compressedSize).inflate(Inflater(true)).buffer().use { it.readByteArray() }
                } catch (_: okio.IOException) {
                    throw ZipException.Corrupt(name)
                }
                if (output.size.toLong() != entry.size) throw ZipException.Corrupt(name)
                output
            }
            else -> throw ZipException.Unsupported("compression method ${entry.method}")
        }
    }

    private fun u16(offset: Int): Int = (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun u32(offset: Int): Long = u16(offset).toLong() or (u16(offset + 2).toLong() shl 16)
}
