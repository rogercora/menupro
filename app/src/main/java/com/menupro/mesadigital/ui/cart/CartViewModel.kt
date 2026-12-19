package com.menupro.mesadigital.ui.cart

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.model.CartItem
import com.menupro.mesadigital.data.model.Order
import com.menupro.mesadigital.data.model.OrderStatus
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.network.PedidoApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.repository.MenuRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CartState(
    val items: List<CartItem> = emptyList(),
    val customerName: String = "",
    val tableNumber: Int = 1,
    val pendingOrders: List<Order> = emptyList(),
    val tableOrders: List<PedidoApi> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingOrders: Boolean = false,
    val orderSent: Boolean = false,
    val actionMessage: String? = null,
    val error: String? = null
) {
    val subtotal: Double
        get() = items.sumOf { it.totalPrice }

    val serviceFee: Double
        get() = subtotal * 0.10 // 10% taxa de serviço

    val total: Double
        get() = subtotal + serviceFee

    val itemCount: Int
        get() = items.sumOf { it.quantity }

    val isEmpty: Boolean
        get() = items.isEmpty()

    val activeOrderCount: Int
        get() = tableOrders.count { it.status !in setOf("entregue", "cancelado") }
}

@HiltViewModel
class CartViewModel @Inject constructor(
    private val repository: MenuRepository,
    private val realtimeClient: RealtimeClient
) : ViewModel() {

    private val _state = MutableStateFlow(CartState())
    val state: StateFlow<CartState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                if (event.type in setOf("order_created", "order_status_updated", "payment_registered")) {
                    loadTableOrders()
                }
            }
        }
    }

    fun setCustomerName(name: String) {
        _state.update { it.copy(customerName = name) }
    }

    fun setTableNumber(number: Int) {
        val changed = _state.value.tableNumber != number
        _state.update { it.copy(tableNumber = number) }
        if (changed) {
            loadTableOrders()
        }
    }

    fun addToCart(product: Product, quantity: Int = 1, notes: String? = null) {
        _state.update { currentState ->
            val existingItemIndex = currentState.items.indexOfFirst { it.product.id == product.id }

            val newItems = if (existingItemIndex >= 0) {
                currentState.items.mapIndexed { index, item ->
                    if (index == existingItemIndex) {
                        item.copy(quantity = item.quantity + quantity)
                    } else {
                        item
                    }
                }
            } else {
                currentState.items + CartItem(product, quantity, notes)
            }

            currentState.copy(items = newItems, orderSent = false)
        }
    }

    fun removeFromCart(productId: String) {
        _state.update { currentState ->
            currentState.copy(
                items = currentState.items.filter { it.product.id != productId }
            )
        }
    }

    fun updateQuantity(productId: String, newQuantity: Int) {
        if (newQuantity <= 0) {
            removeFromCart(productId)
            return
        }

        _state.update { currentState ->
            currentState.copy(
                items = currentState.items.map { item ->
                    if (item.product.id == productId) {
                        item.copy(quantity = newQuantity)
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun clearCart() {
        _state.update { it.copy(items = emptyList(), orderSent = false) }
    }

    fun loadTableOrders() {
        val mesa = _state.value.tableNumber
        viewModelScope.launch {
            _state.update { it.copy(isLoadingOrders = true) }
            repository.getOrdersByTable(mesa)
                .onSuccess { orders ->
                    _state.update { it.copy(tableOrders = orders, isLoadingOrders = false) }
                }
                .onFailure { exception ->
                    _state.update {
                        it.copy(
                            isLoadingOrders = false,
                            error = exception.message ?: "Erro ao carregar pedidos"
                        )
                    }
                }
        }
    }

    fun sendOrder() {
        val currentState = _state.value
        if (currentState.isEmpty) return

        _state.update { it.copy(isLoading = true, error = null) }

        viewModelScope.launch {
            repository.createOrder(
                clienteNome = currentState.customerName.ifBlank { "Mesa ${currentState.tableNumber}" },
                mesaNumero = currentState.tableNumber,
                items = currentState.items,
                subtotal = currentState.subtotal,
                serviceFee = currentState.serviceFee,
                total = currentState.total
            ).onSuccess { pedidoId ->
                val order = Order(
                    id = pedidoId,
                    tableNumber = currentState.tableNumber,
                    customerName = currentState.customerName,
                    items = currentState.items,
                    subtotal = currentState.subtotal,
                    serviceFee = currentState.serviceFee,
                    total = currentState.total,
                    status = OrderStatus.PENDING
                )

                _state.update { state ->
                    state.copy(
                        pendingOrders = state.pendingOrders + order,
                        items = emptyList(),
                        isLoading = false,
                        orderSent = true
                    )
                }
                loadTableOrders()
            }.onFailure { exception ->
                _state.update { it.copy(isLoading = false, error = exception.message ?: "Erro ao enviar pedido") }
            }
        }
    }

    fun callWaiter(motivo: String) {
        val mesa = _state.value.tableNumber
        viewModelScope.launch {
            repository.callWaiter(mesa, motivo)
                .onSuccess { msg ->
                    _state.update { it.copy(actionMessage = msg) }
                }
                .onFailure { err ->
                    _state.update { it.copy(error = err.message ?: "Erro ao chamar garçom") }
                }
        }
    }

    fun requestBill() {
        val mesa = _state.value.tableNumber
        viewModelScope.launch {
            repository.requestBill(mesa)
                .onSuccess { msg ->
                    _state.update { it.copy(actionMessage = msg) }
                }
                .onFailure { err ->
                    _state.update { it.copy(error = err.message ?: "Erro ao solicitar a conta") }
                }
        }
    }

    fun dismissOrderSentMessage() {
        _state.update { it.copy(orderSent = false) }
    }

    fun dismissActionMessage() {
        _state.update { it.copy(actionMessage = null) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }
}
