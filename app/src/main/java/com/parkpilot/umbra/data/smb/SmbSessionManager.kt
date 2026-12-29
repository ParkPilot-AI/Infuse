package com.parkpilot.umbra.data.smb

import com.hierynomus.mserref.NtStatus
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.share.DiskShare
import com.parkpilot.umbra.domain.model.SmbServer
import com.parkpilot.umbra.domain.repository.SmbServerRepository
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps one authenticated share open per saved server.
 *
 * ExoPlayer opens a new DataSource for every seek. Connecting and logging in each time would add
 * several round trips plus the login, so a seek only pays for opening a file handle.
 *
 * All calls block. Never call them on the main thread.
 */
@Singleton
class SmbSessionManager @Inject constructor(
    private val servers: SmbServerRepository,
) {
    private class Live(val connection: Connection, val share: DiskShare) {
        val isUsable get() = connection.isConnected && share.isConnected
    }

    /** Also the lock for its server, so one unreachable server can't block the others. */
    private class Slot {
        var live: Live? = null
    }

    private val plainClient by lazy { newClient(encrypt = false) }
    private val encryptingClient by lazy { newClient(encrypt = true) }
    private val slots = ConcurrentHashMap<String, Slot>()

    /**
     * Runs [block] on the server's share. If a kept connection turns out to be dead (NAS slept,
     * cable pulled), reconnects and runs [block] once more.
     */
    fun <T> withShare(serverId: String, block: (DiskShare) -> T): T {
        val slot = slots.getOrPut(serverId) { Slot() }
        while (true) {
            var reused = true
            val live = synchronized(slot) {
                slot.live?.takeIf { it.isUsable } ?: connect(serverId).also {
                    reused = false
                    slot.live = it
                }
            }
            try {
                return block(live.share)
            } catch (e: Exception) {
                if (e.isInterruption || e.isServerAnswer) throw e
                drop(slot, live)
                if (!reused) throw e
            }
        }
    }

    /** Call when [share] failed mid-stream, so that the next open starts on a new connection. */
    fun invalidate(serverId: String, share: DiskShare) {
        val slot = slots[serverId] ?: return
        val live = synchronized(slot) { slot.live?.takeIf { it.share === share } } ?: return
        drop(slot, live)
    }

    private fun drop(slot: Slot, live: Live) {
        synchronized(slot) { if (slot.live === live) slot.live = null }
        runCatching { live.connection.close(true) }
    }

    private fun connect(serverId: String): Live {
        val server = runBlocking { servers.find(serverId) } ?: throw IOException("Unknown SMB server")
        return try {
            connect(server, plainClient)
        } catch (e: Exception) {
            // Shares that insist on SMB3 encryption refuse plain requests with "access denied".
            // Encryption costs CPU on every byte, so it is only used where it is needed.
            if (e.ntStatus != NtStatus.STATUS_ACCESS_DENIED) throw e
            connect(server, encryptingClient)
        }
    }

    private fun connect(server: SmbServer, client: SMBClient): Live {
        val connection = client.connect(server.host, server.port)
        try {
            val session = connection.authenticate(server.authentication())
            val share = session.connectShare(server.share) as? DiskShare
                ?: throw IOException("${server.share} is not a file share")
            share.folderExists("") // the refusal comes with the first request, not with the login
            return Live(connection, share)
        } catch (e: Exception) {
            runCatching { connection.close(true) }
            throw e
        }
    }

    private fun newClient(encrypt: Boolean) = SMBClient(
        SmbConfig.builder()
            .withReadBufferSize(MAX_READ_SIZE)
            .withEncryptData(encrypt)
            // Long enough for a sleeping NAS disk to spin up.
            .withTimeout(20, TimeUnit.SECONDS)
            .build(),
    )

    private fun SmbServer.authentication(): AuthenticationContext =
        if (username == null) {
            AuthenticationContext.guest()
        } else {
            AuthenticationContext(username, password.toCharArray(), domain)
        }

    companion object {
        /** Upper limit per request. smbj lowers it to what the server allows. */
        const val MAX_READ_SIZE = 1024 * 1024
    }
}
