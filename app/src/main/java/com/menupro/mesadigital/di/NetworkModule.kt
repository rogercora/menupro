package com.menupro.mesadigital.di

import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.network.ApiClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    
    @Provides
    @Singleton
    fun provideApiClient(authDataStore: AuthDataStore): ApiClient {
        return ApiClient(authDataStore)
    }
}
