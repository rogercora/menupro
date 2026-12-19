package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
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
import org.mindrot.jbcrypt.BCrypt
import java.time.Instant
import java.util.UUID

fun Route.authRoutes() {

    // POST /api/auth/login - Login with email and password
    post("/api/auth/login") {
        try {
            val request = call.receive<LoginRequest>()
            val emailNormalized = request.email.trim().lowercase()

            val usuario = dbQuery {
                Usuarios.selectAll()
                    .where { (Usuarios.email.lowerCase() eq emailNormalized) and (Usuarios.ativo eq true) }
                    .singleOrNull()
            }

            val senhaHash = usuario?.get(Usuarios.senhaHash)
            if (usuario == null || senhaHash == null || !BCrypt.checkpw(request.senha, senhaHash)) {
                call.respond(
                    HttpStatusCode.Unauthorized,
                    LoginResponse(success = false, message = "Email ou senha inválidos")
                )
                return@post
            }

            dbQuery {
                Usuarios.update({ Usuarios.id eq usuario[Usuarios.id] }) {
                    it[ultimoAcesso] = Instant.now()
                }
            }

            val claims = JWTClaims(
                userId = usuario[Usuarios.id].toString(),
                lojaId = usuario[Usuarios.lojaId].toString(),
                perfil = usuario[Usuarios.perfil],
                nome = usuario[Usuarios.nome]
            )

            val token = JWTConfig.generateToken(claims)

            call.respond(
                LoginResponse(
                    success = true,
                    token = token,
                    usuario = UsuarioDTO(
                        id = usuario[Usuarios.id].toString(),
                        nome = usuario[Usuarios.nome],
                        email = usuario[Usuarios.email],
                        perfil = usuario[Usuarios.perfil],
                        lojaId = usuario[Usuarios.lojaId].toString()
                    )
                )
            )
        } catch (e: Exception) {
            call.application.log.error("Login error", e)
            call.respond(
                HttpStatusCode.InternalServerError,
                LoginResponse(success = false, message = "Erro interno ao autenticar")
            )
        }
    }

    // Protected routes
    authenticate("auth-jwt") {

        // GET /api/auth/me - Get current authenticated user info
        get("/api/auth/me") {
            val principal = call.principal<JWTPrincipal>()
                ?: return@get call.respond(
                    HttpStatusCode.Unauthorized,
                    ApiResponse<UsuarioDTO>(success = false, error = "Não autenticado")
                )

            val userId = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                ?: return@get call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<UsuarioDTO>(success = false, error = "ID de usuário inválido")
                )

            val usuario = dbQuery {
                Usuarios.selectAll()
                    .where { (Usuarios.id eq userId) and (Usuarios.ativo eq true) }
                    .singleOrNull()
            }

            if (usuario == null) {
                call.respond(
                    HttpStatusCode.NotFound,
                    ApiResponse<UsuarioDTO>(success = false, error = "Usuário não encontrado")
                )
                return@get
            }

            call.respond(
                ApiResponse(
                    success = true,
                    data = UsuarioDTO(
                        id = usuario[Usuarios.id].toString(),
                        nome = usuario[Usuarios.nome],
                        email = usuario[Usuarios.email],
                        perfil = usuario[Usuarios.perfil],
                        lojaId = usuario[Usuarios.lojaId].toString()
                    )
                )
            )
        }

        // POST /api/auth/logout - Logout
        post("/api/auth/logout") {
            val principal = call.principal<JWTPrincipal>()
            call.application.log.info("User logged out: ${principal?.getUserId()}")

            call.respond(
                ApiResponse(
                    success = true,
                    data = mapOf("status" to "logged_out"),
                    message = "Logout realizado com sucesso"
                )
            )
        }

        // POST /api/auth/users - Create new user (admin or gerente only)
        post("/api/auth/users") {
            val principal = call.requireRoles("admin", "gerente") ?: return@post

            try {
                val request = call.receive<CreateUsuarioRequest>()
                val emailNormalized = request.email.trim().lowercase()

                if (request.perfil !in VALID_PERFIS) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<UsuarioDTO>(success = false, error = "Perfil inválido: ${request.perfil}")
                    )
                    return@post
                }

                if (request.perfil == "admin" && principal.getPerfil() != "admin") {
                    call.respond(
                        HttpStatusCode.Forbidden,
                        ApiResponse<UsuarioDTO>(success = false, error = "Apenas admin pode criar outro admin")
                    )
                    return@post
                }

                val lojaUuid = UUID.fromString(principal.getLojaId())

                val existingUser = dbQuery {
                    Usuarios.selectAll()
                        .where {
                            (Usuarios.lojaId eq lojaUuid) and
                                (Usuarios.email.lowerCase() eq emailNormalized)
                        }
                        .singleOrNull()
                }

                if (existingUser != null) {
                    call.respond(
                        HttpStatusCode.Conflict,
                        ApiResponse<UsuarioDTO>(success = false, error = "Email já cadastrado")
                    )
                    return@post
                }

                val hashedPassword = BCrypt.hashpw(request.senha, BCrypt.gensalt(10))
                val newUserId = UUID.randomUUID()
                val now = Instant.now()

                dbQuery {
                    Usuarios.insert {
                        it[id] = newUserId
                        it[lojaId] = lojaUuid
                        it[nome] = request.nome.trim()
                        it[email] = emailNormalized
                        it[senhaHash] = hashedPassword
                        it[perfil] = request.perfil
                        it[telefone] = request.telefone
                        it[ativo] = true
                        it[createdAt] = now
                        it[updatedAt] = now
                    }
                }

                call.respond(
                    HttpStatusCode.Created,
                    ApiResponse(
                        success = true,
                        data = UsuarioDTO(
                            id = newUserId.toString(),
                            nome = request.nome.trim(),
                            email = emailNormalized,
                            perfil = request.perfil,
                            lojaId = lojaUuid.toString()
                        ),
                        message = "Usuário criado com sucesso"
                    )
                )
            } catch (e: Exception) {
                call.application.log.error("Error creating user", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<UsuarioDTO>(success = false, error = "Erro ao criar usuário")
                )
            }
        }

        // GET /api/auth/users - List users in store (admin or gerente only)
        get("/api/auth/users") {
            val principal = call.requireRoles("admin", "gerente") ?: return@get
            val lojaUuid = UUID.fromString(principal.getLojaId())

            val usuarios = dbQuery {
                Usuarios.selectAll()
                    .where { Usuarios.lojaId eq lojaUuid }
                    .map { row ->
                        UsuarioDTO(
                            id = row[Usuarios.id].toString(),
                            nome = row[Usuarios.nome],
                            email = row[Usuarios.email],
                            perfil = row[Usuarios.perfil],
                            lojaId = row[Usuarios.lojaId].toString()
                        )
                    }
            }

            call.respond(ApiResponse(success = true, data = usuarios))
        }
    }
}
