package com.parkpilot.umbra.data.smb

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSourceException
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException
import java.io.IOException
import java.io.InterruptedIOException

private val Throwable.causes: Sequence<Throwable>
    get() = generateSequence(this) { it.cause }.take(16)

internal val Throwable.ntStatus: NtStatus?
    get() = causes.filterIsInstance<SMBApiException>().firstOrNull()?.status

internal val Throwable.isInterruption: Boolean
    get() = causes.any { it is InterruptedException || it is InterruptedIOException }

/** True when the server answered and said no. The connection is healthy, so retrying is pointless. */
internal val Throwable.isServerAnswer: Boolean
    get() = when (ntStatus) {
        NtStatus.STATUS_OBJECT_NAME_NOT_FOUND,
        NtStatus.STATUS_OBJECT_PATH_NOT_FOUND,
        NtStatus.STATUS_ACCESS_DENIED,
        NtStatus.STATUS_SHARING_VIOLATION,
        NtStatus.STATUS_LOGON_FAILURE,
        NtStatus.STATUS_BAD_NETWORK_NAME,
        -> true
        else -> false
    }

/** Gives ExoPlayer an [IOException] with a useful error code. smbj also throws unchecked exceptions. */
internal fun Throwable.toPlaybackIOException(): IOException = when {
    this is DataSourceException -> this
    isInterruption -> InterruptedIOException("SMB operation cancelled").also { it.initCause(this) }
    else -> DataSourceException(
        this,
        when (ntStatus) {
            NtStatus.STATUS_OBJECT_NAME_NOT_FOUND,
            NtStatus.STATUS_OBJECT_PATH_NOT_FOUND,
            NtStatus.STATUS_BAD_NETWORK_NAME,
            -> PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
            NtStatus.STATUS_ACCESS_DENIED,
            NtStatus.STATUS_LOGON_FAILURE,
            -> PlaybackException.ERROR_CODE_IO_NO_PERMISSION
            else -> PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        },
    )
}
