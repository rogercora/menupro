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

val VALID_PERFIS = setOf("cliente_mesa", "garcom", "cheff", "caixa", "gerente", "admin", "entregador")

// JWT Configuration
object JWTConfig {
    val secret: String by lazy {
        System.getenv("JWT_SECRET")?.takeIf { it.isNotBlank() }
            ?: DatabaseFactory.loadEnv()["JWT_SECRET"]?.takeIf { it.isNotBlank() }
            ?: "mesa-digital-secret-2024-change-in-production"
    }
    const val issuer: String = "mesadigital-pro"
    const val audience: String = "mesadigital-users"
    const val realm: String = "MesaDigital API"
    const val expirationMs: Long = 24 * 60 * 60 * 1000L // 24 hours

    private val algorithm: Algorithm by lazy { Algorithm.HMAC256(secret) }

    fun generateToken(claims: JWTClaims): String {
        return JWT.create()
            .withIssuer(issuer)
            .withAudience(audience)
            .withClaim("userId", claims.userId)
            .withClaim("lojaId", claims.lojaId)
            .withClaim("perfil", claims.perfil)
            .withClaim("nome", claims.nome)
            .withExpiresAt(Date(System.currentTimeMillis() + expirationMs))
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

                if (userId.isNotBlank() && lojaId.isNotBlank() && perfil in VALID_PERFIS) {
                    JWTPrincipal(credential.payload)
                } else {
                    null
                }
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
