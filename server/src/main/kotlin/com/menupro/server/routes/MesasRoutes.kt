package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.requireModule
import com.menupro.server.plugins.requireRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import java.util.*

private val VALID_TABLE_STATUSES = setOf("livre", "ocupada", "reservada", "conta_pedida", "bloqueada", "manutencao")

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
    authenticate("auth-jwt") {
        route("/api/mesas") {
            requireModule("mesas")

            // GET all tables (any authenticated role, scoped to loja)
            get {
                val principal = call.requireRoles() ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val tables = dbQuery {
                        Mesas.selectAll()
                            .where { Mesas.lojaId eq lojaUuid }
                            .orderBy(Mesas.numero)
                            .map { row ->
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
                    call.application.log.error("Error listing tables", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        TablesListResponse(success = false, error = "Erro ao listar mesas")
                    )
                }
            }

            // GET table by ID
            get("/{id}") {
                val principal = call.requireRoles() ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val tableUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@get call.respond(
                        HttpStatusCode.BadRequest,
                        TableSingleResponse(success = false, error = "ID inválido")
                    )

                try {
                    val table = dbQuery {
                        Mesas.selectAll()
                            .where { (Mesas.id eq tableUuid) and (Mesas.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?.let { row ->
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
                        call.respond(
                            HttpStatusCode.NotFound,
                            TableSingleResponse(success = false, error = "Mesa não encontrada")
                        )
                    }
                } catch (e: Exception) {
                    call.application.log.error("Error fetching table", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        TableSingleResponse(success = false, error = "Erro ao buscar mesa")
                    )
                }
            }

            // POST create table (admin/gerente only, parameterized Exposed insert)
            post {
                val principal = call.requireRoles("admin", "gerente") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val request = call.receive<CreateTableRequest>()

                    val exists = dbQuery {
                        Mesas.selectAll()
                            .where { (Mesas.lojaId eq lojaUuid) and (Mesas.numero eq request.numero) }
                            .count() > 0
                    }

                    if (exists) {
                        call.respond(
                            HttpStatusCode.Conflict,
                            ApiTableResponse(success = false, message = "Número de mesa já existe", error = "Número de mesa já existe")
                        )
                        return@post
                    }

                    val tableId = UUID.randomUUID()
                    val qrCode = "MESA${request.numero}-${UUID.randomUUID().toString().take(6).uppercase()}"

                    dbQuery {
                        Mesas.insert {
                            it[id] = tableId
                            it[lojaId] = lojaUuid
                            it[numero] = request.numero
                            it[capacidade] = request.capacidade
                            it[localizacao] = request.localizacao.trim()
                            it[status] = "livre"
                            it[qrCodeIdentificador] = qrCode
                            it[ativa] = true
                        }
                    }

                    call.respond(
                        HttpStatusCode.Created,
                        ApiTableResponse(
                            success = true,
                            message = "Mesa criada",
                            data = mapOf("id" to tableId.toString())
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error creating table", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiTableResponse(success = false, error = "Erro ao criar mesa")
                    )
                }
            }

            // PUT update table (admin/gerente only)
            put("/{id}") {
                val principal = call.requireRoles("admin", "gerente") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val tableUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiTableResponse(success = false, error = "ID inválido")
                    )

                try {
                    val request = call.receive<UpdateTableRequest>()

                    val updated = dbQuery {
                        Mesas.update({ (Mesas.id eq tableUuid) and (Mesas.lojaId eq lojaUuid) }) {
                            it[numero] = request.numero
                            it[capacidade] = request.capacidade
                            it[localizacao] = request.localizacao.trim()
                            it[ativa] = request.ativa
                        }
                    }

                    if (updated > 0) {
                        call.respond(ApiTableResponse(success = true, message = "Mesa atualizada"))
                    } else {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ApiTableResponse(success = false, error = "Mesa não encontrada")
                        )
                    }
                } catch (e: Exception) {
                    call.application.log.error("Error updating table", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiTableResponse(success = false, error = "Erro ao atualizar mesa")
                    )
                }
            }

            // PATCH update table status (garcom/caixa/gerente/admin)
            patch("/{id}/status") {
                val principal = call.requireRoles("garcom", "caixa", "gerente", "admin") ?: return@patch
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val tableUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(
                        HttpStatusCode.BadRequest,
                        ApiTableResponse(success = false, error = "ID inválido")
                    )

                try {
                    val body = call.receive<Map<String, String>>()
                    val newStatus = body["status"]?.trim() ?: return@patch call.respond(
                        HttpStatusCode.BadRequest,
                        ApiTableResponse(success = false, error = "Status obrigatório")
                    )

                    if (newStatus !in VALID_TABLE_STATUSES) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiTableResponse(success = false, error = "Status de mesa inválido: $newStatus")
                        )
                        return@patch
                    }

                    val outcome = dbQuery {
                        val row = Mesas.selectAll()
                            .where { (Mesas.id eq tableUuid) and (Mesas.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery null

                        if (newStatus == "livre") {
                            val openCount = Pedidos.selectAll()
                                .where {
                                    (Pedidos.lojaId eq lojaUuid) and
                                        (Pedidos.mesaId eq tableUuid) and
                                        (Pedidos.status neq "cancelado") and
                                        (Pedidos.statusPagamento eq "pendente")
                                }
                                .count()

                            if (openCount > 0L) {
                                return@dbQuery Result.failure<Int>(
                                    IllegalStateException(
                                        "Esta mesa possui $openCount pedido(s) em aberto aguardando pagamento. Quite no Caixa ou use 'Liberar com Pendência'."
                                    )
                                )
                            }
                        }

                        Mesas.update({ (Mesas.id eq tableUuid) and (Mesas.lojaId eq lojaUuid) }) {
                            it[status] = newStatus
                        }
                        Result.success(row[Mesas.numero])
                    }

                    if (outcome == null) {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ApiTableResponse(success = false, error = "Mesa não encontrada")
                        )
                        return@patch
                    }

                    val updatedNumero = outcome.getOrElse { err ->
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiTableResponse(
                                success = false,
                                error = err.message ?: "Não é possível liberar mesa com pedidos em aberto"
                            )
                        )
                        return@patch
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "table_status_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "mesaId" to tableUuid.toString(),
                                "mesaNumero" to updatedNumero.toString(),
                                "status" to newStatus
                            )
                        )
                    )
                    call.respond(ApiTableResponse(success = true, message = "Status atualizado"))
                } catch (e: Exception) {
                    call.application.log.error("Error updating table status", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiTableResponse(success = false, error = "Erro ao atualizar status da mesa")
                    )
                }
            }

            // DELETE table (admin/gerente only)
            delete("/{id}") {
                val principal = call.requireRoles("admin", "gerente") ?: return@delete
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val tableUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@delete call.respond(
                        HttpStatusCode.BadRequest,
                        ApiTableResponse(success = false, error = "ID inválido")
                    )

                try {
                    val deleted = dbQuery {
                        Mesas.deleteWhere { (Mesas.id eq tableUuid) and (Mesas.lojaId eq lojaUuid) }
                    }

                    if (deleted > 0) {
                        call.respond(ApiTableResponse(success = true, message = "Mesa excluída"))
                    } else {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ApiTableResponse(success = false, error = "Mesa não encontrada")
                        )
                    }
                } catch (e: Exception) {
                    call.application.log.error("Error deleting table", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiTableResponse(success = false, error = "Erro ao excluir mesa")
                    )
                }
            }
        }
    }
}
