package com.menupro.mesadigital.ui.delivery

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.data.model.ProductVariation
import com.menupro.mesadigital.data.model.SelectedVariation
import com.menupro.mesadigital.data.model.VariationOption
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CategoriaApi
import com.menupro.mesadigital.network.ClienteDeliveryApi
import com.menupro.mesadigital.network.CriarDeliveryPedidoBody
import com.menupro.mesadigital.network.DeliveryItemRequestBody
import com.menupro.mesadigital.network.DeliveryRotaApi
import com.menupro.mesadigital.network.EnderecoEstruturadoBody
import com.menupro.mesadigital.network.EntregadorApi
import com.menupro.mesadigital.network.ProdutoApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.SalvarEntregadorBody
import com.menupro.mesadigital.network.UserApi
import com.menupro.mesadigital.network.VariacaoRequest
import com.menupro.mesadigital.printer.EscPosBuilder
import com.menupro.mesadigital.printer.EscPosDocument
import com.menupro.mesadigital.printer.PrintResult
import com.menupro.mesadigital.printer.PrinterConfig
import com.menupro.mesadigital.printer.ThermalPrinterManager
import com.menupro.mesadigital.printer.TicketItemLine
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.currencySymbol
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.mesa.ProductCustomizationDialog
import com.menupro.mesadigital.ui.printer.PrintPreviewDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.Normalizer
import java.text.NumberFormat
import javax.inject.Inject

data class DeliveryUiState(
    val isLoading: Boolean = false,
    val selectedFiltro: String = "ativas",
    val rotas: List<DeliveryRotaApi> = emptyList(),
    val entregadores: List<EntregadorApi> = emptyList(),
    val usuariosEntregadores: List<UserApi> = emptyList(),
    val categorias: List<CategoriaApi> = emptyList(),
    val produtos: List<ProdutoApi> = emptyList(),
    val customerSuggestions: List<ClienteDeliveryApi> = emptyList(),
    val isSearchingCustomer: Boolean = false,
    val showNewOrderDialog: Boolean = false,
    val showCourierDialog: Boolean = false,
    val editingCourier: EntregadorApi? = null,
    val dispatchingRota: DeliveryRotaApi? = null,
    val batchDispatchRotas: List<DeliveryRotaApi> = emptyList(),
    val completingRota: DeliveryRotaApi? = null,
    val printerConfig: PrinterConfig = PrinterConfig(),
    val previewDocument: EscPosDocument? = null,
    val isPrinting: Boolean = false,
    val printStatusMessage: String? = null,
    val successMessage: String? = null,
    val error: String? = null
)

@HiltViewModel
class DeliveryViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient,
    private val printerManager: ThermalPrinterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(DeliveryUiState())
    val uiState: StateFlow<DeliveryUiState> = _uiState.asStateFlow()
    private var customerSearchJob: Job? = null

    init {
        loadAll()
        viewModelScope.launch {
            printerManager.preferences.configFlow.collect { cfg ->
                _uiState.value = _uiState.value.copy(printerConfig = cfg)
            }
        }
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                when (event.type) {
                    "delivery_ready_for_pickup" -> {
                        val num = event.payload["numeroPedido"]
                        val msg = if (!num.isNullOrBlank()) {
                            AppLocaleManager.t(
                                "Pedido #$num pronto na Cozinha! Liberado para retirada/despacho.",
                                "Order #$num is ready in the Kitchen! Ready for pickup/dispatch."
                            )
                        } else {
                            AppLocaleManager.t(
                                "Pedido Delivery pronto na Cozinha! Liberado para retirada/despacho.",
                                "Delivery order is ready in the Kitchen! Ready for pickup/dispatch."
                            )
                        }
                        _uiState.value = _uiState.value.copy(successMessage = msg)
                        loadAll()
                    }
                    "delivery_settlement_pending" -> {
                        val num = event.payload["numeroPedido"]
                        val msg = if (!num.isNullOrBlank()) {
                            AppLocaleManager.t(
                                "Pedido #$num entregue! Aguardando acerto no Caixa.",
                                "Order #$num delivered! Pending Till settlement."
                            )
                        } else {
                            AppLocaleManager.t(
                                "Entrega concluída pelo entregador! Aguardando acerto no Caixa.",
                                "Delivery completed by courier! Pending Till settlement."
                            )
                        }
                        _uiState.value = _uiState.value.copy(successMessage = msg)
                        loadAll()
                    }
                    "delivery_updated", "delivery_assigned", "order_created", "order_status_updated", "payment_registered" -> {
                        loadAll()
                    }
                }
            }
        }
    }

    fun loadAll(filtro: String = _uiState.value.selectedFiltro) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, selectedFiltro = filtro, error = null)
            var rData: com.menupro.mesadigital.network.ApiResponse<List<DeliveryRotaApi>>? = null
            var cData: com.menupro.mesadigital.network.ApiResponse<List<EntregadorApi>>? = null
            var kData: com.menupro.mesadigital.network.ApiResponse<List<CategoriaApi>>? = null
            var pData: com.menupro.mesadigital.network.ApiResponse<List<ProdutoApi>>? = null
            var uData: com.menupro.mesadigital.network.ApiResponse<List<UserApi>>? = null
            coroutineScope {
                val r = async { apiClient.getDeliveryRoutes(filtro) }
                val c = async { apiClient.getCouriers() }
                val k = async { apiClient.getCategories() }
                val p = async { apiClient.getProducts() }
                val u = async { runCatching { apiClient.getUsers() }.getOrNull() }
                rData = r.await()
                cData = c.await()
                kData = k.await()
                pData = p.await()
                uData = u.await()
            }
            val uList = uData?.data.orEmpty()
                .filter { it.ativo && it.perfil == "entregador" }

            val sortedCats = kData?.data.orEmpty()
                .filter { it.ativa }
                .sortedWith(compareBy<CategoriaApi> { it.ordemExibicao }.thenBy { it.nome.lowercase() })
            val catOrderMap = sortedCats.mapIndexed { idx, cat -> cat.id to idx }.toMap()
            val sortedProds = pData?.data.orEmpty()
                .filter { it.disponivel }
                .sortedWith(
                    compareBy<ProdutoApi> { catOrderMap[it.categoriaId] ?: Int.MAX_VALUE }
                        .thenByDescending { it.destaque }
                        .thenBy { it.nome.lowercase() }
                )

            _uiState.value = _uiState.value.copy(
                isLoading = false,
                rotas = rData?.data.orEmpty(),
                entregadores = cData?.data.orEmpty(),
                usuariosEntregadores = uList,
                categorias = sortedCats,
                produtos = sortedProds,
                error = if (rData?.success == false) rData?.error else null
            )
        }
    }

    fun searchCustomers(query: String) {
        customerSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 3) {
            _uiState.value = _uiState.value.copy(customerSuggestions = emptyList(), isSearchingCustomer = false)
            return
        }
        customerSearchJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSearchingCustomer = true)
            delay(250)
            val resp = apiClient.searchDeliveryCustomers(trimmed)
            _uiState.value = _uiState.value.copy(
                customerSuggestions = if (resp.success) resp.data.orEmpty() else emptyList(),
                isSearchingCustomer = false
            )
        }
    }

    fun clearCustomerSuggestions() {
        customerSearchJob?.cancel()
        _uiState.value = _uiState.value.copy(customerSuggestions = emptyList(), isSearchingCustomer = false)
    }

    fun createDeliveryOrder(body: CriarDeliveryPedidoBody) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.createDeliveryOrder(body)
            if (resp.success) {
                clearCustomerSuggestions()
                _uiState.value = _uiState.value.copy(
                    showNewOrderDialog = false,
                    successMessage = resp.message ?: AppLocaleManager.t("Pedido Delivery criado!", "Delivery order created!")
                )
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao criar delivery", "Failed to create delivery order")
                )
            }
        }
    }

    fun saveCourier(editingId: String?, body: SalvarEntregadorBody) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = if (editingId == null) apiClient.createCourier(body) else apiClient.updateCourier(editingId, body)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    showCourierDialog = false,
                    editingCourier = null,
                    successMessage = resp.message ?: AppLocaleManager.t("Entregador salvo!", "Courier saved!")
                )
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao salvar entregador", "Failed to save courier")
                )
            }
        }
    }

    fun toggleCourierAvailability(id: String, available: Boolean) {
        viewModelScope.launch {
            val resp = apiClient.toggleCourierAvailability(id, available)
            if (resp.success) loadAll()
            else _uiState.value = _uiState.value.copy(error = resp.error ?: AppLocaleManager.t("Erro ao atualizar", "Failed to update"))
        }
    }

    fun dispatch(rotaId: String, entregadorId: String?) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.dispatchDeliveryRoute(rotaId, entregadorId)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    dispatchingRota = null,
                    successMessage = resp.message ?: AppLocaleManager.t("Despachado!", "Dispatched!")
                )
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao despachar", "Failed to dispatch")
                )
            }
        }
    }

    fun dispatchBatch(rotaIds: List<String>, entregadorId: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.dispatchDeliveryBatch(rotaIds, entregadorId)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    batchDispatchRotas = emptyList(),
                    successMessage = resp.message ?: AppLocaleManager.t("Lote despachado!", "Batch dispatched!")
                )
                onSuccess()
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao despachar lote", "Failed to dispatch batch")
                )
            }
        }
    }

    fun complete(rotaId: String, confirmarPagamento: Boolean, formaReal: String?, gorjeta: Double) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.completeDeliveryRoute(rotaId, confirmarPagamento, formaReal, gorjeta)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    completingRota = null,
                    successMessage = resp.message ?: AppLocaleManager.t("Entrega concluída!", "Delivery completed!")
                )
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao concluir entrega", "Failed to complete delivery")
                )
            }
        }
    }

    fun cancel(rotaId: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.cancelDeliveryRoute(rotaId)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    successMessage = resp.message ?: AppLocaleManager.t("Cancelado!", "Cancelled!")
                )
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao cancelar", "Failed to cancel")
                )
            }
        }
    }

    fun openCourierLabelPreview(rota: DeliveryRotaApi) {
        val isEnglish = AppLocaleManager.current.isEnglish
        val doc = EscPosBuilder.buildDeliveryCourierTicket(
            config = _uiState.value.printerConfig,
            orderNumber = rota.numeroPedido,
            originLabel = deliveryOriginLabel(rota.origem, isEnglish),
            customerName = rota.clienteNome,
            customerPhone = rota.clienteTelefone,
            address = rota.enderecoEntrega,
            courierName = rota.entregadorNome ?: if (rota.entregaExterna) AppLocaleManager.t("Entregador do App", "App Courier") else null,
            items = rota.itens.map {
                TicketItemLine(
                    quantity = it.quantidade,
                    name = it.nomeProduto,
                    variations = it.variacoes.map { v -> "${v.nomeVariacao}: ${v.nomeOpcao}" },
                    notes = it.observacao
                )
            },
            subtotal = rota.subtotal,
            deliveryFee = rota.taxaEntrega,
            total = rota.total,
            paymentInstruction = formatDeliveryPaymentInstruction(rota, isEnglish) { AppLocaleManager.formatCurrency(it) },
            notes = rota.observacoes
        )
        _uiState.value = _uiState.value.copy(previewDocument = doc, printStatusMessage = null)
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

    fun setShowNewOrderDialog(show: Boolean) {
        if (!show) clearCustomerSuggestions()
        _uiState.value = _uiState.value.copy(showNewOrderDialog = show)
    }
    fun openCourierDialog(courier: EntregadorApi? = null) { _uiState.value = _uiState.value.copy(showCourierDialog = true, editingCourier = courier) }
    fun closeCourierDialog() { _uiState.value = _uiState.value.copy(showCourierDialog = false, editingCourier = null) }
    fun openDispatchDialog(rota: DeliveryRotaApi) { _uiState.value = _uiState.value.copy(dispatchingRota = rota) }
    fun closeDispatchDialog() { _uiState.value = _uiState.value.copy(dispatchingRota = null) }
    fun openBatchDispatchDialog(rotas: List<DeliveryRotaApi>) { _uiState.value = _uiState.value.copy(batchDispatchRotas = rotas) }
    fun closeBatchDispatchDialog() { _uiState.value = _uiState.value.copy(batchDispatchRotas = emptyList()) }
    fun openCompleteDialog(rota: DeliveryRotaApi) { _uiState.value = _uiState.value.copy(completingRota = rota) }
    fun closeCompleteDialog() { _uiState.value = _uiState.value.copy(completingRota = null) }
    fun dismissPreview() { _uiState.value = _uiState.value.copy(previewDocument = null, printStatusMessage = null) }
    fun clearMessages() { _uiState.value = _uiState.value.copy(successMessage = null, error = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeliveryScreen(
    onNavigateBack: () -> Unit,
    onNavigateToCashier: (() -> Unit)? = null,
    viewModel: DeliveryViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val hasPixEnabled = remember(appLocale.metodosPagamento) {
        appLocale.metodosPagamento.any { it.equals("pix", ignoreCase = true) }
    }
    val currencyFormat = remember(appLocale.idioma) { NumberFormat.getCurrencyInstance(appLocale.javaLocale) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedBatchIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.rotas) {
        val validReadyIds = uiState.rotas
            .filter { it.statusRota == "aguardando" && it.statusPedido == "pronto" && !it.entregaExterna }
            .map { it.id }
            .toSet()
        selectedBatchIds = selectedBatchIds.intersect(validReadyIds)
    }

    LaunchedEffect(uiState.error, uiState.successMessage) {
        uiState.successMessage?.let { snackbarHostState.showSnackbar(it); viewModel.clearMessages() }
        uiState.error?.let { snackbarHostState.showSnackbar(it); viewModel.clearMessages() }
    }

    if (uiState.showNewOrderDialog) {
        NewDeliveryOrderFullScreen(
            categorias = uiState.categorias,
            produtos = uiState.produtos,
            customerSuggestions = uiState.customerSuggestions,
            isSearchingCustomer = uiState.isSearchingCustomer,
            currencyFormat = currencyFormat,
            isLoading = uiState.isLoading,
            snackbarHostState = snackbarHostState,
            onSearchCustomer = { viewModel.searchCustomers(it) },
            onClearSuggestions = { viewModel.clearCustomerSuggestions() },
            onDismiss = { if (!uiState.isLoading) viewModel.setShowNewOrderDialog(false) },
            onConfirm = { viewModel.createDeliveryOrder(it) }
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Delivery & Entregadores", "Delivery & Couriers"), fontWeight = FontWeight.Bold)
                        Text(
                            if (hasPixEnabled) {
                                t("Pagamento na entrega, maquininha, PIX e apps", "Pay on delivery, card machine, PIX and apps")
                            } else {
                                t("Pagamento na entrega, maquininha e apps", "Pay on delivery, card machine and apps")
                            },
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
                    IconButton(onClick = { viewModel.loadAll() }) {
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
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (selectedTab == 0) viewModel.setShowNewOrderDialog(true) else viewModel.openCourierDialog(null) },
                containerColor = Color(0xFFFF6B35),
                contentColor = Color.White,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(if (selectedTab == 0) t("Novo Delivery", "New Delivery") else t("Novo Entregador", "New Courier"), fontWeight = FontWeight.Bold) }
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
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.White.copy(alpha = 0.06f),
                contentColor = Color(0xFFFF6B35)
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text(t("Entregas (${uiState.rotas.size})", "Deliveries (${uiState.rotas.size})")) })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text(t("Entregadores (${uiState.entregadores.size})", "Couriers (${uiState.entregadores.size})")) })
            }

            if (selectedTab == 0) {
                var selectedCourierFilter by remember { mutableStateOf<String?>(null) }
                val filtros = listOf(
                    "ativas" to t("Ativas", "Active"),
                    "prontos" to t("Prontos", "Ready"),
                    "aguardando" to t("Aguardando", "Waiting"),
                    "saiu_para_entrega" to t("Em Entrega", "Out for Delivery"),
                    "acerto_pendente" to t("Acerto Caixa", "Till Settlement"),
                    "concluida" to t("Concluídas", "Completed"),
                    "todas" to t("Todas", "All")
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    filtros.forEach { (key, label) ->
                        FilterChip(
                            selected = uiState.selectedFiltro == key,
                            onClick = { viewModel.loadAll(key) },
                            label = { Text(label) }
                        )
                    }
                }

                // Courier filter row to track orders per courier easily
                val hasExternal = uiState.rotas.any { it.entregaExterna }
                val courierChips = uiState.entregadores.filter { c -> c.ativo || uiState.rotas.any { it.entregadorId == c.id } }
                if (courierChips.isNotEmpty() || hasExternal) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedCourierFilter == null,
                            onClick = { selectedCourierFilter = null },
                            label = { Text(t("Todos Entregadores (${uiState.rotas.size})", "All Couriers (${uiState.rotas.size})"), fontSize = 11.sp) }
                        )
                        if (hasExternal) {
                            val extCount = uiState.rotas.count { it.entregaExterna }
                            FilterChip(
                                selected = selectedCourierFilter == "EXTERNO",
                                onClick = { selectedCourierFilter = "EXTERNO" },
                                label = { Text(t("App Externo ($extCount)", "External App ($extCount)"), fontSize = 11.sp) }
                            )
                        }
                        courierChips.forEach { c ->
                            val cnt = uiState.rotas.count { it.entregadorId == c.id }
                            FilterChip(
                                selected = selectedCourierFilter == c.id,
                                onClick = { selectedCourierFilter = c.id },
                                label = { Text("${c.nome} ($cnt)", fontSize = 11.sp) }
                            )
                        }
                    }
                }

                val displayedRotas = remember(uiState.rotas, selectedCourierFilter) {
                    when (selectedCourierFilter) {
                        null -> uiState.rotas
                        "EXTERNO" -> uiState.rotas.filter { it.entregaExterna }
                        else -> uiState.rotas.filter { it.entregadorId == selectedCourierFilter }
                    }
                }

                if (selectedBatchIds.isNotEmpty()) {
                    Surface(
                        color = Color(0xFF1565C0).copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, Color(0xFF42A5F5)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Layers, contentDescription = null, tint = Color(0xFF90CAF9), modifier = Modifier.size(18.dp))
                                Text(
                                    t(
                                        "${selectedBatchIds.size} pedido(s) pronto(s) selecionado(s)",
                                        "${selectedBatchIds.size} ready order(s) selected"
                                    ),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { selectedBatchIds = emptySet() }) {
                                    Text(t("Limpar", "Clear"), color = Color.LightGray, fontSize = 12.sp)
                                }
                                Button(
                                    onClick = {
                                        val selected = uiState.rotas.filter { it.id in selectedBatchIds }
                                        if (selected.isNotEmpty()) viewModel.openBatchDispatchDialog(selected)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3))
                                ) {
                                    Icon(Icons.Default.TwoWheeler, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                                    Spacer(Modifier.width(6.dp))
                                    Text(t("Despachar Juntos", "Dispatch Together"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                if (displayedRotas.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.DeliveryDining, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(56.dp))
                            Text(t("Nenhuma entrega neste filtro.", "No deliveries match this filter."), color = Color.Gray)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 84.dp)
                    ) {
                        items(displayedRotas, key = { it.id }) { rota ->
                            val canBatchSelect = rota.statusRota == "aguardando" && rota.statusPedido == "pronto" && !rota.entregaExterna
                            DeliveryRouteCard(
                                rota = rota,
                                currencyFormat = currencyFormat,
                                batchSelectable = canBatchSelect,
                                batchSelected = rota.id in selectedBatchIds,
                                onToggleBatchSelect = {
                                    selectedBatchIds = if (rota.id in selectedBatchIds) {
                                        selectedBatchIds - rota.id
                                    } else {
                                        selectedBatchIds + rota.id
                                    }
                                },
                                onPrintLabel = { viewModel.openCourierLabelPreview(rota) },
                                onDispatch = {
                                    if (!rota.entregaExterna && selectedBatchIds.isNotEmpty()) {
                                        val combinedIds = selectedBatchIds + rota.id
                                        val selected = uiState.rotas.filter { it.id in combinedIds }
                                        if (selected.size > 1) {
                                            viewModel.openBatchDispatchDialog(selected)
                                        } else {
                                            viewModel.openDispatchDialog(rota)
                                        }
                                    } else {
                                        viewModel.openDispatchDialog(rota)
                                    }
                                },
                                onComplete = { viewModel.openCompleteDialog(rota) },
                                onCancel = { viewModel.cancel(rota.id) }
                            )
                        }
                    }
                }
            } else {
                if (uiState.entregadores.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(t("Nenhum entregador cadastrado.", "No couriers registered."), color = Color.Gray)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 84.dp)
                    ) {
                        items(uiState.entregadores, key = { it.id }) { courier ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        val (badgeLabel, badgeColor) = when {
                                            !courier.ativo -> t("INATIVO", "INACTIVE") to Color.Gray
                                            courier.acertosPendentes > 0 -> t(
                                                "ACERTO PENDENTE (${courier.acertosPendentes})",
                                                "TILL SETTLEMENT (${courier.acertosPendentes})"
                                            ) to Color(0xFFFF9800)
                                            courier.entregasAtivas > 0 -> t(
                                                "EM ROTA (${courier.entregasAtivas}/${courier.maxPedidosSimultaneos})",
                                                "ON ROUTE (${courier.entregasAtivas}/${courier.maxPedidosSimultaneos})"
                                            ) to Color(0xFF29B6F6)
                                            courier.posicaoFila != null -> t(
                                                "#${courier.posicaoFila} DA FILA • ${courier.minutosNaFila ?: 0} min",
                                                "#${courier.posicaoFila} IN QUEUE • ${courier.minutosNaFila ?: 0} min"
                                            ) to Color(0xFF4CAF50)
                                            else -> t("EM PAUSA", "PAUSED") to Color(0xFF9E9E9E)
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(courier.nome, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                            Surface(
                                                color = badgeColor.copy(alpha = 0.2f),
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    badgeLabel,
                                                    color = badgeColor,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            buildString {
                                                append("Tel: ${courier.telefone}")
                                                if (!courier.tipoVeiculo.isNullOrBlank()) append(" • ${vehicleTypeLabel(courier.tipoVeiculo, isEnglish)}")
                                                if (!courier.placaVeiculo.isNullOrBlank()) append(" (${courier.placaVeiculo})")
                                                append(if (isEnglish) " • Max: ${courier.maxPedidosSimultaneos}/run" else " • Máx: ${courier.maxPedidosSimultaneos}/saída")
                                            },
                                            color = Color.LightGray,
                                            fontSize = 12.sp
                                        )
                                        if (!courier.pixChave.isNullOrBlank() && (hasPixEnabled || !isEnglish)) {
                                            Text("PIX: ${courier.pixChave}", color = Color(0xFF00BCD4), fontSize = 11.sp)
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Switch(
                                            checked = courier.disponivel && courier.entregasAtivas == 0 && courier.acertosPendentes == 0,
                                            enabled = courier.ativo && courier.entregasAtivas == 0 && courier.acertosPendentes == 0,
                                            onCheckedChange = { viewModel.toggleCourierAvailability(courier.id, it) }
                                        )
                                        IconButton(onClick = { viewModel.openCourierDialog(courier) }) {
                                            Icon(Icons.Default.Edit, contentDescription = t("Editar", "Edit"), tint = Color(0xFFFF6B35))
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

    if (uiState.showCourierDialog) {
        CourierFormDialog(
            editing = uiState.editingCourier,
            availableUsers = uiState.usuariosEntregadores,
            isLoading = uiState.isLoading,
            onDismiss = { if (!uiState.isLoading) viewModel.closeCourierDialog() },
            onConfirm = { viewModel.saveCourier(uiState.editingCourier?.id, it) }
        )
    }

    val allReadyOwnRotas = remember(uiState.rotas) {
        uiState.rotas.filter { it.statusRota == "aguardando" && it.statusPedido == "pronto" && !it.entregaExterna }
    }

    uiState.dispatchingRota?.let { rota ->
        DispatchDeliveryDialog(
            initialRotas = listOf(rota),
            allReadyOwnRotas = allReadyOwnRotas,
            couriers = uiState.entregadores.filter { it.ativo },
            onDismiss = { viewModel.closeDispatchDialog() },
            onConfirm = { selectedRotaIds, courierId ->
                if (selectedRotaIds.size > 1 && courierId != null) {
                    viewModel.dispatchBatch(selectedRotaIds, courierId) {
                        selectedBatchIds = emptySet()
                        viewModel.closeDispatchDialog()
                    }
                } else if (selectedRotaIds.isNotEmpty()) {
                    viewModel.dispatch(selectedRotaIds.first(), courierId)
                }
            }
        )
    }

    if (uiState.batchDispatchRotas.isNotEmpty()) {
        DispatchDeliveryDialog(
            initialRotas = uiState.batchDispatchRotas,
            allReadyOwnRotas = allReadyOwnRotas,
            couriers = uiState.entregadores.filter { it.ativo },
            onDismiss = { viewModel.closeBatchDispatchDialog() },
            onConfirm = { selectedRotaIds, courierId ->
                if (selectedRotaIds.size > 1 && courierId != null) {
                    viewModel.dispatchBatch(selectedRotaIds, courierId) {
                        selectedBatchIds = emptySet()
                    }
                } else if (selectedRotaIds.isNotEmpty()) {
                    viewModel.closeBatchDispatchDialog()
                    selectedBatchIds = emptySet()
                    viewModel.dispatch(selectedRotaIds.first(), courierId)
                }
            }
        )
    }

    uiState.completingRota?.let { rota ->
        CompleteDeliveryDialog(
            rota = rota,
            currencyFormat = currencyFormat,
            onDismiss = { viewModel.closeCompleteDialog() },
            onConfirm = { confirmPay, method, tip -> viewModel.complete(rota.id, confirmPay, method, tip) }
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
private fun DeliveryRouteCard(
    rota: DeliveryRotaApi,
    currencyFormat: NumberFormat,
    batchSelectable: Boolean = false,
    batchSelected: Boolean = false,
    onToggleBatchSelect: () -> Unit = {},
    onPrintLabel: () -> Unit,
    onDispatch: () -> Unit,
    onComplete: () -> Unit,
    onCancel: () -> Unit
) {
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val payBannerColor = if (!rota.pagamentoNaEntrega || rota.statusPagamento == "pago") {
        Color(0xFF4CAF50)
    } else {
        Color(0xFFFF9800)
    }
    val (stageLabel, statusColor) = when {
        rota.statusRota == "aguardando" && rota.statusPedido == "pendente" -> t("NA COZINHA", "IN KITCHEN") to Color(0xFFFFA000)
        rota.statusRota == "aguardando" && rota.statusPedido == "em_preparo" -> t("PREPARANDO", "PREPARING") to Color(0xFF42A5F5)
        rota.statusRota == "aguardando" && rota.statusPedido == "pronto" -> t("PRONTO P/ RETIRADA", "READY FOR PICKUP") to Color(0xFF66BB6A)
        rota.statusRota == "saiu_para_entrega" -> t("EM ENTREGA", "OUT FOR DELIVERY") to Color(0xFF29B6F6)
        rota.statusRota == "chegou_no_destino" -> t("NA PORTA", "AT THE DOOR") to Color(0xFF00BCD4)
        rota.statusRota == "retornando" -> t("AGUARDANDO ACERTO CAIXA", "PENDING TILL SETTLEMENT") to Color(0xFFFF9800)
        rota.statusRota == "concluida" -> t("ENTREGUE", "DELIVERED") to Color(0xFF4CAF50)
        rota.statusRota == "cancelada" -> t("CANCELADA", "CANCELLED") to Color(0xFFF44336)
        else -> deliveryStatusLabel(rota.statusRota, isEnglish) to Color.Gray
    }

    val teamTrace = listOfNotNull(
        rota.atendenteNome?.let { t("Atendente: $it", "Server: $it") },
        rota.cheffNome?.let { t("Cozinha: $it", "Kitchen: $it") },
        rota.entregadorNome?.let { t("Entregador: $it", "Courier: $it") }
            ?: if (rota.entregaExterna) t("Entregador: App Externo", "Courier: External App") else null
    ).joinToString(" • ")

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        border = if (batchSelected) BorderStroke(1.5.dp, Color(0xFF42A5F5)) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (batchSelected) Color(0xFF1565C0).copy(alpha = 0.2f) else Color.White.copy(alpha = 0.08f)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (batchSelectable) {
                        Surface(
                            color = if (batchSelected) Color(0xFF2196F3).copy(alpha = 0.28f) else Color(0xFF2196F3).copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, Color(0xFF42A5F5).copy(alpha = if (batchSelected) 1f else 0.55f)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.clickable { onToggleBatchSelect() }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 2.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)
                            ) {
                                Checkbox(
                                    checked = batchSelected,
                                    onCheckedChange = { onToggleBatchSelect() },
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(t("Juntar", "Batch"), color = Color(0xFF90CAF9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Text(t("Pedido #${rota.numeroPedido}", "Order #${rota.numeroPedido}"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Surface(color = Color(0xFFFF5722).copy(alpha = 0.25f), shape = RoundedCornerShape(6.dp)) {
                        Text(deliveryOriginLabel(rota.origem, isEnglish), color = Color(0xFFFFAB91), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    Surface(color = statusColor.copy(alpha = 0.22f), shape = RoundedCornerShape(6.dp)) {
                        Text(stageLabel, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                Text(formatMoney(rota.total), color = Color(0xFFFF6B35), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }

            Text("${rota.clienteNome} • Tel: ${rota.clienteTelefone.orEmpty()}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(t("End: ${rota.enderecoEntrega}", "Addr: ${rota.enderecoEntrega}"), color = Color.LightGray, fontSize = 12.sp)
            if (teamTrace.isNotBlank()) {
                Text(teamTrace, color = Color(0xFF90CAF9), fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
            if (rota.itens.isNotEmpty()) {
                Text(
                    rota.itens.joinToString(" • ") { item ->
                        val vars = item.variacoes.joinToString(", ") { it.nomeOpcao }
                        val extras = listOfNotNull(
                            vars.takeIf { it.isNotBlank() },
                            item.observacao?.takeIf { it.isNotBlank() }
                        ).joinToString(" - ")
                        if (extras.isNotBlank()) "${item.quantidade}x ${item.nomeProduto} ($extras)"
                        else "${item.quantidade}x ${item.nomeProduto}"
                    },
                    color = Color.Gray,
                    fontSize = 12.sp
                )
            }

            // Payment-on-delivery banner (highlights card machine / PIX / cash change)
            Surface(
                color = payBannerColor.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, payBannerColor.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        formatDeliveryPaymentInstruction(rota, isEnglish) { AppLocaleManager.formatCurrency(it, appLocale) },
                        color = payBannerColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        rota.entregadorNome ?: if (rota.entregaExterna) t("Entregador do App", "App Courier") else t("Sem entregador", "Unassigned"),
                        color = Color.LightGray,
                        fontSize = 11.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = onPrintLabel, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(t("Etiqueta", "Label"), fontSize = 12.sp)
                }
                if (rota.statusRota in setOf("aguardando", "saiu_para_entrega")) {
                    TextButton(onClick = onCancel) { Text(t("Cancelar", "Cancel"), color = Color(0xFFFF5252), fontSize = 12.sp) }
                }
                when {
                    rota.statusRota == "aguardando" && rota.statusPedido != "pronto" -> {
                        Surface(
                            color = statusColor.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                if (rota.statusPedido == "em_preparo") {
                                    t("Cozinha preparando...", "Kitchen preparing...")
                                } else {
                                    t("Aguardando Cozinha iniciar...", "Waiting for Kitchen to start...")
                                },
                                color = statusColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                    rota.statusRota == "aguardando" && rota.statusPedido == "pronto" -> {
                        Button(onClick = onDispatch, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3))) {
                            Icon(Icons.Default.DeliveryDining, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t("Despachar", "Dispatch"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                    rota.statusRota == "retornando" -> {
                        Button(onClick = onComplete, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF9800))) {
                            Icon(Icons.Default.PointOfSale, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text(t("Confirmar Acerto", "Confirm Settlement"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                    rota.statusRota in setOf("saiu_para_entrega", "chegou_no_destino") -> {
                        Button(onClick = onComplete, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))) {
                            Text(
                                if (rota.statusPagamento == "pendente") t("Concluir & Receber", "Complete & Collect") else t("Concluir", "Complete"),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class DeliveryCartLine(
    val key: String,
    val produto: ProdutoApi,
    val quantity: Int,
    val notes: String? = null,
    val variacoes: List<SelectedVariation> = emptyList()
) {
    val unitPrice: Double get() = (produto.precoPromocional ?: produto.preco) + variacoes.sumOf { it.additionalPrice }
    val lineTotal: Double get() = unitPrice * quantity
}

private fun buildDeliveryLineKey(
    produtoId: String,
    variacoes: List<SelectedVariation>,
    notes: String?
): String {
    val varKey = variacoes
        .sortedBy { it.optionId ?: "${it.variationName}:${it.optionName}" }
        .joinToString("|") { it.optionId ?: "${it.variationName}:${it.optionName}" }
    return "$produtoId#$varKey#${notes?.trim().orEmpty()}"
}

private fun normalizeSearchText(input: String): String {
    val normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
    return normalized.replace(Regex("\\p{M}+"), "").lowercase()
}

private fun ProdutoApi.toDomainProduct(): Product = Product(
    id = id,
    name = nome,
    description = descricao.orEmpty(),
    price = precoPromocional ?: preco,
    category = categoriaNome.orEmpty(),
    imageUrl = imagemUrl,
    available = disponivel,
    preparationTimeMinutes = tempoPreparoEstimado,
    variations = variacoes.filter { it.ativa }.map { v ->
        ProductVariation(
            id = v.id,
            productId = v.produtoId,
            name = v.nomeVariacao,
            type = v.tipo,
            required = v.obrigatorio,
            order = v.ordemExibicao,
            options = v.opcoes.filter { it.disponivel }.map { o ->
                VariationOption(
                    id = o.id,
                    variationId = o.variacaoId,
                    name = o.nomeOpcao,
                    description = o.descricao,
                    additionalPrice = o.precoAdicional,
                    order = o.ordemExibicao,
                    available = o.disponivel
                )
            }
        )
    }
)

private fun ProdutoApi.hasAvailableVariations(): Boolean =
    variacoes.any { v -> v.ativa && v.opcoes.any { it.disponivel } }

@Composable
private fun NewDeliveryOrderFullScreen(
    categorias: List<CategoriaApi>,
    produtos: List<ProdutoApi>,
    customerSuggestions: List<ClienteDeliveryApi>,
    isSearchingCustomer: Boolean,
    currencyFormat: NumberFormat,
    isLoading: Boolean,
    snackbarHostState: SnackbarHostState,
    onSearchCustomer: (String) -> Unit,
    onClearSuggestions: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (CriarDeliveryPedidoBody) -> Unit
) {
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val symbol = currencySymbol()
    val deliveryPaymentMethods = remember(appLocale.metodosPagamento) {
        val allowed = appLocale.metodosPagamento.map { it.trim().lowercase() }.toSet()
        listOf(
            "debito" to "cartao_debito",
            "credito" to "cartao_credito",
            "pix" to "pix",
            "dinheiro" to "dinheiro"
        ).filter { (localeCode, _) -> localeCode in allowed }
            .ifEmpty { listOf("debito" to "cartao_debito", "credito" to "cartao_credito", "dinheiro" to "dinheiro") }
    }

    var step by remember { mutableIntStateOf(0) } // 0 = Itens, 1 = Cliente/Endereço/Pagamento

    // Catalog filter state
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategoryKey by remember { mutableStateOf("TODOS") } // TODOS | DESTAQUES | <catId or catName>
    var customizingProduct by remember { mutableStateOf<ProdutoApi?>(null) }
    var editingNoteLine by remember { mutableStateOf<DeliveryCartLine?>(null) }

    // Cart state (stable keys)
    val cartLines = remember { mutableStateListOf<DeliveryCartLine>() }

    // Customer & Structured Address state
    var telefone by remember { mutableStateOf("") }
    var nome by remember { mutableStateOf("") }
    var cep by remember { mutableStateOf("") }
    var rua by remember { mutableStateOf("") }
    var numero by remember { mutableStateOf("") }
    var bairro by remember { mutableStateOf("") }
    var complemento by remember { mutableStateOf("") }
    var referencia by remember { mutableStateOf("") }

    // Order metadata & payment state
    var origem by remember { mutableStateOf("whatsapp") }
    var taxaText by remember { mutableStateOf("7.00") }
    var entregaExterna by remember { mutableStateOf(false) }
    var pagNaEntrega by remember { mutableStateOf(true) }
    var forma by remember { mutableStateOf(deliveryPaymentMethods.first().second) }
    var trocoParaText by remember { mutableStateOf("") }
    var obsGerais by remember { mutableStateOf("") }

    LaunchedEffect(deliveryPaymentMethods) {
        if (deliveryPaymentMethods.none { it.second == forma }) {
            forma = deliveryPaymentMethods.first().second
        }
    }

    val totalItemCount = cartLines.sumOf { it.quantity }
    val subtotal = cartLines.sumOf { it.lineTotal }
    val taxa = taxaText.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val displayTotal = if (cartLines.isEmpty()) 0.0 else subtotal + taxa
    val trocoPara = trocoParaText.replace(',', '.').toDoubleOrNull()
    val trocoPrevisto = if (pagNaEntrega && forma == "dinheiro" && trocoPara != null && trocoPara > displayTotal) {
        trocoPara - displayTotal
    } else 0.0

    val allLabel = t("Todos", "All")
    val featuredLabel = t("★ Destaques", "★ Featured")
    val categoryOptions = remember(categorias, produtos, allLabel, featuredLabel) {
        val list = mutableListOf("TODOS" to allLabel)
        if (produtos.any { it.destaque }) {
            list += "DESTAQUES" to featuredLabel
        }
        val knownCatIds = mutableSetOf<String>()
        categorias.forEach { cat ->
            knownCatIds += cat.id
            list += cat.id to cat.nome
        }
        produtos.mapNotNull { p ->
            val name = p.categoriaNome?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (p.categoriaId != null && p.categoriaId in knownCatIds) return@mapNotNull null
            "NAME:$name" to name
        }.distinct().forEach { list += it }
        list
    }

    val filteredProducts = remember(produtos, searchQuery, selectedCategoryKey) {
        val q = normalizeSearchText(searchQuery.trim())
        produtos.filter { prod ->
            val catMatch = when {
                selectedCategoryKey == "TODOS" -> true
                selectedCategoryKey == "DESTAQUES" -> prod.destaque
                selectedCategoryKey.startsWith("NAME:") -> prod.categoriaNome == selectedCategoryKey.removePrefix("NAME:")
                else -> prod.categoriaId == selectedCategoryKey
            }
            if (!catMatch) return@filter false
            if (q.isEmpty()) return@filter true
            normalizeSearchText(prod.nome).contains(q) ||
                normalizeSearchText(prod.categoriaNome.orEmpty()).contains(q) ||
                normalizeSearchText(prod.descricao.orEmpty()).contains(q)
        }
    }

    val qtyByProductId = remember(cartLines.toList()) {
        cartLines.groupBy { it.produto.id }.mapValues { (_, lines) -> lines.sumOf { it.quantity } }
    }

    fun addOrMergeCartLine(produto: ProdutoApi, qtyToAdd: Int, notes: String?, variacoes: List<SelectedVariation>) {
        val cleanNotes = notes?.trim()?.takeIf { it.isNotBlank() }
        val key = buildDeliveryLineKey(produto.id, variacoes, cleanNotes)
        val idx = cartLines.indexOfFirst { it.key == key }
        if (idx >= 0) {
            val current = cartLines[idx]
            cartLines[idx] = current.copy(quantity = current.quantity + qtyToAdd)
        } else {
            cartLines += DeliveryCartLine(
                key = key,
                produto = produto,
                quantity = qtyToAdd,
                notes = cleanNotes,
                variacoes = variacoes
            )
        }
    }

    fun decrementLine(lineKey: String) {
        val idx = cartLines.indexOfFirst { it.key == lineKey }
        if (idx < 0) return
        val current = cartLines[idx]
        if (current.quantity > 1) {
            cartLines[idx] = current.copy(quantity = current.quantity - 1)
        } else {
            cartLines.removeAt(idx)
        }
    }

    fun incrementLine(lineKey: String) {
        val idx = cartLines.indexOfFirst { it.key == lineKey }
        if (idx < 0) return
        val current = cartLines[idx]
        cartLines[idx] = current.copy(quantity = current.quantity + 1)
    }

    fun updateLineNote(lineKey: String, newNote: String?) {
        val idx = cartLines.indexOfFirst { it.key == lineKey }
        if (idx < 0) return
        val current = cartLines[idx]
        val cleanNote = newNote?.trim()?.takeIf { it.isNotBlank() }
        val newKey = buildDeliveryLineKey(current.produto.id, current.variacoes, cleanNote)
        val existingIdx = cartLines.indexOfFirst { it.key == newKey }
        if (existingIdx >= 0 && existingIdx != idx) {
            val existing = cartLines[existingIdx]
            cartLines[existingIdx] = existing.copy(quantity = existing.quantity + current.quantity)
            cartLines.removeAt(idx)
        } else {
            cartLines[idx] = current.copy(key = newKey, notes = cleanNote)
        }
    }

    BackHandler(enabled = !isLoading) {
        if (step == 1) step = 0 else onDismiss()
    }

    val phoneFieldLabel = t("Telefone", "Phone")
    val nameFieldLabel = t("Nome", "Name")
    val streetFieldLabel = t("Rua", "Street")
    val numberFieldLabel = t("Número", "Number")
    val itemsFieldLabel = t("Itens", "Items")
    val missingFields = buildList {
        if (telefone.isBlank()) add(phoneFieldLabel)
        if (nome.isBlank()) add(nameFieldLabel)
        if (rua.isBlank()) add(streetFieldLabel)
        if (numero.isBlank()) add(numberFieldLabel)
        if (cartLines.isEmpty()) add(itemsFieldLabel)
    }

    val submitOrder: () -> Unit = {
        val structured = EnderecoEstruturadoBody(
            cep = cep.trim().takeIf { it.isNotBlank() },
            rua = rua.trim(),
            numero = numero.trim(),
            bairro = bairro.trim().takeIf { it.isNotBlank() },
            complemento = complemento.trim().takeIf { it.isNotBlank() },
            referencia = referencia.trim().takeIf { it.isNotBlank() }
        )
        onConfirm(
            CriarDeliveryPedidoBody(
                clienteNome = nome.trim(),
                clienteTelefone = telefone.trim(),
                enderecoEstruturado = structured,
                origem = origem,
                taxaEntrega = taxa,
                pagamentoNaEntrega = pagNaEntrega,
                formaPagamento = forma,
                trocoPara = trocoPara,
                entregaExterna = entregaExterna,
                observacoes = obsGerais.trim().takeIf { it.isNotBlank() },
                itens = cartLines.map { line ->
                    DeliveryItemRequestBody(
                        produtoId = line.produto.id,
                        quantidade = line.quantity,
                        observacao = line.notes,
                        variacoes = line.variacoes.map { v ->
                            VariacaoRequest(
                                opcaoId = v.optionId,
                                nomeVariacao = v.variationName,
                                nomeOpcao = v.optionName,
                                precoAdicional = v.additionalPrice
                            )
                        }
                    )
                }
            )
        )
    }

    Scaffold(
        containerColor = Color(0xFF161616),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(color = Color(0xFF1E1E1E), shadowElevation = 4.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = t("Fechar", "Close"), tint = Color.White)
                    }
                    Text(
                        t("Novo Pedido Delivery", "New Delivery Order"),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp
                    )
                    Spacer(Modifier.width(8.dp))
                    FilterChip(
                        selected = step == 0,
                        onClick = { step = 0 },
                        leadingIcon = { Icon(Icons.Default.RestaurantMenu, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(t("1. Itens ($totalItemCount)", "1. Items ($totalItemCount)"), fontWeight = FontWeight.SemiBold) }
                    )
                    FilterChip(
                        selected = step == 1,
                        onClick = { step = 1 },
                        leadingIcon = { Icon(Icons.Default.LocalShipping, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(t("2. Cliente, Endereço & Pagamento", "2. Customer, Address & Payment"), fontWeight = FontWeight.SemiBold) }
                    )
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            if (totalItemCount == 1) t("1 item", "1 item") else t("$totalItemCount itens", "$totalItemCount items"),
                            color = Color.LightGray,
                            fontSize = 11.sp
                        )
                        Text(
                            formatMoney(displayTotal),
                            color = Color(0xFF4CAF50),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(color = Color(0xFF1E1E1E), shadowElevation = 8.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (step == 0) {
                            Column {
                                Text(
                                    t(
                                        "Subtotal ($totalItemCount itens): ${formatMoney(subtotal)}  •  Taxa: ${formatMoney(if (cartLines.isEmpty()) 0.0 else taxa)}",
                                        "Subtotal ($totalItemCount items): ${formatMoney(subtotal)}  •  Fee: ${formatMoney(if (cartLines.isEmpty()) 0.0 else taxa)}"
                                    ),
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                                Text(
                                    "TOTAL: ${formatMoney(displayTotal)}",
                                    color = Color(0xFF4CAF50),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp
                                )
                            }
                            Button(
                                onClick = { step = 1 },
                                enabled = cartLines.isNotEmpty(),
                                modifier = Modifier.height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                            ) {
                                Text(
                                    t("Continuar: Entrega & Pagamento →", "Continue: Delivery & Payment →"),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { step = 0 },
                                    modifier = Modifier.height(46.dp)
                                ) {
                                    Text(t("← Voltar aos Itens", "← Back to Items"), color = Color.White, fontWeight = FontWeight.Medium)
                                }
                                Column {
                                    Text(
                                        t(
                                            "Subtotal ($totalItemCount itens): ${formatMoney(subtotal)}  •  Taxa: ${formatMoney(if (cartLines.isEmpty()) 0.0 else taxa)}",
                                            "Subtotal ($totalItemCount items): ${formatMoney(subtotal)}  •  Fee: ${formatMoney(if (cartLines.isEmpty()) 0.0 else taxa)}"
                                        ),
                                        color = Color.LightGray,
                                        fontSize = 12.sp
                                    )
                                    Text(
                                        "TOTAL: ${formatMoney(displayTotal)}",
                                        color = Color(0xFF4CAF50),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp
                                    )
                                    if (missingFields.isNotEmpty()) {
                                        Text(
                                            t(
                                                "Preencha: ${missingFields.joinToString(", ")}",
                                                "Required: ${missingFields.joinToString(", ")}"
                                            ),
                                            color = Color(0xFFFFCC80),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                            Button(
                                onClick = submitOrder,
                                enabled = missingFields.isEmpty() && !isLoading,
                                modifier = Modifier.height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    t("Enviar para Cozinha & Delivery", "Send to Kitchen & Delivery"),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (step == 0) {
                // STEP 0 — Scalable Catalog (left) + Selected Items Comanda (right)
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                        // LEFT: Instant Search + Category Filter + Virtualized Grid
                        Column(
                            modifier = Modifier.weight(1.45f).fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text(t("Buscar produto por nome ou categoria...", "Search product by name or category...")) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFFFF6B35)) },
                                trailingIcon = {
                                    if (searchQuery.isNotBlank()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Default.Clear, contentDescription = t("Limpar busca", "Clear search"), tint = Color.LightGray)
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(categoryOptions, key = { it.first }) { (key, label) ->
                                    FilterChip(
                                        selected = selectedCategoryKey == key,
                                        onClick = { selectedCategoryKey = key },
                                        label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
                                    )
                                }
                            }

                            if (filteredProducts.isEmpty()) {
                                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Default.SearchOff, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(44.dp))
                                        Text(t("Nenhum produto encontrado.", "No products found."), color = Color.Gray, fontSize = 14.sp)
                                    }
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = 190.dp),
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(bottom = 16.dp)
                                ) {
                                    items(filteredProducts, key = { it.id }) { prod ->
                                        val price = prod.precoPromocional ?: prod.preco
                                        val qtyInCart = qtyByProductId[prod.id] ?: 0
                                        val hasVars = prod.hasAvailableVariations()
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    if (hasVars) {
                                                        customizingProduct = prod
                                                    } else {
                                                        addOrMergeCartLine(prod, 1, null, emptyList())
                                                    }
                                                },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (qtyInCart > 0) Color(0xFFFF6B35).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.07f),
                                            border = if (qtyInCart > 0) BorderStroke(1.5.dp, Color(0xFFFF6B35)) else BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                                        ) {
                                            Column(
                                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.Top
                                                ) {
                                                    Text(
                                                        prod.nome,
                                                        color = Color.White,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 14.sp,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    if (qtyInCart > 0) {
                                                        Spacer(Modifier.width(6.dp))
                                                        Surface(
                                                            color = Color(0xFFFF6B35),
                                                            shape = RoundedCornerShape(6.dp)
                                                        ) {
                                                            Text(
                                                                "${qtyInCart}x",
                                                                color = Color.White,
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                Text(
                                                    prod.categoriaNome ?: t("Cardápio", "Menu"),
                                                    color = Color.LightGray,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        formatMoney(price),
                                                        color = Color(0xFF81C784),
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 15.sp
                                                    )
                                                    if (hasVars) {
                                                        Surface(
                                                            color = Color(0xFF2196F3).copy(alpha = 0.22f),
                                                            shape = RoundedCornerShape(6.dp)
                                                        ) {
                                                            Text(
                                                                t("+ Opções", "+ Options"),
                                                                color = Color(0xFF90CAF9),
                                                                fontSize = 10.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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

                        // RIGHT: Comanda (ONLY selected items)
                        Surface(
                            modifier = Modifier.weight(1.0f).fillMaxHeight(),
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF202020),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        t("Comanda ($totalItemCount itens)", "Order ($totalItemCount items)"),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp
                                    )
                                    if (cartLines.isNotEmpty()) {
                                        TextButton(onClick = { cartLines.clear() }) {
                                            Text(t("Limpar", "Clear"), color = Color(0xFFFFAB91), fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }

                                if (cartLines.isEmpty()) {
                                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Default.ShoppingCart, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(44.dp))
                                            Text(
                                                t("Toque nos produtos ao lado para montar o pedido.", "Tap products on the left to build the order."),
                                                color = Color.Gray,
                                                fontSize = 13.sp
                                            )
                                        }
                                    }
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        contentPadding = PaddingValues(bottom = 16.dp)
                                    ) {
                                        items(cartLines, key = { it.key }) { line ->
                                            Surface(
                                                color = Color.White.copy(alpha = 0.06f),
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Column(
                                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            line.produto.nome,
                                                            color = Color.White,
                                                            fontWeight = FontWeight.SemiBold,
                                                            fontSize = 14.sp,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        Text(
                                                            formatMoney(line.lineTotal),
                                                            color = Color(0xFFFF6B35),
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 14.sp
                                                        )
                                                    }
                                                    if (line.variacoes.isNotEmpty()) {
                                                        Text(
                                                            line.variacoes.joinToString(" • ") {
                                                                if (it.additionalPrice > 0) "${it.optionName} (+${currencyFormat.format(it.additionalPrice)})"
                                                                else it.optionName
                                                            },
                                                            color = Color(0xFF90CAF9),
                                                            fontSize = 11.sp
                                                        )
                                                    }
                                                    if (!line.notes.isNullOrBlank()) {
                                                        Text(
                                                            t("Obs: ${line.notes}", "Note: ${line.notes}"),
                                                            color = Color(0xFFFFCC80),
                                                            fontSize = 11.sp
                                                        )
                                                    }
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                            IconButton(
                                                                onClick = { editingNoteLine = line },
                                                                modifier = Modifier.size(32.dp)
                                                            ) {
                                                                Icon(Icons.Default.EditNote, contentDescription = t("Observação", "Note"), tint = Color.LightGray, modifier = Modifier.size(18.dp))
                                                            }
                                                            IconButton(
                                                                onClick = { cartLines.remove(line) },
                                                                modifier = Modifier.size(32.dp)
                                                            ) {
                                                                Icon(Icons.Default.Delete, contentDescription = t("Remover", "Remove"), tint = Color(0xFFFF5252), modifier = Modifier.size(18.dp))
                                                            }
                                                        }
                                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            FilledTonalIconButton(
                                                                onClick = { decrementLine(line.key) },
                                                                enabled = line.quantity > 0,
                                                                modifier = Modifier.size(30.dp)
                                                            ) {
                                                                Icon(Icons.Default.Remove, contentDescription = t("Diminuir", "Decrease"), modifier = Modifier.size(16.dp))
                                                            }
                                                            Text("${line.quantity}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                                            FilledIconButton(
                                                                onClick = { incrementLine(line.key) },
                                                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFFF6B35), contentColor = Color.White),
                                                                modifier = Modifier.size(30.dp)
                                                            ) {
                                                                Icon(Icons.Default.Add, contentDescription = t("Aumentar", "Increase"), modifier = Modifier.size(16.dp))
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
                } else {
                    // STEP 1 — Customer & Structured Address (left) + Fee, Payment & Confirm (right)
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // LEFT: Customer + Autofill + Structured Address + Origin
                        Column(
                            modifier = Modifier
                                .weight(1.15f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(t("Cliente", "Customer"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = telefone,
                                    onValueChange = {
                                        telefone = it
                                        onSearchCustomer(it)
                                    },
                                    label = { Text(t("Telefone / WhatsApp *", "Phone / WhatsApp *")) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    trailingIcon = {
                                        if (isSearchingCustomer) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFFFF6B35))
                                        }
                                    },
                                    modifier = Modifier.weight(0.95f)
                                )
                                OutlinedTextField(
                                    value = nome,
                                    onValueChange = { nome = it },
                                    label = { Text(t("Nome do Cliente *", "Customer Name *")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.05f)
                                )
                            }

                            if (customerSuggestions.isNotEmpty()) {
                                Surface(
                                    color = Color(0xFF1E3A5F).copy(alpha = 0.45f),
                                    border = BorderStroke(1.dp, Color(0xFF2196F3).copy(alpha = 0.6f)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                t(
                                                    "Cliente encontrado — toque para preencher:",
                                                    "Customer found — tap to autofill:"
                                                ),
                                                color = Color(0xFF90CAF9),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            IconButton(onClick = onClearSuggestions, modifier = Modifier.size(22.dp)) {
                                                Icon(Icons.Default.Close, contentDescription = t("Dispensar", "Dismiss"), tint = Color.LightGray, modifier = Modifier.size(14.dp))
                                            }
                                        }
                                        customerSuggestions.take(3).forEach { cust ->
                                            Surface(
                                                color = Color.White.copy(alpha = 0.08f),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        val orderCountLabel = if (cust.totalPedidos == 1) t("pedido", "order") else t("pedidos", "orders")
                                                        Text(
                                                            "${cust.nome} • ${cust.telefone} (${cust.totalPedidos} $orderCountLabel)",
                                                            color = Color.White,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                        Text(
                                                            buildString {
                                                                append("${cust.rua}, ${cust.numero}")
                                                                if (!cust.bairro.isNullOrBlank()) append(" - ${cust.bairro}")
                                                                if (!cust.cep.isNullOrBlank()) append(" • ${cust.cep}")
                                                            },
                                                            color = Color.LightGray,
                                                            fontSize = 11.sp
                                                        )
                                                    }
                                                    Button(
                                                        onClick = {
                                                            nome = cust.nome
                                                            telefone = cust.telefone
                                                            cep = cust.cep.orEmpty()
                                                            rua = cust.rua
                                                            numero = cust.numero
                                                            bairro = cust.bairro.orEmpty()
                                                            complemento = cust.complemento.orEmpty()
                                                            referencia = cust.referencia.orEmpty()
                                                            onClearSuggestions()
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3))
                                                    ) {
                                                        Text(t("Usar dados", "Use details"), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            Text(t("Endereço de Entrega", "Delivery Address"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = rua,
                                    onValueChange = { rua = it },
                                    label = { Text(t("Rua / Logradouro *", "Street *")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.72f)
                                )
                                OutlinedTextField(
                                    value = numero,
                                    onValueChange = { numero = it },
                                    label = { Text(t("Número *", "Number *")) },
                                    placeholder = { Text(t("123 ou S/N", "e.g. 12")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.28f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = bairro,
                                    onValueChange = { bairro = it },
                                    label = { Text(t("Bairro", "Area")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.5f)
                                )
                                OutlinedTextField(
                                    value = complemento,
                                    onValueChange = { complemento = it },
                                    label = { Text(t("Complemento", "Flat / Unit")) },
                                    placeholder = { Text(t("Apto, Bloco, Casa", "Flat, Unit, Floor")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.5f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = cep,
                                    onValueChange = { cep = it },
                                    label = { Text(t("CEP / Código Postal", "Postcode")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.38f)
                                )
                                OutlinedTextField(
                                    value = referencia,
                                    onValueChange = { referencia = it },
                                    label = { Text(t("Ponto de Referência", "Landmark")) },
                                    placeholder = { Text(t("Ex: portão azul, perto da padaria", "e.g. blue gate, near the bakery")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.62f)
                                )
                            }

                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            Text(t("Origem do Pedido", "Order Source"), color = Color.LightGray, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("whatsapp", "telefone", "balcao", "site_proprio", "ifood", "uber_eats").forEach { k ->
                                    FilterChip(selected = origem == k, onClick = { origem = k }, label = { Text(deliveryOriginLabel(k, isEnglish), fontSize = 12.sp) })
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }

                        // RIGHT: Delivery Fee, Logistics, Payment on Delivery & Confirm
                        Surface(
                            modifier = Modifier.weight(0.95f).fillMaxHeight(),
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF202020),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(14.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(t("Taxa de Entrega", "Delivery Fee"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        "0.00" to t("Grátis", "Free"),
                                        "5.00" to if (isEnglish) "${symbol}5" else "${symbol} 5",
                                        "7.00" to if (isEnglish) "${symbol}7" else "${symbol} 7",
                                        "10.00" to if (isEnglish) "${symbol}10" else "${symbol} 10"
                                    ).forEach { (valStr, label) ->
                                        FilterChip(
                                            selected = taxaText.replace(',', '.') == valStr,
                                            onClick = { taxaText = valStr },
                                            label = { Text(label, fontSize = 12.sp) }
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = taxaText,
                                    onValueChange = { taxaText = it },
                                    label = { Text(t("Valor da taxa ($symbol)", "Fee amount ($symbol)")) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = !entregaExterna, onClick = { entregaExterna = false }, label = { Text(t("Entrega Própria", "Own Courier"), fontSize = 12.sp) })
                                    FilterChip(selected = entregaExterna, onClick = { entregaExterna = true }, label = { Text(t("App Externo", "External App"), fontSize = 12.sp) })
                                }

                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                Text(t("Pagamento", "Payment"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = pagNaEntrega, onClick = { pagNaEntrega = true }, label = { Text(t("Pagar na Entrega", "Pay on Delivery")) })
                                    FilterChip(selected = !pagNaEntrega, onClick = { pagNaEntrega = false }, label = { Text(t("Já Pago Online", "Already Paid Online")) })
                                }
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    deliveryPaymentMethods.forEach { (localeCode, apiCode) ->
                                        FilterChip(
                                            selected = forma == apiCode,
                                            onClick = { forma = apiCode },
                                            label = { Text(AppLocaleManager.paymentMethodLabel(localeCode, isEnglish), fontSize = 12.sp) }
                                        )
                                    }
                                }
                                if (pagNaEntrega && forma == "dinheiro") {
                                    OutlinedTextField(
                                        value = trocoParaText,
                                        onValueChange = { trocoParaText = it },
                                        label = { Text(t("Troco para ($symbol)", "Change for ($symbol)")) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (trocoPrevisto > 0.0) {
                                        Surface(
                                            color = Color(0xFFFF9800).copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                t(
                                                    "Levar troco: ${formatMoney(trocoPrevisto)}",
                                                    "Bring change: ${formatMoney(trocoPrevisto)}"
                                                ),
                                                color = Color(0xFFFFCC80),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                modifier = Modifier.padding(10.dp)
                                            )
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = obsGerais,
                                    onValueChange = { obsGerais = it },
                                    label = { Text(t("Observações Gerais do Pedido", "General Order Notes")) },
                                    placeholder = { Text(t("Ex: enviar talheres, campainha quebrada...", "e.g. include cutlery, doorbell broken...")) },
                                    maxLines = 2,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Spacer(Modifier.height(16.dp))
                            }
                        }
                    }
                }
            }
        }

    customizingProduct?.let { prod ->
        ProductCustomizationDialog(
            product = prod.toDomainProduct(),
            onDismiss = { customizingProduct = null },
            onConfirm = { qty, notes, selectedVars ->
                addOrMergeCartLine(prod, qty, notes, selectedVars)
                customizingProduct = null
            }
        )
    }

    editingNoteLine?.let { line ->
        var draftNote by remember(line.key) { mutableStateOf(line.notes.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingNoteLine = null },
            title = { Text(t("Observação — ${line.produto.nome}", "Note — ${line.produto.nome}"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                OutlinedTextField(
                    value = draftNote,
                    onValueChange = { draftNote = it },
                    label = { Text(t("Observação do item", "Item note")) },
                    placeholder = { Text(t("Ex: Sem cebola, sem gelo, bem passado...", "e.g. No onions, no ice, well done...")) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        updateLineNote(line.key, draftNote)
                        editingNoteLine = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                ) {
                    Text(t("Salvar", "Save"), color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingNoteLine = null }) {
                    Text(t("Cancelar", "Cancel"), color = Color.Gray)
                }
            }
        )
    }
}

@Composable
private fun DispatchDeliveryDialog(
    initialRotas: List<DeliveryRotaApi>,
    allReadyOwnRotas: List<DeliveryRotaApi>,
    couriers: List<EntregadorApi>,
    onDismiss: () -> Unit,
    onConfirm: (selectedRotaIds: List<String>, entregadorId: String?) -> Unit
) {
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val isExternal = initialRotas.size == 1 && initialRotas.first().entregaExterna
    val initialKey = remember(initialRotas) { initialRotas.map { it.id }.sorted().joinToString(",") }
    var selectedRotaIds by remember(initialKey) {
        mutableStateOf(initialRotas.map { it.id }.toSet())
    }
    val effectiveRotas = remember(selectedRotaIds, allReadyOwnRotas, initialRotas) {
        if (isExternal) initialRotas
        else allReadyOwnRotas.filter { it.id in selectedRotaIds }.ifEmpty { initialRotas }
    }
    val isBatch = !isExternal && selectedRotaIds.size > 1
    val batchCount = if (isExternal) 1 else selectedRotaIds.size.coerceAtLeast(1)
    val eligibleIds = remember(couriers, batchCount) {
        couriers.filter { it.acertosPendentes == 0 && (it.entregasAtivas + batchCount) <= it.maxPedidosSimultaneos }
            .map { it.id }
            .toSet()
    }
    var selectedCourierId by remember(initialKey) {
        mutableStateOf(
            couriers.firstOrNull { it.posicaoFila == 1 && it.acertosPendentes == 0 && (it.entregasAtivas + batchCount) <= it.maxPedidosSimultaneos }?.id
                ?: couriers.firstOrNull { it.acertosPendentes == 0 && (it.entregasAtivas + batchCount) <= it.maxPedidosSimultaneos }?.id
        )
    }
    LaunchedEffect(eligibleIds) {
        if (selectedCourierId == null || selectedCourierId !in eligibleIds) {
            selectedCourierId = couriers.firstOrNull { it.posicaoFila == 1 && it.id in eligibleIds }?.id
                ?: couriers.firstOrNull { it.id in eligibleIds }?.id
        }
    }
    val canConfirm = isExternal || (selectedRotaIds.isNotEmpty() && selectedCourierId != null && selectedCourierId in eligibleIds)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (isBatch) t("Despachar ${selectedRotaIds.size} Pedidos Juntos", "Dispatch ${selectedRotaIds.size} Orders Together")
                else t("Despachar Pedido #${effectiveRotas.first().numeroPedido}", "Dispatch Order #${effectiveRotas.first().numeroPedido}"),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isExternal && allReadyOwnRotas.size > 1) {
                    Text(
                        t(
                            "Pedidos nesta saída (${selectedRotaIds.size} selecionado(s)) — marque para juntar:",
                            "Orders on this run (${selectedRotaIds.size} selected) — tick to batch:"
                        ),
                        color = Color(0xFF90CAF9),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    allReadyOwnRotas.forEach { r ->
                        val checked = r.id in selectedRotaIds
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable {
                                selectedRotaIds = if (checked) {
                                    if (selectedRotaIds.size > 1) selectedRotaIds - r.id else selectedRotaIds
                                } else {
                                    selectedRotaIds + r.id
                                }
                            },
                            shape = RoundedCornerShape(8.dp),
                            border = if (checked) BorderStroke(1.dp, Color(0xFF42A5F5)) else null,
                            color = if (checked) Color(0xFF1565C0).copy(alpha = 0.25f) else Color.White.copy(alpha = 0.05f)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        selectedRotaIds = if (checked) {
                                            if (selectedRotaIds.size > 1) selectedRotaIds - r.id else selectedRotaIds
                                        } else {
                                            selectedRotaIds + r.id
                                        }
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "#${r.numeroPedido} • ${r.clienteNome}",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal
                                    )
                                    Text(
                                        r.enderecoEntrega,
                                        color = Color.LightGray,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        formatDeliveryPaymentInstruction(r, isEnglish) { AppLocaleManager.formatCurrency(it, appLocale) },
                                        color = Color(0xFFFFCC80),
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                } else {
                    Text(
                        formatDeliveryPaymentInstruction(effectiveRotas.first(), isEnglish) { AppLocaleManager.formatCurrency(it, appLocale) },
                        color = Color(0xFFFFCC80),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }

                if (isExternal) {
                    Text(
                        t(
                            "Pedido marcado como Entregador do App (externo). Pode despachar sem selecionar entregador interno.",
                            "Order marked as External App Courier. You can dispatch without selecting an in-house courier."
                        ),
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                } else if (couriers.isEmpty()) {
                    Surface(
                        color = Color(0xFFFF9800).copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, Color(0xFFFF9800).copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            t(
                                "Cadastre um entregador ativo na aba 'Entregadores' antes de despachar pedidos de entrega própria.",
                                "Register an active courier in the 'Couriers' tab before dispatching in-house deliveries."
                            ),
                            color = Color(0xFFFFCC80),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else {
                    Text(
                        t(
                            "Selecione o entregador (fila justa da vez no topo):",
                            "Select courier (fair FIFO queue at top):"
                        ),
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                    couriers.forEach { c ->
                        val eligible = c.id in eligibleIds
                        val isSelected = selectedCourierId == c.id
                        val (statusText, statusColor) = when {
                            c.acertosPendentes > 0 -> t("Acerto Pendente (${c.acertosPendentes})", "Till Settlement (${c.acertosPendentes})") to Color(0xFFFF9800)
                            c.entregasAtivas + batchCount > c.maxPedidosSimultaneos -> t("Lotado (${c.entregasAtivas}/${c.maxPedidosSimultaneos})", "Full (${c.entregasAtivas}/${c.maxPedidosSimultaneos})") to Color(0xFFFF5252)
                            c.posicaoFila == 1 -> t("#1 DA FILA • ${c.minutosNaFila ?: 0} min", "#1 IN QUEUE • ${c.minutosNaFila ?: 0} min") to Color(0xFF4CAF50)
                            c.posicaoFila != null -> t("#${c.posicaoFila} da fila • ${c.minutosNaFila ?: 0} min", "#${c.posicaoFila} in queue • ${c.minutosNaFila ?: 0} min") to Color(0xFF81C784)
                            c.entregasAtivas > 0 -> t("Em rota (${c.entregasAtivas}/${c.maxPedidosSimultaneos}) • juntar", "On route (${c.entregasAtivas}/${c.maxPedidosSimultaneos}) • batch") to Color(0xFF42A5F5)
                            else -> t("Em pausa", "Paused") to Color.Gray
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { if (eligible) it.clickable { selectedCourierId = c.id } else it },
                            shape = RoundedCornerShape(8.dp),
                            border = if (isSelected) BorderStroke(1.5.dp, Color(0xFF2196F3)) else null,
                            color = when {
                                isSelected -> Color(0xFF2196F3).copy(alpha = 0.25f)
                                eligible -> Color.White.copy(alpha = 0.06f)
                                else -> Color.White.copy(alpha = 0.03f)
                            }
                        ) {
                            Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${c.nome} (${vehicleTypeLabel(c.tipoVeiculo ?: "Moto", isEnglish)})",
                                    color = if (eligible) Color.White else Color.Gray,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                                Text(statusText, color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val ids = if (isExternal) listOf(initialRotas.first().id) else selectedRotaIds.toList()
                    onConfirm(ids, if (isExternal) null else selectedCourierId)
                },
                enabled = canConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3))
            ) {
                Text(
                    if (isBatch) t("Despachar ${selectedRotaIds.size} Juntos", "Dispatch ${selectedRotaIds.size} Together") else t("Saiu para Entrega", "Out for Delivery"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) } }
    )
}

@Composable
private fun CompleteDeliveryDialog(
    rota: DeliveryRotaApi,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirm: (confirmarPagamento: Boolean, formaReal: String?, gorjeta: Double) -> Unit
) {
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val symbol = currencySymbol()
    val deliveryPaymentMethods = remember(appLocale.metodosPagamento, rota.formaPagamento) {
        val allowed = appLocale.metodosPagamento.map { it.trim().lowercase() }.toSet()
        listOf(
            "debito" to "cartao_debito",
            "credito" to "cartao_credito",
            "pix" to "pix",
            "dinheiro" to "dinheiro"
        ).filter { (localeCode, apiCode) -> localeCode in allowed || apiCode == rota.formaPagamento }
            .ifEmpty { listOf("debito" to "cartao_debito", "credito" to "cartao_credito", "dinheiro" to "dinheiro") }
    }
    val needsPay = rota.statusPagamento == "pendente"
    var confirmPay by remember { mutableStateOf(needsPay) }
    var formaReal by remember { mutableStateOf(rota.formaPagamento) }
    var tipText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Concluir Pedido #${rota.numeroPedido}", "Complete Order #${rota.numeroPedido}"), color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("Total: ${formatMoney(rota.total)}", "Total: ${formatMoney(rota.total)}"), color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (needsPay) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = confirmPay, onCheckedChange = { confirmPay = it })
                        Text(t("Confirmar recebimento no acerto da entrega", "Confirm payment received on delivery settlement"), color = Color.White, fontSize = 13.sp)
                    }
                    if (confirmPay) {
                        Text(t("Forma efetivamente paga na entrega:", "Actual payment method used on delivery:"), color = Color.LightGray, fontSize = 12.sp)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            deliveryPaymentMethods.forEach { (localeCode, apiCode) ->
                                FilterChip(
                                    selected = formaReal == apiCode,
                                    onClick = { formaReal = apiCode },
                                    label = { Text(AppLocaleManager.paymentMethodLabel(localeCode, isEnglish), fontSize = 11.sp) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = tipText,
                            onValueChange = { tipText = it },
                            label = { Text(t("Gorjeta opcional ($symbol)", "Optional tip ($symbol)")) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    Text(t("Este pedido já está pago. Confirmar conclusão da entrega?", "This order is already paid. Confirm delivery completion?"), color = Color.LightGray, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(confirmPay, if (confirmPay) formaReal else null, tipText.replace(',', '.').toDoubleOrNull() ?: 0.0) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
            ) {
                Text(
                    if (needsPay && confirmPay) t("Concluir & Receber", "Complete & Collect") else t("Concluir", "Complete"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourierFormDialog(
    editing: EntregadorApi?,
    availableUsers: List<UserApi>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (SalvarEntregadorBody) -> Unit
) {
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val showPixField = appLocale.metodosPagamento.any { it.equals("pix", ignoreCase = true) } || !isEnglish || !editing?.pixChave.isNullOrBlank()
    var nome by remember(editing) { mutableStateOf(editing?.nome.orEmpty()) }
    var telefone by remember(editing) { mutableStateOf(editing?.telefone.orEmpty()) }
    var veiculo by remember(editing) { mutableStateOf(editing?.tipoVeiculo ?: "Moto") }
    var placa by remember(editing) { mutableStateOf(editing?.placaVeiculo.orEmpty()) }
    var pix by remember(editing) { mutableStateOf(editing?.pixChave.orEmpty()) }
    var ativo by remember(editing) { mutableStateOf(editing?.ativo ?: true) }
    var disponivel by remember(editing) { mutableStateOf(editing?.disponivel ?: true) }
    var maxPedidos by remember(editing) { mutableIntStateOf(editing?.maxPedidosSimultaneos ?: 3) }
    var usuarioId by remember(editing) { mutableStateOf(editing?.usuarioId) }
    var userMenuExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) t("Novo Entregador", "New Courier") else t("Editar Entregador", "Edit Courier"), color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = nome, onValueChange = { nome = it }, label = { Text(t("Nome *", "Name *")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = telefone, onValueChange = { telefone = it }, label = { Text(t("Telefone *", "Phone *")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Moto", "Bicicleta", "Carro").forEach { v ->
                        FilterChip(selected = veiculo == v, onClick = { veiculo = v }, label = { Text(vehicleTypeLabel(v, isEnglish), fontSize = 12.sp) })
                    }
                }
                OutlinedTextField(value = placa, onValueChange = { placa = it }, label = { Text(t("Placa (opcional)", "Number plate (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (showPixField) {
                    OutlinedTextField(value = pix, onValueChange = { pix = it }, label = { Text(t("Chave PIX (opcional)", "PIX key (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        t("Máx. pedidos simultâneos por saída: $maxPedidos", "Max simultaneous orders per run: $maxPedidos"),
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 3, 4, 5).forEach { cap ->
                            FilterChip(selected = maxPedidos == cap, onClick = { maxPedidos = cap }, label = { Text("$cap", fontSize = 12.sp) })
                        }
                    }
                }
                if (availableUsers.isNotEmpty()) {
                    val noLoginText = t("Sem login vinculado", "No linked login")
                    val selectedUserLabel = availableUsers.firstOrNull { it.id == usuarioId }?.let { "${it.nome} (${it.email})" } ?: noLoginText
                    ExposedDropdownMenuBox(
                        expanded = userMenuExpanded,
                        onExpandedChange = { userMenuExpanded = !userMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedUserLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(t("Login do app (opcional)", "App login (optional)")) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = userMenuExpanded) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = userMenuExpanded, onDismissRequest = { userMenuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text(noLoginText, color = Color.White) },
                                onClick = { usuarioId = null; userMenuExpanded = false }
                            )
                            availableUsers.forEach { u ->
                                DropdownMenuItem(
                                    text = { Text("${u.nome} (${u.email})", color = Color.White) },
                                    onClick = { usuarioId = u.id; userMenuExpanded = false }
                                )
                            }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Ativo", "Active"), color = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = ativo, onCheckedChange = { ativo = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Disponível", "Available"), color = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = disponivel, onCheckedChange = { disponivel = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        SalvarEntregadorBody(
                            usuarioId = usuarioId,
                            nome = nome.trim(),
                            telefone = telefone.trim(),
                            tipoVeiculo = veiculo,
                            placaVeiculo = placa.trim().takeIf { it.isNotBlank() },
                            corVeiculo = null,
                            pixChave = pix.trim().takeIf { it.isNotBlank() },
                            ativo = ativo,
                            disponivel = disponivel,
                            maxPedidosSimultaneos = maxPedidos
                        )
                    )
                },
                enabled = nome.isNotBlank() && telefone.isNotBlank() && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) { Text(t("Salvar", "Save"), color = Color.White, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) } }
    )
}

private fun vehicleTypeLabel(vehicle: String, isEnglish: Boolean): String = when (vehicle.trim().lowercase()) {
    "moto" -> if (isEnglish) "Motorbike" else "Moto"
    "bicicleta" -> if (isEnglish) "Bicycle" else "Bicicleta"
    "carro" -> if (isEnglish) "Car" else "Carro"
    else -> vehicle
}

private fun formatDeliveryPaymentInstruction(
    rota: DeliveryRotaApi,
    isEnglish: Boolean,
    formatCurrency: (Double) -> String
): String {
    if (!isEnglish && rota.instrucaoPagamento.isNotBlank()) return rota.instrucaoPagamento
    val normalizedCode = when (rota.formaPagamento.trim().lowercase()) {
        "cartao_debito", "debito" -> "debito"
        "cartao_credito", "credito" -> "credito"
        "pix" -> "pix"
        "dinheiro" -> "dinheiro"
        "voucher" -> "voucher"
        else -> rota.formaPagamento
    }
    val methodLabel = AppLocaleManager.paymentMethodLabel(normalizedCode, isEnglish)
    return if (!rota.pagamentoNaEntrega || rota.statusPagamento == "pago") {
        if (isEnglish) "PAID ONLINE ($methodLabel)" else "PAGO ONLINE ($methodLabel)"
    } else when (normalizedCode) {
        "debito", "credito" -> if (isEnglish) {
            "COLLECT ON DELIVERY: $methodLabel (bring card machine)"
        } else {
            "COBRAR NA ENTREGA: $methodLabel (levar maquininha)"
        }
        "dinheiro" -> {
            val troco = rota.trocoLevar
            val trocoPara = rota.trocoPara
            if (troco != null && troco > 0.0) {
                if (trocoPara != null && trocoPara > 0.0) {
                    if (isEnglish) "COLLECT CASH — Change for ${formatCurrency(trocoPara)} (bring ${formatCurrency(troco)})"
                    else "COBRAR EM DINHEIRO — Troco para ${formatCurrency(trocoPara)} (levar ${formatCurrency(troco)})"
                } else {
                    if (isEnglish) "COLLECT CASH — Bring change: ${formatCurrency(troco)}"
                    else "COBRAR EM DINHEIRO — Levar troco: ${formatCurrency(troco)}"
                }
            } else {
                if (isEnglish) "COLLECT ON DELIVERY: Cash" else "COBRAR NA ENTREGA: Dinheiro"
            }
        }
        "pix" -> if (isEnglish) "COLLECT ON DELIVERY: PIX" else "COBRAR NA ENTREGA: PIX"
        else -> if (isEnglish) "COLLECT ON DELIVERY: $methodLabel" else "COBRAR NA ENTREGA: $methodLabel"
    }
}

private fun deliveryOriginLabel(origin: String, isEnglish: Boolean): String = when (origin) {
    "whatsapp" -> "WhatsApp"
    "telefone" -> if (isEnglish) "Phone" else "Telefone"
    "balcao" -> if (isEnglish) "Counter" else "Balcão"
    "site_proprio" -> if (isEnglish) "Website" else "Site"
    "ifood" -> "iFood"
    "uber_eats" -> "Uber Eats"
    else -> origin.uppercase()
}

private fun deliveryStatusLabel(status: String, isEnglish: Boolean): String = when (status) {
    "aguardando" -> if (isEnglish) "WAITING" else "AGUARDANDO"
    "saiu_para_entrega" -> if (isEnglish) "OUT FOR DELIVERY" else "EM ENTREGA"
    "chegou_no_destino" -> if (isEnglish) "AT THE DOOR" else "NA PORTA"
    "retornando" -> if (isEnglish) "TILL SETTLEMENT" else "ACERTO CAIXA"
    "concluida" -> if (isEnglish) "COMPLETED" else "CONCLUÍDA"
    "cancelada" -> if (isEnglish) "CANCELLED" else "CANCELADA"
    else -> status.uppercase()
}

