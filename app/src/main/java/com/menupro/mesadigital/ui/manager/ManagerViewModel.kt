package com.menupro.mesadigital.ui.manager

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.FeedbackSummaryApi
import com.menupro.mesadigital.network.GorjetasOverviewApi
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
    val feedbackSummary: FeedbackSummaryApi? = null,
    val tipsOverview: GorjetasOverviewApi? = null,
    val showFeedbackDialog: Boolean = false,
    val showTipsDialog: Boolean = false,
    val isLoadingTips: Boolean = false,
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
                    "order_created",
                    "order_status_updated",
                    "table_status_updated",
                    "bill_requested",
                    "payment_registered",
                    "feedback_received" -> loadStats()
                }
            }
        }
    }

    fun loadStats() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val results = coroutineScope {
                    val o = async { apiClient.getOrders() }
                    val t = async { apiClient.getTables() }
                    val p = async { apiClient.getCashierOrders(statusPagamento = "pago") }
                    val f = async { apiClient.getFeedbackSummary() }
                    val g = async { apiClient.getTipsOverview() }
                    listOf(o.await(), t.await(), p.await(), f.await(), g.await())
                }

                @Suppress("UNCHECKED_CAST")
                val ordersData = (results[0].data as? List<com.menupro.mesadigital.network.PedidoApi>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val tablesData = (results[1].data as? List<com.menupro.mesadigital.network.TableApi>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val paidData = (results[2].data as? List<com.menupro.mesadigital.network.CashierOrderApi>).orEmpty()
                val feedbackData = results[3].data as? FeedbackSummaryApi
                val tipsData = results[4].data as? GorjetasOverviewApi

                val pedidosCount = ordersData.count { it.status != "cancelado" }
                val activeTables = tablesData.filter { it.ativa }
                val occupiedCount = activeTables.count { it.status == "ocupada" || it.status == "conta_pedida" }
                val revenue = paidData.sumOf { it.total }

                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    pedidosHoje = pedidosCount,
                    mesasOcupadas = if (activeTables.isNotEmpty()) "$occupiedCount/${activeTables.size}" else "0/0",
                    faturamentoHoje = revenue,
                    feedbackSummary = feedbackData,
                    tipsOverview = tipsData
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

    fun openFeedbackDialog() {
        _uiState.value = _uiState.value.copy(showFeedbackDialog = true)
    }

    fun closeFeedbackDialog() {
        _uiState.value = _uiState.value.copy(showFeedbackDialog = false)
    }

    fun openTipsDialog() {
        _uiState.value = _uiState.value.copy(showTipsDialog = true)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingTips = true)
            val resp = apiClient.getTipsOverview()
            _uiState.value = _uiState.value.copy(
                tipsOverview = resp.data ?: _uiState.value.tipsOverview,
                isLoadingTips = false
            )
        }
    }

    fun closeTipsDialog() {
        _uiState.value = _uiState.value.copy(showTipsDialog = false)
    }

    fun distributeTips() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingTips = true)
            val resp = apiClient.distributeTips()
            if (resp.success) {
                val refreshed = apiClient.getTipsOverview()
                _uiState.value = _uiState.value.copy(
                    tipsOverview = refreshed.data ?: _uiState.value.tipsOverview,
                    isLoadingTips = false
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoadingTips = false,
                    error = resp.error ?: "Erro ao distribuir gorjetas"
                )
            }
        }
    }
}
