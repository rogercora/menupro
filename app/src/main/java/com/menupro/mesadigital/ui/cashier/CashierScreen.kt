package com.menupro.mesadigital.ui.cashier

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.util.Locale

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
    val total: Double,
    val horaPedido: String,
    val formaPagamento: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashierScreen(
    onNavigateBack: () -> Unit = {},
    onLogout: () -> Unit,
    viewModel: CashierViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale("pt", "BR")) }
    
    // Auto-refresh
    LaunchedEffect(Unit) {
        while (true) {
            delay(30000) // Refresh every 30 seconds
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
                    Column {
                        Text("Caixa", fontWeight = FontWeight.Bold)
                        Text(
                            "Fechamento de Contas",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Voltar")
                    }
                },
                actions = {
                    // Today's total
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF4CAF50).copy(alpha = 0.2f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.AttachMoney,
                                contentDescription = null,
                                tint = Color(0xFF4CAF50),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                currencyFormat.format(uiState.totalToday),
                                color = Color(0xFF4CAF50),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                    
                    Spacer(modifier = Modifier.width(8.dp))
                    
                    IconButton(onClick = { viewModel.loadOrders() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Atualizar")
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
                            "Aguardando Pagamento",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = Color.White
                        )
                        Text(
                            "${uiState.pendingOrders.size} pedidos",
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
                                    Text(
                                        "Nenhum pagamento pendente",
                                        color = Color.Gray
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(uiState.pendingOrders) { order ->
                                    OrderCard(
                                        order = order,
                                        currencyFormat = currencyFormat,
                                        onClick = { viewModel.selectOrder(order) }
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
                            "Pagos Hoje",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = Color.White
                        )
                        Text(
                            "${uiState.paidOrders.size} pedidos",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(uiState.paidOrders) { order ->
                                OrderCard(
                                    order = order,
                                    currencyFormat = currencyFormat,
                                    isPaid = true,
                                    onClick = { }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    
    // Payment dialog
    uiState.selectedOrder?.let { order ->
        PaymentDialog(
            order = order,
            currencyFormat = currencyFormat,
            isLoading = uiState.isLoading,
            onDismiss = { if (!uiState.isLoading) viewModel.clearSelectedOrder() },
            onConfirmPayment = { paymentMethod ->
                viewModel.processPayment(order.id, paymentMethod)
            }
        )
    }
}

@Composable
private fun OrderCard(
    order: CashierOrder,
    currencyFormat: NumberFormat,
    isPaid: Boolean = false,
    onClick: () -> Unit
) {
    val typeColor = when (order.tipo) {
        "mesa" -> Color(0xFF4CAF50)
        "delivery" -> Color(0xFFFF9800)
        "para_levar" -> Color(0xFF9C27B0)
        else -> Color.Gray
    }
    
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isPaid) 
                Color(0xFF4CAF50).copy(alpha = 0.1f)
            else 
                Color.White.copy(alpha = 0.1f)
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "#${order.numeroPedido}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = typeColor.copy(alpha = 0.2f)
                    ) {
                        Text(
                            text = if (order.tipo == "mesa" && order.mesaNumero != null) 
                                "Mesa ${order.mesaNumero}" 
                            else when (order.tipo) {
                                "delivery" -> "Delivery"
                                "para_levar" -> "Para Levar"
                                else -> order.tipo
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
                    order.clienteNome,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.7f)
                )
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
                    currencyFormat.format(order.total),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = if (isPaid) Color(0xFF4CAF50) else Color(0xFFFF6B35)
                )
            }
        }
    }
}

@Composable
private fun PaymentDialog(
    order: CashierOrder,
    currencyFormat: NumberFormat,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirmPayment: (String) -> Unit
) {
    var selectedMethod by remember { mutableStateOf<String?>(null) }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Pagamento - Pedido #${order.numeroPedido}")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Order summary
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        if (order.mesaNumero != null) {
                            Text("Mesa ${order.mesaNumero}", fontWeight = FontWeight.Medium)
                        }
                        if (order.clienteNome != null) {
                            Text(order.clienteNome, fontSize = 14.sp)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Subtotal:")
                            Text(currencyFormat.format(order.subtotal))
                        }
                        if (order.taxaServico > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Taxa de serviço:")
                                Text(currencyFormat.format(order.taxaServico))
                            }
                        }
                        if (order.desconto > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Desconto:")
                                Text("-${currencyFormat.format(order.desconto)}", color = Color(0xFF4CAF50))
                            }
                        }
                        Divider(modifier = Modifier.padding(vertical = 8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("TOTAL:", fontWeight = FontWeight.Bold)
                            Text(
                                currencyFormat.format(order.total),
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = Color(0xFFFF6B35)
                            )
                        }
                    }
                }
                
                // Payment methods
                Text("Forma de Pagamento:", fontWeight = FontWeight.Medium)
                
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaymentMethodOption(
                        icon = Icons.Default.Money,
                        label = "Dinheiro",
                        selected = selectedMethod == "dinheiro",
                        onClick = { selectedMethod = "dinheiro" }
                    )
                    PaymentMethodOption(
                        icon = Icons.Default.QrCode,
                        label = "PIX",
                        selected = selectedMethod == "pix",
                        onClick = { selectedMethod = "pix" }
                    )
                    PaymentMethodOption(
                        icon = Icons.Default.CreditCard,
                        label = "Cartão de Crédito",
                        selected = selectedMethod == "cartao_credito",
                        onClick = { selectedMethod = "cartao_credito" }
                    )
                    PaymentMethodOption(
                        icon = Icons.Default.CreditCard,
                        label = "Cartão de Débito",
                        selected = selectedMethod == "cartao_debito",
                        onClick = { selectedMethod = "cartao_debito" }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    selectedMethod?.let { method ->
                        onConfirmPayment(method)
                    }
                },
                enabled = selectedMethod != null && !isLoading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF4CAF50)
                )
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Confirmar Pagamento")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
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
            modifier = Modifier.padding(12.dp),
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
