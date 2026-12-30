package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Lojas
import com.menupro.server.database.tables.Organizacoes
import com.menupro.server.database.tables.SessoesRefresh
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.*
import com.menupro.server.plugins.*
import com.menupro.server.services.parseAllowedZoneIds
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.sql.*
import org.mindrot.jbcrypt.BCrypt
import java.time.Duration
import java.time.Instant
import java.util.UUID

fun Route.authRoutes() {

    // POST /api/auth/login - Login with email and password (rate-limited)
    post("/api/auth/login") {
        try {
            val request = call.receive<LoginRequest>()
            val emailNormalized = request.email.trim().lowercase()
            val clientIp = call.clientIpAddress()

            val retryAfter = LoginRateLimiter.checkRetryAfterSeconds(clientIp, emailNormalized)
            if (retryAfter != null) {
                call.response.header(HttpHeaders.RetryAfter, retryAfter.toString())
                call.respond(
                    HttpStatusCode.TooManyRequests,
                    LoginResponse(
                        success = false,
                        message = "Muitas tentativas de login. Tente novamente em ${retryAfter}s."
                    )
                )
                return@post
            }

            val usuario = dbQuery {
                val userRow = Usuarios
                    .selectAll()
                    .where {
                        (Usuarios.email.lowerCase() eq emailNormalized) and
                            (Usuarios.ativo eq true)
                    }
                    .singleOrNull() ?: return@dbQuery null

                val perfil = userRow[Usuarios.perfil]
                val allowed = when (perfil) {
                    "super_admin" -> true
                    "admin_rede" -> {
                        val orgUuid = userRow[Usuarios.organizacaoId]
                        orgUuid != null && Organizacoes.selectAll()
                            .where { (Organizacoes.id eq orgUuid) and (Organizacoes.ativa eq true) }
                            .count() > 0
                    }
                    else -> {
                        val storeUuid = userRow[Usuarios.lojaId]
                        Lojas.selectAll()
                            .where { (Lojas.id eq storeUuid) and (Lojas.ativa eq true) }
                            .count() > 0
                    }
                }
                if (allowed) userRow else null
            }

            val senhaHash = usuario?.get(Usuarios.senhaHash)
            if (usuario == null || senhaHash == null || !BCrypt.checkpw(request.senha, senhaHash)) {
                LoginRateLimiter.recordFailure(clientIp, emailNormalized)
                call.respond(
                    HttpStatusCode.Unauthorized,
                    LoginResponse(success = false, message = "Email ou senha inválidos")
                )
                return@post
            }

            LoginRateLimiter.clearSuccess(clientIp, emailNormalized)

            val userUuid = usuario[Usuarios.id].value
            val lojaUuid = usuario[Usuarios.lojaId]
            val userPerfil = usuario[Usuarios.perfil]
            val userOrgUuid = usuario[Usuarios.organizacaoId]
            val isNetworkOwner = userPerfil == "admin_rede"
            val userStockAccess = userPerfil == "admin" || userPerfil == "gerente" || usuario[Usuarios.acessoEstoque]
            val resolvedModules = resolveUserModulesMap(
                perfil = userPerfil,
                acessoEstoque = userStockAccess,
                rawJson = usuario[Usuarios.modulosPermitidos]
            )
            val resolvedZones = if (userPerfil == "admin" || userPerfil == "gerente") {
                listOf("*")
            } else {
                parseAllowedZoneIds(usuario[Usuarios.estoqueZonasPermitidas])
            }
            val now = Instant.now()
            val refreshToken = generateSecureTokenHex(32)
            val refreshHash = sha256Hex(refreshToken)
            val refreshExpiresAt = now.plus(Duration.ofDays(JWTConfig.refreshExpirationDays))

            dbQuery {
                Usuarios.update({ Usuarios.id eq userUuid }) {
                    it[ultimoAcesso] = now
                }
                SessoesRefresh.insert {
                    it[id] = UUID.randomUUID()
                    it[usuarioId] = userUuid
                    it[lojaId] = lojaUuid
                    it[perfilSessao] = userPerfil
                    it[tokenHash] = refreshHash
                    it[revogado] = false
                    it[expiraEm] = refreshExpiresAt
                    it[createdAt] = now
                }
            }

            val claims = JWTClaims(
                userId = userUuid.toString(),
                lojaId = lojaUuid.toString(),
                perfil = userPerfil,
                nome = usuario[Usuarios.nome],
                orgId = userOrgUuid?.toString(),
                isNetworkOwner = isNetworkOwner
            )

            val token = JWTConfig.generateToken(claims)

            call.respond(
                LoginResponse(
                    success = true,
                    token = token,
                    refreshToken = refreshToken,
                    usuario = UsuarioDTO(
                        id = userUuid.toString(),
                        nome = usuario[Usuarios.nome],
                        email = usuario[Usuarios.email],
                        perfil = userPerfil,
                        lojaId = lojaUuid.toString(),
                        organizacaoId = userOrgUuid?.toString(),
                        isNetworkOwner = isNetworkOwner,
                        cargoId = usuario[Usuarios.cargoId]?.toString(),
                        cargoNome = usuario[Usuarios.cargoNome],
                        acessoEstoque = (resolvedModules["estoque"] == true || userStockAccess),
                        modulosPermitidos = resolvedModules,
                        estoqueZonasPermitidas = resolvedZones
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

    // POST /api/auth/refresh - Rotate refresh token and issue a fresh access JWT
    post("/api/auth/refresh") {
        try {
            val request = call.receive<RefreshTokenRequest>()
            val rawRefresh = request.refreshToken.trim()
            if (rawRefresh.length < 32) {
                call.respond(
                    HttpStatusCode.Unauthorized,
                    LoginResponse(success = false, message = "Refresh token inválido")
                )
                return@post
            }

            val incomingHash = sha256Hex(rawRefresh)
            val now = Instant.now()
            val newRefreshToken = generateSecureTokenHex(32)
            val newRefreshHash = sha256Hex(newRefreshToken)
            val newRefreshExpiresAt = now.plus(Duration.ofDays(JWTConfig.refreshExpirationDays))

            val rotatedUser = dbQuery {
                val sessionRow = SessoesRefresh.selectAll()
                    .where {
                        (SessoesRefresh.tokenHash eq incomingHash) and
                            (SessoesRefresh.revogado eq false) and
                            (SessoesRefresh.expiraEm greater now)
                    }
                    .singleOrNull() ?: return@dbQuery null

                val sessionId = sessionRow[SessoesRefresh.id].value
                val userUuid = sessionRow[SessoesRefresh.usuarioId]
                val lojaUuid = sessionRow[SessoesRefresh.lojaId]
                val storedSessionPerfil = sessionRow[SessoesRefresh.perfilSessao]

                val activeUser = Usuarios.selectAll()
                    .where {
                        (Usuarios.id eq userUuid) and
                            (Usuarios.ativo eq true)
                    }
                    .singleOrNull()

                val dbPerfil = activeUser?.get(Usuarios.perfil)
                val userOrgUuid = activeUser?.get(Usuarios.organizacaoId)
                val effectivePerfil = storedSessionPerfil?.takeIf { it in VALID_PERFIS } ?: dbPerfil

                val accessAllowed = if (activeUser == null || effectivePerfil == null) {
                    false
                } else {
                    when (dbPerfil) {
                        "super_admin" -> effectivePerfil == "super_admin"
                        "admin_rede" -> {
                            val orgActive = userOrgUuid != null && Organizacoes.selectAll()
                                .where { (Organizacoes.id eq userOrgUuid) and (Organizacoes.ativa eq true) }
                                .count() > 0
                            if (!orgActive) false
                            else when (effectivePerfil) {
                                "admin_rede" -> true
                                "admin" -> Lojas.selectAll()
                                    .where {
                                        (Lojas.id eq lojaUuid) and
                                            (Lojas.organizacaoId eq userOrgUuid) and
                                            (Lojas.ativa eq true)
                                    }
                                    .count() > 0
                                else -> false
                            }
                        }
                        else -> {
                            activeUser[Usuarios.lojaId] == lojaUuid &&
                                effectivePerfil == dbPerfil &&
                                Lojas.selectAll()
                                    .where { (Lojas.id eq lojaUuid) and (Lojas.ativa eq true) }
                                    .count() > 0
                        }
                    }
                }

                if (activeUser == null || !accessAllowed || effectivePerfil == null) {
                    SessoesRefresh.update({ SessoesRefresh.id eq sessionId }) {
                        it[revogado] = true
                    }
                    return@dbQuery null
                }

                // Atomic single-use rotation
                val revokedCount = SessoesRefresh.update({
                    (SessoesRefresh.id eq sessionId) and (SessoesRefresh.revogado eq false)
                }) {
                    it[revogado] = true
                }
                if (revokedCount == 0) return@dbQuery null

                SessoesRefresh.insert {
                    it[id] = UUID.randomUUID()
                    it[usuarioId] = userUuid
                    it[lojaId] = lojaUuid
                    it[perfilSessao] = effectivePerfil
                    it[tokenHash] = newRefreshHash
                    it[revogado] = false
                    it[expiraEm] = newRefreshExpiresAt
                    it[createdAt] = now
                }

                val refreshedStock = effectivePerfil == "admin" || effectivePerfil == "gerente" || activeUser[Usuarios.acessoEstoque]
                val refreshedMods = resolveUserModulesMap(
                    perfil = effectivePerfil,
                    acessoEstoque = refreshedStock,
                    rawJson = activeUser[Usuarios.modulosPermitidos]
                )
                val refreshedZones = if (effectivePerfil == "admin" || effectivePerfil == "gerente") {
                    listOf("*")
                } else {
                    parseAllowedZoneIds(activeUser[Usuarios.estoqueZonasPermitidas])
                }
                UsuarioDTO(
                    id = userUuid.toString(),
                    nome = activeUser[Usuarios.nome],
                    email = activeUser[Usuarios.email],
                    perfil = effectivePerfil,
                    lojaId = lojaUuid.toString(),
                    organizacaoId = userOrgUuid?.toString(),
                    isNetworkOwner = (dbPerfil == "admin_rede"),
                    cargoId = activeUser[Usuarios.cargoId]?.toString(),
                    cargoNome = activeUser[Usuarios.cargoNome],
                    acessoEstoque = (refreshedMods["estoque"] == true || refreshedStock),
                    modulosPermitidos = refreshedMods,
                    estoqueZonasPermitidas = refreshedZones
                )
            }

            if (rotatedUser == null) {
                call.respond(
                    HttpStatusCode.Unauthorized,
                    LoginResponse(success = false, message = "Sessão expirada ou revogada")
                )
                return@post
            }

            val newAccessToken = JWTConfig.generateToken(
                JWTClaims(
                    userId = rotatedUser.id,
                    lojaId = rotatedUser.lojaId,
                    perfil = rotatedUser.perfil,
                    nome = rotatedUser.nome,
                    orgId = rotatedUser.organizacaoId,
                    isNetworkOwner = rotatedUser.isNetworkOwner
                )
            )

            call.respond(
                LoginResponse(
                    success = true,
                    token = newAccessToken,
                    refreshToken = newRefreshToken,
                    usuario = rotatedUser
                )
            )
        } catch (e: Exception) {
            call.application.log.error("Refresh token error", e)
            call.respond(
                HttpStatusCode.Unauthorized,
                LoginResponse(success = false, message = "Não foi possível renovar a sessão")
            )
        }
    }

    // Protected routes
    authenticate("auth-jwt") {

        // POST /api/auth/ws-ticket - Issue short-lived single-use ticket for browser/PWA WebSockets
        post("/api/auth/ws-ticket") {
            val principal = call.principal<JWTPrincipal>()
                ?: return@post call.respond(
                    HttpStatusCode.Unauthorized,
                    ApiResponse<Map<String, String>>(success = false, error = "Não autenticado")
                )

            val ticket = WsTicketStore.issue(
                userId = principal.getUserId(),
                lojaId = principal.getLojaId(),
                perfil = principal.getPerfil(),
                nome = principal.getNome(),
                jti = principal.getJti()
            )

            call.respond(
                ApiResponse(
                    success = true,
                    data = mapOf(
                        "ticket" to ticket,
                        "expiresInSeconds" to "30"
                    )
                )
            )
        }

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

            val mePerfil = principal.getPerfil()
            val meStock = mePerfil == "admin" || mePerfil == "gerente" || usuario[Usuarios.acessoEstoque]
            val meMods = resolveUserModulesMap(
                perfil = mePerfil,
                acessoEstoque = meStock,
                rawJson = usuario[Usuarios.modulosPermitidos]
            )
            val meZones = if (mePerfil == "admin" || mePerfil == "gerente") {
                listOf("*")
            } else {
                parseAllowedZoneIds(usuario[Usuarios.estoqueZonasPermitidas])
            }
            call.respond(
                ApiResponse(
                    success = true,
                    data = UsuarioDTO(
                        id = usuario[Usuarios.id].toString(),
                        nome = usuario[Usuarios.nome],
                        email = usuario[Usuarios.email],
                        perfil = mePerfil,
                        lojaId = principal.getLojaId(),
                        organizacaoId = principal.getOrgId() ?: usuario[Usuarios.organizacaoId]?.toString(),
                        isNetworkOwner = principal.isNetworkOwner() || usuario[Usuarios.perfil] == "admin_rede",
                        cargoId = usuario[Usuarios.cargoId]?.toString(),
                        cargoNome = usuario[Usuarios.cargoNome],
                        acessoEstoque = (meMods["estoque"] == true || meStock),
                        modulosPermitidos = meMods,
                        estoqueZonasPermitidas = meZones
                    )
                )
            )
        }

        // POST /api/auth/logout - Revoke current access JWT and optionally the device's refresh token
        post("/api/auth/logout") {
            val principal = call.principal<JWTPrincipal>()
            if (principal != null) {
                val jti = principal.getJti()
                val expMs = principal.payload.expiresAt?.time
                    ?: (System.currentTimeMillis() + JWTConfig.accessExpirationMs)
                SessionSecurityGuard.revokeJti(jti, expMs)

                val body = runCatching { call.receiveNullable<LogoutRequest>() }.getOrNull()
                val refreshToken = body?.refreshToken?.trim()?.takeIf { it.isNotBlank() }
                if (refreshToken != null) {
                    val tokenHash = sha256Hex(refreshToken)
                    dbQuery {
                        SessoesRefresh.update({
                            (SessoesRefresh.tokenHash eq tokenHash) and
                                (SessoesRefresh.usuarioId eq UUID.fromString(principal.getUserId()))
                        }) {
                            it[revogado] = true
                        }
                    }
                }
            }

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

                val pwdError = validatePasswordStrength(request.senha)
                if (pwdError != null) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<UsuarioDTO>(success = false, error = pwdError)
                    )
                    return@post
                }

                if (request.perfil !in STORE_MANAGED_PERFIS) {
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
                        .where { Usuarios.email.lowerCase() eq emailNormalized }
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
                    .where {
                        (Usuarios.lojaId eq lojaUuid) and
                            (Usuarios.perfil notInList listOf("super_admin", "admin_rede"))
                    }
                    .map { row ->
                        val rowPerfil = row[Usuarios.perfil]
                        val rowStock = rowPerfil == "admin" || rowPerfil == "gerente" || row[Usuarios.acessoEstoque]
                        val rowMods = resolveUserModulesMap(
                            perfil = rowPerfil,
                            acessoEstoque = rowStock,
                            rawJson = row[Usuarios.modulosPermitidos]
                        )
                        val rowZones = if (rowPerfil == "admin" || rowPerfil == "gerente") {
                            listOf("*")
                        } else {
                            parseAllowedZoneIds(row[Usuarios.estoqueZonasPermitidas])
                        }
                        UsuarioDTO(
                            id = row[Usuarios.id].toString(),
                            nome = row[Usuarios.nome],
                            email = row[Usuarios.email],
                            perfil = rowPerfil,
                            lojaId = row[Usuarios.lojaId].toString(),
                            cargoId = row[Usuarios.cargoId]?.toString(),
                            cargoNome = row[Usuarios.cargoNome],
                            acessoEstoque = (rowMods["estoque"] == true || rowStock),
                            modulosPermitidos = rowMods,
                            estoqueZonasPermitidas = rowZones
                        )
                    }
            }

            call.respond(ApiResponse(success = true, data = usuarios))
        }
    }
}
