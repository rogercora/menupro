package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.ConfiguracoesSistema
import com.menupro.server.database.tables.Gorjetas
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pagamentos
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireModuleOrRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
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
    val gorjetaIncluida: Double = 0.0,
    val nomePagador: String? = null,
    val observacao: String? = null,
    val fidelidadeClienteId: String? = null
)

@Serializable
data class AplicarDescontoRequest(
    val descontoPercentual: Double? = null,
    val descontoValor: Double? = null,
    val motivo: String? = null
)

@Serializable
data class CaixaConfigDTO(
    val gorjetaPadraoSugerida: Int = 10,
    val permiteDescontoMaximoPercentual: Double = 20.0
)

@Serializable
data class PagamentoTransacaoDTO(
    val id: String,
    val pedidoId: String,
    val nomePagador: String? = null,
    val forma: String,
    val valor: Double,
    val gorjetaIncluida: Double = 0.0,
    val valorTotalCobrado: Double,
    val status: String,
    val horaConfirmacao: String? = null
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
    val descontoPercentual: Double = 0.0,
    val total: Double,
    val valorPago: Double = 0.0,
    val valorRestante: Double = total,
    val gorjetaTotal: Double = 0.0,
    val horaPedido: String,
    val formaPagamento: String? = null,
    val pagoEm: String? = null,
    val pagamentos: List<PagamentoTransacaoDTO> = emptyList(),
    val pendenciaSemPagamento: Boolean = false,
    val aguardandoLiberacaoTotem: Boolean = false,
    val mesaOrigemPendencia: Int? = null,
    val observacoes: String? = null
)

@Serializable
data class TransacaoDTO(
    val id: String,
    val pedidoId: String,
    val numeroPedido: Int,
    val mesaNumero: Int? = null,
    val tipoPedido: String,
    val clienteNome: String? = null,
    val nomePagador: String? = null,
    val operadorNome: String? = null,
    val forma: String,
    val subtotalPedido: Double,
    val taxaServicoPedido: Double,
    val descontoPedido: Double,
    val totalPedido: Double,
    val valorPago: Double,
    val gorjetaIncluida: Double = 0.0,
    val valorTotalCobrado: Double,
    val dataHora: String,
    val timestampMs: Long,
    val status: String
)

@Serializable
data class TransacoesResumoDTO(
    val periodo: String,
    val quantidade: Int = 0,
    val totalRecebido: Double = 0.0,
    val totalGorjetas: Double = 0.0,
    val transacoes: List<TransacaoDTO> = emptyList()
)

private fun caixaHoraFormatter(zone: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(zone)
private fun caixaTxDateFormatter(zone: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(zone)

fun Route.caixaRoutes() {
    authenticate("auth-jwt") {
        route("/api/caixa") {

            // GET /api/caixa/config - Store cashier config (tip suggestion & discount limit)
            get("/config") {
                val principal = call.requireModuleOrRoles("caixa", "caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val cfg = dbQuery {
                        ConfiguracoesSistema.selectAll()
                            .where { ConfiguracoesSistema.lojaId eq lojaUuid }
                            .singleOrNull()
                            ?.let { row ->
                                CaixaConfigDTO(
                                    gorjetaPadraoSugerida = row[ConfiguracoesSistema.gorjetaPadraoSugerida],
                                    permiteDescontoMaximoPercentual = row[ConfiguracoesSistema.permiteDescontoMaximoPercentual].toDouble()
                                )
                            } ?: CaixaConfigDTO()
                    }
                    call.respond(ApiResponse(success = true, data = cfg))
                } catch (e: Exception) {
                    call.application.log.error("Error loading cashier config", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<CaixaConfigDTO>(success = false, error = "Erro ao carregar configurações do caixa")
                    )
                }
            }

            // GET /api/caixa/pedidos - SQL-filtered cashier orders with split payments loaded in batch
            get("/pedidos") {
                val principal = call.requireModuleOrRoles("caixa", "caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val statusPagamentoFilter = call.request.queryParameters["status_pagamento"]?.trim()?.takeIf { it.isNotBlank() }
                val apenasHoje = call.request.queryParameters["apenas_hoje"]
                    ?.equals("true", ignoreCase = true) == true

                if (statusPagamentoFilter != null && statusPagamentoFilter !in VALID_PAYMENT_STATUSES) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<List<CaixaPedidoDTO>>(success = false, error = "status_pagamento inválido")
                    )
                    return@get
                }

                try {
                    val pedidos = dbQuery {
                        val storeZone = loadStoreZone(lojaUuid)
                        val horaFmt = caixaHoraFormatter(storeZone)
                        val inicio = if (apenasHoje) resolveExpedienteStart(lojaUuid, storeZone) else null

                        var query = Pedidos
                            .leftJoin(Mesas, { Pedidos.mesaId }, { Mesas.id })
                            .selectAll()
                            .where {
                                (Pedidos.lojaId eq lojaUuid) and (Pedidos.status neq "cancelado")
                            }

                        if (statusPagamentoFilter != null) {
                            query = query.andWhere { Pedidos.statusPagamento eq statusPagamentoFilter }
                        }

                        if (inicio != null) {
                            // Always keep ALL unpaid orders visible (including detached walkout debts)
                            // while scoping paid orders to the current business day
                            query = query.andWhere {
                                (
                                    (Pedidos.statusPagamento eq "pendente") and
                                        (
                                            (Pedidos.status eq "entregue") or
                                                (Pedidos.observacoesGerais like "%[PENDENCIA_EVASAO%") or
                                                (Pedidos.observacoesGerais like "%$TOTEM_AWAITING_PAYMENT_TAG%")
                                        )
                                ) or (
                                    (Pedidos.statusPagamento eq "pago") and
                                        (
                                            (Pedidos.pagoEm greaterEq inicio) or
                                                (Pedidos.pagoEm.isNull() and (Pedidos.horaPedido greaterEq inicio))
                                        )
                                )
                            }
                        } else {
                            query = query.andWhere {
                                (Pedidos.status eq "entregue") or
                                    (Pedidos.observacoesGerais like "%[PENDENCIA_EVASAO%") or
                                    (Pedidos.observacoesGerais like "%$TOTEM_AWAITING_PAYMENT_TAG%")
                            }
                        }

                        val rows = query
                            .orderBy(Pedidos.horaPedido, SortOrder.DESC)
                            .limit(100)
                            .toList()

                        if (rows.isEmpty()) return@dbQuery emptyList()

                        val pedidoIds = rows.map { it[Pedidos.id].value }
                        val paymentsByPedido = Pagamentos.selectAll()
                            .where {
                                (Pagamentos.lojaId eq lojaUuid) and
                                    (Pagamentos.pedidoId inList pedidoIds) and
                                    (Pagamentos.status eq "confirmado")
                            }
                            .orderBy(Pagamentos.horaSolicitacao, SortOrder.ASC)
                            .groupBy { it[Pagamentos.pedidoId] }

                        rows.map { row ->
                            val pId = row[Pedidos.id].value
                            val totalBd = row[Pedidos.valorTotal].setScale(2, RoundingMode.HALF_UP)
                            val paymentDTOs = paymentsByPedido[pId].orEmpty().map { pRow ->
                                PagamentoTransacaoDTO(
                                    id = pRow[Pagamentos.id].value.toString(),
                                    pedidoId = pId.toString(),
                                    nomePagador = pRow[Pagamentos.nomePagador],
                                    forma = pRow[Pagamentos.forma],
                                    valor = pRow[Pagamentos.valor].toDouble(),
                                    gorjetaIncluida = pRow[Pagamentos.gorjetaIncluida].toDouble(),
                                    valorTotalCobrado = pRow[Pagamentos.valorTotalCobrado].toDouble(),
                                    status = pRow[Pagamentos.status],
                                    horaConfirmacao = pRow[Pagamentos.horaConfirmacao]?.let { horaFmt.format(it) }
                                )
                            }
                            val statusPag = row[Pedidos.statusPagamento]
                            val obs = row[Pedidos.observacoesGerais]
                            val mesaNum = row.getOrNull(Mesas.numero)
                            val mesaStatus = row.getOrNull(Mesas.status)
                            val walkoutPending = isWalkoutPending(obs, statusPag, mesaStatus)
                            val exMesaOrigem = if (walkoutPending) extractExMesaNumero(obs, mesaNum) else null

                            val sumPaid = paymentDTOs.sumOf { it.valor }
                            val valorPago = if (statusPag == "pago" && paymentDTOs.isEmpty()) {
                                totalBd.toDouble()
                            } else {
                                BigDecimal.valueOf(sumPaid).setScale(2, RoundingMode.HALF_UP).toDouble()
                            }
                            val valorRestante = if (statusPag == "pago") {
                                0.0
                            } else {
                                maxOf(0.0, BigDecimal.valueOf(totalBd.toDouble() - valorPago).setScale(2, RoundingMode.HALF_UP).toDouble())
                            }
                            val gorjetaTotal = BigDecimal.valueOf(paymentDTOs.sumOf { it.gorjetaIncluida })
                                .setScale(2, RoundingMode.HALF_UP)
                                .toDouble()

                            CaixaPedidoDTO(
                                id = pId.toString(),
                                numeroPedido = row[Pedidos.numeroPedido],
                                mesaNumero = mesaNum,
                                clienteNome = row[Pedidos.clienteNome],
                                tipo = row[Pedidos.tipo],
                                statusPedido = row[Pedidos.status],
                                statusPagamento = statusPag,
                                subtotal = row[Pedidos.subtotalItens].toDouble(),
                                taxaServico = row[Pedidos.taxaServicoValor].toDouble(),
                                desconto = row[Pedidos.descontoValor].toDouble(),
                                descontoPercentual = row[Pedidos.descontoPercentual].toDouble(),
                                total = totalBd.toDouble(),
                                valorPago = valorPago,
                                valorRestante = valorRestante,
                                gorjetaTotal = gorjetaTotal,
                                horaPedido = horaFmt.format(row[Pedidos.horaPedido]),
                                formaPagamento = row[Pedidos.formaPagamento],
                                pagoEm = row[Pedidos.pagoEm]?.let { horaFmt.format(it) },
                                pagamentos = paymentDTOs,
                                pendenciaSemPagamento = walkoutPending,
                                aguardandoLiberacaoTotem = (statusPag == "pendente" && obs?.contains(TOTEM_AWAITING_PAYMENT_TAG) == true),
                                mesaOrigemPendencia = exMesaOrigem,
                                observacoes = obs
                            )
                        }.sortedWith(
                            compareByDescending<CaixaPedidoDTO> { it.pendenciaSemPagamento }
                                .thenByDescending { it.aguardandoLiberacaoTotem }
                        )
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

            // GET /api/caixa/pedidos/{id}/pagamentos
            get("/pedidos/{id}/pagamentos") {
                val principal = call.requireModuleOrRoles("caixa", "caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val pedidoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@get call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<List<PagamentoTransacaoDTO>>(success = false, error = "pedidoId inválido")
                    )

                try {
                    val list = dbQuery {
                        val horaFmt = caixaHoraFormatter(loadStoreZone(lojaUuid))
                        Pagamentos.selectAll()
                            .where { (Pagamentos.lojaId eq lojaUuid) and (Pagamentos.pedidoId eq pedidoUuid) }
                            .orderBy(Pagamentos.horaSolicitacao, SortOrder.ASC)
                            .map { pRow ->
                                PagamentoTransacaoDTO(
                                    id = pRow[Pagamentos.id].value.toString(),
                                    pedidoId = pedidoUuid.toString(),
                                    nomePagador = pRow[Pagamentos.nomePagador],
                                    forma = pRow[Pagamentos.forma],
                                    valor = pRow[Pagamentos.valor].toDouble(),
                                    gorjetaIncluida = pRow[Pagamentos.gorjetaIncluida].toDouble(),
                                    valorTotalCobrado = pRow[Pagamentos.valorTotalCobrado].toDouble(),
                                    status = pRow[Pagamentos.status],
                                    horaConfirmacao = pRow[Pagamentos.horaConfirmacao]?.let { horaFmt.format(it) }
                                )
                            }
                    }
                    call.respond(ApiResponse(success = true, data = list))
                } catch (e: Exception) {
                    call.application.log.error("Error listing order payments", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<List<PagamentoTransacaoDTO>>(success = false, error = "Erro ao listar pagamentos")
                    )
                }
            }

            // PATCH /api/caixa/pedidos/{id}/desconto - Apply discount with role/limit enforcement
            patch("/pedidos/{id}/desconto") {
                val principal = call.requireModuleOrRoles("caixa", "caixa", "gerente", "admin") ?: return@patch
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val perfil = principal.getPerfil()
                val pedidoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "pedidoId inválido")
                    )

                try {
                    val body = call.receive<AplicarDescontoRequest>()
                    val outcome = dbQuery {
                        val pedidoRow = Pedidos.selectAll()
                            .where { (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to "Pedido não encontrado"

                        if (pedidoRow[Pedidos.statusPagamento] == "pago") {
                            return@dbQuery HttpStatusCode.BadRequest to "Não é possível aplicar desconto em pedido já pago"
                        }

                        val subtotal = pedidoRow[Pedidos.subtotalItens].setScale(2, RoundingMode.HALF_UP)
                        val taxaServico = pedidoRow[Pedidos.taxaServicoValor].setScale(2, RoundingMode.HALF_UP)
                        if (subtotal <= BigDecimal.ZERO) {
                            return@dbQuery HttpStatusCode.BadRequest to "Subtotal inválido para desconto"
                        }

                        val maxPercent = ConfiguracoesSistema.selectAll()
                            .where { ConfiguracoesSistema.lojaId eq lojaUuid }
                            .singleOrNull()
                            ?.get(ConfiguracoesSistema.permiteDescontoMaximoPercentual)
                            ?: BigDecimal("20.00")

                        val (descValor, descPct) = when {
                            body.descontoPercentual != null -> {
                                val pct = BigDecimal.valueOf(maxOf(0.0, body.descontoPercentual)).setScale(2, RoundingMode.HALF_UP)
                                if (pct > BigDecimal("100.00")) {
                                    return@dbQuery HttpStatusCode.BadRequest to "Desconto percentual não pode exceder 100%"
                                }
                                val valDesc = subtotal.multiply(pct).divide(BigDecimal("100"), 2, RoundingMode.HALF_UP)
                                valDesc to pct
                            }
                            body.descontoValor != null -> {
                                val valDesc = BigDecimal.valueOf(maxOf(0.0, body.descontoValor)).setScale(2, RoundingMode.HALF_UP)
                                if (valDesc > subtotal) {
                                    return@dbQuery HttpStatusCode.BadRequest to "Desconto não pode ser maior que o subtotal"
                                }
                                val pct = valDesc.multiply(BigDecimal("100")).divide(subtotal, 2, RoundingMode.HALF_UP)
                                valDesc to pct
                            }
                            else -> BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) to BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                        }

                        if (perfil == "caixa" && descPct > maxPercent) {
                            return@dbQuery HttpStatusCode.Forbidden to
                                "Desconto de ${descPct.toPlainString()}% excede o limite do Caixa (${maxPercent.toPlainString()}%). Solicite autorização do Gerente ou Admin."
                        }

                        val newTotal = (subtotal - descValor + taxaServico).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                        val existingObs = pedidoRow[Pedidos.observacoesGerais]
                        val motivoTxt = body.motivo?.trim()?.takeIf { it.isNotBlank() }

                        Pedidos.update({ (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }) {
                            it[descontoValor] = descValor
                            it[descontoPercentual] = descPct
                            it[valorTotal] = newTotal
                            if (motivoTxt != null) {
                                val line = "Desconto ${descPct.toPlainString()}%: $motivoTxt"
                                it[observacoesGerais] = if (existingObs.isNullOrBlank()) line else "$existingObs\n$line"
                            }
                        }

                        HttpStatusCode.OK to "${descValor.toPlainString()}|${descPct.toPlainString()}|${newTotal.toPlainString()}"
                    }

                    val (status, msg) = outcome
                    if (status != HttpStatusCode.OK) {
                        call.respond(status, ApiResponse<Map<String, String>>(success = false, error = msg))
                        return@patch
                    }

                    val parts = msg.split("|")
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "order_status_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "pedidoId" to pedidoUuid.toString(),
                                "descontoValor" to parts[0],
                                "valorTotal" to parts[2]
                            )
                        )
                    )

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf(
                                "pedidoId" to pedidoUuid.toString(),
                                "descontoValor" to parts[0],
                                "descontoPercentual" to parts[1],
                                "valorTotal" to parts[2]
                            ),
                            message = "Desconto aplicado com sucesso"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error applying discount", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao aplicar desconto")
                    )
                }
            }

            // POST /api/caixa/pedidos/{id}/pagamento - Partial/split payment + tip pool + auto-free table when settled
            post("/pedidos/{id}/pagamento") {
                val principal = call.requireModuleOrRoles("caixa", "caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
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

                    if (body.gorjetaIncluida < 0.0) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "Gorjeta não pode ser negativa")
                        )
                        return@post
                    }

                    val outcome = dbQuery {
                        val pedidoRow = Pedidos.selectAll()
                            .where { (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to mapOf("error" to "Pedido não encontrado")

                        if (pedidoRow[Pedidos.statusPagamento] == "pago") {
                            return@dbQuery HttpStatusCode.BadRequest to mapOf("error" to "Este pedido já está quitado")
                        }

                        val valorTotal = pedidoRow[Pedidos.valorTotal].setScale(2, RoundingMode.HALF_UP)
                        val jaPago = Pagamentos.selectAll()
                            .where {
                                (Pagamentos.lojaId eq lojaUuid) and
                                    (Pagamentos.pedidoId eq pedidoUuid) and
                                    (Pagamentos.status eq "confirmado")
                            }
                            .fold(BigDecimal.ZERO) { acc, r -> acc + r[Pagamentos.valor] }
                            .setScale(2, RoundingMode.HALF_UP)

                        val restanteAtual = (valorTotal - jaPago).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                        val valorAplicado = if (body.valorPago == null || body.valorPago <= 0.0) {
                            restanteAtual
                        } else {
                            val reqVal = BigDecimal.valueOf(body.valorPago).setScale(2, RoundingMode.HALF_UP)
                            if (reqVal > restanteAtual + BigDecimal("0.01")) {
                                return@dbQuery HttpStatusCode.BadRequest to mapOf(
                                    "error" to "Valor informado (R$ ${reqVal.toPlainString()}) excede o saldo restante (R$ ${restanteAtual.toPlainString()})"
                                )
                            }
                            reqVal.min(restanteAtual)
                        }

                        val gorjetaBd = BigDecimal.valueOf(body.gorjetaIncluida).setScale(2, RoundingMode.HALF_UP)
                        val totalCobrado = (valorAplicado + gorjetaBd).setScale(2, RoundingMode.HALF_UP)
                        val now = Instant.now()
                        val pagamentoId = UUID.randomUUID()

                        Pagamentos.insert {
                            it[id] = pagamentoId
                            it[lojaId] = lojaUuid
                            it[pedidoId] = pedidoUuid
                            it[nomePagador] = body.nomePagador?.trim()?.takeIf { n -> n.isNotBlank() }
                            it[forma] = formaNormalizada
                            it[valor] = valorAplicado
                            it[gorjetaIncluida] = gorjetaBd
                            it[valorTotalCobrado] = totalCobrado
                            it[status] = "confirmado"
                            it[caixaResponsavelId] = userUuid
                            it[horaSolicitacao] = now
                            it[horaConfirmacao] = now
                            it[createdAt] = now
                        }

                        // Accumulate tips in daily pool (turno = "geral")
                        if (gorjetaBd > BigDecimal.ZERO) {
                            val hoje = LocalDate.now(loadStoreZone(lojaUuid))
                            val garconsAtivos = resolveActiveTipParticipants(lojaUuid).size

                            val existingTipPool = Gorjetas.selectAll()
                                .where {
                                    (Gorjetas.lojaId eq lojaUuid) and
                                        (Gorjetas.dataReferencia eq hoje) and
                                        (Gorjetas.turno eq "geral")
                                }
                                .singleOrNull()

                            if (existingTipPool == null) {
                                val perWaiter = if (garconsAtivos > 0) {
                                    gorjetaBd.divide(BigDecimal.valueOf(garconsAtivos.toLong()), 2, RoundingMode.HALF_UP)
                                } else {
                                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                                }
                                Gorjetas.insert {
                                    it[lojaId] = lojaUuid
                                    it[dataReferencia] = hoje
                                    it[turno] = "geral"
                                    it[valorTotalRecebido] = gorjetaBd
                                    it[quantidadeGarcons] = garconsAtivos
                                    it[valorPorGarcom] = perWaiter
                                    it[distribuido] = false
                                    it[createdAt] = now
                                }
                            } else {
                                val newPoolTotal = (existingTipPool[Gorjetas.valorTotalRecebido] + gorjetaBd)
                                    .setScale(2, RoundingMode.HALF_UP)
                                val perWaiter = if (garconsAtivos > 0) {
                                    newPoolTotal.divide(BigDecimal.valueOf(garconsAtivos.toLong()), 2, RoundingMode.HALF_UP)
                                } else {
                                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                                }
                                Gorjetas.update({ Gorjetas.id eq existingTipPool[Gorjetas.id].value }) {
                                    it[valorTotalRecebido] = newPoolTotal
                                    it[quantidadeGarcons] = garconsAtivos
                                    it[valorPorGarcom] = perWaiter
                                    it[distribuido] = false
                                }
                            }
                        }

                        val existingObs = pedidoRow[Pedidos.observacoesGerais]
                        val mesaId = pedidoRow[Pedidos.mesaId]
                        val numeroPedido = pedidoRow[Pedidos.numeroPedido]
                        val mesaNumero = mesaId?.let { mId ->
                            Mesas.selectAll()
                                .where { (Mesas.id eq mId) and (Mesas.lojaId eq lojaUuid) }
                                .singleOrNull()
                                ?.get(Mesas.numero)
                        }

                        val totalPagoAcumulado = (jaPago + valorAplicado).setScale(2, RoundingMode.HALF_UP)
                        val novoRestante = (valorTotal - totalPagoAcumulado).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                        val pedidoQuitado = novoRestante <= BigDecimal("0.01")

                        if (!body.observacao.isNullOrBlank()) {
                            val appended = if (existingObs.isNullOrBlank()) {
                                "Pagamento: ${body.observacao.trim()}"
                            } else {
                                "$existingObs\nPagamento: ${body.observacao.trim()}"
                            }
                            Pedidos.update({ (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }) {
                                it[observacoesGerais] = appended
                            }
                        }

                        var mesaLiberada = false
                        var liberadoParaCozinha = false
                        if (pedidoQuitado) {
                            val wasTotemPending = existingObs?.contains(TOTEM_AWAITING_PAYMENT_TAG) == true
                            val releasedObs = if (wasTotemPending) {
                                liberadoParaCozinha = true
                                val cleaned = existingObs.orEmpty().replace(TOTEM_AWAITING_PAYMENT_TAG, "").trim()
                                if (cleaned.isBlank()) TOTEM_PAID_TAG else "$TOTEM_PAID_TAG\n$cleaned"
                            } else null

                            Pedidos.update({ (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }) {
                                it[statusPagamento] = "pago"
                                it[formaPagamento] = formaNormalizada
                                it[pagoEm] = now
                                if (releasedObs != null) {
                                    it[observacoesGerais] = releasedObs
                                }
                            }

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
                        }

                        val loyaltyClientUuid = body.fidelidadeClienteId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                        val loyaltyResult = creditLoyaltyPointsOnPayment(
                            lojaUuid = lojaUuid,
                            clienteId = loyaltyClientUuid,
                            fallbackPhone = pedidoRow[Pedidos.clienteTelefone],
                            orderId = pedidoUuid,
                            orderNumber = numeroPedido,
                            amountPaid = valorAplicado,
                            operatorUserId = userUuid,
                            operatorName = principal.getNome()
                        )

                        buildMap {
                            put("pagamentoId", pagamentoId.toString())
                            put("pedidoId", pedidoUuid.toString())
                            put("numeroPedido", numeroPedido.toString())
                            put("mesaId", mesaId?.toString() ?: "")
                            put("mesaNumero", mesaNumero?.toString() ?: "")
                            put("formaPagamento", formaNormalizada)
                            put("valorPago", valorAplicado.toPlainString())
                            put("gorjetaIncluida", gorjetaBd.toPlainString())
                            put("valorPagoAcumulado", totalPagoAcumulado.toPlainString())
                            put("valorRestante", if (pedidoQuitado) "0.00" else novoRestante.toPlainString())
                            put("pedidoQuitado", pedidoQuitado.toString())
                            put("mesaLiberada", mesaLiberada.toString())
                            put("liberadoParaCozinha", liberadoParaCozinha.toString())
                            if (loyaltyResult != null) {
                                put("fidelidadeCodigo", loyaltyResult.codigoCartao)
                                put("fidelidadePontosGanhos", loyaltyResult.pontosGanhos.toString())
                                put("fidelidadeSaldo", loyaltyResult.novoSaldo.toString())
                            }
                        }.let { HttpStatusCode.OK to it }
                    }

                    val (httpStatus, dataMap) = outcome
                    if (httpStatus != HttpStatusCode.OK) {
                        call.respond(
                            httpStatus,
                            ApiResponse<Map<String, String>>(success = false, error = dataMap["error"])
                        )
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "payment_registered",
                            lojaId = lojaUuid.toString(),
                            payload = dataMap
                        )
                    )
                    if (dataMap["liberadoParaCozinha"] == "true") {
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(
                                type = "order_created",
                                lojaId = lojaUuid.toString(),
                                payload = mapOf(
                                    "pedidoId" to pedidoUuid.toString(),
                                    "numeroPedido" to dataMap["numeroPedido"].orEmpty(),
                                    "mesaNumero" to dataMap["mesaNumero"].orEmpty(),
                                    "status" to "pendente"
                                )
                            )
                        )
                    }

                    val quitado = dataMap["pedidoQuitado"] == "true"
                    call.respond(
                        ApiResponse(
                            success = true,
                            data = dataMap,
                            message = if (quitado) {
                                "Pagamento confirmado! Pedido quitado."
                            } else {
                                "Pagamento parcial registrado. Restante: R$ ${dataMap["valorRestante"]}"
                            }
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

            // GET /api/caixa/transacoes - Full payment history with period, method and search filters (caixa/gerente/admin)
            get("/transacoes") {
                val principal = call.requireModuleOrRoles("caixa", "caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val periodo = call.request.queryParameters["periodo"]?.trim()?.lowercase()?.ifBlank { "hoje" } ?: "hoje"
                val formaParam = call.request.queryParameters["forma"]?.trim()?.takeIf { it.isNotBlank() }
                val formaFilter = formaParam?.let { normalizePaymentMethod(it) }
                if (formaParam != null && formaFilter == null) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<TransacoesResumoDTO>(success = false, error = "Forma de pagamento inválida: $formaParam")
                    )
                    return@get
                }
                val busca = call.request.queryParameters["busca"]?.trim()?.lowercase().orEmpty()

                try {
                    val resumo = dbQuery {
                        val storeZone = loadStoreZone(lojaUuid)
                        val txFmt = caixaTxDateFormatter(storeZone)
                        val today = LocalDate.now(storeZone)
                        val (startInstant, endInstant) = when (periodo) {
                            "hoje" -> resolveExpedienteStart(lojaUuid, storeZone) to null
                            "7d" -> today.minusDays(6).atStartOfDay(storeZone).toInstant() to null
                            "30d" -> today.minusDays(29).atStartOfDay(storeZone).toInstant() to null
                            "mes_anterior" -> {
                                val prevMonth = YearMonth.now(storeZone).minusMonths(1)
                                prevMonth.atDay(1).atStartOfDay(storeZone).toInstant() to
                                    prevMonth.plusMonths(1).atDay(1).atStartOfDay(storeZone).toInstant()
                            }
                            else -> null to null
                        }

                        val paymentRows = Pagamentos.selectAll()
                            .where {
                                (Pagamentos.lojaId eq lojaUuid) and (Pagamentos.status eq "confirmado")
                            }
                            .orderBy(Pagamentos.horaConfirmacao, SortOrder.DESC)
                            .toList()

                        val legacyPaidPedidos = Pedidos.selectAll()
                            .where {
                                (Pedidos.lojaId eq lojaUuid) and (Pedidos.statusPagamento eq "pago")
                            }
                            .orderBy(Pedidos.pagoEm, SortOrder.DESC)
                            .toList()

                        val pedidoIdsFromPayments = paymentRows.map { it[Pagamentos.pedidoId] }.toSet()
                        val pedidosMap = Pedidos.selectAll()
                            .where {
                                val ids = (pedidoIdsFromPayments + legacyPaidPedidos.map { it[Pedidos.id].value }).distinct()
                                if (ids.isEmpty()) Pedidos.lojaId eq UUID(0, 0)
                                else (Pedidos.lojaId eq lojaUuid) and (Pedidos.id inList ids)
                            }
                            .associateBy { it[Pedidos.id].value }

                        val mesaIds = pedidosMap.values.mapNotNull { it[Pedidos.mesaId] }.distinct()
                        val mesaNumeroById = if (mesaIds.isNotEmpty()) {
                            Mesas.selectAll()
                                .where { Mesas.id inList mesaIds }
                                .associate { it[Mesas.id].value to it[Mesas.numero] }
                        } else emptyMap()

                        val operatorIds = paymentRows.mapNotNull { it[Pagamentos.caixaResponsavelId] }.distinct()
                        val operatorNameById = if (operatorIds.isNotEmpty()) {
                            Usuarios.selectAll()
                                .where { Usuarios.id inList operatorIds }
                                .associate { it[Usuarios.id].value to it[Usuarios.nome] }
                        } else emptyMap()

                        val items = mutableListOf<TransacaoDTO>()

                        paymentRows.forEach { pRow ->
                            val pId = pRow[Pagamentos.pedidoId]
                            val pedRow = pedidosMap[pId] ?: return@forEach
                            val ts = pRow[Pagamentos.horaConfirmacao] ?: pRow[Pagamentos.horaSolicitacao]
                            items += TransacaoDTO(
                                id = pRow[Pagamentos.id].value.toString(),
                                pedidoId = pId.toString(),
                                numeroPedido = pedRow[Pedidos.numeroPedido],
                                mesaNumero = pedRow[Pedidos.mesaId]?.let { mesaNumeroById[it] },
                                tipoPedido = pedRow[Pedidos.tipo],
                                clienteNome = pedRow[Pedidos.clienteNome],
                                nomePagador = pRow[Pagamentos.nomePagador],
                                operadorNome = pRow[Pagamentos.caixaResponsavelId]?.let { operatorNameById[it] },
                                forma = pRow[Pagamentos.forma],
                                subtotalPedido = pedRow[Pedidos.subtotalItens].toDouble(),
                                taxaServicoPedido = pedRow[Pedidos.taxaServicoValor].toDouble(),
                                descontoPedido = pedRow[Pedidos.descontoValor].toDouble(),
                                totalPedido = pedRow[Pedidos.valorTotal].toDouble(),
                                valorPago = pRow[Pagamentos.valor].toDouble(),
                                gorjetaIncluida = pRow[Pagamentos.gorjetaIncluida].toDouble(),
                                valorTotalCobrado = pRow[Pagamentos.valorTotalCobrado].toDouble(),
                                dataHora = txFmt.format(ts),
                                timestampMs = ts.toEpochMilli(),
                                status = pRow[Pagamentos.status]
                            )
                        }

                        // Include legacy paid orders that predate rows in `pagamentos`
                        legacyPaidPedidos.forEach { pedRow ->
                            val pId = pedRow[Pedidos.id].value
                            if (pId in pedidoIdsFromPayments) return@forEach
                            val ts = pedRow[Pedidos.pagoEm] ?: pedRow[Pedidos.horaPedido]
                            val total = pedRow[Pedidos.valorTotal].toDouble()
                            items += TransacaoDTO(
                                id = "pedido-$pId",
                                pedidoId = pId.toString(),
                                numeroPedido = pedRow[Pedidos.numeroPedido],
                                mesaNumero = pedRow[Pedidos.mesaId]?.let { mesaNumeroById[it] },
                                tipoPedido = pedRow[Pedidos.tipo],
                                clienteNome = pedRow[Pedidos.clienteNome],
                                nomePagador = null,
                                operadorNome = null,
                                forma = pedRow[Pedidos.formaPagamento] ?: "outro",
                                subtotalPedido = pedRow[Pedidos.subtotalItens].toDouble(),
                                taxaServicoPedido = pedRow[Pedidos.taxaServicoValor].toDouble(),
                                descontoPedido = pedRow[Pedidos.descontoValor].toDouble(),
                                totalPedido = total,
                                valorPago = total,
                                gorjetaIncluida = 0.0,
                                valorTotalCobrado = total,
                                dataHora = txFmt.format(ts),
                                timestampMs = ts.toEpochMilli(),
                                status = "confirmado"
                            )
                        }

                        val filtered = items
                            .filter { tx ->
                                val ts = Instant.ofEpochMilli(tx.timestampMs)
                                val afterStart = startInstant == null || !ts.isBefore(startInstant)
                                val beforeEnd = endInstant == null || ts.isBefore(endInstant)
                                val matchesMethod = formaFilter == null || tx.forma == formaFilter
                                val matchesSearch = busca.isBlank() ||
                                    tx.numeroPedido.toString().contains(busca) ||
                                    "#${tx.numeroPedido}".contains(busca) ||
                                    (tx.mesaNumero?.let { "mesa $it".contains(busca) || it.toString() == busca } == true) ||
                                    (tx.clienteNome?.lowercase()?.contains(busca) == true) ||
                                    (tx.nomePagador?.lowercase()?.contains(busca) == true)
                                afterStart && beforeEnd && matchesMethod && matchesSearch
                            }
                            .sortedByDescending { it.timestampMs }
                            .take(200)

                        val totalRecebido = BigDecimal.valueOf(filtered.sumOf { it.valorPago })
                            .setScale(2, RoundingMode.HALF_UP).toDouble()
                        val totalGorjetas = BigDecimal.valueOf(filtered.sumOf { it.gorjetaIncluida })
                            .setScale(2, RoundingMode.HALF_UP).toDouble()

                        TransacoesResumoDTO(
                            periodo = periodo,
                            quantidade = filtered.size,
                            totalRecebido = totalRecebido,
                            totalGorjetas = totalGorjetas,
                            transacoes = filtered
                        )
                    }

                    call.respond(ApiResponse(success = true, data = resumo))
                } catch (e: Exception) {
                    call.application.log.error("Error listing transactions", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<TransacoesResumoDTO>(success = false, error = "Erro ao listar transações")
                    )
                }
            }
        }
    }
}
