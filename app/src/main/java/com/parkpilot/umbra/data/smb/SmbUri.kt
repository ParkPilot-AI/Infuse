package com.parkpilot.umbra.data.smb

import android.net.Uri

/**
 * `smb://<server id>/<path inside the share>`.
 *
 * The URI holds a server id and never a host or password, because ExoPlayer logs URIs and
 * puts them in error messages.
 */
object SmbUri {
    const val SCHEME = "smb"

    fun build(serverId: String, path: String): Uri =
        Uri.Builder().scheme(SCHEME).authority(serverId).apply {
            // appendPath escapes '#', '?' and '%', which are all legal in file names.
            path.split('/').filter(String::isNotEmpty).forEach(::appendPath)
        }.build()

    fun serverId(uri: Uri): String = requireNotNull(uri.authority) { "No server id in SMB URI" }

    fun path(uri: Uri): String = uri.pathSegments.joinToString("/")
}

internal fun String.toSmbPath(): String = trim('/').replace('/', '\\')
