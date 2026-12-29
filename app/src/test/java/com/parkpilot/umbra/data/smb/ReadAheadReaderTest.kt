package com.parkpilot.umbra.data.smb

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class ReadAheadReaderTest {
    private val executor = newSmbExecutor()
    private val data = Random(1).nextBytes(100_003)

    @After
    fun tearDown() {
        executor.shutdownNow()
    }

    private fun reader(start: Long = 0, end: Long = data.size.toLong(), source: PositionedReader = fake()) =
        ReadAheadReader(source, start, end, executor, initialChunkSize = 64, maxChunkSize = 1024, maxDepth = 4)

    /** Returns at most [limit] bytes per call, as a server is allowed to. */
    private fun fake(limit: Int = Int.MAX_VALUE) = PositionedReader { position, buffer, offset, length ->
        if (position >= data.size) return@PositionedReader -1
        val count = minOf(length, limit, data.size - position.toInt())
        data.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        count
    }

    private fun ReadAheadReader.drain(step: Int = 777): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(step)
        while (true) {
            val count = read(buffer, 0, step)
            if (count == -1) return out.toByteArray()
            out.write(buffer, 0, count)
        }
    }

    @Test
    fun readsWholeFileInOrder() = assertArrayEquals(data, reader().drain())

    @Test
    fun honoursStartAndEnd() =
        assertArrayEquals(data.copyOfRange(5_001, 60_002), reader(5_001, 60_002).drain())

    @Test
    fun completesShortServerReads() = assertArrayEquals(data, reader(source = fake(limit = 13)).drain())

    @Test
    fun emptyRangeEndsAtOnce() = assertEquals(-1, reader(10, 10).read(ByteArray(8), 0, 8))

    @Test
    fun startsWithOneSmallRequest() {
        val requests = Collections.synchronizedList(mutableListOf<Int>())
        val inner = fake()
        val reader = reader(source = { position, buffer, offset, length ->
            requests += length
            inner.read(position, buffer, offset, length)
        })
        reader.read(ByteArray(10), 0, 10)
        assertEquals(listOf(64), requests.toList())
    }

    @Test
    fun runsRequestsInParallel() {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val inner = fake()
        reader(source = { position, buffer, offset, length ->
            peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
            Thread.sleep(2)
            inner.read(position, buffer, offset, length).also { active.decrementAndGet() }
        }).drain()
        assertTrue("peak was ${peak.get()}", peak.get() in 2..4)
    }

    @Test
    fun passesSourceErrorsOn() {
        val reader = reader(source = { _, _, _, _ -> throw IOException("gone") })
        assertEquals("gone", assertThrows(IOException::class.java) { reader.read(ByteArray(1), 0, 1) }.message)
    }

    @Test
    fun failsWhenFileIsShorterThanExpected() {
        assertThrows(EOFException::class.java) { reader(end = data.size + 500L).drain() }
    }

    @Test
    fun closeDoesNotWaitForStuckRequest() {
        val stuck = CountDownLatch(1)
        val reader = reader(source = { _, _, _, _ -> stuck.await(); -1 })
        val waiting = Thread { runCatching { reader.read(ByteArray(1), 0, 1) } }.apply { start() }
        Thread.sleep(50)
        waiting.interrupt() // this is how ExoPlayer cancels a load
        waiting.join(2_000)
        assertTrue("read() ignored the interrupt", !waiting.isAlive)
        reader.close()
        stuck.countDown()
    }
}
