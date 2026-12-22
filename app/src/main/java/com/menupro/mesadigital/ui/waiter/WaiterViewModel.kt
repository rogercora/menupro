package com.menupro.mesadigital.ui.waiter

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

data class WaiterUiState(
    val isLoading: Boolean = false,
    val tables: List<TableStatus> = emptyList(),
    val selectedTable: TableStatus? = null,
    val callingTableIds: Set<String> = emptySet(),
    val alertBanner: String? = null,
    val error: String? = null
)

@HiltViewModel
class WaiterViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(WaiterUiState())
    val uiState: StateFlow<WaiterUiState> = _uiState.asStateFlow()

    init {
        loadTables()
        observeRealtimeEvents()
    }

    private fun observeRealtimeEvents() {
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                when (event.type) {
                    "waiter_call" -> {
                        val mesaId = event.payload["mesaId"].orEmpty()
                        val mesaNum = event.payload["mesaNumero"].orEmpty()
                        val motivo = event.payload["motivo"].orEmpty().ifBlank { "Atendimento solicitado" }
                        if (mesaId.isNotBlank()) {
                            _uiState.value = _uiState.value.copy(
                                callingTableIds = _uiState.value.callingTableIds + mesaId,
                                alertBanner = "Mesa $mesaNum chamando: $motivo"
                            )
                        } else {
                            _uiState.value = _uiState.value.copy(
                                alertBanner = "Mesa $mesaNum chamando: $motivo"
                            )
                        }
                        loadTables()
                    }
                    "bill_requested" -> {
                        val mesaNum = event.payload["mesaNumero"].orEmpty()
                        _uiState.value = _uiState.value.copy(
                            alertBanner = "Mesa $mesaNum pediu a conta!"
                        )
                        loadTables()
                    }
                    "security_alert" -> {
                        val tableNum = event.payload["tableNumber"].orEmpty()
                        val reason = event.payload["reason"].orEmpty()
                        _uiState.value = _uiState.value.copy(
                            alertBanner = "Alerta Kiosk - Mesa $tableNum ($reason)"
                        )
                    }
                    "order_status_updated" -> {
                        if (event.payload["status"] == "pronto") {
                            _uiState.value = _uiState.value.copy(
                                alertBanner = "Pedido pronto para entrega na cozinha!"
                            )
                        }
                        loadTables()
                    }
                    "order_created", "table_status_updated", "payment_registered", "day_closed" -> {
                        loadTables()
                    }
                    "unpaid_walkout_alert" -> {
                        val mesaNum = event.payload["mesaNumero"].orEmpty()
                        val motivo = event.payload["motivo"].orEmpty().ifBlank { "Cliente saiu sem pagar" }
                        _uiState.value = _uiState.value.copy(
                            alertBanner = "Mesa $mesaNum liberada com pendência: $motivo (enviada ao Caixa/Gerente)"
                        )
                        loadTables()
                    }
                }
            }
        }
    }

    fun loadTables() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)

            try {
                val (tablesResp, ordersResp) = coroutineScope {
                    val t = async { apiClient.getTables() }
                    val o = async { apiClient.getOrders() }
                    t.await() to o.await()
                }

                if (tablesResp.success && tablesResp.data != null) {
                    val activeOrdersByTable = ordersResp.data
                        .orEmpty()
                        .filter {
                            it.mesaNumero != null &&
                                it.status != "cancelado" &&
                                it.statusPagamento == "pendente"
                        }
                        .groupBy { it.mesaNumero!! }

                    val calling = _uiState.value.callingTableIds
                    val tables = tablesResp.data.map { tableApi ->
                        val activeForTable = activeOrdersByTable[tableApi.numero].orEmpty()
                        TableStatus(
                            id = tableApi.id,
                            numero = tableApi.numero,
                            status = tableApi.status,
                            clienteNome = activeForTable.firstOrNull()?.clienteNome,
                            pedidosAtivos = activeForTable.size,
                            valorEmAberto = activeForTable.sumOf { it.total },
                            tempoOcupacao = 0,
                            chamandoGarcom = tableApi.id in calling
                        )
                    }
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        tables = tables
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = tablesResp.error ?: "Erro ao carregar mesas"
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error loading tables")
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = "Erro de conexão: ${e.message}"
                )
            }
        }
    }

    fun selectTable(table: TableStatus) {
        _uiState.value = _uiState.value.copy(selectedTable = table)
    }

    fun clearSelectedTable() {
        _uiState.value = _uiState.value.copy(selectedTable = null)
    }

    fun markWaiterAttended(tableId: String) {
        val updatedCalling = _uiState.value.callingTableIds - tableId
        val updatedTables = _uiState.value.tables.map {
            if (it.id == tableId) it.copy(chamandoGarcom = false) else it
        }
        _uiState.value = _uiState.value.copy(
            callingTableIds = updatedCalling,
            tables = updatedTables,
            selectedTable = _uiState.value.selectedTable?.let {
                if (it.id == tableId) it.copy(chamandoGarcom = false) else it
            },
            alertBanner = null
        )
    }

    fun requestBill(tableId: String) {
        viewModelScope.launch {
            try {
                val response = apiClient.requestBillForTable(tableId)
                if (response.success) {
                    loadTables()
                } else {
                    _uiState.value = _uiState.value.copy(
                        error = response.error ?: "Erro ao pedir conta"
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error requesting bill")
                _uiState.value = _uiState.value.copy(
                    error = "Erro ao pedir conta: ${e.message}"
                )
            }
        }
    }

    fun freeTable(tableId: String) {
        viewModelScope.launch {
            try {
                val response = apiClient.updateTableStatus(tableId, "livre")
                if (response.success) {
                    loadTables()
                } else {
                    _uiState.value = _uiState.value.copy(
                        error = response.error ?: "Erro ao liberar mesa"
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error freeing table")
                _uiState.value = _uiState.value.copy(
                    error = "Erro ao liberar mesa: ${e.message}"
                )
            }
        }
    }

    fun freeTableWithPending(tableId: String, motivo: String) {
        viewModelScope.launch {
            try {
                val response = apiClient.freeTableWithPending(tableId, motivo)
                if (response.success) {
                    _uiState.value = _uiState.value.copy(
                        alertBanner = response.message ?: "Mesa liberada com pendência enviada ao Caixa e Gerente."
                    )
                    loadTables()
                } else {
                    _uiState.value = _uiState.value.copy(
                        error = response.error ?: "Erro ao liberar mesa com pendência"
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error freeing table with pending orders")
                _uiState.value = _uiState.value.copy(
                    error = "Erro ao liberar mesa com pendência: ${e.message}"
                )
            }
        }
    }

    fun dismissAlertBanner() {
        _uiState.value = _uiState.value.copy(alertBanner = null)
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}
