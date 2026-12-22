package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.ItensPedido
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.database.tables.Produtos
import com.menupro.server.models.*
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.sql.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val VALID_ORDER_STATUSES = setOf("pendente", "em_preparo", "pronto", "em_entrega", "entregue", "cancelado")
private val wsOrderJson = Json { ignoreUnknownKeys = true }

private data class ComputedOrderItem(
    val produtoId: UUID,
    val nomeProduto: String,
    val quantidade: Int,
    val variacoesJson: String,
    val precoUnitarioBase: BigDecimal,
    val precoAdicional: BigDecimal,
    val precoUnitarioFinal: BigDecimal,
    val precoTotal: BigDecimal,
    val observacao: String?
)

fun Route.pedidosRoutes() {
    authenticate("auth-jwt") {
        route("/api/pedidos") {

            // POST - Create new order (server-side price recalculation + parameterized Exposed insert + WS broadcast)
            post {
                val principal = call.requireRoles("cliente_mesa", "garcom", "caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val request = call.receive<CriarPedidoRequest>()

                    if (request.itens.isEmpty()) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "O pedido deve ter pelo menos 1 item")
                        )
                        return@post
                    }

                    if (request.itens.any { it.quantidade <= 0 }) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "Quantidade de item deve ser maior que zero")
                        )
                        return@post
                    }

                    val produtoUuids = request.itens.mapNotNull {
                        runCatching { UUID.fromString(it.produtoId) }.getOrNull()
                    }.distinct()

                    if (produtoUuids.size != request.itens.map { it.produtoId }.distinct().size) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "Um ou mais produtoId são inválidos")
                        )
                        return@post
                    }

                    val origemPedido = if (principal.getPerfil() == "garcom") "tablet_garcom" else "tablet_mesa"
                    val canApplyDiscount = principal.getPerfil() in setOf("caixa", "gerente", "admin")
                    val creatorUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()

                    val result = dbQuery {
                        // Resolve mesaId within store
                        val mesaRow = when {
                            request.mesaNumero != null -> Mesas.selectAll()
                                .where { (Mesas.lojaId eq lojaUuid) and (Mesas.numero eq request.mesaNumero) }
                                .singleOrNull()
                            !request.mesaId.isNullOrBlank() -> {
                                val parsed = runCatching { UUID.fromString(request.mesaId) }.getOrNull()
                                    ?: return@dbQuery Result.failure<Triple<UUID, Int, BigDecimal>>(
                                        IllegalArgumentException("mesaId inválido")
                                    )
                                Mesas.selectAll()
                                    .where { (Mesas.lojaId eq lojaUuid) and (Mesas.id eq parsed) }
                                    .singleOrNull()
                            }
                            else -> null
                        }
                        val resolvedMesaId = mesaRow?.get(Mesas.id)?.value
                        val resolvedMesaNumero = mesaRow?.get(Mesas.numero)

                        // Batch-load real products from database to prevent price tampering
                        val produtosMap = Produtos.selectAll()
                            .where {
                                (Produtos.lojaId eq lojaUuid) and
                                    (Produtos.id inList produtoUuids) and
                                    (Produtos.ativo eq true)
                            }
                            .associateBy { it[Produtos.id].value }

                        // Batch-load variations and options to validate required groups and prevent price tampering
                        val variacoesMap = loadVariacoesByProduto(produtoUuids)

                        val computedItems = mutableListOf<ComputedOrderItem>()
                        for (item in request.itens) {
                            val prodUuid = UUID.fromString(item.produtoId)
                            val prodRow = produtosMap[prodUuid]
                                ?: return@dbQuery Result.failure<Triple<UUID, Int, BigDecimal>>(
                                    IllegalArgumentException("Produto não encontrado ou inativo: ${item.nomeProduto}")
                                )

                            val prodVariacoes = variacoesMap[prodUuid].orEmpty()
                            val optionsById = prodVariacoes
                                .flatMap { v -> v.opcoes.map { o -> o.id to (v to o) } }
                                .toMap()
                            val optionsByNames = prodVariacoes
                                .flatMap { v ->
                                    v.opcoes.map { o ->
                                        (v.nomeVariacao.trim().lowercase() to o.nomeOpcao.trim().lowercase()) to (v to o)
                                    }
                                }
                                .toMap()

                            val resolvedVariacoes = mutableListOf<VariacaoSelecionadaDTO>()
                            val selectedVariationIds = mutableSetOf<String>()

                            for (sel in item.variacoes) {
                                val match = sel.opcaoId?.takeIf { it.isNotBlank() }?.let { optionsById[it] }
                                    ?: optionsByNames[sel.nomeVariacao.trim().lowercase() to sel.nomeOpcao.trim().lowercase()]
                                    ?: return@dbQuery Result.failure<Triple<UUID, Int, BigDecimal>>(
                                        IllegalArgumentException(
                                            "Opção inválida para ${prodRow[Produtos.nome]}: ${sel.nomeVariacao} - ${sel.nomeOpcao}"
                                        )
                                    )

                                val (variacao, opcao) = match
                                if (!opcao.disponivel) {
                                    return@dbQuery Result.failure<Triple<UUID, Int, BigDecimal>>(
                                        IllegalArgumentException("Opção indisponível: ${opcao.nomeOpcao}")
                                    )
                                }
                                selectedVariationIds += variacao.id
                                resolvedVariacoes += VariacaoSelecionadaDTO(
                                    opcaoId = opcao.id,
                                    nomeVariacao = variacao.nomeVariacao,
                                    nomeOpcao = opcao.nomeOpcao,
                                    precoAdicional = opcao.precoAdicional
                                )
                            }

                            // Validate required variation groups that have at least one available option
                            val missingRequired = prodVariacoes.firstOrNull { v ->
                                v.obrigatorio && v.opcoes.any { it.disponivel } && v.id !in selectedVariationIds
                            }
                            if (missingRequired != null) {
                                return@dbQuery Result.failure<Triple<UUID, Int, BigDecimal>>(
                                    IllegalArgumentException(
                                        "Selecione uma opção obrigatória para '${missingRequired.nomeVariacao}' em ${prodRow[Produtos.nome]}"
                                    )
                                )
                            }

                            val unitBase = (prodRow[Produtos.precoPromocional] ?: prodRow[Produtos.precoBase])
                                .setScale(2, RoundingMode.HALF_UP)
                            val unitAdd = resolvedVariacoes
                                .fold(BigDecimal.ZERO) { acc, v -> acc + BigDecimal.valueOf(maxOf(0.0, v.precoAdicional)) }
                                .setScale(2, RoundingMode.HALF_UP)
                            val unitFinal = (unitBase + unitAdd).setScale(2, RoundingMode.HALF_UP)
                            val lineTotal = (unitFinal * BigDecimal.valueOf(item.quantidade.toLong()))
                                .setScale(2, RoundingMode.HALF_UP)

                            computedItems += ComputedOrderItem(
                                produtoId = prodUuid,
                                nomeProduto = prodRow[Produtos.nome],
                                quantidade = item.quantidade,
                                variacoesJson = wsOrderJson.encodeToString(resolvedVariacoes),
                                precoUnitarioBase = unitBase,
                                precoAdicional = unitAdd,
                                precoUnitarioFinal = unitFinal,
                                precoTotal = lineTotal,
                                observacao = item.observacao?.takeIf { it.isNotBlank() }
                            )
                        }

                        val subtotal = computedItems
                            .fold(BigDecimal.ZERO) { acc, it -> acc + it.precoTotal }
                            .setScale(2, RoundingMode.HALF_UP)
                        val taxaServico = if (request.taxaServico > 0.0) {
                            subtotal.multiply(BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP)
                        } else {
                            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                        }
                        val desconto = if (canApplyDiscount && request.desconto > 0.0) {
                            BigDecimal.valueOf(request.desconto).setScale(2, RoundingMode.HALF_UP).min(subtotal)
                        } else {
                            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                        }
                        val total = (subtotal - desconto + taxaServico).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)

                        val newPedidoId = UUID.randomUUID()
                        val now = Instant.now()

                        val insertedPedido = Pedidos.insert {
                            it[id] = newPedidoId
                            it[lojaId] = lojaUuid
                            it[tipo] = "mesa"
                            it[origem] = origemPedido
                            it[mesaId] = resolvedMesaId
                            it[clienteNome] = request.clienteNome.trim().ifBlank {
                                resolvedMesaNumero?.let { n -> "Mesa $n" } ?: "Cliente"
                            }
                            it[clienteTelefone] = request.clienteTelefone?.takeIf { t -> t.isNotBlank() }
                            it[status] = "pendente"
                            it[horaPedido] = now
                            it[subtotalItens] = subtotal
                            it[descontoValor] = desconto
                            it[taxaServicoValor] = taxaServico
                            it[valorTotal] = total
                            it[observacoesGerais] = request.observacoes?.takeIf { o -> o.isNotBlank() }
                            it[statusPagamento] = "pendente"
                            if (principal.getPerfil() != "cliente_mesa") {
                                it[garcomResponsavelId] = creatorUuid
                            }
                            it[createdAt] = now
                        }

                        val numeroPedido = insertedPedido[Pedidos.numeroPedido]

                        computedItems.forEach { ci ->
                            ItensPedido.insert {
                                it[id] = UUID.randomUUID()
                                it[pedidoId] = newPedidoId
                                it[produtoId] = ci.produtoId
                                it[nomeProduto] = ci.nomeProduto
                                it[quantidade] = ci.quantidade
                                it[variacoesJson] = ci.variacoesJson
                                it[precoUnitarioBase] = ci.precoUnitarioBase
                                it[precoAdicionalVariacoes] = ci.precoAdicional
                                it[precoUnitarioFinal] = ci.precoUnitarioFinal
                                it[precoTotal] = ci.precoTotal
                                it[observacaoItem] = ci.observacao
                                it[statusItem] = "pendente"
                                it[createdAt] = now
                            }
                        }

                        if (resolvedMesaId != null) {
                            Mesas.update({ (Mesas.id eq resolvedMesaId) and (Mesas.lojaId eq lojaUuid) }) {
                                it[status] = "ocupada"
                            }
                        }

                        Result.success(Triple(newPedidoId, numeroPedido, total))
                    }

                    val (pedidoId, numeroPedido, total) = result.getOrElse { err ->
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = err.message ?: "Pedido inválido")
                        )
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "order_created",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "pedidoId" to pedidoId.toString(),
                                "numeroPedido" to numeroPedido.toString(),
                                "mesaNumero" to (request.mesaNumero?.toString() ?: ""),
                                "status" to "pendente",
                                "total" to total.toPlainString()
                            )
                        )
                    )

                    call.respond(
                        HttpStatusCode.Created,
                        ApiResponse(
                            success = true,
                            data = mapOf(
                                "pedidoId" to pedidoId.toString(),
                                "numeroPedido" to numeroPedido.toString(),
                                "total" to total.toPlainString()
                            ),
                            message = "Pedido criado com sucesso!"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error creating order", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao criar pedido")
                    )
                }
            }

            // GET - List orders (SQL filtering before limit + batch queries, no N+1)
            get {
                val principal = call.requireRoles() ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val mesaNumero = call.request.queryParameters["mesa"]?.toIntOrNull()
                val statusParam = call.request.queryParameters["status"]?.trim()?.takeIf { it.isNotBlank() }
                val apenasHoje = call.request.queryParameters["apenas_hoje"]
                    ?.equals("true", ignoreCase = true) == true
                val apenasAbertos = call.request.queryParameters["apenas_abertos"]
                    ?.equals("true", ignoreCase = true) == true ||
                    principal.getPerfil() == "cliente_mesa"

                if (statusParam != null && statusParam !in VALID_ORDER_STATUSES) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<List<PedidoDTO>>(success = false, error = "Status inválido: $statusParam")
                    )
                    return@get
                }

                try {
                    val pedidos = dbQuery {
                        var query = Pedidos.selectAll().where { Pedidos.lojaId eq lojaUuid }

                        if (mesaNumero != null) {
                            val mesaRow = Mesas.selectAll()
                                .where { (Mesas.lojaId eq lojaUuid) and (Mesas.numero eq mesaNumero) }
                                .singleOrNull()
                                ?: return@dbQuery emptyList()
                            // Never expose stale unpaid orders to a new customer sitting at a 'livre' table
                            if (apenasAbertos && mesaRow[Mesas.status] == "livre") {
                                return@dbQuery emptyList()
                            }
                            query = query.andWhere { Pedidos.mesaId eq mesaRow[Mesas.id].value }
                        }

                        if (statusParam != null) {
                            query = query.andWhere { Pedidos.status eq statusParam }
                        }

                        if (apenasHoje) {
                            val inicio = resolveExpedienteStart(lojaUuid)
                            query = query.andWhere { Pedidos.horaPedido greaterEq inicio }
                        }

                        if (apenasAbertos) {
                            query = query.andWhere {
                                (Pedidos.statusPagamento eq "pendente") and (Pedidos.status neq "cancelado")
                            }
                        }

                        val rows = query
                            .orderBy(Pedidos.horaPedido, SortOrder.DESC)
                            .limit(50)
                            .toList()

                        if (rows.isEmpty()) return@dbQuery emptyList()

                        val pedidoIds = rows.map { it[Pedidos.id].value }
                        val mesaIds = rows.mapNotNull { it[Pedidos.mesaId] }.distinct()

                        val itemsByPedido = ItensPedido.selectAll()
                            .where { ItensPedido.pedidoId inList pedidoIds }
                            .groupBy { it[ItensPedido.pedidoId] }

                        val mesaNumberById = if (mesaIds.isNotEmpty()) {
                            Mesas.selectAll()
                                .where { Mesas.id inList mesaIds }
                                .associate { it[Mesas.id].value to it[Mesas.numero] }
                        } else {
                            emptyMap()
                        }

                        val formatter = DateTimeFormatter.ofPattern("HH:mm")
                            .withZone(ZoneId.systemDefault())

                        rows.map { row ->
                            val pedidoId = row[Pedidos.id].value
                            val itens = itemsByPedido[pedidoId].orEmpty().map { itemRow ->
                                val parsedVariacoes = runCatching {
                                    wsOrderJson.decodeFromString<List<VariacaoSelecionadaDTO>>(
                                        itemRow[ItensPedido.variacoesJson]
                                    )
                                }.getOrDefault(emptyList())

                                ItemPedidoDTO(
                                    produtoId = itemRow[ItensPedido.produtoId]?.toString() ?: "",
                                    nomeProduto = itemRow[ItensPedido.nomeProduto],
                                    quantidade = itemRow[ItensPedido.quantidade],
                                    precoUnitario = itemRow[ItensPedido.precoUnitarioFinal].toDouble(),
                                    precoTotal = itemRow[ItensPedido.precoTotal].toDouble(),
                                    observacao = itemRow[ItensPedido.observacaoItem],
                                    variacoes = parsedVariacoes
                                )
                            }

                            PedidoDTO(
                                id = pedidoId.toString(),
                                numeroPedido = row[Pedidos.numeroPedido],
                                mesaNumero = row[Pedidos.mesaId]?.let { mesaNumberById[it] },
                                clienteNome = row[Pedidos.clienteNome],
                                status = row[Pedidos.status],
                                itens = itens,
                                subtotal = row[Pedidos.subtotalItens].toDouble(),
                                taxaServico = row[Pedidos.taxaServicoValor].toDouble(),
                                desconto = row[Pedidos.descontoValor].toDouble(),
                                total = row[Pedidos.valorTotal].toDouble(),
                                horaPedido = formatter.format(row[Pedidos.horaPedido]),
                                observacoes = row[Pedidos.observacoesGerais],
                                statusPagamento = row[Pedidos.statusPagamento]
                            )
                        }
                    }

                    call.respond(ApiResponse(success = true, data = pedidos))
                } catch (e: Exception) {
                    call.application.log.error("Error listing orders", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<List<PedidoDTO>>(success = false, error = "Erro ao listar pedidos")
                    )
                }
            }

            // PATCH - Update order status (staff roles only)
            patch("/{id}/status") {
                val principal = call.requireRoles("cheff", "garcom", "caixa", "gerente", "admin") ?: return@patch
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val pedidoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "pedidoId inválido")
                    )

                val newStatus = call.request.queryParameters["status"]?.trim()
                val cancelReason = call.request.queryParameters["motivo"]?.trim()?.takeIf { it.isNotBlank() }

                if (newStatus == null || newStatus !in VALID_ORDER_STATUSES) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "Status inválido: $newStatus")
                    )
                    return@patch
                }

                try {
                    val perfil = principal.getPerfil()
                    val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                    val userNome = principal.getNome()

                    val outcome = dbQuery {
                        val existing = Pedidos.selectAll()
                            .where { (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery Triple(HttpStatusCode.NotFound, "Pedido não encontrado", null as Pair<String, Int>?)

                        val isWalkout = existing[Pedidos.observacoesGerais]?.contains("[PENDENCIA_EVASAO") == true
                        if (newStatus == "cancelado" && isWalkout) {
                            if (perfil !in setOf("gerente", "admin")) {
                                return@dbQuery Triple(
                                    HttpStatusCode.Forbidden,
                                    "Apenas Gerente ou Admin pode dar baixa em conta sem pagamento.",
                                    null
                                )
                            }
                            if (cancelReason.isNullOrBlank()) {
                                return@dbQuery Triple(
                                    HttpStatusCode.BadRequest,
                                    "Informe o motivo da baixa da conta sem pagamento.",
                                    null
                                )
                            }
                        }

                        val now = Instant.now()
                        Pedidos.update({ (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }) {
                            it[status] = newStatus
                            when (newStatus) {
                                "em_preparo" -> {
                                    it[horaInicioPreparo] = now
                                    it[cheffResponsavelId] = userUuid
                                }
                                "pronto" -> {
                                    it[horaPronto] = now
                                    it[cheffResponsavelId] = existing[Pedidos.cheffResponsavelId] ?: userUuid
                                }
                                "entregue" -> it[horaEntregue] = now
                                "cancelado" -> {
                                    if (cancelReason != null) {
                                        it[motivoCancelamento] = cancelReason
                                    }
                                    it[statusPagamento] = "cancelado"
                                    it[canceladoPor] = userUuid
                                }
                            }
                        }

                        ItensPedido.update({ ItensPedido.pedidoId eq pedidoUuid }) {
                            it[statusItem] = newStatus
                        }

                        if (newStatus == "cancelado") {
                            Auditoria.insert {
                                it[lojaId] = lojaUuid
                                it[tipo] = "alerta"
                                it[tabelaAfetada] = "pedidos"
                                it[registroId] = pedidoUuid
                                it[usuarioId] = userUuid
                                it[usuarioNome] = userNome
                                it[perfilUsuario] = perfil.takeIf { p -> p.isNotBlank() }
                                it[descricao] = if (isWalkout) {
                                    "Baixa de conta sem pagamento (Pedido #${existing[Pedidos.numeroPedido]}). Motivo: $cancelReason"
                                } else {
                                    "Pedido #${existing[Pedidos.numeroPedido]} cancelado." +
                                        (cancelReason?.let { r -> " Motivo: $r" } ?: "")
                                }
                                it[createdAt] = now
                            }
                        }

                        Triple(HttpStatusCode.OK, "ok", existing[Pedidos.tipo] to existing[Pedidos.numeroPedido])
                    }

                    val (httpStatus, outcomeMsg, orderInfo) = outcome
                    if (httpStatus != HttpStatusCode.OK) {
                        call.respond(
                            httpStatus,
                            ApiResponse<Map<String, String>>(success = false, error = outcomeMsg)
                        )
                        return@patch
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "order_status_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "pedidoId" to pedidoUuid.toString(),
                                "status" to newStatus
                            )
                        )
                    )
                    if (orderInfo?.first == "delivery") {
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(
                                type = "delivery_updated",
                                lojaId = lojaUuid.toString(),
                                payload = mapOf("pedidoId" to pedidoUuid.toString(), "status" to newStatus)
                            ),
                            targetRoles = setOf("caixa", "gerente", "admin")
                        )
                        if (newStatus == "pronto") {
                            RealtimeHub.broadcast(
                                lojaId = lojaUuid.toString(),
                                event = RealtimeEvent(
                                    type = "delivery_ready_for_pickup",
                                    lojaId = lojaUuid.toString(),
                                    payload = mapOf(
                                        "pedidoId" to pedidoUuid.toString(),
                                        "numeroPedido" to orderInfo.second.toString(),
                                        "cheffNome" to userNome
                                    )
                                )
                            )
                        }
                    }

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("pedidoId" to pedidoUuid.toString(), "status" to newStatus),
                            message = "Status atualizado para: $newStatus"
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
        }
    }
}
