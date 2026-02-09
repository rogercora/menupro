package com.menupro.mesadigital.repository

import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.data.model.LoginRequest
import com.menupro.mesadigital.data.model.LoginResponse
import com.menupro.mesadigital.data.model.UserProfile
import com.menupro.mesadigital.network.ApiClient
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val apiClient: ApiClient,
    private val authDataStore: AuthDataStore
) {
    
    suspend fun login(email: String, senha: String): Result<LoginResponse> {
        return try {
            val response = apiClient.login(LoginRequest(email, senha))
            
            if (response.success && response.token != null && response.usuario != null) {
                // Set token in API client for subsequent requests
                apiClient.setAuthToken(response.token)
                
                // Save auth data
                authDataStore.saveAuthData(
                    token = response.token,
                    userId = response.usuario.id,
                    userName = response.usuario.nome,
                    userEmail = response.usuario.email,
                    userProfile = response.usuario.perfil,
                    lojaId = response.usuario.lojaId
                )
                Result.success(response)
            } else {
                Result.failure(Exception(response.message ?: "Login failed"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    suspend fun logout() {
        try {
            apiClient.logout()
        } catch (_: Exception) {
            // Ignore API errors on logout
        }
        authDataStore.clearAuthData()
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
