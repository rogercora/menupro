package com.menupro.mesadigital.ui.kitchen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.printer.EscPosBuilder
import com.menupro.mesadigital.printer.EscPosDocument
import com.menupro.mesadigital.printer.PrintResult
import com.menupro.mesadigital.printer.PrinterConfig
import com.menupro.mesadigital.printer.ThermalPrinterManager
import com.menupro.mesadigital.printer.TicketItemLine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

// Order status enum
enum class OrderStatus(
    val apiValue: String,
    val displayName: String,
    val color: Long
) {
    PENDENTE("pendente", "Pendente", 0xFFFFA726),       // Orange
    EM_PREPARO("em_preparo", "Preparando", 0xFF42A5F5), // Blue
    PRONTO("pronto", "Pronto", 0xFF66BB6A);             // Green

    companion object {
        fun fromString(value: String): OrderStatus {
            return entries.find { it.apiValue.equals(value, ignoreCase = true) } ?: PENDENTE
        }
    }
}

// Order type enum
enum class OrderType(val displayName: String) {
    MESA("Mesa"),
    DELIVERY("Delivery"),
    PARA_LEVAR("Para Levar")
}

// Kitchen order item
data class KitchenOrder(
    val id: String,
    val numeroPedido: Int,
    val tipo: OrderType,
    val mesaNumero: Int? = null,
    val clienteNome: String?,
    val status: OrderStatus,
    val items: List<KitchenOrderItem>,
    val horaPedido: Long,
    val tempoDecorrido: Long = 0
)

data class KitchenOrderItem(
    val id: String,
    val nomeProduto: String,
    val quantidade: Int,
    val observacao: String? = null,
    val variacoes: List<String> = emptyList()
)

// UI State
data class KitchenUiState(
    val isLoading: Boolean = false,
    val orders: List<KitchenOrder> = emptyList(),
    val selectedFilter: OrderType? = null,
    val printerConfig: PrinterConfig = PrinterConfig(),
    val previewDocument: EscPosDocument? = null,
    val isPrinting: Boolean = false,
    val printStatusMessage: String? = null,
    val error: String? = null
) {
    val pendingOrders: List<KitchenOrder>
        get() = orders.filter { it.status == OrderStatus.PENDENTE }
            .let { if (selectedFilter != null) it.filter { o -> o.tipo == selectedFilter } else it }

    val preparingOrders: List<KitchenOrder>
        get() = orders.filter { it.status == OrderStatus.EM_PREPARO }
            .let { if (selectedFilter != null) it.filter { o -> o.tipo == selectedFilter } else it }

    val readyOrders: List<KitchenOrder>
        get() = orders.filter { it.status == OrderStatus.PRONTO }
            .let { if (selectedFilter != null) it.filter { o -> o.tipo == selectedFilter } else it }
}

@HiltViewModel
class KitchenViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient,
    private val printerManager: ThermalPrinterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(KitchenUiState())
    val uiState: StateFlow<KitchenUiState> = _uiState.asStateFlow()

    init {
        loadOrders()
        observeRealtimeEvents()
        viewModelScope.launch {
            printerManager.preferences.configFlow.collect { cfg ->
                _uiState.value = _uiState.value.copy(printerConfig = cfg)
            }
        }
    }

    private fun observeRealtimeEvents() {
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                when (event.type) {
                    "order_created", "order_status_updated", "payment_registered" -> {
                        Timber.d("Kitchen refreshing due to WS event: ${event.type}")
                        loadOrders()
                    }
                }
            }
        }
    }

    fun loadOrders() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)

            try {
                val response = apiClient.getKitchenQueue()

                if (response.success && response.data != null) {
                    val orders = response.data.map { dto ->
                        KitchenOrder(
                            id = dto.id,
                            numeroPedido = dto.numeroPedido,
                            tipo = OrderType.entries.find { it.name.equals(dto.tipo, ignoreCase = true) } ?: OrderType.MESA,
                            mesaNumero = dto.mesaNumero,
                            clienteNome = dto.clienteNome,
                            status = OrderStatus.fromString(dto.status),
                            items = dto.itens.map { item ->
                                KitchenOrderItem(
                                    id = item.id,
                                    nomeProduto = item.nomeProduto,
                                    quantidade = item.quantidade,
                                    observacao = item.observacao,
                                    variacoes = item.variacoes.map { it.nomeOpcao }
                                )
                            },
                            horaPedido = dto.horaPedido
                        )
                    }
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        orders = orders
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.error ?: "Erro ao carregar pedidos"
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error loading kitchen orders")
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message ?: "Erro de conexão"
                )
            }
        }
    }

    fun setFilter(filter: OrderType?) {
        _uiState.value = _uiState.value.copy(selectedFilter = filter)
    }

    fun startPreparing(orderId: String) {
        updateStatus(orderId, OrderStatus.EM_PREPARO)
    }

    fun markAsReady(orderId: String) {
        updateStatus(orderId, OrderStatus.PRONTO)
    }

    fun markAsDelivered(orderId: String) {
        viewModelScope.launch {
            try {
                val response = apiClient.updateKitchenOrderStatus(orderId, "entregue")
                if (response.success) {
                    _uiState.value = _uiState.value.copy(
                        orders = _uiState.value.orders.filter { it.id != orderId }
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        error = response.error ?: "Erro ao marcar pedido como entregue"
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error marking order as delivered")
                _uiState.value = _uiState.value.copy(
                    error = e.message ?: "Erro de conexão ao atualizar pedido"
                )
            }
        }
    }

    private fun updateStatus(orderId: String, newStatus: OrderStatus) {
        viewModelScope.launch {
            try {
                val response = apiClient.updateKitchenOrderStatus(orderId, newStatus.apiValue)
                if (response.success) {
                    updateOrderStatus(orderId, newStatus)
                } else {
                    _uiState.value = _uiState.value.copy(
                        error = response.error ?: "Erro ao atualizar status do pedido"
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error updating order status")
                _uiState.value = _uiState.value.copy(
                    error = e.message ?: "Erro de conexão ao atualizar status"
                )
            }
        }
    }

    private fun updateOrderStatus(orderId: String, newStatus: OrderStatus) {
        _uiState.value = _uiState.value.copy(
            orders = _uiState.value.orders.map { order ->
                if (order.id == orderId) order.copy(status = newStatus) else order
            }
        )
    }

    fun openPrintPreview(order: KitchenOrder) {
        val cfg = _uiState.value.printerConfig
        val dest = if (order.tipo == OrderType.MESA && order.mesaNumero != null) {
            "MESA ${order.mesaNumero}"
        } else {
            order.tipo.displayName.uppercase()
        }
        val doc = EscPosBuilder.buildKitchenTicket(
            config = cfg,
            orderNumber = order.numeroPedido,
            destinationLabel = dest,
            customerName = order.clienteNome,
            items = order.items.map {
                TicketItemLine(
                    quantity = it.quantidade,
                    name = it.nomeProduto,
                    variations = it.variacoes,
                    notes = it.observacao
                )
            }
        )
        _uiState.value = _uiState.value.copy(
            previewDocument = doc,
            printStatusMessage = null
        )
    }

    fun executePrint() {
        val doc = _uiState.value.previewDocument ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isPrinting = true, printStatusMessage = null)
            val msg = when (val res = printerManager.printDocument(doc)) {
                is PrintResult.Success -> res.message
                is PrintResult.PreviewOnly -> res.message
                is PrintResult.Failure -> res.error
            }
            _uiState.value = _uiState.value.copy(isPrinting = false, printStatusMessage = msg)
        }
    }

    fun dismissPrintPreview() {
        _uiState.value = _uiState.value.copy(previewDocument = null, printStatusMessage = null)
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}
