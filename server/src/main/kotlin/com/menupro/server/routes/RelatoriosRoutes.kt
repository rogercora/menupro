package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.Categorias
import com.menupro.server.database.tables.Entregadores
import com.menupro.server.database.tables.EstoqueProdutos
import com.menupro.server.database.tables.EstoqueRecebimentos
import com.menupro.server.database.tables.EstoqueRecebimentosItens
import com.menupro.server.database.tables.FeedbackPedido
import com.menupro.server.database.tables.HospitalityEventos
import com.menupro.server.database.tables.ItensPedido
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pagamentos
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.database.tables.Produtos
import com.menupro.server.database.tables.Reservas
import com.menupro.server.database.tables.RotasEntrega
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.StoreModuleCache
import com.menupro.server.plugins.UserModuleCache
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireModule
import com.menupro.server.plugins.requireModuleOrRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

@Serializable
data class RelatorioResumoDTO(
    val faturamentoBruto: Double = 0.0,
    val faturamentoLiquido: Double = 0.0,
    val totalRecebido: Double = 0.0,
    val totalDescontos: Double = 0.0,
    val totalTaxasServico: Double = 0.0,
    val totalTaxasEntrega: Double = 0.0,
    val totalGorjetas: Double = 0.0,
    val totalPedidos: Int = 0,
    val pedidosPagos: Int = 0,
    val pedidosPendentes: Int = 0,
    val pedidosCancelados: Int = 0,
    val valorCancelados: Double = 0.0,
    val evasoesPerdasCount: Int = 0,
    val evasoesPerdasValor: Double = 0.0,
    val ticketMedio: Double = 0.0,
    val hospitalityFaturamento: Double = 0.0,
    val hospitalityEventosCount: Int = 0,
    val estoqueEntregasCusto: Double = 0.0,
    val estoqueEntregasCount: Int = 0
)

@Serializable
data class RelatorioComparativoDTO(
    val disponivel: Boolean = false,
    val periodoAnteriorLabel: String? = null,
    val faturamentoAnterior: Double = 0.0,
    val pedidosAnterior: Int = 0,
    val ticketAnterior: Double = 0.0,
    val faturamentoDeltaPct: Double? = null,
    val pedidosDeltaPct: Double? = null,
    val ticketDeltaPct: Double? = null
)

@Serializable
data class AdminFinancialDashboardDTO(
    val geradoEm: String = "",
    val resumoHoje: RelatorioResumoDTO = RelatorioResumoDTO(),
    val faturamentoOntem: Double = 0.0,
    val pedidosOntem: Int = 0,
    val deltaFaturamentoPct: Double? = null,
    val deltaPedidosPct: Double? = null,
    val porFormaPagamentoHoje: List<RelatorioBreakdownDTO> = emptyList(),
    val porCanalHoje: List<RelatorioBreakdownDTO> = emptyList(),
    val ultimos7Dias: List<RelatorioSerieDiariaDTO> = emptyList(),
    val topProdutos7d: List<RelatorioProdutoDTO> = emptyList(),
    val hospitalityMesValor: Double = 0.0,
    val hospitalityMesCount: Int = 0,
    val estoqueComprasMesValor: Double = 0.0,
    val estoqueEntregasMesCount: Int = 0
)

@Serializable
data class RelatorioBreakdownDTO(
    val codigo: String,
    val quantidade: Int,
    val valor: Double,
    val percentual: Double
)

@Serializable
data class RelatorioSerieDiariaDTO(
    val data: String,
    val dataIso: String,
    val pedidos: Int,
    val faturamento: Double
)

@Serializable
data class RelatorioProdutoDTO(
    val produtoId: String? = null,
    val nome: String,
    val categoria: String = "",
    val quantidade: Int,
    val receita: Double
)

@Serializable
data class RelatorioCategoriaDTO(
    val nome: String,
    val itensVendidos: Int,
    val receita: Double,
    val percentual: Double
)

@Serializable
data class RelatorioStaffDTO(
    val id: String,
    val nome: String,
    val quantidade: Int,
    val valorTotal: Double,
    val tempoMedioMin: Double? = null
)

@Serializable
data class RelatorioEquipeDTO(
    val tempoMedioPreparoMin: Double? = null,
    val atendentes: List<RelatorioStaffDTO> = emptyList(),
    val cozinha: List<RelatorioStaffDTO> = emptyList(),
    val caixaOperadores: List<RelatorioStaffDTO> = emptyList(),
    val entregadores: List<RelatorioStaffDTO> = emptyList()
)

@Serializable
data class RelatorioOperacaoDTO(
    val deliveryTotalPedidos: Int = 0,
    val deliveryReceita: Double = 0.0,
    val deliveryTaxaTotal: Double = 0.0,
    val deliveryProprioCount: Int = 0,
    val deliveryAppsCount: Int = 0,
    val deliveryTempoMedioMin: Double? = null,
    val reservasTotal: Int = 0,
    val reservasConfirmadas: Int = 0,
    val reservasConcluidas: Int = 0,
    val reservasCanceladas: Int = 0,
    val reservasNoShow: Int = 0,
    val reservasTotalPessoas: Int = 0,
    val avaliacoesTotal: Int = 0,
    val avaliacoesMedia: Double = 0.0,
    val avaliacoesDistribuicao: Map<Int, Int> = emptyMap()
)

@Serializable
data class RelatorioCancelamentoDTO(
    val pedidoId: String,
    val numeroPedido: Int,
    val mesaNumero: Int? = null,
    val tipo: String = "mesa",
    val clienteNome: String? = null,
    val valorTotal: Double = 0.0,
    val horaPedido: String = "",
    val motivoCancelamento: String? = null,
    val canceladoPorNome: String? = null,
    val canceladoPorPerfil: String? = null,
    val canceladoEm: String? = null,
    val isPerdaEvasao: Boolean = false
)

private data class ReportCancelAuditEntry(
    val usuarioNome: String?,
    val perfilUsuario: String?,
    val createdAt: Instant,
    val tipo: String,
    val descricao: String?
)

@Serializable
data class RelatorioCompletoDTO(
    val periodo: String,
    val dataInicioLabel: String,
    val dataFimLabel: String,
    val dataInicioIso: String = "",
    val dataFimIso: String = "",
    val geradoEm: String,
    val resumo: RelatorioResumoDTO = RelatorioResumoDTO(),
    val comparativo: RelatorioComparativoDTO = RelatorioComparativoDTO(),
    val porFormaPagamento: List<RelatorioBreakdownDTO> = emptyList(),
    val porCanal: List<RelatorioBreakdownDTO> = emptyList(),
    val evolucaoDiaria: List<RelatorioSerieDiariaDTO> = emptyList(),
    val topProdutos: List<RelatorioProdutoDTO> = emptyList(),
    val porCategoria: List<RelatorioCategoriaDTO> = emptyList(),
    val equipe: RelatorioEquipeDTO = RelatorioEquipeDTO(),
    val operacao: RelatorioOperacaoDTO = RelatorioOperacaoDTO(),
    val cancelamentos: List<RelatorioCancelamentoDTO> = emptyList()
)

private fun round2(value: Double): Double =
    BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

private fun round2(value: BigDecimal): Double =
    value.setScale(2, RoundingMode.HALF_UP).toDouble()

private fun round1(value: Double): Double =
    BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).toDouble()

private fun pct(part: Double, total: Double): Double =
    if (total <= 0.0) 0.0 else round1((part / total) * 100.0)

private fun normalizeReportPaymentMethod(raw: String?): String =
    when (raw?.trim()?.lowercase()) {
        "cartao_credito", "credito" -> "credito"
        "cartao_debito", "debito" -> "debito"
        "pix_online", "pix" -> "pix"
        "dinheiro" -> "dinheiro"
        "voucher" -> "voucher"
        null, "" -> "outro"
        else -> raw.trim().lowercase()
    }

private fun minutesBetween(start: Instant?, end: Instant?): Double? {
    if (start == null || end == null) return null
    val seconds = Duration.between(start, end).seconds
    if (seconds < 0) return null
    return seconds / 60.0
}

private fun inRange(ts: Instant, start: Instant?, end: Instant?): Boolean {
    val afterStart = start == null || !ts.isBefore(start)
    val beforeEnd = end == null || ts.isBefore(end)
    return afterStart && beforeEnd
}

private fun reportDateFmt(zone: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(zone)

private fun reportDayFmt(zone: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM").withZone(zone)

private fun reportDateTimeFmt(zone: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(zone)

private suspend fun callerCanViewPurchasingCosts(
    lojaUuid: UUID,
    userIdRaw: String?,
    perfil: String
): Boolean {
    if (!StoreModuleCache.isEnabled(lojaUuid, "compras")) return false
    if (perfil == "admin" || perfil == "super_admin") return true
    val userUuid = runCatching { UUID.fromString(userIdRaw) }.getOrNull() ?: return false
    return UserModuleCache.getModules(userUuid, lojaUuid, perfil)["compras"] == true
}

private fun computeHospitalitySummary(
    lojaUuid: UUID,
    startDate: LocalDate?,
    endDateInclusive: LocalDate?
): Pair<Double, Int> {
    val rows = HospitalityEventos.selectAll()
        .where { HospitalityEventos.lojaId eq lojaUuid }
        .toList()
        .filter { row ->
            val evDate = row[HospitalityEventos.dataEvento]
            val after = startDate == null || !evDate.isBefore(startDate)
            val before = endDateInclusive == null || !evDate.isAfter(endDateInclusive)
            val active = row[HospitalityEventos.status] !in setOf("cancelled", "quote_requested", "quoted")
            after && before && active
        }
    val total = rows.fold(BigDecimal.ZERO) { acc, r -> acc + r[HospitalityEventos.totalFinal] }
    return round2(total) to rows.size
}

private fun computeStockReceivingSummary(
    lojaUuid: UUID,
    startInstant: Instant?,
    endInstant: Instant?,
    includeCost: Boolean
): Pair<Double, Int> {
    val receivings = EstoqueRecebimentos.selectAll()
        .where { EstoqueRecebimentos.lojaId eq lojaUuid }
        .toList()
        .filter { inRange(it[EstoqueRecebimentos.recebidoEm], startInstant, endInstant) }

    if (receivings.isEmpty()) return 0.0 to 0
    if (!includeCost) return 0.0 to receivings.size

    val recIds = receivings.map { it[EstoqueRecebimentos.id].value }
    val items = EstoqueRecebimentosItens.selectAll()
        .where {
            (EstoqueRecebimentosItens.lojaId eq lojaUuid) and
                (EstoqueRecebimentosItens.recebimentoId inList recIds)
        }
        .toList()
        .filter { it[EstoqueRecebimentosItens.condicao] != "rejected" }

    val prodIds = items.map { it[EstoqueRecebimentosItens.produtoId] }.distinct()
    val costByProd = if (prodIds.isNotEmpty()) {
        EstoqueProdutos.selectAll()
            .where { (EstoqueProdutos.lojaId eq lojaUuid) and (EstoqueProdutos.id inList prodIds) }
            .associate { it[EstoqueProdutos.id].value to it[EstoqueProdutos.custoUnitario] }
    } else emptyMap()

    val totalCost = items.fold(BigDecimal.ZERO) { acc, item ->
        val unitCost = costByProd[item[EstoqueRecebimentosItens.produtoId]] ?: BigDecimal.ZERO
        acc + (item[EstoqueRecebimentosItens.qtdRecebidaPedido] * unitCost)
    }
    return round2(totalCost) to receivings.size
}

private fun computeReportBreakdownAndRevenue(
    orders: List<ResultRow>,
    payments: List<ResultRow>,
    storeZone: ZoneId,
    startInstant: Instant?,
    endInstant: Instant?,
    startDate: LocalDate?,
    endDateInclusive: LocalDate?
): Triple<RelatorioResumoDTO, List<RelatorioBreakdownDTO>, List<RelatorioBreakdownDTO>> {
    val periodOrders = orders.filter { inRange(it[Pedidos.horaPedido], startInstant, endInstant) }
    val activeOrders = periodOrders.filter { it[Pedidos.status] != "cancelado" }
    val cancelledOrders = periodOrders.filter { it[Pedidos.status] == "cancelado" }
    val paidPeriodOrders = activeOrders.filter { it[Pedidos.statusPagamento] == "pago" }
    val pendingPeriodOrders = activeOrders.filter { it[Pedidos.statusPagamento] == "pendente" }

    val walkoutOrLossIds = mutableSetOf<UUID>()
    var evasoesPerdasValor = BigDecimal.ZERO
    periodOrders.forEach { row ->
        val id = row[Pedidos.id].value
        val obs = row[Pedidos.observacoesGerais] ?: ""
        val motivo = row[Pedidos.motivoCancelamento]?.lowercase() ?: ""
        val statusPag = row[Pedidos.statusPagamento]
        val mesaStatus = row.getOrNull(Mesas.status)
        val markedLoss = obs.contains("[PENDENCIA_EVASAO") ||
            obs.contains("[BAIXA_PERDA") ||
            motivo.contains("perda") ||
            motivo.contains("evas") ||
            isWalkoutPending(obs, statusPag, mesaStatus)
        if (markedLoss && walkoutOrLossIds.add(id)) {
            evasoesPerdasValor += row[Pedidos.valorTotal]
        }
    }

    val periodPayments = payments.filter { pRow ->
        val ts = pRow[Pagamentos.horaConfirmacao] ?: pRow[Pagamentos.horaSolicitacao]
        inRange(ts, startInstant, endInstant)
    }
    val pedidoIdsWithAnyPayment = payments.map { it[Pagamentos.pedidoId] }.toSet()
    val legacyPaidInPeriod = orders.filter { row ->
        val pId = row[Pedidos.id].value
        if (pId in pedidoIdsWithAnyPayment) return@filter false
        if (row[Pedidos.status] == "cancelado" || row[Pedidos.statusPagamento] != "pago") return@filter false
        val ts = row[Pedidos.pagoEm] ?: row[Pedidos.horaPedido]
        inRange(ts, startInstant, endInstant)
    }

    val faturamentoBrutoBd = paidPeriodOrders.fold(BigDecimal.ZERO) { acc, r ->
        acc + r[Pedidos.subtotalItens] + r[Pedidos.taxaServicoValor] + r[Pedidos.taxaEntrega]
    }
    val totalDescontosBd = paidPeriodOrders.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.descontoValor] }
    val totalTaxasServicoBd = paidPeriodOrders.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.taxaServicoValor] }
    val totalTaxasEntregaBd = paidPeriodOrders.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.taxaEntrega] }
    val faturamentoLiquidoBd = paidPeriodOrders.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.valorTotal] }
    val valorCanceladosBd = cancelledOrders.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.valorTotal] }

    val receivedFromPayments = periodPayments.fold(BigDecimal.ZERO) { acc, p -> acc + p[Pagamentos.valor] }
    val receivedFromLegacy = legacyPaidInPeriod.fold(BigDecimal.ZERO) { acc, o -> acc + o[Pedidos.valorTotal] }
    val totalRecebidoBd = receivedFromPayments + receivedFromLegacy
    val totalGorjetasBd = periodPayments.fold(BigDecimal.ZERO) { acc, p -> acc + p[Pagamentos.gorjetaIncluida] }
    val ticketMedio = if (paidPeriodOrders.isNotEmpty()) {
        round2(faturamentoLiquidoBd.toDouble() / paidPeriodOrders.size)
    } else 0.0

    val methodTotals = mutableMapOf<String, Pair<Int, BigDecimal>>()
    periodPayments.forEach { p ->
        val code = normalizeReportPaymentMethod(p[Pagamentos.forma])
        val prev = methodTotals[code] ?: (0 to BigDecimal.ZERO)
        methodTotals[code] = (prev.first + 1) to (prev.second + p[Pagamentos.valor])
    }
    legacyPaidInPeriod.forEach { o ->
        val code = normalizeReportPaymentMethod(o[Pedidos.formaPagamento])
        val prev = methodTotals[code] ?: (0 to BigDecimal.ZERO)
        methodTotals[code] = (prev.first + 1) to (prev.second + o[Pedidos.valorTotal])
    }
    val totalMethodsDouble = totalRecebidoBd.toDouble()
    val porFormaPagamento = methodTotals.entries
        .map { (code, pair) ->
            val value = round2(pair.second)
            RelatorioBreakdownDTO(
                codigo = code,
                quantidade = pair.first,
                valor = value,
                percentual = pct(value, totalMethodsDouble)
            )
        }
        .sortedByDescending { it.valor }

    val totalActiveValueDouble = activeOrders.sumOf { it[Pedidos.valorTotal].toDouble() }
    val porCanal = activeOrders
        .groupBy { it[Pedidos.tipo] }
        .entries
        .map { (codigo, rows) ->
            val value = round2(rows.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.valorTotal] })
            RelatorioBreakdownDTO(
                codigo = codigo,
                quantidade = rows.size,
                valor = value,
                percentual = pct(value, totalActiveValueDouble)
            )
        }
        .sortedByDescending { it.valor }

    val resumo = RelatorioResumoDTO(
        faturamentoBruto = round2(faturamentoBrutoBd),
        faturamentoLiquido = round2(faturamentoLiquidoBd),
        totalRecebido = round2(totalRecebidoBd),
        totalDescontos = round2(totalDescontosBd),
        totalTaxasServico = round2(totalTaxasServicoBd),
        totalTaxasEntrega = round2(totalTaxasEntregaBd),
        totalGorjetas = round2(totalGorjetasBd),
        totalPedidos = activeOrders.size,
        pedidosPagos = paidPeriodOrders.size,
        pedidosPendentes = pendingPeriodOrders.size,
        pedidosCancelados = cancelledOrders.size,
        valorCancelados = round2(valorCanceladosBd),
        evasoesPerdasCount = walkoutOrLossIds.size,
        evasoesPerdasValor = round2(evasoesPerdasValor),
        ticketMedio = ticketMedio
    )
    return Triple(resumo, porFormaPagamento, porCanal)
}

private suspend fun generateCompleteReport(
    lojaUuid: UUID,
    window: ReportDateWindow,
    includeHospitality: Boolean,
    includePurchasingCosts: Boolean
): RelatorioCompletoDTO = dbQuery {
    val storeZone = loadStoreZone(lojaUuid)
    val nowInstant = Instant.now()
    val dateFmt = reportDateFmt(storeZone)
    val dayFmt = reportDayFmt(storeZone)
    val dtFmt = reportDateTimeFmt(storeZone)

    val startInstant = window.startInstant
    val endInstant = window.endInstant

    val allOrders = Pedidos
        .leftJoin(Mesas, { Pedidos.mesaId }, { Mesas.id })
        .selectAll()
        .where { Pedidos.lojaId eq lojaUuid }
        .toList()

    val periodOrders = allOrders.filter { row ->
        inRange(row[Pedidos.horaPedido], startInstant, endInstant)
    }

    val activeOrders = periodOrders.filter { it[Pedidos.status] != "cancelado" }
    val cancelledOrders = periodOrders.filter { it[Pedidos.status] == "cancelado" }
    val paidPeriodOrders = activeOrders.filter { it[Pedidos.statusPagamento] == "pago" }

    val walkoutOrLossIds = mutableSetOf<UUID>()
    periodOrders.forEach { row ->
        val id = row[Pedidos.id].value
        val obs = row[Pedidos.observacoesGerais] ?: ""
        val motivo = row[Pedidos.motivoCancelamento]?.lowercase() ?: ""
        val statusPag = row[Pedidos.statusPagamento]
        val mesaStatus = row.getOrNull(Mesas.status)
        val markedLoss = obs.contains("[PENDENCIA_EVASAO") ||
            obs.contains("[BAIXA_PERDA") ||
            motivo.contains("perda") ||
            motivo.contains("evas") ||
            isWalkoutPending(obs, statusPag, mesaStatus)
        if (markedLoss) walkoutOrLossIds.add(id)
    }

    val allConfirmedPayments = Pagamentos.selectAll()
        .where { (Pagamentos.lojaId eq lojaUuid) and (Pagamentos.status eq "confirmado") }
        .toList()

    val periodPayments = allConfirmedPayments.filter { pRow ->
        val ts = pRow[Pagamentos.horaConfirmacao] ?: pRow[Pagamentos.horaSolicitacao]
        inRange(ts, startInstant, endInstant)
    }

    val (baseResumo, porFormaPagamento, porCanal) = computeReportBreakdownAndRevenue(
        orders = allOrders,
        payments = allConfirmedPayments,
        storeZone = storeZone,
        startInstant = startInstant,
        endInstant = endInstant,
        startDate = window.startDate,
        endDateInclusive = window.endDateInclusive
    )

    val (hospRev, hospCount) = if (includeHospitality) {
        computeHospitalitySummary(lojaUuid, window.startDate, window.endDateInclusive)
    } else 0.0 to 0

    val (stockCost, stockCount) = computeStockReceivingSummary(
        lojaUuid = lojaUuid,
        startInstant = startInstant,
        endInstant = endInstant,
        includeCost = includePurchasingCosts
    )

    val resumo = baseResumo.copy(
        hospitalityFaturamento = hospRev,
        hospitalityEventosCount = hospCount,
        estoqueEntregasCusto = stockCost,
        estoqueEntregasCount = stockCount
    )

    val comparativo = if (window.previousStartInstant != null) {
        val (prevResumo, _, _) = computeReportBreakdownAndRevenue(
            orders = allOrders,
            payments = allConfirmedPayments,
            storeZone = storeZone,
            startInstant = window.previousStartInstant,
            endInstant = window.previousEndInstant,
            startDate = window.previousStartDate,
            endDateInclusive = window.previousEndDateInclusive
        )
        RelatorioComparativoDTO(
            disponivel = true,
            periodoAnteriorLabel = window.previousLabel,
            faturamentoAnterior = prevResumo.faturamentoLiquido,
            pedidosAnterior = prevResumo.pedidosPagos,
            ticketAnterior = prevResumo.ticketMedio,
            faturamentoDeltaPct = calculateComparisonDeltaPct(resumo.faturamentoLiquido, prevResumo.faturamentoLiquido),
            pedidosDeltaPct = calculateComparisonDeltaPct(resumo.pedidosPagos.toDouble(), prevResumo.pedidosPagos.toDouble()),
            ticketDeltaPct = calculateComparisonDeltaPct(resumo.ticketMedio, prevResumo.ticketMedio)
        )
    } else {
        RelatorioComparativoDTO(disponivel = false)
    }

    val dailyMap = mutableMapOf<LocalDate, Pair<Int, BigDecimal>>()
    activeOrders.forEach { row ->
        val day = row[Pedidos.horaPedido].atZone(storeZone).toLocalDate()
        val prev = dailyMap[day] ?: (0 to BigDecimal.ZERO)
        val addRevenue = if (row[Pedidos.statusPagamento] == "pago") row[Pedidos.valorTotal] else BigDecimal.ZERO
        dailyMap[day] = (prev.first + 1) to (prev.second + addRevenue)
    }
    val spanDays = if (window.startDate != null && window.endDateInclusive != null) {
        ChronoUnit.DAYS.between(window.startDate, window.endDateInclusive) + 1
    } else null

    val evolucaoDiaria = if (spanDays != null && spanDays in 1..62 && window.startDate != null && window.endDateInclusive != null) {
        fillContinuousDailySeries(dailyMap, window.startDate, window.endDateInclusive, storeZone)
    } else {
        dailyMap.entries
            .sortedBy { it.key }
            .map { (day, pair) ->
                val dayInstant = day.atStartOfDay(storeZone).toInstant()
                RelatorioSerieDiariaDTO(
                    data = dayFmt.format(dayInstant),
                    dataIso = day.toString(),
                    pedidos = pair.first,
                    faturamento = round2(pair.second)
                )
            }
    }

    val activeOrderIds = activeOrders.map { it[Pedidos.id].value }
                        val orderItems = if (activeOrderIds.isNotEmpty()) {
                            ItensPedido.selectAll()
                                .where { ItensPedido.pedidoId inList activeOrderIds }
                                .toList()
                        } else emptyList()

                        val productIds = orderItems.mapNotNull { it[ItensPedido.produtoId] }.distinct()
                        val categoryIdByProductId = if (productIds.isNotEmpty()) {
                            Produtos.selectAll()
                                .where { (Produtos.lojaId eq lojaUuid) and (Produtos.id inList productIds) }
                                .associate { it[Produtos.id].value to it[Produtos.categoriaId] }
                        } else emptyMap()

                        val categoryIds = categoryIdByProductId.values.filterNotNull().distinct()
                        val categoryNameById = if (categoryIds.isNotEmpty()) {
                            Categorias.selectAll()
                                .where { (Categorias.lojaId eq lojaUuid) and (Categorias.id inList categoryIds) }
                                .associate { it[Categorias.id].value to it[Categorias.nome] }
                        } else emptyMap()

                        data class ProdAcc(val produtoId: String?, val nome: String, val categoria: String, val qty: Int, val revenue: BigDecimal)
                        val prodMap = mutableMapOf<String, ProdAcc>()
                        val catMap = mutableMapOf<String, Pair<Int, BigDecimal>>()

                        orderItems.forEach { item ->
                            val pUuid = item[ItensPedido.produtoId]
                            val catName = pUuid?.let { categoryIdByProductId[it] }?.let { categoryNameById[it] } ?: ""
                            val prodKey = pUuid?.toString() ?: "name:${item[ItensPedido.nomeProduto].lowercase()}"
                            val qty = item[ItensPedido.quantidade]
                            val rev = item[ItensPedido.precoTotal]

                            val prevProd = prodMap[prodKey]
                            prodMap[prodKey] = if (prevProd == null) {
                                ProdAcc(pUuid?.toString(), item[ItensPedido.nomeProduto], catName, qty, rev)
                            } else {
                                prevProd.copy(qty = prevProd.qty + qty, revenue = prevProd.revenue + rev)
                            }

                            val prevCat = catMap[catName] ?: (0 to BigDecimal.ZERO)
                            catMap[catName] = (prevCat.first + qty) to (prevCat.second + rev)
                        }

                        val topProdutos = prodMap.values
                            .sortedWith(compareByDescending<ProdAcc> { it.qty }.thenByDescending { it.revenue })
                            .take(15)
                            .map {
                                RelatorioProdutoDTO(
                                    produtoId = it.produtoId,
                                    nome = it.nome,
                                    categoria = it.categoria,
                                    quantidade = it.qty,
                                    receita = round2(it.revenue)
                                )
                            }

                        val totalCatDouble = catMap.values.sumOf { it.second.toDouble() }
                        val porCategoria = catMap.entries
                            .map { (name, pair) ->
                                val valRounded = round2(pair.second)
                                RelatorioCategoriaDTO(
                                    nome = name,
                                    itensVendidos = pair.first,
                                    receita = valRounded,
                                    percentual = pct(valRounded, totalCatDouble)
                                )
                            }
                            .sortedByDescending { it.receita }

                        // Staff lookups (batched, no N+1)
                        val usuarioIds = buildSet {
                            activeOrders.forEach {
                                it[Pedidos.garcomResponsavelId]?.let(::add)
                                it[Pedidos.cheffResponsavelId]?.let(::add)
                            }
                            periodPayments.forEach {
                                it[Pagamentos.caixaResponsavelId]?.let(::add)
                            }
                        }
                        val userNameById = if (usuarioIds.isNotEmpty()) {
                            Usuarios.selectAll()
                                .where { Usuarios.id inList usuarioIds.toList() }
                                .associate { it[Usuarios.id].value to it[Usuarios.nome] }
                        } else emptyMap()

                        val courierIds = activeOrders.mapNotNull { it[Pedidos.entregadorId] }.distinct()
                        val courierNameById = if (courierIds.isNotEmpty()) {
                            Entregadores.selectAll()
                                .where { Entregadores.id inList courierIds }
                                .associate { it[Entregadores.id].value to it[Entregadores.nome] }
                        } else emptyMap()

                        val prepDurations = activeOrders.mapNotNull {
                            val start = it[Pedidos.horaInicioPreparo] ?: it[Pedidos.horaPedido]
                            minutesBetween(start, it[Pedidos.horaPronto])
                        }
                        val tempoMedioPreparoMin = if (prepDurations.isNotEmpty()) round1(prepDurations.average()) else null

                        val atendentes = activeOrders
                            .filter { it[Pedidos.garcomResponsavelId] != null }
                            .groupBy { it[Pedidos.garcomResponsavelId]!! }
                            .map { (uid, rows) ->
                                RelatorioStaffDTO(
                                    id = uid.toString(),
                                    nome = userNameById[uid] ?: "Staff",
                                    quantidade = rows.size,
                                    valorTotal = round2(rows.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.valorTotal] })
                                )
                            }
                            .sortedByDescending { it.quantidade }

                        val cozinha = activeOrders
                            .filter { it[Pedidos.cheffResponsavelId] != null }
                            .groupBy { it[Pedidos.cheffResponsavelId]!! }
                            .map { (uid, rows) ->
                                val durs = rows.mapNotNull {
                                    val start = it[Pedidos.horaInicioPreparo] ?: it[Pedidos.horaPedido]
                                    minutesBetween(start, it[Pedidos.horaPronto])
                                }
                                RelatorioStaffDTO(
                                    id = uid.toString(),
                                    nome = userNameById[uid] ?: "Chef",
                                    quantidade = rows.size,
                                    valorTotal = round2(rows.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.valorTotal] }),
                                    tempoMedioMin = if (durs.isNotEmpty()) round1(durs.average()) else null
                                )
                            }
                            .sortedByDescending { it.quantidade }

                        val caixaOperadores = periodPayments
                            .filter { it[Pagamentos.caixaResponsavelId] != null }
                            .groupBy { it[Pagamentos.caixaResponsavelId]!! }
                            .map { (uid, rows) ->
                                RelatorioStaffDTO(
                                    id = uid.toString(),
                                    nome = userNameById[uid] ?: "Till",
                                    quantidade = rows.size,
                                    valorTotal = round2(rows.fold(BigDecimal.ZERO) { acc, p -> acc + p[Pagamentos.valor] })
                                )
                            }
                            .sortedByDescending { it.valorTotal }

                        val entregadoresStaff = activeOrders
                            .filter { it[Pedidos.entregadorId] != null }
                            .groupBy { it[Pedidos.entregadorId]!! }
                            .map { (cid, rows) ->
                                val durs = rows.mapNotNull { minutesBetween(it[Pedidos.horaSaidaEntrega], it[Pedidos.horaEntregue]) }
                                RelatorioStaffDTO(
                                    id = cid.toString(),
                                    nome = courierNameById[cid] ?: "Courier",
                                    quantidade = rows.size,
                                    valorTotal = round2(rows.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.valorTotal] }),
                                    tempoMedioMin = if (durs.isNotEmpty()) round1(durs.average()) else null
                                )
                            }
                            .sortedByDescending { it.quantidade }

                        // Operations: Delivery
                        val deliveryOrders = activeOrders.filter { it[Pedidos.tipo] == "delivery" }
                        val deliveryOrderIds = deliveryOrders.map { it[Pedidos.id].value }
                        val rotasByPedido = if (deliveryOrderIds.isNotEmpty()) {
                            RotasEntrega.selectAll()
                                .where { (RotasEntrega.lojaId eq lojaUuid) and (RotasEntrega.pedidoId inList deliveryOrderIds) }
                                .associateBy { it[RotasEntrega.pedidoId] }
                        } else emptyMap()

                        val deliveryAppsCount = deliveryOrders.count { row ->
                            val orig = row[Pedidos.origem].lowercase()
                            val obs = row[Pedidos.observacoesGerais]?.lowercase() ?: ""
                            orig in setOf("ifood", "uber_eats") || obs.contains("externa=true")
                        }
                        val deliveryProprioCount = (deliveryOrders.size - deliveryAppsCount).coerceAtLeast(0)
                        val deliveryDurations = deliveryOrders.mapNotNull { row ->
                            val rota = rotasByPedido[row[Pedidos.id].value]
                            minutesBetween(
                                rota?.get(RotasEntrega.horaSaida) ?: row[Pedidos.horaSaidaEntrega],
                                rota?.get(RotasEntrega.horaConclusao) ?: row[Pedidos.horaEntregue]
                            )
                        }
                        val deliveryTempoMedioMin = if (deliveryDurations.isNotEmpty()) round1(deliveryDurations.average()) else null

                        // Operations: Reservations
                        val periodReservations = Reservas.selectAll()
                            .where { Reservas.lojaId eq lojaUuid }
                            .toList()
                            .filter { inRange(it[Reservas.dataHora], startInstant, endInstant) }

                        val resConfirmadas = periodReservations.count { it[Reservas.status] == "confirmada" }
                        val resConcluidas = periodReservations.count { it[Reservas.status] in setOf("concluida", "em_andamento") }
                        val resCanceladas = periodReservations.count { it[Reservas.status] == "cancelada" }
                        val resNoShow = periodReservations.count { it[Reservas.status] == "nao_compareceu" }
                        val resPessoas = periodReservations
                            .filter { it[Reservas.status] != "cancelada" && it[Reservas.status] != "nao_compareceu" }
                            .sumOf { it[Reservas.quantidadePessoas] }

                        // Operations: Feedback
                        val periodFeedback = FeedbackPedido.selectAll()
                            .where { FeedbackPedido.lojaId eq lojaUuid }
                            .toList()
                            .filter { inRange(it[FeedbackPedido.createdAt], startInstant, endInstant) }

                        val fbDist = (1..5).associateWith { star ->
                            periodFeedback.count { it[FeedbackPedido.nota] == star }
                        }
                        val fbMedia = if (periodFeedback.isNotEmpty()) {
                            round1(periodFeedback.map { it[FeedbackPedido.nota] }.average())
                        } else 0.0

                        // Cancelled orders audit breakdown (batched, no N+1)
                        val shortDtFmt = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(storeZone)
                        val recentCancelled = cancelledOrders
                            .sortedByDescending { it[Pedidos.horaPedido] }
                            .take(50)
                        val cancelledIds = recentCancelled.map { it[Pedidos.id].value }
                        val cancelledByIds = recentCancelled.mapNotNull { it[Pedidos.canceladoPor] }.distinct()

                        val cancelledUsersById = if (cancelledByIds.isNotEmpty()) {
                            Usuarios.selectAll()
                                .where { Usuarios.id inList cancelledByIds }
                                .associate { it[Usuarios.id].value to (it[Usuarios.nome] to it[Usuarios.perfil]) }
                        } else emptyMap()

                        val cancelAuditByPedidoId = if (cancelledIds.isNotEmpty()) {
                            Auditoria.selectAll()
                                .where {
                                    (Auditoria.lojaId eq lojaUuid) and
                                        (Auditoria.tabelaAfetada eq "pedidos") and
                                        (Auditoria.registroId inList cancelledIds)
                                }
                                .orderBy(Auditoria.createdAt, SortOrder.DESC)
                                .mapNotNull { auditRow ->
                                    val regId = auditRow[Auditoria.registroId] ?: return@mapNotNull null
                                    regId to ReportCancelAuditEntry(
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
                        } else emptyMap()

                        val cancelamentosList = recentCancelled.map { row ->
                            val pId = row[Pedidos.id].value
                            val audit = cancelAuditByPedidoId[pId]
                            val userInfo = row[Pedidos.canceladoPor]?.let { cancelledUsersById[it] }
                            RelatorioCancelamentoDTO(
                                pedidoId = pId.toString(),
                                numeroPedido = row[Pedidos.numeroPedido],
                                mesaNumero = row.getOrNull(Mesas.numero),
                                tipo = row[Pedidos.tipo],
                                clienteNome = row[Pedidos.clienteNome],
                                valorTotal = round2(row[Pedidos.valorTotal]),
                                horaPedido = shortDtFmt.format(row[Pedidos.horaPedido]),
                                motivoCancelamento = row[Pedidos.motivoCancelamento]?.takeIf { it.isNotBlank() },
                                canceladoPorNome = audit?.usuarioNome?.takeIf { it.isNotBlank() } ?: userInfo?.first,
                                canceladoPorPerfil = audit?.perfilUsuario?.takeIf { it.isNotBlank() } ?: userInfo?.second,
                                canceladoEm = audit?.createdAt?.let { shortDtFmt.format(it) },
                                isPerdaEvasao = pId in walkoutOrLossIds
                            )
                        }

    // Period labels
    val dataInicioLabel = when {
        startInstant != null -> dateFmt.format(startInstant)
        allOrders.isNotEmpty() -> dateFmt.format(allOrders.minOf { it[Pedidos.horaPedido] })
        else -> dateFmt.format(nowInstant)
    }
    val dataFimLabel = when {
        endInstant != null -> dateFmt.format(endInstant.minusSeconds(1))
        else -> dateFmt.format(nowInstant)
    }
    val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(storeZone)
    val dataInicioIso = window.startDate?.toString()
        ?: allOrders.minOfOrNull { it[Pedidos.horaPedido] }?.let { isoFmt.format(it) }
        ?: isoFmt.format(nowInstant)
    val dataFimIso = window.endDateInclusive?.toString() ?: isoFmt.format(nowInstant)

    RelatorioCompletoDTO(
        periodo = window.periodo,
        dataInicioLabel = dataInicioLabel,
        dataFimLabel = dataFimLabel,
        dataInicioIso = dataInicioIso,
        dataFimIso = dataFimIso,
        geradoEm = dtFmt.format(nowInstant),
        resumo = resumo,
        comparativo = comparativo,
        porFormaPagamento = porFormaPagamento,
        porCanal = porCanal,
        evolucaoDiaria = evolucaoDiaria,
        topProdutos = topProdutos,
        porCategoria = porCategoria,
        equipe = RelatorioEquipeDTO(
            tempoMedioPreparoMin = tempoMedioPreparoMin,
            atendentes = atendentes,
            cozinha = cozinha,
            caixaOperadores = caixaOperadores,
            entregadores = entregadoresStaff
        ),
        operacao = RelatorioOperacaoDTO(
            deliveryTotalPedidos = deliveryOrders.size,
            deliveryReceita = round2(deliveryOrders.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.valorTotal] }),
            deliveryTaxaTotal = round2(deliveryOrders.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.taxaEntrega] }),
            deliveryProprioCount = deliveryProprioCount,
            deliveryAppsCount = deliveryAppsCount,
            deliveryTempoMedioMin = deliveryTempoMedioMin,
            reservasTotal = periodReservations.size,
            reservasConfirmadas = resConfirmadas,
            reservasConcluidas = resConcluidas,
            reservasCanceladas = resCanceladas,
            reservasNoShow = resNoShow,
            reservasTotalPessoas = resPessoas,
            avaliacoesTotal = periodFeedback.size,
            avaliacoesMedia = fbMedia,
            avaliacoesDistribuicao = fbDist
        ),
        cancelamentos = cancelamentosList
    )
}

fun Route.relatoriosRoutes() {
    authenticate("auth-jwt") {
        route("/api/relatorios") {
            requireModule("relatorios")

            // GET /api/relatorios/dashboard - Lightweight financial snapshot + 7d charts for Admin/Manager home
            get("/dashboard") {
                val principal = call.requireModuleOrRoles("relatorios", "admin", "gerente") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val includeHospitality = StoreModuleCache.isEnabled(lojaUuid, "hospitality")
                    val includePurchasingCosts = callerCanViewPurchasingCosts(
                        lojaUuid = lojaUuid,
                        userIdRaw = principal.getUserId(),
                        perfil = principal.getPerfil()
                    )

                    val dashboard = dbQuery {
                        val storeZone = loadStoreZone(lojaUuid)
                        val today = LocalDate.now(storeZone)
                        val nowInstant = Instant.now()
                        val dtFmt = reportDateTimeFmt(storeZone)

                        val todayStart = resolveExpedienteStart(lojaUuid, storeZone)
                        val yesterday = today.minusDays(1)
                        val yesterdayStart = yesterday.atStartOfDay(storeZone).toInstant()
                        val yesterdayEnd = today.atStartOfDay(storeZone).toInstant()
                        val sevenDaysStartDate = today.minusDays(6)
                        val sevenDaysStart = sevenDaysStartDate.atStartOfDay(storeZone).toInstant()
                        val monthStartDate = today.withDayOfMonth(1)
                        val monthStartInstant = monthStartDate.atStartOfDay(storeZone).toInstant()

                        val allOrders = Pedidos
                            .leftJoin(Mesas, { Pedidos.mesaId }, { Mesas.id })
                            .selectAll()
                            .where { Pedidos.lojaId eq lojaUuid }
                            .toList()

                        val allConfirmedPayments = Pagamentos.selectAll()
                            .where { (Pagamentos.lojaId eq lojaUuid) and (Pagamentos.status eq "confirmado") }
                            .toList()

                        val (resumoHoje, porFormaHoje, porCanalHoje) = computeReportBreakdownAndRevenue(
                            orders = allOrders,
                            payments = allConfirmedPayments,
                            storeZone = storeZone,
                            startInstant = todayStart,
                            endInstant = null,
                            startDate = today,
                            endDateInclusive = today
                        )

                        val (resumoOntem, _, _) = computeReportBreakdownAndRevenue(
                            orders = allOrders,
                            payments = allConfirmedPayments,
                            storeZone = storeZone,
                            startInstant = yesterdayStart,
                            endInstant = yesterdayEnd,
                            startDate = yesterday,
                            endDateInclusive = yesterday
                        )

                        val dailyMap7d = mutableMapOf<LocalDate, Pair<Int, BigDecimal>>()
                        val active7dOrders = allOrders.filter { row ->
                            row[Pedidos.status] != "cancelado" &&
                                inRange(row[Pedidos.horaPedido], sevenDaysStart, null)
                        }
                        active7dOrders.forEach { row ->
                            val day = row[Pedidos.horaPedido].atZone(storeZone).toLocalDate()
                            val prev = dailyMap7d[day] ?: (0 to BigDecimal.ZERO)
                            val rev = if (row[Pedidos.statusPagamento] == "pago") row[Pedidos.valorTotal] else BigDecimal.ZERO
                            dailyMap7d[day] = (prev.first + 1) to (prev.second + rev)
                        }
                        val ultimos7Dias = fillContinuousDailySeries(dailyMap7d, sevenDaysStartDate, today, storeZone)

                        val active7dIds = active7dOrders.map { it[Pedidos.id].value }
                        val topProdutos7d = if (active7dIds.isNotEmpty()) {
                            val items = ItensPedido.selectAll()
                                .where { ItensPedido.pedidoId inList active7dIds }
                                .toList()
                            val pIds = items.mapNotNull { it[ItensPedido.produtoId] }.distinct()
                            val catByProd = if (pIds.isNotEmpty()) {
                                Produtos.selectAll()
                                    .where { (Produtos.lojaId eq lojaUuid) and (Produtos.id inList pIds) }
                                    .associate { it[Produtos.id].value to it[Produtos.categoriaId] }
                            } else emptyMap()
                            val catIds = catByProd.values.filterNotNull().distinct()
                            val catNames = if (catIds.isNotEmpty()) {
                                Categorias.selectAll()
                                    .where { (Categorias.lojaId eq lojaUuid) and (Categorias.id inList catIds) }
                                    .associate { it[Categorias.id].value to it[Categorias.nome] }
                            } else emptyMap()

                            data class PAcc(val id: String?, val name: String, val cat: String, val qty: Int, val rev: BigDecimal)
                            val map = mutableMapOf<String, PAcc>()
                            items.forEach { item ->
                                val pid = item[ItensPedido.produtoId]
                                val key = pid?.toString() ?: "n:${item[ItensPedido.nomeProduto].lowercase()}"
                                val cat = pid?.let { catByProd[it] }?.let { catNames[it] }.orEmpty()
                                val prev = map[key]
                                map[key] = if (prev == null) {
                                    PAcc(pid?.toString(), item[ItensPedido.nomeProduto], cat, item[ItensPedido.quantidade], item[ItensPedido.precoTotal])
                                } else {
                                    prev.copy(qty = prev.qty + item[ItensPedido.quantidade], rev = prev.rev + item[ItensPedido.precoTotal])
                                }
                            }
                            map.values
                                .sortedWith(compareByDescending<PAcc> { it.qty }.thenByDescending { it.rev })
                                .take(5)
                                .map { RelatorioProdutoDTO(it.id, it.name, it.cat, it.qty, round2(it.rev)) }
                        } else emptyList()

                        val (hospValor, hospCount) = if (includeHospitality) {
                            computeHospitalitySummary(lojaUuid, monthStartDate, today)
                        } else 0.0 to 0

                        val (stockCost, stockCount) = computeStockReceivingSummary(
                            lojaUuid = lojaUuid,
                            startInstant = monthStartInstant,
                            endInstant = null,
                            includeCost = includePurchasingCosts
                        )

                        AdminFinancialDashboardDTO(
                            geradoEm = dtFmt.format(nowInstant),
                            resumoHoje = resumoHoje,
                            faturamentoOntem = resumoOntem.faturamentoLiquido,
                            pedidosOntem = resumoOntem.pedidosPagos,
                            deltaFaturamentoPct = calculateComparisonDeltaPct(
                                resumoHoje.faturamentoLiquido,
                                resumoOntem.faturamentoLiquido
                            ),
                            deltaPedidosPct = calculateComparisonDeltaPct(
                                resumoHoje.pedidosPagos.toDouble(),
                                resumoOntem.pedidosPagos.toDouble()
                            ),
                            porFormaPagamentoHoje = porFormaHoje,
                            porCanalHoje = porCanalHoje,
                            ultimos7Dias = ultimos7Dias,
                            topProdutos7d = topProdutos7d,
                            hospitalityMesValor = hospValor,
                            hospitalityMesCount = hospCount,
                            estoqueComprasMesValor = stockCost,
                            estoqueEntregasMesCount = stockCount
                        )
                    }

                    call.respond(ApiResponse(success = true, data = dashboard))
                } catch (e: Exception) {
                    call.application.log.error("Error generating financial dashboard", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<AdminFinancialDashboardDTO>(success = false, error = "Erro ao carregar painel financeiro")
                    )
                }
            }

            // GET /api/relatorios/completo?periodo=hoje|7d|30d|mes_atual|mes_anterior|todos&dataInicio=YYYY-MM-DD&dataFim=YYYY-MM-DD
            get("/completo") {
                val principal = call.requireModuleOrRoles("relatorios", "admin", "gerente") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val periodoRaw = call.request.queryParameters["periodo"]
                val dataInicioRaw = call.request.queryParameters["dataInicio"]
                val dataFimRaw = call.request.queryParameters["dataFim"]

                try {
                    val window = dbQuery {
                        val storeZone = loadStoreZone(lojaUuid)
                        val expedienteStart = resolveExpedienteStart(lojaUuid, storeZone)
                        resolveReportDateWindow(
                            periodoRaw = periodoRaw,
                            dataInicioRaw = dataInicioRaw,
                            dataFimRaw = dataFimRaw,
                            storeZone = storeZone,
                            expedienteStart = expedienteStart
                        )
                    }
                    val includeHospitality = StoreModuleCache.isEnabled(lojaUuid, "hospitality")
                    val includePurchasingCosts = callerCanViewPurchasingCosts(
                        lojaUuid = lojaUuid,
                        userIdRaw = principal.getUserId(),
                        perfil = principal.getPerfil()
                    )
                    val report = generateCompleteReport(
                        lojaUuid = lojaUuid,
                        window = window,
                        includeHospitality = includeHospitality,
                        includePurchasingCosts = includePurchasingCosts
                    )
                    call.respond(ApiResponse(success = true, data = report))
                } catch (e: IllegalArgumentException) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<RelatorioCompletoDTO>(success = false, error = e.message ?: "Período inválido")
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error generating complete report", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<RelatorioCompletoDTO>(success = false, error = "Erro ao gerar relatório")
                    )
                }
            }

            // GET /api/relatorios/export-csv?periodo=...&dataInicio=...&dataFim=...&lang=pt|en
            get("/export-csv") {
                val principal = call.requireModuleOrRoles("relatorios", "admin", "gerente") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val periodoRaw = call.request.queryParameters["periodo"]
                val dataInicioRaw = call.request.queryParameters["dataInicio"]
                val dataFimRaw = call.request.queryParameters["dataFim"]
                val english = call.request.queryParameters["lang"]?.trim()?.lowercase()?.startsWith("en") == true

                try {
                    val window = dbQuery {
                        val storeZone = loadStoreZone(lojaUuid)
                        val expedienteStart = resolveExpedienteStart(lojaUuid, storeZone)
                        resolveReportDateWindow(
                            periodoRaw = periodoRaw,
                            dataInicioRaw = dataInicioRaw,
                            dataFimRaw = dataFimRaw,
                            storeZone = storeZone,
                            expedienteStart = expedienteStart
                        )
                    }
                    val includeHospitality = StoreModuleCache.isEnabled(lojaUuid, "hospitality")
                    val includePurchasingCosts = callerCanViewPurchasingCosts(
                        lojaUuid = lojaUuid,
                        userIdRaw = principal.getUserId(),
                        perfil = principal.getPerfil()
                    )
                    val report = generateCompleteReport(
                        lojaUuid = lojaUuid,
                        window = window,
                        includeHospitality = includeHospitality,
                        includePurchasingCosts = includePurchasingCosts
                    )
                    val csv = buildReportCsv(report, english = english)
                    val fileName = "relatorio-${report.dataInicioIso}-a-${report.dataFimIso}.csv"
                    call.response.header(
                        HttpHeaders.ContentDisposition,
                        ContentDisposition.Attachment.withParameter(
                            ContentDisposition.Parameters.FileName,
                            fileName
                        ).toString()
                    )
                    call.respondText(csv, ContentType.Text.CSV.withCharset(Charsets.UTF_8))
                } catch (e: IllegalArgumentException) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<String>(success = false, error = e.message ?: "Período inválido")
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error exporting CSV report", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<String>(success = false, error = "Erro ao exportar CSV")
                    )
                }
            }
        }
    }
}

