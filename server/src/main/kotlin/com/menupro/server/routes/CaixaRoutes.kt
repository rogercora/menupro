package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.models.ApiResponse
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.sql.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*
import kotlinx.serialization.Serializable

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
    route("/api/caixa") {

        // GET /api/caixa/pedidos - pedidos relevantes para o Caixa
        get("/pedidos") {
            val statusPagamentoFilter = call.request.queryParameters["status_pagamento"]

            try {
                val pedidos = dbQuery {
                    val rows = Pedidos
                        .leftJoin(Mesas, { Pedidos.mesaId }, { Mesas.id })
                        .slice(
                            Pedidos.id,
                            Pedidos.numeroPedido,
                            Pedidos.tipo,
                            Pedidos.clienteNome,
                            Pedidos.status,
                            Pedidos.statusPagamento,
                            Pedidos.subtotalItens,
                            Pedidos.taxaServicoValor,
                            Pedidos.descontoValor,
                            Pedidos.valorTotal,
                            Pedidos.horaPedido,
                            Pedidos.formaPagamento,
                            Pedidos.pagoEm,
                            Mesas.numero
                        )
                        .selectAll()
                        .orderBy(Pedidos.horaPedido, SortOrder.DESC)
                        .limit(100)
                        .map { row ->
                            val formatterHora = DateTimeFormatter.ofPattern("HH:mm")
                                .withZone(ZoneId.systemDefault())
                            val hora = formatterHora.format(row[Pedidos.horaPedido])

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
                                horaPedido = hora,
                                formaPagamento = row[Pedidos.formaPagamento],
                                pagoEm = row[Pedidos.pagoEm]?.let { instant ->
                                    DateTimeFormatter.ofPattern("HH:mm")
                                        .withZone(ZoneId.systemDefault())
                                        .format(instant)
                                }
                            )
                        }

                    // Regra de negócio do Caixa aplicada em Kotlin para evitar problemas com ENUM
                    rows
                        .filter { it.statusPedido == "entregue" }
                        .let { list ->
                            if (!statusPagamentoFilter.isNullOrBlank()) {
                                list.filter { it.statusPagamento == statusPagamentoFilter }
                            } else {
                                list
                            }
                        }
                }

                call.respond(ApiResponse(success = true, data = pedidos))
            } catch (e: Exception) {
                call.application.log.error("Error listing cashier orders", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<List<CaixaPedidoDTO>>(success = false, error = e.message)
                )
            }
        }

        // POST /api/caixa/pedidos/{id}/pagamento - registrar pagamento
        post("/pedidos/{id}/pagamento") {
            val pedidoId = call.parameters["id"]
            if (pedidoId == null) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "pedidoId required")
                )
                return@post
            }

            try {
                val body = call.receive<RegistrarPagamentoRequest>()

                dbQuery {
                    val idUuid = UUID.fromString(pedidoId)

                    // Ler observações existentes antes de atualizar
                    val existingObs = Pedidos
                        .slice(Pedidos.observacoesGerais)
                        .select { Pedidos.id eq idUuid }
                        .firstOrNull()
                        ?.get(Pedidos.observacoesGerais)

                    // Atualiza pagamento do pedido
                    Pedidos.update({ Pedidos.id eq idUuid }) {
                        it[statusPagamento] = "pago"
                        it[formaPagamento] = body.formaPagamento
                        it[pagoEm] = Instant.now()

                        // Se quiser, podemos anexar observação de pagamento em observacoes_gerais
                        if (!body.observacao.isNullOrBlank()) {
                            val appended = if (existingObs.isNullOrBlank()) {
                                "Pagamento: ${body.observacao}"
                            } else {
                                "$existingObs\n\nPagamento: ${body.observacao}"
                            }
                            it[observacoesGerais] = appended
                        }
                    }
                }

                call.respond(
                    ApiResponse(
                        success = true,
                        data = mapOf("pedidoId" to pedidoId),
                        message = "Pagamento registrado com sucesso"
                    )
                )
            } catch (e: Exception) {
                call.application.log.error("Error registering payment", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = e.message)
                )
            }
        }
    }
}

