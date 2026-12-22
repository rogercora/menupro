package com.menupro.mesadigital.repository

import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.data.model.LoginRequest
import com.menupro.mesadigital.data.model.LoginResponse
import com.menupro.mesadigital.data.model.UserProfile
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.RealtimeClient
import kotlinx.coroutines.flow.SharedFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val apiClient: ApiClient,
    private val authDataStore: AuthDataStore,
    private val realtimeClient: RealtimeClient
) {
    val sessionExpired: SharedFlow<Unit> = apiClient.sessionExpired

    suspend fun login(email: String, senha: String): Result<LoginResponse> {
        return try {
            val response = apiClient.login(LoginRequest(email, senha))

            if (response.success && response.token != null && response.usuario != null) {
                apiClient.setAuthToken(response.token)
                authDataStore.saveAuthData(
                    token = response.token,
                    userId = response.usuario.id,
                    userName = response.usuario.nome,
                    userEmail = response.usuario.email,
                    userProfile = response.usuario.perfil,
                    lojaId = response.usuario.lojaId
                )
                realtimeClient.connect()
                Result.success(response)
            } else {
                Result.failure(Exception(response.message ?: "Login failed"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun logout() {
        realtimeClient.disconnect()
        try {
            apiClient.logout()
        } catch (_: Exception) {
            // Ignore API errors on logout
        }
        authDataStore.clearAuthData()
    }

    fun ensureRealtimeConnected() {
        realtimeClient.connect()
    }

    suspend fun isLoggedIn(): Boolean {
        return authDataStore.getToken() != null
    }

    suspend fun getCurrentUserProfile(): UserProfile? {
        val profile = authDataStore.getUserProfile() ?: return null
        return UserProfile.fromValue(profile)
    }

    suspend fun getCurrentUserName(): String? {
        return authDataStore.getUserName()
    }
}
