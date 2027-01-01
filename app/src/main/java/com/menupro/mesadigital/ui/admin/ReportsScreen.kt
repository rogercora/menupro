package com.menupro.mesadigital.ui.admin

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.RelatorioBreakdownApi
import com.menupro.mesadigital.network.RelatorioCancelamentoApi
import com.menupro.mesadigital.network.RelatorioCategoriaApi
import com.menupro.mesadigital.network.RelatorioCompletoApi
import com.menupro.mesadigital.network.RelatorioEquipeApi
import com.menupro.mesadigital.network.RelatorioOperacaoApi
import com.menupro.mesadigital.network.RelatorioProdutoApi
import com.menupro.mesadigital.network.RelatorioStaffApi
import com.menupro.mesadigital.printer.EscPosBuilder
import com.menupro.mesadigital.printer.EscPosDocument
import com.menupro.mesadigital.printer.PrintResult
import com.menupro.mesadigital.printer.PrinterConfig
import com.menupro.mesadigital.printer.ReportBreakdownLine
import com.menupro.mesadigital.printer.ThermalPrinterManager
import com.menupro.mesadigital.ui.components.CapsuleBarChart
import com.menupro.mesadigital.ui.components.ChartBarPoint
import com.menupro.mesadigital.ui.components.ChartPalette
import com.menupro.mesadigital.ui.components.DeltaBadgePill
import com.menupro.mesadigital.ui.components.DottedRadialGauge
import com.menupro.mesadigital.ui.components.GradientProgressBarRow
import com.menupro.mesadigital.ui.components.MultiArcGaugeCard
import com.menupro.mesadigital.ui.components.PeriodFilterWithCustomRangeBar
import com.menupro.mesadigital.ui.components.RadialRingSlice
import com.menupro.mesadigital.ui.components.SmoothSplineAreaChart
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.printer.PrintPreviewDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.math.roundToInt

private val AccentOrange = Color(0xFFFF6B35)
private val CardBg = Color(0xFF222222)
private val TrackBg = Color(0xFF333333)
private val GreenOk = Color(0xFF4CAF50)
private val BlueInfo = Color(0xFF2196F3)
private val AmberWarn = Color(0xFFFFB300)
private val RedAlert = Color(0xFFEF5350)
private val TealAccent = Color(0xFF00BCD4)

data class ReportsUiState(
    val isLoading: Boolean = false,
    val selectedPeriodo: String = "hoje",
    val customStartDate: String? = null,
    val customEndDate: String? = null,
    val selectedTab: Int = 0,
    val report: RelatorioCompletoApi? = null,
    val printerConfig: PrinterConfig = PrinterConfig(),
    val previewDocument: EscPosDocument? = null,
    val isPrinting: Boolean = false,
    val isExportingCsv: Boolean = false,
    val printStatusMessage: String? = null,
    val error: String? = null
)

@HiltViewModel
class ReportsViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient,
    private val printerManager: ThermalPrinterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReportsUiState())
    val uiState: StateFlow<ReportsUiState> = _uiState.asStateFlow()

    init {
        loadReport("hoje")
        viewModelScope.launch {
            printerManager.preferences.configFlow.collect { cfg ->
                _uiState.value = _uiState.value.copy(printerConfig = cfg)
            }
        }
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                if (
                    _uiState.value.selectedPeriodo == "hoje" &&
                    event.type in setOf(
                        "payment_registered",
                        "order_created",
                        "order_status_updated",
                        "day_closed"
                    )
                ) {
                    loadReport("hoje", showSpinner = false)
                }
            }
        }
    }

    fun selectTab(index: Int) {
        _uiState.value = _uiState.value.copy(selectedTab = index)
    }

    fun loadReport(
        periodo: String = _uiState.value.selectedPeriodo,
        dataInicio: String? = _uiState.value.customStartDate,
        dataFim: String? = _uiState.value.customEndDate,
        showSpinner: Boolean = true
    ) {
        viewModelScope.launch {
            val isCustom = periodo == "custom"
            _uiState.value = _uiState.value.copy(
                isLoading = showSpinner,
                selectedPeriodo = periodo,
                customStartDate = if (isCustom) dataInicio else null,
                customEndDate = if (isCustom) dataFim else null,
                error = null
            )
            val resp = apiClient.getCompleteReport(
                periodo = periodo,
                dataInicio = if (isCustom) dataInicio else null,
                dataFim = if (isCustom) dataFim else null
            )
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    report = resp.data
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t(
                        "Erro ao carregar relatórios",
                        "Failed to load reports"
                    )
                )
            }
        }
    }

    fun loadCustomRange(startIso: String, endIso: String) {
        loadReport(periodo = "custom", dataInicio = startIso, dataFim = endIso, showSpinner = true)
    }

    fun exportCsv(context: Context) {
        if (_uiState.value.isExportingCsv) return
        val curState = _uiState.value
        val isCustom = curState.selectedPeriodo == "custom"
        val lang = if (AppLocaleManager.current.isEnglish) "en" else "pt"

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isExportingCsv = true, error = null)
            val resp = apiClient.downloadReportCsv(
                periodo = curState.selectedPeriodo,
                dataInicio = if (isCustom) curState.customStartDate else null,
                dataFim = if (isCustom) curState.customEndDate else null,
                lang = lang
            )
            if (resp.success && resp.data != null) {
                try {
                    val fileUri = withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
                        val startTag = curState.report?.dataInicioIso?.ifBlank { null } ?: "report"
                        val endTag = curState.report?.dataFimIso?.ifBlank { null } ?: "export"
                        val file = File(dir, "mesadigital-$startTag-$endTag.csv")
                        file.writeText(resp.data, Charsets.UTF_8)
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    }
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_STREAM, fileUri)
                        putExtra(
                            Intent.EXTRA_SUBJECT,
                            AppLocaleManager.t("Relatório MesaDigital Pro", "MesaDigital Pro Report")
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        Intent.createChooser(
                            shareIntent,
                            AppLocaleManager.t("Exportar Relatório CSV", "Export CSV Report")
                        )
                    )
                    _uiState.value = _uiState.value.copy(isExportingCsv = false)
                } catch (e: Exception) {
                    _uiState.value = _uiState.value.copy(
                        isExportingCsv = false,
                        error = e.message ?: AppLocaleManager.t("Erro ao exportar CSV", "CSV export failed")
                    )
                }
            } else {
                _uiState.value = _uiState.value.copy(
                    isExportingCsv = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao baixar CSV", "Failed to download CSV")
                )
            }
        }
    }

    private fun periodLabel(code: String): String = when (code) {
        "hoje" -> AppLocaleManager.t("Hoje", "Today")
        "7d" -> AppLocaleManager.t("7 dias", "7 days")
        "30d" -> AppLocaleManager.t("30 dias", "30 days")
        "mes_atual" -> AppLocaleManager.t("Mês Atual", "This Month")
        "mes_anterior" -> AppLocaleManager.t("Mês Anterior", "Last Month")
        "todos" -> AppLocaleManager.t("Todos", "All Time")
        "custom" -> AppLocaleManager.t("Período Personalizado", "Custom Date Range")
        else -> code
    }

    private fun channelLabel(code: String): String = when (code.lowercase()) {
        "mesa" -> AppLocaleManager.t("Mesa", "Table")
        "para_levar" -> AppLocaleManager.t("Para Levar", "Takeaway")
        "delivery" -> "Delivery"
        else -> code.replaceFirstChar { it.uppercase() }
    }

    fun openPrintSummary() {
        val r = _uiState.value.report ?: return
        val enabledMethods = AppLocaleManager.current.metodosPagamento
            .map { it.trim().lowercase() }
            .toSet()

        val paymentLines = r.porFormaPagamento
            .filter { row ->
                val code = row.codigo.trim().lowercase()
                code != "pix" || "pix" in enabledMethods || row.valor > 0.0
            }
            .map { row ->
                ReportBreakdownLine(
                    label = AppLocaleManager.paymentMethodLabel(row.codigo),
                    count = row.quantidade,
                    amount = row.valor
                )
            }

        val channelLines = r.porCanal.map { row ->
            ReportBreakdownLine(
                label = channelLabel(row.codigo),
                count = row.quantidade,
                amount = row.valor
            )
        }

        val topProducts = r.topProdutos.take(10).map { prod ->
            ReportBreakdownLine(
                label = prod.nome,
                count = prod.quantidade,
                amount = prod.receita
            )
        }

        val doc = EscPosBuilder.buildPeriodSummaryReport(
            config = _uiState.value.printerConfig,
            periodLabel = periodLabel(r.periodo),
            dateRangeLabel = "${r.dataInicioLabel} - ${r.dataFimLabel}",
            grossSales = r.resumo.faturamentoBruto,
            discounts = r.resumo.totalDescontos,
            netSales = r.resumo.faturamentoLiquido,
            serviceCharge = r.resumo.totalTaxasServico,
            deliveryFees = r.resumo.totalTaxasEntrega,
            tipsTotal = r.resumo.totalGorjetas,
            paidOrders = r.resumo.pedidosPagos,
            averageTicket = r.resumo.ticketMedio,
            cancelledOrders = r.resumo.pedidosCancelados,
            walkoutLossesCount = r.resumo.evasoesPerdasCount,
            walkoutLossesAmount = r.resumo.evasoesPerdasValor,
            paymentLines = paymentLines,
            channelLines = channelLines,
            topProducts = topProducts
        )

        _uiState.value = _uiState.value.copy(
            previewDocument = doc,
            printStatusMessage = null
        )
    }

    fun printCurrentDocument() {
        val doc = _uiState.value.previewDocument ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isPrinting = true, printStatusMessage = null)
            val msg = when (val res = printerManager.printDocument(doc)) {
                is PrintResult.Success -> res.message
                is PrintResult.PreviewOnly -> res.message
                is PrintResult.Failure -> res.error
            }
            _uiState.value = _uiState.value.copy(isPrinting = false, printStatusMessage = msg)
        }
    }

    fun dismissPreview() {
        _uiState.value = _uiState.value.copy(previewDocument = null, printStatusMessage = null)
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    onNavigateBack: () -> Unit,
    viewModel: ReportsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    val tabs = listOf(
        t("Resumo", "Overview"),
        t("Produtos", "Menu"),
        t("Equipe", "Staff"),
        t("Operação", "Operations")
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Relatórios", "Reports"), fontWeight = FontWeight.Bold)
                        val subtitle = uiState.report?.let { r ->
                            "${r.dataInicioLabel} – ${r.dataFimLabel}"
                        } ?: t("Análise gerencial", "Management analytics")
                        Text(subtitle, fontSize = 12.sp, color = Color.Gray)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = t("Voltar", "Back"),
                            tint = Color.White
                        )
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = { viewModel.exportCsv(context) },
                        enabled = uiState.report != null && !uiState.isLoading && !uiState.isExportingCsv,
                        border = BorderStroke(1.dp, ChartPalette.Cyan.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        if (uiState.isExportingCsv) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ChartPalette.Cyan)
                        } else {
                            Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp), tint = ChartPalette.Cyan)
                        }
                        Spacer(Modifier.width(4.dp))
                        Text("CSV", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Button(
                        onClick = { viewModel.openPrintSummary() },
                        enabled = uiState.report != null && !uiState.isLoading,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentOrange,
                            disabledContainerColor = Color(0xFF3A3A3A)
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 4.dp)
                    ) {
                        Icon(
                            Icons.Default.Print,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = Color.White
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            t("Imprimir X/Z", "Print X/Z"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    IconButton(onClick = { viewModel.loadReport() }) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = t("Atualizar", "Refresh"),
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1A1A), Color(0xFF121212))))
                .padding(padding)
        ) {
            // Period filter chips + Date X -> Date Y
            PeriodFilterWithCustomRangeBar(
                selectedPeriod = uiState.selectedPeriodo,
                customStartIso = uiState.customStartDate,
                customEndIso = uiState.customEndDate,
                includeAllTime = true,
                onSelectPreset = { viewModel.loadReport(it) },
                onApplyCustomRange = { startIso, endIso -> viewModel.loadCustomRange(startIso, endIso) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            // Tab row
            TabRow(
                selectedTabIndex = uiState.selectedTab,
                containerColor = Color(0xFF1A1A1A),
                contentColor = AccentOrange
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = uiState.selectedTab == index,
                        onClick = { viewModel.selectTab(index) },
                        text = {
                            Text(
                                title,
                                fontWeight = if (uiState.selectedTab == index) FontWeight.Bold else FontWeight.Normal,
                                color = if (uiState.selectedTab == index) AccentOrange else Color.LightGray,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            when {
                uiState.isLoading && uiState.report == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AccentOrange)
                    }
                }
                uiState.report == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.BarChart, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(8.dp))
                            Text(
                                t("Nenhum dado disponível.", "No report data available."),
                                color = Color.Gray
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = { viewModel.loadReport() },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange)
                            ) {
                                Text(t("Tentar novamente", "Try again"), color = Color.White)
                            }
                        }
                    }
                }
                else -> {
                    val report = uiState.report!!
                    if (uiState.isLoading) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = AccentOrange,
                            trackColor = TrackBg
                        )
                    }
                    when (uiState.selectedTab) {
                        0 -> OverviewTab(report)
                        1 -> ProductsTab(report)
                        2 -> StaffTab(report.equipe)
                        3 -> OperationsTab(report.operacao)
                    }
                }
            }
        }
    }

    uiState.previewDocument?.let { doc ->
        PrintPreviewDialog(
            document = doc,
            config = uiState.printerConfig,
            isPrinting = uiState.isPrinting,
            statusMessage = uiState.printStatusMessage,
            onPrint = { viewModel.printCurrentDocument() },
            onDismiss = { viewModel.dismissPreview() }
        )
    }
}

@Composable
private fun OverviewTab(report: RelatorioCompletoApi) {
    val r = report.resumo
    val comp = report.comparativo
    val appLocale = LocalAppLocale.current
    val enabledMethods = remember(appLocale.metodosPagamento) {
        appLocale.metodosPagamento.map { it.trim().lowercase() }.toSet()
    }
    val visiblePaymentMethods = remember(report.porFormaPagamento, enabledMethods) {
        report.porFormaPagamento.filter { row ->
            val code = row.codigo.trim().lowercase()
            code != "pix" || "pix" in enabledMethods || row.valor > 0.0
        }
    }
    val paymentRingSlices = remember(visiblePaymentMethods, appLocale) {
        visiblePaymentMethods.take(3).mapIndexed { idx, row ->
            RadialRingSlice(
                label = AppLocaleManager.paymentMethodLabel(row.codigo, appLocale.isEnglish),
                percent = row.percentual,
                valueText = AppLocaleManager.formatCurrency(row.valor, appLocale),
                color = methodColor(row.codigo, idx)
            )
        }
    }
    val chartPoints = remember(report.evolucaoDiaria) {
        report.evolucaoDiaria.map { d -> ChartBarPoint(label = d.data, value = d.faturamento, count = d.pedidos) }
    }
    var trendModeBar by remember { mutableStateOf(true) }

    val paidRate = if (r.totalPedidos > 0) ((r.pedidosPagos.toDouble() / r.totalPedidos) * 100.0).roundToInt() else 0
    val cardShare = if (r.totalRecebido > 0.0) {
        val digital = visiblePaymentMethods
            .filter { it.codigo.lowercase() in setOf("credito", "debito", "pix", "online", "chip_pin") }
            .sumOf { it.valor }
        ((digital / r.totalRecebido) * 100.0).roundToInt()
    } else 0
    val cancelRate = if (r.totalPedidos + r.pedidosCancelados > 0) {
        ((r.pedidosCancelados.toDouble() / (r.totalPedidos + r.pedidosCancelados)) * 100.0).roundToInt()
    } else 0

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (comp.disponivel) {
            item {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ChartPalette.SurfaceDark),
                    border = BorderStroke(1.dp, ChartPalette.BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = t(
                                "Comparativo vs ${comp.periodoAnteriorLabel ?: "período anterior"}",
                                "Comparison vs ${comp.periodoAnteriorLabel ?: "previous period"}"
                            ),
                            color = Color(0xFF9CA3AF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(t("Faturamento ant.", "Prev. revenue"), color = Color.Gray, fontSize = 11.sp)
                                Text(formatMoney(comp.faturamentoAnterior), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Spacer(Modifier.height(4.dp))
                                DeltaBadgePill(comp.faturamentoDeltaPct)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(t("Pedidos ant.", "Prev. orders"), color = Color.Gray, fontSize = 11.sp)
                                Text("${comp.pedidosAnterior}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Spacer(Modifier.height(4.dp))
                                DeltaBadgePill(comp.pedidosDeltaPct)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(t("Ticket ant.", "Prev. ticket"), color = Color.Gray, fontSize = 11.sp)
                                Text(formatMoney(comp.ticketAnterior), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Spacer(Modifier.height(4.dp))
                                DeltaBadgePill(comp.ticketDeltaPct)
                            }
                        }
                    }
                }
            }
        }

        // KPI Grid — 2 rows x 3 cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ReportKpiCard(
                    label = t("Faturamento", "Net Revenue"),
                    value = formatMoney(r.faturamentoLiquido),
                    subtitle = t("Bruto: ${formatMoney(r.faturamentoBruto)}", "Gross: ${formatMoney(r.faturamentoBruto)}"),
                    icon = Icons.Default.AttachMoney,
                    color = GreenOk,
                    modifier = Modifier.weight(1f)
                )
                ReportKpiCard(
                    label = t("Pedidos Pagos", "Paid Orders"),
                    value = r.pedidosPagos.toString(),
                    subtitle = t("${r.pedidosPendentes} pendente(s)", "${r.pedidosPendentes} pending"),
                    icon = Icons.AutoMirrored.Filled.ReceiptLong,
                    color = BlueInfo,
                    modifier = Modifier.weight(1f)
                )
                ReportKpiCard(
                    label = t("Ticket Médio", "Average Ticket"),
                    value = formatMoney(r.ticketMedio),
                    subtitle = t("${r.totalPedidos} ativos", "${r.totalPedidos} active"),
                    icon = Icons.AutoMirrored.Filled.TrendingUp,
                    color = AccentOrange,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ReportKpiCard(
                    label = t("Gorjetas", "Tips"),
                    value = formatMoney(r.totalGorjetas),
                    subtitle = t("Taxa serv.: ${formatMoney(r.totalTaxasServico)}", "Service: ${formatMoney(r.totalTaxasServico)}"),
                    icon = Icons.Default.VolunteerActivism,
                    color = TealAccent,
                    modifier = Modifier.weight(1f)
                )
                ReportKpiCard(
                    label = t("Descontos", "Discounts"),
                    value = formatMoney(r.totalDescontos),
                    subtitle = t("Recebido: ${formatMoney(r.totalRecebido)}", "Received: ${formatMoney(r.totalRecebido)}"),
                    icon = Icons.Default.Percent,
                    color = AmberWarn,
                    modifier = Modifier.weight(1f)
                )
                ReportKpiCard(
                    label = t("Cancelados / Perdas", "Cancelled / Losses"),
                    value = "${r.pedidosCancelados} / ${r.evasoesPerdasCount}",
                    subtitle = formatMoney(r.valorCancelados + r.evasoesPerdasValor),
                    icon = Icons.Default.Warning,
                    color = RedAlert,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Dotted Radial Health Gauges
        item {
            SectionCard(title = t("Indicadores de Saúde", "Performance Gauges"), icon = Icons.Default.Speed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    DottedRadialGauge(
                        percent = paidRate,
                        label = t("Taxa Pagos", "Paid Rate"),
                        accentColor = ChartPalette.Emerald
                    )
                    DottedRadialGauge(
                        percent = cardShare,
                        label = t("Cartão / Pix", "Card / Digital"),
                        accentColor = ChartPalette.Cyan
                    )
                    DottedRadialGauge(
                        percent = cancelRate,
                        label = t("Cancelados", "Cancelled"),
                        accentColor = if (cancelRate > 10) ChartPalette.Coral else ChartPalette.Amber
                    )
                }
            }
        }

        // Payment Methods breakdown (Concentric Rings + Gradient Progress Bars)
        item {
            SectionCard(title = t("Por Forma de Pagamento", "Payment Methods"), icon = Icons.Default.Payment) {
                if (visiblePaymentMethods.isEmpty()) {
                    EmptySectionHint(t("Nenhum pagamento confirmado no período.", "No confirmed payments in this period."))
                } else {
                    MultiArcGaugeCard(
                        centerValue = formatMoney(r.totalRecebido),
                        centerSubtitle = t("Recebido", "Received"),
                        slices = paymentRingSlices
                    )
                    Spacer(Modifier.height(14.dp))
                    visiblePaymentMethods.forEachIndexed { idx, row ->
                        val col = methodColor(row.codigo, idx)
                        GradientProgressBarRow(
                            index = idx,
                            label = AppLocaleManager.paymentMethodLabel(row.codigo, appLocale.isEnglish),
                            countText = t("${row.quantidade} pag.", "${row.quantidade} txn"),
                            valueText = formatMoney(row.valor),
                            percent = row.percentual,
                            gradientColors = listOf(col, col.copy(alpha = 0.7f))
                        )
                        if (idx < visiblePaymentMethods.lastIndex) Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }

        // Channel breakdown
        item {
            SectionCard(title = t("Por Canal de Venda", "Sales Channels"), icon = Icons.Default.Storefront) {
                if (report.porCanal.isEmpty()) {
                    EmptySectionHint(t("Nenhum pedido ativo no período.", "No active orders in this period."))
                } else {
                    report.porCanal.forEachIndexed { idx, row ->
                        val chLabel = when (row.codigo.lowercase()) {
                            "mesa" -> t("Mesa", "Table")
                            "para_levar" -> t("Para Levar", "Takeaway")
                            "delivery" -> "Delivery"
                            else -> row.codigo.replaceFirstChar { it.uppercase() }
                        }
                        val chGrad = when (row.codigo.lowercase()) {
                            "mesa" -> listOf(ChartPalette.Sky, ChartPalette.Cyan)
                            "para_levar" -> listOf(ChartPalette.Amber, ChartPalette.Orange)
                            "delivery" -> listOf(ChartPalette.Orange, ChartPalette.Coral)
                            else -> listOf(ChartPalette.Mint, ChartPalette.Emerald)
                        }
                        GradientProgressBarRow(
                            index = idx,
                            label = chLabel,
                            countText = t("${row.quantidade} ped.", "${row.quantidade} ord"),
                            valueText = formatMoney(row.valor),
                            percent = row.percentual,
                            gradientColors = chGrad
                        )
                        if (idx < report.porCanal.lastIndex) Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }

        // Daily trend (Switchable Capsule Bars & Smooth Spline Curve)
        item {
            SectionCard(title = t("Evolução Diária", "Daily Trend"), icon = Icons.AutoMirrored.Filled.ShowChart) {
                if (chartPoints.isEmpty()) {
                    EmptySectionHint(t("Sem movimentação diária no período.", "No daily activity in this period."))
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = trendModeBar,
                            onClick = { trendModeBar = true },
                            label = { Text(t("Barras", "Bars"), fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentOrange,
                                selectedLabelColor = Color.White,
                                containerColor = TrackBg,
                                labelColor = Color.LightGray
                            )
                        )
                        FilterChip(
                            selected = !trendModeBar,
                            onClick = { trendModeBar = false },
                            label = { Text(t("Curva de Área", "Area Curve"), fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ChartPalette.Cyan,
                                selectedLabelColor = Color.White,
                                containerColor = TrackBg,
                                labelColor = Color.LightGray
                            )
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (trendModeBar) {
                        CapsuleBarChart(points = chartPoints, height = 148.dp)
                    } else {
                        SmoothSplineAreaChart(points = chartPoints, height = 148.dp)
                    }
                }
            }
        }

        // Separate Auxiliary Financial Context (Hospitality B2B & Stock Receiving)
        val showHosp = appLocale.isModuleEnabled("hospitality") && r.hospitalityEventosCount > 0
        val showStock = appLocale.isModuleEnabled("estoque") && r.estoqueEntregasCount > 0
        if (showHosp || showStock) {
            item {
                SectionCard(
                    title = t("Hospitality & Estoque (Separado do Caixa)", "Hospitality & Stock (Non-POS)"),
                    icon = Icons.Default.Layers
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (showHosp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    t("Hospitality B2B (${r.hospitalityEventosCount} evento(s))", "Hospitality B2B (${r.hospitalityEventosCount} event(s))"),
                                    color = Color.White,
                                    fontSize = 13.sp
                                )
                                Text(
                                    formatMoney(r.hospitalityFaturamento),
                                    color = ChartPalette.Emerald,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                        if (showStock) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    t("Entregas de Estoque (${r.estoqueEntregasCount}x)", "Stock Deliveries (${r.estoqueEntregasCount}x)"),
                                    color = Color.White,
                                    fontSize = 13.sp
                                )
                                Text(
                                    if (appLocale.isUserModuleEnabled("compras")) formatMoney(r.estoqueEntregasCusto)
                                    else t("${r.estoqueEntregasCount} entrega(s)", "${r.estoqueEntregasCount} delivery(s)"),
                                    color = ChartPalette.Amber,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Cancelled Orders Audit
        item {
            SectionCard(
                title = t(
                    "Pedidos Cancelados (${report.resumo.pedidosCancelados})",
                    "Cancelled Orders (${report.resumo.pedidosCancelados})"
                ),
                icon = Icons.Default.Cancel
            ) {
                if (report.cancelamentos.isEmpty()) {
                    EmptySectionHint(
                        t(
                            "Nenhum pedido cancelado no período.",
                            "No cancelled orders in this period."
                        )
                    )
                } else {
                    report.cancelamentos.forEachIndexed { idx, item ->
                        CancelledOrderAuditRow(item)
                        if (idx < report.cancelamentos.lastIndex) Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CancelledOrderAuditRow(item: RelatorioCancelamentoApi) {
    val originLabel = when {
        item.mesaNumero != null -> t("Mesa ${item.mesaNumero}", "Table ${item.mesaNumero}")
        item.tipo.equals("delivery", ignoreCase = true) -> "Delivery"
        item.tipo.equals("para_levar", ignoreCase = true) -> t("Para Levar", "Takeaway")
        else -> t("Balcão", "Counter")
    }
    val roleLabel = when (item.canceladoPorPerfil?.lowercase()?.trim()) {
        "admin" -> "Admin"
        "gerente" -> t("Gerente", "Manager")
        "caixa" -> t("Caixa", "Till")
        "garcom" -> t("Garçom", "Waiter")
        "cheff" -> t("Cozinha", "Kitchen")
        "entregador" -> t("Entregador", "Courier")
        else -> item.canceladoPorPerfil?.takeIf { it.isNotBlank() }
    }
    val actorDisplay = when {
        !item.canceladoPorNome.isNullOrBlank() && !roleLabel.isNullOrBlank() ->
            "${item.canceladoPorNome} ($roleLabel)"
        !item.canceladoPorNome.isNullOrBlank() -> item.canceladoPorNome
        !roleLabel.isNullOrBlank() -> roleLabel
        else -> t("Não registrado", "Not recorded")
    }
    val actorMeta = buildString {
        append(t("Cancelado por: $actorDisplay", "Cancelled by: $actorDisplay"))
        if (!item.canceladoEm.isNullOrBlank()) {
            append(" • ${item.canceladoEm}")
        }
    }
    val reasonText = item.motivoCancelamento?.takeIf { it.isNotBlank() }
        ?: t("Não informado", "Not provided")

    Surface(
        color = RedAlert.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, RedAlert.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "#${item.numeroPedido} • $originLabel",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    if (item.isPerdaEvasao) {
                        Box(
                            modifier = Modifier
                                .background(RedAlert.copy(alpha = 0.25f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = t("PERDA / EVASÃO", "WALKOUT LOSS"),
                                color = Color(0xFFFF8A80),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = formatMoney(item.valorTotal),
                        color = RedAlert,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    if (item.horaPedido.isNotBlank()) {
                        Text(
                            text = item.horaPedido,
                            color = Color.Gray,
                            fontSize = 11.sp
                        )
                    }
                }
            }
            Text(
                text = actorMeta,
                color = Color.LightGray,
                fontSize = 12.sp
            )
            Text(
                text = t("Motivo: $reasonText", "Reason: $reasonText"),
                color = Color(0xFFFFCDD2),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ProductsTab(report: RelatorioCompletoApi) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionCard(title = t("Top Produtos Mais Vendidos", "Top Selling Products"), icon = Icons.Default.Star) {
                if (report.topProdutos.isEmpty()) {
                    EmptySectionHint(t("Nenhum item vendido no período.", "No items sold in this period."))
                } else {
                    val maxQty = report.topProdutos.maxOf { it.quantidade }.coerceAtLeast(1)
                    report.topProdutos.forEachIndexed { idx, prod ->
                        ProductRankRow(rank = idx + 1, prod = prod, maxQty = maxQty)
                        if (idx < report.topProdutos.lastIndex) Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }

        item {
            SectionCard(title = t("Receita por Categoria", "Revenue by Category"), icon = Icons.Default.Category) {
                if (report.porCategoria.isEmpty()) {
                    EmptySectionHint(t("Nenhuma categoria registrada no período.", "No categories recorded in this period."))
                } else {
                    report.porCategoria.forEachIndexed { idx, cat ->
                        CategoryBreakdownRow(cat = cat, index = idx)
                        if (idx < report.porCategoria.lastIndex) Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun StaffTab(equipe: RelatorioEquipeApi) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = AccentOrange.copy(alpha = 0.16f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Timer, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                t("Tempo Médio de Preparo na Cozinha", "Avg Kitchen Prep Time"),
                                color = Color.LightGray,
                                fontSize = 13.sp
                            )
                            Text(
                                t("Do pedido até ficar pronto", "From order placed to ready"),
                                color = Color.Gray,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Text(
                        text = equipe.tempoMedioPreparoMin?.let {
                            t("${it} min", "${it} min")
                        } ?: "--",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp
                    )
                }
            }
        }

        item {
            StaffSectionCard(
                title = t("Atendentes / Garçons", "Waiters / Servers"),
                icon = Icons.Default.Person,
                color = GreenOk,
                items = equipe.atendentes,
                unitLabel = t("pedidos", "orders"),
                emptyText = t("Sem registros de atendente no período.", "No waiter activity in this period.")
            )
        }

        item {
            StaffSectionCard(
                title = t("Cozinha / Chefs", "Kitchen / Chefs"),
                icon = Icons.Default.Restaurant,
                color = AmberWarn,
                items = equipe.cozinha,
                unitLabel = t("pedidos", "orders"),
                emptyText = t("Sem registros da cozinha no período.", "No kitchen activity in this period."),
                showAvgTime = true
            )
        }

        item {
            StaffSectionCard(
                title = t("Operadores do Caixa", "Till Operators"),
                icon = Icons.Default.PointOfSale,
                color = BlueInfo,
                items = equipe.caixaOperadores,
                unitLabel = t("cobranças", "payments"),
                emptyText = t("Sem cobranças registradas por operador no período.", "No till operator payments in this period.")
            )
        }

        item {
            StaffSectionCard(
                title = t("Entregadores", "Couriers"),
                icon = Icons.Default.DeliveryDining,
                color = AccentOrange,
                items = equipe.entregadores,
                unitLabel = t("entregas", "deliveries"),
                emptyText = t("Sem entregas registradas no período.", "No courier deliveries in this period."),
                showAvgTime = true
            )
        }
    }
}

@Composable
private fun OperationsTab(op: RelatorioOperacaoApi) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Delivery Card
        item {
            SectionCard(title = "Delivery", icon = Icons.Default.DeliveryDining) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniStatTile(t("Pedidos", "Orders"), op.deliveryTotalPedidos.toString(), AccentOrange, Modifier.weight(1f))
                    MiniStatTile(t("Receita", "Revenue"), formatMoney(op.deliveryReceita), GreenOk, Modifier.weight(1f))
                    MiniStatTile(t("Taxas Entrega", "Delivery Fees"), formatMoney(op.deliveryTaxaTotal), BlueInfo, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniStatTile(t("Entrega Própria", "Own Fleet"), op.deliveryProprioCount.toString(), TealAccent, Modifier.weight(1f))
                    MiniStatTile(t("Apps Externos", "External Apps"), op.deliveryAppsCount.toString(), AmberWarn, Modifier.weight(1f))
                    MiniStatTile(
                        t("Tempo Médio", "Avg Delivery"),
                        op.deliveryTempoMedioMin?.let { "${it} min" } ?: "--",
                        Color.LightGray,
                        Modifier.weight(1f)
                    )
                }
            }
        }

        // Reservations Card
        item {
            SectionCard(title = t("Reservas", "Reservations"), icon = Icons.Default.EventSeat) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniStatTile(t("Total", "Total"), op.reservasTotal.toString(), BlueInfo, Modifier.weight(1f))
                    MiniStatTile(t("Confirmadas", "Confirmed"), op.reservasConfirmadas.toString(), TealAccent, Modifier.weight(1f))
                    MiniStatTile(t("Concluídas", "Completed"), op.reservasConcluidas.toString(), GreenOk, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniStatTile(t("Canceladas", "Cancelled"), op.reservasCanceladas.toString(), AmberWarn, Modifier.weight(1f))
                    MiniStatTile(t("Não Compareceu", "No-Show"), op.reservasNoShow.toString(), RedAlert, Modifier.weight(1f))
                    MiniStatTile(t("Pessoas", "Total Guests"), op.reservasTotalPessoas.toString(), AccentOrange, Modifier.weight(1f))
                }
            }
        }

        // Customer Reviews Card
        item {
            SectionCard(title = t("Avaliações dos Clientes", "Customer Reviews"), icon = Icons.Default.Star) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (op.avaliacoesTotal > 0) "%.1f".format(op.avaliacoesMedia) else "--",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 32.sp
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Default.Star, contentDescription = null, tint = AmberWarn, modifier = Modifier.size(28.dp))
                        }
                        Text(
                            t(
                                "${op.avaliacoesTotal} avaliação(ões) no período",
                                "${op.avaliacoesTotal} review(s) in this period"
                            ),
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val maxCount = op.avaliacoesDistribuicao.values.maxOrNull()?.coerceAtLeast(1) ?: 1
                        for (star in 5 downTo 1) {
                            val count = op.avaliacoesDistribuicao[star] ?: 0
                            val fraction = count.toFloat() / maxCount.toFloat()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "$star★",
                                    color = AmberWarn,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(28.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(TrackBg)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(fraction)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(AmberWarn)
                                    )
                                }
                                Text(
                                    count.toString(),
                                    color = Color.LightGray,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(start = 8.dp).width(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportKpiCard(
    label: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    label,
                    color = Color.Gray,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                value,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                color = Color.LightGray.copy(alpha = 0.75f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun EmptySectionHint(text: String) {
    Text(text, color = Color.Gray, fontSize = 13.sp)
}

@Composable
private fun BreakdownBarRow(
    label: String,
    countText: String,
    valueText: String,
    percent: Double,
    color: Color
) {
    val fraction = (percent / 100.0).toFloat().coerceIn(0f, 1f)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$label  ·  $countText", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(
                "$valueText  (${String.format("%.1f", percent)}%)",
                color = Color.LightGray,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(TrackBg)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(color)
            )
        }
    }
}

@Composable
private fun ProductRankRow(rank: Int, prod: RelatorioProdutoApi, maxQty: Int) {
    val fraction = (prod.quantidade.toFloat() / maxQty.toFloat()).coerceIn(0f, 1f)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (rank <= 3) AccentOrange.copy(alpha = 0.25f) else TrackBg
                ) {
                    Text(
                        "#$rank",
                        color = if (rank <= 3) AccentOrange else Color.LightGray,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        prod.nome,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        prod.categoria.ifBlank { t("Sem categoria", "Uncategorised") },
                        color = Color.Gray,
                        fontSize = 11.sp
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatMoney(prod.receita), color = GreenOk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(t("${prod.quantidade} un.", "${prod.quantidade} sold"), color = Color.LightGray, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(TrackBg)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (rank <= 3) AccentOrange else BlueInfo)
            )
        }
    }
}

@Composable
private fun CategoryBreakdownRow(cat: RelatorioCategoriaApi, index: Int) {
    val palette = listOf(AccentOrange, BlueInfo, GreenOk, AmberWarn, TealAccent, ChartPalette.Coral)
    val label = cat.nome.ifBlank { t("Sem categoria", "Uncategorised") }
    BreakdownBarRow(
        label = label,
        countText = t("${cat.itensVendidos} itens", "${cat.itensVendidos} items"),
        valueText = formatMoney(cat.receita),
        percent = cat.percentual,
        color = palette[index % palette.size]
    )
}

@Composable
private fun StaffSectionCard(
    title: String,
    icon: ImageVector,
    color: Color,
    items: List<RelatorioStaffApi>,
    unitLabel: String,
    emptyText: String,
    showAvgTime: Boolean = false
) {
    SectionCard(title = title, icon = icon) {
        if (items.isEmpty()) {
            EmptySectionHint(emptyText)
        } else {
            items.forEachIndexed { idx, s ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = color.copy(alpha = 0.2f),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    s.nome.firstOrNull()?.uppercase() ?: "?",
                                    color = color,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(s.nome, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            val meta = buildString {
                                append("${s.quantidade} $unitLabel")
                                if (showAvgTime && s.tempoMedioMin != null) {
                                    append(" · ${s.tempoMedioMin} min")
                                }
                            }
                            Text(meta, color = Color.Gray, fontSize = 12.sp)
                        }
                    }
                    Text(
                        formatMoney(s.valorTotal),
                        color = color,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
                if (idx < items.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = Color(0xFF333333)
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniStatTile(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = Color(0xFF2B2B2B)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, color = Color.Gray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun methodColor(code: String, index: Int): Color = when (code.trim().lowercase()) {
    "pix" -> TealAccent
    "credito" -> ChartPalette.Cyan
    "debito" -> ChartPalette.Sky
    "dinheiro" -> ChartPalette.Emerald
    "voucher" -> ChartPalette.Amber
    else -> listOf(AccentOrange, ChartPalette.Cyan, ChartPalette.Emerald, AmberWarn)[index % 4]
}

