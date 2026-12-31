package com.menupro.mesadigital.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.menupro.mesadigital.ui.i18n.DEFAULT_STORE_MODULES
import com.menupro.mesadigital.ui.i18n.StoreLocaleState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "auth_prefs")

@Singleton
class AuthDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private val TOKEN_KEY = stringPreferencesKey("auth_token")
        private val REFRESH_TOKEN_KEY = stringPreferencesKey("refresh_token")
        private val USER_ID_KEY = stringPreferencesKey("user_id")
        private val USER_NAME_KEY = stringPreferencesKey("user_name")
        private val USER_EMAIL_KEY = stringPreferencesKey("user_email")
        private val USER_PROFILE_KEY = stringPreferencesKey("user_profile")
        private val LOJA_ID_KEY = stringPreferencesKey("loja_id")
        private val ORGANIZACAO_ID_KEY = stringPreferencesKey("organizacao_id")
        private val IS_NETWORK_OWNER_KEY = booleanPreferencesKey("is_network_owner")
        private val CUSTOM_SERVER_URL_KEY = stringPreferencesKey("custom_server_url")
        private val STORE_PAIS_KEY = stringPreferencesKey("store_pais")
        private val STORE_IDIOMA_KEY = stringPreferencesKey("store_idioma")
        private val STORE_MOEDA_KEY = stringPreferencesKey("store_moeda")
        private val STORE_SIMBOLO_KEY = stringPreferencesKey("store_simbolo_moeda")
        private val STORE_FUSO_KEY = stringPreferencesKey("store_fuso")
        private val STORE_NOME_KEY = stringPreferencesKey("store_nome")
        private val STORE_RODAPE_KEY = stringPreferencesKey("store_rodape")
        private val STORE_METODOS_KEY = stringPreferencesKey("store_metodos_pagamento")
        private val STORE_GORJETA_KEY = intPreferencesKey("store_gorjeta_padrao")
        private val STORE_DESC_MAX_KEY = doublePreferencesKey("store_desconto_max")
        private val STORE_MODO_OPERACAO_KEY = stringPreferencesKey("store_modo_operacao")
        private val STORE_TOTEM_PAY_TILL_KEY = booleanPreferencesKey("store_totem_pay_till")
        private val STORE_TOTEM_USE_TABLES_KEY = booleanPreferencesKey("store_totem_use_tables")
        private val STORE_TOTEM_TERMINAL_KEY = stringPreferencesKey("store_totem_terminal")
        private val STORE_TOTEM_TERMINAL_ID_KEY = stringPreferencesKey("store_totem_terminal_id")
        private val STORE_TOTEM_ORIENTACAO_KEY = stringPreferencesKey("store_totem_orientacao")
        private val STORE_TOTEM_LOGO_KEY = stringPreferencesKey("store_totem_logo_url")
        private val STORE_TOTEM_ACCENT_KEY = stringPreferencesKey("store_totem_accent_color")
        private val STORE_TOTEM_CTA_KEY = stringPreferencesKey("store_totem_cta_color")
        private val STORE_TOTEM_ATTRACT_TITLE_KEY = stringPreferencesKey("store_totem_attract_title")
        private val STORE_TOTEM_ATTRACT_SUBTITLE_KEY = stringPreferencesKey("store_totem_attract_subtitle")
        private val STORE_TOTEM_ATTRACT_IMAGES_KEY = stringPreferencesKey("store_totem_attract_images")
        private val STORE_TOTEM_TOP_BANNER_ON_KEY = booleanPreferencesKey("store_totem_top_banner_on")
        private val STORE_TOTEM_TOP_BANNER_TEXT_KEY = stringPreferencesKey("store_totem_top_banner_text")
        private val STORE_TOTEM_ORDER_TYPE_SCREEN_KEY = booleanPreferencesKey("store_totem_order_type_screen")
        private val STORE_TOTEM_INACTIVITY_SEC_KEY = intPreferencesKey("store_totem_inactivity_sec")
        private val STORE_TOTEM_FEATURED_TAB_ON_KEY = booleanPreferencesKey("store_totem_featured_tab_on")
        private val STORE_TOTEM_FEATURED_TAB_NAME_KEY = stringPreferencesKey("store_totem_featured_tab_name")
        private val STORE_MODULOS_KEY = stringPreferencesKey("store_modulos_ativos")
        private val USER_CARGO_NAME_KEY = stringPreferencesKey("user_cargo_name")
        private val USER_MODULOS_KEY = stringPreferencesKey("user_modulos_permitidos")
        private val USER_STOCK_ZONES_KEY = stringPreferencesKey("user_estoque_zonas")
    }
    
    // Save auth data after login (tokens encrypted via Android Keystore AES-256-GCM)
    suspend fun saveAuthData(
        token: String,
        refreshToken: String? = null,
        userId: String,
        userName: String,
        userEmail: String?,
        userProfile: String,
        lojaId: String,
        organizacaoId: String? = null,
        isNetworkOwner: Boolean = false,
        cargoNome: String? = null,
        modulosPermitidos: Map<String, Boolean> = emptyMap(),
        estoqueZonasPermitidas: List<String> = emptyList()
    ) {
        val encryptedToken = TokenCrypto.encrypt(token)
        val encryptedRefresh = refreshToken?.takeIf { it.isNotBlank() }?.let { TokenCrypto.encrypt(it) }
        context.dataStore.edit { prefs ->
            prefs[TOKEN_KEY] = encryptedToken
            if (encryptedRefresh != null) {
                prefs[REFRESH_TOKEN_KEY] = encryptedRefresh
            } else {
                prefs.remove(REFRESH_TOKEN_KEY)
            }
            prefs[USER_ID_KEY] = userId
            prefs[USER_NAME_KEY] = userName
            prefs[USER_EMAIL_KEY] = userEmail ?: ""
            prefs[USER_PROFILE_KEY] = userProfile
            prefs[LOJA_ID_KEY] = lojaId
            if (!organizacaoId.isNullOrBlank()) {
                prefs[ORGANIZACAO_ID_KEY] = organizacaoId
            } else {
                prefs.remove(ORGANIZACAO_ID_KEY)
            }
            prefs[IS_NETWORK_OWNER_KEY] = isNetworkOwner
            prefs[USER_CARGO_NAME_KEY] = cargoNome.orEmpty()
            prefs[USER_MODULOS_KEY] = modulosPermitidos.entries
                .joinToString(",") { "${it.key}=${if (it.value) "1" else "0"}" }
            prefs[USER_STOCK_ZONES_KEY] = estoqueZonasPermitidas.joinToString(",")
        }
    }

    suspend fun updateTokens(token: String, refreshToken: String? = null) {
        val encryptedToken = TokenCrypto.encrypt(token)
        val encryptedRefresh = refreshToken?.takeIf { it.isNotBlank() }?.let { TokenCrypto.encrypt(it) }
        context.dataStore.edit { prefs ->
            prefs[TOKEN_KEY] = encryptedToken
            if (encryptedRefresh != null) {
                prefs[REFRESH_TOKEN_KEY] = encryptedRefresh
            }
        }
    }
    
    // Clear ONLY auth session data on logout (preserve custom server URL and last locale)
    suspend fun clearAuthData() {
        context.dataStore.edit { prefs ->
            prefs.remove(TOKEN_KEY)
            prefs.remove(REFRESH_TOKEN_KEY)
            prefs.remove(USER_ID_KEY)
            prefs.remove(USER_NAME_KEY)
            prefs.remove(USER_EMAIL_KEY)
            prefs.remove(USER_PROFILE_KEY)
            prefs.remove(LOJA_ID_KEY)
            prefs.remove(ORGANIZACAO_ID_KEY)
            prefs.remove(IS_NETWORK_OWNER_KEY)
            prefs.remove(USER_CARGO_NAME_KEY)
            prefs.remove(USER_MODULOS_KEY)
            prefs.remove(USER_STOCK_ZONES_KEY)
        }
    }

    // Custom server URL for connecting physical tablets/phones on LAN or tunnel
    suspend fun getCustomServerUrl(): String? {
        return context.dataStore.data.first()[CUSTOM_SERVER_URL_KEY]?.takeIf { it.isNotBlank() }
    }

    suspend fun saveCustomServerUrl(url: String?) {
        val cleaned = url?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
        context.dataStore.edit { prefs ->
            if (cleaned == null) prefs.remove(CUSTOM_SERVER_URL_KEY)
            else prefs[CUSTOM_SERVER_URL_KEY] = cleaned
        }
    }

    // Cached store locale / region settings
    suspend fun saveStoreLocale(state: StoreLocaleState) {
        context.dataStore.edit { prefs ->
            prefs[STORE_PAIS_KEY] = state.pais
            prefs[STORE_IDIOMA_KEY] = state.idioma
            prefs[STORE_MOEDA_KEY] = state.moeda
            prefs[STORE_SIMBOLO_KEY] = state.simboloMoeda
            prefs[STORE_FUSO_KEY] = state.fusoHorario
            prefs[STORE_NOME_KEY] = state.nomeEstabelecimento
            prefs[STORE_RODAPE_KEY] = state.mensagemRodapeTicket
            prefs[STORE_METODOS_KEY] = state.metodosPagamento.joinToString(",")
            prefs[STORE_GORJETA_KEY] = state.gorjetaPadraoSugerida
            prefs[STORE_DESC_MAX_KEY] = state.permiteDescontoMaximoPercentual
            prefs[STORE_MODO_OPERACAO_KEY] = state.modoOperacao
            prefs[STORE_TOTEM_PAY_TILL_KEY] = state.totemPermitirPagarNoCaixa
            prefs[STORE_TOTEM_USE_TABLES_KEY] = state.totemUsarMesasEatIn
            prefs[STORE_TOTEM_TERMINAL_KEY] = state.totemTerminalProvedor
            prefs[STORE_TOTEM_TERMINAL_ID_KEY] = state.totemTerminalId
            prefs[STORE_TOTEM_ORIENTACAO_KEY] = state.totemOrientacao
            prefs[STORE_TOTEM_LOGO_KEY] = state.totemLogoUrl
            prefs[STORE_TOTEM_ACCENT_KEY] = state.totemCorDestaque
            prefs[STORE_TOTEM_CTA_KEY] = state.totemCorBotaoPrincipal
            prefs[STORE_TOTEM_ATTRACT_TITLE_KEY] = state.totemTituloEspera
            prefs[STORE_TOTEM_ATTRACT_SUBTITLE_KEY] = state.totemSubtituloEspera
            prefs[STORE_TOTEM_ATTRACT_IMAGES_KEY] = state.totemImagensEspera
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .take(5)
                .joinToString("\n")
            prefs[STORE_TOTEM_TOP_BANNER_ON_KEY] = state.totemMostrarBannerTopo
            prefs[STORE_TOTEM_TOP_BANNER_TEXT_KEY] = state.totemTextoBannerTopo
            prefs[STORE_TOTEM_ORDER_TYPE_SCREEN_KEY] = state.totemMostrarTelaTipoPedido
            prefs[STORE_TOTEM_INACTIVITY_SEC_KEY] = state.totemTempoInatividadeSegundos.coerceIn(30, 180)
            prefs[STORE_TOTEM_FEATURED_TAB_ON_KEY] = state.totemMostrarAbaDestaque
            prefs[STORE_TOTEM_FEATURED_TAB_NAME_KEY] = state.totemNomeAbaDestaque.trim().take(32)
            prefs[STORE_MODULOS_KEY] = (DEFAULT_STORE_MODULES + state.modulosAtivos)
                .entries.joinToString(",") { "${it.key}=${if (it.value) "1" else "0"}" }
        }
    }

    suspend fun getStoreLocale(): StoreLocaleState? {
        val prefs = context.dataStore.data.first()
        val idioma = prefs[STORE_IDIOMA_KEY] ?: return null
        val methodsRaw = prefs[STORE_METODOS_KEY].orEmpty()
        val methods = methodsRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }
            .ifEmpty { StoreLocaleState().metodosPagamento }
        val modulosRaw = prefs[STORE_MODULOS_KEY].orEmpty()
        val parsedModulos = DEFAULT_STORE_MODULES.toMutableMap()
        if (modulosRaw.isNotBlank()) {
            modulosRaw.split(",").forEach { entry ->
                val parts = entry.split("=")
                if (parts.size == 2) {
                    val key = parts[0].trim()
                    if (key in parsedModulos) {
                        parsedModulos[key] = parts[1].trim() == "1"
                    }
                }
            }
        }
        val userModulosRaw = prefs[USER_MODULOS_KEY].orEmpty()
        val parsedUserModulos = mutableMapOf<String, Boolean>()
        if (userModulosRaw.isNotBlank()) {
            userModulosRaw.split(",").forEach { entry ->
                val parts = entry.split("=")
                if (parts.size == 2) {
                    val key = parts[0].trim()
                    if (key.isNotBlank()) parsedUserModulos[key] = parts[1].trim() == "1"
                }
            }
        }
        val parsedUserZones = prefs[USER_STOCK_ZONES_KEY].orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        return StoreLocaleState(
            pais = prefs[STORE_PAIS_KEY] ?: "BR",
            idioma = idioma,
            moeda = prefs[STORE_MOEDA_KEY] ?: "BRL",
            simboloMoeda = prefs[STORE_SIMBOLO_KEY] ?: "R$",
            fusoHorario = prefs[STORE_FUSO_KEY] ?: "America/Sao_Paulo",
            nomeEstabelecimento = prefs[STORE_NOME_KEY] ?: "MesaDigital Pro",
            mensagemRodapeTicket = prefs[STORE_RODAPE_KEY] ?: "Obrigado pela preferencia!",
            metodosPagamento = methods,
            gorjetaPadraoSugerida = prefs[STORE_GORJETA_KEY] ?: 10,
            permiteDescontoMaximoPercentual = prefs[STORE_DESC_MAX_KEY] ?: 20.0,
            modoOperacao = prefs[STORE_MODO_OPERACAO_KEY] ?: "mesa_pos_pago",
            totemPermitirPagarNoCaixa = prefs[STORE_TOTEM_PAY_TILL_KEY] ?: true,
            totemUsarMesasEatIn = prefs[STORE_TOTEM_USE_TABLES_KEY] ?: true,
            totemTerminalProvedor = prefs[STORE_TOTEM_TERMINAL_KEY] ?: "demo_contactless",
            totemTerminalId = prefs[STORE_TOTEM_TERMINAL_ID_KEY] ?: "",
            totemOrientacao = prefs[STORE_TOTEM_ORIENTACAO_KEY] ?: "horizontal",
            totemLogoUrl = prefs[STORE_TOTEM_LOGO_KEY] ?: "",
            totemCorDestaque = prefs[STORE_TOTEM_ACCENT_KEY] ?: "#EA580C",
            totemCorBotaoPrincipal = prefs[STORE_TOTEM_CTA_KEY] ?: "#15803D",
            totemTituloEspera = prefs[STORE_TOTEM_ATTRACT_TITLE_KEY] ?: "",
            totemSubtituloEspera = prefs[STORE_TOTEM_ATTRACT_SUBTITLE_KEY] ?: "",
            totemImagensEspera = prefs[STORE_TOTEM_ATTRACT_IMAGES_KEY]
                .orEmpty()
                .split("\n")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .take(5),
            totemMostrarBannerTopo = prefs[STORE_TOTEM_TOP_BANNER_ON_KEY] ?: false,
            totemTextoBannerTopo = prefs[STORE_TOTEM_TOP_BANNER_TEXT_KEY] ?: "",
            totemMostrarTelaTipoPedido = prefs[STORE_TOTEM_ORDER_TYPE_SCREEN_KEY] ?: true,
            totemTempoInatividadeSegundos = (prefs[STORE_TOTEM_INACTIVITY_SEC_KEY] ?: 60).coerceIn(30, 180),
            totemMostrarAbaDestaque = prefs[STORE_TOTEM_FEATURED_TAB_ON_KEY] ?: true,
            totemNomeAbaDestaque = prefs[STORE_TOTEM_FEATURED_TAB_NAME_KEY] ?: "",
            modulosAtivos = parsedModulos,
            userPerfil = prefs[USER_PROFILE_KEY] ?: "",
            userName = prefs[USER_NAME_KEY] ?: "",
            userCargoNome = prefs[USER_CARGO_NAME_KEY] ?: "",
            userModulosPermitidos = parsedUserModulos,
            estoqueZonasPermitidas = parsedUserZones
        )
    }
    
    // Get token flow (decrypted)
    val tokenFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        TokenCrypto.decrypt(prefs[TOKEN_KEY])
    }
    
    // Get token synchronously (for API calls)
    suspend fun getToken(): String? {
        return TokenCrypto.decrypt(context.dataStore.data.first()[TOKEN_KEY])
    }

    suspend fun getRefreshToken(): String? {
        return TokenCrypto.decrypt(context.dataStore.data.first()[REFRESH_TOKEN_KEY])
    }
    
    // Check if user is logged in
    val isLoggedIn: Flow<Boolean> = context.dataStore.data.map { prefs ->
        !TokenCrypto.decrypt(prefs[TOKEN_KEY]).isNullOrBlank()
    }
    
    // Get user profile
    val userProfile: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[USER_PROFILE_KEY]
    }

    suspend fun getUserId(): String? {
        return context.dataStore.data.first()[USER_ID_KEY]
    }
    
    suspend fun getUserProfile(): String? {
        return context.dataStore.data.first()[USER_PROFILE_KEY]
    }
    
    // Get user name
    val userName: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[USER_NAME_KEY]
    }
    
    suspend fun getUserName(): String? {
        return context.dataStore.data.first()[USER_NAME_KEY]
    }
    
    // Get loja ID
    suspend fun getLojaId(): String? {
        return context.dataStore.data.first()[LOJA_ID_KEY]
    }

    val isNetworkOwnerFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[IS_NETWORK_OWNER_KEY] == true || prefs[USER_PROFILE_KEY] == "admin_rede"
    }

    suspend fun isNetworkOwner(): Boolean {
        val prefs = context.dataStore.data.first()
        return prefs[IS_NETWORK_OWNER_KEY] == true || prefs[USER_PROFILE_KEY] == "admin_rede"
    }
}
