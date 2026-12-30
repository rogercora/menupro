package com.menupro.mesadigital.ui.kitchen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.menupro.mesadigital.ui.i18n.t
import java.util.concurrent.TimeUnit
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KitchenScreen(
    onNavigateBack: () -> Unit,
    onLogout: () -> Unit = {},
    viewModel: KitchenViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showHospitalityPrep by remember { mutableStateOf(false) }

    // Live timer tick every 30s so elapsed minutes update automatically
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000L)
            nowMillis = System.currentTimeMillis()
        }
    }
    
    // Error snackbar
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Restaurant,
                            contentDescription = null,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(t("Cozinha", "Kitchen"), fontWeight = FontWeight.Bold)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    // Filter chips
                    FilterChip(
                        selected = uiState.selectedFilter == null,
                        onClick = { viewModel.setFilter(null) },
                        label = { Text(t("Todos", "All")) },
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    FilterChip(
                        selected = uiState.selectedFilter == OrderType.MESA,
                        onClick = { viewModel.setFilter(OrderType.MESA) },
                        label = { Text(t("Mesa", "Table")) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF4CAF50).copy(alpha = 0.2f)
                        ),
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    FilterChip(
                        selected = uiState.selectedFilter == OrderType.DELIVERY,
                        onClick = { viewModel.setFilter(OrderType.DELIVERY) },
                        label = { Text(t("Delivery", "Delivery")) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFFFF9800).copy(alpha = 0.2f)
                        ),
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    FilterChip(
                        selected = uiState.selectedFilter == OrderType.PARA_LEVAR,
                        onClick = { viewModel.setFilter(OrderType.PARA_LEVAR) },
                        label = { Text(t("Para Levar", "Takeaway")) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF9C27B0).copy(alpha = 0.2f)
                        ),
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    
                    // Hospitality Prep trigger (only when Chef/Kitchen events exist)
                    if (uiState.hospitalityPrep.isNotEmpty()) {
                        FilterChip(
                            selected = showHospitalityPrep,
                            onClick = { showHospitalityPrep = true },
                            label = {
                                Text(
                                    t("Hospitality (${uiState.hospitalityPrep.size})", "Hospitality (${uiState.hospitalityPrep.size})"),
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color(0xFFF59E0B).copy(alpha = 0.18f),
                                labelColor = Color(0xFFFBBF24)
                            ),
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }

                    // Refresh button
                    IconButton(onClick = { viewModel.loadOrders(); viewModel.loadHospitalityPrep() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"))
                    }
                    
                    // Logout button
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = t("Sair", "Sign out"), tint = Color.Red)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            )
        }
    ) { padding ->
        if (uiState.isLoading && uiState.orders.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            // Kanban columns
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Pending column
                KanbanColumn(
                    title = t("Pendente", "Pending"),
                    count = uiState.pendingOrders.size,
                    color = Color(0xFFFFA726),
                    orders = uiState.pendingOrders,
                    nowMillis = nowMillis,
                    modifier = Modifier.weight(1f),
                    onStartPreparing = { viewModel.startPreparing(it) },
                    onPrint = { viewModel.openPrintPreview(it) }
                )
                
                // Preparing column
                KanbanColumn(
                    title = t("Preparando", "Preparing"),
                    count = uiState.preparingOrders.size,
                    color = Color(0xFF42A5F5),
                    orders = uiState.preparingOrders,
                    nowMillis = nowMillis,
                    modifier = Modifier.weight(1f),
                    onMarkReady = { viewModel.markAsReady(it) },
                    onPrint = { viewModel.openPrintPreview(it) }
                )
                
                // Ready column
                KanbanColumn(
                    title = t("Pronto", "Ready"),
                    count = uiState.readyOrders.size,
                    color = Color(0xFF66BB6A),
                    orders = uiState.readyOrders,
                    nowMillis = nowMillis,
                    modifier = Modifier.weight(1f),
                    onMarkDelivered = { viewModel.markAsDelivered(it) },
                    onPrint = { viewModel.openPrintPreview(it) }
                )
            }
        }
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

    if (showHospitalityPrep) {
        AlertDialog(
            onDismissRequest = { showHospitalityPrep = false },
            title = { Text(t("Agenda Hospitality (Cozinha)", "Hospitality Kitchen Prep")) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    uiState.hospitalityPrep.forEach { ev ->
                        var noteInput by remember(ev.id) { mutableStateOf("") }
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${ev.codigo} · ${ev.tituloEvento}", fontWeight = FontWeight.Bold, color = Color.White)
                                Text("📅 ${ev.dataEvento}  ⏰ ${ev.horaInicio}  •  👥 ${ev.quantidadePessoas} pax  •  📍 ${ev.localSala}", color = Color(0xFF38BDF8), fontSize = 12.sp)
                                ev.itens.forEach { it ->
                                    Text("• ${it.quantidade}× ${it.nome}", color = Color(0xFFE2E8F0), fontSize = 12.sp)
                                }
                                if (ev.alergenosEvento.isNotEmpty() || ev.restricoesDieteticas.isNotEmpty()) {
                                    Text("⚠️ ${(ev.restricoesDieteticas + ev.alergenosEvento).joinToString(", ")}", color = Color(0xFFF87171), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                if (!ev.notasCozinhaChef.isNullOrBlank()) {
                                    Text("📝 ${ev.notasCozinhaChef}", color = Color(0xFFFBBF24), fontSize = 12.sp)
                                }
                                ev.mensagens.forEach { m ->
                                    Text("${m.autorNome}: ${m.mensagem}", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = noteInput,
                                        onValueChange = { noteInput = it },
                                        placeholder = { Text(t("Nota p/ Hospitality...", "Note to Hospitality..."), fontSize = 11.sp) },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                    Button(onClick = {
                                        if (noteInput.isNotBlank()) {
                                            viewModel.sendHospitalityPrepNote(ev.id, noteInput)
                                            noteInput = ""
                                        }
                                    }) { Text(t("Enviar", "Send")) }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHospitalityPrep = false }) { Text(t("Fechar", "Close")) }
            }
        )
    }
}

@Composable
private fun KanbanColumn(
    title: String,
    count: Int,
    color: Color,
    orders: List<KitchenOrder>,
    nowMillis: Long,
    modifier: Modifier = Modifier,
    onStartPreparing: ((String) -> Unit)? = null,
    onMarkReady: ((String) -> Unit)? = null,
    onMarkDelivered: ((String) -> Unit)? = null,
    onPrint: ((KitchenOrder) -> Unit)? = null
) {
    Card(
        modifier = modifier.fillMaxHeight(),
        colors = CardDefaults.cardColors(
            containerColor = color.copy(alpha = 0.1f)
        )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Column header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(color.copy(alpha = 0.3f))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = Color.Black
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(color),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = count.toString(),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontSize = 14.sp
                    )
                }
            }
            
            // Orders list
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(orders, key = { it.id }) { order ->
                    OrderCard(
                        order = order,
                        nowMillis = nowMillis,
                        onStartPreparing = onStartPreparing,
                        onMarkReady = onMarkReady,
                        onMarkDelivered = onMarkDelivered,
                        onPrint = onPrint
                    )
                }
            }
        }
    }
}

@Composable
private fun OrderCard(
    order: KitchenOrder,
    nowMillis: Long,
    onStartPreparing: ((String) -> Unit)? = null,
    onMarkReady: ((String) -> Unit)? = null,
    onMarkDelivered: ((String) -> Unit)? = null,
    onPrint: ((KitchenOrder) -> Unit)? = null
) {
    val typeColor = when (order.tipo) {
        OrderType.MESA -> Color(0xFF4CAF50)
        OrderType.DELIVERY -> Color(0xFFFF9800)
        OrderType.PARA_LEVAR -> Color(0xFF9C27B0)
    }

    // Calculate elapsed time dynamically
    val elapsedMinutes = TimeUnit.MILLISECONDS.toMinutes((nowMillis - order.horaPedido).coerceAtLeast(0L))
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Order number and type badge
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "#${order.numeroPedido}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = typeColor.copy(alpha = 0.2f)
                    ) {
                        Text(
                            text = if (order.tipo == OrderType.MESA) {
                                t("Mesa ${order.mesaNumero}", "Table ${order.mesaNumero}")
                            } else {
                                t(order.tipo.displayName, order.tipo.displayNameEn)
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = typeColor
                        )
                    }
                }
                
                // Timer + print button
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onPrint != null) {
                        FilledTonalIconButton(
                            onClick = { onPrint(order) },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                Icons.Default.Print,
                                contentDescription = t("Imprimir Comanda", "Print Kitchen Ticket"),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Icon(
                        Icons.Default.Timer,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (elapsedMinutes > 15) Color.Red else Color.Gray
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${elapsedMinutes}min",
                        fontSize = 14.sp,
                        fontWeight = if (elapsedMinutes > 15) FontWeight.Bold else FontWeight.Normal,
                        color = if (elapsedMinutes > 15) Color.Red else Color.Gray
                    )
                }
            }
            
            // Customer name
            if (!order.clienteNome.isNullOrBlank()) {
                Text(
                    text = order.clienteNome,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            
            // Items list
            order.items.forEach { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${item.quantidade}x",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = item.nomeProduto,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (item.variacoes.isNotEmpty()) {
                    Text(
                        text = "• " + item.variacoes.joinToString(" • "),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 24.dp)
                    )
                }
                if (!item.observacao.isNullOrBlank()) {
                    Text(
                        text = "→ ${item.observacao}",
                        fontSize = 12.sp,
                        color = Color(0xFFE65100),
                        modifier = Modifier.padding(start = 24.dp),
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            
            // Action button
            Spacer(modifier = Modifier.height(8.dp))
            
            when (order.status) {
                OrderStatus.PENDENTE -> {
                    Button(
                        onClick = { onStartPreparing?.invoke(order.id) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF42A5F5)
                        )
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(t("Iniciar Preparo", "Start Preparing"))
                    }
                }
                OrderStatus.EM_PREPARO -> {
                    Button(
                        onClick = { onMarkReady?.invoke(order.id) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF66BB6A)
                        )
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(t("Marcar Pronto", "Mark Ready"))
                    }
                }
                OrderStatus.PRONTO -> {
                    if (order.tipo == OrderType.DELIVERY) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF4CAF50).copy(alpha = 0.2f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF66BB6A))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF81C784),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    t("Pronto — Aguardando Retirada / Delivery", "Ready — Awaiting Collection / Delivery"),
                                    color = Color(0xFF81C784),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    } else {
                        Button(
                            onClick = { onMarkDelivered?.invoke(order.id) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF9E9E9E)
                            )
                        ) {
                            Icon(Icons.Default.Done, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(t("Entregue", "Delivered"))
                        }
                    }
                }
            }
        }
    }
}
