package com.menupro.mesadigital.repository

import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.data.model.LoginRequest
import com.menupro.mesadigital.data.model.LoginResponse
import com.menupro.mesadigital.data.model.UserProfile
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.StoreSettingsApi
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.DEFAULT_STORE_MODULES
import com.menupro.mesadigital.ui.i18n.StoreLocaleState
import kotlinx.coroutines.flow.Flow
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
    val isNetworkOwnerFlow: Flow<Boolean> = authDataStore.isNetworkOwnerFlow

    suspend fun login(email: String, senha: String): Result<LoginResponse> {
        return try {
            val response = apiClient.login(LoginRequest(email, senha))

            if (response.success && response.token != null && response.usuario != null) {
                apiClient.setAuthToken(response.token)
                val isOwner = response.usuario.isNetworkOwner || response.usuario.perfil == "admin_rede"
                authDataStore.saveAuthData(
                    token = response.token,
                    refreshToken = response.refreshToken,
                    userId = response.usuario.id,
                    userName = response.usuario.nome,
                    userEmail = response.usuario.email,
                    userProfile = response.usuario.perfil,
                    lojaId = response.usuario.lojaId,
                    organizacaoId = response.usuario.organizacaoId,
                    isNetworkOwner = isOwner,
                    cargoNome = response.usuario.cargoNome,
                    modulosPermitidos = response.usuario.modulosPermitidos,
                    estoqueZonasPermitidas = response.usuario.estoqueZonasPermitidas
                )
                AppLocaleManager.applyUserPermissions(
                    perfil = response.usuario.perfil,
                    userName = response.usuario.nome,
                    cargoNome = response.usuario.cargoNome.orEmpty(),
                    modulosPermitidos = response.usuario.modulosPermitidos,
                    estoqueZonasPermitidas = response.usuario.estoqueZonasPermitidas
                )
                realtimeClient.connect()
                AppLocaleManager.setCustomerEnglishOverride(false)
                if (response.usuario.perfil != "super_admin" && response.usuario.perfil != "admin_rede") {
                    syncStoreSettings()
                }
                Result.success(response)
            } else {
                Result.failure(Exception(response.message ?: "Login failed"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun switchToBranch(lojaId: String): Result<LoginResponse> {
        return try {
            val response = apiClient.selectNetworkBranch(lojaId)
            if (response.success && response.token != null && response.usuario != null) {
                apiClient.setAuthToken(response.token)
                authDataStore.saveAuthData(
                    token = response.token,
                    refreshToken = response.refreshToken,
                    userId = response.usuario.id,
                    userName = response.usuario.nome,
                    userEmail = response.usuario.email,
                    userProfile = response.usuario.perfil,
                    lojaId = response.usuario.lojaId,
                    organizacaoId = response.usuario.organizacaoId,
                    isNetworkOwner = true,
                    cargoNome = response.usuario.cargoNome,
                    modulosPermitidos = response.usuario.modulosPermitidos,
                    estoqueZonasPermitidas = response.usuario.estoqueZonasPermitidas
                )
                AppLocaleManager.applyUserPermissions(
                    perfil = response.usuario.perfil,
                    userName = response.usuario.nome,
                    cargoNome = response.usuario.cargoNome.orEmpty(),
                    modulosPermitidos = response.usuario.modulosPermitidos,
                    estoqueZonasPermitidas = response.usuario.estoqueZonasPermitidas
                )
                realtimeClient.disconnect()
                realtimeClient.connect()
                syncStoreSettings()
                Result.success(response)
            } else {
                Result.failure(Exception(response.message ?: "Failed to switch branch"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun returnToNetwork(): Result<LoginResponse> {
        return try {
            val response = apiClient.returnToNetwork()
            if (response.success && response.token != null && response.usuario != null) {
                apiClient.setAuthToken(response.token)
                authDataStore.saveAuthData(
                    token = response.token,
                    refreshToken = response.refreshToken,
                    userId = response.usuario.id,
                    userName = response.usuario.nome,
                    userEmail = response.usuario.email,
                    userProfile = "admin_rede",
                    lojaId = response.usuario.lojaId,
                    organizacaoId = response.usuario.organizacaoId,
                    isNetworkOwner = true,
                    cargoNome = response.usuario.cargoNome,
                    modulosPermitidos = response.usuario.modulosPermitidos,
                    estoqueZonasPermitidas = response.usuario.estoqueZonasPermitidas
                )
                AppLocaleManager.applyUserPermissions(
                    perfil = "admin_rede",
                    userName = response.usuario.nome,
                    cargoNome = response.usuario.cargoNome.orEmpty(),
                    modulosPermitidos = response.usuario.modulosPermitidos,
                    estoqueZonasPermitidas = response.usuario.estoqueZonasPermitidas
                )
                realtimeClient.disconnect()
                realtimeClient.connect()
                Result.success(response)
            } else {
                Result.failure(Exception(response.message ?: "Failed to return to network"))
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
        AppLocaleManager.applyDeviceDefault()
    }

    fun ensureRealtimeConnected() {
        realtimeClient.connect()
    }

    suspend fun syncStoreSettings() {
        val resp = apiClient.getStoreSettings()
        if (resp.success && resp.data != null) {
            val baseState = resp.data.toLocaleState()
            val keepOverride = baseState.isBrazil && AppLocaleManager.current.isBrazil &&
                AppLocaleManager.current.customerEnglishOverride
            val state = baseState.copy(customerEnglishOverride = keepOverride)
            AppLocaleManager.update(state)
            authDataStore.saveStoreLocale(baseState)
        }
    }

    suspend fun getCustomServerUrl(): String? = authDataStore.getCustomServerUrl()

    fun getEffectiveServerUrl(): String = apiClient.getEffectiveBaseUrl()

    suspend fun saveCustomServerUrl(url: String?) {
        val cleaned = url?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
        authDataStore.saveCustomServerUrl(cleaned)
        apiClient.setCustomServerUrl(cleaned)
        realtimeClient.setCustomServerUrl(cleaned)
    }

    private fun StoreSettingsApi.toLocaleState(): StoreLocaleState = StoreLocaleState(
        pais = pais,
        idioma = idioma,
        moeda = moeda,
        simboloMoeda = simboloMoeda,
        fusoHorario = fusoHorario,
        nomeEstabelecimento = nomeEstabelecimento,
        mensagemRodapeTicket = mensagemRodapeTicket,
        metodosPagamento = metodosPagamento,
        gorjetaPadraoSugerida = gorjetaPadraoSugerida,
        permiteDescontoMaximoPercentual = permiteDescontoMaximoPercentual,
        modoOperacao = modoOperacao,
        totemPermitirPagarNoCaixa = totemPermitirPagarNoCaixa,
        totemUsarMesasEatIn = totemUsarMesasEatIn,
        totemTerminalProvedor = totemTerminalProvedor,
        totemTerminalId = totemTerminalId,
        totemOrientacao = totemOrientacao,
        totemLogoUrl = totemLogoUrl,
        totemCorDestaque = totemCorDestaque,
        totemCorBotaoPrincipal = totemCorBotaoPrincipal,
        totemTituloEspera = totemTituloEspera,
        totemSubtituloEspera = totemSubtituloEspera,
        totemImagensEspera = totemImagensEspera,
        totemMostrarBannerTopo = totemMostrarBannerTopo,
        totemTextoBannerTopo = totemTextoBannerTopo,
        totemMostrarTelaTipoPedido = totemMostrarTelaTipoPedido,
        totemTempoInatividadeSegundos = totemTempoInatividadeSegundos,
        totemMostrarAbaDestaque = totemMostrarAbaDestaque,
        totemNomeAbaDestaque = totemNomeAbaDestaque,
        modulosAtivos = DEFAULT_STORE_MODULES + modulosAtivos
    )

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
