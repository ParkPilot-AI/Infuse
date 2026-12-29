package com.parkpilot.umbra.domain.model

/** A folder or video on a share. [path] is relative to the share root and uses '/'. */
data class MediaEntry(
    val name: String,
    val path: String,
    val isFolder: Boolean,
    val sizeBytes: Long,
    val modifiedAtMs: Long,
)
