package com.menupro.server.plugins

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.menupro.server.database.DatabaseFactory
import com.menupro.server.models.ApiResponse
import com.menupro.server.models.JWTClaims
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import java.util.*

val STORE_MANAGED_PERFIS = setOf("cliente_mesa", "garcom", "cheff", "caixa", "gerente", "admin", "entregador", "colaborador")
val VALID_PERFIS = STORE_MANAGED_PERFIS + setOf("super_admin", "admin_rede")

// JWT Configuration
object JWTConfig {
    private val forbiddenPlaceholders = setOf(
        "mesa-digital-secret-2024-change-in-production",
        "troque-por-um-segredo-forte-de-32-caracteres"
    )

    val secret: String by lazy {
        val raw = System.getenv("JWT_SECRET")?.takeIf { it.isNotBlank() }
            ?: DatabaseFactory.loadEnv()["JWT_SECRET"]?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("JWT_SECRET is required and cannot be empty.")

        if (raw.length < 32) {
            throw IllegalStateException("JWT_SECRET must be at least 32 characters long.")
        }
        if (raw in forbiddenPlaceholders) {
            throw IllegalStateException("JWT_SECRET cannot use a known placeholder value.")
        }
        raw
    }

    fun validateConfig() {
        // Trigger lazy validation immediately during server startup
        secret
    }

    const val issuer: String = "mesadigital-pro"
    const val audience: String = "mesadigital-users"
    const val realm: String = "MesaDigital API"
    val accessExpirationMs: Long by lazy {
        val minutes = (System.getenv("JWT_ACCESS_MINUTES") ?: DatabaseFactory.loadEnv()["JWT_ACCESS_MINUTES"])
            ?.toLongOrNull()
            ?.coerceIn(5L, 24L * 60L)
            ?: 30L
        minutes * 60_000L
    }
    const val refreshExpirationDays: Long = 30L

    private val algorithm: Algorithm by lazy { Algorithm.HMAC256(secret) }

    fun generateToken(claims: JWTClaims): String {
        val builder = JWT.create()
            .withJWTId(UUID.randomUUID().toString())
            .withIssuer(issuer)
            .withAudience(audience)
            .withClaim("userId", claims.userId)
            .withClaim("lojaId", claims.lojaId)
            .withClaim("perfil", claims.perfil)
            .withClaim("nome", claims.nome)
            .withClaim("isNetworkOwner", claims.isNetworkOwner)
        if (!claims.orgId.isNullOrBlank()) {
            builder.withClaim("orgId", claims.orgId)
        }
        return builder
            .withExpiresAt(Date(System.currentTimeMillis() + accessExpirationMs))
            .sign(algorithm)
    }

    fun getVerifier() = JWT.require(algorithm)
        .withIssuer(issuer)
        .withAudience(audience)
        .build()
}

fun Application.configureAuth() {
    install(Authentication) {
        jwt("auth-jwt") {
            realm = JWTConfig.realm
            verifier(JWTConfig.getVerifier())

            validate { credential ->
                val userId = credential.payload.getClaim("userId").asString().orEmpty()
                val lojaId = credential.payload.getClaim("lojaId").asString().orEmpty()
                val perfil = credential.payload.getClaim("perfil").asString().orEmpty()
                val jti = credential.payload.id.orEmpty()

                if (userId.isBlank() || lojaId.isBlank() || perfil !in VALID_PERFIS) {
                    return@validate null
                }
                if (SessionSecurityGuard.isJtiRevoked(jti)) {
                    return@validate null
                }
                val userUuid = runCatching { UUID.fromString(userId) }.getOrNull() ?: return@validate null
                val lojaUuid = runCatching { UUID.fromString(lojaId) }.getOrNull() ?: return@validate null
                if (!SessionSecurityGuard.isUserAndStoreActive(userUuid, lojaUuid, perfil)) {
                    return@validate null
                }

                JWTPrincipal(credential.payload)
            }

            challenge { _, _ ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    ApiResponse<Map<String, String>>(success = false, error = "Token inválido ou expirado")
                )
            }
        }
    }
}

suspend fun ApplicationCall.requireRoles(vararg allowedRoles: String): JWTPrincipal? {
    val principal = principal<JWTPrincipal>()
    if (principal == null) {
        respond(
            HttpStatusCode.Unauthorized,
            ApiResponse<Map<String, String>>(success = false, error = "Autenticação necessária")
        )
        return null
    }
    val role = principal.getPerfil()
    if (allowedRoles.isNotEmpty() && role !in allowedRoles) {
        respond(
            HttpStatusCode.Forbidden,
            ApiResponse<Map<String, String>>(
                success = false,
                error = "Acesso negado para o perfil '$role'"
            )
        )
        return null
    }
    return principal
}

// Extension helpers to safely read claims from JWTPrincipal
fun JWTPrincipal.getUserId(): String = payload.getClaim("userId").asString().orEmpty()
fun JWTPrincipal.getLojaId(): String = payload.getClaim("lojaId").asString().orEmpty()
fun JWTPrincipal.getPerfil(): String = payload.getClaim("perfil").asString().orEmpty()
fun JWTPrincipal.getNome(): String = payload.getClaim("nome").asString().orEmpty()
fun JWTPrincipal.getOrgId(): String? = payload.getClaim("orgId").asString()?.takeIf { it.isNotBlank() }
fun JWTPrincipal.isNetworkOwner(): Boolean = payload.getClaim("isNetworkOwner").asBoolean() == true
fun JWTPrincipal.getJti(): String = payload.id.orEmpty()
