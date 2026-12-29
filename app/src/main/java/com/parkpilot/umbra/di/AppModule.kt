package com.parkpilot.umbra.di

import com.parkpilot.umbra.data.repository.InMemorySmbServerRepository
import com.parkpilot.umbra.data.smb.newSmbExecutor
import com.parkpilot.umbra.domain.repository.SmbServerRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.ExecutorService
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SmbExecutor

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {

    @Binds
    abstract fun serverRepository(impl: InMemorySmbServerRepository): SmbServerRepository

    companion object {
        @Provides
        @Singleton
        @SmbExecutor
        fun smbExecutor(): ExecutorService = newSmbExecutor()
    }
}
