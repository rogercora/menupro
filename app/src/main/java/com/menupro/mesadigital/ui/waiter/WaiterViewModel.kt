package com.menupro.mesadigital.ui.waiter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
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
                        val motivo = event.payload["motivo"].orEmpty().ifBlank {
                            AppLocaleManager.t("Atendimento solicitado", "Assistance requested")
                        }
                        if (mesaId.isNotBlank()) {
                            _uiState.value = _uiState.value.copy(
                                callingTableIds = _uiState.value.callingTableIds + mesaId,
                                alertBanner = AppLocaleManager.t("Mesa $mesaNum chamando: $motivo", "Table $mesaNum calling: $motivo")
                            )
                        } else {
                            _uiState.value = _uiState.value.copy(
                                alertBanner = AppLocaleManager.t("Mesa $mesaNum chamando: $motivo", "Table $mesaNum calling: $motivo")
                            )
                        }
                        loadTables()
                    }
                    "bill_requested" -> {
                        val mesaNum = event.payload["mesaNumero"].orEmpty()
                        _uiState.value = _uiState.value.copy(
                            alertBanner = AppLocaleManager.t("Mesa $mesaNum pediu a conta!", "Table $mesaNum requested the bill!")
                        )
                        loadTables()
                    }
                    "security_alert" -> {
                        val tableNum = event.payload["tableNumber"].orEmpty()
                        val reason = event.payload["reason"].orEmpty()
                        _uiState.value = _uiState.value.copy(
                            alertBanner = AppLocaleManager.t("Alerta Kiosk - Mesa $tableNum ($reason)", "Kiosk Alert - Table $tableNum ($reason)")
                        )
                    }
                    "order_status_updated" -> {
                        if (event.payload["status"] == "pronto") {
                            _uiState.value = _uiState.value.copy(
                                alertBanner = AppLocaleManager.t("Pedido pronto para entrega na cozinha!", "Order ready to serve from the kitchen!")
                            )
                        }
                        loadTables()
                    }
                    "order_created", "table_status_updated", "payment_registered", "day_closed" -> {
                        loadTables()
                    }
                    "unpaid_walkout_alert" -> {
                        val mesaNum = event.payload["mesaNumero"].orEmpty()
                        val motivo = event.payload["motivo"].orEmpty().ifBlank {
                            AppLocaleManager.t("Cliente saiu sem pagar", "Customer left without paying")
                        }
                        _uiState.value = _uiState.value.copy(
                            alertBanner = AppLocaleManager.t(
                                "Mesa $mesaNum liberada com pendência: $motivo (enviada ao Caixa/Gerente)",
                                "Table $mesaNum cleared with pending balance: $motivo (sent to Till/Manager)"
                            )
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
                        error = tablesResp.error ?: AppLocaleManager.t("Erro ao carregar mesas", "Failed to load tables")
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error loading tables")
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = AppLocaleManager.t("Erro de conexão: ${e.message}", "Connection error: ${e.message}")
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
                        error = response.error ?: AppLocaleManager.t("Erro ao pedir conta", "Failed to request bill")
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error requesting bill")
                _uiState.value = _uiState.value.copy(
                    error = AppLocaleManager.t("Erro ao pedir conta: ${e.message}", "Failed to request bill: ${e.message}")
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
                        error = response.error ?: AppLocaleManager.t("Erro ao liberar mesa", "Failed to clear table")
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error freeing table")
                _uiState.value = _uiState.value.copy(
                    error = AppLocaleManager.t("Erro ao liberar mesa: ${e.message}", "Failed to clear table: ${e.message}")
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
                        alertBanner = response.message ?: AppLocaleManager.t(
                            "Mesa liberada com pendência enviada ao Caixa e Gerente.",
                            "Table cleared with pending balance sent to Till and Manager."
                        )
                    )
                    loadTables()
                } else {
                    _uiState.value = _uiState.value.copy(
                        error = response.error ?: AppLocaleManager.t("Erro ao liberar mesa com pendência", "Failed to clear table with pending balance")
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error freeing table with pending orders")
                _uiState.value = _uiState.value.copy(
                    error = AppLocaleManager.t("Erro ao liberar mesa com pendência: ${e.message}", "Failed to clear table with pending balance: ${e.message}")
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
