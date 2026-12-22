package com.menupro.mesadigital.ui.manager

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.menupro.mesadigital.network.FeedbackSummaryApi
import com.menupro.mesadigital.ui.cashier.TipsPoolDialog
import java.text.NumberFormat
import java.util.Locale

data class ManagerMenuItem(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: String,
    val color: Color,
    val badge: Int? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerScreen(
    onNavigateToKitchen: () -> Unit,
    onNavigateToWaiter: () -> Unit,
    onNavigateToCashier: () -> Unit,
    onNavigateToTransactions: () -> Unit = {},
    onNavigateToReservations: () -> Unit = {},
    onNavigateToDelivery: () -> Unit = {},
    onNavigateToTables: () -> Unit,
    onNavigateToProducts: () -> Unit,
    onNavigateToOrders: () -> Unit,
    onNavigateToFeedback: () -> Unit = {},
    onNavigateToTips: () -> Unit = {},
    onNavigateToKiosk: () -> Unit = {},
    onNavigateToPrinter: () -> Unit = {},
    onNavigateToReports: () -> Unit,
    onNavigateBack: (() -> Unit)? = null,
    onLogout: () -> Unit,
    viewModel: ManagerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale("pt", "BR")) }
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

    // Menu items focused on operations (different from Admin)
    val menuItems = listOf(
        ManagerMenuItem(
            "Cozinha", 
            "Acompanhar fila de pedidos", 
            Icons.Default.Restaurant, 
            "kitchen", 
            Color(0xFFFF9800)
        ),
        ManagerMenuItem(
            "Garçom", 
            "Visão das mesas", 
            Icons.Default.Person, 
            "waiter", 
            Color(0xFF4CAF50)
        ),
        ManagerMenuItem(
            "Caixa", 
            "Pagamentos e fechamentos", 
            Icons.Default.PointOfSale, 
            "cashier", 
            Color(0xFFE91E63)
        ),
        ManagerMenuItem(
            "Transações",
            "Histórico e 2ª via",
            Icons.Default.ReceiptLong,
            "transactions",
            Color(0xFF00BCD4)
        ),
        ManagerMenuItem(
            "Reservas",
            "Agenda de mesas",
            Icons.Default.EventSeat,
            "reservations",
            Color(0xFF3F51B5)
        ),
        ManagerMenuItem(
            "Delivery",
            "Entregas e entregadores",
            Icons.Default.DeliveryDining,
            "delivery",
            Color(0xFFFF5722)
        ),
        ManagerMenuItem(
            "Mesas", 
            "Gerenciar mesas", 
            Icons.Default.TableBar, 
            "tables", 
            Color(0xFF2196F3)
        ),
        ManagerMenuItem(
            "Produtos", 
            "Cardápio e disponibilidade", 
            Icons.Default.MenuBook, 
            "products", 
            Color(0xFF9C27B0)
        ),
        ManagerMenuItem(
            "Pedidos", 
            "Histórico do dia", 
            Icons.Default.Receipt, 
            "orders", 
            Color(0xFF00BCD4)
        ),
        ManagerMenuItem(
            "Avaliações",
            "Notas e comentários",
            Icons.Default.Star,
            "feedback",
            Color(0xFFFFB300)
        ),
        ManagerMenuItem(
            "Gorjetas",
            "Rateio e funcionários",
            Icons.Default.VolunteerActivism,
            "tips",
            Color(0xFF4CAF50)
        ),
        ManagerMenuItem(
            "Segurança Kiosk",
            "PIN e alertas",
            Icons.Default.Security,
            "kiosk",
            Color(0xFFF44336)
        ),
        ManagerMenuItem(
            "Impressora",
            "Térmica ESC/POS",
            Icons.Default.Print,
            "printer",
            Color(0xFF009688)
        ),
        ManagerMenuItem(
            "Relatórios", 
            "Vendas e estatísticas", 
            Icons.Default.BarChart, 
            "reports", 
            Color(0xFF607D8B)
        ),
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("MesaDigital Pro", fontWeight = FontWeight.Bold)
                        Text("Painel do Gerente", fontSize = 12.sp, color = Color.Gray)
                    }
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                        }
                    }
                },
                actions = {
                    TextButton(onClick = { viewModel.openCloseDayDialog() }) {
                        Icon(Icons.Default.EventAvailable, contentDescription = null, tint = Color(0xFFFF6B35), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Encerrar Dia", color = Color(0xFFFF6B35), fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = onNavigateToTips) {
                        Icon(Icons.Default.VolunteerActivism, contentDescription = null, tint = Color(0xFF4CAF50), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Gorjetas", color = Color(0xFF4CAF50), fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = { viewModel.loadStats() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Atualizar", tint = Color.White)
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
            Column(modifier = Modifier.fillMaxSize()) {
                // Alert banner for unpaid walkouts / detached accounts
                if (uiState.evasoesPendentesCount > 0) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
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
                                    text = "${uiState.evasoesPendentesCount} conta(s) sem pagamento (${currencyFormat.format(uiState.evasoesPendentesValor)})",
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

                // Quick stats row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    QuickStatCard(
                        label = "Pedidos Hoje",
                        value = uiState.pedidosHoje.toString(),
                        icon = Icons.Default.ShoppingCart,
                        color = Color(0xFFFF6B35),
                        modifier = Modifier.weight(1f)
                    )
                    QuickStatCard(
                        label = "Mesas Ocupadas",
                        value = uiState.mesasOcupadas,
                        icon = Icons.Default.TableBar,
                        color = Color(0xFF4CAF50),
                        modifier = Modifier.weight(1f)
                    )
                    QuickStatCard(
                        label = "Faturamento",
                        value = currencyFormat.format(uiState.faturamentoHoje),
                        icon = Icons.Default.AttachMoney,
                        color = Color(0xFF2196F3),
                        modifier = Modifier.weight(1f)
                    )
                    val fb = uiState.feedbackSummary
                    val ratingLabel = if (fb != null && fb.totalAvaliacoes > 0) {
                        "%.1f (%d)".format(fb.mediaNotas, fb.totalAvaliacoes)
                    } else {
                        "--"
                    }
                    QuickStatCard(
                        label = "Avaliações",
                        value = ratingLabel,
                        icon = Icons.Default.Star,
                        color = Color(0xFFFFD700),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigateToFeedback() }
                    )
                }
                
                // Menu grid
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(menuItems) { item ->
                        ManagerMenuCard(
                            item = item,
                            onClick = {
                                when (item.route) {
                                    "kitchen" -> onNavigateToKitchen()
                                    "waiter" -> onNavigateToWaiter()
                                    "cashier" -> onNavigateToCashier()
                                    "transactions" -> onNavigateToTransactions()
                                    "reservations" -> onNavigateToReservations()
                                    "delivery" -> onNavigateToDelivery()
                                    "tables" -> onNavigateToTables()
                                    "products" -> onNavigateToProducts()
                                    "orders" -> onNavigateToOrders()
                                    "feedback" -> onNavigateToFeedback()
                                    "tips" -> onNavigateToTips()
                                    "kiosk" -> onNavigateToKiosk()
                                    "printer" -> onNavigateToPrinter()
                                    "reports" -> onNavigateToReports()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (uiState.showFeedbackDialog) {
        FeedbackSummaryDialog(
            summary = uiState.feedbackSummary,
            onDismiss = { viewModel.closeFeedbackDialog() }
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

    if (uiState.showCloseDayDialog) {
        CloseDayDialog(
            expediente = uiState.expedienteAtual,
            isLoading = uiState.isClosingDay,
            currencyFormat = currencyFormat,
            onDismiss = { viewModel.closeCloseDayDialog() },
            onConfirmClose = { obs, confirmPending ->
                viewModel.closeCurrentDay(obs, confirmPending)
            }
        )
    }
}

@Composable
private fun FeedbackSummaryDialog(
    summary: FeedbackSummaryApi?,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFFFD700))
                Spacer(Modifier.width(8.dp))
                Text("Avaliações dos Clientes", fontWeight = FontWeight.Bold, color = Color.White)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (summary == null || summary.totalAvaliacoes == 0) {
                    Text("Nenhuma avaliação recebida ainda.", color = Color.Gray)
                } else {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFD700).copy(alpha = 0.14f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Média Geral", color = Color.Gray, fontSize = 12.sp)
                                Text(
                                    "%.1f / 5.0".format(summary.mediaNotas),
                                    color = Color(0xFFFFD700),
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                "${summary.totalAvaliacoes} avaliação(ões)",
                                color = Color.White,
                                fontSize = 13.sp
                            )
                        }
                    }

                    summary.feedbacks.forEach { fb ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        buildString {
                                            append("★".repeat(fb.nota))
                                            append("☆".repeat((5 - fb.nota).coerceAtLeast(0)))
                                        },
                                        color = Color(0xFFFFD700),
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(fb.createdAt, color = Color.Gray, fontSize = 11.sp)
                                }
                                Text(
                                    buildString {
                                        fb.numeroPedido?.let { append("Pedido #$it") }
                                        fb.mesaNumero?.let { append(" • Mesa $it") }
                                        fb.clienteNome?.let { append(" • $it") }
                                    },
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 12.sp
                                )
                                if (!fb.comentario.isNullOrBlank()) {
                                    Text(fb.comentario, color = Color.White, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar", color = Color(0xFFFF6B35), fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun QuickStatCard(
    label: String,
    value: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = color.copy(alpha = 0.15f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = label,
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun ManagerMenuCard(
    item: ManagerMenuItem,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.White.copy(alpha = 0.1f)
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Badge if present
            item.badge?.let { badge ->
                Badge(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    containerColor = Color.Red
                ) {
                    Text(badge.toString())
                }
            }
            
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(item.color.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.title,
                        tint = item.color,
                        modifier = Modifier.size(26.dp)
                    )
                }
                
                Column {
                    Text(
                        text = item.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        text = item.subtitle,
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.6f),
                        maxLines = 1
                    )
                }
            }
        }
    }
}
