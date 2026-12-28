package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireModule
import com.menupro.server.plugins.requireRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.time.Instant
import java.util.*

@Serializable
data class ChamarGarcomRequest(
    val motivo: String? = null
)

@Serializable
data class LiberarComPendenciaRequest(
    val motivo: String? = null
)

fun Route.mesasExtrasRoutes() {
    authenticate("auth-jwt") {
        route("/api/mesas") {
            requireModule("mesas")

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

            // POST /api/mesas/{id}/liberar-com-pendencia - Free table for next customer while keeping unpaid orders alive & alerted
            post("/{id}/liberar-com-pendencia") {
                val principal = call.requireRoles("garcom", "caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val perfil = principal.getPerfil()
                val mesaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "mesaId inválido")
                    )

                try {
                    val body = runCatching { call.receive<LiberarComPendenciaRequest>() }.getOrNull()
                    val motivo = body?.motivo?.trim().orEmpty().ifBlank { "Cliente saiu sem pagar" }

                    val result = dbQuery {
                        val mesaRow = Mesas.selectAll()
                            .where { (Mesas.id eq mesaUuid) and (Mesas.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery null

                        val mesaNumero = mesaRow[Mesas.numero]
                        val openOrders = Pedidos.selectAll()
                            .where {
                                (Pedidos.lojaId eq lojaUuid) and
                                    (Pedidos.mesaId eq mesaUuid) and
                                    (Pedidos.status neq "cancelado") and
                                    (Pedidos.statusPagamento eq "pendente")
                            }
                            .toList()

                        val now = Instant.now()
                        val tag = "[PENDENCIA_EVASAO|Ex-Mesa $mesaNumero] $motivo"

                        openOrders.forEach { orderRow ->
                            val pId = orderRow[Pedidos.id].value
                            val existingObs = orderRow[Pedidos.observacoesGerais]
                            val newObs = if (existingObs.isNullOrBlank()) tag else "$existingObs\n$tag"
                            val needsDelivered = orderRow[Pedidos.status] != "entregue"

                            Pedidos.update({ (Pedidos.id eq pId) and (Pedidos.lojaId eq lojaUuid) }) {
                                it[mesaId] = null
                                it[observacoesGerais] = newObs
                                if (needsDelivered) {
                                    it[status] = "entregue"
                                    it[horaEntregue] = now
                                }
                            }
                        }

                        Mesas.update({ (Mesas.id eq mesaUuid) and (Mesas.lojaId eq lojaUuid) }) {
                            it[status] = "livre"
                        }

                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "alerta"
                            it[tabelaAfetada] = "mesas"
                            it[registroId] = mesaUuid
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userNome
                            it[perfilUsuario] = perfil.takeIf { p -> p.isNotBlank() }
                            it[descricao] = "Mesa $mesaNumero liberada com ${openOrders.size} pedido(s) pendente(s) sem pagamento. Motivo: $motivo"
                            it[createdAt] = now
                        }

                        Pair(mesaNumero, openOrders.size)
                    } ?: return@post call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Mesa não encontrada")
                    )

                    val (mesaNumero, detachedCount) = result

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "unpaid_walkout_alert",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "mesaId" to mesaUuid.toString(),
                                "mesaNumero" to mesaNumero.toString(),
                                "pedidosCount" to detachedCount.toString(),
                                "motivo" to motivo
                            )
                        ),
                        targetRoles = setOf("caixa", "gerente", "admin", "garcom")
                    )

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "table_status_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "mesaId" to mesaUuid.toString(),
                                "mesaNumero" to mesaNumero.toString(),
                                "status" to "livre"
                            )
                        )
                    )

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf(
                                "mesaId" to mesaUuid.toString(),
                                "mesaNumero" to mesaNumero.toString(),
                                "pedidosDesvinculados" to detachedCount.toString(),
                                "status" to "livre"
                            ),
                            message = if (detachedCount > 0) {
                                "Mesa $mesaNumero liberada! $detachedCount conta(s) pendente(s) enviada(s) ao Caixa e alertada(s) ao Gerente."
                            } else {
                                "Mesa $mesaNumero liberada!"
                            }
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error freeing table with pending orders", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao liberar mesa com pendência")
                    )
                }
            }
        }
    }
}
