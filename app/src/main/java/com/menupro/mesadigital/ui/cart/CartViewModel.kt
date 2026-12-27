package com.menupro.mesadigital.ui.cart

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.model.CartItem
import com.menupro.mesadigital.data.model.Order
import com.menupro.mesadigital.data.model.OrderStatus
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.data.model.SelectedVariation
import com.menupro.mesadigital.network.PedidoApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.repository.MenuRepository
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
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
    val orderType: String = "mesa", // "mesa" or "para_levar"
    val isTotemMode: Boolean = false,
    val availableTableNumbers: List<Int> = emptyList(),
    val lastOrderNumber: Int? = null,
    val lastOrderAwaitingTill: Boolean = false,
    val lastLoyaltySummary: String? = null,
    val pendingOrders: List<Order> = emptyList(),
    val tableOrders: List<PedidoApi> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingOrders: Boolean = false,
    val isSubmittingFeedback: Boolean = false,
    val feedbackPromptOrderId: String? = null,
    val feedbackPromptOrderNumber: Int? = null,
    val orderSent: Boolean = false,
    val actionMessage: String? = null,
    val error: String? = null
) {
    val subtotal: Double
        get() = items.sumOf { it.totalPrice }

    val serviceFee: Double
        get() = if (isTotemMode) 0.0 else subtotal * 0.10 // 10% taxa de serviço apenas em Mesa Pós-Pago

    val total: Double
        get() = subtotal + serviceFee

    val itemCount: Int
        get() = items.sumOf { it.quantity }

    val isEmpty: Boolean
        get() = items.isEmpty()

    val openOrderCount: Int
        get() = tableOrders.size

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
                when (event.type) {
                    "payment_registered" -> {
                        val pedidoId = event.payload["pedidoId"].orEmpty()
                        val pedidoQuitado = event.payload["pedidoQuitado"] == "true"
                        val eventMesa = event.payload["mesaNumero"]?.toIntOrNull()
                        val currentState = _state.value
                        val matchesTable = eventMesa == currentState.tableNumber ||
                            currentState.tableOrders.any { it.id == pedidoId }

                        if (pedidoQuitado && matchesTable && pedidoId.isNotBlank()) {
                            val orderNumber = event.payload["numeroPedido"]?.toIntOrNull()
                                ?: currentState.tableOrders.firstOrNull { it.id == pedidoId }?.numeroPedido
                            _state.update {
                                it.copy(
                                    feedbackPromptOrderId = pedidoId,
                                    feedbackPromptOrderNumber = orderNumber
                                )
                            }
                        }
                        loadTableOrders()
                    }
                    "order_created", "order_status_updated" -> {
                        loadTableOrders()
                    }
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
        if (changed && !_state.value.isTotemMode) {
            loadTableOrders()
        }
    }

    fun configureTotemSession(orderType: String, tableNumber: Int?, customerName: String) {
        _state.update {
            it.copy(
                isTotemMode = true,
                orderType = if (orderType == "para_levar") "para_levar" else "mesa",
                tableNumber = tableNumber ?: 0,
                customerName = customerName
            )
        }
        viewModelScope.launch {
            val activeTables = repository.getActiveTableNumbers()
            if (activeTables.isNotEmpty()) {
                _state.update { it.copy(availableTableNumbers = activeTables) }
            }
        }
    }

    fun sendTotemOrder(
        orderType: String,
        tableNumber: Int?,
        customerName: String,
        payNow: Boolean,
        paymentMethod: String = "cartao_debito",
        loyaltyCode: String? = null
    ) {
        val currentState = _state.value
        if (currentState.isEmpty) return

        val normalizedType = if (orderType == "para_levar") "para_levar" else "mesa"
        val resolvedTable = if (normalizedType == "mesa") (tableNumber?.takeIf { it > 0 }) else null
        val cleanName = customerName.trim()
        val resolvedName = cleanName.ifBlank {
            when {
                normalizedType == "para_levar" -> AppLocaleManager.t("Para Levar", "Takeaway")
                resolvedTable != null -> AppLocaleManager.t("Mesa $resolvedTable", "Table $resolvedTable")
                else -> AppLocaleManager.t("Comer Aqui", "Eat In")
            }
        }

        _state.update {
            it.copy(
                isLoading = true,
                error = null,
                orderType = normalizedType,
                tableNumber = resolvedTable ?: 0,
                customerName = cleanName
            )
        }

        viewModelScope.launch {
            repository.createOrderDetailed(
                clienteNome = resolvedName,
                mesaNumero = resolvedTable,
                items = currentState.items,
                subtotal = currentState.subtotal,
                serviceFee = 0.0,
                total = currentState.total,
                tipoPedido = normalizedType,
                fluxoTotem = true,
                pagamentoTotem = if (payNow) "pago_totem" else "pagar_no_caixa",
                formaPagamentoTotem = if (payNow) paymentMethod else null,
                fidelidadeCodigo = loyaltyCode?.trim()?.takeIf { it.isNotBlank() }
            ).onSuccess { res ->
                val loyaltyMsg = if (res.loyaltyCode != null && res.loyaltyEarned != null && res.loyaltyBalance != null) {
                    "${res.loyaltyCode}  •  +${res.loyaltyEarned} pts  •  Saldo: ${res.loyaltyBalance} pts"
                } else null
                _state.update { state ->
                    state.copy(
                        items = emptyList(),
                        isLoading = false,
                        orderSent = true,
                        lastOrderNumber = res.numeroPedido,
                        lastOrderAwaitingTill = res.awaitingTill,
                        lastLoyaltySummary = loyaltyMsg
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isLoading = false,
                        error = err.message ?: AppLocaleManager.t("Erro ao finalizar pedido no Totem", "Failed to complete kiosk order")
                    )
                }
            }
        }
    }

    fun addToCart(
        product: Product,
        quantity: Int = 1,
        notes: String? = null,
        variations: List<SelectedVariation> = emptyList()
    ) {
        val candidate = CartItem(product, quantity, notes?.trim()?.takeIf { it.isNotBlank() }, variations)
        _state.update { currentState ->
            val existingItemIndex = currentState.items.indexOfFirst { it.cartKey == candidate.cartKey }

            val newItems = if (existingItemIndex >= 0) {
                currentState.items.mapIndexed { index, item ->
                    if (index == existingItemIndex) {
                        item.copy(quantity = item.quantity + quantity)
                    } else {
                        item
                    }
                }
            } else {
                currentState.items + candidate
            }

            currentState.copy(items = newItems, orderSent = false)
        }
    }

    fun removeFromCart(cartKey: String) {
        _state.update { currentState ->
            currentState.copy(
                items = currentState.items.filter { it.cartKey != cartKey }
            )
        }
    }

    fun updateQuantity(cartKey: String, newQuantity: Int) {
        if (newQuantity <= 0) {
            removeFromCart(cartKey)
            return
        }

        _state.update { currentState ->
            currentState.copy(
                items = currentState.items.map { item ->
                    if (item.cartKey == cartKey) {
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
                            error = exception.message ?: AppLocaleManager.t("Erro ao carregar pedidos", "Failed to load orders")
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
                clienteNome = currentState.customerName.ifBlank { AppLocaleManager.t("Mesa ${currentState.tableNumber}", "Table ${currentState.tableNumber}") },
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
                _state.update { it.copy(isLoading = false, error = exception.message ?: AppLocaleManager.t("Erro ao enviar pedido", "Failed to send order")) }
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
                    _state.update { it.copy(error = err.message ?: AppLocaleManager.t("Erro ao chamar garçom", "Failed to call waiter")) }
                }
        }
    }

    fun requestBill() {
        val currentState = _state.value
        if (currentState.tableOrders.isEmpty()) {
            _state.update {
                it.copy(error = AppLocaleManager.t("Envie pelo menos um pedido antes de solicitar a conta.", "Please place at least one order before requesting the bill."))
            }
            return
        }
        val mesa = currentState.tableNumber
        viewModelScope.launch {
            repository.requestBill(mesa)
                .onSuccess { msg ->
                    _state.update { it.copy(actionMessage = msg) }
                }
                .onFailure { err ->
                    _state.update { it.copy(error = err.message ?: AppLocaleManager.t("Erro ao solicitar a conta", "Failed to request the bill")) }
                }
        }
    }

    fun submitFeedback(rating: Int, comment: String) {
        val orderId = _state.value.feedbackPromptOrderId ?: return
        val customerName = _state.value.customerName.ifBlank { null }
        viewModelScope.launch {
            _state.update { it.copy(isSubmittingFeedback = true) }
            repository.submitFeedback(orderId, rating, comment, customerName)
                .onSuccess { msg ->
                    _state.update {
                        it.copy(
                            isSubmittingFeedback = false,
                            feedbackPromptOrderId = null,
                            feedbackPromptOrderNumber = null,
                            actionMessage = msg
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isSubmittingFeedback = false,
                            error = err.message ?: AppLocaleManager.t("Erro ao enviar avaliação", "Failed to submit feedback")
                        )
                    }
                }
        }
    }

    fun openFeedbackPrompt(orderId: String, orderNumber: Int) {
        _state.update {
            it.copy(
                feedbackPromptOrderId = orderId,
                feedbackPromptOrderNumber = orderNumber
            )
        }
    }

    fun dismissFeedbackPrompt() {
        _state.update {
            it.copy(
                feedbackPromptOrderId = null,
                feedbackPromptOrderNumber = null
            )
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
