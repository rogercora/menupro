package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Entregadores
import com.menupro.server.database.tables.SessoesRefresh
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.plugins.STORE_MANAGED_PERFIS
import com.menupro.server.plugins.SessionSecurityGuard
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.requireRoles
import com.menupro.server.plugins.validatePasswordStrength
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.mindrot.jbcrypt.BCrypt
import java.time.Instant
import java.util.*

@Serializable
data class UserResponse(
    val id: String,
    val nome: String,
    val email: String,
    val perfil: String,
    val ativo: Boolean,
    val recebeGorjeta: Boolean = false,
    val acessoEstoque: Boolean = false
)

@Serializable
data class CreateUserRequest(
    val nome: String,
    val email: String,
    val senha: String,
    val perfil: String,
    val recebeGorjeta: Boolean? = null,
    val acessoEstoque: Boolean? = null
)

@Serializable
data class UpdateUserRequest(
    val nome: String,
    val email: String,
    val perfil: String,
    val ativo: Boolean,
    val recebeGorjeta: Boolean? = null,
    val acessoEstoque: Boolean? = null
)

@Serializable
data class ApiGenericResponse(
    val success: Boolean,
    val message: String? = null,
    val error: String? = null,
    val data: Map<String, String>? = null
)

@Serializable
data class UsersListResponse(
    val success: Boolean,
    val data: List<UserResponse>? = null,
    val error: String? = null
)

@Serializable
data class UserSingleResponse(
    val success: Boolean,
    val data: UserResponse? = null,
    val error: String? = null
)

fun Route.usuariosRoutes() {
    authenticate("auth-jwt") {
        route("/api/usuarios") {

            // GET all users (scoped by loja, admin/gerente only)
            get {
                val principal = call.requireRoles("admin", "gerente") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val users = dbQuery {
                        val tipParticipantIds = resolveActiveTipParticipants(lojaUuid)
                            .map { it[Usuarios.id].value.toString() }
                            .toSet()

                        Usuarios.selectAll()
                            .where {
                                (Usuarios.lojaId eq lojaUuid) and
                                    (Usuarios.perfil notInList listOf("super_admin", "admin_rede"))
                            }
                            .orderBy(Usuarios.nome)
                            .map { row ->
                                val idStr = row[Usuarios.id].toString()
                                val perfilRow = row[Usuarios.perfil]
                                UserResponse(
                                    id = idStr,
                                    nome = row[Usuarios.nome],
                                    email = row[Usuarios.email] ?: "",
                                    perfil = perfilRow,
                                    ativo = row[Usuarios.ativo],
                                    recebeGorjeta = idStr in tipParticipantIds,
                                    acessoEstoque = (perfilRow == "admin" || perfilRow == "gerente" || row[Usuarios.acessoEstoque])
                                )
                            }
                    }
                    call.respond(UsersListResponse(success = true, data = users))
                } catch (e: Exception) {
                    call.application.log.error("Error listing users", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        UsersListResponse(success = false, error = "Erro ao listar usuários")
                    )
                }
            }

            // GET user by ID
            get("/{id}") {
                val principal = call.requireRoles("admin", "gerente") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@get call.respond(
                        HttpStatusCode.BadRequest,
                        UserSingleResponse(success = false, error = "ID inválido")
                    )

                try {
                    val user = dbQuery {
                        val tipParticipantIds = resolveActiveTipParticipants(lojaUuid)
                            .map { it[Usuarios.id].value.toString() }
                            .toSet()

                        Usuarios.selectAll()
                            .where {
                                (Usuarios.id eq userUuid) and
                                    (Usuarios.lojaId eq lojaUuid) and
                                    (Usuarios.perfil notInList listOf("super_admin", "admin_rede"))
                            }
                            .singleOrNull()
                            ?.let { row ->
                                val idStr = row[Usuarios.id].toString()
                                val perfilRow = row[Usuarios.perfil]
                                UserResponse(
                                    id = idStr,
                                    nome = row[Usuarios.nome],
                                    email = row[Usuarios.email] ?: "",
                                    perfil = perfilRow,
                                    ativo = row[Usuarios.ativo],
                                    recebeGorjeta = idStr in tipParticipantIds,
                                    acessoEstoque = (perfilRow == "admin" || perfilRow == "gerente" || row[Usuarios.acessoEstoque])
                                )
                            }
                    }

                    if (user != null) {
                        call.respond(UserSingleResponse(success = true, data = user))
                    } else {
                        call.respond(
                            HttpStatusCode.NotFound,
                            UserSingleResponse(success = false, error = "Usuário não encontrado")
                        )
                    }
                } catch (e: Exception) {
                    call.application.log.error("Error fetching user", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        UserSingleResponse(success = false, error = "Erro ao buscar usuário")
                    )
                }
            }

            // POST create user (parameterized Exposed insert — zero SQL injection)
            post {
                val principal = call.requireRoles("admin", "gerente") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val request = call.receive<CreateUserRequest>()
                    val emailNormalized = request.email.trim().lowercase()

                    if (request.nome.isBlank() || emailNormalized.isBlank()) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiGenericResponse(
                                success = false,
                                error = "Nome e email são obrigatórios"
                            )
                        )
                        return@post
                    }

                    val pwdError = validatePasswordStrength(request.senha)
                    if (pwdError != null) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiGenericResponse(
                                success = false,
                                error = pwdError
                            )
                        )
                        return@post
                    }

                    if (request.perfil !in STORE_MANAGED_PERFIS) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiGenericResponse(success = false, error = "Perfil inválido: ${request.perfil}")
                        )
                        return@post
                    }

                    if (request.perfil == "admin" && principal.getPerfil() != "admin") {
                        call.respond(
                            HttpStatusCode.Forbidden,
                            ApiGenericResponse(success = false, error = "Apenas admin pode criar usuário admin")
                        )
                        return@post
                    }

                    val exists = dbQuery {
                        Usuarios.selectAll()
                            .where { Usuarios.email.lowerCase() eq emailNormalized }
                            .count() > 0
                    }

                    if (exists) {
                        call.respond(
                            HttpStatusCode.Conflict,
                            ApiGenericResponse(success = false, message = "Email já cadastrado", error = "Email já cadastrado")
                        )
                        return@post
                    }

                    val userId = UUID.randomUUID()
                    val senhaHashValue = BCrypt.hashpw(request.senha, BCrypt.gensalt(10))
                    val now = Instant.now()
                    val stockAccessFlag = when (request.perfil) {
                        "admin", "gerente" -> true
                        else -> request.acessoEstoque ?: false
                    }

                    dbQuery {
                        Usuarios.insert {
                            it[id] = userId
                            it[lojaId] = lojaUuid
                            it[nome] = request.nome.trim()
                            it[email] = emailNormalized
                            it[perfil] = request.perfil
                            it[senhaHash] = senhaHashValue
                            it[ativo] = true
                            it[acessoEstoque] = stockAccessFlag
                            it[createdAt] = now
                            it[updatedAt] = now
                        }
                        if (request.perfil == "entregador") {
                            val hasCourier = Entregadores.selectAll()
                                .where { (Entregadores.lojaId eq lojaUuid) and (Entregadores.usuarioId eq userId) }
                                .count() > 0
                            if (!hasCourier) {
                                Entregadores.insert {
                                    it[lojaId] = lojaUuid
                                    it[usuarioId] = userId
                                    it[nome] = request.nome.trim()
                                    it[email] = emailNormalized
                                    it[telefone] = "A definir"
                                    it[tipoVeiculo] = "Moto"
                                    it[ativo] = true
                                    it[disponivel] = true
                                    it[disponivelDesde] = now
                                    it[maxPedidosSimultaneos] = 3
                                    it[createdAt] = now
                                    it[updatedAt] = now
                                }
                            }
                        }
                        val shouldReceiveTips = request.recebeGorjeta ?: (request.perfil == "garcom")
                        if (request.recebeGorjeta != null || shouldReceiveTips) {
                            setUserTipEligibility(
                                lojaUuid = lojaUuid,
                                userId = userId.toString(),
                                receivesTips = shouldReceiveTips,
                                updatedBy = null,
                                actorNome = "Sistema",
                                actorPerfil = principal.getPerfil()
                            )
                        }
                    }

                    call.respond(
                        HttpStatusCode.Created,
                        ApiGenericResponse(
                            success = true,
                            message = "Usuário criado",
                            data = mapOf("id" to userId.toString())
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error creating user", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiGenericResponse(success = false, error = "Erro ao criar usuário")
                    )
                }
            }

            // PUT update user (parameterized Exposed update — zero SQL injection)
            put("/{id}") {
                val principal = call.requireRoles("admin", "gerente") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiGenericResponse(success = false, error = "ID inválido")
                    )

                try {
                    val request = call.receive<UpdateUserRequest>()
                    val emailNormalized = request.email.trim().lowercase()

                    if (request.perfil !in STORE_MANAGED_PERFIS) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiGenericResponse(success = false, error = "Perfil inválido: ${request.perfil}")
                        )
                        return@put
                    }

                    val target = dbQuery {
                        Usuarios.selectAll()
                            .where {
                                (Usuarios.id eq userUuid) and
                                    (Usuarios.lojaId eq lojaUuid) and
                                    (Usuarios.perfil notInList listOf("super_admin", "admin_rede"))
                            }
                            .singleOrNull()
                    } ?: return@put call.respond(
                        HttpStatusCode.NotFound,
                        ApiGenericResponse(success = false, error = "Usuário não encontrado")
                    )

                    val emailConflict = dbQuery {
                        Usuarios.selectAll()
                            .where {
                                (Usuarios.email.lowerCase() eq emailNormalized) and
                                    (Usuarios.id neq userUuid)
                            }
                            .count() > 0
                    }
                    if (emailConflict) {
                        call.respond(
                            HttpStatusCode.Conflict,
                            ApiGenericResponse(success = false, message = "Email já cadastrado", error = "Email já cadastrado")
                        )
                        return@put
                    }

                    if ((target[Usuarios.perfil] == "admin" || request.perfil == "admin") &&
                        principal.getPerfil() != "admin"
                    ) {
                        call.respond(
                            HttpStatusCode.Forbidden,
                            ApiGenericResponse(success = false, error = "Apenas admin pode alterar usuários admin")
                        )
                        return@put
                    }

                    val updatedStockAccess = when (request.perfil) {
                        "admin", "gerente" -> true
                        else -> request.acessoEstoque ?: target[Usuarios.acessoEstoque]
                    }

                    dbQuery {
                        Usuarios.update({ (Usuarios.id eq userUuid) and (Usuarios.lojaId eq lojaUuid) }) {
                            it[nome] = request.nome.trim()
                            it[email] = emailNormalized
                            it[perfil] = request.perfil
                            it[ativo] = request.ativo
                            it[acessoEstoque] = updatedStockAccess
                            it[updatedAt] = Instant.now()
                        }
                        if (request.perfil == "entregador") {
                            val now = Instant.now()
                            val hasCourier = Entregadores.selectAll()
                                .where { (Entregadores.lojaId eq lojaUuid) and (Entregadores.usuarioId eq userUuid) }
                                .count() > 0
                            if (!hasCourier) {
                                Entregadores.insert {
                                    it[lojaId] = lojaUuid
                                    it[usuarioId] = userUuid
                                    it[nome] = request.nome.trim()
                                    it[email] = emailNormalized
                                    it[telefone] = "A definir"
                                    it[tipoVeiculo] = "Moto"
                                    it[ativo] = true
                                    it[disponivel] = true
                                    it[disponivelDesde] = now
                                    it[maxPedidosSimultaneos] = 3
                                    it[createdAt] = now
                                    it[updatedAt] = now
                                }
                            }
                        }
                        if (request.recebeGorjeta != null) {
                            setUserTipEligibility(
                                lojaUuid = lojaUuid,
                                userId = userUuid.toString(),
                                receivesTips = request.recebeGorjeta,
                                updatedBy = null,
                                actorNome = "Sistema",
                                actorPerfil = principal.getPerfil()
                            )
                        }
                        if (!request.ativo) {
                            SessoesRefresh.update({
                                (SessoesRefresh.usuarioId eq userUuid) and (SessoesRefresh.lojaId eq lojaUuid)
                            }) {
                                it[revogado] = true
                            }
                        }
                    }

                    if (!request.ativo) {
                        SessionSecurityGuard.invalidateUser(userUuid)
                    }

                    call.respond(ApiGenericResponse(success = true, message = "Usuário atualizado"))
                } catch (e: Exception) {
                    call.application.log.error("Error updating user", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiGenericResponse(success = false, error = "Erro ao atualizar usuário")
                    )
                }
            }

            // DELETE user (soft-safe: blocks gerente from deleting admin)
            delete("/{id}") {
                val principal = call.requireRoles("admin", "gerente") ?: return@delete
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@delete call.respond(
                        HttpStatusCode.BadRequest,
                        ApiGenericResponse(success = false, error = "ID inválido")
                    )

                try {
                    val target = dbQuery {
                        Usuarios.selectAll()
                            .where {
                                (Usuarios.id eq userUuid) and
                                    (Usuarios.lojaId eq lojaUuid) and
                                    (Usuarios.perfil notInList listOf("super_admin", "admin_rede"))
                            }
                            .singleOrNull()
                    } ?: return@delete call.respond(
                        HttpStatusCode.NotFound,
                        ApiGenericResponse(success = false, error = "Usuário não encontrado")
                    )

                    if (target[Usuarios.perfil] == "admin" && principal.getPerfil() != "admin") {
                        call.respond(
                            HttpStatusCode.Forbidden,
                            ApiGenericResponse(success = false, error = "Apenas admin pode excluir usuário admin")
                        )
                        return@delete
                    }

                    val deleted = dbQuery {
                        Usuarios.deleteWhere { (Usuarios.id eq userUuid) and (Usuarios.lojaId eq lojaUuid) }
                    }

                    if (deleted > 0) {
                        SessionSecurityGuard.invalidateUser(userUuid)
                        call.respond(ApiGenericResponse(success = true, message = "Usuário excluído"))
                    } else {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ApiGenericResponse(success = false, error = "Usuário não encontrado")
                        )
                    }
                } catch (e: Exception) {
                    call.application.log.error("Error deleting user", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiGenericResponse(success = false, error = "Erro ao excluir usuário")
                    )
                }
            }
        }
    }
}
