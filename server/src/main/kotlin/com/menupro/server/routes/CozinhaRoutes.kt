package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.*
import com.menupro.server.models.ApiResponse
import com.menupro.server.models.VariacaoSelecionadaDTO
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireModule
import com.menupro.server.plugins.requireModuleOrRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.sql.*
import java.time.Instant
import java.util.*

private val KITCHEN_QUEUE_STATUSES = listOf("pendente", "em_preparo", "pronto")
private val ALL_ORDER_STATUSES = setOf("pendente", "em_preparo", "pronto", "em_entrega", "entregue", "cancelado")
private val kitchenJson = Json { ignoreUnknownKeys = true }

@Serializable
data class KitchenOrderDTO(
    val id: String,
    val numeroPedido: Int,
    val tipo: String,
    val mesaNumero: Int? = null,
    val clienteNome: String? = null,
    val status: String,
    val itens: List<KitchenOrderItemDTO>,
    val horaPedido: Long
)

@Serializable
data class KitchenOrderItemDTO(
    val id: String,
    val nomeProduto: String,
    val quantidade: Int,
    val observacao: String? = null,
    val variacoes: List<VariacaoSelecionadaDTO> = emptyList()
)

@Serializable
data class UpdateStatusRequest(
    val status: String
)

fun Route.cozinhaRoutes() {
    authenticate("auth-jwt") {
        route("/api/cozinha") {
            requireModule("cozinha")

            // GET /api/cozinha/fila - SQL-filtered kitchen queue with batched item loading
            get("/fila") {
                val principal = call.requireModuleOrRoles("cozinha", "cheff", "garcom", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val orders = dbQuery {
                        val pedidoRows = Pedidos
                            .leftJoin(Mesas, { Pedidos.mesaId }, { Mesas.id })
                            .selectAll()
                            .where {
                                (Pedidos.lojaId eq lojaUuid) and
                                    (Pedidos.status inList KITCHEN_QUEUE_STATUSES)
                            }
                            .orderBy(Pedidos.horaPedido, SortOrder.ASC)
                            .toList()
                            .filterNot { row ->
                                // Pay-First Totem gate: never show orders awaiting payment at Till in the kitchen
                                row[Pedidos.statusPagamento] != "pago" &&
                                    row[Pedidos.observacoesGerais]?.contains(TOTEM_AWAITING_PAYMENT_TAG) == true
                            }

                        if (pedidoRows.isEmpty()) return@dbQuery emptyList()

                        val pedidoIds = pedidoRows.map { it[Pedidos.id].value }
                        val itemsByPedido = ItensPedido.selectAll()
                            .where { ItensPedido.pedidoId inList pedidoIds }
                            .groupBy { it[ItensPedido.pedidoId] }

                        pedidoRows.mapNotNull { pedidoRow ->
                            val pedidoId = pedidoRow[Pedidos.id].value
                            val items = itemsByPedido[pedidoId].orEmpty()
                                .filter { it[ItensPedido.enviarCozinha] }
                                .map { itemRow ->
                                    val parsedVariacoes = runCatching {
                                        kitchenJson.decodeFromString<List<VariacaoSelecionadaDTO>>(
                                            itemRow[ItensPedido.variacoesJson]
                                        )
                                    }.getOrDefault(emptyList())
                                    KitchenOrderItemDTO(
                                        id = itemRow[ItensPedido.id].toString(),
                                        nomeProduto = itemRow[ItensPedido.nomeProduto],
                                        quantidade = itemRow[ItensPedido.quantidade],
                                        observacao = itemRow[ItensPedido.observacaoItem],
                                        variacoes = parsedVariacoes
                                    )
                                }
                            if (items.isEmpty()) return@mapNotNull null

                            KitchenOrderDTO(
                                id = pedidoId.toString(),
                                numeroPedido = pedidoRow[Pedidos.numeroPedido],
                                tipo = pedidoRow[Pedidos.tipo],
                                mesaNumero = pedidoRow.getOrNull(Mesas.numero),
                                clienteNome = pedidoRow[Pedidos.clienteNome],
                                status = pedidoRow[Pedidos.status],
                                itens = items,
                                horaPedido = pedidoRow[Pedidos.horaPedido].toEpochMilli()
                            )
                        }
                    }

                    call.respond(ApiResponse(success = true, data = orders))
                } catch (e: Exception) {
                    call.application.log.error("Error getting kitchen queue", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<List<KitchenOrderDTO>>(success = false, error = "Erro ao carregar fila da cozinha")
                    )
                }
            }

            // PATCH /api/cozinha/{id}/status - Update order status & broadcast WS event
            patch("/{id}/status") {
                val principal = call.requireModuleOrRoles("cozinha", "cheff", "garcom", "gerente", "admin") ?: return@patch
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val orderUUID = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "Order ID inválido")
                    )

                try {
                    val request = call.receive<UpdateStatusRequest>()
                    if (request.status !in ALL_ORDER_STATUSES) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "Status inválido: ${request.status}")
                        )
                        return@patch
                    }

                    val outcome = dbQuery {
                        val existing = Pedidos.selectAll()
                            .where { (Pedidos.id eq orderUUID) and (Pedidos.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery Triple(HttpStatusCode.NotFound, "Pedido não encontrado", null as Pair<String, Int>?)

                        if (existing[Pedidos.tipo] == "delivery" && request.status == "entregue") {
                            return@dbQuery Triple(
                                HttpStatusCode.Conflict,
                                "Pedidos Delivery devem ser despachados e concluídos no módulo Delivery.",
                                null
                            )
                        }

                        val now = Instant.now()
                        Pedidos.update({ (Pedidos.id eq orderUUID) and (Pedidos.lojaId eq lojaUuid) }) {
                            it[status] = request.status
                            when (request.status) {
                                "em_preparo" -> {
                                    it[horaInicioPreparo] = now
                                    it[cheffResponsavelId] = userUuid
                                }
                                "pronto" -> {
                                    it[horaPronto] = now
                                    it[cheffResponsavelId] = existing[Pedidos.cheffResponsavelId] ?: userUuid
                                }
                                "entregue" -> it[horaEntregue] = now
                                "cancelado" -> it[canceladoPor] = userUuid
                            }
                        }

                        ItensPedido.update({ ItensPedido.pedidoId eq orderUUID }) {
                            it[statusItem] = request.status
                        }

                        Triple(
                            HttpStatusCode.OK,
                            existing[Pedidos.clienteNome] ?: "Cliente",
                            existing[Pedidos.tipo] to existing[Pedidos.numeroPedido]
                        )
                    }

                    val (httpStatus, clienteNome, orderInfo) = outcome
                    if (httpStatus != HttpStatusCode.OK) {
                        call.respond(
                            httpStatus,
                            ApiResponse<Map<String, String>>(success = false, error = clienteNome)
                        )
                        return@patch
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "order_status_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "pedidoId" to orderUUID.toString(),
                                "status" to request.status
                            )
                        )
                    )

                    if (orderInfo?.first == "delivery") {
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(
                                type = "delivery_updated",
                                lojaId = lojaUuid.toString(),
                                payload = mapOf(
                                    "pedidoId" to orderUUID.toString(),
                                    "status" to request.status
                                )
                            ),
                            targetRoles = setOf("caixa", "gerente", "admin", "entregador")
                        )
                        if (request.status == "pronto") {
                            RealtimeHub.broadcast(
                                lojaId = lojaUuid.toString(),
                                event = RealtimeEvent(
                                    type = "delivery_ready_for_pickup",
                                    lojaId = lojaUuid.toString(),
                                    payload = mapOf(
                                        "pedidoId" to orderUUID.toString(),
                                        "numeroPedido" to orderInfo.second.toString(),
                                        "clienteNome" to clienteNome,
                                        "cheffNome" to userNome
                                    )
                                )
                            )
                        }
                    }

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("orderId" to orderUUID.toString(), "status" to request.status),
                            message = "Status atualizado com sucesso"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error updating order status", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao atualizar status")
                    )
                }
            }

            // GET /api/cozinha/stats - SQL-filtered kitchen stats
            get("/stats") {
                val principal = call.requireModuleOrRoles("cozinha", "cheff", "garcom", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val stats = dbQuery {
                        val candidateRows = Pedidos
                            .selectAll()
                            .where {
                                (Pedidos.lojaId eq lojaUuid) and
                                    (Pedidos.status inList KITCHEN_QUEUE_STATUSES)
                            }
                            .toList()
                            .filterNot { row ->
                                row[Pedidos.statusPagamento] != "pago" &&
                                    row[Pedidos.observacoesGerais]?.contains(TOTEM_AWAITING_PAYMENT_TAG) == true
                            }

                        val activeRows = if (candidateRows.isEmpty()) {
                            emptyList()
                        } else {
                            val candidateIds = candidateRows.map { it[Pedidos.id].value }
                            val kitchenOrderIds = ItensPedido.selectAll()
                                .where {
                                    (ItensPedido.pedidoId inList candidateIds) and
                                        (ItensPedido.enviarCozinha eq true)
                                }
                                .map { it[ItensPedido.pedidoId] }
                                .toSet()
                            candidateRows.filter { it[Pedidos.id].value in kitchenOrderIds }
                        }

                        val pendingCount = activeRows.count { it[Pedidos.status] == "pendente" }
                        val preparingCount = activeRows.count { it[Pedidos.status] == "em_preparo" }
                        val readyCount = activeRows.count { it[Pedidos.status] == "pronto" }

                        mapOf(
                            "pendente" to pendingCount,
                            "em_preparo" to preparingCount,
                            "pronto" to readyCount,
                            "total" to (pendingCount + preparingCount + readyCount)
                        )
                    }

                    call.respond(ApiResponse(success = true, data = stats))
                } catch (e: Exception) {
                    call.application.log.error("Error fetching kitchen stats", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, Int>>(success = false, error = "Erro ao buscar estatísticas")
                    )
                }
            }
        }
    }
}
