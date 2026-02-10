package com.menupro.mesadigital.ui.kitchen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.mqtt.MqttManager
import com.menupro.mesadigital.data.mqtt.NewOrderEvent
import com.menupro.mesadigital.network.ApiClient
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
    val observacao: String? = null
)

// UI State
data class KitchenUiState(
    val isLoading: Boolean = false,
    val orders: List<KitchenOrder> = emptyList(),
    val selectedFilter: OrderType? = null,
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
    private val mqttManager: MqttManager
) : ViewModel() {
    
    private val _uiState = MutableStateFlow(KitchenUiState())
    val uiState: StateFlow<KitchenUiState> = _uiState.asStateFlow()
    
    init {
        loadOrders()
        observeMqttEvents()
    }
    
    private fun observeMqttEvents() {
        // Listen for new orders via MQTT
        viewModelScope.launch {
            mqttManager.newOrderEvents.collect { event ->
                Timber.d("New order received via MQTT: ${event.orderId}")
                // Reload orders when new one arrives
                loadOrders()
            }
        }
        
        // Listen for order status updates
        viewModelScope.launch {
            mqttManager.orderStatusEvents.collect { event ->
                Timber.d("Order status update: ${event.orderId} -> ${event.status}")
                // Update local state
                updateOrderStatus(event.orderId, OrderStatus.fromString(event.status))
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
                                    observacao = item.observacao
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
        // Remove from list (delivered)
        viewModelScope.launch {
            try {
                val response = apiClient.updateKitchenOrderStatus(orderId, "entregue")
                if (response.success) {
                    _uiState.value = _uiState.value.copy(
                        orders = _uiState.value.orders.filter { it.id != orderId }
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error marking order as delivered")
            }
        }
    }
    
    private fun updateStatus(orderId: String, newStatus: OrderStatus) {
        viewModelScope.launch {
            try {
                val response = apiClient.updateKitchenOrderStatus(orderId, newStatus.apiValue)
                
                if (response.success) {
                    // Update local state
                    updateOrderStatus(orderId, newStatus)
                    
                    // Publish status change via MQTT
                    val order = _uiState.value.orders.find { it.id == orderId }
                    mqttManager.publishOrderStatus(
                        orderId = orderId,
                        status = newStatus.apiValue,
                        tableNumber = order?.mesaNumero
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error updating order status")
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
    
    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}
