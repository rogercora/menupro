package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.AdminFinancialDashboardApi
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.ExpedienteAtualApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.StockDashboardApi
import com.menupro.mesadigital.repository.AuthRepository
import com.menupro.mesadigital.ui.components.ExecutiveFinancialPanel
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.manager.CloseDayDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import javax.inject.Inject
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Logout

data class AdminDashboardUiState(
    val expedienteAtual: ExpedienteAtualApi? = null,
    val financialDashboard: AdminFinancialDashboardApi? = null,
    val stockDashboard: StockDashboardApi? = null,
    val isNetworkOwner: Boolean = false,
    val isReturningToNetwork: Boolean = false,
    val showCloseDayDialog: Boolean = false,
    val isClosingDay: Boolean = false,
    val successMessage: String? = null,
    val error: String? = null
)

@HiltViewModel
class AdminDashboardViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient,
    private val authRepository: AuthRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(AdminDashboardUiState())
    val uiState: StateFlow<AdminDashboardUiState> = _uiState.asStateFlow()

    init {
        loadExpediente()
        viewModelScope.launch {
            authRepository.isNetworkOwnerFlow.collect { isOwner ->
                _uiState.value = _uiState.value.copy(isNetworkOwner = isOwner)
            }
        }
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                when (event.type) {
                    "unpaid_walkout_alert",
                    "payment_registered",
                    "order_status_updated",
                    "day_closed" -> loadExpediente()
                }
            }
        }
    }

    fun returnToNetwork(onReturned: () -> Unit) {
        if (_uiState.value.isReturningToNetwork) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isReturningToNetwork = true, error = null)
            val result = authRepository.returnToNetwork()
            result.fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(isReturningToNetwork = false)
                    onReturned()
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(
                        isReturningToNetwork = false,
                        error = err.message ?: AppLocaleManager.t(
                            "Erro ao voltar ao painel da rede",
                            "Failed to return to network dashboard"
                        )
                    )
                }
            )
        }
    }

    fun loadExpediente() {
        viewModelScope.launch {
            val resp = apiClient.getCurrentExpediente()
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(expedienteAtual = resp.data)
            }
            if (AppLocaleManager.current.isModuleEnabled("estoque")) {
                val stockResp = apiClient.getStockDashboard()
                if (stockResp.success && stockResp.data != null) {
                    _uiState.value = _uiState.value.copy(stockDashboard = stockResp.data)
                }
            }
            if (AppLocaleManager.current.isUserModuleEnabled("relatorios")) {
                val finResp = apiClient.getFinancialDashboard()
                if (finResp.success && finResp.data != null) {
                    _uiState.value = _uiState.value.copy(financialDashboard = finResp.data)
                }
            }
        }
    }

    fun openCloseDayDialog() {
        _uiState.value = _uiState.value.copy(showCloseDayDialog = true)
        loadExpediente()
    }

    fun closeCloseDayDialog() {
        _uiState.value = _uiState.value.copy(showCloseDayDialog = false)
    }

    fun closeCurrentDay(observacao: String?, confirmarComPendencias: Boolean) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isClosingDay = true, error = null)
            val resp = apiClient.closeExpediente(observacao, confirmarComPendencias)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    isClosingDay = false,
                    showCloseDayDialog = false,
                    successMessage = resp.message ?: AppLocaleManager.t("Dia encerrado com sucesso!", "Day closed successfully!")
                )
                loadExpediente()
            } else {
                _uiState.value = _uiState.value.copy(
                    isClosingDay = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao encerrar o dia", "Failed to close the day")
                )
            }
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun clearSuccessMessage() {
        _uiState.value = _uiState.value.copy(successMessage = null)
    }
}

data class AdminMenuItem(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: String,
    val color: Color
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(
    onNavigateToUsers: () -> Unit,
    onNavigateToRoles: () -> Unit = {},
    onNavigateToTables: () -> Unit,
    onNavigateToProducts: () -> Unit,
    onNavigateToCategories: () -> Unit,
    onNavigateToOrders: () -> Unit,
    onNavigateToFeedback: () -> Unit = {},
    onNavigateToTips: () -> Unit = {},
    onNavigateToLoyalty: () -> Unit = {},
    onNavigateToReports: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToKiosk: () -> Unit = {},
    onNavigateToPrinter: () -> Unit = {},
    onNavigateToKitchen: () -> Unit = {},
    onNavigateToWaiter: () -> Unit = {},
    onNavigateToCashier: () -> Unit = {},
    onNavigateToTransactions: () -> Unit = {},
    onNavigateToReservations: () -> Unit = {},
    onNavigateToDelivery: () -> Unit = {},
    onNavigateToCourierPreview: () -> Unit = {},
    onNavigateToMesaPreview: () -> Unit = {},
    onNavigateToStock: () -> Unit = {},
    onNavigateToPurchasing: () -> Unit = {},
    onNavigateToHospitality: () -> Unit = {},
    onNavigateToManager: () -> Unit = {},
    onReturnToNetwork: () -> Unit = {},
    onLogout: () -> Unit,
    dashboardViewModel: AdminDashboardViewModel = hiltViewModel()
) {
    val dashState by dashboardViewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    val currencyFormat = remember(appLocale.idioma) { NumberFormat.getCurrencyInstance(appLocale.javaLocale) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        dashboardViewModel.loadExpediente()
    }

    LaunchedEffect(dashState.error) {
        dashState.error?.let {
            snackbarHostState.showSnackbar(it)
            dashboardViewModel.clearError()
        }
    }

    LaunchedEffect(dashState.successMessage) {
        dashState.successMessage?.let {
            snackbarHostState.showSnackbar(it)
            dashboardViewModel.clearSuccessMessage()
        }
    }

    val stockDash = dashState.stockDashboard
    val stockAlertsCount = (stockDash?.lowStockCount ?: 0) +
        (stockDash?.expirySummary?.expiredCount ?: 0) +
        (stockDash?.expirySummary?.expiringSoonCount ?: 0)
    val stockSubtitle = if (stockAlertsCount > 0) {
        t(
            "${stockDash?.lowStockCount ?: 0} faltando · ${(stockDash?.expirySummary?.expiredCount ?: 0) + (stockDash?.expirySummary?.expiringSoonCount ?: 0)} vencendo",
            "${stockDash?.lowStockCount ?: 0} low · ${(stockDash?.expirySummary?.expiredCount ?: 0) + (stockDash?.expirySummary?.expiringSoonCount ?: 0)} expiring"
        )
    } else {
        t("Controle executivo, IA & POs", "Executive control, AI & POs")
    }

    // Operational items (quick access)
    val isTotem = appLocale.isTotemMode
    val operationalItems = listOf(
        AdminMenuItem(
            if (isTotem) t("Totem (Autoatendimento)", "Self-Order Kiosk") else t("Mesa (Cliente)", "Table (Customer)"),
            if (isTotem) t("Pré-visualizar Totem", "Preview kiosk flow") else t("Pré-visualizar cardápio", "Preview menu"),
            if (isTotem) Icons.Default.TouchApp else Icons.Default.TabletAndroid,
            "mesa_preview",
            if (isTotem) Color(0xFF00ACC1) else Color(0xFF2196F3)
        ),
        AdminMenuItem(t("Cozinha", "Kitchen"), t("Ver fila de pedidos", "Order queue (KDS)"), Icons.Default.Restaurant, "kitchen", Color(0xFFFF9800)),
        AdminMenuItem(t("Garçom", "Waiter"), t("Visão das mesas", "Floor & tables"), Icons.Default.Person, "waiter", Color(0xFF4CAF50)),
        AdminMenuItem(t("Caixa", "Till"), t("Pagamentos", "Payments & billing"), Icons.Default.PointOfSale, "cashier", Color(0xFFE91E63)),
        AdminMenuItem(t("Transações", "Transactions"), t("Histórico e 2ª via", "History & reprints"), Icons.AutoMirrored.Filled.ReceiptLong, "transactions", Color(0xFF00BCD4)),
        AdminMenuItem(t("Reservas", "Reservations"), t("Agenda de mesas", "Table bookings"), Icons.Default.EventSeat, "reservations", Color(0xFF3F51B5)),
        AdminMenuItem(t("Delivery", "Delivery"), t("Entregas e entregadores", "Dispatch & couriers"), Icons.Default.DeliveryDining, "delivery", Color(0xFFFF5722)),
        AdminMenuItem(t("Entregador (Celular)", "Courier (Mobile)"), t("Pré-visualizar entregas", "Preview courier view"), Icons.Default.TwoWheeler, "courier_preview", Color(0xFF00BFA5)),
        AdminMenuItem(t("Estoque", "Stock"), stockSubtitle, Icons.Default.Inventory2, "stock", if (stockAlertsCount > 0) Color(0xFFF59E0B) else Color(0xFF0284C7)),
        AdminMenuItem(t("Compras (POs)", "Purchasing (POs)"), t("Pedidos a fornecedores", "Supplier purchase orders"), Icons.Default.ShoppingCart, "purchasing", Color(0xFFFF6B35)),
        AdminMenuItem(t("Hospitality", "Hospitality"), t("Eventos & catering B2B", "B2B events & catering"), Icons.Default.Celebration, "hospitality", Color(0xFF10B981)),
        AdminMenuItem(t("Gerente", "Manager"), t("Painel operacional", "Operations panel"), Icons.Default.SupervisorAccount, "manager", Color(0xFF0EA5E9)),
    ).filter { item ->
        when (item.route) {
            "mesa_preview" -> isTotem || appLocale.isModuleEnabled("mesas")
            "kitchen" -> appLocale.isModuleEnabled("cozinha")
            "waiter" -> appLocale.isModuleEnabled("mesas")
            "reservations" -> appLocale.isModuleEnabled("reservas")
            "delivery", "courier_preview" -> appLocale.isModuleEnabled("delivery")
            "stock" -> appLocale.isModuleEnabled("estoque")
            "purchasing" -> appLocale.isModuleEnabled("compras")
            "hospitality" -> appLocale.isModuleEnabled("hospitality")
            else -> true
        }
    }
    
    // Admin items (configuration)
    val adminItems = listOf(
        AdminMenuItem(t("Usuários", "Users"), t("Gerenciar funcionários", "Manage staff"), Icons.Default.People, "users", Color(0xFF4CAF50)),
        AdminMenuItem(t("Cargos / Roles", "Roles & Positions"), t("Criar cargos e acessos", "Create roles & permissions"), Icons.Default.Badge, "roles", Color(0xFFFF6B35)),
        AdminMenuItem(t("Mesas", "Tables"), t("Configurar mesas", "Configure tables"), Icons.Default.TableBar, "tables", Color(0xFF2196F3)),
        AdminMenuItem(t("Produtos", "Products"), t("Cardápio e preços", "Menu & prices"), Icons.AutoMirrored.Filled.MenuBook, "products", Color(0xFFFF9800)),
        AdminMenuItem(t("Categorias", "Categories"), t("Organizar cardápio", "Organise menu"), Icons.Default.Category, "categories", Color(0xFF14B8A6)),
        AdminMenuItem(t("Pedidos", "Orders"), t("Histórico de pedidos", "Order history"), Icons.Default.Receipt, "orders", Color(0xFF00BCD4)),
        AdminMenuItem(t("Avaliações", "Reviews"), t("Notas e comentários", "Ratings & feedback"), Icons.Default.Star, "feedback", Color(0xFFFFB300)),
        AdminMenuItem(t("Gorjetas", "Tips"), t("Rateio e funcionários", "Tip pool & staff"), Icons.Default.VolunteerActivism, "tips", Color(0xFF4CAF50)),
        AdminMenuItem(t("Fidelidade", "Loyalty"), t("Pontos, selos e cartões", "Points, stamps & cards"), Icons.Default.CardGiftcard, "loyalty", Color(0xFF00ACC1)),
        AdminMenuItem(t("Segurança Kiosk", "Kiosk Security"), t("PIN híbrido e alertas", "PIN & alerts"), Icons.Default.Security, "kiosk", Color(0xFFF44336)),
        AdminMenuItem(t("Impressora", "Printer"), t("Térmica ESC/POS", "Thermal ESC/POS"), Icons.Default.Print, "printer", Color(0xFF009688)),
        AdminMenuItem(t("Relatórios", "Reports"), t("Vendas e estatísticas", "Sales & stats"), Icons.Default.BarChart, "reports", Color(0xFF607D8B)),
        AdminMenuItem(t("Configurações", "Settings"), t("Idioma, moeda e loja", "Language, currency & store"), Icons.Default.Settings, "settings", Color(0xFF795548)),
    ).filter { item ->
        when (item.route) {
            "tables" -> appLocale.isModuleEnabled("mesas")
            "feedback" -> appLocale.isModuleEnabled("avaliacoes")
            "tips" -> appLocale.isModuleEnabled("gorjetas")
            "loyalty" -> appLocale.isModuleEnabled("fidelidade")
            "kiosk" -> appLocale.isModuleEnabled("kiosk")
            "printer" -> appLocale.isModuleEnabled("impressora")
            "reports" -> appLocale.isModuleEnabled("relatorios")
            else -> true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(appLocale.nomeEstabelecimento, fontWeight = FontWeight.Bold)
                        Text(t("Painel Administrativo", "Admin Dashboard"), fontSize = 12.sp, color = Color.Gray)
                    }
                },
                actions = {
                    if (dashState.isNetworkOwner) {
                        TextButton(
                            onClick = { dashboardViewModel.returnToNetwork(onReturnToNetwork) },
                            enabled = !dashState.isReturningToNetwork
                        ) {
                            Icon(
                                Icons.Default.AccountTree,
                                contentDescription = null,
                                tint = Color(0xFF00ACC1),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                t("← Rede", "← Network"),
                                color = Color(0xFF00ACC1),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    TextButton(onClick = { dashboardViewModel.openCloseDayDialog() }) {
                        Icon(Icons.Default.EventAvailable, contentDescription = null, tint = Color(0xFFFF6B35), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(t("Encerrar Dia", "Close Day"), color = Color(0xFFFF6B35), fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = t("Sair", "Sign Out"), tint = Color.Red)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF1A1A1A), Color(0xFF121212))
                    )
                )
                .padding(padding)
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                val evasoesCount = dashState.expedienteAtual?.evasoesPendentesCount ?: 0
                val evasoesValor = dashState.expedienteAtual?.evasoesPendentesValor ?: 0.0
                if (evasoesCount > 0) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigateToCashier() },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFF44336).copy(alpha = 0.22f)),
                            border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFFF44336))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFFF5252))
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = t(
                                            "$evasoesCount conta(s) sem pagamento (${formatMoney(evasoesValor)})",
                                            "$evasoesCount unpaid bill(s) (${formatMoney(evasoesValor)})"
                                        ),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                                Text(
                                    text = t("Ver no Caixa →", "View in Till →"),
                                    color = Color(0xFFFF8A80),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                if (appLocale.isModuleEnabled("estoque") && stockDash != null && (stockAlertsCount > 0 || stockDash.restockNeededCount > 0)) {
                    val expTotal = stockDash.expirySummary.expiredCount + stockDash.expirySummary.expiringSoonCount
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigateToStock() },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFF59E0B).copy(alpha = 0.16f)),
                            border = androidx.compose.foundation.BorderStroke(1.2.dp, Color(0xFFF59E0B))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Inventory2, contentDescription = null, tint = Color(0xFFFBBF24))
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = t(
                                            "Estoque: ${stockDash.lowStockCount} abaixo do mín. · $expTotal validades críticas · Reposição ${formatMoney(stockDash.restockEstimatedTotal)}",
                                            "Stock: ${stockDash.lowStockCount} low · $expTotal critical expiry · Restock ${formatMoney(stockDash.restockEstimatedTotal)}"
                                        ),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                                Text(
                                    text = t("Abrir Estoque →", "Open Stock →"),
                                    color = Color(0xFFFDE68A),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                // Executive Financial Panel (Revenue, Gauges, 7-Day Bars & Payment Mix)
                if (appLocale.isUserModuleEnabled("relatorios") && dashState.financialDashboard != null) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        ExecutiveFinancialPanel(
                            dashboard = dashState.financialDashboard!!,
                            showHospitalityContext = appLocale.isModuleEnabled("hospitality"),
                            showPurchasingCostContext = appLocale.isUserModuleEnabled("compras"),
                            onOpenReports = onNavigateToReports,
                            onOpenHospitality = onNavigateToHospitality,
                            onOpenPurchasing = onNavigateToPurchasing
                        )
                    }
                }

                // Section: Operacional
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text(
                        t("Operacional", "Operations"),
                        color = Color(0xFFFF6B35),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                
                items(operationalItems) { item ->
                    AdminMenuCard(
                        item = item,
                        onClick = {
                            when (item.route) {
                                "mesa_preview" -> onNavigateToMesaPreview()
                                "kitchen" -> onNavigateToKitchen()
                                "waiter" -> onNavigateToWaiter()
                                "cashier" -> onNavigateToCashier()
                                "transactions" -> onNavigateToTransactions()
                                "reservations" -> onNavigateToReservations()
                                "delivery" -> onNavigateToDelivery()
                                "courier_preview" -> onNavigateToCourierPreview()
                                "stock" -> onNavigateToStock()
                                "purchasing" -> onNavigateToPurchasing()
                                "hospitality" -> onNavigateToHospitality()
                                "manager" -> onNavigateToManager()
                            }
                        }
                    )
                }
                
                // Section: Administração
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text(
                        t("Administração", "Administration"),
                        color = Color(0xFFFF6B35),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                    )
                }
                
                items(adminItems) { item ->
                    AdminMenuCard(
                        item = item,
                        onClick = {
                            when (item.route) {
                                "users" -> onNavigateToUsers()
                                "roles" -> onNavigateToRoles()
                                "tables" -> onNavigateToTables()
                                "products" -> onNavigateToProducts()
                                "categories" -> onNavigateToCategories()
                                "orders" -> onNavigateToOrders()
                                "feedback" -> onNavigateToFeedback()
                                "tips" -> onNavigateToTips()
                                "loyalty" -> onNavigateToLoyalty()
                                "kiosk" -> onNavigateToKiosk()
                                "printer" -> onNavigateToPrinter()
                                "reports" -> onNavigateToReports()
                                "settings" -> onNavigateToSettings()
                            }
                        }
                    )
                }
            }
        }
    }

    if (dashState.showCloseDayDialog) {
        CloseDayDialog(
            expediente = dashState.expedienteAtual,
            isLoading = dashState.isClosingDay,
            currencyFormat = currencyFormat,
            onDismiss = { dashboardViewModel.closeCloseDayDialog() },
            onConfirmClose = { obs, confirmPending ->
                dashboardViewModel.closeCurrentDay(obs, confirmPending)
            }
        )
    }
}

@Composable
private fun AdminMenuCard(
    item: AdminMenuItem,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.White.copy(alpha = 0.1f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(item.color.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.title,
                    tint = item.color,
                    modifier = Modifier.size(28.dp)
                )
            }
            
            Column {
                Text(
                    text = item.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Text(
                    text = item.subtitle,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.6f)
                )
            }
        }
    }
}
