package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.requireRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.util.*

@Serializable
data class ChamarGarcomRequest(
    val motivo: String? = null
)

fun Route.mesasExtrasRoutes() {
    authenticate("auth-jwt") {
        route("/api/mesas") {

            // POST /api/mesas/{id}/pedir-conta - marca mesa como conta_pedida e notifica via WebSocket
            post("/{id}/pedir-conta") {
                val principal = call.requireRoles("cliente_mesa", "garcom", "caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val mesaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "mesaId inválido")
                    )

                try {
                    val outcome = dbQuery {
                        val row = Mesas.selectAll()
                            .where { (Mesas.id eq mesaUuid) and (Mesas.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery null

                        val openOrdersCount = Pedidos.selectAll()
                            .where {
                                (Pedidos.lojaId eq lojaUuid) and
                                    (Pedidos.mesaId eq mesaUuid) and
                                    (Pedidos.status neq "cancelado") and
                                    (Pedidos.statusPagamento eq "pendente")
                            }
                            .count()

                        if (openOrdersCount == 0L) {
                            return@dbQuery Result.failure<Int>(
                                IllegalStateException("Não há pedidos em aberto nesta mesa para solicitar a conta.")
                            )
                        }

                        Mesas.update({ (Mesas.id eq mesaUuid) and (Mesas.lojaId eq lojaUuid) }) {
                            it[status] = "conta_pedida"
                        }
                        Result.success(row[Mesas.numero])
                    } ?: return@post call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Mesa não encontrada")
                    )

                    val mesaNumero = outcome.getOrElse { err ->
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(
                                success = false,
                                error = err.message ?: "Não há pedidos em aberto nesta mesa para solicitar a conta."
                            )
                        )
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "bill_requested",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "mesaId" to mesaUuid.toString(),
                                "mesaNumero" to mesaNumero.toString(),
                                "status" to "conta_pedida"
                            )
                        ),
                        targetRoles = setOf("garcom", "caixa", "gerente", "admin")
                    )

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("mesaId" to mesaUuid.toString(), "status" to "conta_pedida"),
                            message = "Mesa marcada como conta pedida"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error requesting bill", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao solicitar conta")
                    )
                }
            }

            // POST /api/mesas/{id}/chamar-garcom - notifica garçom/gerente/admin via WebSocket
            post("/{id}/chamar-garcom") {
                val principal = call.requireRoles("cliente_mesa", "garcom", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val mesaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "mesaId inválido")
                    )

                try {
                    val body = runCatching { call.receive<ChamarGarcomRequest>() }.getOrNull()
                    val motivo = body?.motivo?.trim().orEmpty().ifBlank { "Atendimento solicitado" }

                    val mesaNumero = dbQuery {
                        Mesas.selectAll()
                            .where { (Mesas.id eq mesaUuid) and (Mesas.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?.get(Mesas.numero)
                    } ?: return@post call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Mesa não encontrada")
                    )

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "waiter_call",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "mesaId" to mesaUuid.toString(),
                                "mesaNumero" to mesaNumero.toString(),
                                "motivo" to motivo
                            )
                        ),
                        targetRoles = setOf("garcom", "gerente", "admin")
                    )

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf(
                                "mesaId" to mesaUuid.toString(),
                                "mesaNumero" to mesaNumero.toString(),
                                "motivo" to motivo
                            ),
                            message = "Garçom chamado com sucesso"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error calling waiter", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao chamar garçom")
                    )
                }
            }
        }
    }
}
