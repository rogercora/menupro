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
import com.menupro.mesadigital.ui.components.ExecutiveFinancialPanel
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import java.text.NumberFormat
import java.util.Locale
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout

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
    onNavigateToLoyalty: () -> Unit = {},
    onNavigateToKiosk: () -> Unit = {},
    onNavigateToPrinter: () -> Unit = {},
    onNavigateToReports: () -> Unit,
    onNavigateToSettings: () -> Unit = {},
    onNavigateToStock: () -> Unit = {},
    onNavigateToPurchasing: () -> Unit = {},
    onNavigateToHospitality: () -> Unit = {},
    onNavigateBack: (() -> Unit)? = null,
    onLogout: () -> Unit,
    viewModel: ManagerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    val currencyFormat = remember(appLocale.idioma) { NumberFormat.getCurrencyInstance(appLocale.javaLocale) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.loadStats()
    }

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

    val stockDash = uiState.stockDashboard
    val stockBadgeCount = ((stockDash?.lowStockCount ?: 0) +
        (stockDash?.expirySummary?.expiredCount ?: 0) +
        (stockDash?.expirySummary?.expiringSoonCount ?: 0)).takeIf { it > 0 }

    // Menu items focused on operations (different from Admin)
    val menuItems = listOf(
        ManagerMenuItem(t("Cozinha", "Kitchen"), t("Acompanhar fila de pedidos", "Order queue (KDS)"), Icons.Default.Restaurant, "kitchen", Color(0xFFFF9800)),
        ManagerMenuItem(t("Garçom", "Waiter"), t("Visão das mesas", "Floor & tables"), Icons.Default.Person, "waiter", Color(0xFF4CAF50)),
        ManagerMenuItem(t("Caixa", "Till"), t("Pagamentos e fechamentos", "Payments & billing"), Icons.Default.PointOfSale, "cashier", Color(0xFFE91E63)),
        ManagerMenuItem(t("Transações", "Transactions"), t("Histórico e 2ª via", "History & reprints"), Icons.AutoMirrored.Filled.ReceiptLong, "transactions", Color(0xFF00BCD4)),
        ManagerMenuItem(t("Reservas", "Reservations"), t("Agenda de mesas", "Table bookings"), Icons.Default.EventSeat, "reservations", Color(0xFF3F51B5)),
        ManagerMenuItem(t("Delivery", "Delivery"), t("Entregas e entregadores", "Dispatch & couriers"), Icons.Default.DeliveryDining, "delivery", Color(0xFFFF5722)),
        ManagerMenuItem(t("Mesas", "Tables"), t("Gerenciar mesas", "Manage tables"), Icons.Default.TableBar, "tables", Color(0xFF2196F3)),
        ManagerMenuItem(t("Produtos", "Products"), t("Cardápio e disponibilidade", "Menu & availability"), Icons.AutoMirrored.Filled.MenuBook, "products", Color(0xFFF59E0B)),
        ManagerMenuItem(t("Pedidos", "Orders"), t("Histórico do dia", "Order history"), Icons.Default.Receipt, "orders", Color(0xFF00BCD4)),
        ManagerMenuItem(t("Avaliações", "Reviews"), t("Notas e comentários", "Ratings & feedback"), Icons.Default.Star, "feedback", Color(0xFFFFB300)),
        ManagerMenuItem(t("Gorjetas", "Tips"), t("Rateio e funcionários", "Tip pool & staff"), Icons.Default.VolunteerActivism, "tips", Color(0xFF4CAF50)),
        ManagerMenuItem(t("Fidelidade", "Loyalty"), t("Pontos, selos e cartões", "Points, stamps & cards"), Icons.Default.CardGiftcard, "loyalty", Color(0xFF00ACC1)),
        ManagerMenuItem(t("Segurança Kiosk", "Kiosk Security"), t("PIN e alertas", "PIN & alerts"), Icons.Default.Security, "kiosk", Color(0xFFF44336)),
        ManagerMenuItem(t("Impressora", "Printer"), t("Térmica ESC/POS", "Thermal ESC/POS"), Icons.Default.Print, "printer", Color(0xFF009688)),
        ManagerMenuItem(t("Relatórios", "Reports"), t("Vendas e estatísticas", "Sales & stats"), Icons.Default.BarChart, "reports", Color(0xFF607D8B)),
        ManagerMenuItem(t("Estoque", "Stock"), t("Contagem, validades e entregas", "Counts, expiry & receiving"), Icons.Default.Inventory2, "stock", if (stockBadgeCount != null) Color(0xFFF59E0B) else Color(0xFF0284C7), badge = stockBadgeCount),
        ManagerMenuItem(t("Compras (POs)", "Purchasing (POs)"), t("Pedidos a fornecedores", "Supplier purchase orders"), Icons.Default.ShoppingCart, "purchasing", Color(0xFFFF6B35)),
        ManagerMenuItem(t("Hospitality", "Hospitality"), t("Eventos & catering B2B", "B2B events & catering"), Icons.Default.Celebration, "hospitality", Color(0xFF10B981)),
        ManagerMenuItem(t("Configurações", "Settings"), t("Idioma, moeda e loja", "Language, currency & store"), Icons.Default.Settings, "settings", Color(0xFF795548)),
    ).filter { item ->
        when (item.route) {
            "kitchen" -> appLocale.isUserModuleEnabled("cozinha")
            "waiter", "tables" -> appLocale.isUserModuleEnabled("mesas")
            "cashier", "transactions" -> appLocale.isUserModuleEnabled("caixa")
            "reservations" -> appLocale.isUserModuleEnabled("reservas")
            "delivery" -> appLocale.isUserModuleEnabled("delivery")
            "feedback" -> appLocale.isModuleEnabled("avaliacoes")
            "tips" -> appLocale.isModuleEnabled("gorjetas")
            "loyalty" -> appLocale.isModuleEnabled("fidelidade")
            "kiosk" -> appLocale.isModuleEnabled("kiosk")
            "printer" -> appLocale.isModuleEnabled("impressora")
            "reports" -> appLocale.isUserModuleEnabled("relatorios")
            "stock" -> appLocale.isUserModuleEnabled("estoque")
            "purchasing" -> appLocale.isUserModuleEnabled("compras")
            "hospitality" -> appLocale.isUserModuleEnabled("hospitality")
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
                        Text(t("Painel do Gerente", "Manager Dashboard"), fontSize = 12.sp, color = Color.Gray)
                    }
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"), tint = Color.White)
                        }
                    }
                },
                actions = {
                    TextButton(onClick = { viewModel.openCloseDayDialog() }) {
                        Icon(Icons.Default.EventAvailable, contentDescription = null, tint = Color(0xFFFF6B35), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(t("Encerrar Dia", "Close Day"), color = Color(0xFFFF6B35), fontWeight = FontWeight.SemiBold)
                    }
                    if (appLocale.isModuleEnabled("gorjetas")) {
                        TextButton(onClick = onNavigateToTips) {
                            Icon(Icons.Default.VolunteerActivism, contentDescription = null, tint = Color(0xFF4CAF50), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(t("Gorjetas", "Tips"), color = Color(0xFF4CAF50), fontWeight = FontWeight.SemiBold)
                        }
                    }
                    IconButton(onClick = { viewModel.loadStats() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"), tint = Color.White)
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
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // Alert banner for unpaid walkouts / detached accounts
                if (uiState.evasoesPendentesCount > 0) {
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
                                            "${uiState.evasoesPendentesCount} conta(s) sem pagamento (${formatMoney(uiState.evasoesPendentesValor)})",
                                            "${uiState.evasoesPendentesCount} unpaid bill(s) (${formatMoney(uiState.evasoesPendentesValor)})"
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

                if (appLocale.isUserModuleEnabled("estoque") && stockDash != null && (stockBadgeCount != null || stockDash.restockNeededCount > 0)) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        val expTotal = stockDash.expirySummary.expiredCount + stockDash.expirySummary.expiringSoonCount
                        val showRestockCost = appLocale.isUserModuleEnabled("compras")
                        val bannerText = if (showRestockCost) {
                            t(
                                "Estoque: ${stockDash.lowStockCount} baixo · $expTotal validade(s) · Repor ${formatMoney(stockDash.restockEstimatedTotal)}",
                                "Stock: ${stockDash.lowStockCount} low · $expTotal expiry · Restock ${formatMoney(stockDash.restockEstimatedTotal)}"
                            )
                        } else {
                            t(
                                "Estoque: ${stockDash.lowStockCount} abaixo do mín. · $expTotal validade(s)",
                                "Stock: ${stockDash.lowStockCount} below min · $expTotal expiry"
                            )
                        }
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
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Inventory2, contentDescription = null, tint = Color(0xFFFBBF24))
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = bannerText,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                                Text(
                                    text = t("Ver Estoque →", "View Stock →"),
                                    color = Color(0xFFFDE68A),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                // Executive Financial Panel & Module-Gated Revenue
                val showFinancial = appLocale.isUserModuleEnabled("relatorios")
                if (showFinancial && uiState.financialDashboard != null) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        ExecutiveFinancialPanel(
                            dashboard = uiState.financialDashboard!!,
                            showHospitalityContext = appLocale.isUserModuleEnabled("hospitality"),
                            showPurchasingCostContext = appLocale.isUserModuleEnabled("compras"),
                            onOpenReports = onNavigateToReports,
                            onOpenHospitality = onNavigateToHospitality,
                            onOpenPurchasing = onNavigateToPurchasing
                        )
                    }
                }

                // Operational live stats row (money hidden unless `relatorios` module is enabled)
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        QuickStatCard(
                            label = t("Pedidos Hoje", "Orders Today"),
                            value = uiState.pedidosHoje.toString(),
                            icon = Icons.Default.ShoppingCart,
                            color = Color(0xFFFF6B35),
                            modifier = Modifier.weight(1f)
                        )
                        QuickStatCard(
                            label = t("Mesas Ocupadas", "Occupied Tables"),
                            value = uiState.mesasOcupadas,
                            icon = Icons.Default.TableBar,
                            color = Color(0xFF4CAF50),
                            modifier = Modifier.weight(1f)
                        )
                        if (showFinancial && uiState.financialDashboard == null) {
                            QuickStatCard(
                                label = t("Faturamento", "Revenue"),
                                value = formatMoney(uiState.faturamentoHoje),
                                icon = Icons.Default.AttachMoney,
                                color = Color(0xFF2196F3),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (appLocale.isModuleEnabled("avaliacoes")) {
                            val fb = uiState.feedbackSummary
                            val ratingLabel = if (fb != null && fb.totalAvaliacoes > 0) {
                                "%.1f (%d)".format(fb.mediaNotas, fb.totalAvaliacoes)
                            } else {
                                "--"
                            }
                            QuickStatCard(
                                label = t("Avaliações", "Reviews"),
                                value = ratingLabel,
                                icon = Icons.Default.Star,
                                color = Color(0xFFFFD700),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onNavigateToFeedback() }
                            )
                        }
                    }
                }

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
                                "loyalty" -> onNavigateToLoyalty()
                                "kiosk" -> onNavigateToKiosk()
                                "printer" -> onNavigateToPrinter()
                                "reports" -> onNavigateToReports()
                                "stock" -> onNavigateToStock()
                                "purchasing" -> onNavigateToPurchasing()
                                "hospitality" -> onNavigateToHospitality()
                                "settings" -> onNavigateToSettings()
                            }
                        }
                    )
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
                Text(t("Avaliações dos Clientes", "Customer Reviews"), fontWeight = FontWeight.Bold, color = Color.White)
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
                    Text(t("Nenhuma avaliação recebida ainda.", "No reviews yet."), color = Color.Gray)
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
                                Text(t("Média Geral", "Overall Rating"), color = Color.Gray, fontSize = 12.sp)
                                Text(
                                    "%.1f / 5.0".format(summary.mediaNotas),
                                    color = Color(0xFFFFD700),
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                t("${summary.totalAvaliacoes} avaliação(ões)", "${summary.totalAvaliacoes} review(s)"),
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
                                        fb.numeroPedido?.let { append(t("Pedido #$it", "Order #$it")) }
                                        fb.mesaNumero?.let { append(t(" • Mesa $it", " • Table $it")) }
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
                Text(t("Fechar", "Close"), color = Color(0xFFFF6B35), fontWeight = FontWeight.Bold)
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
