package com.menupro.server.routes

import com.menupro.server.database.tables.Mesas
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.transactions.transaction
import java.util.*

@Serializable
data class TableResponse(
    val id: String,
    val numero: Int,
    val capacidade: Int,
    val localizacao: String,
    val status: String,
    val qrCode: String,
    val ativa: Boolean
)

@Serializable
data class CreateTableRequest(
    val numero: Int,
    val capacidade: Int,
    val localizacao: String
)

@Serializable
data class UpdateTableRequest(
    val numero: Int,
    val capacidade: Int,
    val localizacao: String,
    val ativa: Boolean
)

@Serializable
data class ApiTableResponse(
    val success: Boolean,
    val message: String? = null,
    val error: String? = null,
    val data: Map<String, String>? = null
)

@Serializable
data class TablesListResponse(
    val success: Boolean,
    val data: List<TableResponse>? = null,
    val error: String? = null
)

@Serializable
data class TableSingleResponse(
    val success: Boolean,
    val data: TableResponse? = null,
    val error: String? = null
)

fun Route.mesasRoutes() {
    route("/api/mesas") {
        
        // GET all tables
        get {
            try {
                val tables = transaction {
                    Mesas.selectAll().orderBy(Mesas.numero).map { row ->
                        TableResponse(
                            id = row[Mesas.id].toString(),
                            numero = row[Mesas.numero],
                            capacidade = row[Mesas.capacidade],
                            localizacao = row[Mesas.localizacao] ?: "",
                            status = row[Mesas.status],
                            qrCode = row[Mesas.qrCodeIdentificador] ?: "",
                            ativa = row[Mesas.ativa]
                        )
                    }
                }
                call.respond(TablesListResponse(success = true, data = tables))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, TablesListResponse(success = false, error = e.message))
            }
        }
        
        // GET table by ID
        get("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@get call.respond(
                    HttpStatusCode.BadRequest, TableSingleResponse(success = false, error = "ID required")
                )
                
                val table = transaction {
                    Mesas.select { Mesas.id eq UUID.fromString(id) }.singleOrNull()?.let { row ->
                        TableResponse(
                            id = row[Mesas.id].toString(),
                            numero = row[Mesas.numero],
                            capacidade = row[Mesas.capacidade],
                            localizacao = row[Mesas.localizacao] ?: "",
                            status = row[Mesas.status],
                            qrCode = row[Mesas.qrCodeIdentificador] ?: "",
                            ativa = row[Mesas.ativa]
                        )
                    }
                }
                
                if (table != null) {
                    call.respond(TableSingleResponse(success = true, data = table))
                } else {
                    call.respond(HttpStatusCode.NotFound, TableSingleResponse(success = false, error = "Table not found"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, TableSingleResponse(success = false, error = e.message))
            }
        }
        
        // POST create table
        post {
            try {
                val request = call.receive<CreateTableRequest>()
                
                // Check if table number already exists
                val exists = transaction {
                    Mesas.select { Mesas.numero eq request.numero }.count() > 0
                }
                
                if (exists) {
                    call.respond(HttpStatusCode.Conflict, ApiTableResponse(success = false, message = "Número de mesa já existe"))
                    return@post
                }
                
                val tableId = UUID.randomUUID()
                val qrCode = "MESA${request.numero}-${UUID.randomUUID().toString().take(6).uppercase()}"
                val defaultLojaId = UUID.fromString("00000000-0000-0000-0000-000000000001")
                
                transaction {
                    // Use raw SQL to handle the ENUM type cast
                    exec("""
                        INSERT INTO mesas (id, loja_id, numero, capacidade, localizacao, status, qr_code_identificador, ativa)
                        VALUES (
                            '${tableId}'::uuid,
                            '${defaultLojaId}'::uuid,
                            ${request.numero},
                            ${request.capacidade},
                            '${request.localizacao.replace("'", "''")}',
                            'livre'::status_mesa,
                            '${qrCode.replace("'", "''")}',
                            true
                        )
                    """.trimIndent())
                }
                
                call.respond(HttpStatusCode.Created, ApiTableResponse(success = true, message = "Mesa criada", data = mapOf("id" to tableId.toString())))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, ApiTableResponse(success = false, error = e.message))
            }
        }
        
        // PUT update table
        put("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@put call.respond(
                    HttpStatusCode.BadRequest, ApiTableResponse(success = false, error = "ID required")
                )
                val request = call.receive<UpdateTableRequest>()
                
                val updated = transaction {
                    Mesas.update({ Mesas.id eq UUID.fromString(id) }) {
                        it[numero] = request.numero
                        it[capacidade] = request.capacidade
                        it[localizacao] = request.localizacao
                        it[ativa] = request.ativa
                    }
                }
                
                if (updated > 0) {
                    call.respond(ApiTableResponse(success = true, message = "Mesa atualizada"))
                } else {
                    call.respond(HttpStatusCode.NotFound, ApiTableResponse(success = false, error = "Table not found"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, ApiTableResponse(success = false, error = e.message))
            }
        }
        
        // PATCH update table status
        patch("/{id}/status") {
            try {
                val id = call.parameters["id"] ?: return@patch call.respond(
                    HttpStatusCode.BadRequest, ApiTableResponse(success = false, error = "ID required")
                )
                val body = call.receive<Map<String, String>>()
                val newStatus = body["status"] ?: return@patch call.respond(
                    HttpStatusCode.BadRequest, ApiTableResponse(success = false, error = "Status required")
                )
                
                val updated = transaction {
                    Mesas.update({ Mesas.id eq UUID.fromString(id) }) {
                        it[status] = newStatus
                    }
                }
                
                if (updated > 0) {
                    call.respond(ApiTableResponse(success = true, message = "Status atualizado"))
                } else {
                    call.respond(HttpStatusCode.NotFound, ApiTableResponse(success = false, error = "Table not found"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, ApiTableResponse(success = false, error = e.message))
            }
        }
        
        // DELETE table
        delete("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@delete call.respond(
                    HttpStatusCode.BadRequest, ApiTableResponse(success = false, error = "ID required")
                )
                
                val deleted = transaction {
                    Mesas.deleteWhere { Mesas.id eq UUID.fromString(id) }
                }
                
                if (deleted > 0) {
                    call.respond(ApiTableResponse(success = true, message = "Mesa excluída"))
                } else {
                    call.respond(HttpStatusCode.NotFound, ApiTableResponse(success = false, error = "Table not found"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, ApiTableResponse(success = false, error = e.message))
            }
        }
    }
}
