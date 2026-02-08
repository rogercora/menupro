package com.menupro.mesadigital.ui.cart

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.model.CartItem
import com.menupro.mesadigital.data.model.Order
import com.menupro.mesadigital.data.model.OrderStatus
import com.menupro.mesadigital.data.model.Product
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
    val isLoading: Boolean = false,
    val orderSent: Boolean = false,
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
}

@HiltViewModel
class CartViewModel @Inject constructor(
    private val repository: MenuRepository
) : ViewModel() {
    
    private val _state = MutableStateFlow(CartState())
    val state: StateFlow<CartState> = _state.asStateFlow()
    
    fun setCustomerName(name: String) {
        _state.update { it.copy(customerName = name) }
    }
    
    fun setTableNumber(number: Int) {
        _state.update { it.copy(tableNumber = number) }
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
    
    fun sendOrder() {
        val currentState = _state.value
        if (currentState.isEmpty) return
        
        _state.update { it.copy(isLoading = true, error = null) }
        
        viewModelScope.launch {
            repository.createOrder(
                clienteNome = currentState.customerName.ifEmpty { "Cliente" },
                mesaNumero = currentState.tableNumber,
                items = currentState.items,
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
            }.onFailure { exception ->
                _state.update { it.copy(isLoading = false, error = exception.message) }
            }
        }
    }
    
    fun dismissOrderSentMessage() {
        _state.update { it.copy(orderSent = false) }
    }
    
    fun dismissError() {
        _state.update { it.copy(error = null) }
    }
}
