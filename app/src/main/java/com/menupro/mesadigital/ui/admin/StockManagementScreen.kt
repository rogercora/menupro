package com.menupro.mesadigital.ui.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.menupro.mesadigital.network.DeliveryApi
import com.menupro.mesadigital.network.ExpiryBatchApi
import com.menupro.mesadigital.network.PurchaseOrderApi
import com.menupro.mesadigital.network.StockAuditEntryApi
import com.menupro.mesadigital.network.StockDashboardApi
import com.menupro.mesadigital.network.StockProductApi
import com.menupro.mesadigital.network.StockRestockNeedApi
import com.menupro.mesadigital.network.StockSessionItemApi
import com.menupro.mesadigital.network.StockSupplierApi
import com.menupro.mesadigital.network.StockZoneApi
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

private val AccentOrange = Color(0xFFFF6B35)
private val AccentEmerald = Color(0xFF10B981)
private val AccentSky = Color(0xFF0284C7)
private val AccentAmber = Color(0xFFF59E0B)
private val AccentRed = Color(0xFFEF4444)
private val CardBg = Color(0xFF1F242D)

private enum class StockTabKey { OVERVIEW, COUNT, EXPIRY, DELIVERIES, ORDERS, SETUP }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockManagementScreen(
    onNavigateBack: (() -> Unit)? = null,
    onLogout: (() -> Unit)? = null,
    initialTabKey: String? = null,
    viewModel: StockManagementViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    val snackbarHostState = remember { SnackbarHostState() }

    val canManage = uiState.dashboard?.canManage == true || appLocale.userPerfil in listOf("admin", "gerente")
    val canStock = canManage || appLocale.isUserModuleEnabled("estoque") || uiState.dashboard?.canStock == true
    val canPurchase = appLocale.isUserModuleEnabled("compras") || (uiState.dashboard?.canPurchase == true)

    val visibleTabKeys = remember(canManage, canStock, canPurchase) {
        buildList {
            if (canStock || canManage) {
                add(StockTabKey.OVERVIEW)
                add(StockTabKey.COUNT)
                add(StockTabKey.EXPIRY)
                add(StockTabKey.DELIVERIES)
            }
            if (canPurchase) {
                add(StockTabKey.ORDERS)
            }
            if (canManage) {
                add(StockTabKey.SETUP)
            }
        }.ifEmpty { listOf(StockTabKey.OVERVIEW) }
    }

    val visibleTabs = visibleTabKeys.map { key ->
        key to when (key) {
            StockTabKey.OVERVIEW -> t("Visão Geral", "Overview")
            StockTabKey.COUNT -> t("Contagem", "Count")
            StockTabKey.EXPIRY -> t("Validades", "Expiry")
            StockTabKey.DELIVERIES -> t("Entregas", "Deliveries")
            StockTabKey.ORDERS -> t("Compras (POs)", "Purchasing (POs)")
            StockTabKey.SETUP -> t("Cadastro", "Setup")
        }
    }

    LaunchedEffect(initialTabKey, visibleTabs.size) {
        if (initialTabKey == "orders") {
            val ordersIdx = visibleTabs.indexOfFirst { it.first == StockTabKey.ORDERS }
            if (ordersIdx >= 0) viewModel.selectTab(ordersIdx)
        } else if (uiState.selectedTab >= visibleTabs.size) {
            viewModel.selectTab(0)
        }
    }

    var showDeliveryDialog by remember { mutableStateOf(false) }
    var editingZone by remember { mutableStateOf<StockZoneApi?>(null) }
    var showZoneDialog by remember { mutableStateOf(false) }
    var editingSupplier by remember { mutableStateOf<StockSupplierApi?>(null) }
    var showSupplierDialog by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<StockProductApi?>(null) }
    var defaultProductZoneId by remember { mutableStateOf<String?>(null) }
    var showProductDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.error, uiState.successMessage) {
        val msg = uiState.error ?: uiState.successMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    LaunchedEffect(uiState.prefillDeliveryPo) {
        if (uiState.prefillDeliveryPo != null) {
            showDeliveryDialog = true
        }
    }

    val safeTabIdx = uiState.selectedTab.coerceIn(0, visibleTabs.lastIndex)
    val activeTabKey = visibleTabs[safeTabIdx].first
    val countTabIdx = visibleTabs.indexOfFirst { it.first == StockTabKey.COUNT }.coerceAtLeast(0)
    val expiryTabIdx = visibleTabs.indexOfFirst { it.first == StockTabKey.EXPIRY }.coerceAtLeast(0)
    val deliveriesTabIdx = visibleTabs.indexOfFirst { it.first == StockTabKey.DELIVERIES }.coerceAtLeast(0)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            if (canPurchase && !canStock) t("Compras (POs)", "Purchasing (POs)")
                            else if (canStock && !canPurchase) t("Gestão de Estoque", "Stock Management")
                            else t("Estoque & Compras", "Stock & Purchasing"),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (canPurchase && !canStock) t("Pedidos de compra e fornecedores", "Purchase orders & suppliers")
                            else if (canStock && !canPurchase) t("Contagem por áreas, validade e entregas", "Zone counts, expiry & receiving")
                            else t("Controle executivo, validade & compras", "Executive control, expiry & purchasing"),
                            fontSize = 12.sp,
                            color = Color.LightGray
                        )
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
                    IconButton(onClick = { viewModel.loadAll() }, enabled = !uiState.isLoading) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"))
                    }
                    if (onLogout != null) {
                        IconButton(onClick = onLogout) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = t("Sair", "Sign Out"), tint = AccentRed)
                        }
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
        ) {
            ScrollableTabRow(
                selectedTabIndex = safeTabIdx,
                containerColor = Color(0xFF181B22),
                contentColor = Color.White,
                edgePadding = 12.dp,
                indicator = { positions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(positions[safeTabIdx]),
                        color = AccentOrange
                    )
                }
            ) {
                visibleTabs.forEachIndexed { idx, (_, label) ->
                    Tab(
                        selected = safeTabIdx == idx,
                        onClick = { viewModel.selectTab(idx) },
                        text = {
                            Text(
                                label,
                                fontWeight = if (safeTabIdx == idx) FontWeight.Bold else FontWeight.Medium,
                                color = if (safeTabIdx == idx) AccentOrange else Color.LightGray
                            )
                        }
                    )
                }
            }

            if (uiState.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = AccentOrange)
            }

            when {
                uiState.isLoading && uiState.dashboard == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AccentOrange)
                    }
                }
                activeTabKey == StockTabKey.OVERVIEW -> OverviewExecutiveTab(
                    dashboard = uiState.dashboard,
                    expiryBatches = uiState.expiryBatches,
                    auditEntries = uiState.auditEntries,
                    canPurchase = canPurchase,
                    expiryTabIdx = expiryTabIdx,
                    isBusy = uiState.isBusy,
                    onOpenZone = { z ->
                        viewModel.selectTab(countTabIdx)
                        viewModel.openZone(z)
                    },
                    onGoTab = { viewModel.selectTab(it) },
                    onGenerateCurrentPos = { viewModel.generatePos("current_stock") },
                    onMarkBatch = { id, st -> viewModel.markExpiryBatch(id, st) },
                    onSeedZones = { viewModel.seedStarterZones() }
                )
                activeTabKey == StockTabKey.COUNT -> ZoneCountingTab(
                    uiState = uiState,
                    canManage = canManage,
                    onOpenZone = { viewModel.openZone(it) },
                    onCloseZone = { viewModel.closeZone() },
                    onStartManual = { viewModel.startManualSession() },
                    onAnalyzeAi = { viewModel.analyzePhotosWithAi() },
                    onRemovePhoto = { viewModel.removePhoto(it) },
                    onUpdateEdit = { id, fn -> viewModel.updateItemEdit(id, fn) },
                    onSaveSession = { complete -> viewModel.saveSession(complete) },
                    onSeedZones = { viewModel.seedStarterZones() },
                    onAddProductInZone = { zoneId ->
                        viewModel.clearDialogError()
                        editingProduct = null
                        defaultProductZoneId = zoneId
                        showProductDialog = true
                    },
                    viewModel = viewModel
                )
                activeTabKey == StockTabKey.EXPIRY -> ExpiryTab(
                    batches = uiState.expiryBatches,
                    onMarkBatch = { id, st -> viewModel.markExpiryBatch(id, st) }
                )
                activeTabKey == StockTabKey.DELIVERIES -> DeliveriesTab(
                    deliveries = uiState.deliveries,
                    canRecord = uiState.suppliers.isNotEmpty() && uiState.products.isNotEmpty(),
                    onOpenNewDelivery = {
                        viewModel.clearDialogError()
                        viewModel.clearPrefillDeliveryPo()
                        showDeliveryDialog = true
                    }
                )
                activeTabKey == StockTabKey.ORDERS -> PurchaseOrdersTab(
                    orders = uiState.purchaseOrders,
                    isBusy = uiState.isBusy,
                    onGenerateToday = { viewModel.generatePos("today_sessions") },
                    onGenerateShortfall = { viewModel.generatePos("current_stock") },
                    onUpdateStatus = { id, st -> viewModel.updatePoStatus(id, st) },
                    onDelete = { id -> viewModel.deletePo(id) },
                    onReceive = { po ->
                        viewModel.openDeliveryWithPo(po)
                        if (canStock) viewModel.selectTab(deliveriesTabIdx)
                    }
                )
                activeTabKey == StockTabKey.SETUP -> SetupAndTeamTab(
                    uiState = uiState,
                    onSelectSubTab = { viewModel.selectSetupSubTab(it) },
                    onSeedZones = { viewModel.seedStarterZones() },
                    onAddZone = { viewModel.clearDialogError(); editingZone = null; showZoneDialog = true },
                    onEditZone = { viewModel.clearDialogError(); editingZone = it; showZoneDialog = true },
                    onDeleteZone = { viewModel.deleteZone(it) },
                    onAddSupplier = { viewModel.clearDialogError(); editingSupplier = null; showSupplierDialog = true },
                    onEditSupplier = { viewModel.clearDialogError(); editingSupplier = it; showSupplierDialog = true },
                    onDeleteSupplier = { viewModel.deleteSupplier(it) },
                    onAddProduct = {
                        viewModel.clearDialogError()
                        editingProduct = null
                        defaultProductZoneId = null
                        showProductDialog = true
                    },
                    onEditProduct = {
                        viewModel.clearDialogError()
                        editingProduct = it
                        defaultProductZoneId = null
                        showProductDialog = true
                    },
                    onDeleteProduct = { viewModel.deleteProduct(it) },
                    onToggleTeam = { uid, en, zones -> viewModel.toggleTeamAccess(uid, en, zones) }
                )
            }
        }
    }

    if (showZoneDialog) {
        StockZoneDialog(
            initial = editingZone,
            isSaving = uiState.isBusy,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onDismiss = { showZoneDialog = false; viewModel.clearDialogError() },
            onSave = { body ->
                viewModel.saveZone(editingZone?.id, body) {
                    showZoneDialog = false
                }
            }
        )
    }

    if (showSupplierDialog) {
        StockSupplierDialog(
            initial = editingSupplier,
            isSaving = uiState.isBusy,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onDismiss = { showSupplierDialog = false; viewModel.clearDialogError() },
            onSave = { body ->
                viewModel.saveSupplier(editingSupplier?.id, body) {
                    showSupplierDialog = false
                }
            }
        )
    }

    if (showProductDialog) {
        StockProductDialog(
            initial = editingProduct,
            zones = uiState.zones,
            suppliers = uiState.suppliers,
            defaultZoneId = defaultProductZoneId,
            isSaving = uiState.isBusy,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onDismiss = { showProductDialog = false; viewModel.clearDialogError() },
            onSave = { body ->
                viewModel.saveProduct(editingProduct?.id, body) {
                    showProductDialog = false
                    defaultProductZoneId = null
                }
            }
        )
    }

    if (showDeliveryDialog) {
        StockDeliveryDialog(
            suppliers = uiState.suppliers,
            products = uiState.products,
            zones = uiState.zones,
            openPos = uiState.purchaseOrders.filter { it.status != "received" },
            prefillPo = uiState.prefillDeliveryPo,
            canPurchase = canPurchase,
            invoicePhotos = uiState.invoicePhotos,
            isAnalyzingInvoice = uiState.isAnalyzingInvoice,
            invoiceAnalysis = uiState.invoiceAnalysis,
            isSaving = uiState.isBusy,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onReportError = { msg -> viewModel.setDialogErrorMessage(msg) },
            onAddInvoicePhotos = { ctx, uris -> viewModel.addInvoicePhotoUris(ctx, uris) },
            onRemoveInvoicePhoto = { id -> viewModel.removeInvoicePhoto(id) },
            onAnalyzeInvoice = { viewModel.analyzeInvoiceWithAi() },
            onQuickCreateProduct = { body, onCreated -> viewModel.quickCreateProductForInvoice(body, onCreated) },
            onDismiss = {
                showDeliveryDialog = false
                viewModel.clearInvoiceStaging()
                viewModel.clearPrefillDeliveryPo()
            },
            onSubmit = { body ->
                viewModel.submitDelivery(body) {
                    viewModel.clearInvoiceStaging()
                    showDeliveryDialog = false
                }
            }
        )
    }
}

@Composable
private fun OverviewExecutiveTab(
    dashboard: StockDashboardApi?,
    expiryBatches: List<ExpiryBatchApi>,
    auditEntries: List<StockAuditEntryApi>,
    canPurchase: Boolean,
    expiryTabIdx: Int,
    isBusy: Boolean,
    onOpenZone: (StockZoneApi) -> Unit,
    onGoTab: (Int) -> Unit,
    onGenerateCurrentPos: () -> Unit,
    onMarkBatch: (String, String) -> Unit,
    onSeedZones: () -> Unit
) {
    val lowItems = dashboard?.lowStockItems.orEmpty()
    val urgentExpiries = expiryBatches.filter { it.expiryStatus == "expired" || it.expiryStatus == "expiring_soon" }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Executive KPI row
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ExecKpiCard(
                    title = t("Abaixo do Mín.", "Below Min Stock"),
                    value = "${dashboard?.lowStockCount ?: 0}",
                    color = if ((dashboard?.lowStockCount ?: 0) > 0) AccentRed else AccentEmerald,
                    modifier = Modifier.weight(1f)
                )
                if (canPurchase) {
                    ExecKpiCard(
                        title = t("Reposição Est.", "Est. Restock"),
                        value = formatMoney(dashboard?.restockEstimatedTotal ?: 0.0),
                        color = AccentOrange,
                        modifier = Modifier.weight(1f)
                    )
                }
                ExecKpiCard(
                    title = t("Vencendo ≤3d", "Expiring ≤3d"),
                    value = "${(dashboard?.expirySummary?.expiredCount ?: 0) + (dashboard?.expirySummary?.expiringSoonCount ?: 0)}",
                    color = if ((dashboard?.expirySummary?.expiredCount ?: 0) > 0) AccentRed else AccentAmber,
                    modifier = Modifier.weight(1f)
                )
                if (canPurchase) {
                    ExecKpiCard(
                        title = t("POs Abertos", "Open POs"),
                        value = "${dashboard?.openPoCount ?: 0}",
                        color = AccentSky,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Urgent purchase / restock recommendations
        item {
            SectionTitleRow(
                title = if (canPurchase) t("O que precisa comprar agora", "Actionable Restock & Purchasing")
                else t("Itens abaixo do mínimo", "Low Stock Items"),
                actionLabel = if (canPurchase && lowItems.any { it.qtdPedidoSugerida > 0 }) t("Gerar POs", "Generate POs") else null,
                actionEnabled = !isBusy,
                onAction = onGenerateCurrentPos
            )
        }

        if (lowItems.isEmpty()) {
            item {
                InfoBannerCard(
                    text = t("Tudo certo! Nenhum item abaixo do mínimo ou precisando reposição.", "All clear! No items below minimum or needing restock."),
                    accent = AccentEmerald
                )
            }
        } else {
            items(lowItems.take(15), key = { it.produtoId }) { item ->
                RestockNeedCard(item = item, showCost = canPurchase)
            }
        }

        // Urgent expiry warnings
        if (urgentExpiries.isNotEmpty()) {
            item {
                SectionTitleRow(
                    title = t("Atenção: Validades Críticas", "Critical Expiry Alerts"),
                    actionLabel = t("Ver todas →", "View all →"),
                    onAction = { onGoTab(expiryTabIdx) }
                )
            }
            items(urgentExpiries.take(8), key = { it.id }) { batch ->
                ExpiryBatchCard(batch = batch, onMark = onMarkBatch)
            }
        }

        // Zones status overview
        item {
            SectionTitleRow(
                title = t("Áreas de Estoque Hoje", "Storage Zones Today"),
                actionLabel = if (dashboard?.zones.isNullOrEmpty()) t("Criar 5 Zonas", "Seed 5 Zones") else null,
                actionEnabled = !isBusy,
                onAction = onSeedZones
            )
        }
        items(dashboard?.zones.orEmpty(), key = { it.id }) { z ->
            ZoneSummaryRowCard(zone = z, onClick = { onOpenZone(z) })
        }

        // Responsibility / Audit log
        item {
            SectionTitleRow(
                title = t("Responsabilidade & Auditoria (Quem fez)", "Responsibility & Audit Trail"),
                actionLabel = null,
                onAction = {}
            )
        }
        if (auditEntries.isEmpty()) {
            item {
                InfoBannerCard(
                    text = t("Nenhuma movimentação registrada ainda.", "No stock activity recorded yet."),
                    accent = Color.Gray
                )
            }
        } else {
            items(auditEntries.take(25), key = { it.id }) { entry ->
                AuditEntryRow(entry = entry)
            }
        }
    }
}

@Composable
private fun ZoneCountingTab(
    uiState: StockManagementUiState,
    canManage: Boolean,
    onOpenZone: (StockZoneApi) -> Unit,
    onCloseZone: () -> Unit,
    onStartManual: () -> Unit,
    onAnalyzeAi: () -> Unit,
    onRemovePhoto: (String) -> Unit,
    onUpdateEdit: (String, (StockItemEditDraft) -> StockItemEditDraft) -> Unit,
    onSaveSession: (Boolean) -> Unit,
    onSeedZones: () -> Unit,
    onAddProductInZone: (String) -> Unit,
    viewModel: StockManagementViewModel
) {
    val rawActiveZone = uiState.activeZone
    val activeZone = rawActiveZone?.let { az -> uiState.zones.firstOrNull { it.id == az.id } ?: az }
    val context = LocalContext.current
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.addPhotoUris(context, uris)
    }

    var zoneOrProductQuery by remember { mutableStateOf("") }
    var pendingSearchForZone by remember { mutableStateOf("") }
    var sessionItemQuery by remember(activeZone?.id) {
        mutableStateOf(pendingSearchForZone).also { pendingSearchForZone = "" }
    }
    var onlyUnconfirmed by remember(activeZone?.id) { mutableStateOf(false) }

    if (activeZone == null) {
        val q = zoneOrProductQuery.trim()
        val matchingZones = remember(uiState.zones, q) {
            if (q.isEmpty()) uiState.zones
            else uiState.zones.filter { it.nome.contains(q, ignoreCase = true) || (it.descricao?.contains(q, ignoreCase = true) == true) }
        }
        val matchingProducts = remember(uiState.products, uiState.zones, q) {
            if (q.isEmpty()) emptyList()
            else uiState.products.filter { p ->
                p.nome.contains(q, ignoreCase = true) ||
                    p.codigoTag.contains(q, ignoreCase = true) ||
                    (p.marca?.contains(q, ignoreCase = true) == true) ||
                    (p.zonaNome?.contains(q, ignoreCase = true) == true)
            }.take(40)
        }

        Column(Modifier.fillMaxSize()) {
            if (uiState.zones.isNotEmpty()) {
                OutlinedTextField(
                    value = zoneOrProductQuery,
                    onValueChange = { zoneOrProductQuery = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AccentSky) },
                    trailingIcon = {
                        if (zoneOrProductQuery.isNotEmpty()) {
                            IconButton(onClick = { zoneOrProductQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = null, tint = Color.LightGray)
                            }
                        }
                    },
                    placeholder = {
                        Text(
                            t("Buscar produto cadastrado (nome, marca, tag) ou zona...", "Search registered product (name, brand, tag) or zone..."),
                            fontSize = 13.sp
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (uiState.zones.isEmpty()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(t("Nenhuma zona de estoque", "No stock zones yet"), color = Color.White, fontWeight = FontWeight.Bold)
                                Button(
                                    onClick = onSeedZones,
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange)
                                ) {
                                    Text(t("Criar 5 Zonas Padrão", "Create 5 Starter Zones"), color = Color.White)
                                }
                            }
                        }
                    }
                } else {
                    if (q.isNotEmpty() && matchingProducts.isNotEmpty()) {
                        item {
                            Text(
                                t("Produtos encontrados (${matchingProducts.size})", "Matching products (${matchingProducts.size})"),
                                color = AccentOrange,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                        items(matchingProducts, key = { "prod_${it.id}" }) { prod ->
                            val targetZone = uiState.zones.firstOrNull { it.id == prod.zonaId }
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF252B36))) {
                                Row(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("[${prod.codigoTag}] ${prod.nome}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text(
                                            "${prod.zonaNome ?: targetZone?.nome ?: ""} · ${t("Atual", "Stock")}: ${formatNum(prod.estoqueAtual)} ${prod.unidadeContagem}",
                                            color = Color.LightGray,
                                            fontSize = 12.sp
                                        )
                                    }
                                    if (targetZone != null) {
                                        Button(
                                            onClick = {
                                                pendingSearchForZone = prod.nome
                                                onOpenZone(targetZone)
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = AccentSky)
                                        ) {
                                            Text(t("Contar →", "Count →"), color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (matchingZones.isNotEmpty()) {
                        if (q.isNotEmpty()) {
                            item {
                                Text(
                                    t("Zonas", "Zones"),
                                    color = AccentSky,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                        items(matchingZones, key = { it.id }) { z ->
                            ZoneSummaryRowCard(zone = z, onClick = { onOpenZone(z) })
                        }
                    } else if (matchingProducts.isEmpty()) {
                        item {
                            InfoBannerCard(
                                text = t("Nenhum produto ou zona encontrada para \"$q\".", "No products or zones matching \"$q\"."),
                                accent = Color.Gray
                            )
                        }
                    }
                }
            }
        }
        return
    }

    val detail = uiState.sessionDetail
    val itemsList = detail?.items.orEmpty()
    val zoneHasProducts = activeZone.totalProdutos > 0 || uiState.products.any { it.zonaId == activeZone.id }

    Column(Modifier.fillMaxSize()) {
        // Active Zone header bar
        Surface(color = Color(0xFF252B36), modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onCloseZone) {
                        Text(t("← Zonas", "← Zones"), color = Color.White)
                    }
                    Column {
                        Text(activeZone.nome, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        detail?.lastCompletedAt?.let {
                            Text(
                                "${detail.lastCompletedBy ?: ""} · ${it.take(16).replace('T', ' ')}",
                                color = Color.LightGray,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { galleryLauncher.launch(arrayOf("image/*")) },
                        enabled = !uiState.isBusy && zoneHasProducts && uiState.selectedPhotos.size < 4
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp), tint = AccentSky)
                        Spacer(Modifier.width(6.dp))
                        Text(t("Fotos (${uiState.selectedPhotos.size}/4)", "Photos (${uiState.selectedPhotos.size}/4)"), color = AccentSky)
                    }
                    if (uiState.selectedPhotos.isNotEmpty()) {
                        Button(
                            onClick = onAnalyzeAi,
                            enabled = !uiState.isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald)
                        ) {
                            Text(t("Analisar IA", "Analyse AI"), color = Color.White)
                        }
                    }
                }
            }
        }

        if (uiState.selectedPhotos.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                uiState.selectedPhotos.forEachIndexed { idx, ph ->
                    InputChip(
                        selected = true,
                        onClick = { onRemovePhoto(ph.id) },
                        label = { Text(t("Foto ${idx + 1} ×", "Photo ${idx + 1} ×")) }
                    )
                }
            }
        }

        if (itemsList.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!zoneHasProducts) {
                        Icon(Icons.Default.Inventory2, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(40.dp))
                        Text(
                            t("Esta zona ainda não possui produtos cadastrados.", "This zone has no registered products yet."),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            if (canManage) {
                                t("Cadastre os itens desta zona primeiro para liberar a contagem manual e por IA.", "Add products to this zone first to unlock manual and AI stocktake.")
                            } else {
                                t("Peça ao Admin ou Gerente para cadastrar os produtos desta zona em Cadastro (Setup).", "Ask an Admin or Manager to register products for this zone in Setup.")
                            },
                            color = Color.LightGray,
                            fontSize = 13.sp
                        )
                        if (canManage) {
                            Button(
                                onClick = { onAddProductInZone(activeZone.id) },
                                enabled = !uiState.isBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(t("Cadastrar Produto nesta Zona", "Add Product to this Zone"), color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Text(t("Escolha contar manualmente ou enviar fotos da prateleira para a IA.", "Count manually or attach shelf photos for AI Vision."), color = Color.LightGray)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onStartManual,
                                enabled = !uiState.isBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange)
                            ) {
                                Text(t("Iniciar Contagem Manual", "Start Manual Count"), color = Color.White)
                            }
                            OutlinedButton(
                                onClick = { galleryLauncher.launch(arrayOf("image/*")) },
                                enabled = !uiState.isBusy
                            ) {
                                Text(t("Selecionar Fotos", "Choose Photos"), color = AccentSky)
                            }
                        }
                    }
                }
            }
        } else {
            val sq = sessionItemQuery.trim()
            val filteredItems = remember(itemsList, sq, onlyUnconfirmed, uiState.edits) {
                itemsList.filter { item ->
                    val matchesQuery = sq.isEmpty() ||
                        item.nome.contains(sq, ignoreCase = true) ||
                        item.codigoTag.contains(sq, ignoreCase = true)
                    val isConfirmed = uiState.edits[item.itemId]?.confirmed == true
                    matchesQuery && (!onlyUnconfirmed || !isConfirmed)
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = sessionItemQuery,
                    onValueChange = { sessionItemQuery = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AccentSky) },
                    trailingIcon = {
                        if (sessionItemQuery.isNotEmpty()) {
                            IconButton(onClick = { sessionItemQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = null, tint = Color.LightGray)
                            }
                        }
                    },
                    placeholder = { Text(t("Buscar produto ou código Tag...", "Search product or tag code..."), fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = onlyUnconfirmed,
                    onClick = { onlyUnconfirmed = !onlyUnconfirmed },
                    label = { Text(t("Pendentes", "Pending")) }
                )
            }

            if (sq.isNotEmpty() || onlyUnconfirmed) {
                Text(
                    t("Mostrando ${filteredItems.size} de ${itemsList.size} itens", "Showing ${filteredItems.size} of ${itemsList.size} items"),
                    color = Color.LightGray,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (filteredItems.isEmpty()) {
                    item {
                        InfoBannerCard(
                            text = t("Nenhum item correspondente na contagem.", "No matching items in this count."),
                            accent = Color.Gray
                        )
                    }
                } else {
                    items(filteredItems, key = { it.itemId }) { item ->
                        val draft = uiState.edits[item.itemId] ?: StockItemEditDraft()
                        ReviewSessionItemCard(
                            item = item,
                            draft = draft,
                            onChange = { updater -> onUpdateEdit(item.itemId, updater) }
                        )
                    }
                }
            }

            // Sticky save / complete footer
            Surface(color = Color(0xFF181B22), tonalElevation = 8.dp) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { onSaveSession(false) },
                        enabled = !uiState.isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(t("Salvar Rascunho", "Save Draft"), color = Color.White)
                    }
                    Button(
                        onClick = { onSaveSession(true) },
                        enabled = !uiState.isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(t("Finalizar Contagem", "Complete Stocktake"), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpiryTab(
    batches: List<ExpiryBatchApi>,
    onMarkBatch: (String, String) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (batches.isEmpty()) {
            item {
                InfoBannerCard(
                    text = t("Nenhum lote com validade pendente.", "No active batches with expiry dates."),
                    accent = AccentEmerald
                )
            }
        } else {
            items(batches, key = { it.id }) { batch ->
                ExpiryBatchCard(batch = batch, onMark = onMarkBatch)
            }
        }
    }
}

@Composable
private fun DeliveriesTab(
    deliveries: List<DeliveryApi>,
    canRecord: Boolean,
    onOpenNewDelivery: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Button(
                onClick = onOpenNewDelivery,
                enabled = canRecord,
                colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Default.LocalShipping, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text(t("+ Registrar Nova Entrega de Fornecedor", "+ Record Supplier Delivery"), color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        if (deliveries.isEmpty()) {
            item {
                InfoBannerCard(
                    text = t("Nenhuma entrega registrada ainda.", "No supplier deliveries recorded yet."),
                    accent = Color.Gray
                )
            }
        } else {
            items(deliveries, key = { it.id }) { d ->
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(d.fornecedorNome, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(d.recebidoEm.take(16).replace('T', ' '), color = Color.LightGray, fontSize = 12.sp)
                        }
                        Text(
                            listOfNotNull(
                                d.recebidoPorNome?.let { t("Recebido por $it", "Received by $it") },
                                d.notaEntrega?.let { "#$it" },
                                d.temperaturaC?.let { "${it}°C" }
                            ).joinToString(" · "),
                            color = Color.LightGray,
                            fontSize = 12.sp
                        )
                        d.itens.forEach { li ->
                            Text(
                                "• [${li.codigoTag}] ${li.nome}: +${formatNum(li.qtdRecebidaContagem)} ${li.unidadeContagem}" +
                                    (li.dataValidade?.let { " · val. $it" } ?: "") +
                                    " (${li.condicao.uppercase()})",
                                color = if (li.condicao == "rejected") AccentRed else Color(0xFFA7F3D0),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PurchaseOrdersTab(
    orders: List<PurchaseOrderApi>,
    isBusy: Boolean,
    onGenerateToday: () -> Unit,
    onGenerateShortfall: () -> Unit,
    onUpdateStatus: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onReceive: (PurchaseOrderApi) -> Unit
) {
    val context = LocalContext.current
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onGenerateToday,
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(t("Gerar PO da Contagem Hoje", "Generate from Today's Count"), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onGenerateShortfall,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(t("Gerar PO do Saldo Faltante", "Generate from Live Shortfall"), color = AccentSky, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (orders.isEmpty()) {
            item {
                InfoBannerCard(
                    text = t("Nenhum pedido de compra ainda.", "No purchase orders yet."),
                    accent = Color.Gray
                )
            }
        } else {
            items(orders, key = { it.id }) { po ->
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text(po.fornecedorNome, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text(
                                    "${po.createdAt.take(16).replace('T', ' ')} · ${po.criadoPorNome ?: ""}",
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                            }
                            StatusPill(
                                label = po.status.uppercase(),
                                color = when (po.status) {
                                    "received", "sent" -> AccentEmerald
                                    "approved" -> AccentSky
                                    else -> AccentAmber
                                }
                            )
                        }

                        po.itens.forEach { l ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("[${l.codigoTag}] ${l.nome}", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                Text(
                                    "${formatNum(l.qtdPedida)} ${l.unidadePedido} · ${formatMoney(l.totalLinha)}",
                                    color = Color.LightGray,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        HorizontalDivider(color = Color(0xFF2D3340))

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${t("Total", "Total")}: ${formatMoney(po.totalEstimado)}",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (po.status == "draft") {
                                    Button(
                                        onClick = { onUpdateStatus(po.id, "approved") },
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentSky)
                                    ) { Text(t("Aprovar", "Approve"), color = Color.White) }
                                }
                                if (po.status == "draft" || po.status == "approved") {
                                    Button(
                                        onClick = { onUpdateStatus(po.id, "sent") },
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange)
                                    ) { Text(t("Enviado", "Mark Sent"), color = Color.White) }
                                }
                                if (po.status != "received") {
                                    OutlinedButton(onClick = { onReceive(po) }) {
                                        Text(t("Receber", "Receive"), color = AccentEmerald)
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(onClick = { copyPoToClipboard(context, po) }) {
                                Text(t("Copiar Pedido", "Copy Order"), color = AccentSky)
                            }
                            po.fornecedorEmail?.takeIf { it.isNotBlank() }?.let { email ->
                                TextButton(onClick = {
                                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
                                        putExtra(Intent.EXTRA_SUBJECT, "Purchase Order — ${po.fornecedorNome}")
                                        putExtra(Intent.EXTRA_TEXT, buildPoPlainText(po))
                                    }
                                    runCatching { context.startActivity(intent) }
                                }) {
                                    Text(t("E-mail", "Email"), color = Color.White)
                                }
                            }
                            if (po.status == "draft") {
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { onDelete(po.id) }) {
                                    Text(t("Excluir", "Delete"), color = AccentRed)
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
private fun SetupAndTeamTab(
    uiState: StockManagementUiState,
    onSelectSubTab: (Int) -> Unit,
    onSeedZones: () -> Unit,
    onAddZone: () -> Unit,
    onEditZone: (StockZoneApi) -> Unit,
    onDeleteZone: (String) -> Unit,
    onAddSupplier: () -> Unit,
    onEditSupplier: (StockSupplierApi) -> Unit,
    onDeleteSupplier: (String) -> Unit,
    onAddProduct: () -> Unit,
    onEditProduct: (StockProductApi) -> Unit,
    onDeleteProduct: (String) -> Unit,
    onToggleTeam: (String, Boolean, List<String>?) -> Unit
) {
    var setupProdQuery by remember { mutableStateOf("") }
    val setupProdSq = setupProdQuery.trim()
    val filteredSetupProducts = remember(uiState.products, setupProdSq) {
        if (setupProdSq.isEmpty()) uiState.products
        else uiState.products.filter { p ->
            p.nome.contains(setupProdSq, ignoreCase = true) ||
                p.codigoTag.contains(setupProdSq, ignoreCase = true) ||
                (p.marca?.contains(setupProdSq, ignoreCase = true) == true) ||
                (p.zonaNome?.contains(setupProdSq, ignoreCase = true) == true)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                t("Zonas", "Zones"),
                t("Fornecedores", "Suppliers"),
                t("Produtos", "Products"),
                t("Equipe", "Team Access")
            ).forEachIndexed { idx, lbl ->
                FilterChip(
                    selected = uiState.setupSubTab == idx,
                    onClick = { onSelectSubTab(idx) },
                    label = { Text(lbl) }
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (uiState.setupSubTab) {
                0 -> {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onAddZone, colors = ButtonDefaults.buttonColors(containerColor = AccentOrange), modifier = Modifier.weight(1f)) {
                                Text(t("+ Nova Zona", "+ New Zone"), color = Color.White)
                            }
                            if (uiState.zones.isEmpty()) {
                                OutlinedButton(onClick = onSeedZones, modifier = Modifier.weight(1f)) {
                                    Text(t("Criar 5 Zonas", "Seed 5 Zones"), color = AccentSky)
                                }
                            }
                        }
                    }
                    items(uiState.zones, key = { it.id }) { z ->
                        Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(z.nome, color = Color.White, fontWeight = FontWeight.Bold)
                                    Text("${z.totalProdutos} ${t("produtos", "products")}", color = Color.LightGray, fontSize = 12.sp)
                                }
                                IconButton(onClick = { onEditZone(z) }) { Icon(Icons.Default.Edit, contentDescription = null, tint = AccentOrange) }
                                IconButton(onClick = { onDeleteZone(z.id) }) { Icon(Icons.Default.Delete, contentDescription = null, tint = AccentRed) }
                            }
                        }
                    }
                }
                1 -> {
                    item {
                        Button(onClick = onAddSupplier, colors = ButtonDefaults.buttonColors(containerColor = AccentOrange), modifier = Modifier.fillMaxWidth()) {
                            Text(t("+ Novo Fornecedor", "+ New Supplier"), color = Color.White)
                        }
                    }
                    items(uiState.suppliers, key = { it.id }) { s ->
                        Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(s.nome, color = Color.White, fontWeight = FontWeight.Bold)
                                    Text(listOfNotNull(s.email, s.telefone, "${s.prazoDias}d").joinToString(" · "), color = Color.LightGray, fontSize = 12.sp)
                                }
                                IconButton(onClick = { onEditSupplier(s) }) { Icon(Icons.Default.Edit, contentDescription = null, tint = AccentOrange) }
                                IconButton(onClick = { onDeleteSupplier(s.id) }) { Icon(Icons.Default.Delete, contentDescription = null, tint = AccentRed) }
                            }
                        }
                    }
                }
                2 -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onAddProduct,
                                enabled = uiState.zones.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(t("+ Novo Produto de Estoque", "+ New Stock Product"), color = Color.White)
                            }
                            if (uiState.products.isNotEmpty()) {
                                OutlinedTextField(
                                    value = setupProdQuery,
                                    onValueChange = { setupProdQuery = it },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AccentSky) },
                                    trailingIcon = {
                                        if (setupProdQuery.isNotEmpty()) {
                                            IconButton(onClick = { setupProdQuery = "" }) {
                                                Icon(Icons.Default.Close, contentDescription = null, tint = Color.LightGray)
                                            }
                                        }
                                    },
                                    placeholder = { Text(t("Buscar produto (nome, tag, marca, zona)...", "Search product (name, tag, brand, zone)..."), fontSize = 13.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    items(filteredSetupProducts, key = { it.id }) { p ->
                        Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("[${p.codigoTag}] ${p.nome}", color = Color.White, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${p.zonaNome ?: ""} · ${formatNum(p.estoqueAtual)} / ${formatNum(p.estoqueAlvo)} ${p.unidadeContagem} · ${formatMoney(p.custoUnitario)}/${p.unidadePedido}",
                                        color = Color.LightGray,
                                        fontSize = 12.sp
                                    )
                                }
                                IconButton(onClick = { onEditProduct(p) }) { Icon(Icons.Default.Edit, contentDescription = null, tint = AccentOrange) }
                                IconButton(onClick = { onDeleteProduct(p.id) }) { Icon(Icons.Default.Delete, contentDescription = null, tint = AccentRed) }
                            }
                        }
                    }
                }
                else -> {
                    val callerPerfil = AppLocaleManager.current.userPerfil
                    item {
                        Text(
                            t(
                                "Admin e Gerente sempre têm acesso total. Ative abaixo quais funcionários podem contar estoque e escolha suas zonas permitidas.",
                                "Admins and Managers always have full access. Enable staff below and select their allowed stock zones."
                            ),
                            color = Color.LightGray,
                            fontSize = 13.sp
                        )
                    }
                    items(uiState.team, key = { it.id }) { member ->
                        val isLockedAdmin = callerPerfil == "gerente" && member.perfil == "admin"
                        val hasAllZones = "*" in member.estoqueZonasPermitidas
                        Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(member.nome, color = Color.White, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${member.cargoNome?.takeIf { it.isNotBlank() } ?: getPerfilLabel(member.perfil)} · ${member.email}",
                                            color = Color.LightGray,
                                            fontSize = 12.sp
                                        )
                                    }
                                    if (member.alwaysAllowed) {
                                        StatusPill(label = t("SEMPRE ATIVO", "ALWAYS ON"), color = AccentEmerald)
                                    } else {
                                        Switch(
                                            checked = member.acessoEstoque,
                                            enabled = !isLockedAdmin,
                                            onCheckedChange = {
                                                onToggleTeam(member.id, it, member.estoqueZonasPermitidas)
                                            },
                                            colors = SwitchDefaults.colors(checkedTrackColor = AccentSky)
                                        )
                                    }
                                }
                                if (isLockedAdmin) {
                                    Text(
                                        t("Apenas Admin altera permissões de Admin", "Only Admin can edit another Admin"),
                                        color = Color.Gray,
                                        fontSize = 11.sp
                                    )
                                } else if (!member.alwaysAllowed && member.acessoEstoque) {
                                    Text(
                                        t("Zonas permitidas:", "Allowed zones:"),
                                        color = Color.LightGray,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Row(
                                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilterChip(
                                            selected = hasAllZones,
                                            onClick = {
                                                val next = if (hasAllZones) emptyList() else listOf("*")
                                                onToggleTeam(member.id, true, next)
                                            },
                                            label = { Text(t("Todas as Zonas", "All Zones")) }
                                        )
                                        uiState.zones.forEach { z ->
                                            val zSelected = !hasAllZones && z.id in member.estoqueZonasPermitidas
                                            FilterChip(
                                                selected = zSelected,
                                                onClick = {
                                                    val explicit = member.estoqueZonasPermitidas.filter { it != "*" }
                                                    val next = if (z.id in explicit) explicit - z.id else explicit + z.id
                                                    onToggleTeam(member.id, true, next)
                                                },
                                                label = { Text(z.nome) }
                                            )
                                        }
                                    }
                                    if (!hasAllZones && member.estoqueZonasPermitidas.isEmpty()) {
                                        Text(
                                            t("Nenhuma zona selecionada (o usuário verá 0 zonas)", "No zones selected (user sees 0 zones)"),
                                            color = AccentAmber,
                                            fontSize = 11.sp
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

@Composable
private fun ReviewSessionItemCard(
    item: StockSessionItemApi,
    draft: StockItemEditDraft,
    onChange: ((StockItemEditDraft) -> StockItemEditDraft) -> Unit
) {
    val total = max(0.0, draft.closed + draft.open + draft.hidden)
    val needed = max(0.0, (item.estoqueAlvo + item.margemSeguranca) - total)
    val factor = if (item.fatorConversao > 0) item.fatorConversao else 1.0
    val orderQty = if (needed > 0.0) {
        val raw = needed / factor
        if (item.arredondarPedido) ceil((raw * 1e6).roundToInt() / 1e6) else ceil(raw * 100.0) / 100.0
    } else 0.0
    val borderCol = when {
        draft.confirmed -> AccentEmerald
        item.status == "needs_review" -> AccentAmber
        else -> Color(0xFF2D3340)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        border = BorderStroke(1.dp, borderCol)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("[${item.codigoTag}] ${item.nome}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        t("Saldo anterior: ${formatNum(item.estoqueAtual)} ${item.unidadeContagem}", "Prev stock: ${formatNum(item.estoqueAtual)} ${item.unidadeContagem}") +
                            (item.aiConfianca?.let { " · IA ${(it * 100).roundToInt()}%" } ?: ""),
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                }
                FilterChip(
                    selected = draft.confirmed,
                    onClick = { onChange { it.copy(confirmed = !it.confirmed) } },
                    label = { Text(t("Confirmado", "Confirmed")) }
                )
            }

            item.aiEvidencia?.takeIf { it.isNotBlank() }?.let {
                Text("“$it”", color = Color(0xFF9CA3AF), fontSize = 12.sp)
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StepperField(
                    label = "${t("Fechadas", "Closed")} (${item.unidadeContagem})",
                    value = draft.closed,
                    onStep = { d -> onChange { it.copy(closed = max(0.0, it.closed + d)) } }
                )
                StepperField(
                    label = t("Escondidas atrás", "Hidden behind"),
                    value = draft.hidden,
                    onStep = { d -> onChange { it.copy(hidden = max(0.0, it.hidden + d)) } }
                )
            }

            if (item.permiteFracaoAberta) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Aberta:", "Open:"), color = Color.LightGray, fontSize = 12.sp)
                    listOf(0.0, 0.25, 0.5, 0.75).forEach { frac ->
                        FilterChip(
                            selected = kotlin.math.abs(draft.open - frac) < 0.01,
                            onClick = { onChange { it.copy(open = frac) } },
                            label = { Text(frac.toString()) }
                        )
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Total: ${formatNum(total)} ${item.unidadeContagem}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                if (orderQty > 0) {
                    Text(
                        t("Sugestão: ${formatNum(orderQty)} ${item.unidadePedido} (${formatMoney(orderQty * item.custoUnitario)})", "Order: ${formatNum(orderQty)} ${item.unidadePedido} (${formatMoney(orderQty * item.custoUnitario)})"),
                        color = AccentAmber,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                } else {
                    Text(t("Estoque OK", "Stock OK"), color = AccentEmerald, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun StepperField(label: String, value: Double, onStep: (Double) -> Unit) {
    Column {
        Text(label, color = Color.LightGray, fontSize = 11.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { onStep(-1.0) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text("−", color = Color.White) }
            Text(formatNum(value), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.widthIn(min = 28.dp))
            OutlinedButton(onClick = { onStep(1.0) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text("+", color = Color.White) }
        }
    }
}

@Composable
private fun ExecKpiCard(title: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.14f)),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, color = Color.LightGray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SectionTitleRow(
    title: String,
    actionLabel: String?,
    actionEnabled: Boolean = true,
    onAction: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = AccentOrange, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (actionLabel != null) {
            TextButton(onClick = onAction, enabled = actionEnabled) {
                Text(actionLabel, color = AccentSky, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RestockNeedCard(item: StockRestockNeedApi, showCost: Boolean) {
    val accent = if (item.belowMin) AccentRed else AccentAmber
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("[${item.codigoTag}] ${item.nome}", color = Color.White, fontWeight = FontWeight.Bold)
                if (showCost) {
                    Text(
                        "${item.zonaNome} · ${item.fornecedorNome ?: t("Sem fornecedor", "No supplier")}",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                } else {
                    Text(item.zonaNome, color = Color.LightGray, fontSize = 12.sp)
                }
                Text(
                    t(
                        "Atual: ${formatNum(item.estoqueAtual)} ${item.unidadeContagem} · Mín: ${formatNum(item.estoqueMinimo)} · Alvo: ${formatNum(item.estoqueAlvo)}",
                        "Current: ${formatNum(item.estoqueAtual)} ${item.unidadeContagem} · Min: ${formatNum(item.estoqueMinimo)} · Target: ${formatNum(item.estoqueAlvo)}"
                    ),
                    color = if (item.belowMin) Color(0xFFFCA5A5) else Color(0xFFFDE68A),
                    fontSize = 12.sp
                )
            }
            if (showCost) {
                Column(horizontalAlignment = Alignment.End) {
                    if (item.qtdPedidoSugerida > 0) {
                        Text(
                            "${t("Pedir", "Order")} ${formatNum(item.qtdPedidoSugerida)} ${item.unidadePedido}",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(formatMoney(item.custoEstimado), color = AccentAmber, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpiryBatchCard(batch: ExpiryBatchApi, onMark: (String, String) -> Unit) {
    val badgeColor = when (batch.expiryStatus) {
        "expired" -> AccentRed
        "expiring_soon" -> AccentAmber
        "upcoming" -> AccentSky
        else -> AccentEmerald
    }
    val statusText = when {
        batch.daysRemaining < 0 -> t("VENCIDO", "EXPIRED")
        batch.daysRemaining == 0L -> t("VENCE HOJE", "EXPIRES TODAY")
        else -> t("${batch.daysRemaining}d", "${batch.daysRemaining}d left")
    }
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("[${batch.codigoTag}] ${batch.nome}", color = Color.White, fontWeight = FontWeight.Bold)
                Text(
                    "${batch.fornecedorNome} · ${formatNum(batch.qtdRecebidaContagem)} ${batch.unidadeContagem} · ${batch.dataValidade}",
                    color = Color.LightGray,
                    fontSize = 12.sp
                )
            }
            StatusPill(label = statusText, color = badgeColor)
            OutlinedButton(onClick = { onMark(batch.id, "consumed") }) { Text(t("Usado", "Used"), color = Color.White) }
            OutlinedButton(onClick = { onMark(batch.id, "discarded") }) { Text(t("Descartar", "Discard"), color = AccentRed) }
        }
    }
}

@Composable
private fun ZoneSummaryRowCard(zone: StockZoneApi, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(zone.nome, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    "${zone.totalProdutos} ${t("produtos", "products")}" +
                        (zone.sessaoHojePor?.let { " · $it" } ?: ""),
                    color = Color.LightGray,
                    fontSize = 12.sp
                )
            }
            if (zone.abaixoMinimo > 0) {
                StatusPill(label = "${zone.abaixoMinimo} ${t("baixo", "low")}", color = AccentRed)
                Spacer(Modifier.width(6.dp))
            }
            StatusPill(
                label = when (zone.sessaoHojeStatus) {
                    "completed" -> t("Concluído", "Done")
                    "draft" -> t("Rascunho", "Draft")
                    else -> t("Contar →", "Count →")
                },
                color = when (zone.sessaoHojeStatus) {
                    "completed" -> AccentEmerald
                    "draft" -> AccentAmber
                    else -> AccentSky
                }
            )
        }
    }
}

@Composable
private fun AuditEntryRow(entry: StockAuditEntryApi) {
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(entry.descricao, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    "${entry.usuarioNome ?: "Sistema"} (${entry.perfilUsuario ?: ""}) · ${entry.createdAt.take(16).replace('T', ' ')}",
                    color = Color.LightGray,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun InfoBannerCard(text: String, accent: Color) {
    Card(
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.14f)),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text, color = Color.White, modifier = Modifier.padding(14.dp), fontSize = 13.sp)
    }
}

@Composable
private fun StatusPill(label: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.18f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.55f))
    ) {
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

private fun formatNum(value: Double): String {
    val rounded = (value * 1000.0).roundToInt() / 1000.0
    return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
}

private fun buildPoPlainText(po: PurchaseOrderApi): String = buildString {
    appendLine("Purchase Order — ${po.fornecedorNome}")
    appendLine("Date: ${po.createdAt.take(16).replace('T', ' ')}")
    appendLine()
    po.itens.forEach { l ->
        appendLine("- [${l.codigoTag}] ${l.nome}: ${formatNum(l.qtdPedida)} ${l.unidadePedido}")
    }
    appendLine()
    appendLine("Estimated Total: ${po.totalEstimado}")
}

private fun copyPoToClipboard(context: Context, po: PurchaseOrderApi) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("PO", buildPoPlainText(po)))
}

