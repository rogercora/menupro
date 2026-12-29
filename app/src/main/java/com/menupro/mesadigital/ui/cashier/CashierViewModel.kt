package com.menupro.mesadigital.ui.cashier

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CashierPaymentItemApi
import com.menupro.mesadigital.network.CategoriaApi
import com.menupro.mesadigital.network.ClienteFidelidadeApi
import com.menupro.mesadigital.network.ConfigFidelidadeApi
import com.menupro.mesadigital.network.CriarClienteFidelidadeBody
import com.menupro.mesadigital.network.CriarPedidoRequest
import com.menupro.mesadigital.network.GorjetasOverviewApi
import com.menupro.mesadigital.network.ItemPedidoRequest
import com.menupro.mesadigital.network.ProdutoApi
import com.menupro.mesadigital.network.QuickTillPaymentRequest
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.ResgatarFidelidadeBody
import com.menupro.mesadigital.network.VariacaoRequest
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

enum class CashierTab { QUICK_SALE, BILLS }

const val QUICK_CATEGORY_ALL = "__ALL__"

data class QuickTillCartItem(
    val lineKey: String,
    val produtoId: String? = null,
    val nome: String,
    val precoUnitario: Double,
    val quantidade: Int = 1,
    val itemAvulso: Boolean = false,
    val enviarCozinha: Boolean = false,
    val variacoes: List<VariacaoRequest> = emptyList(),
    val variacoesResumo: String? = null
) {
    val subtotal: Double get() = precoUnitario * quantidade
}

data class QuickTillPartialPayment(
    val forma: String,
    val valor: Double,
    val observacao: String? = null
)

data class QuickTillTotals(
    val subtotal: Double,
    val discount: Double,
    val total: Double,
    val paidSoFar: Double,
    val remaining: Double
)

internal fun calculateQuickTillTotals(
    items: List<QuickTillCartItem>,
    discountAmount: Double,
    appliedPayments: List<QuickTillPartialPayment>
): QuickTillTotals {
    val subtotal = items.sumOf { it.subtotal }.coerceAtLeast(0.0)
    val discount = discountAmount.coerceIn(0.0, subtotal)
    val total = (subtotal - discount).coerceAtLeast(0.0)
    val paidSoFar = appliedPayments.sumOf { it.valor }.coerceAtLeast(0.0)
    val remaining = (total - paidSoFar).coerceAtLeast(0.0)
    return QuickTillTotals(subtotal, discount, total, paidSoFar, remaining)
}

internal fun sortQuickTillShortcuts(products: List<ProdutoApi>): List<ProdutoApi> =
    products
        .filter { it.disponivel && it.atalhoCaixa }
        .sortedWith(compareBy<ProdutoApi>({ it.ordemCaixa }, { it.nome.lowercase() }))

internal fun moveQuickBoardItem(
    items: List<ProdutoApi>,
    fromIndex: Int,
    toIndex: Int
): List<ProdutoApi> {
    if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return items
    val mutable = items.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    return mutable.mapIndexed { idx, prod -> prod.copy(ordemCaixa = idx) }
}

data class CashierUiState(
    val isLoading: Boolean = false,
    val activeTab: CashierTab = CashierTab.QUICK_SALE,
    val catalogProducts: List<ProdutoApi> = emptyList(),
    val catalogCategories: List<CategoriaApi> = emptyList(),
    val isLoadingCatalog: Boolean = false,
    val selectedQuickCategoryId: String? = null,
    val quickCart: List<QuickTillCartItem> = emptyList(),
    val quickQuantityMultiplier: Int = 1,
    val quickDiscountAmount: Double = 0.0,
    val quickAppliedPayments: List<QuickTillPartialPayment> = emptyList(),
    val isCheckingOutQuickSale: Boolean = false,
    val isEditingBoard: Boolean = false,
    val showManageQuickProductsDialog: Boolean = false,
    val editingTileProduct: ProdutoApi? = null,
    val pendingVariationProduct: ProdutoApi? = null,
    val showOpenItemDialog: Boolean = false,
    val isLookingUpBarcode: Boolean = false,
    val lastScannedFeedback: String? = null,
    val lastScannedWasMiss: Boolean = false,
    val showBarcodeDialog: Boolean = false,
    val showVoucherDialog: Boolean = false,
    val pendingCardTerminalPayment: Pair<String, Double>? = null,
    val livePendingAlertBanner: String? = null,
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
        loadCatalog()
        viewModelScope.launch {
            printerManager.preferences.configFlow.collect { cfg ->
                _uiState.value = _uiState.value.copy(printerConfig = cfg)
            }
        }
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                when (event.type) {
                    "order_created",
                    "order_status_updated",
                    "payment_registered",
                    "payment_confirmed",
                    "day_closed" -> loadOrders()
                    "bill_requested" -> {
                        loadOrders()
                        if (_uiState.value.activeTab == CashierTab.QUICK_SALE) {
                            val num = event.payload["numeroPedido"]?.takeIf { it.isNotBlank() }
                            val isKiosk = event.payload["origem"] == "totem"
                            val alertText = when {
                                isKiosk && num != null -> AppLocaleManager.t(
                                    "Novo pedido do Totem #$num aguardando pagamento no caixa!",
                                    "New Kiosk order #$num awaiting payment at the Till!"
                                )
                                num != null -> AppLocaleManager.t(
                                    "Conta solicitada para o Pedido #$num!",
                                    "Bill requested for Order #$num!"
                                )
                                else -> AppLocaleManager.t(
                                    "Nova conta aguardando pagamento na aba Contas!",
                                    "New bill awaiting payment in the Bills tab!"
                                )
                            }
                            _uiState.value = _uiState.value.copy(livePendingAlertBanner = alertText)
                        }
                    }
                    "unpaid_walkout_alert" -> {
                        loadOrders()
                        if (_uiState.value.activeTab == CashierTab.QUICK_SALE) {
                            _uiState.value = _uiState.value.copy(
                                livePendingAlertBanner = AppLocaleManager.t(
                                    "Atenção: mesa liberada com conta em aberto!",
                                    "Alert: table cleared with unpaid balance!"
                                )
                            )
                        }
                    }
                    "loyalty_updated" -> loadLoyaltyConfig()
                }
            }
        }
    }

    fun loadCatalog() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingCatalog = true)
            try {
                val prodResp = apiClient.getProducts()
                val catResp = apiClient.getCategories()
                _uiState.value = _uiState.value.copy(
                    isLoadingCatalog = false,
                    catalogProducts = if (prodResp.success) prodResp.data.orEmpty() else _uiState.value.catalogProducts,
                    catalogCategories = if (catResp.success) {
                        catResp.data.orEmpty().filter { it.ativa }.sortedBy { it.ordemExibicao }
                    } else {
                        _uiState.value.catalogCategories
                    }
                )
            } catch (e: Exception) {
                Timber.e(e, "Error loading catalog for Quick Till")
                _uiState.value = _uiState.value.copy(isLoadingCatalog = false)
            }
        }
    }

    fun setActiveTab(tab: CashierTab) {
        _uiState.value = _uiState.value.copy(
            activeTab = tab,
            livePendingAlertBanner = if (tab == CashierTab.BILLS) null else _uiState.value.livePendingAlertBanner,
            isEditingBoard = if (tab == CashierTab.QUICK_SALE) _uiState.value.isEditingBoard else false
        )
    }

    fun dismissLivePendingAlert() {
        _uiState.value = _uiState.value.copy(livePendingAlertBanner = null)
    }

    fun selectQuickCategory(categoryId: String?) {
        _uiState.value = _uiState.value.copy(selectedQuickCategoryId = categoryId)
    }

    fun setQuickMultiplier(qty: Int) {
        _uiState.value = _uiState.value.copy(quickQuantityMultiplier = qty.coerceIn(1, 99))
    }

    fun onQuickProductTapped(product: ProdutoApi) {
        val state = _uiState.value
        if (state.isEditingBoard) {
            _uiState.value = state.copy(editingTileProduct = product)
            return
        }
        val hasSelectableVariations = product.variacoes.any { v ->
            v.ativa && v.opcoes.any { o -> o.disponivel }
        }
        if (hasSelectableVariations) {
            _uiState.value = state.copy(pendingVariationProduct = product)
        } else {
            addCatalogProductToQuickCart(product, emptyList())
        }
    }

    fun dismissVariationPicker() {
        _uiState.value = _uiState.value.copy(pendingVariationProduct = null)
    }

    fun addCatalogProductToQuickCart(product: ProdutoApi, selectedVariacoes: List<VariacaoRequest>) {
        val state = _uiState.value
        val qtyToAdd = state.quickQuantityMultiplier.coerceIn(1, 99)
        val unitBase = product.precoPromocional ?: product.preco
        val unitAdd = selectedVariacoes.sumOf { it.precoAdicional.coerceAtLeast(0.0) }
        val unitPrice = unitBase + unitAdd
        val varKey = selectedVariacoes
            .sortedBy { it.opcaoId ?: "${it.nomeVariacao}:${it.nomeOpcao}" }
            .joinToString(",") { it.opcaoId ?: it.nomeOpcao }
        val lineKey = "${product.id}|$varKey"
        val resumo = selectedVariacoes
            .takeIf { it.isNotEmpty() }
            ?.joinToString(", ") { it.nomeOpcao }

        val updatedCart = state.quickCart.toMutableList()
        val existingIdx = updatedCart.indexOfFirst { it.lineKey == lineKey }
        if (existingIdx >= 0) {
            val existing = updatedCart[existingIdx]
            updatedCart[existingIdx] = existing.copy(quantidade = existing.quantidade + qtyToAdd)
        } else {
            updatedCart.add(
                QuickTillCartItem(
                    lineKey = lineKey,
                    produtoId = product.id,
                    nome = product.nome,
                    precoUnitario = unitPrice,
                    quantidade = qtyToAdd,
                    itemAvulso = false,
                    enviarCozinha = product.enviarCozinha,
                    variacoes = selectedVariacoes,
                    variacoesResumo = resumo
                )
            )
        }

        _uiState.value = state.copy(
            quickCart = updatedCart,
            quickQuantityMultiplier = 1,
            pendingVariationProduct = null
        )
    }

    fun openOpenItemDialog() {
        _uiState.value = _uiState.value.copy(showOpenItemDialog = true)
    }

    fun closeOpenItemDialog() {
        _uiState.value = _uiState.value.copy(showOpenItemDialog = false)
    }

    fun addOpenItemToQuickCart(price: Double, description: String, sendToKitchen: Boolean = false) {
        if (price <= 0.0 || price.isNaN()) {
            _uiState.value = _uiState.value.copy(
                error = AppLocaleManager.t("Informe um valor maior que zero.", "Enter an amount greater than zero.")
            )
            return
        }
        val state = _uiState.value
        val qtyToAdd = state.quickQuantityMultiplier.coerceIn(1, 99)
        val label = description.trim().ifBlank { AppLocaleManager.t("Item Avulso", "Open Item") }
        val lineKey = "open|${System.nanoTime()}"
        val newItem = QuickTillCartItem(
            lineKey = lineKey,
            produtoId = null,
            nome = label,
            precoUnitario = price,
            quantidade = qtyToAdd,
            itemAvulso = true,
            enviarCozinha = sendToKitchen
        )
        _uiState.value = state.copy(
            quickCart = state.quickCart + newItem,
            quickQuantityMultiplier = 1,
            showOpenItemDialog = false
        )
    }

    fun updateQuickCartQuantity(lineKey: String, delta: Int) {
        val state = _uiState.value
        val updated = state.quickCart.mapNotNull { item ->
            if (item.lineKey != lineKey) {
                item
            } else {
                val newQty = item.quantidade + delta
                if (newQty <= 0) null else item.copy(quantidade = newQty)
            }
        }
        val newSubtotal = updated.sumOf { it.subtotal }
        _uiState.value = state.copy(
            quickCart = updated,
            quickDiscountAmount = state.quickDiscountAmount.coerceAtMost(newSubtotal),
            quickAppliedPayments = if (updated.isEmpty()) emptyList() else state.quickAppliedPayments
        )
    }

    fun clearQuickCart() {
        _uiState.value = _uiState.value.copy(
            quickCart = emptyList(),
            quickDiscountAmount = 0.0,
            quickAppliedPayments = emptyList(),
            quickQuantityMultiplier = 1,
            lastScannedFeedback = null,
            lastScannedWasMiss = false,
            pendingCardTerminalPayment = null
        )
    }

    fun openBarcodeDialog() {
        _uiState.value = _uiState.value.copy(showBarcodeDialog = true)
    }

    fun closeBarcodeDialog() {
        _uiState.value = _uiState.value.copy(showBarcodeDialog = false)
    }

    fun clearScannedFeedback() {
        _uiState.value = _uiState.value.copy(lastScannedFeedback = null, lastScannedWasMiss = false)
    }

    fun lookupAndAddBarcode(rawCode: String) {
        val code = rawCode.trim()
        if (code.length < 3) return
        _uiState.value = _uiState.value.copy(showBarcodeDialog = false)

        val localMatch = _uiState.value.catalogProducts.firstOrNull {
            !it.codigoBarras.isNullOrBlank() && it.codigoBarras.equals(code, ignoreCase = true)
        }
        if (localMatch != null) {
            handleScannedProduct(localMatch)
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLookingUpBarcode = true)
            try {
                val resp = apiClient.getProductByBarcode(code)
                val product = if (resp.success) resp.data else null
                _uiState.value = _uiState.value.copy(isLookingUpBarcode = false)
                if (product != null) {
                    handleScannedProduct(product)
                } else {
                    _uiState.value = _uiState.value.copy(
                        lastScannedFeedback = AppLocaleManager.t(
                            "Código '$code' não cadastrado — use + Valor Manual",
                            "Barcode '$code' not found — use + Open Item"
                        ),
                        lastScannedWasMiss = true
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error looking up barcode $code")
                _uiState.value = _uiState.value.copy(
                    isLookingUpBarcode = false,
                    lastScannedFeedback = AppLocaleManager.t(
                        "Erro ao buscar código '$code'",
                        "Failed to look up barcode '$code'"
                    ),
                    lastScannedWasMiss = true
                )
            }
        }
    }

    private fun handleScannedProduct(product: ProdutoApi) {
        if (!product.disponivel) {
            _uiState.value = _uiState.value.copy(
                lastScannedFeedback = AppLocaleManager.t(
                    "Produto '${product.nome}' está indisponível",
                    "Product '${product.nome}' is unavailable"
                ),
                lastScannedWasMiss = true
            )
            return
        }
        onQuickProductTapped(product)
        _uiState.value = _uiState.value.copy(
            lastScannedFeedback = "✓ ${product.nome}",
            lastScannedWasMiss = false
        )
    }

    fun openVoucherDialog() {
        val state = _uiState.value
        if (state.quickCart.isEmpty() || state.isCheckingOutQuickSale) return
        _uiState.value = state.copy(showVoucherDialog = true)
    }

    fun closeVoucherDialog() {
        _uiState.value = _uiState.value.copy(showVoucherDialog = false)
    }

    fun applyVoucherPayment(amount: Double, note: String?) {
        val state = _uiState.value
        if (state.quickCart.isEmpty() || state.isCheckingOutQuickSale) return
        val totals = calculateQuickTillTotals(state.quickCart, state.quickDiscountAmount, state.quickAppliedPayments)
        if (totals.remaining <= 0.009 || amount <= 0.0 || amount.isNaN()) {
            _uiState.value = state.copy(showVoucherDialog = false)
            return
        }
        val applied = amount.coerceAtMost(totals.remaining)
        val newPayment = QuickTillPartialPayment(
            forma = "voucher",
            valor = applied,
            observacao = note?.trim()?.takeIf { it.isNotBlank() } ?: "Voucher"
        )
        val updatedPayments = state.quickAppliedPayments + newPayment
        val afterTotals = calculateQuickTillTotals(state.quickCart, state.quickDiscountAmount, updatedPayments)
        _uiState.value = state.copy(
            quickAppliedPayments = updatedPayments,
            showVoucherDialog = false
        )
        if (afterTotals.remaining <= 0.009) {
            checkoutQuickSale("voucher", newPayment.observacao)
        } else {
            _uiState.value = _uiState.value.copy(
                successMessage = AppLocaleManager.t(
                    "Voucher aplicado! Cobre o restante no Cartão ou Dinheiro.",
                    "Voucher applied! Charge the remaining balance via Card or Cash."
                )
            )
        }
    }

    fun removeAppliedQuickPayment(index: Int) {
        val current = _uiState.value.quickAppliedPayments
        if (index !in current.indices) return
        val updated = current.toMutableList().apply { removeAt(index) }
        _uiState.value = _uiState.value.copy(quickAppliedPayments = updated)
    }

    fun startCardTerminalPayment(paymentMethod: String) {
        val state = _uiState.value
        if (state.quickCart.isEmpty() || state.isCheckingOutQuickSale) return
        val totals = calculateQuickTillTotals(state.quickCart, state.quickDiscountAmount, state.quickAppliedPayments)
        if (totals.remaining <= 0.009) {
            checkoutQuickSale(paymentMethod)
            return
        }
        _uiState.value = state.copy(pendingCardTerminalPayment = paymentMethod to totals.remaining)
    }

    fun cancelCardTerminalPayment() {
        _uiState.value = _uiState.value.copy(pendingCardTerminalPayment = null)
    }

    fun confirmCardTerminalPayment() {
        val pending = _uiState.value.pendingCardTerminalPayment ?: return
        _uiState.value = _uiState.value.copy(pendingCardTerminalPayment = null)
        checkoutQuickSale(pending.first)
    }

    fun applyQuickDiscountPercent(percent: Double) {
        val state = _uiState.value
        val subtotal = state.quickCart.sumOf { it.subtotal }
        if (subtotal <= 0.0) return
        val maxAllowed = if (state.userProfile == "caixa") state.maxDiscountPercent else 100.0
        val clampedPct = percent.coerceIn(0.0, 100.0)
        if (clampedPct > maxAllowed) {
            _uiState.value = state.copy(
                error = AppLocaleManager.t(
                    "Desconto máximo permitido para Caixa: ${maxAllowed.toInt()}%",
                    "Maximum discount allowed for Till: ${maxAllowed.toInt()}%"
                )
            )
            return
        }
        val discountValue = (subtotal * clampedPct / 100.0).coerceIn(0.0, subtotal)
        _uiState.value = state.copy(quickDiscountAmount = discountValue)
    }

    fun toggleEditBoard() {
        val state = _uiState.value
        if (state.userProfile !in setOf("admin", "gerente")) return
        val entering = !state.isEditingBoard
        _uiState.value = state.copy(
            isEditingBoard = entering,
            selectedQuickCategoryId = if (entering) null else state.selectedQuickCategoryId,
            showManageQuickProductsDialog = if (entering) state.showManageQuickProductsDialog else false,
            editingTileProduct = if (entering) state.editingTileProduct else null
        )
    }

    fun openManageQuickProductsDialog() {
        if (_uiState.value.userProfile !in setOf("admin", "gerente")) return
        _uiState.value = _uiState.value.copy(showManageQuickProductsDialog = true)
    }

    fun closeManageQuickProductsDialog() {
        _uiState.value = _uiState.value.copy(showManageQuickProductsDialog = false)
    }

    fun toggleProductOnQuickBoard(product: ProdutoApi, pinned: Boolean) {
        val state = _uiState.value
        if (state.userProfile !in setOf("admin", "gerente")) return
        val currentQuick = sortQuickTillShortcuts(state.catalogProducts)
        val nextOrder = (currentQuick.maxOfOrNull { it.ordemCaixa } ?: -1) + 1
        val targetOrder = if (pinned) nextOrder else product.ordemCaixa
        val targetColor = if (pinned && product.corBotaoCaixa.isNullOrBlank()) "#546E7A" else product.corBotaoCaixa

        // Optimistic update so checkboxes & grid react immediately
        _uiState.value = state.copy(
            catalogProducts = state.catalogProducts.map { p ->
                if (p.id == product.id) {
                    p.copy(
                        atalhoCaixa = pinned,
                        ordemCaixa = targetOrder,
                        corBotaoCaixa = targetColor
                    )
                } else p
            }
        )

        viewModelScope.launch {
            val resp = apiClient.patchProductTillShortcut(
                id = product.id,
                atalhoCaixa = pinned,
                corBotaoCaixa = targetColor,
                ordemCaixa = targetOrder
            )
            if (!resp.success) {
                _uiState.value = _uiState.value.copy(
                    error = resp.error ?: AppLocaleManager.t(
                        "Erro ao atualizar produto na Tela Rápida.",
                        "Failed to update product on Quick Board."
                    )
                )
                loadCatalog()
            }
        }
    }

    fun reorderQuickBoardInMemory(fromIndex: Int, toIndex: Int) {
        val state = _uiState.value
        val currentQuick = sortQuickTillShortcuts(state.catalogProducts)
        val reordered = moveQuickBoardItem(currentQuick, fromIndex, toIndex)
        if (reordered === currentQuick) return
        val orderById = reordered.associateBy { it.id }
        _uiState.value = state.copy(
            catalogProducts = state.catalogProducts.map { p ->
                orderById[p.id] ?: p
            }
        )
    }

    fun persistQuickBoardOrder() {
        val snapshot = sortQuickTillShortcuts(_uiState.value.catalogProducts)
            .mapIndexed { idx, prod -> prod.copy(ordemCaixa = idx) }
        val orderById = snapshot.associateBy { it.id }
        _uiState.value = _uiState.value.copy(
            catalogProducts = _uiState.value.catalogProducts.map { p -> orderById[p.id] ?: p }
        )
        viewModelScope.launch {
            var anyFailed = false
            snapshot.forEachIndexed { idx, prod ->
                val resp = apiClient.patchProductTillShortcut(id = prod.id, ordemCaixa = idx)
                if (!resp.success) anyFailed = true
            }
            if (anyFailed) {
                _uiState.value = _uiState.value.copy(
                    error = AppLocaleManager.t(
                        "Alguns itens não tiveram a ordem salva. Atualizando...",
                        "Some buttons could not be saved. Refreshing..."
                    )
                )
                loadCatalog()
            }
        }
    }

    fun nudgeQuickBoardTile(productId: String, delta: Int) {
        val currentQuick = sortQuickTillShortcuts(_uiState.value.catalogProducts)
        val idx = currentQuick.indexOfFirst { it.id == productId }
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, currentQuick.lastIndex)
        if (target == idx) return
        reorderQuickBoardInMemory(idx, target)
        persistQuickBoardOrder()
    }

    fun openTileEditor(product: ProdutoApi) {
        _uiState.value = _uiState.value.copy(editingTileProduct = product)
    }

    fun closeTileEditor() {
        _uiState.value = _uiState.value.copy(editingTileProduct = null)
    }

    fun saveTileShortcut(
        productId: String,
        atalhoCaixa: Boolean,
        corBotaoCaixa: String?,
        ordemCaixa: Int,
        enviarCozinha: Boolean
    ) {
        _uiState.value = _uiState.value.copy(
            editingTileProduct = null,
            catalogProducts = _uiState.value.catalogProducts.map { p ->
                if (p.id == productId) {
                    p.copy(
                        atalhoCaixa = atalhoCaixa,
                        corBotaoCaixa = corBotaoCaixa,
                        ordemCaixa = ordemCaixa,
                        enviarCozinha = enviarCozinha
                    )
                } else p
            }
        )
        viewModelScope.launch {
            val resp = apiClient.patchProductTillShortcut(
                id = productId,
                atalhoCaixa = atalhoCaixa,
                corBotaoCaixa = corBotaoCaixa,
                ordemCaixa = ordemCaixa,
                enviarCozinha = enviarCozinha
            )
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    successMessage = AppLocaleManager.t(
                        "Atalho do Caixa Rápido atualizado!",
                        "Quick Till button updated!"
                    )
                )
                loadCatalog()
            } else {
                _uiState.value = _uiState.value.copy(
                    error = resp.error ?: AppLocaleManager.t(
                        "Erro ao atualizar atalho.",
                        "Failed to update shortcut."
                    )
                )
                loadCatalog()
            }
        }
    }

    fun checkoutQuickSale(paymentMethod: String, note: String? = null) {
        val state = _uiState.value
        if (state.quickCart.isEmpty() || state.isCheckingOutQuickSale) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isCheckingOutQuickSale = true)
            val totals = calculateQuickTillTotals(
                items = state.quickCart,
                discountAmount = state.quickDiscountAmount,
                appliedPayments = state.quickAppliedPayments
            )
            val allPayments = buildList {
                addAll(
                    state.quickAppliedPayments.map {
                        QuickTillPaymentRequest(
                            forma = it.forma,
                            valor = it.valor,
                            observacao = it.observacao
                        )
                    }
                )
                if (totals.remaining > 0.009) {
                    add(
                        QuickTillPaymentRequest(
                            forma = paymentMethod,
                            valor = totals.remaining,
                            observacao = note?.trim()?.takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
            val hasKitchenItems = state.quickCart.any { it.enviarCozinha }
            val request = CriarPedidoRequest(
                clienteNome = AppLocaleManager.t("Balcão", "Counter"),
                itens = state.quickCart.map { item ->
                    ItemPedidoRequest(
                        produtoId = item.produtoId ?: "",
                        nomeProduto = item.nome,
                        quantidade = item.quantidade,
                        precoUnitario = item.precoUnitario,
                        precoTotal = item.subtotal,
                        variacoes = item.variacoes,
                        itemAvulso = item.itemAvulso,
                        enviarCozinha = item.enviarCozinha
                    )
                },
                subtotal = totals.subtotal,
                taxaServico = 0.0,
                desconto = totals.discount,
                total = totals.total,
                tipoPedido = "para_levar",
                fluxoCaixaRapido = true,
                pagamentosBalcao = allPayments
            )

            try {
                val resp = apiClient.createOrder(request)
                if (resp.success) {
                    val orderNum = resp.data?.get("numeroPedido").orEmpty()
                    val msg = if (hasKitchenItems) {
                        AppLocaleManager.t(
                            "Venda #$orderNum concluída e enviada para a Cozinha!",
                            "Sale #$orderNum complete & sent to Kitchen!"
                        )
                    } else {
                        AppLocaleManager.t(
                            "Venda #$orderNum concluída no balcão!",
                            "Sale #$orderNum complete at counter!"
                        )
                    }
                    _uiState.value = _uiState.value.copy(
                        isCheckingOutQuickSale = false,
                        quickCart = emptyList(),
                        quickDiscountAmount = 0.0,
                        quickAppliedPayments = emptyList(),
                        quickQuantityMultiplier = 1,
                        successMessage = msg
                    )
                    loadOrders()
                } else {
                    _uiState.value = _uiState.value.copy(
                        isCheckingOutQuickSale = false,
                        error = resp.error ?: AppLocaleManager.t(
                            "Erro ao concluir venda rápida.",
                            "Failed to complete quick sale."
                        )
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error checking out quick sale")
                _uiState.value = _uiState.value.copy(
                    isCheckingOutQuickSale = false,
                    error = AppLocaleManager.t(
                        "Erro de conexão: ${e.message}",
                        "Connection error: ${e.message}"
                    )
                )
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
