package com.parkpilot.umbra.domain.repository

import com.parkpilot.umbra.domain.model.SmbServer

interface SmbServerRepository {
    suspend fun find(id: String): SmbServer?
    suspend fun save(server: SmbServer)
}
