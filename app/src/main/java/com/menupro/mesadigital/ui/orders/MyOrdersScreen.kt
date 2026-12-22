package com.menupro.mesadigital.ui.orders

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.menupro.mesadigital.network.PedidoApi
import com.menupro.mesadigital.ui.cart.CartViewModel
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyOrdersScreen(
    onNavigateBack: () -> Unit,
    cartViewModel: CartViewModel
) {
    val cartState by cartViewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showBillConfirmDialog by remember { mutableStateOf(false) }
    var showSplitBillDialog by remember { mutableStateOf(false) }

    LaunchedEffect(cartState.tableNumber) {
        cartViewModel.loadTableOrders()
    }

    LaunchedEffect(cartState.actionMessage) {
        cartState.actionMessage?.let { msg ->
            snackbarHostState.showSnackbar(message = msg, duration = SnackbarDuration.Short)
            cartViewModel.dismissActionMessage()
        }
    }

    LaunchedEffect(cartState.error) {
        cartState.error?.let { err ->
            snackbarHostState.showSnackbar(message = err, duration = SnackbarDuration.Long)
            cartViewModel.dismissError()
        }
    }

    if (showBillConfirmDialog) {
        val totalOpen = cartState.tableOrders.sumOf { it.total }
        AlertDialog(
            onDismissRequest = { showBillConfirmDialog = false },
            title = { Text(t("Solicitar Conta", "Request Bill")) },
            text = {
                Text(
                    t(
                        "Deseja pedir o fechamento da conta da Mesa ${cartState.tableNumber}?\n" +
                            "Total em aberto: ${formatMoney(totalOpen)} (${cartState.tableOrders.size} pedido(s))",
                        "Would you like to request the bill for Table ${cartState.tableNumber}?\n" +
                            "Outstanding total: ${formatMoney(totalOpen)} (${cartState.tableOrders.size} order(s))"
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    showBillConfirmDialog = false
                    cartViewModel.requestBill()
                }) {
                    Text(t("Sim, pedir conta", "Yes, request bill"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBillConfirmDialog = false }) {
                    Text(t("Cancelar", "Cancel"))
                }
            }
        )
    }

    if (showSplitBillDialog && cartState.tableOrders.isNotEmpty()) {
        SplitBillDialog(
            tableNumber = cartState.tableNumber,
            orders = cartState.tableOrders,
            onDismiss = { showSplitBillDialog = false },
            onRequestBill = { showBillConfirmDialog = true }
        )
    }

    if (cartState.feedbackPromptOrderId != null) {
        FeedbackDialog(
            orderNumber = cartState.feedbackPromptOrderNumber,
            isSubmitting = cartState.isSubmittingFeedback,
            onDismiss = { cartViewModel.dismissFeedbackPrompt() },
            onSubmit = { rating, comment ->
                cartViewModel.submitFeedback(rating, comment)
            }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Meus Pedidos", "My Orders"), fontWeight = FontWeight.Bold)
                        Text(
                            text = t("Mesa ${cartState.tableNumber}", "Table ${cartState.tableNumber}"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Voltar", "Back"))
                    }
                },
                actions = {
                    IconButton(onClick = { cartViewModel.loadTableOrders() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        bottomBar = {
            if (cartState.tableOrders.isNotEmpty()) {
                val totalOpen = cartState.tableOrders.sumOf { it.total }
                Surface(
                    shadowElevation = 12.dp,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = t(
                                    "Total em aberto (${cartState.tableOrders.size} pedido(s))",
                                    "Outstanding total (${cartState.tableOrders.size} order(s))"
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatMoney(totalOpen),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { showSplitBillDialog = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Group, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(t("Dividir Conta", "Split Bill"))
                            }
                            Button(
                                onClick = { showBillConfirmDialog = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CreditCard, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(t("Pedir Conta", "Request Bill"))
                            }
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        when {
            cartState.isLoadingOrders && cartState.tableOrders.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            cartState.tableOrders.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Receipt,
                            contentDescription = null,
                            modifier = Modifier.size(80.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                        Text(
                            text = t("Nenhum pedido enviado ainda", "No orders placed yet"),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = t(
                                "Os pedidos em aberto da Mesa ${cartState.tableNumber} aparecerão aqui em tempo real.",
                                "Open orders for Table ${cartState.tableNumber} will appear here in real time."
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                        if (cartState.items.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        Icons.Default.ShoppingCart,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = t(
                                            "Você tem ${cartState.itemCount} item(ns) no carrinho aguardando envio. Volte ao cardápio e abra o carrinho para finalizar!",
                                            "You have ${cartState.itemCount} item(s) in your basket waiting to be sent. Return to the menu and open your basket to place the order!"
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(cartState.tableOrders, key = { it.id }) { order ->
                        OrderCard(
                            order = order,
                            onRate = { cartViewModel.openFeedbackPrompt(order.id, order.numeroPedido) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderCard(
    order: PedidoApi,
    onRate: () -> Unit
) {
    val (statusColor, statusIcon, statusText) = when (order.status.lowercase()) {
        "pendente" -> Triple(Color(0xFFFFA000), Icons.Default.Schedule, t("Aguardando", "Pending"))
        "em_preparo" -> Triple(Color(0xFF2196F3), Icons.Default.LocalDining, t("Preparando", "Preparing"))
        "pronto" -> Triple(Color(0xFF4CAF50), Icons.Default.CheckCircle, t("Pronto", "Ready"))
        "em_entrega" -> Triple(Color(0xFF00BCD4), Icons.Default.DeliveryDining, t("A caminho", "On the way"))
        "entregue" -> Triple(Color(0xFF9E9E9E), Icons.Default.Done, t("Entregue", "Delivered"))
        "cancelado" -> Triple(Color(0xFFF44336), Icons.Default.Cancel, t("Cancelado", "Cancelled"))
        else -> Triple(Color.Gray, Icons.Default.Info, order.status)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = t("Pedido #${order.numeroPedido}", "Order #${order.numeroPedido}"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(2.dp))
                    val itemCount = order.itens.sumOf { it.quantidade }
                    Text(
                        text = t(
                            "$itemCount item(ns) • ${formatMoney(order.total)} • ${order.horaPedido}",
                            "$itemCount item(s) • ${formatMoney(order.total)} • ${order.horaPedido}"
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = statusColor.copy(alpha = 0.15f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = statusText,
                            color = statusColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (order.itens.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                order.itens.forEach { item ->
                    Column {
                        Text(
                            text = "${item.quantidade}x ${item.nomeProduto}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (item.variacoes.isNotEmpty()) {
                            Text(
                                text = "   " + item.variacoes.joinToString(" • ") { it.nomeOpcao },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!item.observacao.isNullOrBlank()) {
                            Text(
                                text = t("   Obs: ${item.observacao}", "   Notes: ${item.observacao}"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onRate, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        tint = Color(0xFFFFD700),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(t("Avaliar", "Rate"), color = Color(0xFFFFD700), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
