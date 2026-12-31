package com.menupro.mesadigital.ui.hospitality

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CreateInternalHospitalityEventBody
import com.menupro.mesadigital.network.HospitalityDashboardApi
import com.menupro.mesadigital.network.HospitalityEventItemApi
import com.menupro.mesadigital.network.PublicRequestExtraItemBody
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.UpdateHospitalityBillingBody
import com.menupro.mesadigital.network.UpdateHospitalityConfigBody
import com.menupro.mesadigital.network.UpdateHospitalityQuoteBody
import com.menupro.mesadigital.network.UpdateHospitalityStatusBody
import com.menupro.mesadigital.network.UpsertHospitalityClientBody
import com.menupro.mesadigital.network.UpsertHospitalityPackageBody
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HospitalityUiState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val dashboard: HospitalityDashboardApi? = null,
    val error: String? = null,
    val dialogError: String? = null,
    val message: String? = null
)

@HiltViewModel
class HospitalityViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(HospitalityUiState())
    val uiState: StateFlow<HospitalityUiState> = _uiState.asStateFlow()

    init {
        loadDashboard()
        viewModelScope.launch {
            realtimeClient.events.collect { evt ->
                if (evt.type == "HOSPITALITY_EVENT_UPDATED") {
                    loadDashboard(silent = true)
                }
            }
        }
    }

    fun localPortalUrl(slug: String): String {
        val base = apiClient.getEffectiveBaseUrl().replace("10.0.2.2", "localhost")
        return "$base/hospitality/$slug"
    }

    fun renderPortalUrl(slug: String): String =
        "https://mesadigital-pro-api.onrender.com/hospitality/$slug"

    fun publicPortalUrl(slug: String): String =
        if (apiClient.getEffectiveBaseUrl().contains("10.0.2.2") || apiClient.getEffectiveBaseUrl().contains("localhost")) {
            renderPortalUrl(slug)
        } else {
            "${apiClient.getEffectiveBaseUrl()}/hospitality/$slug"
        }

    fun trackUrl(token: String): String {
        val base = if (apiClient.getEffectiveBaseUrl().contains("10.0.2.2") || apiClient.getEffectiveBaseUrl().contains("localhost")) {
            "https://mesadigital-pro-api.onrender.com"
        } else {
            apiClient.getEffectiveBaseUrl()
        }
        return "$base/hospitality/track/$token"
    }

    fun showToast(msg: String) {
        _uiState.value = _uiState.value.copy(message = msg)
    }

    fun loadDashboard(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) {
                _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            }
            val resp = apiClient.getHospitalityDashboard()
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    dashboard = resp.data
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Falha ao carregar Hospitality", "Failed to load Hospitality")
                )
            }
        }
    }

    fun updateEventStatus(
        eventId: String,
        status: String? = null,
        equipamentosRecolhidos: Boolean? = null,
        assumeOwnership: Boolean = false
    ) {
        runMutation(AppLocaleManager.t("Evento atualizado!", "Event updated!")) {
            val res = apiClient.updateHospitalityStatus(
                eventId,
                UpdateHospitalityStatusBody(
                    status = status,
                    equipamentosRecolhidos = equipamentosRecolhidos,
                    assumeOwnership = assumeOwnership
                )
            )
            if (!res.success) res.error ?: "Error" else null
        }
    }

    fun postMessage(eventId: String, msg: String, canal: String = "internal_prep") {
        if (msg.isBlank()) return
        runMutation(AppLocaleManager.t("Nota enviada!", "Message sent!")) {
            val res = apiClient.postHospitalityMessage(eventId, msg.trim(), canal)
            if (!res.success) res.error ?: "Error" else null
        }
    }

    fun saveQuote(
        eventId: String,
        targetStatus: String?,
        items: List<HospitalityEventItemApi>,
        adjustment: Double,
        deliveryFee: Double,
        involvesKitchen: Boolean,
        managerReply: String?,
        chefNotes: String?,
        costCentrePo: String?,
        collectTime: String?,
        onSuccess: () -> Unit = {}
    ) {
        runMutation(AppLocaleManager.t("Orçamento salvo!", "Quote updated!"), isDialog = true, onSuccess = onSuccess) {
            val res = apiClient.updateHospitalityQuote(
                eventId,
                UpdateHospitalityQuoteBody(
                    status = targetStatus,
                    itens = items,
                    ajusteValor = adjustment,
                    taxaEntregaMontagem = deliveryFee,
                    envolveCozinha = involvesKitchen,
                    respostaGerente = managerReply,
                    notasCozinhaChef = chefNotes,
                    costCentrePo = costCentrePo,
                    horaRecolhimento = collectTime
                )
            )
            if (!res.success) res.error ?: "Error" else null
        }
    }

    fun updateBilling(
        eventId: String,
        status: String,
        method: String,
        ref: String?,
        costCentre: String?,
        onSuccess: () -> Unit = {}
    ) {
        runMutation(AppLocaleManager.t("Faturamento atualizado!", "Billing updated!"), isDialog = true, onSuccess = onSuccess) {
            val res = apiClient.updateHospitalityBilling(
                eventId,
                UpdateHospitalityBillingBody(
                    pagamentoStatus = status,
                    pagamentoMetodo = method,
                    faturaReferencia = ref,
                    costCentrePo = costCentre
                )
            )
            if (!res.success) res.error ?: "Error" else null
        }
    }

    fun createInternalEvent(
        orgName: String,
        contactName: String,
        contactEmail: String,
        costCentrePo: String?,
        title: String,
        date: String,
        startTime: String,
        collectTime: String?,
        location: String,
        guests: Int,
        packageId: String?,
        extras: List<PublicRequestExtraItemBody>,
        notes: String?,
        chefNotes: String?,
        involvesKitchen: Boolean,
        onSuccess: () -> Unit = {}
    ) {
        runMutation(AppLocaleManager.t("Evento criado!", "Event created!"), isDialog = true, onSuccess = onSuccess) {
            val res = apiClient.createHospitalityEvent(
                CreateInternalHospitalityEventBody(
                    organizacaoNome = orgName,
                    contatoNome = contactName,
                    contatoEmail = contactEmail,
                    costCentrePo = costCentrePo,
                    tituloEvento = title,
                    dataEvento = date,
                    horaInicio = startTime,
                    horaRecolhimento = collectTime,
                    localSala = location,
                    quantidadePessoas = guests,
                    pacoteId = packageId,
                    sobMedida = packageId == null,
                    status = "confirmed",
                    envolveCozinha = involvesKitchen,
                    extras = extras,
                    observacoesCliente = notes,
                    notasCozinhaChef = chefNotes
                )
            )
            if (!res.success) res.error ?: "Error" else null
        }
    }

    fun upsertPackage(id: String?, body: UpsertHospitalityPackageBody, onSuccess: () -> Unit = {}) {
        runMutation(AppLocaleManager.t("Pacote salvo!", "Package saved!"), isDialog = true, onSuccess = onSuccess) {
            val res = if (id == null) apiClient.createHospitalityPackage(body)
            else apiClient.updateHospitalityPackage(id, body)
            if (!res.success) res.error ?: "Error" else null
        }
    }

    fun deletePackage(id: String) {
        runMutation(AppLocaleManager.t("Item removido!", "Item removed!")) {
            val res = apiClient.deleteHospitalityPackage(id)
            if (!res.success) res.error ?: "Error" else null
        }
    }

    fun saveConfig(slug: String, minLeadHours: Int, title: String?, desc: String?, defaultReturnItems: List<String>) {
        runMutation(AppLocaleManager.t("Configurações salvas!", "Settings saved!")) {
            val res = apiClient.updateHospitalityConfig(
                UpdateHospitalityConfigBody(
                    slug = slug,
                    antecedenciaMinimaHoras = minLeadHours,
                    tituloPortal = title,
                    descricaoPortal = desc,
                    itensDevolucaoPadrao = defaultReturnItems,
                    ativo = true
                )
            )
            if (!res.success) res.error ?: "Error" else null
        }
    }

    fun createClient(
        org: String,
        contact: String,
        email: String,
        phone: String?,
        costCentre: String?,
        onSuccess: () -> Unit = {}
    ) {
        runMutation(AppLocaleManager.t("Cliente B2B salvo!", "B2B client saved!"), isDialog = true, onSuccess = onSuccess) {
            val res = apiClient.createHospitalityClient(
                UpsertHospitalityClientBody(
                    organizacaoNome = org,
                    contatoNome = contact,
                    contatoEmail = email,
                    contatoTelefone = phone,
                    costCentrePadrao = costCentre
                )
            )
            if (!res.success) res.error ?: "Error" else null
        }
    }

    fun deleteClient(id: String) {
        runMutation(AppLocaleManager.t("Cliente removido!", "Client removed!")) {
            val res = apiClient.deleteHospitalityClient(id)
            if (!res.success) res.error ?: "Error" else null
        }
    }

    fun clearDialogError() {
        _uiState.value = _uiState.value.copy(dialogError = null)
    }

    private fun runMutation(
        okMsg: String,
        isDialog: Boolean = false,
        onSuccess: () -> Unit = {},
        block: suspend () -> String?
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null, dialogError = null)
            val err = block()
            _uiState.value = _uiState.value.copy(
                isSaving = false,
                error = if (isDialog) null else err,
                dialogError = if (isDialog) err else null,
                message = if (err == null) okMsg else null
            )
            if (err == null) {
                loadDashboard(silent = true)
                onSuccess()
            }
        }
    }

    fun clearFeedback() {
        _uiState.value = _uiState.value.copy(error = null, message = null)
    }
}

