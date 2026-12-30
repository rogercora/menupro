package com.menupro.mesadigital.data.model

import kotlinx.serialization.Serializable

// ==================== AUTH DTOs ====================

@Serializable
data class LoginRequest(
    val email: String,
    val senha: String
)

@Serializable
data class LoginResponse(
    val success: Boolean,
    val token: String? = null,
    val refreshToken: String? = null,
    val usuario: UsuarioDTO? = null,
    val message: String? = null
)

@Serializable
data class RefreshTokenRequest(
    val refreshToken: String
)

@Serializable
data class LogoutRequest(
    val refreshToken: String? = null
)

@Serializable
data class UsuarioDTO(
    val id: String,
    val nome: String,
    val email: String? = null,
    val perfil: String,
    val lojaId: String,
    val organizacaoId: String? = null,
    val isNetworkOwner: Boolean = false,
    val cargoId: String? = null,
    val cargoNome: String? = null,
    val acessoEstoque: Boolean = false,
    val modulosPermitidos: Map<String, Boolean> = emptyMap(),
    val estoqueZonasPermitidas: List<String> = emptyList()
)

// User profile enum
enum class UserProfile(val value: String) {
    MESA("cliente_mesa"),
    GARCOM("garcom"),
    COZINHA("cheff"),
    CAIXA("caixa"),
    GERENTE("gerente"),
    ADMIN("admin"),
    ENTREGADOR("entregador"),
    COLABORADOR("colaborador"),
    SUPER_ADMIN("super_admin"),
    ADMIN_REDE("admin_rede");
    
    companion object {
        fun fromValue(value: String): UserProfile {
            return entries.find { it.value == value } ?: MESA
        }
    }
}
