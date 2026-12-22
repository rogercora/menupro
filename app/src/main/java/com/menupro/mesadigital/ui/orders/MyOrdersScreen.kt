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
            title = { Text("Solicitar Conta") },
            text = {
                Text(
                    "Deseja pedir o fechamento da conta da Mesa ${cartState.tableNumber}?\n" +
                        "Total em aberto: R$ %.2f (%d pedido(s))".format(totalOpen, cartState.tableOrders.size)
                )
            },
            confirmButton = {
                Button(onClick = {
                    showBillConfirmDialog = false
                    cartViewModel.requestBill()
                }) {
                    Text("Sim, pedir conta")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBillConfirmDialog = false }) {
                    Text("Cancelar")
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
                        Text("Meus Pedidos", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Mesa ${cartState.tableNumber}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar")
                    }
                },
                actions = {
                    IconButton(onClick = { cartViewModel.loadTableOrders() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Atualizar")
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
                                text = "Total em aberto (${cartState.tableOrders.size} pedido(s))",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "R$ %.2f".format(totalOpen),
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
                                Text("Dividir Conta")
                            }
                            Button(
                                onClick = { showBillConfirmDialog = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CreditCard, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Pedir Conta")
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
                            text = "Nenhum pedido enviado ainda",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Os pedidos em aberto da Mesa ${cartState.tableNumber} aparecerão aqui em tempo real.",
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
                                        text = "Você tem ${cartState.itemCount} item(ns) no carrinho aguardando envio. Volte ao cardápio e abra o carrinho para finalizar!",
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
        "pendente" -> Triple(Color(0xFFFFA000), Icons.Default.Schedule, "Aguardando")
        "em_preparo" -> Triple(Color(0xFF2196F3), Icons.Default.LocalDining, "Preparando")
        "pronto" -> Triple(Color(0xFF4CAF50), Icons.Default.CheckCircle, "Pronto")
        "em_entrega" -> Triple(Color(0xFF00BCD4), Icons.Default.DeliveryDining, "A caminho")
        "entregue" -> Triple(Color(0xFF9E9E9E), Icons.Default.Done, "Entregue")
        "cancelado" -> Triple(Color(0xFFF44336), Icons.Default.Cancel, "Cancelado")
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
                        text = "Pedido #${order.numeroPedido}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${order.itens.sumOf { it.quantidade }} item(ns) • R$ %.2f • ${order.horaPedido}".format(order.total),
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
                                text = "   Obs: ${item.observacao}",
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
                    Text("Avaliar", color = Color(0xFFFFD700), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
