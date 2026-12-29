package com.parkpilot.umbra.data.smb

import java.io.Closeable
import java.io.EOFException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Positioned read. Must allow concurrent calls. Returns the byte count, or -1 at the end. */
internal fun interface PositionedReader {
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

/**
 * Turns positioned reads into a fast sequential stream by keeping several requests in flight.
 *
 * One blocking request at a time leaves the network idle for a round trip between requests.
 * Here the next chunks are already on their way while ExoPlayer consumes the current one.
 *
 * Reading starts with one small chunk, then grows in size and depth. Right after a seek ExoPlayer
 * often needs only a few kilobytes (an MKV header or cue index) before it jumps elsewhere, so
 * this keeps scrubbing quick and wastes little bandwidth.
 *
 * [read] and [close] must be called from one thread.
 */
internal class ReadAheadReader(
    private val source: PositionedReader,
    start: Long,
    private val end: Long,
    private val executor: ExecutorService,
    initialChunkSize: Int = 128 * 1024,
    private val maxChunkSize: Int = SmbSessionManager.MAX_READ_SIZE,
    private val maxDepth: Int = 4,
) : Closeable {

    private class Chunk(val buffer: ByteArray, val size: Int, val pending: Future<*>) {
        var consumed = 0
    }

    private val chunks = ArrayDeque<Chunk>()
    private val spareBuffers = ArrayDeque<ByteArray>()
    private var nextOffset = start
    private var chunkSize = initialChunkSize
    private var depth = 1

    @Volatile
    private var closed = false

    /** Blocks until at least one byte is available. Returns -1 once [end] is reached. */
    fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        fill()
        val chunk = chunks.firstOrNull() ?: return -1
        try {
            chunk.pending.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }

        val count = minOf(length, chunk.size - chunk.consumed)
        System.arraycopy(chunk.buffer, chunk.consumed, target, offset, count)
        chunk.consumed += count

        if (chunk.consumed == chunk.size) {
            chunks.removeFirst()
            if (chunk.buffer.size == maxChunkSize) spareBuffers.addLast(chunk.buffer)
            if (depth < maxDepth) depth++
            fill()
        }
        return count
    }

    private fun fill() {
        while (chunks.size < depth && nextOffset < end) {
            val size = minOf(chunkSize.toLong(), end - nextOffset).toInt()
            val buffer = if (chunkSize == maxChunkSize) {
                spareBuffers.removeFirstOrNull() ?: ByteArray(maxChunkSize)
            } else {
                ByteArray(size)
            }
            val position = nextOffset
            val pending = executor.submit { readFully(position, buffer, size) }
            chunks.addLast(Chunk(buffer, size, pending))
            nextOffset += size
            chunkSize = minOf(chunkSize * 2, maxChunkSize)
        }
    }

    private fun readFully(position: Long, buffer: ByteArray, size: Int) {
        var done = 0
        // Servers may return less than requested.
        while (done < size && !closed) {
            val count = source.read(position + done, buffer, done, size - done)
            if (count <= 0) throw EOFException("File ended at ${position + done}, expected $end")
            done += count
        }
    }

    /** Doesn't wait for requests in flight. Their results are dropped. */
    override fun close() {
        closed = true
        // No interrupt: the connection is shared, and a running request finishes in milliseconds.
        chunks.forEach { it.pending.cancel(false) }
        chunks.clear()
        spareBuffers.clear()
    }
}

/** Grows on demand, so requests stuck on a dead connection can't hold up a new one. */
internal fun newSmbExecutor(): ExecutorService {
    val count = AtomicInteger()
    return ThreadPoolExecutor(0, Int.MAX_VALUE, 30, TimeUnit.SECONDS, SynchronousQueue()) { task ->
        Thread(task, "smb-read-${count.incrementAndGet()}").apply { isDaemon = true }
    }
}
