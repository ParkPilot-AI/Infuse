package com.parkpilot.umbra.data.smb

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.fileinformation.FileStandardInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import com.parkpilot.umbra.di.SmbExecutor
import java.util.EnumSet
import java.util.concurrent.ExecutorService
import javax.inject.Inject

/**
 * Streams a file from an SMB2/SMB3 share into ExoPlayer.
 *
 * SMB reads carry an absolute file offset, so opening at `DataSpec.position` works like an HTTP
 * `Range` request and nothing before that position is transferred. ExoPlayer seeks by closing this
 * source and opening it again at a new position. That costs one file open and one size query,
 * because [SmbSessionManager] keeps the login alive.
 *
 * If the connection drops mid-stream, the read fails and the connection is discarded. ExoPlayer's
 * load retry then reopens at the byte it had reached.
 */
class SmbDataSource internal constructor(
    private val sessions: SmbSessionManager,
    private val executor: ExecutorService,
) : BaseDataSource(/* isNetwork = */ true) {

    private class OpenFile(val share: DiskShare, val file: File, val size: Long)

    private var uri: Uri? = null
    private var openFile: OpenFile? = null
    private var reader: ReadAheadReader? = null
    private var transferStarted = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)

        val opened = try {
            sessions.withShare(SmbUri.serverId(dataSpec.uri)) { share ->
                openOn(share, SmbUri.path(dataSpec.uri).toSmbPath())
            }
        } catch (e: Exception) {
            throw e.toPlaybackIOException()
        }
        openFile = opened

        if (dataSpec.position > opened.size) {
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        val available = opened.size - dataSpec.position
        val length = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            available
        } else {
            minOf(dataSpec.length, available)
        }

        reader = ReadAheadReader(
            source = { position, buffer, offset, count -> opened.file.read(buffer, position, offset, count) },
            start = dataSpec.position,
            end = dataSpec.position + length,
            executor = executor,
        )
        transferStarted = true
        transferStarted(dataSpec)
        return length
    }

    private fun openOn(share: DiskShare, path: String): OpenFile {
        val file = share.openFile(
            path,
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null,
        )
        try {
            val size = file.getFileInformation(FileStandardInformation::class.java).endOfFile
            return OpenFile(share, file, size)
        } catch (e: Exception) {
            closeLater(file)
            throw e
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val count = try {
            checkNotNull(reader) { "read() before open()" }.read(buffer, offset, length)
        } catch (e: Exception) {
            // Being interrupted is how ExoPlayer cancels a load. The connection is still fine.
            if (!e.isInterruption && !e.isServerAnswer) {
                openFile?.let { opened -> uri?.let { sessions.invalidate(SmbUri.serverId(it), opened.share) } }
            }
            throw e.toPlaybackIOException()
        }
        if (count == -1) return C.RESULT_END_OF_INPUT
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        reader?.close()
        reader = null
        openFile?.let { closeLater(it.file) }
        openFile = null
        uri = null
        if (transferStarted) {
            transferStarted = false
            transferEnded()
        }
    }

    /** Closing a handle takes a round trip, and a seek shouldn't wait for it. */
    private fun closeLater(file: File) {
        executor.execute { runCatching { file.close() } }
    }

    class Factory @Inject constructor(
        private val sessions: SmbSessionManager,
        @param:SmbExecutor private val executor: ExecutorService,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = SmbDataSource(sessions, executor)
    }
}
