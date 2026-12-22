package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.FuncionarioElegivelApi
import com.menupro.mesadigital.network.GorjetaDiaDetalheApi
import com.menupro.mesadigital.network.GorjetasRelatorioApi
import com.menupro.mesadigital.network.RateioItemBody
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.printer.EscPosBuilder
import com.menupro.mesadigital.printer.EscPosDocument
import com.menupro.mesadigital.printer.PrintResult
import com.menupro.mesadigital.printer.PrinterConfig
import com.menupro.mesadigital.printer.ThermalPrinterManager
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.currencySymbol
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.printer.PrintPreviewDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

data class TipsManagementUiState(
    val isLoading: Boolean = false,
    val selectedPeriodo: String = "30d",
    val relatorio: GorjetasRelatorioApi? = null,
    val distributingDay: GorjetaDiaDetalheApi? = null,
    val printerConfig: PrinterConfig = PrinterConfig(),
    val previewDocument: EscPosDocument? = null,
    val isPrinting: Boolean = false,
    val printStatusMessage: String? = null,
    val successMessage: String? = null,
    val error: String? = null
)

@HiltViewModel
class TipsManagementViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient,
    private val printerManager: ThermalPrinterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(TipsManagementUiState())
    val uiState: StateFlow<TipsManagementUiState> = _uiState.asStateFlow()

    init {
        loadReport("30d")
        viewModelScope.launch {
            printerManager.preferences.configFlow.collect { cfg ->
                _uiState.value = _uiState.value.copy(printerConfig = cfg)
            }
        }
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                if (event.type in setOf("payment_registered", "tips_updated")) {
                    loadReport()
                }
            }
        }
    }

    fun loadReport(periodo: String = _uiState.value.selectedPeriodo) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                selectedPeriodo = periodo,
                error = null
            )
            val resp = apiClient.getTipsReport(periodo)
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    relatorio = resp.data
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao carregar relatório de gorjetas", "Failed to load tips report")
                )
            }
        }
    }

    fun updateDefaultTip(percent: Int) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.updateDefaultTipPercent(percent)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    successMessage = resp.message ?: AppLocaleManager.t("Gorjeta padrão atualizada!", "Default tip updated!")
                )
                loadReport()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao atualizar configuração", "Failed to update setting")
                )
            }
        }
    }

    fun openDistributeDialog(day: GorjetaDiaDetalheApi) {
        _uiState.value = _uiState.value.copy(distributingDay = day)
    }

    fun closeDistributeDialog() {
        _uiState.value = _uiState.value.copy(distributingDay = null)
    }

    fun confirmDistribution(dataReferencia: String, participantes: List<RateioItemBody>) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.distributeTipsCustom(dataReferencia, participantes)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    distributingDay = null,
                    successMessage = resp.message ?: AppLocaleManager.t("Rateio salvo com sucesso!", "Tip split saved successfully!")
                )
                loadReport()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao salvar rateio", "Failed to save tip split")
                )
            }
        }
    }

    fun quickDistributeWithConfiguredTeam(dataReferencia: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.distributeTips(dataReferencia)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    successMessage = resp.message ?: AppLocaleManager.t("Gorjetas distribuídas para a equipe configurada!", "Tips distributed to the configured team!")
                )
                loadReport()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao distribuir gorjetas", "Failed to distribute tips")
                )
            }
        }
    }

    fun toggleEmployeeTipEligibility(usuarioId: String, receivesTips: Boolean) {
        val report = _uiState.value.relatorio ?: return
        val currentIds = report.funcionariosElegiveis
            .filter { it.recebeGorjeta }
            .map { it.id }
            .toMutableSet()
        if (receivesTips) currentIds.add(usuarioId) else currentIds.remove(usuarioId)

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.updateTipParticipants(currentIds.toList())
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    successMessage = resp.message ?: AppLocaleManager.t("Equipe de gorjetas atualizada!", "Tips team updated!")
                )
                loadReport()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao atualizar participante", "Failed to update participant")
                )
            }
        }
    }

    fun openReportPreview(periodLabel: String) {
        val r = _uiState.value.relatorio ?: return
        val doc = EscPosBuilder.buildTipsDistributionReport(
            config = _uiState.value.printerConfig,
            periodLabel = periodLabel,
            totalArrecadado = r.totalArrecadado,
            totalDistribuido = r.totalDistribuido,
            totalPendente = r.totalPendente,
            byEmployee = r.resumoPorFuncionario.map { it.nome to it.totalRecebido }
        )
        _uiState.value = _uiState.value.copy(
            previewDocument = doc,
            printStatusMessage = null
        )
    }

    fun executePrint() {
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

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(successMessage = null, error = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TipsManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: TipsManagementViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    val currencyFormat = remember(appLocale.idioma) { NumberFormat.getCurrencyInstance(appLocale.javaLocale) }
    var selectedTab by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.error, uiState.successMessage) {
        uiState.successMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    val periodos = listOf(
        "hoje" to t("Hoje", "Today"),
        "7d" to t("7 dias", "7 days"),
        "30d" to t("30 dias", "30 days"),
        "mes_anterior" to t("Mês Anterior", "Last Month"),
        "todos" to t("Todos", "All")
    )
    val currentPeriodLabel = periodos.firstOrNull { it.first == uiState.selectedPeriodo }?.second ?: t("Período", "Period")

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Gestão de Gorjetas", "Tips Management"), fontWeight = FontWeight.Bold)
                        Text(t("Rateio por funcionário, histórico e extrato", "Staff split, history and statement"), fontSize = 12.sp, color = Color.Gray)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    if (uiState.relatorio != null) {
                        IconButton(onClick = { viewModel.openReportPreview(currentPeriodLabel) }) {
                            Icon(Icons.Default.Print, contentDescription = t("Imprimir Relatório", "Print Report"), tint = Color(0xFFFF6B35))
                        }
                    }
                    IconButton(onClick = { viewModel.loadReport() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1A1A), Color(0xFF121212))))
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val r = uiState.relatorio

            // Period filter + default tip suggestion
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1.3f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    periodos.forEach { (key, label) ->
                        FilterChip(
                            selected = uiState.selectedPeriodo == key,
                            onClick = { viewModel.loadReport(key) },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.padding(start = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(t("Sugerida:", "Suggested:"), color = Color.Gray, fontSize = 11.sp)
                    listOf(0, 10, 12, 15).forEach { pct ->
                        FilterChip(
                            selected = r?.gorjetaPadraoSugerida == pct,
                            onClick = { viewModel.updateDefaultTip(pct) },
                            label = { Text("$pct%", fontSize = 11.sp) }
                        )
                    }
                }
            }

            // KPI row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TipKpiCard(t("Total Arrecadado", "Total Collected"), currencyFormat.format(r?.totalArrecadado ?: 0.0), Color(0xFF4CAF50), Modifier.weight(1f))
                TipKpiCard(t("Já Distribuído", "Distributed"), currencyFormat.format(r?.totalDistribuido ?: 0.0), Color(0xFF2196F3), Modifier.weight(1f))
                TipKpiCard(t("Pendente", "Pending"), currencyFormat.format(r?.totalPendente ?: 0.0), Color(0xFFFFA000), Modifier.weight(1f))
                TipKpiCard(
                    t("Recebem Gorjeta", "Eligible Staff"),
                    (r?.funcionariosElegiveis?.count { it.recebeGorjeta } ?: 0).toString(),
                    Color(0xFF9C27B0),
                    Modifier.weight(1f)
                )
            }

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.White.copy(alpha = 0.06f),
                contentColor = Color(0xFFFF6B35)
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text(t("Equipe & Ganhos", "Team & Earnings")) })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text(t("Por Dia", "By Day")) })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text(t("Entradas", "Entries")) })
            }

            if (uiState.isLoading && r == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color(0xFFFF6B35))
                }
            } else if (r != null) {
                when (selectedTab) {
                    0 -> {
                        if (r.funcionariosElegiveis.isEmpty()) {
                            EmptyTipsPlaceholder(t("Nenhum funcionário ativo cadastrado.", "No active staff registered."))
                        } else {
                            val earningsById = r.resumoPorFuncionario.associateBy { it.id }
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 16.dp)
                            ) {
                                item {
                                    Text(
                                        t(
                                            "Ative ou desative quem recebe gorjeta (configuração fixa sincronizada com Usuários).",
                                            "Toggle who receives tips (fixed setting synced with Users)."
                                        ),
                                        color = Color.LightGray,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(bottom = 2.dp)
                                    )
                                }
                                items(r.funcionariosElegiveis, key = { it.id }) { staff ->
                                    val earned = earningsById[staff.id]
                                    Card(
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (staff.recebeGorjeta) Color(0xFF4CAF50).copy(alpha = 0.12f)
                                            else Color.White.copy(alpha = 0.06f)
                                        ),
                                        border = if (staff.recebeGorjeta) {
                                            androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF4CAF50).copy(alpha = 0.45f))
                                        } else null,
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        Text(staff.nome, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                                        Surface(
                                                            color = Color.White.copy(alpha = 0.12f),
                                                            shape = RoundedCornerShape(4.dp)
                                                        ) {
                                                            Text(
                                                                tipRoleLabel(staff.perfil),
                                                                color = Color.LightGray,
                                                                fontSize = 10.sp,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                    val earnedText = if (earned != null) {
                                                        t(
                                                            "Já recebido: ${currencyFormat.format(earned.totalRecebido)} (${earned.diasParticipados} dia(s))",
                                                            "Received: ${currencyFormat.format(earned.totalRecebido)} (${earned.diasParticipados} day(s))"
                                                        )
                                                    } else {
                                                        t("Nenhum rateio distribuído no período", "No splits distributed in this period")
                                                    }
                                                    val pendingText = if (staff.valorPrevistoPendente > 0.0) {
                                                        t(
                                                            "  •  Previsto pendente: ${currencyFormat.format(staff.valorPrevistoPendente)}",
                                                            "  •  Est. pending: ${currencyFormat.format(staff.valorPrevistoPendente)}"
                                                        )
                                                    } else ""
                                                    Text(earnedText + pendingText, color = Color.LightGray, fontSize = 12.sp)
                                                }

                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(
                                                        if (staff.recebeGorjeta) t("Recebe", "Eligible") else t("Não recebe", "Excluded"),
                                                        color = if (staff.recebeGorjeta) Color(0xFF81C784) else Color.Gray,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Switch(
                                                        checked = staff.recebeGorjeta,
                                                        onCheckedChange = { checked ->
                                                            viewModel.toggleEmployeeTipEligibility(staff.id, checked)
                                                        },
                                                        enabled = !uiState.isLoading,
                                                        colors = SwitchDefaults.colors(
                                                            checkedThumbColor = Color.White,
                                                            checkedTrackColor = Color(0xFF4CAF50)
                                                        )
                                                    )
                                                }
                                            }
                                            if (earned != null && earned.detalhes.isNotEmpty()) {
                                                Row(
                                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    earned.detalhes.forEach { d ->
                                                        Surface(
                                                            color = Color.White.copy(alpha = 0.06f),
                                                            shape = RoundedCornerShape(6.dp)
                                                        ) {
                                                            Text(
                                                                "${d.dataReferencia}: ${currencyFormat.format(d.valor)}",
                                                                color = Color.LightGray,
                                                                fontSize = 11.sp,
                                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        if (r.dias.isEmpty()) {
                            EmptyTipsPlaceholder(t("Nenhuma gorjeta registrada neste período.", "No tips recorded in this period."))
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 16.dp)
                            ) {
                                items(r.dias, key = { it.id }) { dia ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(dia.dataReferencia, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = if (dia.distribuido) Color(0xFF4CAF50).copy(alpha = 0.25f)
                                                        else Color(0xFFFFA000).copy(alpha = 0.25f)
                                                    ) {
                                                        Text(
                                                            if (dia.distribuido) t("DISTRIBUÍDO", "DISTRIBUTED") else t("PENDENTE", "PENDING"),
                                                            color = if (dia.distribuido) Color(0xFF81C784) else Color(0xFFFFCC80),
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    currencyFormat.format(dia.valorTotalRecebido),
                                                    color = Color(0xFF4CAF50),
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 18.sp
                                                )
                                            }
                                            if (dia.participantes.isNotEmpty()) {
                                                Text(
                                                    dia.participantes.joinToString(" • ") { "${it.nome}: ${currencyFormat.format(it.valor)}" },
                                                    color = Color.LightGray,
                                                    fontSize = 12.sp
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    if (dia.distribuido) {
                                                        t(
                                                            "Distribuído em ${dia.horaDistribuicao.orEmpty()}",
                                                            "Distributed at ${dia.horaDistribuicao.orEmpty()}"
                                                        ) + (dia.distribuidoPorNome?.let { t(" por $it", " by $it") } ?: "")
                                                    } else {
                                                        t("Aguardando definição do rateio", "Awaiting split allocation")
                                                    },
                                                    color = Color.Gray,
                                                    fontSize = 11.sp
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    if (!dia.distribuido) {
                                                        TextButton(onClick = { viewModel.openDistributeDialog(dia) }) {
                                                            Text(t("Personalizar", "Customise"), color = Color.LightGray, fontSize = 12.sp)
                                                        }
                                                        Button(
                                                            onClick = { viewModel.quickDistributeWithConfiguredTeam(dia.dataReferencia) },
                                                            enabled = !uiState.isLoading,
                                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50)),
                                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                                        ) {
                                                            Text(t("Distribuir Agora", "Distribute Now"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                        }
                                                    } else {
                                                        Button(
                                                            onClick = { viewModel.openDistributeDialog(dia) },
                                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3)),
                                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                                        ) {
                                                            Text(t("Editar Rateio", "Edit Split"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    2 -> {
                        if (r.entradas.isEmpty()) {
                            EmptyTipsPlaceholder(t("Nenhum pagamento com gorjeta neste período.", "No tipped payments in this period."))
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 16.dp)
                            ) {
                                items(r.entradas, key = { it.pagamentoId }) { e ->
                                    val orderWord = t("Pedido", "Order")
                                    val tableWord = t("Mesa", "Table")
                                    val methodLabel = AppLocaleManager.paymentMethodLabel(e.forma, appLocale.isEnglish)
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column {
                                                Text(
                                                    buildString {
                                                        append("$orderWord #${e.numeroPedido}")
                                                        e.mesaNumero?.let { append(" • $tableWord $it") }
                                                        append(" • ${methodLabel.uppercase()}")
                                                    },
                                                    color = Color.White,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 14.sp
                                                )
                                                Text(
                                                    "${e.dataHora}" + (e.clienteNome?.let { " • $it" } ?: ""),
                                                    color = Color.Gray,
                                                    fontSize = 11.sp
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    "+ ${currencyFormat.format(e.valorGorjeta)}",
                                                    color = Color(0xFF4CAF50),
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 16.sp
                                                )
                                                Text(
                                                    t("Total ${currencyFormat.format(e.valorTotalCobrado)}", "Total ${currencyFormat.format(e.valorTotalCobrado)}"),
                                                    color = Color.Gray,
                                                    fontSize = 10.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    uiState.distributingDay?.let { day ->
        val eligible = uiState.relatorio?.funcionariosElegiveis.orEmpty()
        DistributeTipsDialog(
            day = day,
            eligibleStaff = eligible,
            currencyFormat = currencyFormat,
            isLoading = uiState.isLoading,
            onDismiss = { if (!uiState.isLoading) viewModel.closeDistributeDialog() },
            onConfirm = { participantes ->
                viewModel.confirmDistribution(day.dataReferencia, participantes)
            }
        )
    }

    uiState.previewDocument?.let { doc ->
        PrintPreviewDialog(
            document = doc,
            config = uiState.printerConfig,
            isPrinting = uiState.isPrinting,
            statusMessage = uiState.printStatusMessage,
            onPrint = { viewModel.executePrint() },
            onDismiss = { viewModel.dismissPreview() }
        )
    }
}

@Composable
private fun DistributeTipsDialog(
    day: GorjetaDiaDetalheApi,
    eligibleStaff: List<FuncionarioElegivelApi>,
    currencyFormat: NumberFormat,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<RateioItemBody>) -> Unit
) {
    val initialSelected = remember(day.id) {
        if (day.participantes.isNotEmpty()) {
            day.participantes.map { it.id }.toSet()
        } else {
            eligibleStaff.filter { it.recebeGorjeta }.map { it.id }.toSet()
        }
    }
    var selectedIds by remember(day.id) { mutableStateOf(initialSelected) }
    var manualMode by remember(day.id) { mutableStateOf(false) }
    val manualValues = remember(day.id) {
        mutableStateMapOf<String, String>().apply {
            day.participantes.forEach { p ->
                put(p.id, String.format(Locale.US, "%.2f", p.valor))
            }
        }
    }

    val selectedCount = selectedIds.size
    val equalShare = if (selectedCount > 0) day.valorTotalRecebido / selectedCount else 0.0
    val manualSum = selectedIds.sumOf { id ->
        manualValues[id]?.replace(',', '.')?.toDoubleOrNull() ?: 0.0
    }
    val manualValid = !manualMode || (selectedCount > 0 && abs(manualSum - day.valorTotalRecebido) <= 0.05)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(t("Rateio de Gorjetas • ${day.dataReferencia}", "Tip Split • ${day.dataReferencia}"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    t("Total do dia: ${currencyFormat.format(day.valorTotalRecebido)}", "Day total: ${currencyFormat.format(day.valorTotalRecebido)}"),
                    color = Color(0xFF4CAF50),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !manualMode,
                        onClick = { manualMode = false },
                        label = { Text(t("Divisão Igual", "Equal Split")) }
                    )
                    FilterChip(
                        selected = manualMode,
                        onClick = {
                            manualMode = true
                            selectedIds.forEach { id ->
                                if (manualValues[id].isNullOrBlank()) {
                                    manualValues[id] = String.format(Locale.US, "%.2f", equalShare)
                                }
                            }
                        },
                        label = { Text(t("Valores Manuais", "Manual Amounts")) }
                    )
                }

                Text(t("Selecione quem trabalhou / recebe neste dia:", "Select who worked / receives tips on this day:"), color = Color.LightGray, fontSize = 12.sp)

                eligibleStaff.forEach { emp ->
                    val checked = emp.id in selectedIds
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedIds = if (isChecked) selectedIds + emp.id else selectedIds - emp.id
                                    if (isChecked && manualValues[emp.id].isNullOrBlank()) {
                                        manualValues[emp.id] = "0.00"
                                    }
                                }
                            )
                            Column {
                                Text(emp.nome, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(tipRoleLabel(emp.perfil), color = Color.Gray, fontSize = 11.sp)
                            }
                        }
                        if (checked) {
                            if (manualMode) {
                                OutlinedTextField(
                                    value = manualValues[emp.id].orEmpty(),
                                    onValueChange = { manualValues[emp.id] = it },
                                    singleLine = true,
                                    label = { Text(currencySymbol(), fontSize = 10.sp) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.width(108.dp)
                                )
                            } else {
                                Text(
                                    currencyFormat.format(equalShare),
                                    color = Color(0xFF4CAF50),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                if (manualMode && selectedCount > 0) {
                    Text(
                        t(
                            "Soma informada: ${currencyFormat.format(manualSum)} / ${currencyFormat.format(day.valorTotalRecebido)}",
                            "Entered total: ${currencyFormat.format(manualSum)} / ${currencyFormat.format(day.valorTotalRecebido)}"
                        ),
                        color = if (manualValid) Color(0xFF81C784) else Color(0xFFFF5252),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val items = selectedIds.map { id ->
                        RateioItemBody(
                            usuarioId = id,
                            valor = if (manualMode) {
                                manualValues[id]?.replace(',', '.')?.toDoubleOrNull() ?: 0.0
                            } else null
                        )
                    }
                    onConfirm(items)
                },
                enabled = selectedCount > 0 && manualValid && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
            ) {
                Text(t("Salvar Rateio", "Save Split"), color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isLoading) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

@Composable
private fun TipKpiCard(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.15f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EmptyTipsPlaceholder(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.VolunteerActivism, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(52.dp))
            Text(text, color = Color.Gray)
        }
    }
}

@Composable
private fun tipRoleLabel(perfil: String): String = when (perfil) {
    "admin" -> t("Admin", "Admin")
    "gerente" -> t("Gerente", "Manager")
    "cheff" -> t("Cozinha", "Kitchen")
    "garcom" -> t("Garçom", "Waiter")
    "caixa" -> t("Caixa", "Till")
    "entregador" -> t("Entregador", "Courier")
    "cliente_mesa" -> t("Mesa", "Table")
    else -> perfil
}

