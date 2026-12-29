package com.parkpilot.umbra.data.repository

import com.parkpilot.umbra.domain.model.SmbServer
import com.parkpilot.umbra.domain.repository.SmbServerRepository
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Phase 1 stand-in. Phase 2 replaces it with Room plus Android Keystore encryption. */
@Singleton
class InMemorySmbServerRepository @Inject constructor() : SmbServerRepository {
    private val servers = ConcurrentHashMap<String, SmbServer>()

    override suspend fun find(id: String): SmbServer? = servers[id]

    override suspend fun save(server: SmbServer) {
        servers[server.id] = server
    }
}
