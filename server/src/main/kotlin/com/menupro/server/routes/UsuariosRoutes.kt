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
                call.respond(mapOf("success" to true, "data" to users))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, mapOf("success" to false, "error" to e.message))
            }
        }
        
        // GET user by ID
        get("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@get call.respond(
                    HttpStatusCode.BadRequest, mapOf("success" to false, "error" to "ID required")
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
                    call.respond(mapOf("success" to true, "data" to user))
                } else {
                    call.respond(HttpStatusCode.NotFound, mapOf("success" to false, "error" to "User not found"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, mapOf("success" to false, "error" to e.message))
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
                    call.respond(HttpStatusCode.Conflict, mapOf("success" to false, "message" to "Email já cadastrado"))
                    return@post
                }
                
                val userId = UUID.randomUUID()
                val senhaHash = BCrypt.hashpw(request.senha, BCrypt.gensalt())
                
                transaction {
                    Usuarios.insert {
                        it[id] = userId
                        it[lojaId] = UUID.fromString("00000000-0000-0000-0000-000000000001") // Default loja
                        it[nome] = request.nome
                        it[email] = request.email
                        it[perfil] = request.perfil
                        it[Usuarios.senhaHash] = senhaHash
                        it[ativo] = true
                    }
                }
                
                call.respond(HttpStatusCode.Created, mapOf("success" to true, "message" to "Usuário criado", "id" to userId.toString()))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, mapOf("success" to false, "error" to e.message))
            }
        }
        
        // PUT update user
        put("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@put call.respond(
                    HttpStatusCode.BadRequest, mapOf("success" to false, "error" to "ID required")
                )
                val request = call.receive<UpdateUserRequest>()
                
                val updated = transaction {
                    Usuarios.update({ Usuarios.id eq UUID.fromString(id) }) {
                        it[nome] = request.nome
                        it[email] = request.email
                        it[perfil] = request.perfil
                        it[ativo] = request.ativo
                    }
                }
                
                if (updated > 0) {
                    call.respond(mapOf("success" to true, "message" to "Usuário atualizado"))
                } else {
                    call.respond(HttpStatusCode.NotFound, mapOf("success" to false, "error" to "User not found"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, mapOf("success" to false, "error" to e.message))
            }
        }
        
        // DELETE user
        delete("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@delete call.respond(
                    HttpStatusCode.BadRequest, mapOf("success" to false, "error" to "ID required")
                )
                
                val deleted = transaction {
                    Usuarios.deleteWhere { Usuarios.id eq UUID.fromString(id) }
                }
                
                if (deleted > 0) {
                    call.respond(mapOf("success" to true, "message" to "Usuário excluído"))
                } else {
                    call.respond(HttpStatusCode.NotFound, mapOf("success" to false, "error" to "User not found"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, mapOf("success" to false, "error" to e.message))
            }
        }
    }
}
