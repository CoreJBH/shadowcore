package com.corejbh.shadowcore.miner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import java.nio.ByteOrder

class SnapshotFileTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun file(name: String = "miner/snapshot.bin") =
        temp.newFolder("miner").let { dir -> java.io.File(dir, name.substringAfterLast('/')) }

    private fun json(ts: Long, state: String = "MINING") =
        """{"state":"$state","ts":$ts,"hashrateHs":412.3,"accepted":3}"""

    @Test
    fun roundTrip() {
        val file = file()
        SnapshotWriter(file).use { writer ->
            assertTrue(writer.write(json(1_000)))
            assertEquals(json(1_000), SnapshotReader.read(file))
        }
    }

    @Test
    fun theSecondWriteReplacesTheFirstAndStaysReadable() {
        val file = file()
        SnapshotWriter(file).use { writer ->
            repeat(50) { index ->
                assertTrue(writer.write(json(1_000L + index, state = if (index % 2 == 0) "MINING" else "CONNECTING")))
                assertEquals(json(1_000L + index, state = if (index % 2 == 0) "MINING" else "CONNECTING"), SnapshotReader.read(file))
            }
        }
        // The sequence counter is even (quiet) and monotonic after the last write.
        RandomAccessFile(file, "r").use { raf ->
            val buffer = raf.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, 16)
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0, buffer.getInt(SnapshotFormat.OFFSET_SEQ) % 2)
            assertEquals(100, buffer.getInt(SnapshotFormat.OFFSET_SEQ))
        }
    }

    @Test
    fun anEmptyFileIsNotASnapshot() {
        val file = file()
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(4))
        assertNull(SnapshotReader.read(file))
        assertNull(SnapshotReader.ageMillis(file))
        assertNull(SnapshotReader.read(java.io.File(temp.root, "missing.bin")))
    }

    @Test
    fun aTornOrCorruptedPayloadIsRejected() {
        val file = file()
        SnapshotWriter(file).use { it.write(json(1_000)) }
        assertTrue(SnapshotReader.read(file) != null)

        // Flip one payload byte without touching the CRC: exactly the copy a
        // reader can observe when the writer is mid-update on arm64.
        RandomAccessFile(file, "rw").use { raf ->
            val buffer = raf.channel.map(java.nio.channels.FileChannel.MapMode.READ_WRITE, 0, SnapshotFormat.PAGE_SIZE.toLong())
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            val length = buffer.getShort(SnapshotFormat.OFFSET_LENGTH).toInt()
            assertTrue(length > 10)
            val offset = SnapshotFormat.HEADER_SIZE + length - 2
            buffer.put(offset, (buffer.get(offset).toInt() xor 0x01).toByte())
        }
        assertNull(SnapshotReader.read(file))
        assertNull("no usable json means no age", SnapshotReader.ageMillis(file))
    }

    @Test
    fun anOddSequenceIsNeverAccepted() {
        val file = file()
        SnapshotWriter(file).use { it.write(json(1_000)) }
        RandomAccessFile(file, "rw").use { raf ->
            val buffer = raf.channel.map(java.nio.channels.FileChannel.MapMode.READ_WRITE, 0, SnapshotFormat.PAGE_SIZE.toLong())
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(SnapshotFormat.OFFSET_SEQ, buffer.getInt(SnapshotFormat.OFFSET_SEQ) + 1)
        }
        assertNull(SnapshotReader.read(file))
    }

    @Test
    fun aForeignOrOldLayoutIsIgnored() {
        val file = file()
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(SnapshotFormat.PAGE_SIZE.toLong())
            val buffer = raf.channel.map(java.nio.channels.FileChannel.MapMode.READ_WRITE, 0, SnapshotFormat.PAGE_SIZE.toLong())
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(SnapshotFormat.OFFSET_MAGIC, 0x12345678)
            buffer.putShort(SnapshotFormat.OFFSET_VERSION, 1)
        }
        assertNull(SnapshotReader.read(file))

        RandomAccessFile(file, "rw").use { raf ->
            val buffer = raf.channel.map(java.nio.channels.FileChannel.MapMode.READ_WRITE, 0, SnapshotFormat.PAGE_SIZE.toLong())
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(SnapshotFormat.OFFSET_MAGIC, SnapshotFormat.MAGIC)
            buffer.putShort(SnapshotFormat.OFFSET_VERSION, 1)
        }
        assertNull("version 1 had no CRC and must not be trusted", SnapshotReader.read(file))
    }

    @Test
    fun aClosedWriterStopsWriting() {
        val file = file()
        val writer = SnapshotWriter(file)
        writer.close()
        assertFalse(writer.write(json(1_000)))
    }

    @Test
    fun anOverlongJsonIsCutOnACharacterBoundary() {
        val file = file()
        // Multi-byte characters, so a naive byte cut would split one.
        val payload = "x".repeat(SnapshotFormat.MAX_JSON - 1) + "\u00e9\u00e9\u00e9"
        SnapshotWriter(file).use { it.write(payload) }
        val read = SnapshotReader.read(file)!!
        assertEquals(SnapshotFormat.MAX_JSON - 1, read.length)
        assertEquals(payload.substring(0, SnapshotFormat.MAX_JSON - 1), read)
    }

    @Test
    fun ageComesFromTsNotFromTheFilesMtime() {
        val file = file()
        val now = System.currentTimeMillis()
        SnapshotWriter(file).use { it.write(json(now - 5_000)) }
        // An mmap write does not reliably bump mtime; pretend the file is ancient.
        file.setLastModified(now - 86_400_000)

        val age = SnapshotReader.ageMillis(file)!!
        assertTrue("age should follow ts ($age ms)", age in 5_000..5_500)
        assertEquals(5_000L, SnapshotReader.ageMillis(json(now - 5_000), now))
    }

    @Test
    fun aMissingOrSillyTsMeansUnknownAge() {
        val now = System.currentTimeMillis()
        assertNull(SnapshotFormat.ageMillisOf("""{"state":"MINING"}""", now))
        assertNull(SnapshotFormat.ageMillisOf("""{"state":"MINING","ts":0}""", now))
        assertNull(SnapshotFormat.ageMillisOf("""{"state":"MINING","ts":-5}""", now))
        assertNull(SnapshotFormat.ageMillisOf("not json", now))
        // A clock that stepped backwards reports zero, never a negative age.
        assertEquals(0L, SnapshotFormat.ageMillisOf(json(now + 30_000), now))
    }

    @Test
    fun theCrcCoversThePayloadTheWriterCounts() {
        val bytes = """{"ts":1}""".toByteArray()
        assertEquals(SnapshotFormat.crc32(bytes, bytes.size), SnapshotFormat.crc32(bytes.copyOf(), bytes.size))
        assertTrue(SnapshotFormat.crc32(bytes, bytes.size) != SnapshotFormat.crc32(bytes, bytes.size - 1))
    }
}
