package com.menupro.server.routes

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class ReportDateWindow(
    val periodo: String,
    val startInstant: Instant?,
    val endInstant: Instant?,
    val startDate: LocalDate?,
    val endDateInclusive: LocalDate?,
    val previousStartInstant: Instant?,
    val previousEndInstant: Instant?,
    val previousStartDate: LocalDate?,
    val previousEndDateInclusive: LocalDate?,
    val previousLabel: String?
)

fun resolveReportDateWindow(
    periodoRaw: String?,
    dataInicioRaw: String?,
    dataFimRaw: String?,
    storeZone: ZoneId,
    expedienteStart: Instant? = null,
    today: LocalDate = LocalDate.now(storeZone)
): ReportDateWindow {
    val startStr = dataInicioRaw?.trim()?.takeIf { it.isNotBlank() }
    val endStr = dataFimRaw?.trim()?.takeIf { it.isNotBlank() }

    if (startStr != null || endStr != null) {
        val parsedStart = runCatching { LocalDate.parse(startStr ?: endStr!!) }.getOrElse {
            throw IllegalArgumentException("Data inicial inválida. Use o formato YYYY-MM-DD.")
        }
        val parsedEnd = runCatching {
            if (endStr != null) LocalDate.parse(endStr) else today
        }.getOrElse {
            throw IllegalArgumentException("Data final inválida. Use o formato YYYY-MM-DD.")
        }
        if (parsedStart.isAfter(parsedEnd)) {
            throw IllegalArgumentException("A data inicial não pode ser maior que a data final.")
        }
        val spanDays = ChronoUnit.DAYS.between(parsedStart, parsedEnd) + 1
        if (spanDays > 731) {
            throw IllegalArgumentException("O intervalo máximo permitido é de 731 dias.")
        }

        val startInstant = parsedStart.atStartOfDay(storeZone).toInstant()
        val endInstant = parsedEnd.plusDays(1).atStartOfDay(storeZone).toInstant()
        val prevEnd = parsedStart.minusDays(1)
        val prevStart = parsedStart.minusDays(spanDays)
        val fmt = DateTimeFormatter.ofPattern("dd/MM/yyyy")

        return ReportDateWindow(
            periodo = "custom",
            startInstant = startInstant,
            endInstant = endInstant,
            startDate = parsedStart,
            endDateInclusive = parsedEnd,
            previousStartInstant = prevStart.atStartOfDay(storeZone).toInstant(),
            previousEndInstant = startInstant,
            previousStartDate = prevStart,
            previousEndDateInclusive = prevEnd,
            previousLabel = "${prevStart.format(fmt)} – ${prevEnd.format(fmt)}"
        )
    }

    val periodo = when (periodoRaw?.trim()?.lowercase()) {
        "hoje", "7d", "30d", "mes_atual", "mes_anterior", "todos" -> periodoRaw.trim().lowercase()
        else -> "hoje"
    }

    val fmt = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    return when (periodo) {
        "hoje" -> {
            val start = expedienteStart ?: today.atStartOfDay(storeZone).toInstant()
            val yesterday = today.minusDays(1)
            val prevStart = yesterday.atStartOfDay(storeZone).toInstant()
            val prevEnd = today.atStartOfDay(storeZone).toInstant()
            ReportDateWindow(
                periodo = "hoje",
                startInstant = start,
                endInstant = null,
                startDate = today,
                endDateInclusive = today,
                previousStartInstant = prevStart,
                previousEndInstant = prevEnd,
                previousStartDate = yesterday,
                previousEndDateInclusive = yesterday,
                previousLabel = yesterday.format(fmt)
            )
        }
        "7d" -> {
            val startDate = today.minusDays(6)
            val start = startDate.atStartOfDay(storeZone).toInstant()
            val prevStart = startDate.minusDays(7)
            val prevEnd = startDate.minusDays(1)
            ReportDateWindow(
                periodo = "7d",
                startInstant = start,
                endInstant = null,
                startDate = startDate,
                endDateInclusive = today,
                previousStartInstant = prevStart.atStartOfDay(storeZone).toInstant(),
                previousEndInstant = start,
                previousStartDate = prevStart,
                previousEndDateInclusive = prevEnd,
                previousLabel = "${prevStart.format(fmt)} – ${prevEnd.format(fmt)}"
            )
        }
        "30d" -> {
            val startDate = today.minusDays(29)
            val start = startDate.atStartOfDay(storeZone).toInstant()
            val prevStart = startDate.minusDays(30)
            val prevEnd = startDate.minusDays(1)
            ReportDateWindow(
                periodo = "30d",
                startInstant = start,
                endInstant = null,
                startDate = startDate,
                endDateInclusive = today,
                previousStartInstant = prevStart.atStartOfDay(storeZone).toInstant(),
                previousEndInstant = start,
                previousStartDate = prevStart,
                previousEndDateInclusive = prevEnd,
                previousLabel = "${prevStart.format(fmt)} – ${prevEnd.format(fmt)}"
            )
        }
        "mes_atual" -> {
            val startDate = today.withDayOfMonth(1)
            val start = startDate.atStartOfDay(storeZone).toInstant()
            val prevMonth = YearMonth.from(today).minusMonths(1)
            val prevStart = prevMonth.atDay(1)
            val prevEnd = prevMonth.atDay(today.dayOfMonth.coerceAtMost(prevMonth.lengthOfMonth()))
            ReportDateWindow(
                periodo = "mes_atual",
                startInstant = start,
                endInstant = null,
                startDate = startDate,
                endDateInclusive = today,
                previousStartInstant = prevStart.atStartOfDay(storeZone).toInstant(),
                previousEndInstant = prevEnd.plusDays(1).atStartOfDay(storeZone).toInstant(),
                previousStartDate = prevStart,
                previousEndDateInclusive = prevEnd,
                previousLabel = "${prevStart.format(fmt)} – ${prevEnd.format(fmt)}"
            )
        }
        "mes_anterior" -> {
            val prevMonth = YearMonth.from(today).minusMonths(1)
            val startDate = prevMonth.atDay(1)
            val endDate = prevMonth.atEndOfMonth()
            val twoMonthsAgo = prevMonth.minusMonths(1)
            val prevStart = twoMonthsAgo.atDay(1)
            val prevEnd = twoMonthsAgo.atEndOfMonth()
            ReportDateWindow(
                periodo = "mes_anterior",
                startInstant = startDate.atStartOfDay(storeZone).toInstant(),
                endInstant = endDate.plusDays(1).atStartOfDay(storeZone).toInstant(),
                startDate = startDate,
                endDateInclusive = endDate,
                previousStartInstant = prevStart.atStartOfDay(storeZone).toInstant(),
                previousEndInstant = startDate.atStartOfDay(storeZone).toInstant(),
                previousStartDate = prevStart,
                previousEndDateInclusive = prevEnd,
                previousLabel = "${prevStart.format(fmt)} – ${prevEnd.format(fmt)}"
            )
        }
        else -> ReportDateWindow(
            periodo = "todos",
            startInstant = null,
            endInstant = null,
            startDate = null,
            endDateInclusive = null,
            previousStartInstant = null,
            previousEndInstant = null,
            previousStartDate = null,
            previousEndDateInclusive = null,
            previousLabel = null
        )
    }
}

fun calculateComparisonDeltaPct(current: Double, previous: Double): Double? {
    if (previous <= 0.0) return null
    val raw = ((current - previous) / previous) * 100.0
    return BigDecimal.valueOf(raw).setScale(1, RoundingMode.HALF_UP).toDouble()
}

fun fillContinuousDailySeries(
    countsAndRevenueByDay: Map<LocalDate, Pair<Int, BigDecimal>>,
    startDate: LocalDate,
    endDateInclusive: LocalDate,
    storeZone: ZoneId
): List<RelatorioSerieDiariaDTO> {
    if (startDate.isAfter(endDateInclusive)) return emptyList()
    val dayFmt = DateTimeFormatter.ofPattern("dd/MM").withZone(storeZone)
    val result = mutableListOf<RelatorioSerieDiariaDTO>()
    var cursor = startDate
    while (!cursor.isAfter(endDateInclusive)) {
        val pair = countsAndRevenueByDay[cursor] ?: (0 to BigDecimal.ZERO)
        val dayInstant = cursor.atStartOfDay(storeZone).toInstant()
        result += RelatorioSerieDiariaDTO(
            data = dayFmt.format(dayInstant),
            dataIso = cursor.toString(),
            pedidos = pair.first,
            faturamento = BigDecimal.valueOf(pair.second.toDouble()).setScale(2, RoundingMode.HALF_UP).toDouble()
        )
        cursor = cursor.plusDays(1)
    }
    return result
}

private fun csvEscape(value: Any?): String {
    val str = value?.toString().orEmpty()
    val needsQuotes = str.contains(',') || str.contains('"') || str.contains('\n') || str.contains('\r')
    val clean = str.replace("\"", "\"\"")
    return if (needsQuotes) "\"$clean\"" else clean
}

fun buildReportCsv(report: RelatorioCompletoDTO, english: Boolean = false): String {
    val sb = StringBuilder("\uFEFF")
    fun line(vararg cols: Any?) {
        sb.append(cols.joinToString(",") { csvEscape(it) }).append('\n')
    }

    line(
        if (english) "MesaDigital Pro Report" else "Relatório MesaDigital Pro",
        report.periodo,
        "${report.dataInicioLabel} - ${report.dataFimLabel}",
        report.geradoEm
    )
    sb.append('\n')

    line(if (english) "Metric" else "Indicador", if (english) "Value" else "Valor")
    line(if (english) "Gross Revenue" else "Faturamento Bruto", report.resumo.faturamentoBruto)
    line(if (english) "Discounts" else "Descontos", report.resumo.totalDescontos)
    line(if (english) "Net Revenue" else "Faturamento Líquido", report.resumo.faturamentoLiquido)
    line(if (english) "Total Received" else "Total Recebido", report.resumo.totalRecebido)
    line(if (english) "Service Fee" else "Taxa de Serviço", report.resumo.totalTaxasServico)
    line(if (english) "Delivery Fees" else "Taxas de Delivery", report.resumo.totalTaxasEntrega)
    line(if (english) "Tips" else "Gorjetas", report.resumo.totalGorjetas)
    line(if (english) "Active Orders" else "Pedidos Ativos", report.resumo.totalPedidos)
    line(if (english) "Paid Orders" else "Pedidos Pagos", report.resumo.pedidosPagos)
    line(if (english) "Open Orders" else "Pedidos Pendentes", report.resumo.pedidosPendentes)
    line(if (english) "Average Ticket" else "Ticket Médio", report.resumo.ticketMedio)
    line(if (english) "Cancelled Orders" else "Pedidos Cancelados", report.resumo.pedidosCancelados)
    line(if (english) "Cancelled Value" else "Valor Cancelado", report.resumo.valorCancelados)
    if (report.resumo.hospitalityEventosCount > 0) {
        line(if (english) "Hospitality Revenue (B2B)" else "Receita Hospitality B2B", report.resumo.hospitalityFaturamento)
        line(if (english) "Hospitality Events" else "Eventos Hospitality", report.resumo.hospitalityEventosCount)
    }
    if (report.resumo.estoqueEntregasCount > 0) {
        line(if (english) "Stock Deliveries Cost" else "Custo Entregas Estoque", report.resumo.estoqueEntregasCusto)
        line(if (english) "Stock Deliveries Count" else "Qtd Entregas Estoque", report.resumo.estoqueEntregasCount)
    }
    if (report.comparativo.disponivel) {
        line(
            if (english) "Previous Period Revenue (${report.comparativo.periodoAnteriorLabel})"
            else "Faturamento Período Anterior (${report.comparativo.periodoAnteriorLabel})",
            report.comparativo.faturamentoAnterior
        )
        line(
            if (english) "Revenue Delta (%)" else "Variação Faturamento (%)",
            report.comparativo.faturamentoDeltaPct?.let { "$it%" } ?: "-"
        )
    }

    sb.append('\n')
    line(
        if (english) "Payment Method" else "Forma de Pagamento",
        if (english) "Count" else "Qtd",
        if (english) "Amount" else "Valor",
        "%"
    )
    report.porFormaPagamento.forEach {
        line(it.codigo, it.quantidade, it.valor, it.percentual)
    }

    sb.append('\n')
    line(
        if (english) "Sales Channel" else "Canal de Venda",
        if (english) "Orders" else "Pedidos",
        if (english) "Amount" else "Valor",
        "%"
    )
    report.porCanal.forEach {
        line(it.codigo, it.quantidade, it.valor, it.percentual)
    }

    sb.append('\n')
    line(
        if (english) "Date" else "Data",
        "ISO",
        if (english) "Orders" else "Pedidos",
        if (english) "Revenue" else "Faturamento"
    )
    report.evolucaoDiaria.forEach {
        line(it.data, it.dataIso, it.pedidos, it.faturamento)
    }

    sb.append('\n')
    line(
        if (english) "Product" else "Produto",
        if (english) "Category" else "Categoria",
        if (english) "Qty" else "Qtd",
        if (english) "Revenue" else "Receita"
    )
    report.topProdutos.forEach {
        line(it.nome, it.categoria, it.quantidade, it.receita)
    }

    return sb.toString()
}

