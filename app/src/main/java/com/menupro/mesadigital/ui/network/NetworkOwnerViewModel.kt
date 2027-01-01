package com.menupro.mesadigital.ui.network

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.NetworkBranchSummaryApi
import com.menupro.mesadigital.network.NetworkOverviewApi
import com.menupro.mesadigital.repository.AuthRepository
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NetworkOwnerUiState(
    val isLoading: Boolean = false,
    val switchingLojaId: String? = null,
    val selectedPeriod: String = "hoje",
    val customStartDate: String? = null,
    val customEndDate: String? = null,
    val searchQuery: String = "",
    val overview: NetworkOverviewApi? = null,
    val error: String? = null
) {
    val filteredBranches: List<NetworkBranchSummaryApi>
        get() {
            val all = overview?.lojas.orEmpty()
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) return all
            return all.filter { branch ->
                branch.nome.lowercase().contains(q) ||
                    (branch.endereco?.lowercase()?.contains(q) == true) ||
                    branch.pais.lowercase().contains(q)
            }
        }
}

@HiltViewModel
class NetworkOwnerViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(NetworkOwnerUiState())
    val uiState: StateFlow<NetworkOwnerUiState> = _uiState.asStateFlow()

    init {
        loadOverview("hoje")
    }

    fun loadOverview(
        period: String = _uiState.value.selectedPeriod,
        dataInicio: String? = _uiState.value.customStartDate,
        dataFim: String? = _uiState.value.customEndDate
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                selectedPeriod = period,
                customStartDate = if (period == "custom") dataInicio else null,
                customEndDate = if (period == "custom") dataFim else null,
                error = null
            )
            val resp = apiClient.getNetworkOverview(
                periodo = period,
                dataInicio = if (period == "custom") dataInicio else null,
                dataFim = if (period == "custom") dataFim else null
            )
            if (resp.success && resp.data != null) {
                AppLocaleManager.applyCountryLock(resp.data.pais)
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    overview = resp.data
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t(
                        "Erro ao carregar painel da rede",
                        "Failed to load network dashboard"
                    )
                )
            }
        }
    }

    fun selectPeriod(period: String) {
        if (period == _uiState.value.selectedPeriod && _uiState.value.overview != null) return
        loadOverview(period, null, null)
    }

    fun selectCustomRange(startIso: String, endIso: String) {
        loadOverview("custom", startIso, endIso)
    }

    fun updateSearch(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun openBranch(lojaId: String, onSwitched: () -> Unit) {
        if (_uiState.value.switchingLojaId != null) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(switchingLojaId = lojaId, error = null)
            val result = authRepository.switchToBranch(lojaId)
            result.fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(switchingLojaId = null)
                    onSwitched()
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(
                        switchingLojaId = null,
                        error = err.message ?: AppLocaleManager.t(
                            "Não foi possível abrir esta filial",
                            "Could not open this branch"
                        )
                    )
                }
            )
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}

