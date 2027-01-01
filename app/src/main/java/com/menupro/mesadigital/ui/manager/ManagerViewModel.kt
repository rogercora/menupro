package com.menupro.mesadigital.ui.manager

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.AdminFinancialDashboardApi
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.ExpedienteAtualApi
import com.menupro.mesadigital.network.FeedbackSummaryApi
import com.menupro.mesadigital.network.GorjetasOverviewApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.StockDashboardApi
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

data class ManagerUiState(
    val isLoading: Boolean = false,
    val pedidosHoje: Int = 0,
    val mesasOcupadas: String = "--",
    val faturamentoHoje: Double = 0.0,
    val contasEmAbertoCount: Int = 0,
    val evasoesPendentesCount: Int = 0,
    val evasoesPendentesValor: Double = 0.0,
    val expedienteAtual: ExpedienteAtualApi? = null,
    val financialDashboard: AdminFinancialDashboardApi? = null,
    val feedbackSummary: FeedbackSummaryApi? = null,
    val tipsOverview: GorjetasOverviewApi? = null,
    val stockDashboard: StockDashboardApi? = null,
    val showFeedbackDialog: Boolean = false,
    val showTipsDialog: Boolean = false,
    val showCloseDayDialog: Boolean = false,
    val isClosingDay: Boolean = false,
    val isLoadingTips: Boolean = false,
    val successMessage: String? = null,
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
                    "feedback_received",
                    "unpaid_walkout_alert",
                    "day_closed" -> loadStats()
                }
            }
        }
    }

    fun loadStats() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val (expResp, fbResp, tipsResp) = coroutineScope {
                    val e = async { apiClient.getCurrentExpediente() }
                    val f = async { apiClient.getFeedbackSummary() }
                    val g = async { apiClient.getTipsOverview() }
                    Triple(e.await(), f.await(), g.await())
                }
                val stockResp = if (AppLocaleManager.current.isUserModuleEnabled("estoque")) {
                    apiClient.getStockDashboard()
                } else null
                val finResp = if (AppLocaleManager.current.isUserModuleEnabled("relatorios")) {
                    apiClient.getFinancialDashboard()
                } else null

                val exp = expResp.data
                val feedbackData = fbResp.data
                val tipsData = tipsResp.data

                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    pedidosHoje = exp?.totalPedidosHoje ?: 0,
                    mesasOcupadas = if (exp != null && exp.totalMesasAtivas > 0) {
                        "${exp.mesasOcupadas}/${exp.totalMesasAtivas}"
                    } else "0/0",
                    faturamentoHoje = exp?.faturamentoHoje ?: 0.0,
                    contasEmAbertoCount = exp?.contasEmAbertoCount ?: 0,
                    evasoesPendentesCount = exp?.evasoesPendentesCount ?: 0,
                    evasoesPendentesValor = exp?.evasoesPendentesValor ?: 0.0,
                    expedienteAtual = exp,
                    financialDashboard = finResp?.data ?: _uiState.value.financialDashboard,
                    feedbackSummary = feedbackData,
                    tipsOverview = tipsData,
                    stockDashboard = stockResp?.data ?: _uiState.value.stockDashboard
                )
            } catch (e: Exception) {
                Timber.e(e, "Error loading manager stats")
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message ?: AppLocaleManager.t("Erro ao carregar indicadores", "Failed to load metrics")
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
                    error = resp.error ?: AppLocaleManager.t("Erro ao distribuir gorjetas", "Failed to distribute tips")
                )
            }
        }
    }

    fun openCloseDayDialog() {
        _uiState.value = _uiState.value.copy(showCloseDayDialog = true)
        loadStats()
    }

    fun closeCloseDayDialog() {
        _uiState.value = _uiState.value.copy(showCloseDayDialog = false)
    }

    fun closeCurrentDay(observacao: String?, confirmarComPendencias: Boolean) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isClosingDay = true, error = null)
            val resp = apiClient.closeExpediente(observacao, confirmarComPendencias)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    isClosingDay = false,
                    showCloseDayDialog = false,
                    successMessage = resp.message ?: AppLocaleManager.t("Dia encerrado com sucesso!", "Day closed successfully!")
                )
                loadStats()
            } else {
                _uiState.value = _uiState.value.copy(
                    isClosingDay = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao encerrar o dia", "Failed to close the day")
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
