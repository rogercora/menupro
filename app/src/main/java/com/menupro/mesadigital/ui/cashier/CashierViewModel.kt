package com.menupro.mesadigital.ui.cashier

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.RealtimeClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

data class CashierUiState(
    val isLoading: Boolean = false,
    val pendingOrders: List<CashierOrder> = emptyList(),
    val paidOrders: List<CashierOrder> = emptyList(),
    val totalToday: Double = 0.0,
    val selectedOrder: CashierOrder? = null,
    val error: String? = null,
    val successMessage: String? = null
)

@HiltViewModel
class CashierViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(CashierUiState())
    val uiState: StateFlow<CashierUiState> = _uiState.asStateFlow()

    init {
        loadOrders()
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                when (event.type) {
                    "order_status_updated", "bill_requested", "payment_registered" -> loadOrders()
                }
            }
        }
    }

    fun loadOrders() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)

            try {
                val response = apiClient.getCashierOrders()

                if (response.success && response.data != null) {
                    val allOrders = response.data.map { order ->
                        CashierOrder(
                            id = order.id,
                            numeroPedido = order.numeroPedido,
                            mesaNumero = order.mesaNumero,
                            clienteNome = order.clienteNome,
                            tipo = order.tipo,
                            status = order.statusPagamento,
                            subtotal = order.subtotal,
                            taxaServico = order.taxaServico,
                            desconto = order.desconto,
                            total = order.total,
                            horaPedido = order.horaPedido,
                            formaPagamento = order.formaPagamento
                        )
                    }

                    val pending = allOrders.filter { it.status == "pendente" }
                    val paid = allOrders.filter { it.status == "pago" }
                    val totalToday = paid.sumOf { it.total }

                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        pendingOrders = pending,
                        paidOrders = paid,
                        totalToday = totalToday
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.error ?: "Erro ao carregar pedidos"
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error loading orders")
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = "Erro de conexão: ${e.message}"
                )
            }
        }
    }

    fun selectOrder(order: CashierOrder) {
        _uiState.value = _uiState.value.copy(selectedOrder = order)
    }

    fun clearSelectedOrder() {
        _uiState.value = _uiState.value.copy(selectedOrder = null)
    }

    fun processPayment(orderId: String, paymentMethod: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)

            try {
                val response = apiClient.registerPayment(orderId, paymentMethod)
                if (response.success) {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        successMessage = "Pagamento registrado com sucesso!",
                        selectedOrder = null
                    )
                    loadOrders()
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.error ?: "Erro ao processar pagamento"
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error processing payment")
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = "Erro ao processar pagamento: ${e.message}"
                )
            }
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun clearSuccessMessage() {
        _uiState.value = _uiState.value.copy(successMessage = null)
    }
}
