package com.menupro.server.models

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
    val email: String?,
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

// For creating new users (admin only)
@Serializable
data class CreateUsuarioRequest(
    val nome: String,
    val email: String,
    val senha: String,
    val perfil: String,
    val telefone: String? = null
)

// JWT Claims
data class JWTClaims(
    val userId: String,
    val lojaId: String,
    val perfil: String,
    val nome: String,
    val orgId: String? = null,
    val isNetworkOwner: Boolean = false
)
