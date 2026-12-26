package ca.traintimes.shared.schedule

import okio.Buffer
import okio.FileHandle
import okio.ForwardingSource
import okio.Inflater
import okio.Source
import okio.buffer
import okio.inflate
import okio.use

/**
 * Reads the files in a ZIP archive: the central directory, then each entry stored or deflated. Enough for the GO GTFS
 * download (TT-130); no ZIP64, encryption or split archives. An entry is read as a stream ([source]), so a phone never
 * holds a feed file whole: GO's unzipped stop_times.txt alone outgrew a 192 MB heap (TT-320).
 */
class ZipArchive private constructor(private val bytes: Bytes) {
    /** An archive in memory (tests). */
    constructor(bytes: ByteArray) : this(InMemory(bytes))

    /** An archive in a file, read where each entry lies; the caller closes [file] once it has read the entries. */
    constructor(file: FileHandle) : this(InFile(file))

    sealed class ZipException(message: String) : Exception(message) {
        class NotAZip : ZipException("not a zip")
        class Unsupported(what: String) : ZipException("unsupported: $what")
        class Corrupt(what: String) : ZipException("corrupt: $what")
    }

    private class Entry(val method: Int, val compressedSize: Long, val size: Long, val headerOffset: Long)

    /** Keyed by file name without its folder, so a feed zipped inside a folder reads the same. */
    private val entries: Map<String, Entry>

    init {
        // The end of central directory record: the last 22 bytes, before a comment of up to 64 KB.
        if (bytes.size < 22) throw ZipException.NotAZip()
        val tailStart = maxOf(0L, bytes.size - 22 - 0xFFFF)
        val tail = bytes.read(tailStart, (bytes.size - tailStart).toInt())
        var end = tail.size - 22
        while (end >= 0 && u32(tail, end) != 0x0605_4B50L) end -= 1
        if (end < 0) throw ZipException.NotAZip()

        // The central directory, from its start to the end record.
        val directoryStart = u32(tail, end + 16)
        val directoryEnd = tailStart + end
        if (directoryStart > directoryEnd) throw ZipException.Corrupt("central directory")
        val directory = bytes.read(directoryStart, (directoryEnd - directoryStart).toInt())
        var offset = 0
        val found = mutableMapOf<String, Entry>()
        repeat(u16(tail, end + 10)) {
            if (offset + 46 > directory.size || u32(directory, offset) != 0x0201_4B50L) {
                throw ZipException.Corrupt("central directory")
            }
            val nameLength = u16(directory, offset + 28)
            if (offset + 46 + nameLength > directory.size) throw ZipException.Corrupt("central directory")
            val path = directory.decodeToString(offset + 46, offset + 46 + nameLength)
            val name = path.split('/').lastOrNull { it.isNotEmpty() }
            if (!path.endsWith("/") && name != null) {
                found[name] = Entry(
                    method = u16(directory, offset + 10),
                    compressedSize = u32(directory, offset + 20),
                    size = u32(directory, offset + 24),
                    headerOffset = u32(directory, offset + 42),
                )
            }
            offset += 46 + nameLength + u16(directory, offset + 30) + u16(directory, offset + 32)
        }
        entries = found
    }

    /**
     * The file's contents as a stream, unzipped as it is read; null when the archive has no file of that name. The caller
     * closes it. Reading it throws [ZipException.Corrupt] when the entry's data is damaged or not its recorded size.
     */
    fun source(name: String): Source? {
        val entry = entries[name] ?: return null
        if (entry.size == 0xFFFF_FFFFL || entry.compressedSize == 0xFFFF_FFFFL) throw ZipException.Unsupported("ZIP64")
        if (entry.method != 0 && entry.method != 8) throw ZipException.Unsupported("compression method ${entry.method}")
        val headerOffset = entry.headerOffset
        if (headerOffset + 30 > bytes.size) throw ZipException.Corrupt(name)
        val header = bytes.read(headerOffset, 30)
        if (u32(header, 0) != 0x0403_4B50L) throw ZipException.Corrupt(name)
        val start = headerOffset + 30 + u16(header, 26) + u16(header, 28)
        if (start + entry.compressedSize > bytes.size) throw ZipException.Corrupt(name)

        val stored = bytes.source(start, entry.compressedSize)
        val body = when {
            entry.method == 0 -> stored
            entry.size == 0L -> {
                stored.close()
                Buffer()
            }
            // Raw DEFLATE (RFC 1951), the ZIP entry format.
            else -> stored.inflate(Inflater(true))
        }
        return Checked(body, entry.size, name)
    }

    /** The file's contents; null when the archive has no file of that name. */
    fun data(name: String): ByteArray? = source(name)?.buffer()?.use { it.readByteArray() }

    /** The archive's bytes, wherever they are. */
    private interface Bytes {
        val size: Long

        /** Exactly [count] bytes from [offset]. */
        fun read(offset: Long, count: Int): ByteArray

        /** [count] bytes from [offset], as a stream. */
        fun source(offset: Long, count: Long): Source
    }

    private class InMemory(private val bytes: ByteArray) : Bytes {
        override val size: Long get() = bytes.size.toLong()

        override fun read(offset: Long, count: Int): ByteArray {
            if (offset < 0 || offset + count > bytes.size) throw ZipException.Corrupt("archive")
            return bytes.copyOfRange(offset.toInt(), offset.toInt() + count)
        }

        override fun source(offset: Long, count: Long): Source = Buffer().write(bytes, offset.toInt(), count.toInt())
    }

    private class InFile(private val file: FileHandle) : Bytes {
        override val size: Long = file.size()

        override fun read(offset: Long, count: Int): ByteArray {
            val result = ByteArray(count)
            var done = 0
            while (done < count) {
                val read = file.read(offset + done, result, done, count - done)
                if (read <= 0) throw ZipException.Corrupt("archive")
                done += read
            }
            return result
        }

        override fun source(offset: Long, count: Long): Source = Limited(file.source(offset), count)
    }

    /** The first [remaining] bytes of [source]. */
    private class Limited(source: Source, private var remaining: Long) : ForwardingSource(source) {
        override fun read(sink: Buffer, byteCount: Long): Long {
            if (remaining == 0L) return -1
            val read = super.read(sink, minOf(byteCount, remaining))
            if (read > 0) remaining -= read
            return read
        }
    }

    /** An entry's data, which must come to [size] bytes; a damaged stream reads as [ZipException.Corrupt]. */
    private class Checked(source: Source, private val size: Long, private val name: String) : ForwardingSource(source) {
        private var count = 0L

        override fun read(sink: Buffer, byteCount: Long): Long {
            val read = try {
                super.read(sink, byteCount)
            } catch (_: okio.IOException) {
                throw ZipException.Corrupt(name)
            }
            if (read == -1L) {
                if (count != size) throw ZipException.Corrupt(name)
            } else {
                count += read
                if (count > size) throw ZipException.Corrupt(name)
            }
            return read
        }
    }

    private companion object {
        fun u16(bytes: ByteArray, offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

        fun u32(bytes: ByteArray, offset: Int): Long = u16(bytes, offset).toLong() or (u16(bytes, offset + 2).toLong() shl 16)
    }
}
