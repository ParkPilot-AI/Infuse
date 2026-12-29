package com.parkpilot.umbra.domain.model

/** One saved SMB share. A null [username] means guest access. */
data class SmbServer(
    val id: String,
    val host: String,
    val share: String,
    val username: String? = null,
    val password: String = "",
    val domain: String = "",
    val port: Int = 445,
) {
    // Keeps the password out of logs and crash reports.
    override fun toString() = "SmbServer(id=$id, host=$host, port=$port, share=$share, guest=${username == null})"
}
