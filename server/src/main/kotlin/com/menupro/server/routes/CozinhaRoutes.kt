package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.*
import com.menupro.server.models.ApiResponse
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import java.time.Instant
import java.util.*

// DTOs for Kitchen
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
    val observacao: String? = null
)

@Serializable
data class UpdateStatusRequest(
    val status: String
)

fun Route.cozinhaRoutes() {
    
    // GET /api/cozinha/fila - Get kitchen queue (orders to prepare)
    route("/api/cozinha") {
        
        get("/fila") {
            try {
                val orders = dbQuery {
                    // Get all orders and filter by status in Kotlin to avoid enum operator issues
                    val validStatuses = listOf("pendente", "em_preparo", "pronto")
                    
                    Pedidos
                        .leftJoin(Mesas, { Pedidos.mesaId }, { Mesas.id })
                        .selectAll()
                        .orderBy(Pedidos.horaPedido, SortOrder.ASC)
                        .map { pedidoRow ->
                            val pedidoId = pedidoRow[Pedidos.id].value
                            
                            // Get items for this order
                            val items = ItensPedido
                                .select { ItensPedido.pedidoId eq pedidoId }
                                .map { itemRow ->
                                    KitchenOrderItemDTO(
                                        id = itemRow[ItensPedido.id].toString(),
                                        nomeProduto = itemRow[ItensPedido.nomeProduto],
                                        quantidade = itemRow[ItensPedido.quantidade],
                                        observacao = itemRow[ItensPedido.observacaoItem]
                                    )
                                }
                            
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
                        .filter { it.status in validStatuses }
                }
                
                call.respond(ApiResponse(success = true, data = orders))
                
            } catch (e: Exception) {
                call.application.log.error("Error getting kitchen queue", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<List<KitchenOrderDTO>>(success = false, error = e.message)
                )
            }
        }
        
        // PATCH /api/cozinha/{id}/status - Update order status
        patch("/{id}/status") {
            val orderId = call.parameters["id"]
            if (orderId == null) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "Order ID required")
                )
                return@patch
            }
            
            try {
                val request = call.receive<UpdateStatusRequest>()
                val validStatuses = listOf(
                    "pendente",
                    "em_preparo",
                    "pronto",
                    "em_entrega",
                    "entregue",
                    "cancelado"
                )
                
                if (request.status !in validStatuses) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "Invalid status: ${request.status}")
                    )
                    return@patch
                }
                
                val updated = dbQuery {
                    val orderUUID = UUID.fromString(orderId)
                    
                    // Update pedido status
                    val count = Pedidos.update({ Pedidos.id eq orderUUID }) {
                        it[status] = request.status
                        
                        // Set timestamps based on status_pedido
                        when (request.status) {
                            "em_preparo" -> it[horaInicioPreparo] = Instant.now()
                            "pronto" -> it[horaPronto] = Instant.now()
                        }
                    }
                    
                    // Also update items status
                    ItensPedido.update({ ItensPedido.pedidoId eq orderUUID }) {
                        it[statusItem] = request.status
                    }
                    
                    count > 0
                }
                
                if (updated) {
                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("orderId" to orderId, "status" to request.status),
                            message = "Status atualizado com sucesso"
                        )
                    )
                } else {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Order not found")
                    )
                }
                
            } catch (e: Exception) {
                call.application.log.error("Error updating order status", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = e.message)
                )
            }
        }
        
        // GET /api/cozinha/stats - Get kitchen statistics
        get("/stats") {
            try {
                val stats = dbQuery {
                    // Evitar comparar ENUM status_pedido diretamente com string no SQL:
                    // trazemos todos e contamos em Kotlin.
                    val all = Pedidos.selectAll().toList()

                    val pendingCount = all.count { it[Pedidos.status] == "pendente" }
                    val preparingCount = all.count { it[Pedidos.status] == "em_preparo" }
                    val readyCount = all.count { it[Pedidos.status] == "pronto" }
                    
                    mapOf(
                        "pendente" to pendingCount,
                        "preparando" to preparingCount,
                        "pronto" to readyCount,
                        "total" to (pendingCount + preparingCount + readyCount)
                    )
                }
                
                call.respond(ApiResponse(success = true, data = stats))
                
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, Long>>(success = false, error = e.message)
                )
            }
        }
    }
}
