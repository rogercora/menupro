package com.menupro.mesadigital.ui.waiter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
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
    val error: String? = null
)

@HiltViewModel
class WaiterViewModel @Inject constructor(
    private val apiClient: ApiClient
) : ViewModel() {
    
    private val _uiState = MutableStateFlow(WaiterUiState())
    val uiState: StateFlow<WaiterUiState> = _uiState.asStateFlow()
    
    init {
        loadTables()
    }
    
    fun loadTables() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            
            try {
                val response = apiClient.getTables()
                
                if (response.success && response.data != null) {
                    val tables = response.data.map { tableApi ->
                        TableStatus(
                            id = tableApi.id,
                            numero = tableApi.numero,
                            status = tableApi.status,
                            clienteNome = null, // TODO: get from active order
                            pedidosAtivos = 0, // TODO: count active orders
                            tempoOcupacao = 0, // TODO: calculate from order time
                            chamandoGarcom = false // TODO: get from waiter calls
                        )
                    }
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        tables = tables
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.error ?: "Erro ao carregar mesas"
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
        viewModelScope.launch {
            // TODO: Call API to mark waiter call as attended
            // For now, just reload tables
            loadTables()
        }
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
    
    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}
