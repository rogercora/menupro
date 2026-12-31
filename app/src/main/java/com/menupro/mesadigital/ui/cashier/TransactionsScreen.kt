package com.menupro.mesadigital.ui.cashier

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.TransacaoApi
import com.menupro.mesadigital.printer.EscPosBuilder
import com.menupro.mesadigital.printer.EscPosDocument
import com.menupro.mesadigital.printer.PrintResult
import com.menupro.mesadigital.printer.PrinterConfig
import com.menupro.mesadigital.printer.ReceiptPaymentLine
import com.menupro.mesadigital.printer.ThermalPrinterManager
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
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
import androidx.compose.material.icons.automirrored.filled.ReceiptLong

data class TransactionsUiState(
    val isLoading: Boolean = false,
    val selectedPeriodo: String = "hoje",
    val selectedForma: String? = null,
    val searchQuery: String = "",
    val quantidade: Int = 0,
    val totalRecebido: Double = 0.0,
    val totalGorjetas: Double = 0.0,
    val transacoes: List<TransacaoApi> = emptyList(),
    val printerConfig: PrinterConfig = PrinterConfig(),
    val previewDocument: EscPosDocument? = null,
    val isPrinting: Boolean = false,
    val printStatusMessage: String? = null,
    val error: String? = null
)

@HiltViewModel
class TransactionsViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient,
    private val printerManager: ThermalPrinterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(TransactionsUiState())
    val uiState: StateFlow<TransactionsUiState> = _uiState.asStateFlow()

    init {
        loadTransactions()
        viewModelScope.launch {
            printerManager.preferences.configFlow.collect { cfg ->
                _uiState.value = _uiState.value.copy(printerConfig = cfg)
            }
        }
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                if (event.type in setOf("payment_registered", "day_closed")) {
                    loadTransactions()
                }
            }
        }
    }

    fun loadTransactions(
        periodo: String = _uiState.value.selectedPeriodo,
        forma: String? = _uiState.value.selectedForma,
        busca: String = _uiState.value.searchQuery
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                selectedPeriodo = periodo,
                selectedForma = forma,
                searchQuery = busca,
                error = null
            )

            val resp = apiClient.getTransactions(
                periodo = periodo,
                forma = forma,
                busca = busca.trim().takeIf { it.isNotBlank() }
            )

            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    quantidade = resp.data.quantidade,
                    totalRecebido = resp.data.totalRecebido,
                    totalGorjetas = resp.data.totalGorjetas,
                    transacoes = resp.data.transacoes
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao carregar transações", "Failed to load transactions")
                )
            }
        }
    }

    fun openReprintPreview(tx: TransacaoApi) {
        val tableLabel = when {
            tx.tipoPedido == "mesa" && tx.mesaNumero != null ->
                AppLocaleManager.t("MESA ${tx.mesaNumero}", "TABLE ${tx.mesaNumero}")
            tx.tipoPedido == "delivery" -> "DELIVERY"
            tx.tipoPedido == "para_levar" -> AppLocaleManager.t("PARA LEVAR", "TAKEAWAY")
            else -> tx.tipoPedido.uppercase()
        }
        val doc = EscPosBuilder.buildCashierReceipt(
            config = _uiState.value.printerConfig,
            orderNumber = tx.numeroPedido,
            tableLabel = tableLabel,
            customerName = tx.clienteNome ?: tx.nomePagador,
            orderTime = tx.dataHora,
            subtotal = tx.subtotalPedido,
            serviceFee = tx.taxaServicoPedido,
            discount = tx.descontoPedido,
            total = tx.totalPedido,
            paidAmount = tx.valorPago,
            remainingAmount = 0.0,
            tipTotal = tx.gorjetaIncluida,
            payments = listOf(
                ReceiptPaymentLine(
                    method = tx.forma,
                    payer = tx.nomePagador,
                    amount = tx.valorPago,
                    tip = tx.gorjetaIncluida
                )
            ),
            isReprint = true,
            operatorName = tx.operadorNome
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

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToCashier: (() -> Unit)? = null,
    viewModel: TransactionsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    val currencyFormat = remember(appLocale.idioma) { NumberFormat.getCurrencyInstance(appLocale.javaLocale) }
    val enabledMethods = remember(appLocale.metodosPagamento) {
        appLocale.metodosPagamento.map { it.trim().lowercase() }.toSet()
    }
    var searchInput by remember { mutableStateOf(uiState.searchQuery) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    val periodos = listOf(
        "hoje" to t("Hoje", "Today"),
        "7d" to t("7 dias", "7 days"),
        "30d" to t("30 dias", "30 days"),
        "mes_anterior" to t("Mês Anterior", "Last Month"),
        "todos" to t("Todos", "All Time")
    )

    val allFormas = listOf(
        Triple<String?, String?, String>(null, null, t("Todas", "All")),
        Triple("pix", "pix", AppLocaleManager.paymentMethodLabel("pix", appLocale.isEnglish)),
        Triple("cartao_credito", "credito", AppLocaleManager.paymentMethodLabel("credito", appLocale.isEnglish)),
        Triple("cartao_debito", "debito", AppLocaleManager.paymentMethodLabel("debito", appLocale.isEnglish)),
        Triple("dinheiro", "dinheiro", AppLocaleManager.paymentMethodLabel("dinheiro", appLocale.isEnglish)),
        Triple("voucher", "voucher", AppLocaleManager.paymentMethodLabel("voucher", appLocale.isEnglish))
    )
    val formas = allFormas.filter { (_, localeCode, _) ->
        localeCode == null || localeCode in enabledMethods
    }.map { (apiCode, _, label) -> apiCode to label }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Transações", "Transactions"), fontWeight = FontWeight.Bold)
                        Text(
                            t("Histórico de pagamentos e 2ª via", "Payment history & reprints"),
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    if (onNavigateToCashier != null) {
                        TextButton(onClick = onNavigateToCashier) {
                            Icon(Icons.Default.PointOfSale, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(t("Caixa", "Till"), color = Color(0xFF10B981), fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(onClick = { viewModel.loadTransactions(busca = searchInput) }) {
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Summary cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TxStatCard(t("Transações", "Transactions"), uiState.quantidade.toString(), Color(0xFF00BCD4), Modifier.weight(1f))
                TxStatCard(t("Total Recebido", "Total Received"), currencyFormat.format(uiState.totalRecebido), Color(0xFF4CAF50), Modifier.weight(1f))
                TxStatCard(t("Gorjetas", "Tips"), currencyFormat.format(uiState.totalGorjetas), Color(0xFFFFB74D), Modifier.weight(1f))
            }

            // Period chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                periodos.forEach { (key, label) ->
                    FilterChip(
                        selected = uiState.selectedPeriodo == key,
                        onClick = { viewModel.loadTransactions(periodo = key, busca = searchInput) },
                        label = { Text(label) }
                    )
                }
            }

            // Payment method chips + search
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1.3f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    formas.forEach { (key, label) ->
                        FilterChip(
                            selected = uiState.selectedForma == key,
                            onClick = { viewModel.loadTransactions(forma = key, busca = searchInput) },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = searchInput,
                    onValueChange = {
                        searchInput = it
                        viewModel.loadTransactions(busca = it)
                    },
                    placeholder = { Text(t("Buscar pedido, mesa ou cliente", "Search order, table or customer"), fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchInput.isNotEmpty()) {
                            IconButton(onClick = {
                                searchInput = ""
                                viewModel.loadTransactions(busca = "")
                            }) {
                                Icon(Icons.Default.Close, contentDescription = t("Limpar", "Clear"), modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            if (uiState.isLoading && uiState.transacoes.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color(0xFFFF6B35))
                }
            } else if (uiState.transacoes.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(56.dp))
                        Text(t("Nenhuma transação encontrada para este filtro.", "No transactions found for this filter."), color = Color.Gray)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(uiState.transacoes, key = { it.id }) { tx ->
                        TransactionCard(
                            tx = tx,
                            currencyFormat = currencyFormat,
                            onReprint = { viewModel.openReprintPreview(tx) }
                        )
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
            onPrint = { viewModel.executePrint() },
            onDismiss = { viewModel.dismissPreview() }
        )
    }
}

@Composable
private fun TxStatCard(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.15f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TransactionCard(
    tx: TransacaoApi,
    currencyFormat: NumberFormat,
    onReprint: () -> Unit
) {
    val appLocale = LocalAppLocale.current
    val (methodLabel, methodColor) = when (tx.forma) {
        "pix", "pix_online" -> AppLocaleManager.paymentMethodLabel("pix", appLocale.isEnglish) to Color(0xFF00BCD4)
        "cartao_credito" -> AppLocaleManager.paymentMethodLabel("credito", appLocale.isEnglish) to Color(0xFF2196F3)
        "cartao_debito" -> AppLocaleManager.paymentMethodLabel("debito", appLocale.isEnglish) to Color(0xFF0288D1)
        "dinheiro" -> AppLocaleManager.paymentMethodLabel("dinheiro", appLocale.isEnglish) to Color(0xFF4CAF50)
        "voucher" -> AppLocaleManager.paymentMethodLabel("voucher", appLocale.isEnglish) to Color(0xFFFF9800)
        else -> AppLocaleManager.paymentMethodLabel(tx.forma, appLocale.isEnglish) to Color.Gray
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        t("Pedido #${tx.numeroPedido}", "Order #${tx.numeroPedido}"),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Surface(
                        color = Color(0xFF4CAF50).copy(alpha = 0.2f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = when {
                                tx.tipoPedido == "mesa" && tx.mesaNumero != null -> t("Mesa ${tx.mesaNumero}", "Table ${tx.mesaNumero}")
                                tx.tipoPedido == "delivery" -> t("Delivery", "Delivery")
                                tx.tipoPedido == "para_levar" -> t("Para Levar", "Takeaway")
                                else -> tx.tipoPedido
                            },
                            color = Color(0xFF81C784),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        color = methodColor.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = methodLabel,
                            color = methodColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                val operatorPrefix = t("Caixa", "Till")
                Text(
                    buildString {
                        append(tx.dataHora)
                        val person = tx.nomePagador?.takeIf { it.isNotBlank() } ?: tx.clienteNome?.takeIf { it.isNotBlank() }
                        if (person != null) append(" • $person")
                        if (!tx.operadorNome.isNullOrBlank()) append(" • $operatorPrefix: ${tx.operadorNome}")
                    },
                    color = Color.LightGray,
                    fontSize = 12.sp
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    currencyFormat.format(tx.valorTotalCobrado),
                    color = Color(0xFF4CAF50),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
                if (tx.gorjetaIncluida > 0.0) {
                    Text(
                        t(
                            "Conta ${currencyFormat.format(tx.valorPago)} + Gorj. ${currencyFormat.format(tx.gorjetaIncluida)}",
                            "Bill ${currencyFormat.format(tx.valorPago)} + Tip ${currencyFormat.format(tx.gorjetaIncluida)}"
                        ),
                        color = Color(0xFFFFB74D),
                        fontSize = 10.sp
                    )
                }
            }

            OutlinedButton(
                onClick = onReprint,
                modifier = Modifier.height(42.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF6B35)),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF6B35))
            ) {
                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(t("2ª Via", "Reprint"), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

