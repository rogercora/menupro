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
                    
                    // Generate explicit UUID for the order to avoid enum casting issues
                    val newPedidoId = UUID.randomUUID()
                    
                    val safeNome = request.clienteNome.replace("'", "''")
                    val safeTelefone = request.clienteTelefone?.replace("'", "''")
                    val safeObs = request.observacoes?.replace("'", "''")
                    
                    val mesaIdSql = mesaId?.let { "'$it'::uuid" } ?: "NULL"
                    val telefoneSql = safeTelefone?.let { "'$it'" } ?: "NULL"
                    val obsSql = safeObs?.let { "'$it'" } ?: "NULL"
                    
                    // Use raw SQL to handle ENUM columns (tipo_pedido, origem_pedido, status_pedido)
                    org.jetbrains.exposed.sql.transactions.TransactionManager.current().exec(
                        """
                        INSERT INTO pedidos (
                            id, loja_id, numero_pedido, tipo, origem, mesa_id,
                            cliente_nome, cliente_telefone, status,
                            subtotal_itens, taxa_servico_valor, desconto_valor, valor_total,
                            observacoes_gerais
                        )
                        VALUES (
                            '${newPedidoId}'::uuid,
                            '${defaultLojaId}'::uuid,
                            DEFAULT,
                            'mesa'::tipo_pedido,
                            'tablet_mesa'::origem_pedido,
                            $mesaIdSql,
                            '$safeNome',
                            $telefoneSql,
                            'pendente'::status_pedido,
                            ${request.subtotal},
                            ${request.taxaServico},
                            ${request.desconto},
                            ${request.total},
                            $obsSql
                        )
                        """.trimIndent()
                    )
                    
                    // Insert order items (status_item is enum status_pedido in the DB)
                    request.itens.forEach { item ->
                        val itemId = UUID.randomUUID()
                        val safeNomeProduto = item.nomeProduto.replace("'", "''")
                        val safeObsItem = item.observacao?.replace("'", "''")
                        val obsItemSql = safeObsItem?.let { "'$it'" } ?: "NULL"
                        val produtoIdSql = try {
                            if (item.produtoId.isNotBlank()) "'${UUID.fromString(item.produtoId)}'::uuid" else "NULL"
                        } catch (e: Exception) {
                            "NULL"
                        }
                        val variacoesJson = Json.encodeToString(item.variacoes).replace("'", "''")
                        
                        org.jetbrains.exposed.sql.transactions.TransactionManager.current().exec(
                            """
                            INSERT INTO itens_pedido (
                                id, pedido_id, produto_id, nome_produto, quantidade,
                                variacoes_json, preco_unitario_base, preco_adicional_variacoes,
                                preco_unitario_final, preco_total, observacao_item, status_item
                            )
                            VALUES (
                                '${itemId}'::uuid,
                                '${newPedidoId}'::uuid,
                                $produtoIdSql,
                                '$safeNomeProduto',
                                ${item.quantidade},
                                '$variacoesJson',
                                ${item.precoUnitario},
                                ${item.variacoes.sumOf { v -> v.precoAdicional }},
                                ${item.precoUnitario},
                                ${item.precoTotal},
                                $obsItemSql,
                                'pendente'::status_pedido
                            )
                            """.trimIndent()
                        )
                    }
                    
                    // Update mesa status to occupied (status_mesa enum)
                    if (mesaId != null) {
                        org.jetbrains.exposed.sql.transactions.TransactionManager.current().exec(
                            """
                            UPDATE mesas
                            SET status = 'ocupada'::status_mesa
                            WHERE id = '${mesaId}'::uuid
                            """.trimIndent()
                        )
                    }
                    
                    newPedidoId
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
                    val baseQuery = Pedidos.selectAll()

                    val rows = if (mesaNumero != null) {
                        val mesaId = Mesas.selectAll().where { Mesas.numero eq mesaNumero }
                            .firstOrNull()?.get(Mesas.id)?.value
                        if (mesaId != null) {
                            baseQuery.andWhere { Pedidos.mesaId eq mesaId }
                        } else {
                            baseQuery
                        }
                    } else {
                        baseQuery
                    }
                        .orderBy(Pedidos.horaPedido, SortOrder.DESC)
                        .limit(50)
                        .toList()

                    // Filtro por status aplicado em Kotlin para evitar problemas com ENUM
                    val filtered = if (!statusParam.isNullOrBlank()) {
                        rows.filter { it[Pedidos.status] == statusParam }
                    } else {
                        rows
                    }

                    filtered.map { row ->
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
            val cancelReason = call.request.queryParameters["motivo"]
            
            if (pedidoId == null || newStatus == null) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Any>(success = false, error = "pedidoId and status required")
                )
                return@patch
            }
            
            try {
                dbQuery {
                    val idUuid = UUID.fromString(pedidoId)
                    val existingObs = Pedidos
                        .slice(Pedidos.observacoesGerais)
                        .select { Pedidos.id eq idUuid }
                        .firstOrNull()
                        ?.get(Pedidos.observacoesGerais)
                    
                    Pedidos.update({ Pedidos.id eq idUuid }) {
                        it[status] = newStatus
                        when (newStatus) {
                            "em_preparo" -> it[horaInicioPreparo] = Instant.now()
                            "pronto" -> it[horaPronto] = Instant.now()
                            "cancelado" -> {
                                if (!cancelReason.isNullOrBlank()) {
                                    val base = existingObs ?: ""
                                    val appended = if (base.isBlank()) {
                                        "Cancelado: $cancelReason"
                                    } else {
                                        "$base\n\nCancelado: $cancelReason"
                                    }
                                    it[observacoesGerais] = appended
                                }
                            }
                        }
                    }
                }
                
                call.respond(
                    ApiResponse<Map<String, String>>(
                        success = true,
                        data = mapOf("status" to newStatus),
                        message = "Status atualizado para: $newStatus"
                    )
                )
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Any>(success = false, error = e.message)
                )
            }
        }
    }
}
