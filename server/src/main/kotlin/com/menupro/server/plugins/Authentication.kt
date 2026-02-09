package com.menupro.server.plugins

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.menupro.server.models.JWTClaims
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import java.util.*

// JWT Configuration
object JWTConfig {
    val secret: String = System.getenv("JWT_SECRET") ?: "mesa-digital-secret-2024-change-in-production"
    val issuer: String = "mesadigital-pro"
    val audience: String = "mesadigital-users"
    val realm: String = "MesaDigital API"
    val expirationMs: Long = 24 * 60 * 60 * 1000 // 24 hours
    
    private val algorithm = Algorithm.HMAC256(secret)
    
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
                val userId = credential.payload.getClaim("userId").asString()
                val lojaId = credential.payload.getClaim("lojaId").asString()
                val perfil = credential.payload.getClaim("perfil").asString()
                
                if (userId.isNotEmpty() && lojaId.isNotEmpty()) {
                    JWTPrincipal(credential.payload)
                } else {
                    null
                }
            }
            
            challenge { _, _ ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    mapOf("error" to "Token inválido ou expirado")
                )
            }
        }
    }
}

// Extension to get claims from JWTPrincipal
fun JWTPrincipal.getUserId(): String = payload.getClaim("userId").asString()
fun JWTPrincipal.getLojaId(): String = payload.getClaim("lojaId").asString()
fun JWTPrincipal.getPerfil(): String = payload.getClaim("perfil").asString()
fun JWTPrincipal.getNome(): String = payload.getClaim("nome").asString()
