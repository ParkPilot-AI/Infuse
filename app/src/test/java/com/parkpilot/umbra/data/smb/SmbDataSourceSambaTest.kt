package com.parkpilot.umbra.data.smb

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.parkpilot.umbra.data.repository.InMemorySmbServerRepository
import com.parkpilot.umbra.domain.model.SmbServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.random.Random

/** Runs against the real Samba server from ci/start-samba.sh. Skipped when that isn't running. */
@RunWith(AndroidJUnit4::class)
class SmbDataSourceSambaTest {
    private val executor = newSmbExecutor()
    private val servers = InMemorySmbServerRepository()
    private val sessions = SmbSessionManager(servers)
    private lateinit var local: File

    @Before
    fun setUp() {
        val dir = System.getenv("SMB_TEST_DIR")
        assumeTrue("SMB_TEST_DIR not set", dir != null)
        local = File(dir!!, FILE)
        val login = SmbServer("media", "127.0.0.1", "media", "smbtest", "smbtest")
        runBlocking {
            servers.save(login)
            servers.save(login.copy(id = "encrypted", share = "encrypted"))
            servers.save(login.copy(id = "wrong", password = "nope"))
            servers.save(SmbServer("guest", "127.0.0.1", "public"))
        }
    }

    @After
    fun tearDown() {
        executor.shutdownNow()
    }

    private fun source() = SmbDataSource.Factory(sessions, executor).createDataSource()

    private fun spec(server: String, position: Long = 0, length: Long = C.LENGTH_UNSET.toLong(), path: String = FILE) =
        DataSpec(SmbUri.build(server, path), position, length)

    private fun readRange(server: String, position: Long, length: Int): ByteArray {
        val source = source()
        try {
            assertEquals(length.toLong(), source.open(spec(server, position, length.toLong())))
            val result = ByteArray(length)
            var done = 0
            while (done < length) done += source.read(result, done, length - done).also { check(it > 0) }
            assertEquals(C.RESULT_END_OF_INPUT, source.read(ByteArray(1), 0, 1))
            return result
        } finally {
            source.close()
        }
    }

    private fun localRange(position: Long, length: Int) = ByteArray(length).also { bytes ->
        RandomAccessFile(local, "r").use { it.seek(position); it.readFully(bytes) }
    }

    private fun sha256(read: (ByteArray) -> Int): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = read(buffer)
            if (count == -1) return digest.digest().joinToString("") { "%02x".format(it) }
            digest.update(buffer, 0, count)
        }
    }

    @Test
    fun streamsWholeFileIntact() {
        for (server in listOf("media", "guest", "encrypted")) {
            val source = source()
            val started = System.nanoTime()
            assertEquals(local.length(), source.open(spec(server)))
            val remote = sha256 { source.read(it, 0, it.size) }
            val seconds = (System.nanoTime() - started) / 1e9
            source.close()
            println("SMB $server: %.0f MB/s including SHA-256".format(local.length() / 1e6 / seconds))
            assertEquals(server, local.inputStream().use { input -> sha256(input::read) }, remote)
        }
    }

    @Test
    fun randomSeeksReturnTheRightBytes() {
        val random = Random(7)
        val times = List(200) {
            val length = random.nextInt(1, 300_000)
            val position = random.nextLong(local.length() - length)
            val started = System.nanoTime()
            val remote = readRange("media", position, length)
            val ms = (System.nanoTime() - started) / 1e6
            assertArrayEquals("at $position", localRange(position, length), remote)
            ms
        }.sorted()
        println("SMB seek + read up to 300 KB: median %.1f ms, p95 %.1f ms".format(times[100], times[190]))
    }

    @Test
    fun openAtEndGivesNoBytesAndPastEndFails() {
        val source = source()
        assertEquals(0, source.open(spec("media", local.length())))
        assertEquals(C.RESULT_END_OF_INPUT, source.read(ByteArray(1), 0, 1))
        source.close()

        val error = assertThrows(DataSourceException::class.java) { source.open(spec("media", local.length() + 1)) }
        assertEquals(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE, error.reason)
        source.close()
    }

    @Test
    fun handlesAwkwardFileNames() {
        val source = source()
        val name = "Folder with ünïcode/100% #1 what & why.mkv"
        assertEquals(5, source.open(spec("media", path = name)))
        source.close()
    }

    @Test
    fun reportsMissingFileAndWrongPassword() {
        val missing = assertThrows(DataSourceException::class.java) { source().open(spec("media", path = "nope.mkv")) }
        assertEquals(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, missing.reason)
        val denied = assertThrows(DataSourceException::class.java) { source().open(spec("wrong")) }
        assertEquals(PlaybackException.ERROR_CODE_IO_NO_PERMISSION, denied.reason)
    }

    @Test
    fun reconnectsAfterConnectionLoss() {
        readRange("media", 0, 1000)
        sessions.withShare("media") { it.treeConnect.session.connection }.close(true)
        assertArrayEquals(localRange(5_000, 1000), readRange("media", 5_000, 1000))
    }

    @Test
    fun listsOnlyFoldersAndVideos() {
        val names = runBlocking { SmbBrowser(sessions).list("media", "") }.map { it.name }
        assertEquals(listOf("Folder with ünïcode", "sample.mkv"), names)
    }

    private companion object {
        const val FILE = "blob.bin"
    }
}
