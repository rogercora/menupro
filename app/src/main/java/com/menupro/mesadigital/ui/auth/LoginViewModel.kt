package com.menupro.mesadigital.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.model.UserProfile
import com.menupro.mesadigital.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    val isLoading: Boolean = false,
    val isLoggedIn: Boolean = false,
    val userProfile: UserProfile? = null,
    val userName: String? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    val sessionExpiredEvents: SharedFlow<Unit> = authRepository.sessionExpired

    init {
        checkLoginStatus()
    }

    private fun checkLoginStatus() {
        viewModelScope.launch {
            val isLoggedIn = authRepository.isLoggedIn()
            if (isLoggedIn) {
                authRepository.ensureRealtimeConnected()
                val profile = authRepository.getCurrentUserProfile()
                val name = authRepository.getCurrentUserName()
                _uiState.value = _uiState.value.copy(
                    isLoggedIn = true,
                    userProfile = profile,
                    userName = name
                )
            }
        }
    }

    fun login(email: String, senha: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)

            val result = authRepository.login(email, senha)

            result.fold(
                onSuccess = { response ->
                    val profile = response.usuario?.perfil?.let { UserProfile.fromValue(it) }
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isLoggedIn = true,
                        userProfile = profile,
                        userName = response.usuario?.nome
                    )
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        errorMessage = error.message ?: "Erro ao fazer login"
                    )
                }
            )
        }
    }

    fun logout(onLoggedOut: () -> Unit = {}) {
        viewModelScope.launch {
            authRepository.logout()
            _uiState.value = LoginUiState()
            onLoggedOut()
        }
    }

    fun handleSessionExpired(onNavigateToLogin: () -> Unit) {
        viewModelScope.launch {
            authRepository.logout()
            _uiState.value = LoginUiState(
                errorMessage = com.menupro.mesadigital.ui.i18n.AppLocaleManager.t(
                    "Sessão expirada. Faça login novamente.",
                    "Session expired. Please sign in again."
                )
            )
            onNavigateToLogin()
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }

    suspend fun getCustomServerUrl(): String? = authRepository.getCustomServerUrl()

    fun getEffectiveServerUrl(): String = authRepository.getEffectiveServerUrl()

    fun saveCustomServerUrl(url: String?, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            authRepository.saveCustomServerUrl(url)
            onSaved()
        }
    }
}
