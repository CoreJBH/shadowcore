package com.corejbh.shadowcore.miner

import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.CRC32

/**
 * The 1 Hz snapshot channel between the `:miner` process and the UI.
 *
 * Layout (little endian, 4 KB page):
 *
 * ```
 * magic(4) | version(2) | seq(4) | len(2) | crc32(4) | json[2048] | padding
 *   0         4           6         10       12         16
 * ```
 *
 * The writer raises seq to an odd number, writes the payload, publishes len and
 * crc, then makes seq even again. A reader takes an even seq, copies the payload
 * and accepts the copy only when the CRC32 matches *and* seq did not change.
 *
 * Both nets are needed on this hardware. arm64 does not order a `MappedByteBuffer`
 * `put*` against another process's `get*` the way the JMM orders volatile fields,
 * so a reader can observe a half-updated payload next to the new length; the CRC
 * rejects that copy and the loop retries on the next sample. The C++ side has the
 * matching rule in `publish()` (release fence before the even seq).
 *
 * Freshness is the `ts` field inside the JSON, not the file's mtime: the writer
 * only touches mapped pages, and `file.lastModified()` is not reliably bumped by
 * an mmap write.
 */
object SnapshotFormat {
    const val PAGE_SIZE = 4096
    const val MAGIC = 0x53435331 // "SCS1"
    const val VERSION = 2
    const val HEADER_SIZE = 16
    const val MAX_JSON = 2048

    const val OFFSET_MAGIC = 0
    const val OFFSET_VERSION = 4
    const val OFFSET_SEQ = 6
    const val OFFSET_LENGTH = 10
    const val OFFSET_CRC = 12

    /** How many times the reader retries a copy before giving up for this second. */
    const val READ_ATTEMPTS = 8

    fun crc32(bytes: ByteArray, length: Int): Int {
        val crc = CRC32()
        crc.update(bytes, 0, length)
        return crc.value.toInt()
    }

    /**
     * Longest prefix of [bytes] that fits [max] without splitting a UTF-8
     * sequence: cutting mid-character would make the JSON invalid and the UI
     * would keep an older sample for no visible reason.
     */
    fun utf8Prefix(bytes: ByteArray, max: Int): Int {
        if (bytes.size <= max) return bytes.size
        var length = max.coerceIn(0, bytes.size)
        while (length > 0 && (bytes[length].toInt() and 0xC0) == 0x80) {
            length--
        }
        return length
    }

    /** The service's `ts` (epoch ms), or null when the JSON has no usable one. */
    fun tsOf(json: String): Long? {
        val ts = runCatching { JSONObject(json).optLong("ts", 0L) }.getOrNull() ?: return null
        return ts.takeIf { it > 0L }
    }

    /**
     * Age of a snapshot in milliseconds, from its own `ts`. A clock that moved
     * backwards yields 0 rather than a negative age; a missing or non-positive
     * `ts` yields null, which the UI reads as "unknown", never as "fresh".
     */
    fun ageMillisOf(json: String, now: Long): Long? {
        val ts = tsOf(json) ?: return null
        return (now - ts).coerceAtLeast(0L)
    }
}

class SnapshotWriter(file: File) : AutoCloseable {

    private val raf: RandomAccessFile
    private val channel: FileChannel
    private val buffer: MappedByteBuffer
    private var closed = false

    init {
        file.parentFile?.mkdirs()
        raf = RandomAccessFile(file, "rw")
        if (raf.length() < SnapshotFormat.PAGE_SIZE) raf.setLength(SnapshotFormat.PAGE_SIZE.toLong())
        channel = raf.channel
        buffer = channel.map(FileChannel.MapMode.READ_WRITE, 0, SnapshotFormat.PAGE_SIZE.toLong())
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(SnapshotFormat.OFFSET_MAGIC, SnapshotFormat.MAGIC)
        buffer.putShort(SnapshotFormat.OFFSET_VERSION, SnapshotFormat.VERSION.toShort())
        buffer.putInt(SnapshotFormat.OFFSET_SEQ, 0)
        buffer.putShort(SnapshotFormat.OFFSET_LENGTH, 0)
        buffer.putInt(SnapshotFormat.OFFSET_CRC, 0)
    }

    /** Publishes one snapshot. Returns false when the writer is closed or empty. */
    @Synchronized
    fun write(json: String): Boolean {
        if (closed) return false
        val bytes = json.toByteArray(Charsets.UTF_8)
        val length = SnapshotFormat.utf8Prefix(bytes, SnapshotFormat.MAX_JSON)
        if (length <= 0) return false

        val crc = SnapshotFormat.crc32(bytes, length)
        val previous = buffer.getInt(SnapshotFormat.OFFSET_SEQ)
        // Only this class writes, so previous is even; the guard keeps a wrecked
        // file (odd seq) from staying odd for ever.
        val writing = if (previous % 2 == 0) previous + 1 else previous

        buffer.putInt(SnapshotFormat.OFFSET_SEQ, writing)
        buffer.position(SnapshotFormat.HEADER_SIZE)
        buffer.put(bytes, 0, length)
        buffer.putShort(SnapshotFormat.OFFSET_LENGTH, length.toShort())
        buffer.putInt(SnapshotFormat.OFFSET_CRC, crc)
        buffer.putInt(SnapshotFormat.OFFSET_SEQ, writing + 1)
        return true
    }

    override fun close() {
        closed = true
        runCatching { channel.close() }
        runCatching { raf.close() }
    }
}

object SnapshotReader {

    fun read(file: File): String? {
        if (!file.isFile || file.length() < SnapshotFormat.PAGE_SIZE) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val buffer = raf.channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    0,
                    SnapshotFormat.PAGE_SIZE.toLong(),
                )
                buffer.order(ByteOrder.LITTLE_ENDIAN)
                if (buffer.getInt(SnapshotFormat.OFFSET_MAGIC) != SnapshotFormat.MAGIC) return@use null
                if (buffer.getShort(SnapshotFormat.OFFSET_VERSION) != SnapshotFormat.VERSION.toShort()) {
                    return@use null
                }

                repeat(SnapshotFormat.READ_ATTEMPTS) {
                    val before = buffer.getInt(SnapshotFormat.OFFSET_SEQ)
                    if (before % 2 != 0) return@repeat
                    val length = buffer.getShort(SnapshotFormat.OFFSET_LENGTH).toInt()
                    if (length <= 0 || length > SnapshotFormat.MAX_JSON) return@repeat
                    val expected = buffer.getInt(SnapshotFormat.OFFSET_CRC)
                    val bytes = ByteArray(length)
                    for (i in 0 until length) {
                        bytes[i] = buffer.get(SnapshotFormat.HEADER_SIZE + i)
                    }
                    // A torn copy fails here even when the seq happens to read
                    // even on both sides; the payload checksum is what catches it.
                    if (SnapshotFormat.crc32(bytes, length) != expected) return@repeat
                    if (buffer.getInt(SnapshotFormat.OFFSET_SEQ) != before) return@repeat
                    return@use String(bytes, Charsets.UTF_8)
                }
                null
            }
        }.getOrNull()
    }

    /** Milliseconds since the engine wrote [json], or null when it did not say. */
    fun ageMillis(json: String, now: Long = System.currentTimeMillis()): Long? =
        SnapshotFormat.ageMillisOf(json, now)

    /** Milliseconds since the engine last wrote, or null when there is no usable file. */
    fun ageMillis(file: File, now: Long = System.currentTimeMillis()): Long? {
        val json = read(file) ?: return null
        return SnapshotFormat.ageMillisOf(json, now)
    }
}
