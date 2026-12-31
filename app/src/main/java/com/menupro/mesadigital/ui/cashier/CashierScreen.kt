package com.menupro.mesadigital.ui.cashier

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import com.menupro.mesadigital.network.CashierPaymentItemApi
import com.menupro.mesadigital.network.ClienteFidelidadeApi
import com.menupro.mesadigital.network.ConfigFidelidadeApi
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.currencySymbol
import com.menupro.mesadigital.ui.i18n.t
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.Logout

data class CashierOrder(
    val id: String,
    val numeroPedido: Int,
    val mesaNumero: Int?,
    val clienteNome: String?,
    val tipo: String, // mesa, delivery, para_levar
    val status: String,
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
    val pagamentos: List<CashierPaymentItemApi> = emptyList(),
    val pendenciaSemPagamento: Boolean = false,
    val aguardandoLiberacaoTotem: Boolean = false,
    val mesaOrigemPendencia: Int? = null,
    val observacoes: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashierScreen(
    onNavigateBack: (() -> Unit)? = null,
    onNavigateToTransactions: () -> Unit = {},
    onNavigateToReservations: () -> Unit = {},
    onNavigateToDelivery: () -> Unit = {},
    onLogout: () -> Unit,
    viewModel: CashierViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    val currencyFormat = remember(appLocale.idioma) { NumberFormat.getCurrencyInstance(appLocale.javaLocale) }
    val barcodeBuffer = remember { HardwareBarcodeBuffer() }
    val quickFocusRequester = remember { FocusRequester() }
    val hasAnyModalOpen = uiState.showOpenItemDialog ||
        uiState.showBarcodeDialog ||
        uiState.showVoucherDialog ||
        uiState.showManageQuickProductsDialog ||
        uiState.pendingCardTerminalPayment != null ||
        uiState.pendingVariationProduct != null ||
        uiState.editingTileProduct != null ||
        uiState.selectedOrder != null ||
        uiState.showTipsDialog ||
        uiState.previewDocument != null

    LaunchedEffect(uiState.activeTab, hasAnyModalOpen, uiState.isEditingBoard) {
        if (uiState.activeTab == CashierTab.QUICK_SALE && !hasAnyModalOpen && !uiState.isEditingBoard) {
            runCatching { quickFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30000)
            viewModel.loadOrders()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearSuccessMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    val quickSelected = uiState.activeTab == CashierTab.QUICK_SALE
                    val billsSelected = uiState.activeTab == CashierTab.BILLS
                    val cartCount = uiState.quickCart.sumOf { it.quantidade }
                    val hasWalkout = uiState.pendingOrders.any { it.pendenciaSemPagamento }
                    val pendingCount = uiState.pendingOrders.size
                    val highlightAlert = uiState.livePendingAlertBanner != null && quickSelected && pendingCount > 0

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.widthIn(max = 124.dp)) {
                            Text(
                                t("Caixa", "Till"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                            val operatorLabel = appLocale.userName.ifBlank { appLocale.userCargoNome }
                            if (operatorLabel.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .background(Color(0xFF10B981), CircleShape)
                                    )
                                    Text(
                                        operatorLabel,
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .height(34.dp)
                                .clickable { viewModel.setActiveTab(CashierTab.QUICK_SALE) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (quickSelected) Color(0xFFFF6B35) else Color(0xFF2D2D2D)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Bolt, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                                Text(
                                    t("Venda", "Quick"),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (cartCount > 0) {
                                    Surface(shape = RoundedCornerShape(8.dp), color = Color.White.copy(alpha = 0.25f)) {
                                        Text(
                                            "$cartCount",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .height(34.dp)
                                .clickable { viewModel.setActiveTab(CashierTab.BILLS) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (billsSelected) Color(0xFFFF6B35) else Color(0xFF2D2D2D),
                            border = if (highlightAlert) {
                                androidx.compose.foundation.BorderStroke(
                                    1.5.dp,
                                    if (hasWalkout) Color(0xFFFF5252) else Color(0xFFFFB74D)
                                )
                            } else null
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                                Text(
                                    t("Contas", "Bills"),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (pendingCount > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(9.dp),
                                        color = if (hasWalkout) Color(0xFFD32F2F) else Color(0xFFFF6B35)
                                    ) {
                                        Text(
                                            "$pendingCount",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                        }
                    }
                },
                actions = {
                    val compactActionPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    if (appLocale.isUserModuleEnabled("delivery")) {
                        TextButton(onClick = onNavigateToDelivery, contentPadding = compactActionPadding) {
                            Icon(
                                Icons.Default.DeliveryDining,
                                contentDescription = null,
                                tint = Color(0xFFFF8A65),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(t("Delivery", "Delivery"), color = Color(0xFFFF8A65), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }

                    if (appLocale.isUserModuleEnabled("reservas")) {
                        TextButton(onClick = onNavigateToReservations, contentPadding = compactActionPadding) {
                            Icon(
                                Icons.Default.EventSeat,
                                contentDescription = null,
                                tint = Color(0xFF90CAF9),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(t("Reservas", "Bookings"), color = Color(0xFF90CAF9), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }

                    TextButton(onClick = onNavigateToTransactions, contentPadding = compactActionPadding) {
                        Icon(
                            Icons.AutoMirrored.Filled.ReceiptLong,
                            contentDescription = null,
                            tint = Color(0xFF00BCD4),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(t("Trans.", "Transactions"), color = Color(0xFF00BCD4), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }

                    if (appLocale.isModuleEnabled("gorjetas")) {
                        TextButton(onClick = { viewModel.openTipsDialog() }, contentPadding = compactActionPadding) {
                            Icon(
                                Icons.Default.VolunteerActivism,
                                contentDescription = null,
                                tint = Color(0xFF4CAF50),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(t("Gorjetas", "Tips"), color = Color(0xFF4CAF50), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF4CAF50).copy(alpha = 0.2f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                currencyFormat.format(uiState.totalToday),
                                color = Color(0xFF4CAF50),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    IconButton(onClick = {
                        viewModel.loadOrders()
                        viewModel.loadCatalog()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"), modifier = Modifier.size(20.dp))
                    }

                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = t("Sair", "Sign Out"), tint = Color.Red, modifier = Modifier.size(20.dp))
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
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF1A1A1A), Color(0xFF121212))
                    )
                )
                .padding(padding)
        ) {
            if (uiState.activeTab == CashierTab.QUICK_SALE) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(quickFocusRequester)
                        .focusable()
                        .onPreviewKeyEvent { keyEvent ->
                            if (hasAnyModalOpen || uiState.isEditingBoard) return@onPreviewKeyEvent false
                            if (keyEvent.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
                            when (keyEvent.key) {
                                Key.Enter, Key.NumPadEnter, Key.Tab -> {
                                    val scanned = barcodeBuffer.onEnter(System.currentTimeMillis())
                                    if (scanned != null) {
                                        viewModel.lookupAndAddBarcode(scanned)
                                        true
                                    } else false
                                }
                                else -> {
                                    val unicode = keyEvent.nativeKeyEvent.unicodeChar
                                    if (unicode >= 32) {
                                        barcodeBuffer.onChar(unicode.toChar(), System.currentTimeMillis())
                                    } else false
                                }
                            }
                        }
                ) {
                    QuickTillPanel(
                        catalogProducts = uiState.catalogProducts,
                        catalogCategories = uiState.catalogCategories,
                        isLoadingCatalog = uiState.isLoadingCatalog,
                        selectedCategoryId = uiState.selectedQuickCategoryId,
                        quickCart = uiState.quickCart,
                        quantityMultiplier = uiState.quickQuantityMultiplier,
                        discountAmount = uiState.quickDiscountAmount,
                        appliedPayments = uiState.quickAppliedPayments,
                        isCheckingOut = uiState.isCheckingOutQuickSale,
                        isEditingBoard = uiState.isEditingBoard,
                        isLookingUpBarcode = uiState.isLookingUpBarcode,
                        lastScannedFeedback = uiState.lastScannedFeedback,
                        lastScannedWasMiss = uiState.lastScannedWasMiss,
                        userProfile = uiState.userProfile,
                        maxDiscountPercent = uiState.maxDiscountPercent,
                        currencyFormat = currencyFormat,
                        onSelectCategory = { viewModel.selectQuickCategory(it) },
                        onProductTap = { viewModel.onQuickProductTapped(it) },
                        onSetMultiplier = { viewModel.setQuickMultiplier(it) },
                        onUpdateItemQty = { key, delta -> viewModel.updateQuickCartQuantity(key, delta) },
                        onClearCart = { viewModel.clearQuickCart() },
                        onOpenItemClick = { viewModel.openOpenItemDialog() },
                        onOpenBarcodeDialog = { viewModel.openBarcodeDialog() },
                        onClearScannedFeedback = { viewModel.clearScannedFeedback() },
                        onApplyDiscountPercent = { viewModel.applyQuickDiscountPercent(it) },
                        onRemoveAppliedPayment = { viewModel.removeAppliedQuickPayment(it) },
                        onOpenVoucherDialog = { viewModel.openVoucherDialog() },
                        onStartCardPayment = { viewModel.startCardTerminalPayment(it) },
                        onCheckout = { method -> viewModel.checkoutQuickSale(method) },
                        onToggleEditBoard = { viewModel.toggleEditBoard() },
                        onOpenManageQuickProducts = { viewModel.openManageQuickProductsDialog() },
                        onReorderQuickBoard = { from, to -> viewModel.reorderQuickBoardInMemory(from, to) },
                        onCommitQuickBoardOrder = { viewModel.persistQuickBoardOrder() }
                    )
                }
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (uiState.isLoading && uiState.pendingOrders.isEmpty()) {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                            color = Color(0xFFFF6B35)
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            // Pending payments column
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            ) {
                                Text(
                                    t("Aguardando Pagamento", "Awaiting Payment"),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    color = Color.White
                                )
                                Text(
                                    t("${uiState.pendingOrders.size} pedidos", "${uiState.pendingOrders.size} orders"),
                                    fontSize = 12.sp,
                                    color = Color.Gray
                                )
                                Spacer(modifier = Modifier.height(12.dp))

                                if (uiState.pendingOrders.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                modifier = Modifier.size(48.dp),
                                                tint = Color(0xFF4CAF50)
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(t("Nenhum pagamento pendente", "No pending payments"), color = Color.Gray)
                                        }
                                    }
                                } else {
                                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(uiState.pendingOrders, key = { it.id }) { order ->
                                            OrderCard(
                                                order = order,
                                                currencyFormat = currencyFormat,
                                                onClick = { viewModel.selectOrder(order) },
                                                onPrint = null
                                            )
                                        }
                                    }
                                }
                            }

                            // Paid today column
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            ) {
                                Text(
                                    t("Pagos Hoje", "Paid Today"),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    color = Color.White
                                )
                                Text(
                                    t("${uiState.paidOrders.size} pedidos", "${uiState.paidOrders.size} orders"),
                                    fontSize = 12.sp,
                                    color = Color.Gray
                                )
                                Spacer(modifier = Modifier.height(12.dp))

                                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(uiState.paidOrders, key = { it.id }) { order ->
                                        OrderCard(
                                            order = order,
                                            currencyFormat = currencyFormat,
                                            isPaid = true,
                                            onClick = {},
                                            onPrint = { viewModel.openReceiptPreview(order) }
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

    if (uiState.showOpenItemDialog) {
        OpenItemDialog(
            currencyFormat = currencyFormat,
            onDismiss = { viewModel.closeOpenItemDialog() },
            onAdd = { price, desc, sendToKitchen ->
                viewModel.addOpenItemToQuickCart(price, desc, sendToKitchen)
            }
        )
    }

    if (uiState.showBarcodeDialog) {
        BarcodeManualInputDialog(
            onDismiss = { viewModel.closeBarcodeDialog() },
            onSubmit = { code -> viewModel.lookupAndAddBarcode(code) }
        )
    }

    if (uiState.showVoucherDialog) {
        val quickTotals = calculateQuickTillTotals(
            uiState.quickCart,
            uiState.quickDiscountAmount,
            uiState.quickAppliedPayments
        )
        QuickVoucherDialog(
            remainingAmount = quickTotals.remaining,
            currencyFormat = currencyFormat,
            onDismiss = { viewModel.closeVoucherDialog() },
            onApply = { amount, note -> viewModel.applyVoucherPayment(amount, note) }
        )
    }

    uiState.pendingCardTerminalPayment?.let { (method, amount) ->
        QuickCardTerminalDialog(
            paymentMethod = method,
            amount = amount,
            terminalProvider = appLocale.totemTerminalProvedor,
            terminalId = appLocale.totemTerminalId,
            currencyFormat = currencyFormat,
            isProcessing = uiState.isCheckingOutQuickSale,
            onConfirmApproved = { viewModel.confirmCardTerminalPayment() },
            onCancel = { viewModel.cancelCardTerminalPayment() }
        )
    }

    uiState.pendingVariationProduct?.let { prod ->
        QuickVariationPickerDialog(
            product = prod,
            currencyFormat = currencyFormat,
            onDismiss = { viewModel.dismissVariationPicker() },
            onConfirm = { vars -> viewModel.addCatalogProductToQuickCart(prod, vars) }
        )
    }

    if (uiState.showManageQuickProductsDialog) {
        ManageQuickBoardProductsDialog(
            products = uiState.catalogProducts,
            categories = uiState.catalogCategories,
            currencyFormat = currencyFormat,
            onToggleProduct = { prod, pinned -> viewModel.toggleProductOnQuickBoard(prod, pinned) },
            onDismiss = { viewModel.closeManageQuickProductsDialog() }
        )
    }

    uiState.editingTileProduct?.let { prod ->
        EditTillTileDialog(
            product = prod,
            onDismiss = { viewModel.closeTileEditor() },
            onMoveLeft = { viewModel.nudgeQuickBoardTile(prod.id, -1) },
            onMoveRight = { viewModel.nudgeQuickBoardTile(prod.id, +1) },
            onSave = { pinned, colorHex, order, sendToKitchen ->
                viewModel.saveTileShortcut(prod.id, pinned, colorHex, order, sendToKitchen)
            }
        )
    }

    // Payment dialog
    uiState.selectedOrder?.let { order ->
        PaymentDialog(
            order = order,
            currencyFormat = currencyFormat,
            defaultTipPercent = uiState.defaultTipPercent,
            userProfile = uiState.userProfile,
            maxDiscountPercent = uiState.maxDiscountPercent,
            isLoading = uiState.isLoading,
            onDismiss = { if (!uiState.isLoading) viewModel.clearSelectedOrder() },
            onApplyDiscount = { pct, motivo ->
                viewModel.applyDiscount(order.id, pct, motivo)
            },
            onConfirmPayment = { method, amount, tip, payer, notes ->
                viewModel.processPayment(order.id, method, amount, tip, payer, notes)
            },
            onWriteOffLoss = { motivo ->
                viewModel.cancelUnpaidOrder(order.id, motivo)
            },
            loyaltyConfig = uiState.loyaltyConfig,
            selectedLoyaltyCustomer = uiState.selectedLoyaltyCustomer,
            loyaltySearchResults = uiState.loyaltySearchResults,
            isSearchingLoyalty = uiState.isSearchingLoyalty,
            onSearchLoyalty = { q -> viewModel.searchLoyaltyCustomers(q) },
            onSelectLoyalty = { c -> viewModel.selectLoyaltyCustomer(c) },
            onClearLoyalty = { viewModel.clearLoyaltyCustomer() },
            onCreateAnonymousLoyaltyCard = { viewModel.createQuickAnonymousLoyaltyCard() },
            onRedeemLoyaltyReward = { rewardId -> viewModel.redeemLoyaltyReward(order.id, rewardId) }
        )
    }

    if (uiState.showTipsDialog) {
        TipsPoolDialog(
            overview = uiState.tipsOverview,
            isLoading = uiState.isLoadingTips,
            canDistribute = true,
            currencyFormat = currencyFormat,
            onDismiss = { viewModel.closeTipsDialog() },
            onDistribute = { viewModel.distributeTips() }
        )
    }

    uiState.previewDocument?.let { doc ->
        com.menupro.mesadigital.ui.printer.PrintPreviewDialog(
            document = doc,
            config = uiState.printerConfig,
            isPrinting = uiState.isPrinting,
            statusMessage = uiState.printStatusMessage,
            onPrint = { viewModel.executePrint() },
            onDismiss = { viewModel.dismissPrintPreview() }
        )
    }
}

@Composable
private fun OrderCard(
    order: CashierOrder,
    currencyFormat: NumberFormat,
    isPaid: Boolean = false,
    onClick: () -> Unit,
    onPrint: (() -> Unit)? = null
) {
    val typeColor = when (order.tipo) {
        "mesa" -> Color(0xFF4CAF50)
        "delivery" -> Color(0xFFFF9800)
        "para_levar" -> Color(0xFF00ACC1)
        else -> Color.Gray
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                isPaid -> Color(0xFF4CAF50).copy(alpha = 0.1f)
                order.pendenciaSemPagamento -> Color(0xFFF44336).copy(alpha = 0.16f)
                else -> Color.White.copy(alpha = 0.1f)
            }
        ),
        border = if (!isPaid && order.pendenciaSemPagamento) {
            androidx.compose.foundation.BorderStroke(2.dp, Color(0xFFF44336))
        } else null
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (!isPaid && order.pendenciaSemPagamento) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xFFF44336),
                    modifier = Modifier.padding(bottom = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = t("SEM PAGAMENTO", "UNPAID"),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else if (order.aguardandoLiberacaoTotem && !isPaid) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xFF00ACC1)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.TouchApp,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = t("TOTEM • Pagar p/ Cozinha", "KIOSK • Pay for Kitchen"),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            val displayMesa = order.mesaNumero ?: order.mesaOrigemPendencia
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        t("Pedido #${order.numeroPedido}", "Order #${order.numeroPedido}"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = typeColor.copy(alpha = 0.2f)
                    ) {
                        Text(
                            text = when {
                                order.tipo == "mesa" && displayMesa != null && order.mesaNumero == null ->
                                    t("Mesa $displayMesa (liberada)", "Table $displayMesa (cleared)")
                                order.tipo == "mesa" && displayMesa != null ->
                                    t("Mesa $displayMesa", "Table $displayMesa")
                                order.tipo == "delivery" -> t("Delivery", "Delivery")
                                order.tipo == "para_levar" -> t("Para Levar", "Takeaway")
                                else -> order.tipo.replaceFirstChar { it.uppercase() }
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            fontSize = 11.sp,
                            color = typeColor
                        )
                    }
                }

                if (isPaid && order.formaPagamento != null) {
                    Icon(
                        when (order.formaPagamento) {
                            "pix" -> Icons.Default.QrCode
                            "cartao_credito", "cartao_debito" -> Icons.Default.CreditCard
                            else -> Icons.Default.Money
                        },
                        contentDescription = null,
                        tint = Color(0xFF4CAF50),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (order.clienteNome != null) {
                Text(
                    t("Cliente: ${order.clienteNome}", "Customer: ${order.clienteNome}"),
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
            if (!isPaid && order.pendenciaSemPagamento && !order.observacoes.isNullOrBlank()) {
                val reasonLine = order.observacoes
                    .lineSequence()
                    .lastOrNull { it.contains("[PENDENCIA_EVASAO") }
                    ?.substringAfter("]")
                    ?.trim()
                if (!reasonLine.isNullOrBlank()) {
                    Text(
                        t("Motivo: $reasonLine", "Reason: $reasonLine"),
                        fontSize = 11.sp,
                        color = Color(0xFFFF8A80)
                    )
                }
            }

            if (!isPaid && order.valorPago > 0.0) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xFF2196F3).copy(alpha = 0.2f)
                ) {
                    Text(
                        text = t(
                            "Pago ${currencyFormat.format(order.valorPago)} • Falta ${currencyFormat.format(order.valorRestante)}",
                            "Paid ${currencyFormat.format(order.valorPago)} • Due ${currencyFormat.format(order.valorRestante)}"
                        ),
                        color = Color(0xFF90CAF9),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    order.horaPedido,
                    fontSize = 12.sp,
                    color = Color.Gray
                )
                Text(
                    currencyFormat.format(if (isPaid) order.total else order.valorRestante),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = if (isPaid) Color(0xFF4CAF50) else Color(0xFFFF6B35)
                )
            }

            if (isPaid && onPrint != null) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onPrint,
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF6B35)),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF6B35))
                ) {
                    Icon(
                        Icons.Default.Print,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(t("Imprimir Recibo", "Print Receipt"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun formatTwoDecimals(value: Double): String {
    return String.format(Locale.US, "%.2f", ((value * 100.0).roundToInt()) / 100.0)
}

@Composable
private fun PaymentDialog(
    order: CashierOrder,
    currencyFormat: NumberFormat,
    defaultTipPercent: Int,
    userProfile: String,
    maxDiscountPercent: Double,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onApplyDiscount: (discountPercent: Double, motivo: String?) -> Unit,
    onConfirmPayment: (method: String, amount: Double, tip: Double, payer: String?, notes: String?) -> Unit,
    onWriteOffLoss: (motivo: String) -> Unit = {},
    loyaltyConfig: ConfigFidelidadeApi? = null,
    selectedLoyaltyCustomer: ClienteFidelidadeApi? = null,
    loyaltySearchResults: List<ClienteFidelidadeApi> = emptyList(),
    isSearchingLoyalty: Boolean = false,
    onSearchLoyalty: (String) -> Unit = {},
    onSelectLoyalty: (ClienteFidelidadeApi) -> Unit = {},
    onClearLoyalty: () -> Unit = {},
    onCreateAnonymousLoyaltyCard: () -> Unit = {},
    onRedeemLoyaltyReward: (String) -> Unit = {}
) {
    val appLocale = LocalAppLocale.current
    val enabledMethods = remember(appLocale.metodosPagamento) {
        appLocale.metodosPagamento.map { it.trim().lowercase() }.toSet()
    }
    var showWriteOffDialog by remember { mutableStateOf(false) }
    var selectedMethod by remember { mutableStateOf<String?>(null) }
    var payerName by remember { mutableStateOf("") }
    var splitParts by remember(order.id, order.valorRestante) { mutableIntStateOf(1) }
    var splitPartsText by remember(order.id, order.valorRestante) { mutableStateOf("1") }
    var amountText by remember(order.id, order.valorRestante) {
        mutableStateOf(formatTwoDecimals(order.valorRestante))
    }
    var tipWaived by remember(order.id, order.valorRestante) { mutableStateOf(false) }
    var tipText by remember(order.id, order.valorRestante, defaultTipPercent) {
        mutableStateOf(formatTwoDecimals(order.valorRestante * defaultTipPercent / 100.0))
    }
    var showDiscountSection by remember { mutableStateOf(false) }
    var discountPercentText by remember(order.id, order.descontoPercentual) {
        mutableStateOf(if (order.descontoPercentual > 0) formatTwoDecimals(order.descontoPercentual) else "")
    }
    var discountReason by remember { mutableStateOf("") }

    val applySplit: (Int) -> Unit = { rawParts ->
        val clamped = rawParts.coerceIn(1, 20)
        splitParts = clamped
        splitPartsText = clamped.toString()
        val perPart = order.valorRestante / clamped.toDouble()
        amountText = formatTwoDecimals(perPart)
        if (!tipWaived) {
            tipText = formatTwoDecimals(perPart * defaultTipPercent / 100.0)
        }
    }

    val parsedAmount = amountText.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val parsedTip = if (tipWaived) 0.0 else (tipText.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0)
    val chargeNow = parsedAmount + parsedTip
    val isPartial = parsedAmount < order.valorRestante - 0.01

    if (showWriteOffDialog) {
        var writeOffReason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showWriteOffDialog = false },
            title = { Text(t("Dar Baixa como Perda", "Write Off as Loss")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        t(
                            "Esta ação cancelará a pendência do Pedido #${order.numeroPedido} (${currencyFormat.format(order.valorRestante)}) e ficará registrada na auditoria.",
                            "This will cancel the unpaid bill for Order #${order.numeroPedido} (${currencyFormat.format(order.valorRestante)}) and record it in the audit log."
                        ),
                        fontSize = 13.sp,
                        color = Color(0xFFFFCC80)
                    )
                    OutlinedTextField(
                        value = writeOffReason,
                        onValueChange = { writeOffReason = it },
                        label = { Text(t("Motivo obrigatório", "Reason required")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWriteOffDialog = false
                        onWriteOffLoss(writeOffReason.trim())
                    },
                    enabled = writeOffReason.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF44336))
                ) {
                    Text(t("Confirmar Baixa", "Confirm Write-Off"), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWriteOffDialog = false }) {
                    Text(t("Cancelar", "Cancel"))
                }
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 920.dp)
                .heightIn(max = 690.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF222222),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val displayMesa = order.mesaNumero ?: order.mesaOrigemPendencia
                    val walkoutReason = if (order.pendenciaSemPagamento && !order.observacoes.isNullOrBlank()) {
                        order.observacoes
                            .lineSequence()
                            .lastOrNull { it.contains("[PENDENCIA_EVASAO") }
                            ?.substringAfter("]")
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                    } else null
                    val headerTitle = buildString {
                        append(if (appLocale.isEnglish) "Payment - Order #${order.numeroPedido}" else "Pagamento - Pedido #${order.numeroPedido}")
                        if (displayMesa != null) {
                            append(if (appLocale.isEnglish) " • Table $displayMesa" else " • Mesa $displayMesa")
                        }
                    }
                    val headerSubtitle = buildString {
                        if (displayMesa != null) {
                            append(
                                if (order.mesaNumero == null) {
                                    if (appLocale.isEnglish) "Table $displayMesa (cleared with balance)" else "Mesa $displayMesa (liberada com pendência)"
                                } else {
                                    if (appLocale.isEnglish) "Table $displayMesa" else "Mesa $displayMesa"
                                }
                            )
                        }
                        if (order.clienteNome != null) {
                            if (isNotEmpty()) append(" • ")
                            append(if (appLocale.isEnglish) "Customer: ${order.clienteNome}" else "Cliente: ${order.clienteNome}")
                        }
                        if (order.horaPedido.isNotBlank()) {
                            if (isNotEmpty()) append(" • ")
                            append(if (appLocale.isEnglish) "Time: ${order.horaPedido}" else "Horário: ${order.horaPedido}")
                        }
                    }
                    Column {
                        Text(
                            text = headerTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = headerSubtitle,
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        if (walkoutReason != null) {
                            Text(
                                text = t("Motivo: $walkoutReason", "Reason: $walkoutReason"),
                                fontSize = 12.sp,
                                color = Color(0xFFFF8A80)
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showDiscountSection = !showDiscountSection }) {
                            Icon(Icons.Default.Percent, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(t("Desconto", "Discount"))
                        }
                        IconButton(onClick = onDismiss, enabled = !isLoading) {
                            Icon(Icons.Default.Close, contentDescription = t("Fechar", "Close"), tint = Color.Gray)
                        }
                    }
                }

                // Expandable discount section
                if (showDiscountSection) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.06f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val limitLabel = if (userProfile == "caixa") {
                                t(
                                    "Limite: ${String.format(Locale.US, "%.0f", maxDiscountPercent)}%",
                                    "Limit: ${String.format(Locale.US, "%.0f", maxDiscountPercent)}%"
                                )
                            } else {
                                t("Sem limite", "No limit")
                            }
                            OutlinedTextField(
                                value = discountPercentText,
                                onValueChange = { discountPercentText = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                                label = { Text("% ($limitLabel)") },
                                singleLine = true,
                                modifier = Modifier.weight(0.9f)
                            )
                            OutlinedTextField(
                                value = discountReason,
                                onValueChange = { discountReason = it },
                                label = { Text(t("Motivo", "Reason")) },
                                singleLine = true,
                                modifier = Modifier.weight(1.4f)
                            )
                            Button(
                                onClick = {
                                    val pct = discountPercentText.replace(',', '.').toDoubleOrNull() ?: 0.0
                                    onApplyDiscount(pct, discountReason)
                                    showDiscountSection = false
                                },
                                enabled = !isLoading,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                            ) {
                                Text(t("Aplicar", "Apply"))
                            }
                        }
                    }
                }

                // 2-Column Body (fits 1280x800 landscape without needing to scroll)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // LEFT COLUMN: Summary + Split by people/parts + Amount + Tip
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Compact order summary
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.07f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                SummaryRow(t("Subtotal:", "Subtotal:"), currencyFormat.format(order.subtotal))
                                if (order.taxaServico > 0) {
                                    SummaryRow(t("Taxa de serviço:", "Service charge:"), currencyFormat.format(order.taxaServico))
                                }
                                if (order.desconto > 0) {
                                    SummaryRow(
                                        t(
                                            "Desconto (${String.format(Locale.US, "%.0f", order.descontoPercentual)}%):",
                                            "Discount (${String.format(Locale.US, "%.0f", order.descontoPercentual)}%):"
                                        ),
                                        "-${currencyFormat.format(order.desconto)}",
                                        Color(0xFF4CAF50)
                                    )
                                }
                                HorizontalDivider(modifier = Modifier.padding(vertical = 3.dp))
                                SummaryRow(t("TOTAL:", "TOTAL:"), currencyFormat.format(order.total), bold = true)
                                if (order.valorPago > 0) {
                                    SummaryRow(t("Já pago:", "Already paid:"), currencyFormat.format(order.valorPago), Color(0xFF90CAF9))
                                    SummaryRow(t("Falta pagar:", "Balance due:"), currencyFormat.format(order.valorRestante), Color(0xFFFF6B35), bold = true)
                                }
                            }
                        }

                        if (order.pagamentos.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(t("Parciais já registrados:", "Partial payments recorded:"), fontWeight = FontWeight.Medium, fontSize = 11.sp, color = Color.Gray)
                                order.pagamentos.forEach { p ->
                                    val normalizedForma = when (p.forma.trim().lowercase()) {
                                        "cartao_credito" -> "credito"
                                        "cartao_debito" -> "debito"
                                        "pix_online" -> "pix"
                                        else -> p.forma.trim().lowercase()
                                    }
                                    val methodDisplay = AppLocaleManager.paymentMethodLabel(normalizedForma, appLocale.isEnglish)
                                    Text(
                                        text = "• ${p.nomePagador ?: t("Cliente", "Customer")} — $methodDisplay ${currencyFormat.format(p.valor)}" +
                                            if (p.gorjetaIncluida > 0) " (+${currencyFormat.format(p.gorjetaIncluida)})" else "",
                                        fontSize = 11.sp,
                                        color = Color(0xFF90CAF9)
                                    )
                                }
                            }
                        }

                        // Split by people / parts
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.06f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    t("Dividir por quantas pessoas / partes?", "Split between how many people / parts?"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilledTonalIconButton(
                                        onClick = { applySplit(splitParts - 1) },
                                        enabled = splitParts > 1,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Default.Remove, contentDescription = t("Diminuir partes", "Decrease split"), modifier = Modifier.size(18.dp))
                                    }
                                    OutlinedTextField(
                                        value = splitPartsText,
                                        onValueChange = { raw ->
                                            val digits = raw.filter { it.isDigit() }.take(2)
                                            splitPartsText = digits
                                            val parsed = digits.toIntOrNull()
                                            if (parsed != null && parsed in 1..20) {
                                                splitParts = parsed
                                                val perPart = order.valorRestante / parsed.toDouble()
                                                amountText = formatTwoDecimals(perPart)
                                                if (!tipWaived) {
                                                    tipText = formatTwoDecimals(perPart * defaultTipPercent / 100.0)
                                                }
                                            }
                                        },
                                        singleLine = true,
                                        modifier = Modifier.width(72.dp),
                                        label = { Text(t("Partes", "Ways")) }
                                    )
                                    FilledIconButton(
                                        onClick = { applySplit(splitParts + 1) },
                                        enabled = splitParts < 20,
                                        modifier = Modifier.size(36.dp),
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = Color(0xFFFF6B35),
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = t("Aumentar partes", "Increase split"), modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.weight(1f))
                                    listOf(1, 2, 3, 4).forEach { n ->
                                        FilterChip(
                                            selected = splitParts == n,
                                            onClick = { applySplit(n) },
                                            label = { Text(if (n == 1) t("Total", "Full") else "${n}x", fontSize = 11.sp) }
                                        )
                                    }
                                }
                                if (splitParts > 1) {
                                    Text(
                                        text = t(
                                            "Parte: 1 de $splitParts = ${currencyFormat.format(order.valorRestante / splitParts)}",
                                            "Share: 1 of $splitParts = ${currencyFormat.format(order.valorRestante / splitParts)}"
                                        ),
                                        fontSize = 11.sp,
                                        color = Color(0xFF90CAF9),
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }

                        // Editable amount now
                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { raw ->
                                amountText = raw.filter { c -> c.isDigit() || c == '.' || c == ',' }
                                val newAmt = amountText.replace(',', '.').toDoubleOrNull() ?: 0.0
                                if (!tipWaived) {
                                    tipText = formatTwoDecimals(newAmt * defaultTipPercent / 100.0)
                                }
                            },
                            label = { Text(t("Valor da conta agora (${currencySymbol()})", "Bill amount now (${currencySymbol()})")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Tip pre-filled at 10% + "Hoje não"
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (tipWaived) Color.White.copy(alpha = 0.05f)
                                else Color(0xFF4CAF50).copy(alpha = 0.12f)
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = t("Gorjeta sugerida ($defaultTipPercent%)", "Suggested tip ($defaultTipPercent%)"),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        color = Color.White
                                    )
                                    TextButton(
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        onClick = {
                                            if (tipWaived) {
                                                tipWaived = false
                                                tipText = formatTwoDecimals(parsedAmount * defaultTipPercent / 100.0)
                                            } else {
                                                tipWaived = true
                                                tipText = "0.00"
                                            }
                                        }
                                    ) {
                                        Text(
                                            text = if (tipWaived) t("Aplicar $defaultTipPercent%", "Add $defaultTipPercent%") else t("Hoje não", "Skip tip"),
                                            color = if (tipWaived) Color(0xFF4CAF50) else Color(0xFFFF80AB),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                if (!tipWaived) {
                                    OutlinedTextField(
                                        value = tipText,
                                        onValueChange = { tipText = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                                        label = { Text(t("Valor da gorjeta (${currencySymbol()})", "Tip amount (${currencySymbol()})")) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    Text(t("Sem gorjeta neste pagamento.", "No tip on this payment."), fontSize = 12.sp, color = Color.Gray)
                                }
                            }
                        }
                    }

                    // RIGHT COLUMN: Loyalty (always visible!) + Payer + Payment Methods + Total Now + Confirm
                    Column(
                        modifier = Modifier
                            .weight(0.95f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Loyalty / Anonymous Card section (always visible at top of right column)
                        if (loyaltyConfig?.ativo == true) {
                            var loyaltyQuery by remember { mutableStateOf("") }
                            val isStamp = loyaltyConfig.tipoRegra == "quantidade_pedidos"
                            val unit = if (isStamp) t("selos", "stamps") else "pts"
                            val previewEarn = if (isStamp) {
                                maxOf(1, loyaltyConfig.taxaConversao.toInt())
                            } else {
                                floor(parsedAmount * loyaltyConfig.taxaConversao).toInt()
                            }

                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF00ACC1).copy(alpha = 0.14f)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.CardGiftcard, contentDescription = null, tint = Color(0xFF00ACC1), modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                t("Fidelidade", "Loyalty"),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                color = Color.White
                                            )
                                        }
                                        if (selectedLoyaltyCustomer == null) {
                                            TextButton(
                                                onClick = onCreateAnonymousLoyaltyCard,
                                                enabled = !isSearchingLoyalty && !isLoading,
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                            ) {
                                                Icon(Icons.Default.Badge, contentDescription = null, tint = Color(0xFF00ACC1), modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    t("Cartão Anônimo", "Anonymous Card"),
                                                    fontSize = 11.sp,
                                                    color = Color(0xFF00ACC1),
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        } else {
                                            TextButton(
                                                onClick = onClearLoyalty,
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                            ) {
                                                Text(t("Remover", "Remove"), fontSize = 11.sp, color = Color(0xFFFF8A80))
                                            }
                                        }
                                    }

                                    if (selectedLoyaltyCustomer == null) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = loyaltyQuery,
                                                onValueChange = { loyaltyQuery = it },
                                                placeholder = {
                                                    Text(
                                                        t("FID-XXXX, tel, e-mail ou nome", "FID-XXXX, phone, email or name"),
                                                        fontSize = 11.sp
                                                    )
                                                },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            FilledTonalIconButton(
                                                onClick = { onSearchLoyalty(loyaltyQuery) },
                                                enabled = !isSearchingLoyalty
                                            ) {
                                                if (isSearchingLoyalty) {
                                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                                } else {
                                                    Icon(Icons.Default.Search, contentDescription = t("Buscar", "Search"), modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                        if (loyaltySearchResults.isNotEmpty()) {
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                loyaltySearchResults.take(4).forEach { cust ->
                                                    Surface(
                                                        shape = RoundedCornerShape(8.dp),
                                                        color = Color(0xFF2B2B2B),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clickable {
                                                                loyaltyQuery = ""
                                                                onSelectLoyalty(cust)
                                                            }
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                "${cust.codigoCartao} • ${cust.nome ?: t("Anônimo", "Anonymous")}",
                                                                fontSize = 12.sp,
                                                                color = Color.White,
                                                                fontWeight = FontWeight.Medium
                                                            )
                                                            Text(
                                                                "${cust.saldoPontos} $unit",
                                                                fontSize = 12.sp,
                                                                color = Color(0xFF4CAF50),
                                                                fontWeight = FontWeight.Bold
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        Text(
                                            "${selectedLoyaltyCustomer.codigoCartao} • ${selectedLoyaltyCustomer.nome ?: t("Cartão Anônimo", "Anonymous Card")}",
                                            fontSize = 12.sp,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            t(
                                                "Saldo: ${selectedLoyaltyCustomer.saldoPontos} $unit  •  +$previewEarn neste pagamento",
                                                "Balance: ${selectedLoyaltyCustomer.saldoPontos} $unit  •  +$previewEarn on this payment"
                                            ),
                                            fontSize = 11.sp,
                                            color = Color(0xFF80DEEA)
                                        )
                                        if (selectedLoyaltyCustomer.recompensasDisponiveis.isNotEmpty()) {
                                            Text(
                                                t("Resgatar recompensa agora:", "Redeem reward now:"),
                                                fontSize = 11.sp,
                                                color = Color(0xFFFFD54F),
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                selectedLoyaltyCustomer.recompensasDisponiveis.forEach { rew ->
                                                    OutlinedButton(
                                                        onClick = { onRedeemLoyaltyReward(rew.id) },
                                                        enabled = !isLoading,
                                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF4CAF50)),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Text(
                                                            "${rew.titulo} (-${rew.pontosNecessarios} $unit → -${currencyFormat.format(rew.valorDesconto)})",
                                                            fontSize = 11.sp,
                                                            color = Color(0xFF4CAF50),
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.White.copy(alpha = 0.05f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.CardGiftcard, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        t(
                                            "Fidelidade desativada — ative em Admin > Fidelidade",
                                            "Loyalty is off — enable in Admin > Loyalty"
                                        ),
                                        fontSize = 11.sp,
                                        color = Color.Gray
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = payerName,
                            onValueChange = { payerName = it },
                            label = { Text(t("Nome do pagador (opcional)", "Payer name (optional)")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = t("Forma de Pagamento:", "Payment Method:"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color.White
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (appLocale.isUk) {
                                PaymentMethodOption(
                                    icon = Icons.Default.CreditCard,
                                    label = "Card (Chip & Pin)",
                                    selected = selectedMethod == "cartao_debito" || selectedMethod == "cartao_credito",
                                    onClick = { selectedMethod = "cartao_debito" }
                                )
                                PaymentMethodOption(
                                    icon = Icons.Default.Money,
                                    label = "Cash",
                                    selected = selectedMethod == "dinheiro",
                                    onClick = { selectedMethod = "dinheiro" }
                                )
                                PaymentMethodOption(
                                    icon = Icons.Default.CardGiftcard,
                                    label = "Voucher",
                                    selected = selectedMethod == "voucher",
                                    onClick = { selectedMethod = "voucher" }
                                )
                            } else {
                                if ("pix" in enabledMethods) {
                                    PaymentMethodOption(
                                        icon = Icons.Default.QrCode,
                                        label = AppLocaleManager.paymentMethodLabel("pix", appLocale.isEnglish),
                                        selected = selectedMethod == "pix",
                                        onClick = { selectedMethod = "pix" }
                                    )
                                }
                                if ("dinheiro" in enabledMethods) {
                                    PaymentMethodOption(
                                        icon = Icons.Default.Money,
                                        label = AppLocaleManager.paymentMethodLabel("dinheiro", appLocale.isEnglish),
                                        selected = selectedMethod == "dinheiro",
                                        onClick = { selectedMethod = "dinheiro" }
                                    )
                                }
                                if ("credito" in enabledMethods || "cartao_credito" in enabledMethods) {
                                    PaymentMethodOption(
                                        icon = Icons.Default.CreditCard,
                                        label = AppLocaleManager.paymentMethodLabel("credito", appLocale.isEnglish),
                                        selected = selectedMethod == "cartao_credito",
                                        onClick = { selectedMethod = "cartao_credito" }
                                    )
                                }
                                if ("debito" in enabledMethods || "cartao_debito" in enabledMethods) {
                                    PaymentMethodOption(
                                        icon = Icons.Default.CreditCard,
                                        label = AppLocaleManager.paymentMethodLabel("debito", appLocale.isEnglish),
                                        selected = selectedMethod == "cartao_debito",
                                        onClick = { selectedMethod = "cartao_debito" }
                                    )
                                }
                                if ("voucher" in enabledMethods) {
                                    PaymentMethodOption(
                                        icon = Icons.Default.CardGiftcard,
                                        label = AppLocaleManager.paymentMethodLabel("voucher", appLocale.isEnglish),
                                        selected = selectedMethod == "voucher",
                                        onClick = { selectedMethod = "voucher" }
                                    )
                                }
                            }
                        }

                        if (selectedMethod == null) {
                            Text(
                                text = t(
                                    "Selecione uma forma de pagamento para liberar a confirmação.",
                                    "Select a payment method to enable confirmation."
                                ),
                                fontSize = 11.sp,
                                color = Color(0xFFFFB74D)
                            )
                        }

                        Spacer(Modifier.height(2.dp))

                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF4CAF50).copy(alpha = 0.14f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(t("COBRAR AGORA:", "CHARGE NOW:"), fontWeight = FontWeight.Bold, color = Color.White)
                                Text(
                                    currencyFormat.format(chargeNow),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 22.sp,
                                    color = Color(0xFF4CAF50)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (order.pendenciaSemPagamento && userProfile in setOf("gerente", "admin")) {
                                OutlinedButton(
                                    onClick = { showWriteOffDialog = true },
                                    enabled = !isLoading,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF5252)),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF5252))
                                ) {
                                    Text(t("Dar Baixa (Perda)", "Write Off (Loss)"), fontSize = 12.sp)
                                }
                                Spacer(modifier = Modifier.weight(1f))
                            }
                            TextButton(onClick = onDismiss, enabled = !isLoading) {
                                Text(t("Cancelar", "Cancel"))
                            }
                            Button(
                                onClick = {
                                    selectedMethod?.let { method ->
                                        onConfirmPayment(method, parsedAmount, parsedTip, payerName, null)
                                    }
                                },
                                enabled = selectedMethod != null && parsedAmount > 0.0 && parsedAmount <= order.valorRestante + 0.01 && !isLoading,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Default.Check, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        if (isPartial) t("Registrar Parcial", "Record Partial") else t("Confirmar Pagamento", "Confirm Payment"),
                                        fontWeight = FontWeight.Bold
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

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    valueColor: Color = Color.Unspecified,
    bold: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Text(
            value,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = valueColor
        )
    }
}

@Composable
private fun PaymentMethodOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected)
            Color(0xFFFF6B35).copy(alpha = 0.2f)
        else
            MaterialTheme.colorScheme.surface,
        border = if (selected)
            androidx.compose.foundation.BorderStroke(2.dp, Color(0xFFFF6B35))
        else
            androidx.compose.foundation.BorderStroke(1.dp, Color.Gray.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) Color(0xFFFF6B35) else Color.Gray
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                label,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
            )
            Spacer(modifier = Modifier.weight(1f))
            if (selected) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = Color(0xFFFF6B35)
                )
            }
        }
    }
}
