package com.corejbh.shadowcore.miner

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * The 1 Hz snapshot channel between the `:miner` process and the UI.
 *
 * Layout (little endian, 4 KB page):
 *   magic(4) | version(2) | seq(4) | len(2) | json[512] | padding
 *
 * The writer increments seq to an odd number, writes the payload, then makes it
 * even again; a reader that sees an odd seq, or a seq that changed under it,
 * retries. No binder round trip, and the last value survives the writer's death
 * so the UI can tell "the engine stopped" from "the engine never reported".
 */
object SnapshotFormat {
    const val PAGE_SIZE = 4096
    const val MAGIC = 0x53435331 // "SCS1"
    const val VERSION = 1
    const val HEADER_SIZE = 12
    const val MAX_JSON = 2048
}

class SnapshotWriter(file: File) : AutoCloseable {

    private val raf: RandomAccessFile
    private val channel: FileChannel
    private val buffer: MappedByteBuffer

    init {
        file.parentFile?.mkdirs()
        raf = RandomAccessFile(file, "rw")
        if (raf.length() < SnapshotFormat.PAGE_SIZE) raf.setLength(SnapshotFormat.PAGE_SIZE.toLong())
        channel = raf.channel
        buffer = channel.map(FileChannel.MapMode.READ_WRITE, 0, SnapshotFormat.PAGE_SIZE.toLong())
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(0, SnapshotFormat.MAGIC)
        buffer.putShort(4, SnapshotFormat.VERSION.toShort())
        buffer.putInt(6, 0)
        buffer.putShort(10, 0)
    }

    fun write(json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        val length = minOf(bytes.size, SnapshotFormat.MAX_JSON)
        val previous = buffer.getInt(6)
        val writing = previous + 1
        buffer.putInt(6, writing)
        buffer.position(SnapshotFormat.HEADER_SIZE)
        buffer.put(bytes, 0, length)
        buffer.putShort(10, length.toShort())
        buffer.putInt(6, writing + 1)
    }

    override fun close() {
        runCatching { channel.close() }
        runCatching { raf.close() }
    }
}

object SnapshotReader {

    fun read(file: File): String? {
        if (!file.isFile || file.length() < SnapshotFormat.PAGE_SIZE) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val channel = raf.channel
                val buffer = channel.map(FileChannel.MapMode.READ_ONLY, 0, SnapshotFormat.PAGE_SIZE.toLong())
                buffer.order(ByteOrder.LITTLE_ENDIAN)
                if (buffer.getInt(0) != SnapshotFormat.MAGIC) return@use null
                if (buffer.getShort(4) != SnapshotFormat.VERSION.toShort()) return@use null

                repeat(4) {
                    val before = buffer.getInt(6)
                    if (before % 2 != 0) return@repeat
                    val length = buffer.getShort(10).toInt()
                    if (length <= 0 || length > SnapshotFormat.MAX_JSON) return@repeat
                    val bytes = ByteArray(length)
                    for (i in 0 until length) {
                        bytes[i] = buffer.get(SnapshotFormat.HEADER_SIZE + i)
                    }
                    val after = buffer.getInt(6)
                    if (before == after && after % 2 == 0) {
                        return@use String(bytes, Charsets.UTF_8)
                    }
                }
                null
            }
        }.getOrNull()
    }

    /** Milliseconds since the engine last wrote, or null when there is no file. */
    fun ageMillis(file: File, now: Long = System.currentTimeMillis()): Long? {
        if (!file.isFile) return null
        return (now - file.lastModified()).coerceAtLeast(0)
    }
}
