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
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.ExpedienteAtualApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.ui.manager.CloseDayDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import javax.inject.Inject

data class AdminDashboardUiState(
    val expedienteAtual: ExpedienteAtualApi? = null,
    val showCloseDayDialog: Boolean = false,
    val isClosingDay: Boolean = false,
    val successMessage: String? = null,
    val error: String? = null
)

@HiltViewModel
class AdminDashboardViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient
) : ViewModel() {
    private val _uiState = MutableStateFlow(AdminDashboardUiState())
    val uiState: StateFlow<AdminDashboardUiState> = _uiState.asStateFlow()

    init {
        loadExpediente()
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

    fun loadExpediente() {
        viewModelScope.launch {
            val resp = apiClient.getCurrentExpediente()
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(expedienteAtual = resp.data)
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
                    successMessage = resp.message ?: "Dia encerrado com sucesso!"
                )
                loadExpediente()
            } else {
                _uiState.value = _uiState.value.copy(
                    isClosingDay = false,
                    error = resp.error ?: "Erro ao encerrar o dia"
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
    onNavigateToTables: () -> Unit,
    onNavigateToProducts: () -> Unit,
    onNavigateToCategories: () -> Unit,
    onNavigateToOrders: () -> Unit,
    onNavigateToFeedback: () -> Unit = {},
    onNavigateToTips: () -> Unit = {},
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
    onNavigateToManager: () -> Unit = {},
    onLogout: () -> Unit,
    dashboardViewModel: AdminDashboardViewModel = hiltViewModel()
) {
    val dashState by dashboardViewModel.uiState.collectAsState()
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale("pt", "BR")) }
    val snackbarHostState = remember { SnackbarHostState() }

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

    // Operational items (quick access)
    val operationalItems = listOf(
        AdminMenuItem("Mesa (Cliente)", "Pré-visualizar cardápio", Icons.Default.TabletAndroid, "mesa_preview", Color(0xFF2196F3)),
        AdminMenuItem("Cozinha", "Ver fila de pedidos", Icons.Default.Restaurant, "kitchen", Color(0xFFFF9800)),
        AdminMenuItem("Garçom", "Visão das mesas", Icons.Default.Person, "waiter", Color(0xFF4CAF50)),
        AdminMenuItem("Caixa", "Pagamentos", Icons.Default.PointOfSale, "cashier", Color(0xFFE91E63)),
        AdminMenuItem("Transações", "Histórico e 2ª via", Icons.Default.ReceiptLong, "transactions", Color(0xFF00BCD4)),
        AdminMenuItem("Reservas", "Agenda de mesas", Icons.Default.EventSeat, "reservations", Color(0xFF3F51B5)),
        AdminMenuItem("Delivery", "Entregas e entregadores", Icons.Default.DeliveryDining, "delivery", Color(0xFFFF5722)),
        AdminMenuItem("Entregador (Celular)", "Pré-visualizar entregas", Icons.Default.TwoWheeler, "courier_preview", Color(0xFF00BFA5)),
        AdminMenuItem("Gerente", "Painel operacional", Icons.Default.SupervisorAccount, "manager", Color(0xFF9C27B0)),
    )
    
    // Admin items (configuration)
    val adminItems = listOf(
        AdminMenuItem("Usuários", "Gerenciar funcionários", Icons.Default.People, "users", Color(0xFF4CAF50)),
        AdminMenuItem("Mesas", "Configurar mesas", Icons.Default.TableBar, "tables", Color(0xFF2196F3)),
        AdminMenuItem("Produtos", "Cardápio e preços", Icons.Default.MenuBook, "products", Color(0xFFFF9800)),
        AdminMenuItem("Categorias", "Organizar cardápio", Icons.Default.Category, "categories", Color(0xFF9C27B0)),
        AdminMenuItem("Pedidos", "Histórico de pedidos", Icons.Default.Receipt, "orders", Color(0xFF00BCD4)),
        AdminMenuItem("Avaliações", "Notas e comentários", Icons.Default.Star, "feedback", Color(0xFFFFB300)),
        AdminMenuItem("Gorjetas", "Rateio e funcionários", Icons.Default.VolunteerActivism, "tips", Color(0xFF4CAF50)),
        AdminMenuItem("Segurança Kiosk", "PIN híbrido e alertas", Icons.Default.Security, "kiosk", Color(0xFFF44336)),
        AdminMenuItem("Impressora", "Térmica ESC/POS", Icons.Default.Print, "printer", Color(0xFF009688)),
        AdminMenuItem("Relatórios", "Vendas e estatísticas", Icons.Default.BarChart, "reports", Color(0xFF607D8B)),
        AdminMenuItem("Configurações", "Sistema e loja", Icons.Default.Settings, "settings", Color(0xFF795548)),
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("MesaDigital Pro", fontWeight = FontWeight.Bold)
                        Text("Painel Administrativo", fontSize = 12.sp, color = Color.Gray)
                    }
                },
                actions = {
                    TextButton(onClick = { dashboardViewModel.openCloseDayDialog() }) {
                        Icon(Icons.Default.EventAvailable, contentDescription = null, tint = Color(0xFFFF6B35), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Encerrar Dia", color = Color(0xFFFF6B35), fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = onLogout) {
                        Icon(Icons.Default.Logout, contentDescription = "Sair", tint = Color.Red)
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
                                        text = "$evasoesCount conta(s) sem pagamento (${currencyFormat.format(evasoesValor)})",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                                Text(
                                    text = "Ver no Caixa →",
                                    color = Color(0xFFFF8A80),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                // Section: Operacional
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Operacional",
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
                                "manager" -> onNavigateToManager()
                            }
                        }
                    )
                }
                
                // Section: Administração
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Administração",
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
                                "tables" -> onNavigateToTables()
                                "products" -> onNavigateToProducts()
                                "categories" -> onNavigateToCategories()
                                "orders" -> onNavigateToOrders()
                                "feedback" -> onNavigateToFeedback()
                                "tips" -> onNavigateToTips()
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
