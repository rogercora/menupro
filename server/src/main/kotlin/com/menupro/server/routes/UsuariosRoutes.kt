package com.menupro.server.routes

import com.menupro.server.database.tables.Usuarios
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.statements.api.ExposedBlob
import org.mindrot.jbcrypt.BCrypt
import java.util.*

@Serializable
data class UserResponse(
    val id: String,
    val nome: String,
    val email: String,
    val perfil: String,
    val ativo: Boolean
)

@Serializable
data class CreateUserRequest(
    val nome: String,
    val email: String,
    val senha: String,
    val perfil: String
)

@Serializable
data class UpdateUserRequest(
    val nome: String,
    val email: String,
    val perfil: String,
    val ativo: Boolean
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
    route("/api/usuarios") {
        
        // GET all users
        get {
            try {
                val users = transaction {
                    Usuarios.selectAll().map { row ->
                        UserResponse(
                            id = row[Usuarios.id].toString(),
                            nome = row[Usuarios.nome],
                            email = row[Usuarios.email] ?: "",
                            perfil = row[Usuarios.perfil],
                            ativo = row[Usuarios.ativo]
                        )
                    }
                }
                call.respond(UsersListResponse(success = true, data = users))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, UsersListResponse(success = false, error = e.message))
            }
        }
        
        // GET user by ID
        get("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@get call.respond(
                    HttpStatusCode.BadRequest, UserSingleResponse(success = false, error = "ID required")
                )
                
                val user = transaction {
                    Usuarios.select { Usuarios.id eq UUID.fromString(id) }.singleOrNull()?.let { row ->
                        UserResponse(
                            id = row[Usuarios.id].toString(),
                            nome = row[Usuarios.nome],
                            email = row[Usuarios.email] ?: "",
                            perfil = row[Usuarios.perfil],
                            ativo = row[Usuarios.ativo]
                        )
                    }
                }
                
                if (user != null) {
                    call.respond(UserSingleResponse(success = true, data = user))
                } else {
                    call.respond(HttpStatusCode.NotFound, UserSingleResponse(success = false, error = "User not found"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, UserSingleResponse(success = false, error = e.message))
            }
        }
        
        // POST create user
        post {
            try {
                val request = call.receive<CreateUserRequest>()
                
                // Check if email already exists
                val exists = transaction {
                    Usuarios.select { Usuarios.email eq request.email }.count() > 0
                }
                
                if (exists) {
                    call.respond(HttpStatusCode.Conflict, ApiGenericResponse(success = false, message = "Email já cadastrado"))
                    return@post
                }
                
                val userId = UUID.randomUUID()
                val senhaHash = BCrypt.hashpw(request.senha, BCrypt.gensalt())
                val defaultLojaId = UUID.fromString("00000000-0000-0000-0000-000000000001")
                
                transaction {
                    // Use raw SQL to handle the ENUM type cast
                    exec("""
                        INSERT INTO usuarios (id, loja_id, nome, email, perfil, senha_hash, ativo, created_at, updated_at)
                        VALUES (
                            '${userId}'::uuid,
                            '${defaultLojaId}'::uuid,
                            '${request.nome.replace("'", "''")}',
                            '${request.email.replace("'", "''")}',
                            '${request.perfil}'::perfil_usuario,
                            '${senhaHash.replace("'", "''")}',
                            true,
                            NOW(),
                            NOW()
                        )
                    """.trimIndent())
                }
                
                call.respond(HttpStatusCode.Created, ApiGenericResponse(success = true, message = "Usuário criado", data = mapOf("id" to userId.toString())))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, ApiGenericResponse(success = false, error = e.message))
            }
        }
        
        // PUT update user
        put("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@put call.respond(
                    HttpStatusCode.BadRequest, ApiGenericResponse(success = false, error = "ID required")
                )
                val request = call.receive<UpdateUserRequest>()
                
                transaction {
                    // Use raw SQL to handle the ENUM type cast
                    exec("""
                        UPDATE usuarios SET
                            nome = '${request.nome.replace("'", "''")}',
                            email = '${request.email.replace("'", "''")}',
                            perfil = '${request.perfil}'::perfil_usuario,
                            ativo = ${request.ativo},
                            updated_at = NOW()
                        WHERE id = '${id}'::uuid
                    """.trimIndent())
                }
                
                call.respond(ApiGenericResponse(success = true, message = "Usuário atualizado"))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, ApiGenericResponse(success = false, error = e.message))
            }
        }
        
        // DELETE user
        delete("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@delete call.respond(
                    HttpStatusCode.BadRequest, ApiGenericResponse(success = false, error = "ID required")
                )
                
                val deleted = transaction {
                    Usuarios.deleteWhere { Usuarios.id eq UUID.fromString(id) }
                }
                
                if (deleted > 0) {
                    call.respond(ApiGenericResponse(success = true, message = "Usuário excluído"))
                } else {
                    call.respond(HttpStatusCode.NotFound, ApiGenericResponse(success = false, error = "User not found"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, ApiGenericResponse(success = false, error = e.message))
            }
        }
    }
}
