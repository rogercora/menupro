package com.menupro.mesadigital.ui.manager

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.RealtimeClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

data class ManagerUiState(
    val isLoading: Boolean = false,
    val pedidosHoje: Int = 0,
    val mesasOcupadas: String = "--",
    val faturamentoHoje: Double = 0.0,
    val error: String? = null
)

@HiltViewModel
class ManagerViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(ManagerUiState())
    val uiState: StateFlow<ManagerUiState> = _uiState.asStateFlow()

    init {
        loadStats()
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                when (event.type) {
                    "order_created", "order_status_updated", "table_status_updated", "bill_requested", "payment_registered" -> {
                        loadStats()
                    }
                }
            }
        }
    }

    fun loadStats() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val (ordersResp, tablesResp, paidResp) = coroutineScope {
                    val o = async { apiClient.getOrders() }
                    val t = async { apiClient.getTables() }
                    val p = async { apiClient.getCashierOrders(statusPagamento = "pago") }
                    Triple(o.await(), t.await(), p.await())
                }

                val pedidosCount = ordersResp.data.orEmpty().count { it.status != "cancelado" }
                val activeTables = tablesResp.data.orEmpty().filter { it.ativa }
                val occupiedCount = activeTables.count { it.status == "ocupada" || it.status == "conta_pedida" }
                val revenue = paidResp.data.orEmpty().sumOf { it.total }

                _uiState.value = ManagerUiState(
                    isLoading = false,
                    pedidosHoje = pedidosCount,
                    mesasOcupadas = if (activeTables.isNotEmpty()) "$occupiedCount/${activeTables.size}" else "0/0",
                    faturamentoHoje = revenue
                )
            } catch (e: Exception) {
                Timber.e(e, "Error loading manager stats")
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message ?: "Erro ao carregar indicadores"
                )
            }
        }
    }
}

