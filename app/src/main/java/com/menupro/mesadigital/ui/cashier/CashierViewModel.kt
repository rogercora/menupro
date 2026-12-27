package com.menupro.mesadigital.ui.cashier

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CashierPaymentItemApi
import com.menupro.mesadigital.network.ClienteFidelidadeApi
import com.menupro.mesadigital.network.ConfigFidelidadeApi
import com.menupro.mesadigital.network.CriarClienteFidelidadeBody
import com.menupro.mesadigital.network.GorjetasOverviewApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.ResgatarFidelidadeBody
import com.menupro.mesadigital.printer.EscPosBuilder
import com.menupro.mesadigital.printer.EscPosDocument
import com.menupro.mesadigital.printer.PrintResult
import com.menupro.mesadigital.printer.PrinterConfig
import com.menupro.mesadigital.printer.ReceiptPaymentLine
import com.menupro.mesadigital.printer.ThermalPrinterManager
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

data class CashierUiState(
    val isLoading: Boolean = false,
    val pendingOrders: List<CashierOrder> = emptyList(),
    val paidOrders: List<CashierOrder> = emptyList(),
    val totalToday: Double = 0.0,
    val selectedOrder: CashierOrder? = null,
    val userProfile: String = "caixa",
    val defaultTipPercent: Int = 10,
    val maxDiscountPercent: Double = 20.0,
    val showTipsDialog: Boolean = false,
    val isLoadingTips: Boolean = false,
    val tipsOverview: GorjetasOverviewApi? = null,
    val printerConfig: PrinterConfig = PrinterConfig(),
    val previewDocument: EscPosDocument? = null,
    val isPrinting: Boolean = false,
    val printStatusMessage: String? = null,
    val loyaltyConfig: ConfigFidelidadeApi? = null,
    val loyaltySearchResults: List<ClienteFidelidadeApi> = emptyList(),
    val selectedLoyaltyCustomer: ClienteFidelidadeApi? = null,
    val isSearchingLoyalty: Boolean = false,
    val error: String? = null,
    val successMessage: String? = null
)

@HiltViewModel
class CashierViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient,
    private val authDataStore: AuthDataStore,
    private val printerManager: ThermalPrinterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(CashierUiState())
    val uiState: StateFlow<CashierUiState> = _uiState.asStateFlow()

    init {
        loadUserProfileAndConfig()
        loadOrders()
        viewModelScope.launch {
            printerManager.preferences.configFlow.collect { cfg ->
                _uiState.value = _uiState.value.copy(printerConfig = cfg)
            }
        }
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                when (event.type) {
                    "order_status_updated",
                    "bill_requested",
                    "payment_registered",
                    "unpaid_walkout_alert",
                    "day_closed" -> loadOrders()
                    "loyalty_updated" -> loadLoyaltyConfig()
                }
            }
        }
    }

    private fun loadUserProfileAndConfig() {
        viewModelScope.launch {
            val profile = authDataStore.getUserProfile().orEmpty().ifBlank { "caixa" }
            _uiState.value = _uiState.value.copy(userProfile = profile)

            val cfgResp = apiClient.getCashierConfig()
            if (cfgResp.success && cfgResp.data != null) {
                _uiState.value = _uiState.value.copy(
                    defaultTipPercent = cfgResp.data.gorjetaPadraoSugerida,
                    maxDiscountPercent = cfgResp.data.permiteDescontoMaximoPercentual
                )
            }
            loadLoyaltyConfig()
        }
    }

    fun loadLoyaltyConfig() {
        viewModelScope.launch {
            val resp = apiClient.getLoyaltyConfig()
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(loyaltyConfig = resp.data)
            }
        }
    }

    fun searchLoyaltyCustomers(query: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSearchingLoyalty = true)
            val resp = apiClient.searchLoyaltyCustomers(query)
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isSearchingLoyalty = false,
                    loyaltySearchResults = resp.data
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isSearchingLoyalty = false,
                    loyaltySearchResults = emptyList()
                )
            }
        }
    }

    fun selectLoyaltyCustomer(customer: ClienteFidelidadeApi) {
        _uiState.value = _uiState.value.copy(
            selectedLoyaltyCustomer = customer,
            loyaltySearchResults = emptyList()
        )
    }

    fun clearLoyaltyCustomer() {
        _uiState.value = _uiState.value.copy(
            selectedLoyaltyCustomer = null,
            loyaltySearchResults = emptyList()
        )
    }

    fun createQuickAnonymousLoyaltyCard() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSearchingLoyalty = true)
            val resp = apiClient.createLoyaltyCustomer(CriarClienteFidelidadeBody())
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isSearchingLoyalty = false,
                    selectedLoyaltyCustomer = resp.data,
                    loyaltySearchResults = emptyList(),
                    successMessage = AppLocaleManager.t(
                        "Cartão anônimo ${resp.data.codigoCartao} criado!",
                        "Anonymous card ${resp.data.codigoCartao} created!"
                    )
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isSearchingLoyalty = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao criar cartão", "Failed to create card")
                )
            }
        }
    }

    fun redeemLoyaltyReward(orderId: String, rewardId: String) {
        val customer = _uiState.value.selectedLoyaltyCustomer ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val resp = apiClient.redeemLoyaltyReward(
                ResgatarFidelidadeBody(
                    clienteId = customer.id,
                    recompensaId = rewardId,
                    pedidoId = orderId
                )
            )
            if (resp.success && resp.data != null) {
                val refreshed = apiClient.searchLoyaltyCustomers(customer.codigoCartao)
                val updatedCustomer = refreshed.data?.firstOrNull { it.id == customer.id }
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    selectedLoyaltyCustomer = updatedCustomer,
                    successMessage = AppLocaleManager.t(
                        "Recompensa resgatada e desconto aplicado!",
                        "Reward redeemed and discount applied!"
                    )
                )
                loadOrders(keepSelectedId = orderId)
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao resgatar recompensa", "Failed to redeem reward")
                )
            }
        }
    }

    fun loadOrders(keepSelectedId: String? = null) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)

            try {
                val response = apiClient.getCashierOrders(apenasHoje = true)

                if (response.success && response.data != null) {
                    val allOrders = response.data.map { order ->
                        CashierOrder(
                            id = order.id,
                            numeroPedido = order.numeroPedido,
                            mesaNumero = order.mesaNumero,
                            clienteNome = order.clienteNome,
                            tipo = order.tipo,
                            status = order.statusPagamento,
                            subtotal = order.subtotal,
                            taxaServico = order.taxaServico,
                            desconto = order.desconto,
                            descontoPercentual = order.descontoPercentual,
                            total = order.total,
                            valorPago = order.valorPago,
                            valorRestante = order.valorRestante,
                            gorjetaTotal = order.gorjetaTotal,
                            horaPedido = order.horaPedido,
                            formaPagamento = order.formaPagamento,
                            pagamentos = order.pagamentos,
                            pendenciaSemPagamento = order.pendenciaSemPagamento,
                            aguardandoLiberacaoTotem = order.aguardandoLiberacaoTotem,
                            mesaOrigemPendencia = order.mesaOrigemPendencia,
                            observacoes = order.observacoes
                        )
                    }

                    val pending = allOrders
                        .filter { it.status == "pendente" }
                        .sortedWith(
                            compareByDescending<CashierOrder> { it.pendenciaSemPagamento }
                                .thenByDescending { it.aguardandoLiberacaoTotem }
                        )
                    val paid = allOrders.filter { it.status == "pago" }
                    val totalToday = paid.sumOf { it.total }
                    val refreshedSelected = keepSelectedId?.let { id ->
                        pending.firstOrNull { it.id == id }
                    }

                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        pendingOrders = pending,
                        paidOrders = paid,
                        totalToday = totalToday,
                        selectedOrder = if (keepSelectedId != null) refreshedSelected else _uiState.value.selectedOrder?.let { cur ->
                            pending.firstOrNull { it.id == cur.id }
                        }
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.error ?: AppLocaleManager.t("Erro ao carregar pedidos", "Failed to load orders")
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error loading orders")
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = AppLocaleManager.t("Erro de conexão: ${e.message}", "Connection error: ${e.message}")
                )
            }
        }
    }

    fun selectOrder(order: CashierOrder) {
        _uiState.value = _uiState.value.copy(selectedOrder = order)
        loadLoyaltyConfig()
    }

    fun clearSelectedOrder() {
        _uiState.value = _uiState.value.copy(
            selectedOrder = null,
            selectedLoyaltyCustomer = null,
            loyaltySearchResults = emptyList()
        )
    }

    fun processPayment(
        orderId: String,
        paymentMethod: String,
        amountPaid: Double,
        tipAmount: Double,
        payerName: String?,
        notes: String?
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val loyaltyClientId = _uiState.value.selectedLoyaltyCustomer?.id

            try {
                val response = apiClient.registerPayment(
                    orderId = orderId,
                    formaPagamento = paymentMethod,
                    valorPago = amountPaid,
                    gorjetaIncluida = tipAmount,
                    nomePagador = payerName?.trim()?.takeIf { it.isNotBlank() },
                    observacao = notes?.trim()?.takeIf { it.isNotBlank() },
                    fidelidadeClienteId = loyaltyClientId
                )
                if (response.success) {
                    val settled = response.data?.get("pedidoQuitado") != "false"
                    val earnedPts = response.data?.get("fidelidadePontosGanhos")?.toIntOrNull()
                    val fidCode = response.data?.get("fidelidadeCodigo")
                    val fidBalance = response.data?.get("fidelidadeSaldo")?.toIntOrNull()
                    val baseMsg = response.message ?: if (settled) {
                        AppLocaleManager.t("Pagamento registrado com sucesso!", "Payment recorded successfully!")
                    } else {
                        AppLocaleManager.t("Pagamento parcial registrado!", "Partial payment recorded!")
                    }
                    val fullMsg = if (fidCode != null && earnedPts != null && earnedPts > 0 && fidBalance != null) {
                        "$baseMsg  •  $fidCode (+$earnedPts / $fidBalance pts)"
                    } else baseMsg
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        successMessage = fullMsg,
                        selectedOrder = if (settled) null else _uiState.value.selectedOrder,
                        selectedLoyaltyCustomer = if (settled) null else _uiState.value.selectedLoyaltyCustomer,
                        loyaltySearchResults = emptyList()
                    )
                    loadOrders(keepSelectedId = if (settled) null else orderId)
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.error ?: AppLocaleManager.t("Erro ao processar pagamento", "Failed to process payment")
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error processing payment")
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = AppLocaleManager.t("Erro ao processar pagamento: ${e.message}", "Failed to process payment: ${e.message}")
                )
            }
        }
    }

    fun applyDiscount(orderId: String, discountPercent: Double, motivo: String?) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.applyDiscount(
                    orderId = orderId,
                    descontoPercentual = discountPercent,
                    motivo = motivo?.trim()?.takeIf { it.isNotBlank() }
                )
                if (response.success) {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        successMessage = response.message ?: AppLocaleManager.t("Desconto aplicado!", "Discount applied!")
                    )
                    loadOrders(keepSelectedId = orderId)
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.error ?: AppLocaleManager.t("Erro ao aplicar desconto", "Failed to apply discount")
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = AppLocaleManager.t("Erro ao aplicar desconto: ${e.message}", "Failed to apply discount: ${e.message}")
                )
            }
        }
    }

    fun openTipsDialog() {
        _uiState.value = _uiState.value.copy(showTipsDialog = true)
        loadTips()
    }

    fun closeTipsDialog() {
        _uiState.value = _uiState.value.copy(showTipsDialog = false)
    }

    fun loadTips() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingTips = true)
            val resp = apiClient.getTipsOverview()
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    tipsOverview = resp.data,
                    isLoadingTips = false
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoadingTips = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao carregar gorjetas", "Failed to load tips")
                )
            }
        }
    }

    fun distributeTips() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingTips = true)
            val resp = apiClient.distributeTips()
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    successMessage = resp.message ?: AppLocaleManager.t("Gorjetas distribuídas!", "Tips distributed!")
                )
                loadTips()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoadingTips = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao distribuir gorjetas", "Failed to distribute tips")
                )
            }
        }
    }

    fun cancelUnpaidOrder(orderId: String, motivo: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val resp = apiClient.updateOrderStatus(orderId, "cancelado", motivo.trim())
                if (resp.success) {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        selectedOrder = null,
                        successMessage = AppLocaleManager.t(
                            "Baixa registrada e auditada com sucesso.",
                            "Write-off recorded and audited successfully."
                        )
                    )
                    loadOrders()
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = resp.error ?: AppLocaleManager.t("Erro ao dar baixa na conta", "Failed to write off bill")
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error cancelling unpaid order")
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = AppLocaleManager.t("Erro ao dar baixa: ${e.message}", "Write-off error: ${e.message}")
                )
            }
        }
    }

    fun openReceiptPreview(order: CashierOrder) {
        val displayMesa = order.mesaNumero ?: order.mesaOrigemPendencia
        val tableLabel = when {
            order.tipo == "mesa" && displayMesa != null && order.mesaNumero == null ->
                AppLocaleManager.t("MESA $displayMesa (LIB)", "TABLE $displayMesa (CLR)")
            order.tipo == "mesa" && displayMesa != null ->
                AppLocaleManager.t("MESA $displayMesa", "TABLE $displayMesa")
            order.tipo == "delivery" -> "DELIVERY"
            order.tipo == "para_levar" -> AppLocaleManager.t("PARA LEVAR", "TAKEAWAY")
            else -> order.tipo.uppercase()
        }
        val loyaltyTagMatch = order.observacoes?.let {
            Regex("\\[FIDELIDADE\\|([^\\]]+)]").find(it)
        }
        val loyaltyKv = loyaltyTagMatch?.groupValues?.getOrNull(1)
            ?.split("|")
            ?.mapNotNull { entry ->
                val idx = entry.indexOf('=')
                if (idx <= 0) null else entry.substring(0, idx) to entry.substring(idx + 1)
            }
            ?.toMap()
            .orEmpty()

        val doc = EscPosBuilder.buildCashierReceipt(
            config = _uiState.value.printerConfig,
            orderNumber = order.numeroPedido,
            tableLabel = tableLabel,
            customerName = order.clienteNome,
            orderTime = order.horaPedido,
            subtotal = order.subtotal,
            serviceFee = order.taxaServico,
            discount = order.desconto,
            total = order.total,
            paidAmount = order.valorPago,
            remainingAmount = order.valorRestante,
            tipTotal = order.gorjetaTotal,
            payments = order.pagamentos.map {
                ReceiptPaymentLine(
                    method = it.forma,
                    payer = it.nomePagador,
                    amount = it.valor,
                    tip = it.gorjetaIncluida
                )
            },
            isWalkoutPending = order.pendenciaSemPagamento,
            loyaltyCardCode = loyaltyKv["codigo"],
            loyaltyPointsEarned = loyaltyKv["ganhos"]?.toIntOrNull(),
            loyaltyBalance = loyaltyKv["saldo"]?.toIntOrNull()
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

    fun dismissPrintPreview() {
        _uiState.value = _uiState.value.copy(previewDocument = null, printStatusMessage = null)
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun clearSuccessMessage() {
        _uiState.value = _uiState.value.copy(successMessage = null)
    }
}
