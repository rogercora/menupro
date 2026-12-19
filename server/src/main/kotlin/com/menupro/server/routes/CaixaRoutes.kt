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
import org.jetbrains.exposed.sql.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*

private val VALID_PAYMENT_STATUSES = setOf("pendente", "pago", "cancelado")
private val VALID_PAYMENT_METHODS = setOf(
    "dinheiro",
    "cartao_credito",
    "cartao_debito",
    "pix",
    "pix_online",
    "voucher",
    "outro"
)

private fun normalizePaymentMethod(raw: String): String? {
    return when (raw.trim().lowercase()) {
        "credito", "cartao_credito", "cartão_credito" -> "cartao_credito"
        "debito", "cartao_debito", "cartão_debito" -> "cartao_debito"
        else -> raw.trim().lowercase().takeIf { it in VALID_PAYMENT_METHODS }
    }
}

@Serializable
data class RegistrarPagamentoRequest(
    val formaPagamento: String,
    val valorPago: Double? = null,
    val observacao: String? = null
)

@Serializable
data class CaixaPedidoDTO(
    val id: String,
    val numeroPedido: Int,
    val mesaNumero: Int?,
    val clienteNome: String?,
    val tipo: String,
    val statusPedido: String,
    val statusPagamento: String,
    val subtotal: Double,
    val taxaServico: Double,
    val desconto: Double,
    val total: Double,
    val horaPedido: String,
    val formaPagamento: String? = null,
    val pagoEm: String? = null
)

fun Route.caixaRoutes() {
    authenticate("auth-jwt") {
        route("/api/caixa") {

            // GET /api/caixa/pedidos - SQL-filtered cashier orders
            get("/pedidos") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val statusPagamentoFilter = call.request.queryParameters["status_pagamento"]?.trim()?.takeIf { it.isNotBlank() }

                if (statusPagamentoFilter != null && statusPagamentoFilter !in VALID_PAYMENT_STATUSES) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<List<CaixaPedidoDTO>>(success = false, error = "status_pagamento inválido")
                    )
                    return@get
                }

                try {
                    val pedidos = dbQuery {
                        var query = Pedidos
                            .leftJoin(Mesas, { Pedidos.mesaId }, { Mesas.id })
                            .selectAll()
                            .where {
                                (Pedidos.lojaId eq lojaUuid) and (Pedidos.status eq "entregue")
                            }

                        if (statusPagamentoFilter != null) {
                            query = query.andWhere { Pedidos.statusPagamento eq statusPagamentoFilter }
                        }

                        val formatterHora = DateTimeFormatter.ofPattern("HH:mm")
                            .withZone(ZoneId.systemDefault())

                        query
                            .orderBy(Pedidos.horaPedido, SortOrder.DESC)
                            .limit(100)
                            .map { row ->
                                CaixaPedidoDTO(
                                    id = row[Pedidos.id].value.toString(),
                                    numeroPedido = row[Pedidos.numeroPedido],
                                    mesaNumero = row.getOrNull(Mesas.numero),
                                    clienteNome = row[Pedidos.clienteNome],
                                    tipo = row[Pedidos.tipo],
                                    statusPedido = row[Pedidos.status],
                                    statusPagamento = row[Pedidos.statusPagamento],
                                    subtotal = row[Pedidos.subtotalItens].toDouble(),
                                    taxaServico = row[Pedidos.taxaServicoValor].toDouble(),
                                    desconto = row[Pedidos.descontoValor].toDouble(),
                                    total = row[Pedidos.valorTotal].toDouble(),
                                    horaPedido = formatterHora.format(row[Pedidos.horaPedido]),
                                    formaPagamento = row[Pedidos.formaPagamento],
                                    pagoEm = row[Pedidos.pagoEm]?.let { formatterHora.format(it) }
                                )
                            }
                    }

                    call.respond(ApiResponse(success = true, data = pedidos))
                } catch (e: Exception) {
                    call.application.log.error("Error listing cashier orders", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<List<CaixaPedidoDTO>>(success = false, error = "Erro ao listar pedidos do caixa")
                    )
                }
            }

            // POST /api/caixa/pedidos/{id}/pagamento - Register payment & free table if all orders settled
            post("/pedidos/{id}/pagamento") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val pedidoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "pedidoId inválido")
                    )

                try {
                    val body = call.receive<RegistrarPagamentoRequest>()
                    val formaNormalizada = normalizePaymentMethod(body.formaPagamento)
                        ?: return@post call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(
                                success = false,
                                error = "Forma de pagamento inválida: ${body.formaPagamento}"
                            )
                        )

                    val outcome = dbQuery {
                        val pedidoRow = Pedidos.selectAll()
                            .where { (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery null

                        val existingObs = pedidoRow[Pedidos.observacoesGerais]
                        val mesaId = pedidoRow[Pedidos.mesaId]

                        Pedidos.update({ (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }) {
                            it[statusPagamento] = "pago"
                            it[formaPagamento] = formaNormalizada
                            it[pagoEm] = Instant.now()
                            if (!body.observacao.isNullOrBlank()) {
                                val appended = if (existingObs.isNullOrBlank()) {
                                    "Pagamento: ${body.observacao.trim()}"
                                } else {
                                    "$existingObs\n\nPagamento: ${body.observacao.trim()}"
                                }
                                it[observacoesGerais] = appended
                            }
                        }

                        var mesaLiberada = false
                        if (mesaId != null) {
                            val remainingOpen = Pedidos.selectAll()
                                .where {
                                    (Pedidos.lojaId eq lojaUuid) and
                                        (Pedidos.mesaId eq mesaId) and
                                        (Pedidos.status neq "cancelado") and
                                        (Pedidos.statusPagamento neq "pago")
                                }
                                .count()

                            if (remainingOpen == 0L) {
                                Mesas.update({ (Mesas.id eq mesaId) and (Mesas.lojaId eq lojaUuid) }) {
                                    it[status] = "livre"
                                }
                                mesaLiberada = true
                            }
                        }

                        mesaId?.toString() to mesaLiberada
                    } ?: return@post call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Pedido não encontrado")
                    )

                    val (mesaIdStr, mesaLiberada) = outcome

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "payment_registered",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "pedidoId" to pedidoUuid.toString(),
                                "formaPagamento" to formaNormalizada,
                                "mesaId" to (mesaIdStr ?: ""),
                                "mesaLiberada" to mesaLiberada.toString()
                            )
                        )
                    )

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf(
                                "pedidoId" to pedidoUuid.toString(),
                                "formaPagamento" to formaNormalizada,
                                "mesaLiberada" to mesaLiberada.toString()
                            ),
                            message = "Pagamento registrado com sucesso"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error registering payment", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao registrar pagamento")
                    )
                }
            }
        }
    }
}
