package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.ItensPedido
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.database.tables.Mesas
import com.menupro.server.models.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.sql.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

// Default loja ID for single-tenant mode
private val defaultLojaId = UUID.fromString("00000000-0000-0000-0000-000000000001")

fun Route.pedidosRoutes() {
    route("/api/pedidos") {
        
        // POST - Create new order
        post {
            try {
                val request = call.receive<CriarPedidoRequest>()
                
                val pedidoId = dbQuery {
                    // Get mesa ID if provided
                    val mesaId = if (request.mesaNumero != null) {
                        Mesas.selectAll().where { Mesas.numero eq request.mesaNumero }
                            .firstOrNull()?.get(Mesas.id)?.value
                    } else {
                        request.mesaId?.let { UUID.fromString(it) }
                    }
                    
                    // Insert order
                    val newPedidoId = Pedidos.insertAndGetId {
                        it[lojaId] = defaultLojaId
                        it[tipo] = "mesa"
                        it[origem] = "tablet_mesa"
                        it[Pedidos.mesaId] = mesaId
                        it[clienteNome] = request.clienteNome
                        it[clienteTelefone] = request.clienteTelefone
                        it[status] = "pendente"
                        it[subtotalItens] = request.subtotal.toBigDecimal()
                        it[taxaServicoValor] = request.taxaServico.toBigDecimal()
                        it[descontoValor] = request.desconto.toBigDecimal()
                        it[valorTotal] = request.total.toBigDecimal()
                        it[observacoesGerais] = request.observacoes
                    }
                    
                    // Insert order items
                    request.itens.forEach { item ->
                        ItensPedido.insert {
                            it[pedidoId] = newPedidoId.value
                            it[produtoId] = item.produtoId.let { id -> 
                                try { UUID.fromString(id) } catch (e: Exception) { null }
                            }
                            it[nomeProduto] = item.nomeProduto
                            it[quantidade] = item.quantidade
                            it[variacoesJson] = Json.encodeToString(item.variacoes)
                            it[precoUnitarioBase] = item.precoUnitario.toBigDecimal()
                            it[precoAdicionalVariacoes] = item.variacoes.sumOf { v -> v.precoAdicional }.toBigDecimal()
                            it[precoUnitarioFinal] = item.precoUnitario.toBigDecimal()
                            it[precoTotal] = item.precoTotal.toBigDecimal()
                            it[observacaoItem] = item.observacao
                            it[statusItem] = "pendente"
                        }
                    }
                    
                    // Update mesa status to occupied
                    if (mesaId != null) {
                        Mesas.update({ Mesas.id eq mesaId }) {
                            it[status] = "ocupada"
                        }
                    }
                    
                    newPedidoId.value
                }
                
                call.respond(
                    HttpStatusCode.Created,
                    ApiResponse<Map<String, String>>(
                        success = true,
                        data = mapOf("pedidoId" to pedidoId.toString()),
                        message = "Pedido criado com sucesso!"
                    )
                )
            } catch (e: Exception) {
                call.application.log.error("Error creating order", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Any>(success = false, error = e.message ?: "Erro ao criar pedido")
                )
            }
        }
        
        // GET - List orders (optionally by mesa)
        get {
            val mesaNumero = call.request.queryParameters["mesa"]?.toIntOrNull()
            val statusParam = call.request.queryParameters["status"]
            
            try {
                val pedidos = dbQuery {
                    var query = Pedidos.selectAll()
                    
                    if (mesaNumero != null) {
                        val mesaId = Mesas.selectAll().where { Mesas.numero eq mesaNumero }
                            .firstOrNull()?.get(Mesas.id)?.value
                        if (mesaId != null) {
                            query = query.andWhere { Pedidos.mesaId eq mesaId }
                        }
                    }
                    
                    if (statusParam != null) {
                        query = query.andWhere { Pedidos.status eq statusParam }
                    }
                    
                    query.orderBy(Pedidos.horaPedido, SortOrder.DESC)
                        .limit(50)
                        .map { row ->
                            val pedidoId = row[Pedidos.id].value
                            
                            // Get order items
                            val itens = ItensPedido.selectAll().where { ItensPedido.pedidoId eq pedidoId }
                                .map { itemRow ->
                                    ItemPedidoDTO(
                                        produtoId = itemRow[ItensPedido.produtoId]?.toString() ?: "",
                                        nomeProduto = itemRow[ItensPedido.nomeProduto],
                                        quantidade = itemRow[ItensPedido.quantidade],
                                        precoUnitario = itemRow[ItensPedido.precoUnitarioFinal].toDouble(),
                                        precoTotal = itemRow[ItensPedido.precoTotal].toDouble(),
                                        observacao = itemRow[ItensPedido.observacaoItem]
                                    )
                                }
                            
                            // Get mesa number if exists
                            val mesaNum = row[Pedidos.mesaId]?.let { mesaId ->
                                Mesas.selectAll().where { Mesas.id eq mesaId }
                                    .firstOrNull()?.get(Mesas.numero)
                            }
                            
                            val formatter = DateTimeFormatter.ofPattern("HH:mm")
                                .withZone(ZoneId.systemDefault())
                            
                            PedidoDTO(
                                id = pedidoId.toString(),
                                numeroPedido = row[Pedidos.numeroPedido],
                                mesaNumero = mesaNum,
                                clienteNome = row[Pedidos.clienteNome],
                                status = row[Pedidos.status],
                                itens = itens,
                                subtotal = row[Pedidos.subtotalItens].toDouble(),
                                taxaServico = row[Pedidos.taxaServicoValor].toDouble(),
                                desconto = row[Pedidos.descontoValor].toDouble(),
                                total = row[Pedidos.valorTotal].toDouble(),
                                horaPedido = formatter.format(row[Pedidos.horaPedido]),
                                observacoes = row[Pedidos.observacoesGerais]
                            )
                        }
                }
                
                call.respond(ApiResponse<List<PedidoDTO>>(success = true, data = pedidos))
            } catch (e: Exception) {
                call.application.log.error("Error listing orders", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<List<PedidoDTO>>(success = false, error = e.message)
                )
            }
        }
        
        // PATCH - Update order status
        patch("/{id}/status") {
            val pedidoId = call.parameters["id"]
            val newStatus = call.request.queryParameters["status"]
            
            if (pedidoId == null || newStatus == null) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Any>(success = false, error = "pedidoId and status required")
                )
                return@patch
            }
            
            try {
                dbQuery {
                    Pedidos.update({ Pedidos.id eq UUID.fromString(pedidoId) }) {
                        it[status] = newStatus
                        when (newStatus) {
                            "em_preparo" -> it[horaInicioPreparo] = Instant.now()
                            "pronto" -> it[horaPronto] = Instant.now()
                        }
                    }
                }
                
                call.respond(ApiResponse<Unit>(success = true, message = "Status atualizado para: $newStatus"))
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Any>(success = false, error = e.message)
                )
            }
        }
    }
}
