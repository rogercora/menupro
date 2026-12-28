package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.PedidoApi
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.compose.material.icons.automirrored.filled.ArrowBack

data class AdminOrderDto(
    val id: String,
    val numeroPedido: Int,
    val mesaNumero: Int?,
    val clienteNome: String?,
    val status: String,
    val subtotal: Double,
    val taxaServico: Double,
    val desconto: Double,
    val total: Double,
    val horaPedido: String,
    val observacoes: String?,
    val itensResumo: String,
    val itens: List<AdminOrderItemDto>,
    val motivoCancelamento: String? = null,
    val canceladoPorNome: String? = null,
    val canceladoPorPerfil: String? = null,
    val canceladoEm: String? = null
)

data class AdminOrderItemDto(
    val nomeProduto: String,
    val quantidade: Int,
    val precoTotal: Double,
    val observacao: String?
)

data class OrdersUiState(
    val orders: List<AdminOrderDto> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val selectedStatusFilter: String? = null,
    val mesaFilter: String = "",
    val selectedOrder: AdminOrderDto? = null,
    val isUpdatingStatus: Boolean = false
)

@HiltViewModel
class OrdersViewModel @Inject constructor(
    private val apiClient: ApiClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(OrdersUiState())
    val uiState: StateFlow<OrdersUiState> = _uiState.asStateFlow()

    init {
        loadOrders()
    }

    fun loadOrders() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.getOrders()
                if (response.success) {
                    val mapped = response.data?.map { it.toAdminDto() } ?: emptyList()
                    _uiState.value = _uiState.value.copy(
                        orders = mapped.sortedByDescending { it.numeroPedido },
                        isLoading = false,
                        error = null
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.message ?: response.error
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message
                )
            }
        }
    }

    fun setStatusFilter(status: String?) {
        _uiState.value = _uiState.value.copy(selectedStatusFilter = status)
    }

    fun setMesaFilter(value: String) {
        _uiState.value = _uiState.value.copy(mesaFilter = value)
    }

    fun selectOrder(order: AdminOrderDto) {
        _uiState.value = _uiState.value.copy(selectedOrder = order)
    }

    fun clearSelectedOrder() {
        _uiState.value = _uiState.value.copy(selectedOrder = null)
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun cancelOrder(orderId: String, motivo: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isUpdatingStatus = true)
            try {
                val response = apiClient.updateOrderStatus(orderId, "cancelado", motivo)
                if (response.success) {
                    loadOrders()
                    _uiState.value = _uiState.value.copy(
                        isUpdatingStatus = false,
                        selectedOrder = null
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isUpdatingStatus = false,
                        error = response.message ?: response.error
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isUpdatingStatus = false,
                    error = e.message
                )
            }
        }
    }
}

private fun PedidoApi.toAdminDto(): AdminOrderDto {
    val itensDto = itens.map {
        AdminOrderItemDto(
            nomeProduto = it.nomeProduto,
            quantidade = it.quantidade,
            precoTotal = it.precoTotal,
            observacao = it.observacao
        )
    }
    val resumo = if (itensDto.isNotEmpty()) {
        itensDto.joinToString(separator = ", ") { item ->
            "${item.quantidade}x ${item.nomeProduto}"
        }
    } else {
        observacoes ?: ""
    }
    return AdminOrderDto(
        id = id,
        numeroPedido = numeroPedido,
        mesaNumero = mesaNumero,
        clienteNome = clienteNome,
        status = status,
        subtotal = subtotal,
        taxaServico = taxaServico,
        desconto = desconto,
        total = total,
        horaPedido = horaPedido,
        observacoes = observacoes,
        itensResumo = resumo,
        itens = itensDto,
        motivoCancelamento = motivoCancelamento,
        canceladoPorNome = canceladoPorNome,
        canceladoPorPerfil = canceladoPorPerfil,
        canceladoEm = canceladoEm
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrdersManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: OrdersViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()

    val filteredOrders = uiState.orders
        .filter { order ->
            uiState.selectedStatusFilter?.let { filter ->
                order.status.equals(filter, ignoreCase = true)
            } ?: true
        }
        .filter { order ->
            val mesaFilter = uiState.mesaFilter.trim()
            if (mesaFilter.isBlank()) true
            else {
                val asInt = mesaFilter.toIntOrNull()
                if (asInt != null) order.mesaNumero == asInt
                else order.numeroPedido.toString().contains(mesaFilter)
            }
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("Pedidos (Admin)", "Orders (Admin)")) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadOrders() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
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
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                // Filters row
                FiltersRow(
                    statusFilter = uiState.selectedStatusFilter,
                    mesaFilter = uiState.mesaFilter,
                    onStatusSelected = { viewModel.setStatusFilter(it) },
                    onMesaFilterChange = { viewModel.setMesaFilter(it) }
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (uiState.isLoading && uiState.orders.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = Color(0xFFFF6B35))
                    }
                } else if (filteredOrders.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = t("Nenhum pedido encontrado", "No orders found"),
                            color = Color.White.copy(alpha = 0.7f)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredOrders) { order ->
                            OrderRowCard(
                                order = order,
                                onClick = { viewModel.selectOrder(order) }
                            )
                        }
                    }
                }
            }

            if (uiState.error != null) {
                Snackbar(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp),
                    action = {
                        TextButton(onClick = { viewModel.clearError() }) {
                            Text("OK", color = Color.White)
                        }
                    }
                ) {
                    Text(uiState.error ?: "")
                }
            }
        }
    }

    uiState.selectedOrder?.let { selected ->
        OrderDetailsDialog(
            order = selected,
            onDismiss = { viewModel.clearSelectedOrder() },
            onCancelOrder = { orderId, reason -> viewModel.cancelOrder(orderId, reason) },
            isCancelling = uiState.isUpdatingStatus
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FiltersRow(
    statusFilter: String?,
    mesaFilter: String,
    onStatusSelected: (String?) -> Unit,
    onMesaFilterChange: (String) -> Unit
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                Icons.Default.FilterAlt,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.7f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = t("Filtros", "Filters"),
                color = Color.White,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val statuses = listOf(
                null to t("Todos", "All"),
                "pendente" to t("Pendentes", "Pending"),
                "em_preparo" to t("Preparando", "Preparing"),
                "pronto" to t("Prontos", "Ready"),
                "entregue" to t("Entregues", "Delivered"),
                "cancelado" to t("Cancelados", "Cancelled")
            )

            statuses.forEach { (value, label) ->
                FilterChip(
                    selected = statusFilter == value,
                    onClick = { onStatusSelected(value) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFFFF6B35).copy(alpha = 0.25f),
                        selectedLabelColor = Color.White
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = mesaFilter,
                onValueChange = onMesaFilterChange,
                label = { Text(t("Filtrar por mesa ou nº pedido", "Filter by table or order no.")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color(0xFFFF6B35),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.4f),
                    focusedLabelColor = Color(0xFFFF6B35),
                    unfocusedLabelColor = Color.White.copy(alpha = 0.7f),
                    cursorColor = Color(0xFFFF6B35)
                )
            )
        }
    }
}

@Composable
private fun OrderRowCard(
    order: AdminOrderDto,
    onClick: () -> Unit
) {
            val isCancelled = order.status.equals("cancelado", ignoreCase = true)
    val statusColor = when (order.status.lowercase()) {
        "pendente" -> Color(0xFFFFA726)
        "preparando", "em_preparo" -> Color(0xFF42A5F5)
        "pronto" -> Color(0xFF66BB6A)
        "entregue" -> Color(0xFF9E9E9E)
        "cancelado" -> Color(0xFFE53935)
        else -> Color.Gray
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        border = if (isCancelled) BorderStroke(1.dp, Color(0xFFE53935).copy(alpha = 0.35f)) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (isCancelled) {
                Color(0xFFE53935).copy(alpha = 0.08f)
            } else {
                Color.White.copy(alpha = 0.06f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = t("Pedido #${order.numeroPedido}", "Order #${order.numeroPedido}"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = Color.White
                    )
                    val mesaText = order.mesaNumero?.let { t("Mesa $it", "Table $it") } ?: t("Sem mesa", "No table")
                    Text(
                        text = mesaText,
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = order.horaPedido,
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = formatMoney(order.total),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = Color(0xFFFF6B35)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            order.clienteNome?.let {
                Text(
                    text = t("Cliente: $it", "Customer: $it"),
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (order.observacoes?.isNotBlank() == true) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = t("Obs: ${order.observacoes}", "Note: ${order.observacoes}"),
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isCancelled) {
                Spacer(modifier = Modifier.height(6.dp))
                val roleLabel = staffRoleLabel(order.canceladoPorPerfil)
                val actorText = when {
                    !order.canceladoPorNome.isNullOrBlank() && !roleLabel.isNullOrBlank() ->
                        "${order.canceladoPorNome} ($roleLabel)"
                    !order.canceladoPorNome.isNullOrBlank() -> order.canceladoPorNome
                    !roleLabel.isNullOrBlank() -> roleLabel
                    else -> null
                }
                val metaParts = listOfNotNull(
                    actorText?.let { t("Cancelado por: $it", "Cancelled by: $it") },
                    order.canceladoEm?.takeIf { it.isNotBlank() }
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            color = Color(0xFFE53935).copy(alpha = 0.12f),
                            shape = RoundedCornerShape(6.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" • "),
                            fontSize = 11.sp,
                            color = Color(0xFFFFCDD2),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = t(
                            "Motivo: ${order.motivoCancelamento?.takeIf { it.isNotBlank() } ?: "Motivo não informado"}",
                            "Reason: ${order.motivoCancelamento?.takeIf { it.isNotBlank() } ?: "No reason recorded"}"
                        ),
                        fontSize = 11.sp,
                        color = Color(0xFFFF8A80),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .align(Alignment.End)
                    .background(
                        color = statusColor.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(4.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = orderStatusLabel(order.status),
                    fontSize = 11.sp,
                    color = statusColor,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun OrderDetailsDialog(
    order: AdminOrderDto,
    onDismiss: () -> Unit,
    onCancelOrder: (orderId: String, motivo: String) -> Unit,
    isCancelling: Boolean
) {
    var cancelReason by remember { mutableStateOf("") }
    var showCancelError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(t("Pedido #${order.numeroPedido}", "Order #${order.numeroPedido}"))
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (order.status.equals("cancelado", ignoreCase = true)) {
                    val roleLabel = staffRoleLabel(order.canceladoPorPerfil)
                    val actorDisplay = when {
                        !order.canceladoPorNome.isNullOrBlank() && !roleLabel.isNullOrBlank() ->
                            "${order.canceladoPorNome} ($roleLabel)"
                        !order.canceladoPorNome.isNullOrBlank() -> order.canceladoPorNome
                        !roleLabel.isNullOrBlank() -> roleLabel
                        else -> t("Não registrado", "Not recorded")
                    }
                    Surface(
                        color = Color(0xFFE53935).copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, Color(0xFFE53935).copy(alpha = 0.55f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = Color(0xFFEF5350),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = t("Auditoria de Cancelamento", "Cancellation Audit"),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = Color(0xFFFF8A80)
                                )
                            }
                            Text(
                                text = t("Cancelado por: $actorDisplay", "Cancelled by: $actorDisplay"),
                                fontSize = 13.sp,
                                color = Color.White
                            )
                            if (!order.canceladoEm.isNullOrBlank()) {
                                Text(
                                    text = t("Data/Hora: ${order.canceladoEm}", "Date & Time: ${order.canceladoEm}"),
                                    fontSize = 13.sp,
                                    color = Color.White
                                )
                            }
                            Text(
                                text = t(
                                    "Motivo: ${order.motivoCancelamento?.takeIf { it.isNotBlank() } ?: "Não informado"}",
                                    "Reason: ${order.motivoCancelamento?.takeIf { it.isNotBlank() } ?: "Not provided"}"
                                ),
                                fontSize = 13.sp,
                                color = Color(0xFFFFCDD2),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                Text(
                    text = t("Mesa: ${order.mesaNumero ?: "-"}", "Table: ${order.mesaNumero ?: "-"}"),
                    fontWeight = FontWeight.Medium
                )
                order.clienteNome?.let {
                    Text(t("Cliente: $it", "Customer: $it"))
                }
                Text(t("Status: ${orderStatusLabel(order.status)}", "Status: ${orderStatusLabel(order.status)}"))
                Text(t("Horário: ${order.horaPedido}", "Time: ${order.horaPedido}"))

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = t("Valores", "Totals"),
                    fontWeight = FontWeight.SemiBold
                )
                Text("Subtotal: ${formatMoney(order.subtotal)}")
                if (order.taxaServico > 0) {
                    Text(t("Taxa de serviço: ${formatMoney(order.taxaServico)}", "Service charge: ${formatMoney(order.taxaServico)}"))
                }
                if (order.desconto > 0) {
                    Text(t("Desconto: ${formatMoney(order.desconto)}", "Discount: ${formatMoney(order.desconto)}"))
                }
                Text(
                    text = "Total: ${formatMoney(order.total)}",
                    fontWeight = FontWeight.Bold
                )

                if (order.observacoes?.isNotBlank() == true) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = t("Observações:", "Notes:"),
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(order.observacoes)
                }

                if (order.itens.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = t("Itens do pedido:", "Order items:"),
                        fontWeight = FontWeight.SemiBold
                    )
                    order.itens.forEach { item ->
                        Text(
                            text = "${item.quantidade}x ${item.nomeProduto} - ${formatMoney(item.precoTotal)}"
                        )
                        if (item.observacao?.isNotBlank() == true) {
                            Text(
                                text = t("Obs: ${item.observacao}", "Note: ${item.observacao}"),
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                if (!order.status.equals("cancelado", ignoreCase = true)) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = t("Motivo do cancelamento", "Cancellation reason"),
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = cancelReason,
                        onValueChange = {
                            cancelReason = it
                            if (showCancelError && it.isNotBlank()) {
                                showCancelError = false
                            }
                        },
                        label = { Text(t("Descreva o motivo", "Describe the reason")) },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (showCancelError) {
                        Text(
                            text = t("Informe um motivo para cancelar.", "Please provide a reason to cancel."),
                            color = Color.Red,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!order.status.equals("cancelado", ignoreCase = true)) {
                    TextButton(
                        onClick = {
                            if (cancelReason.isBlank()) {
                                showCancelError = true
                            } else {
                                onCancelOrder(order.id, cancelReason)
                            }
                        },
                        enabled = !isCancelling
                    ) {
                        Text(
                            text = if (isCancelling) t("Cancelando...", "Cancelling...") else t("Cancelar pedido", "Cancel order"),
                            color = Color.Red
                        )
                    }
                }
                TextButton(onClick = onDismiss, enabled = !isCancelling) {
                    Text(t("Fechar", "Close"))
                }
            }
        }
    )
}

@Composable
private fun orderStatusLabel(status: String): String = when (status.lowercase()) {
    "pendente" -> t("Pendente", "Pending")
    "preparando", "em_preparo" -> t("Preparando", "Preparing")
    "pronto" -> t("Pronto", "Ready")
    "entregue" -> t("Entregue", "Delivered")
    "cancelado" -> t("Cancelado", "Cancelled")
    else -> status
}

@Composable
private fun staffRoleLabel(perfil: String?): String? = when (perfil?.lowercase()?.trim()) {
    "admin" -> t("Admin", "Admin")
    "gerente" -> t("Gerente", "Manager")
    "caixa" -> t("Caixa", "Till")
    "garcom" -> t("Garçom", "Waiter")
    "cheff" -> t("Cozinha", "Kitchen")
    "entregador" -> t("Entregador", "Courier")
    "cliente_mesa" -> t("Mesa", "Table")
    else -> perfil?.takeIf { it.isNotBlank() }
}

