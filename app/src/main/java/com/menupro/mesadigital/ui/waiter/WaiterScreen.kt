package com.menupro.mesadigital.ui.waiter

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import kotlinx.coroutines.delay
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout

data class TableStatus(
    val id: String,
    val numero: Int,
    val status: String, // livre, ocupada, aguardando, conta_pedida
    val clienteNome: String? = null,
    val pedidosAtivos: Int = 0,
    val valorEmAberto: Double = 0.0,
    val tempoOcupacao: Int = 0, // minutos
    val chamandoGarcom: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaiterScreen(
    onNavigateBack: () -> Unit = {},
    onNavigateToReservations: () -> Unit = {},
    onLogout: () -> Unit,
    onFazerPedido: (mesaNumero: Int, clienteNome: String?) -> Unit = { _, _ -> },
    viewModel: WaiterViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    
    // Auto-refresh
    LaunchedEffect(Unit) {
        while (true) {
            delay(15000) // Refresh every 15 seconds
            viewModel.loadTables()
        }
    }
    
    val snackbarHostState = remember { SnackbarHostState() }
    
    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }
    
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Garçom", "Waiter"), fontWeight = FontWeight.Bold)
                        Text(
                            t("Visão das Mesas", "Table Overview"),
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    if (appLocale.isModuleEnabled("reservas")) {
                        TextButton(onClick = onNavigateToReservations) {
                            Icon(
                                Icons.Default.EventSeat,
                                contentDescription = null,
                                tint = Color(0xFF90CAF9),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(t("Reservas", "Bookings"), color = Color(0xFF90CAF9), fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Filter for tables calling waiter
                    if (uiState.tables.any { it.chamandoGarcom }) {
                        Badge(
                            containerColor = Color.Red
                        ) {
                            Text(
                                uiState.tables.count { it.chamandoGarcom }.toString(),
                                color = Color.White
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            Icons.Default.NotificationsActive,
                            contentDescription = t("Chamados", "Calls"),
                            tint = Color.Red
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    
                    IconButton(onClick = { viewModel.loadTables() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"))
                    }
                    
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = t("Sair", "Sign out"), tint = Color.Red)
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
            uiState.alertBanner?.let { banner ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .align(Alignment.TopCenter),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFF6B35)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(banner, color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                        IconButton(onClick = { viewModel.dismissAlertBanner() }) {
                            Icon(Icons.Default.Close, contentDescription = t("Fechar", "Close"), tint = Color.White)
                        }
                    }
                }
            }

            if (uiState.isLoading && uiState.tables.isEmpty()) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color(0xFFFF6B35)
                )
            } else if (uiState.tables.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Default.TableBar,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = Color.Gray
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        t("Nenhuma mesa cadastrada", "No tables configured"),
                        color = Color.Gray,
                        fontSize = 16.sp
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Summary row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        StatusSummaryChip(
                            label = t("Livres", "Available"),
                            count = uiState.tables.count { it.status == "livre" },
                            color = Color(0xFF4CAF50)
                        )
                        StatusSummaryChip(
                            label = t("Ocupadas", "Occupied"),
                            count = uiState.tables.count { it.status == "ocupada" },
                            color = Color(0xFF2196F3)
                        )
                        StatusSummaryChip(
                            label = t("Aguardando", "Waiting"),
                            count = uiState.tables.count { it.status == "aguardando" },
                            color = Color(0xFFFF9800)
                        )
                        StatusSummaryChip(
                            label = t("Conta", "Bill"),
                            count = uiState.tables.count { it.status == "conta_pedida" },
                            color = Color(0xFFE91E63)
                        )
                    }
                    
                    // Tables grid
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 150.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(uiState.tables.sortedBy { it.numero }) { table ->
                            TableCard(
                                table = table,
                                onClick = { viewModel.selectTable(table) }
                            )
                        }
                    }
                }
            }
        }
    }
    
    // Table detail dialog
    uiState.selectedTable?.let { table ->
        TableDetailDialog(
            table = table,
            onDismiss = { viewModel.clearSelectedTable() },
            onMarkAttended = { viewModel.markWaiterAttended(table.id) },
            onRequestBill = { viewModel.requestBill(table.id) },
            onFreeTable = { viewModel.freeTable(table.id) },
            onFreeTableWithPending = { motivo -> viewModel.freeTableWithPending(table.id, motivo) },
            onFazerPedido = {
                viewModel.clearSelectedTable()
                onFazerPedido(table.numero, table.clienteNome)
            }
        )
    }
}

@Composable
private fun StatusSummaryChip(
    label: String,
    count: Int,
    color: Color
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = color.copy(alpha = 0.2f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(color),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    count.toString(),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                label,
                color = Color.White,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun TableCard(
    table: TableStatus,
    onClick: () -> Unit
) {
    val statusColor = when (table.status) {
        "livre" -> Color(0xFF4CAF50)
        "ocupada" -> Color(0xFF2196F3)
        "aguardando" -> Color(0xFFFF9800)
        "conta_pedida" -> Color(0xFFE91E63)
        else -> Color.Gray
    }
    
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (table.chamandoGarcom) 
                Color.Red.copy(alpha = 0.3f) 
            else 
                Color.White.copy(alpha = 0.1f)
        ),
        border = if (table.chamandoGarcom) 
            androidx.compose.foundation.BorderStroke(2.dp, Color.Red)
        else null
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Calling waiter indicator
            if (table.chamandoGarcom) {
                Icon(
                    Icons.Default.NotificationsActive,
                    contentDescription = t("Chamando", "Calling"),
                    tint = Color.Red,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(20.dp)
                )
            }
            
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = t("Mesa ${table.numero}", "Table ${table.numero}"),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(statusColor.copy(alpha = 0.3f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = when (table.status) {
                                "livre" -> t("Livre", "Available")
                                "ocupada" -> t("Ocupada", "Occupied")
                                "aguardando" -> t("Aguardando", "Waiting")
                                "conta_pedida" -> t("Conta", "Bill")
                                else -> table.status
                            },
                            fontSize = 10.sp,
                            color = statusColor,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                
                Column {
                    if (table.pedidosAtivos > 0) {
                        val openValue = formatMoney(table.valorEmAberto)
                        Text(
                            text = t(
                                "${table.pedidosAtivos} pedido(s) • $openValue",
                                "${table.pedidosAtivos} order(s) • $openValue"
                            ),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (table.status == "livre") Color(0xFFFF5252) else Color.White.copy(alpha = 0.85f)
                        )
                    }
                    if (table.status != "livre" && table.tempoOcupacao > 0) {
                        Text(
                            text = "${table.tempoOcupacao} min",
                            fontSize = 12.sp,
                            color = if (table.tempoOcupacao > 60) Color(0xFFFF9800) else Color.White.copy(alpha = 0.5f)
                        )
                    }
                }
            }
            
            // Status indicator bar at bottom
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(statusColor)
            )
        }
    }
}

@Composable
private fun TableDetailDialog(
    table: TableStatus,
    onDismiss: () -> Unit,
    onMarkAttended: () -> Unit,
    onRequestBill: () -> Unit,
    onFreeTable: () -> Unit = {},
    onFreeTableWithPending: (motivo: String) -> Unit = {},
    onFazerPedido: () -> Unit = {}
) {
    var showPendingReleaseDialog by remember { mutableStateOf(false) }

    if (showPendingReleaseDialog) {
        val walkoutReason = t("Cliente saiu sem pagar", "Customer left without paying")
        val counterReason = t("Foi pagar no balcão", "Paying at the counter")
        var motivo by remember { mutableStateOf(walkoutReason) }
        val openAmountText = formatMoney(table.valorEmAberto)
        AlertDialog(
            onDismissRequest = { showPendingReleaseDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFF44336))
                    Spacer(Modifier.width(8.dp))
                    Text(t("Liberar Mesa ${table.numero} c/ Pendência", "Clear Table ${table.numero} w/ Pending"))
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        t(
                            "Há ${table.pedidosAtivos} pedido(s) sem pagamento ($openAmountText).",
                            "There are ${table.pedidosAtivos} unpaid order(s) ($openAmountText)."
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFFCC80)
                    )
                    Text(
                        t(
                            "A mesa ficará livre para o próximo cliente, mas a conta NÃO será apagada: ela irá em destaque vermelho para o Caixa e gerará alerta para o Gerente.",
                            "The table will become available for the next guest, but the bill will NOT be deleted: it will be highlighted in red at the Till and alert the Manager."
                        ),
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = motivo == walkoutReason,
                            onClick = { motivo = walkoutReason },
                            label = { Text(t("Saiu sem pagar", "Left without paying"), fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = motivo == counterReason,
                            onClick = { motivo = counterReason },
                            label = { Text(t("Pagar no balcão", "Pay at counter"), fontSize = 12.sp) }
                        )
                    }
                    OutlinedTextField(
                        value = motivo,
                        onValueChange = { motivo = it },
                        label = { Text(t("Motivo / Observação", "Reason / Note")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPendingReleaseDialog = false
                        onFreeTableWithPending(
                            motivo.ifBlank {
                                AppLocaleManager.t("Cliente saiu sem pagar", "Customer left without paying")
                            }
                        )
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF44336))
                ) {
                    Text(t("Confirmar Liberação", "Confirm Clear"), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPendingReleaseDialog = false }) {
                    Text(t("Cancelar", "Cancel"))
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.TableBar, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(t("Mesa ${table.numero}", "Table ${table.numero}"))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (table.clienteNome != null) {
                    Text(t("Cliente: ${table.clienteNome}", "Customer: ${table.clienteNome}"))
                }
                val statusLabel = when (table.status) {
                    "livre" -> t("Livre", "Available")
                    "ocupada" -> t("Ocupada", "Occupied")
                    "aguardando" -> t("Aguardando", "Waiting")
                    "conta_pedida" -> t("Conta Pedida", "Bill Requested")
                    else -> table.status
                }
                Text(t("Status: $statusLabel", "Status: $statusLabel"))
                if (table.pedidosAtivos > 0) {
                    val openAmountText = formatMoney(table.valorEmAberto)
                    Text(
                        t(
                            "Conta em aberto: ${table.pedidosAtivos} pedido(s) • $openAmountText",
                            "Open bill: ${table.pedidosAtivos} order(s) • $openAmountText"
                        ),
                        color = Color(0xFFFFB74D),
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (table.tempoOcupacao > 0) {
                    Text(t("Tempo: ${table.tempoOcupacao} minutos", "Time: ${table.tempoOcupacao} minutes"))
                }
                if (table.chamandoGarcom) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = Color.Red.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = Color.Red
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(t("Cliente chamando!", "Customer calling!"), color = Color.Red)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (table.chamandoGarcom) {
                        Button(
                            onClick = {
                                onMarkAttended()
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                        ) {
                            Text(t("Atendi", "Attended"))
                        }
                    }
                    if (table.status == "ocupada" || table.status == "livre") {
                        Button(
                            onClick = {
                                onFazerPedido()
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3))
                        ) {
                            Text(t("Fazer pedido", "Take order"))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (table.pedidosAtivos > 0) {
                        Button(
                            onClick = {
                                onRequestBill()
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE91E63))
                        ) {
                            Text(t("Pedir Conta", "Request Bill"))
                        }
                        OutlinedButton(
                            onClick = { showPendingReleaseDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF5252)),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF5252))
                        ) {
                            Text(t("Liberar c/ Pendência", "Clear w/ Pending"))
                        }
                    } else if (table.status != "livre") {
                        Button(
                            onClick = {
                                onFreeTable()
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                        ) {
                            Text(t("Liberar Mesa", "Clear Table"))
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Fechar", "Close"))
            }
        }
    )
}
