package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Refresh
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
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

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
    val itensResumo: String
)

data class OrdersUiState(
    val orders: List<AdminOrderDto> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val selectedStatusFilter: String? = null,
    val mesaFilter: String = "",
    val selectedOrder: AdminOrderDto? = null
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
}

private fun PedidoApi.toAdminDto(): AdminOrderDto {
    // itensResumo: como ainda não retornamos itens no PedidoApi,
    // usamos observações ou uma string simples
    val resumo = observacoes ?: ""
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
        itensResumo = resumo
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
                title = { Text("Pedidos (Admin)") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Voltar")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadOrders() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Atualizar")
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
                            text = "Nenhum pedido encontrado",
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
            onDismiss = { viewModel.clearSelectedOrder() }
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
                text = "Filtros",
                color = Color.White,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val statuses = listOf(
                null to "Todos",
                "pendente" to "Pendentes",
                "preparando" to "Preparando",
                "pronto" to "Prontos",
                "entregue" to "Entregues",
                "cancelado" to "Cancelados"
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
                label = { Text("Filtrar por mesa ou nº pedido") },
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
        colors = CardDefaults.cardColors(
            containerColor = Color.White.copy(alpha = 0.06f)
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
                        text = "Pedido #${order.numeroPedido}",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = Color.White
                    )
                    val mesaText = order.mesaNumero?.let { "Mesa $it" } ?: "Sem mesa"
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
                        text = "R$ %.2f".format(order.total),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = Color(0xFFFF6B35)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            order.clienteNome?.let {
                Text(
                    text = "Cliente: $it",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (order.observacoes?.isNotBlank() == true) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Obs: ${order.observacoes}",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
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
                    text = when (order.status.lowercase()) {
                        "pendente" -> "Pendente"
                        "preparando", "em_preparo" -> "Preparando"
                        "pronto" -> "Pronto"
                        "entregue" -> "Entregue"
                        "cancelado" -> "Cancelado"
                        else -> order.status
                    },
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
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Pedido #${order.numeroPedido}")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Mesa: ${order.mesaNumero ?: "-"}",
                    fontWeight = FontWeight.Medium
                )
                order.clienteNome?.let {
                    Text("Cliente: $it")
                }
                Text("Status: ${order.status}")
                Text("Horário: ${order.horaPedido}")

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Valores",
                    fontWeight = FontWeight.SemiBold
                )
                Text("Subtotal: R$ %.2f".format(order.subtotal))
                if (order.taxaServico > 0) {
                    Text("Taxa de serviço: R$ %.2f".format(order.taxaServico))
                }
                if (order.desconto > 0) {
                    Text("Desconto: R$ %.2f".format(order.desconto))
                }
                Text(
                    text = "Total: R$ %.2f".format(order.total),
                    fontWeight = FontWeight.Bold
                )

                if (order.observacoes?.isNotBlank() == true) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Observações:",
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(order.observacoes)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar")
            }
        }
    )
}

