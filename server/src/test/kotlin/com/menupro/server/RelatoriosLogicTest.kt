package com.menupro.server

import com.menupro.server.routes.RelatorioBreakdownDTO
import com.menupro.server.routes.RelatorioComparativoDTO
import com.menupro.server.routes.RelatorioCompletoDTO
import com.menupro.server.routes.RelatorioProdutoDTO
import com.menupro.server.routes.RelatorioResumoDTO
import com.menupro.server.routes.RelatorioSerieDiariaDTO
import com.menupro.server.routes.buildReportCsv
import com.menupro.server.routes.calculateComparisonDeltaPct
import com.menupro.server.routes.fillContinuousDailySeries
import com.menupro.server.routes.resolveReportDateWindow
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RelatoriosLogicTest {

    private val london = ZoneId.of("Europe/London")
    private val fixedToday = LocalDate.of(2027, 1, 15)

    @Test
    fun `custom date range computes inclusive end and equal-length previous window`() {
        val window = resolveReportDateWindow(
            periodoRaw = "hoje",
            dataInicioRaw = "2027-01-05",
            dataFimRaw = "2027-01-10",
            storeZone = london,
            today = fixedToday
        )
        assertEquals("custom", window.periodo)
        assertEquals(LocalDate.of(2027, 1, 5), window.startDate)
        assertEquals(LocalDate.of(2027, 1, 10), window.endDateInclusive)
        // 6-day span [05..10] -> previous is 6-day span [Dec 30..Jan 04]
        assertEquals(LocalDate.of(2026, 12, 30), window.previousStartDate)
        assertEquals(LocalDate.of(2027, 1, 4), window.previousEndDateInclusive)
        assertEquals("30/12/2026 – 04/01/2027", window.previousLabel)
        assertNotNull(window.endInstant)
        assertEquals(
            LocalDate.of(2027, 1, 11).atStartOfDay(london).toInstant(),
            window.endInstant
        )
    }

    @Test
    fun `inverted or malformed custom dates throw IllegalArgumentException`() {
        assertFailsWith<IllegalArgumentException> {
            resolveReportDateWindow(
                periodoRaw = "custom",
                dataInicioRaw = "2027-01-15",
                dataFimRaw = "2027-01-10",
                storeZone = london,
                today = fixedToday
            )
        }
        assertFailsWith<IllegalArgumentException> {
            resolveReportDateWindow(
                periodoRaw = "custom",
                dataInicioRaw = "15/01/2027",
                dataFimRaw = "2027-01-16",
                storeZone = london,
                today = fixedToday
            )
        }
    }

    @Test
    fun `mes_atual compares against matching day window of previous month`() {
        val window = resolveReportDateWindow(
            periodoRaw = "mes_atual",
            dataInicioRaw = null,
            dataFimRaw = null,
            storeZone = london,
            today = fixedToday
        )
        assertEquals("mes_atual", window.periodo)
        assertEquals(LocalDate.of(2027, 1, 1), window.startDate)
        assertEquals(LocalDate.of(2027, 1, 15), window.endDateInclusive)
        assertEquals(LocalDate.of(2026, 12, 1), window.previousStartDate)
        assertEquals(LocalDate.of(2026, 12, 15), window.previousEndDateInclusive)
    }

    @Test
    fun `comparison delta handles zero baseline safely and rounds cleanly`() {
        assertNull(calculateComparisonDeltaPct(150.0, 0.0))
        assertEquals(25.0, calculateComparisonDeltaPct(250.0, 200.0))
        assertEquals(-20.0, calculateComparisonDeltaPct(80.0, 100.0))
    }

    @Test
    fun `continuous daily series fills zero-revenue days cleanly`() {
        val series = fillContinuousDailySeries(
            countsAndRevenueByDay = mapOf(
                LocalDate.of(2027, 1, 1) to (3 to BigDecimal("120.50")),
                LocalDate.of(2027, 1, 3) to (2 to BigDecimal("80.00"))
            ),
            startDate = LocalDate.of(2027, 1, 1),
            endDateInclusive = LocalDate.of(2027, 1, 3),
            storeZone = london
        )
        assertEquals(3, series.size)
        assertEquals("01/01", series[0].data)
        assertEquals(120.50, series[0].faturamento)
        assertEquals("02/01", series[1].data)
        assertEquals(0, series[1].pedidos)
        assertEquals(0.0, series[1].faturamento)
        assertEquals("03/01", series[2].data)
        assertEquals(80.0, series[2].faturamento)
    }

    @Test
    fun `csv export escapes commas quotes and includes hospitality and comparison`() {
        val report = RelatorioCompletoDTO(
            periodo = "custom",
            dataInicioLabel = "01/01/2027",
            dataFimLabel = "05/01/2027",
            dataInicioIso = "2027-01-01",
            dataFimIso = "2027-01-05",
            geradoEm = "05/01/2027 18:00",
            resumo = RelatorioResumoDTO(
                faturamentoLiquido = 1500.0,
                hospitalityFaturamento = 600.0,
                hospitalityEventosCount = 2
            ),
            comparativo = RelatorioComparativoDTO(
                disponivel = true,
                periodoAnteriorLabel = "27/12/2026 – 31/12/2026",
                faturamentoAnterior = 1200.0,
                faturamentoDeltaPct = 25.0
            ),
            porFormaPagamento = listOf(RelatorioBreakdownDTO("credito", 10, 900.0, 60.0)),
            evolucaoDiaria = listOf(RelatorioSerieDiariaDTO("01/01", "2027-01-01", 4, 300.0)),
            topProdutos = listOf(RelatorioProdutoDTO("1", "Flat White, 12oz", "Coffee", 12, 42.0))
        )
        val csv = buildReportCsv(report, english = true)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("\"Flat White, 12oz\""))
        assertTrue(csv.contains("Hospitality Revenue (B2B),600.0"))
        assertTrue(csv.contains("25.0%"))
    }
}
