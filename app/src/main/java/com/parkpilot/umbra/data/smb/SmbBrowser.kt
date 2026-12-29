package com.parkpilot.umbra.data.smb

import com.hierynomus.msfscc.FileAttributes
import com.parkpilot.umbra.domain.model.MediaEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Lists folders and videos. Sorting options, caching and subtitle matching come in phase 2. */
class SmbBrowser @Inject constructor(private val sessions: SmbSessionManager) {

    suspend fun list(serverId: String, path: String): List<MediaEntry> = withContext(Dispatchers.IO) {
        sessions.withShare(serverId) { share -> share.list(path.toSmbPath()) }
            .filterNot { it.fileName.startsWith(".") || it.fileAttributes.has(FileAttributes.FILE_ATTRIBUTE_HIDDEN) }
            .map {
                MediaEntry(
                    name = it.fileName,
                    path = if (path.isEmpty()) it.fileName else "$path/${it.fileName}",
                    isFolder = it.fileAttributes.has(FileAttributes.FILE_ATTRIBUTE_DIRECTORY),
                    sizeBytes = it.endOfFile,
                    modifiedAtMs = it.lastWriteTime.toEpochMillis(),
                )
            }
            .filter { it.isFolder || it.name.substringAfterLast('.', "").lowercase() in VIDEO_EXTENSIONS }
            .sortedWith(compareByDescending<MediaEntry> { it.isFolder }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    private fun Long.has(attribute: FileAttributes) = this and attribute.value != 0L

    private companion object {
        val VIDEO_EXTENSIONS = setOf(
            "mkv", "mp4", "m4v", "mov", "webm", "ts", "m2ts", "mts", "avi", "mpg", "mpeg", "vob", "flv", "3gp",
        )
    }
}
