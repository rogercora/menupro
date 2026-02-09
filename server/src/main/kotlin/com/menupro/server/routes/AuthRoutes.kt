package com.menupro.server.routes

import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.*
import com.menupro.server.plugins.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.transactions.transaction
import org.mindrot.jbcrypt.BCrypt
import java.time.Instant

fun Route.authRoutes() {
    
    // TEMPORARY: Reset all user passwords to admin123
    get("/api/auth/reset-passwords") {
        try {
            val newHash = BCrypt.hashpw("admin123", BCrypt.gensalt())
            transaction {
                Usuarios.update({ Usuarios.email like "%@restaurante.com" }) {
                    it[senhaHash] = newHash
                }
            }
            call.respondText("OK - senhas resetadas para admin123")
        } catch (e: Exception) {
            call.respondText("ERRO: ${e.message}")
        }
    }
    
    // POST /api/auth/login - Login with email and password
    post("/api/auth/login") {
        try {
            val request = call.receive<LoginRequest>()
            
            val usuario = transaction {
                Usuarios.select { 
                    (Usuarios.email eq request.email) and (Usuarios.ativo eq true)
                }.singleOrNull()
            }
            
            if (usuario == null) {
                call.respond(HttpStatusCode.Unauthorized, LoginResponse(
                    success = false,
                    message = "Email não encontrado"
                ))
                return@post
            }
            
            val senhaHash = usuario[Usuarios.senhaHash]
            if (senhaHash == null || !BCrypt.checkpw(request.senha, senhaHash)) {
                call.respond(HttpStatusCode.Unauthorized, LoginResponse(
                    success = false,
                    message = "Senha incorreta"
                ))
                return@post
            }
            
            // Update last access
            transaction {
                Usuarios.update({ Usuarios.id eq usuario[Usuarios.id] }) {
                    it[ultimoAcesso] = Instant.now()
                }
            }
            
            // Generate JWT token
            val claims = JWTClaims(
                userId = usuario[Usuarios.id].toString(),
                lojaId = usuario[Usuarios.lojaId].toString(),
                perfil = usuario[Usuarios.perfil],
                nome = usuario[Usuarios.nome]
            )
            
            val token = JWTConfig.generateToken(claims)
            
            call.respond(LoginResponse(
                success = true,
                token = token,
                usuario = UsuarioDTO(
                    id = usuario[Usuarios.id].toString(),
                    nome = usuario[Usuarios.nome],
                    email = usuario[Usuarios.email],
                    perfil = usuario[Usuarios.perfil],
                    lojaId = usuario[Usuarios.lojaId].toString()
                )
            ))
            
        } catch (e: Exception) {
            call.application.log.error("Login error", e)
            call.respond(HttpStatusCode.InternalServerError, LoginResponse(
                success = false,
                message = "Erro interno: ${e.message}"
            ))
        }
    }
    
    // Protected routes
    authenticate("auth-jwt") {
        
        // GET /api/auth/me - Get current user info
        get("/api/auth/me") {
            val principal = call.principal<JWTPrincipal>()!!
            
            val usuario = transaction {
                Usuarios.select { Usuarios.id eq java.util.UUID.fromString(principal.getUserId()) }
                    .singleOrNull()
            }
            
            if (usuario == null) {
                call.respond(HttpStatusCode.NotFound, mapOf("error" to "Usuário não encontrado"))
                return@get
            }
            
            call.respond(UsuarioDTO(
                id = usuario[Usuarios.id].toString(),
                nome = usuario[Usuarios.nome],
                email = usuario[Usuarios.email],
                perfil = usuario[Usuarios.perfil],
                lojaId = usuario[Usuarios.lojaId].toString()
            ))
        }
        
        // POST /api/auth/logout - Logout (client-side token deletion)
        post("/api/auth/logout") {
            // JWT is stateless, so logout is handled client-side
            // Here we just log the action
            val principal = call.principal<JWTPrincipal>()!!
            call.application.log.info("User ${principal.getUserId()} logged out")
            call.respond(mapOf("success" to true, "message" to "Logout realizado"))
        }
        
        // POST /api/auth/users - Create new user (admin only)
        post("/api/auth/users") {
            val principal = call.principal<JWTPrincipal>()!!
            
            // Check if admin
            if (principal.getPerfil() != "admin" && principal.getPerfil() != "gerente") {
                call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Apenas admin/gerente pode criar usuários"))
                return@post
            }
            
            try {
                val request = call.receive<CreateUsuarioRequest>()
                
                // Validate perfil
                val validPerfis = listOf("cliente_mesa", "garcom", "cheff", "caixa", "gerente", "admin")
                if (request.perfil !in validPerfis) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Perfil inválido"))
                    return@post
                }
                
                // Check if email already exists
                val existingUser = transaction {
                    Usuarios.select { 
                        (Usuarios.email eq request.email) and 
                        (Usuarios.lojaId eq java.util.UUID.fromString(principal.getLojaId()))
                    }.singleOrNull()
                }
                
                if (existingUser != null) {
                    call.respond(HttpStatusCode.Conflict, mapOf("error" to "Email já cadastrado"))
                    return@post
                }
                
                // Hash password
                val senhaHash = BCrypt.hashpw(request.senha, BCrypt.gensalt())
                
                // Create user
                val newUserId = transaction {
                    Usuarios.insert {
                        it[lojaId] = java.util.UUID.fromString(principal.getLojaId())
                        it[email] = request.email
                        it[nome] = request.nome
                        it[perfil] = request.perfil
                        it[Usuarios.senhaHash] = senhaHash
                        it[telefone] = request.telefone
                        it[ativo] = true
                    } get Usuarios.id
                }
                
                call.respond(HttpStatusCode.Created, mapOf(
                    "success" to true,
                    "userId" to newUserId.toString(),
                    "message" to "Usuário criado com sucesso"
                ))
                
            } catch (e: Exception) {
                call.application.log.error("Create user error", e)
                call.respond(HttpStatusCode.InternalServerError, mapOf("error" to e.message))
            }
        }
        
        // GET /api/auth/users - List users (admin/gerente only)
        get("/api/auth/users") {
            val principal = call.principal<JWTPrincipal>()!!
            
            if (principal.getPerfil() != "admin" && principal.getPerfil() != "gerente") {
                call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Acesso negado"))
                return@get
            }
            
            val usuarios = transaction {
                Usuarios.select { 
                    Usuarios.lojaId eq java.util.UUID.fromString(principal.getLojaId())
                }.map { row ->
                    UsuarioDTO(
                        id = row[Usuarios.id].toString(),
                        nome = row[Usuarios.nome],
                        email = row[Usuarios.email],
                        perfil = row[Usuarios.perfil],
                        lojaId = row[Usuarios.lojaId].toString()
                    )
                }
            }
            
            call.respond(mapOf("success" to true, "data" to usuarios))
        }
    }
}
