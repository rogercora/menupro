package com.menupro.mesadigital.ui.cashier

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import com.menupro.mesadigital.network.CashierPaymentItemApi
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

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
    val mesaOrigemPendencia: Int? = null,
    val observacoes: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashierScreen(
    onNavigateBack: () -> Unit = {},
    onNavigateToTransactions: () -> Unit = {},
    onNavigateToReservations: () -> Unit = {},
    onNavigateToDelivery: () -> Unit = {},
    onLogout: () -> Unit,
    viewModel: CashierViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale("pt", "BR")) }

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
                    TextButton(onClick = onNavigateToDelivery) {
                        Icon(
                            Icons.Default.DeliveryDining,
                            contentDescription = null,
                            tint = Color(0xFFFF8A65),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Delivery", color = Color(0xFFFF8A65), fontWeight = FontWeight.SemiBold)
                    }

                    TextButton(onClick = onNavigateToReservations) {
                        Icon(
                            Icons.Default.EventSeat,
                            contentDescription = null,
                            tint = Color(0xFF90CAF9),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reservas", color = Color(0xFF90CAF9), fontWeight = FontWeight.SemiBold)
                    }

                    TextButton(onClick = onNavigateToTransactions) {
                        Icon(
                            Icons.Default.ReceiptLong,
                            contentDescription = null,
                            tint = Color(0xFF00BCD4),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Transações", color = Color(0xFF00BCD4), fontWeight = FontWeight.SemiBold)
                    }

                    TextButton(onClick = { viewModel.openTipsDialog() }) {
                        Icon(
                            Icons.Default.VolunteerActivism,
                            contentDescription = null,
                            tint = Color(0xFF4CAF50),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Gorjetas", color = Color(0xFF4CAF50), fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(modifier = Modifier.width(6.dp))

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
                                    Text("Nenhum pagamento pendente", color = Color.Gray)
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
            }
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
        "para_levar" -> Color(0xFF9C27B0)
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
                            text = "SEM PAGAMENTO",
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
                        "Pedido #${order.numeroPedido}",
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
                                    "Mesa $displayMesa (liberada)"
                                order.tipo == "mesa" && displayMesa != null ->
                                    "Mesa $displayMesa"
                                order.tipo == "delivery" -> "Delivery"
                                order.tipo == "para_levar" -> "Para Levar"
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
                    "Cliente: ${order.clienteNome}",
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
                        "Motivo: $reasonLine",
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
                        text = "Pago ${currencyFormat.format(order.valorPago)} • Falta ${currencyFormat.format(order.valorRestante)}",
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
                    Text("Imprimir Recibo", fontWeight = FontWeight.SemiBold)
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
    onWriteOffLoss: (motivo: String) -> Unit = {}
) {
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
            title = { Text("Dar Baixa como Perda") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Esta ação cancelará a pendência do Pedido #${order.numeroPedido} (${currencyFormat.format(order.valorRestante)}) e ficará registrada na auditoria.",
                        fontSize = 13.sp,
                        color = Color(0xFFFFCC80)
                    )
                    OutlinedTextField(
                        value = writeOffReason,
                        onValueChange = { writeOffReason = it },
                        label = { Text("Motivo obrigatório") },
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
                    Text("Confirmar Baixa", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWriteOffDialog = false }) {
                    Text("Cancelar")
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
                    Column {
                        Text(
                            text = buildString {
                                append("Pagamento - Pedido #${order.numeroPedido}")
                                if (displayMesa != null) append(" • Mesa $displayMesa")
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = buildString {
                                if (displayMesa != null) {
                                    append(
                                        if (order.mesaNumero == null) "Mesa $displayMesa (liberada com pendência)"
                                        else "Mesa $displayMesa"
                                    )
                                }
                                if (order.clienteNome != null) {
                                    if (isNotEmpty()) append(" • ")
                                    append("Cliente: ${order.clienteNome}")
                                }
                                if (order.horaPedido.isNotBlank()) {
                                    if (isNotEmpty()) append(" • ")
                                    append("Horário: ${order.horaPedido}")
                                }
                            },
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        if (walkoutReason != null) {
                            Text(
                                text = "Motivo: $walkoutReason",
                                fontSize = 12.sp,
                                color = Color(0xFFFF8A80)
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showDiscountSection = !showDiscountSection }) {
                            Icon(Icons.Default.Percent, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Desconto")
                        }
                        IconButton(onClick = onDismiss, enabled = !isLoading) {
                            Icon(Icons.Default.Close, contentDescription = "Fechar", tint = Color.Gray)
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
                                "Limite: ${String.format(Locale.US, "%.0f", maxDiscountPercent)}%"
                            } else {
                                "Sem limite"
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
                                label = { Text("Motivo") },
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
                                Text("Aplicar")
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
                                SummaryRow("Subtotal:", currencyFormat.format(order.subtotal))
                                if (order.taxaServico > 0) {
                                    SummaryRow("Taxa de serviço:", currencyFormat.format(order.taxaServico))
                                }
                                if (order.desconto > 0) {
                                    SummaryRow(
                                        "Desconto (${String.format(Locale.US, "%.0f", order.descontoPercentual)}%):",
                                        "-${currencyFormat.format(order.desconto)}",
                                        Color(0xFF4CAF50)
                                    )
                                }
                                HorizontalDivider(modifier = Modifier.padding(vertical = 3.dp))
                                SummaryRow("TOTAL:", currencyFormat.format(order.total), bold = true)
                                if (order.valorPago > 0) {
                                    SummaryRow("Já pago:", currencyFormat.format(order.valorPago), Color(0xFF90CAF9))
                                    SummaryRow("Falta pagar:", currencyFormat.format(order.valorRestante), Color(0xFFFF6B35), bold = true)
                                }
                            }
                        }

                        if (order.pagamentos.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Parciais já registrados:", fontWeight = FontWeight.Medium, fontSize = 11.sp, color = Color.Gray)
                                order.pagamentos.forEach { p ->
                                    Text(
                                        text = "• ${p.nomePagador ?: "Cliente"} — ${p.forma.uppercase()} ${currencyFormat.format(p.valor)}" +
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
                                    "Dividir por quantas pessoas / partes?",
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
                                        Icon(Icons.Default.Remove, contentDescription = "Diminuir partes", modifier = Modifier.size(18.dp))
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
                                        label = { Text("Partes") }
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
                                        Icon(Icons.Default.Add, contentDescription = "Aumentar partes", modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.weight(1f))
                                    listOf(1, 2, 3, 4).forEach { n ->
                                        FilterChip(
                                            selected = splitParts == n,
                                            onClick = { applySplit(n) },
                                            label = { Text(if (n == 1) "Total" else "${n}x", fontSize = 11.sp) }
                                        )
                                    }
                                }
                                if (splitParts > 1) {
                                    Text(
                                        text = "Parte: 1 de $splitParts = ${currencyFormat.format(order.valorRestante / splitParts)}",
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
                            label = { Text("Valor da conta agora (R$)") },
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
                                        text = "Gorjeta sugerida ($defaultTipPercent%)",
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
                                            text = if (tipWaived) "Aplicar $defaultTipPercent%" else "Hoje não",
                                            color = if (tipWaived) Color(0xFF4CAF50) else Color(0xFFFF80AB),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                if (!tipWaived) {
                                    OutlinedTextField(
                                        value = tipText,
                                        onValueChange = { tipText = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                                        label = { Text("Valor da gorjeta (R$)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    Text("Sem gorjeta neste pagamento.", fontSize = 12.sp, color = Color.Gray)
                                }
                            }
                        }
                    }

                    // RIGHT COLUMN: Payer + Payment Methods (always visible!) + Total Now + Confirm
                    Column(
                        modifier = Modifier
                            .weight(0.95f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = payerName,
                            onValueChange = { payerName = it },
                            label = { Text("Nome do pagador (opcional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = "Forma de Pagamento:",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color.White
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PaymentMethodOption(
                                icon = Icons.Default.QrCode,
                                label = "PIX",
                                selected = selectedMethod == "pix",
                                onClick = { selectedMethod = "pix" }
                            )
                            PaymentMethodOption(
                                icon = Icons.Default.Money,
                                label = "Dinheiro",
                                selected = selectedMethod == "dinheiro",
                                onClick = { selectedMethod = "dinheiro" }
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
                            PaymentMethodOption(
                                icon = Icons.Default.CardGiftcard,
                                label = "Voucher",
                                selected = selectedMethod == "voucher",
                                onClick = { selectedMethod = "voucher" }
                            )
                        }

                        if (selectedMethod == null) {
                            Text(
                                text = "Selecione uma forma de pagamento para liberar a confirmação.",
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
                                Text("COBRAR AGORA:", fontWeight = FontWeight.Bold, color = Color.White)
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
                                    Text("Dar Baixa (Perda)", fontSize = 12.sp)
                                }
                                Spacer(modifier = Modifier.weight(1f))
                            }
                            TextButton(onClick = onDismiss, enabled = !isLoading) {
                                Text("Cancelar")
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
                                        if (isPartial) "Registrar Parcial" else "Confirmar Pagamento",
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
