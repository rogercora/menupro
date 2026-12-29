package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.ItensPedido
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pagamentos
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.database.tables.PontosCliente
import com.menupro.server.database.tables.Produtos
import com.menupro.server.database.tables.Usuarios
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

internal const val TOTEM_AWAITING_PAYMENT_TAG = "[TOTEM_AGUARDANDO_PAGAMENTO]"
internal const val TOTEM_PAID_TAG = "[TOTEM_PAGO]"
private val VALID_ORDER_STATUSES = setOf("pendente", "em_preparo", "pronto", "em_entrega", "entregue", "cancelado")
private val wsOrderJson = Json { ignoreUnknownKeys = true }

internal fun resolveOrderItemKitchenRouting(
    isOpenItem: Boolean,
    catalogSendToKitchen: Boolean,
    requestedSendToKitchen: Boolean?
): Boolean = if (isOpenItem) requestedSendToKitchen ?: false else catalogSendToKitchen

internal fun normalizeQuickTillPaymentMethod(raw: String, pais: String): String {
    return when (raw.trim().lowercase()) {
        "dinheiro", "cash" -> "dinheiro"
        "credito", "cartao_credito" -> "cartao_credito"
        "debito", "cartao_debito", "card", "chip_pin" -> "cartao_debito"
        "voucher" -> "voucher"
        "pix" -> {
            if (pais.equals("UK", ignoreCase = true)) {
                throw IllegalArgumentException("PIX is not available for UK stores")
            }
            "pix"
        }
        else -> throw IllegalArgumentException("Forma de pagamento inválida: $raw")
    }
}

private data class CreatedOrderPayload(
    val pedidoId: UUID,
    val numeroPedido: Int,
    val total: BigDecimal,
    val tipoPedido: String,
    val awaitingTill: Boolean,
    val hasKitchenItems: Boolean,
    val quickTillPaid: Boolean = false,
    val loyalty: LoyaltyAccrualResult? = null
)

private data class CancelAuditEntry(
    val usuarioNome: String?,
    val perfilUsuario: String?,
    val createdAt: Instant,
    val tipo: String,
    val descricao: String?
)

private data class ComputedOrderItem(
    val produtoId: UUID?,
    val nomeProduto: String,
    val quantidade: Int,
    val variacoesJson: String,
    val precoUnitarioBase: BigDecimal,
    val precoAdicional: BigDecimal,
    val precoUnitarioFinal: BigDecimal,
    val precoTotal: BigDecimal,
    val observacao: String?,
    val enviarCozinha: Boolean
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

                    val isQuickTill = request.fluxoCaixaRapido
                    val hasOpenItems = request.itens.any { it.itemAvulso }
                    val canUseQuickTill = principal.getPerfil() in setOf("caixa", "gerente", "admin")
                    if ((isQuickTill || hasOpenItems) && !canUseQuickTill) {
                        call.respond(
                            HttpStatusCode.Forbidden,
                            ApiResponse<Map<String, String>>(
                                success = false,
                                error = "Apenas Caixa, Gerente ou Admin podem usar venda rápida ou item avulso"
                            )
                        )
                        return@post
                    }

                    val regularItems = request.itens.filterNot { it.itemAvulso }
                    val produtoUuids = regularItems.mapNotNull {
                        runCatching { UUID.fromString(it.produtoId) }.getOrNull()
                    }.distinct()

                    if (produtoUuids.size != regularItems.map { it.produtoId }.distinct().size) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "Um ou mais produtoId são inválidos")
                        )
                        return@post
                    }

                    val isTotem = request.fluxoTotem
                    val normalizedTipo = when {
                        isQuickTill && request.tipoPedido.trim().lowercase() == "mesa" -> "mesa"
                        isQuickTill -> "para_levar"
                        isTotem && request.tipoPedido.trim().lowercase() == "para_levar" -> "para_levar"
                        else -> "mesa"
                    }
                    val origemPedido = when {
                        isTotem || isQuickTill -> "balcao"
                        principal.getPerfil() == "garcom" -> "tablet_garcom"
                        else -> "tablet_mesa"
                    }
                    val totemPayMode = request.pagamentoTotem?.trim()?.lowercase() ?: "pagar_no_caixa"
                    val isTotemPaidNow = isTotem && totemPayMode == "pago_totem"
                    val canApplyDiscount = canUseQuickTill
                    val creatorUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()

                    val result = dbQuery {
                        val storeSettings = loadStoreSettings(lojaUuid)
                        if (isTotem && !isTotemPaidNow && !storeSettings.totemPermitirPagarNoCaixa) {
                            return@dbQuery Result.failure<CreatedOrderPayload>(
                                IllegalArgumentException("Pagamento no balcão/Till está desativado para o Totem nesta loja")
                            )
                        }
                        if (isTotem && normalizedTipo == "mesa" && storeSettings.totemUsarMesasEatIn &&
                            request.mesaNumero == null && request.mesaId.isNullOrBlank()
                        ) {
                            return@dbQuery Result.failure<CreatedOrderPayload>(
                                IllegalArgumentException("Informe o número da mesa/placa para Comer Aqui")
                            )
                        }

                        // Resolve mesaId within store (only for dine-in / Eat In)
                        val mesaRow = when {
                            (isTotem || isQuickTill) && normalizedTipo == "para_levar" -> null
                            request.mesaNumero != null -> Mesas.selectAll()
                                .where { (Mesas.lojaId eq lojaUuid) and (Mesas.numero eq request.mesaNumero) }
                                .singleOrNull()
                            !request.mesaId.isNullOrBlank() -> {
                                val parsed = runCatching { UUID.fromString(request.mesaId) }.getOrNull()
                                    ?: return@dbQuery Result.failure<CreatedOrderPayload>(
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
                        val produtosMap = if (produtoUuids.isNotEmpty()) {
                            Produtos.selectAll()
                                .where {
                                    (Produtos.lojaId eq lojaUuid) and
                                        (Produtos.id inList produtoUuids) and
                                        (Produtos.ativo eq true)
                                }
                                .associateBy { it[Produtos.id].value }
                        } else {
                            emptyMap()
                        }

                        // Batch-load variations and options to validate required groups and prevent price tampering
                        val variacoesMap = if (produtoUuids.isNotEmpty()) {
                            loadVariacoesByProduto(produtoUuids)
                        } else {
                            emptyMap()
                        }

                        val computedItems = mutableListOf<ComputedOrderItem>()
                        for (item in request.itens) {
                            if (item.itemAvulso) {
                                if (item.precoUnitario <= 0.0 || item.precoUnitario > 50000.0 || item.precoUnitario.isNaN()) {
                                    return@dbQuery Result.failure<CreatedOrderPayload>(
                                        IllegalArgumentException("Valor inválido para item avulso")
                                    )
                                }
                                val unitFinal = BigDecimal.valueOf(item.precoUnitario).setScale(2, RoundingMode.HALF_UP)
                                val lineTotal = (unitFinal * BigDecimal.valueOf(item.quantidade.toLong()))
                                    .setScale(2, RoundingMode.HALF_UP)
                                val openName = item.nomeProduto.trim().ifBlank {
                                    if (storeSettings.pais.equals("UK", ignoreCase = true)) "Open Item" else "Item Avulso"
                                }
                                computedItems += ComputedOrderItem(
                                    produtoId = null,
                                    nomeProduto = openName,
                                    quantidade = item.quantidade,
                                    variacoesJson = "[]",
                                    precoUnitarioBase = unitFinal,
                                    precoAdicional = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                                    precoUnitarioFinal = unitFinal,
                                    precoTotal = lineTotal,
                                    observacao = item.observacao?.takeIf { it.isNotBlank() },
                                    enviarCozinha = resolveOrderItemKitchenRouting(
                                        isOpenItem = true,
                                        catalogSendToKitchen = false,
                                        requestedSendToKitchen = item.enviarCozinha
                                    )
                                )
                                continue
                            }

                            val prodUuid = UUID.fromString(item.produtoId)
                            val prodRow = produtosMap[prodUuid]
                                ?: return@dbQuery Result.failure<CreatedOrderPayload>(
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
                                    ?: return@dbQuery Result.failure<CreatedOrderPayload>(
                                        IllegalArgumentException(
                                            "Opção inválida para ${prodRow[Produtos.nome]}: ${sel.nomeVariacao} - ${sel.nomeOpcao}"
                                        )
                                    )

                                val (variacao, opcao) = match
                                if (!opcao.disponivel) {
                                    return@dbQuery Result.failure<CreatedOrderPayload>(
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
                                return@dbQuery Result.failure<CreatedOrderPayload>(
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
                                observacao = item.observacao?.takeIf { it.isNotBlank() },
                                enviarCozinha = resolveOrderItemKitchenRouting(
                                    isOpenItem = false,
                                    catalogSendToKitchen = prodRow[Produtos.enviarCozinha],
                                    requestedSendToKitchen = null
                                )
                            )
                        }

                        val subtotal = computedItems
                            .fold(BigDecimal.ZERO) { acc, it -> acc + it.precoTotal }
                            .setScale(2, RoundingMode.HALF_UP)
                        val taxaServico = if (!isTotem && request.taxaServico > 0.0) {
                            subtotal.multiply(BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP)
                        } else if (isTotem && request.taxaServico > 0.0) {
                            BigDecimal.valueOf(request.taxaServico).setScale(2, RoundingMode.HALF_UP)
                        } else {
                            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                        }
                        val desconto = if (canApplyDiscount && request.desconto > 0.0) {
                            BigDecimal.valueOf(request.desconto).setScale(2, RoundingMode.HALF_UP).min(subtotal)
                        } else {
                            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                        }
                        val total = (subtotal - desconto + taxaServico).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                        val hasKitchenItems = computedItems.any { it.enviarCozinha }

                        val validatedQuickPayments = mutableListOf<Triple<String, BigDecimal, String?>>()
                        if (isQuickTill && request.pagamentosBalcao.isNotEmpty()) {
                            for (p in request.pagamentosBalcao) {
                                if (p.valor <= 0.0 || p.valor.isNaN()) {
                                    return@dbQuery Result.failure<CreatedOrderPayload>(
                                        IllegalArgumentException("Valor de pagamento inválido")
                                    )
                                }
                                val normalizedMethod = try {
                                    normalizeQuickTillPaymentMethod(p.forma, storeSettings.pais)
                                } catch (e: IllegalArgumentException) {
                                    return@dbQuery Result.failure<CreatedOrderPayload>(e)
                                }
                                val amountBd = BigDecimal.valueOf(p.valor).setScale(2, RoundingMode.HALF_UP)
                                validatedQuickPayments += Triple(normalizedMethod, amountBd, p.observacao?.trim()?.takeIf { it.isNotBlank() })
                            }
                        }
                        val quickTillPaidSum = validatedQuickPayments.fold(BigDecimal.ZERO) { acc, p -> acc + p.second }
                        val isQuickTillFullyPaid = isQuickTill && validatedQuickPayments.isNotEmpty() &&
                            quickTillPaidSum >= total && total >= BigDecimal.ZERO
                        val primaryQuickMethod = validatedQuickPayments.firstOrNull()?.first

                        val newPedidoId = UUID.randomUUID()
                        val now = Instant.now()
                        val formaTotem = when (request.formaPagamentoTotem?.trim()?.lowercase()) {
                            "credito", "cartao_credito" -> "cartao_credito"
                            "pix" -> "pix"
                            "dinheiro" -> "dinheiro"
                            "voucher" -> "voucher"
                            else -> "cartao_debito"
                        }
                        val baseObs = request.observacoes?.trim()?.takeIf { it.isNotBlank() }
                        val finalObs = when {
                            isTotem && isTotemPaidNow -> listOfNotNull(TOTEM_PAID_TAG, baseObs).joinToString("\n")
                            isTotem && !isTotemPaidNow -> listOfNotNull(TOTEM_AWAITING_PAYMENT_TAG, baseObs).joinToString("\n")
                            else -> baseObs
                        }

                        val initialOrderStatus = if (isQuickTill && isQuickTillFullyPaid && !hasKitchenItems) {
                            "entregue"
                        } else {
                            "pendente"
                        }

                        val insertedPedido = Pedidos.insert {
                            it[id] = newPedidoId
                            it[lojaId] = lojaUuid
                            it[tipo] = normalizedTipo
                            it[origem] = origemPedido
                            it[mesaId] = resolvedMesaId
                            it[clienteNome] = request.clienteNome.trim().ifBlank {
                                when {
                                    isQuickTill && normalizedTipo == "para_levar" ->
                                        if (storeSettings.pais.equals("UK", ignoreCase = true)) "Counter" else "Balcão"
                                    isTotem && normalizedTipo == "para_levar" -> "Takeaway"
                                    resolvedMesaNumero != null -> "Mesa $resolvedMesaNumero"
                                    request.mesaNumero != null -> "Table ${request.mesaNumero}"
                                    isTotem && normalizedTipo == "mesa" -> "Eat In"
                                    else -> "Cliente"
                                }
                            }
                            it[clienteTelefone] = request.clienteTelefone?.takeIf { t -> t.isNotBlank() }
                            it[status] = initialOrderStatus
                            it[horaPedido] = now
                            if (initialOrderStatus == "entregue") {
                                it[horaEntregue] = now
                            }
                            it[subtotalItens] = subtotal
                            it[descontoValor] = desconto
                            it[taxaServicoValor] = taxaServico
                            it[valorTotal] = total
                            it[observacoesGerais] = finalObs
                            it[statusPagamento] = if (isTotemPaidNow || isQuickTillFullyPaid) "pago" else "pendente"
                            if (isTotemPaidNow) {
                                it[formaPagamento] = formaTotem
                                it[pagoEm] = now
                            } else if (isQuickTillFullyPaid) {
                                it[formaPagamento] = primaryQuickMethod
                                it[pagoEm] = now
                            }
                            if (!isTotem && principal.getPerfil() != "cliente_mesa") {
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
                                it[enviarCozinha] = ci.enviarCozinha
                                it[statusItem] = if (isQuickTill && !ci.enviarCozinha) "entregue" else "pendente"
                                it[createdAt] = now
                            }
                        }

                        if (isQuickTill && validatedQuickPayments.isNotEmpty()) {
                            validatedQuickPayments.forEach { (formaPag, amountBd, obsPag) ->
                                Pagamentos.insert {
                                    it[id] = UUID.randomUUID()
                                    it[lojaId] = lojaUuid
                                    it[pedidoId] = newPedidoId
                                    it[nomePagador] = obsPag ?: request.clienteNome.trim().takeIf { n -> n.isNotBlank() }
                                    it[forma] = formaPag
                                    it[valor] = amountBd
                                    it[gorjetaIncluida] = BigDecimal.ZERO
                                    it[valorTotalCobrado] = amountBd
                                    it[status] = "confirmado"
                                    it[caixaResponsavelId] = creatorUuid
                                    it[horaSolicitacao] = now
                                    it[horaConfirmacao] = now
                                    it[createdAt] = now
                                }
                            }
                        }

                        var loyaltyAccrual: LoyaltyAccrualResult? = null
                        if (isTotemPaidNow) {
                            Pagamentos.insert {
                                it[id] = UUID.randomUUID()
                                it[lojaId] = lojaUuid
                                it[pedidoId] = newPedidoId
                                it[nomePagador] = request.clienteNome.trim().takeIf { n -> n.isNotBlank() }
                                it[forma] = formaTotem
                                it[valor] = total
                                it[gorjetaIncluida] = BigDecimal.ZERO
                                it[valorTotalCobrado] = total
                                it[status] = "confirmado"
                                it[caixaResponsavelId] = creatorUuid
                                it[horaSolicitacao] = now
                                it[horaConfirmacao] = now
                                it[createdAt] = now
                            }

                            val fidQuery = request.fidelidadeCodigo?.trim().orEmpty()
                            if (fidQuery.length >= 3) {
                                val fidLower = fidQuery.lowercase()
                                val fidDigits = fidQuery.filter { it.isDigit() }.takeIf { it.length >= 6 }
                                val matchCust = PontosCliente.selectAll()
                                    .where { PontosCliente.lojaId eq lojaUuid }
                                    .firstOrNull { row ->
                                        val code = row[PontosCliente.codigoCartao]?.lowercase()
                                        val email = row[PontosCliente.email]?.lowercase()
                                        val phoneD = row[PontosCliente.telefone]?.filter { it.isDigit() }?.takeIf { it.length >= 6 }
                                        code == fidLower || email == fidLower || (fidDigits != null && phoneD == fidDigits)
                                    }
                                if (matchCust != null) {
                                    loyaltyAccrual = creditLoyaltyPointsOnPayment(
                                        lojaUuid = lojaUuid,
                                        clienteId = matchCust[PontosCliente.id].value,
                                        fallbackPhone = null,
                                        orderId = newPedidoId,
                                        orderNumber = numeroPedido,
                                        amountPaid = total,
                                        operatorUserId = creatorUuid,
                                        operatorName = "Kiosk"
                                    )
                                }
                            }
                        }

                        // Table tent numbers in Totem mode and counter Quick Till do NOT lock waiter table status
                        if (!isTotem && !isQuickTill && resolvedMesaId != null) {
                            Mesas.update({ (Mesas.id eq resolvedMesaId) and (Mesas.lojaId eq lojaUuid) }) {
                                it[status] = "ocupada"
                            }
                        }

                        Result.success(
                            CreatedOrderPayload(
                                pedidoId = newPedidoId,
                                numeroPedido = numeroPedido,
                                total = total,
                                tipoPedido = normalizedTipo,
                                awaitingTill = isTotem && !isTotemPaidNow,
                                hasKitchenItems = hasKitchenItems,
                                quickTillPaid = isQuickTillFullyPaid,
                                loyalty = loyaltyAccrual
                            )
                        )
                    }

                    val created = result.getOrElse { err ->
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = err.message ?: "Pedido inválido")
                        )
                        return@post
                    }

                    if (created.awaitingTill) {
                        // Notify Till ONLY — kitchen does NOT see this order until paid!
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(
                                type = "bill_requested",
                                lojaId = lojaUuid.toString(),
                                payload = mapOf(
                                    "pedidoId" to created.pedidoId.toString(),
                                    "numeroPedido" to created.numeroPedido.toString(),
                                    "origem" to "totem"
                                )
                            )
                        )
                    } else {
                        if (created.hasKitchenItems) {
                            RealtimeHub.broadcast(
                                lojaId = lojaUuid.toString(),
                                event = RealtimeEvent(
                                    type = "order_created",
                                    lojaId = lojaUuid.toString(),
                                    payload = mapOf(
                                        "pedidoId" to created.pedidoId.toString(),
                                        "numeroPedido" to created.numeroPedido.toString(),
                                        "mesaNumero" to (request.mesaNumero?.toString() ?: ""),
                                        "status" to "pendente",
                                        "total" to created.total.toPlainString()
                                    )
                                )
                            )
                        }
                        if (isTotemPaidNow) {
                            RealtimeHub.broadcast(
                                lojaId = lojaUuid.toString(),
                                event = RealtimeEvent(
                                    type = "payment_registered",
                                    lojaId = lojaUuid.toString(),
                                    payload = mapOf(
                                        "pedidoId" to created.pedidoId.toString(),
                                        "numeroPedido" to created.numeroPedido.toString(),
                                        "pedidoQuitado" to "true"
                                    )
                                )
                            )
                        }
                        if (isQuickTill && created.quickTillPaid) {
                            RealtimeHub.broadcast(
                                lojaId = lojaUuid.toString(),
                                event = RealtimeEvent(
                                    type = "payment_confirmed",
                                    lojaId = lojaUuid.toString(),
                                    payload = mapOf(
                                        "pedidoId" to created.pedidoId.toString(),
                                        "numeroPedido" to created.numeroPedido.toString(),
                                        "pedidoQuitado" to "true"
                                    )
                                ),
                                targetRoles = setOf("caixa", "gerente", "admin")
                            )
                        }
                    }

                    val responseData = buildMap {
                        put("pedidoId", created.pedidoId.toString())
                        put("numeroPedido", created.numeroPedido.toString())
                        put("total", created.total.toPlainString())
                        put("tipoPedido", created.tipoPedido)
                        put("aguardandoPagamentoCaixa", created.awaitingTill.toString())
                        created.loyalty?.let { loy ->
                            put("fidelidadeCodigo", loy.codigoCartao)
                            put("fidelidadePontosGanhos", loy.pontosGanhos.toString())
                            put("fidelidadeSaldo", loy.novoSaldo.toString())
                        }
                    }

                    call.respond(
                        HttpStatusCode.Created,
                        ApiResponse(
                            success = true,
                            data = responseData,
                            message = if (created.awaitingTill) {
                                "Pedido #${created.numeroPedido} aguardando pagamento no balcão/Till"
                            } else {
                                "Pedido #${created.numeroPedido} criado com sucesso!"
                            }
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

                        val storeZone = loadStoreZone(lojaUuid)
                        val formatter = DateTimeFormatter.ofPattern("dd/MM HH:mm")
                            .withZone(storeZone)

                        val cancelledRows = rows.filter { it[Pedidos.status] == "cancelado" }
                        val cancelledPedidoIds = cancelledRows.map { it[Pedidos.id].value }
                        val cancelledByIds = cancelledRows.mapNotNull { it[Pedidos.canceladoPor] }.distinct()

                        val cancelledUsersById = if (cancelledByIds.isNotEmpty()) {
                            Usuarios.selectAll()
                                .where { Usuarios.id inList cancelledByIds }
                                .associate { it[Usuarios.id].value to (it[Usuarios.nome] to it[Usuarios.perfil]) }
                        } else {
                            emptyMap()
                        }

                        val cancelAuditByPedidoId = if (cancelledPedidoIds.isNotEmpty()) {
                            Auditoria.selectAll()
                                .where {
                                    (Auditoria.lojaId eq lojaUuid) and
                                        (Auditoria.tabelaAfetada eq "pedidos") and
                                        (Auditoria.registroId inList cancelledPedidoIds)
                                }
                                .orderBy(Auditoria.createdAt, SortOrder.DESC)
                                .mapNotNull { auditRow ->
                                    val regId = auditRow[Auditoria.registroId] ?: return@mapNotNull null
                                    regId to CancelAuditEntry(
                                        usuarioNome = auditRow[Auditoria.usuarioNome],
                                        perfilUsuario = auditRow[Auditoria.perfilUsuario],
                                        createdAt = auditRow[Auditoria.createdAt],
                                        tipo = auditRow[Auditoria.tipo],
                                        descricao = auditRow[Auditoria.descricao]
                                    )
                                }
                                .groupBy { it.first }
                                .mapValues { (_, pairs) ->
                                    val entries = pairs.map { it.second }
                                    entries.firstOrNull { entry ->
                                        val desc = entry.descricao?.lowercase().orEmpty()
                                        desc.contains("cancelado") || desc.contains("baixa de conta")
                                    } ?: entries.firstOrNull { it.tipo == "alerta" } ?: entries.firstOrNull()
                                }
                        } else {
                            emptyMap()
                        }

                        rows.map { row ->
                            val pedidoId = row[Pedidos.id].value
                            val isCancelled = row[Pedidos.status] == "cancelado"
                            val cancelAudit = if (isCancelled) cancelAuditByPedidoId[pedidoId] else null
                            val cancelUser = if (isCancelled) row[Pedidos.canceladoPor]?.let { cancelledUsersById[it] } else null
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
                                    variacoes = parsedVariacoes,
                                    itemAvulso = itemRow[ItensPedido.produtoId] == null,
                                    enviarCozinha = itemRow[ItensPedido.enviarCozinha]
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
                                statusPagamento = row[Pedidos.statusPagamento],
                                motivoCancelamento = if (isCancelled) row[Pedidos.motivoCancelamento]?.takeIf { it.isNotBlank() } else null,
                                canceladoPorNome = if (isCancelled) {
                                    cancelAudit?.usuarioNome?.takeIf { it.isNotBlank() } ?: cancelUser?.first
                                } else null,
                                canceladoPorPerfil = if (isCancelled) {
                                    cancelAudit?.perfilUsuario?.takeIf { it.isNotBlank() } ?: cancelUser?.second
                                } else null,
                                canceladoEm = if (isCancelled) {
                                    cancelAudit?.createdAt?.let { formatter.format(it) }
                                } else null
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
