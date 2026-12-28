package com.menupro.mesadigital.ui.superadmin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CreateLojaBody
import com.menupro.mesadigital.network.CreateOrganizacaoBody
import com.menupro.mesadigital.network.OrganizacaoApi
import com.menupro.mesadigital.network.ResetAdminPasswordBody
import com.menupro.mesadigital.network.SuperAdminLojaApi
import com.menupro.mesadigital.network.SuperAdminOverviewApi
import com.menupro.mesadigital.network.UpdateLojaBody
import com.menupro.mesadigital.network.UpdateOrganizacaoBody
import com.menupro.mesadigital.network.UpsertOrgOwnerBody
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SuperAdminUiState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val overview: SuperAdminOverviewApi? = null,
    val selectedTab: Int = 0, // 0 = Lojas, 1 = Redes
    val searchQuery: String = "",
    val selectedOrgFilterId: String? = null,
    val error: String? = null,
    val successMessage: String? = null
) {
    val filteredStores: List<SuperAdminLojaApi>
        get() {
            val all = overview?.lojas.orEmpty()
            val q = searchQuery.trim().lowercase()
            return all.filter { loja ->
                val matchesOrg = when (selectedOrgFilterId) {
                    null -> true
                    "__none__" -> loja.organizacaoId.isNullOrBlank()
                    else -> loja.organizacaoId == selectedOrgFilterId
                }
                val matchesSearch = q.isEmpty() ||
                    loja.nome.lowercase().contains(q) ||
                    (loja.organizacaoNome?.lowercase()?.contains(q) == true) ||
                    (loja.adminPrincipalEmail?.lowercase()?.contains(q) == true) ||
                    loja.pais.lowercase().contains(q)
                matchesOrg && matchesSearch
            }
        }
}

@HiltViewModel
class SuperAdminViewModel @Inject constructor(
    private val apiClient: ApiClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(SuperAdminUiState())
    val uiState: StateFlow<SuperAdminUiState> = _uiState.asStateFlow()

    init {
        loadOverview()
    }

    fun loadOverview() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.getSuperAdminOverview()
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    overview = resp.data
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t(
                        "Erro ao carregar painel Super-Admin",
                        "Failed to load Super-Admin dashboard"
                    )
                )
            }
        }
    }

    fun selectTab(tab: Int) {
        _uiState.value = _uiState.value.copy(selectedTab = tab)
    }

    fun updateSearch(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun selectOrgFilter(orgId: String?) {
        _uiState.value = _uiState.value.copy(selectedOrgFilterId = orgId)
    }

    fun createOrganization(
        nome: String,
        documento: String?,
        email: String?,
        telefone: String?,
        pais: String = "BR",
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null)
            val resp = apiClient.createOrganization(
                CreateOrganizacaoBody(
                    nome = nome.trim(),
                    documento = documento?.trim()?.takeIf { it.isNotBlank() },
                    email = email?.trim()?.takeIf { it.isNotBlank() },
                    telefone = telefone?.trim()?.takeIf { it.isNotBlank() },
                    pais = pais.trim().uppercase()
                )
            )
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    successMessage = AppLocaleManager.t("Rede criada com sucesso!", "Network created!")
                )
                onDone()
                loadOverview()
            } else {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao criar rede", "Failed to create network")
                )
            }
        }
    }

    fun updateOrganization(
        org: OrganizacaoApi,
        nome: String,
        documento: String?,
        email: String?,
        telefone: String?,
        pais: String? = null,
        ativa: Boolean,
        donoNome: String? = null,
        donoEmail: String? = null,
        donoNovaSenha: String? = null,
        donoAtivo: Boolean? = null,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null)
            val resp = apiClient.updateOrganization(
                id = org.id,
                body = UpdateOrganizacaoBody(
                    nome = nome.trim(),
                    documento = documento?.trim().orEmpty(),
                    email = email?.trim().orEmpty(),
                    telefone = telefone?.trim().orEmpty(),
                    pais = pais?.trim()?.uppercase()?.takeIf { it.isNotBlank() },
                    ativa = ativa,
                    donoNome = donoNome?.trim()?.takeIf { it.isNotBlank() },
                    donoEmail = donoEmail?.trim()?.lowercase()?.takeIf { it.isNotBlank() },
                    donoNovaSenha = donoNovaSenha?.takeIf { it.isNotBlank() },
                    donoAtivo = donoAtivo
                )
            )
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    successMessage = AppLocaleManager.t("Rede atualizada!", "Network updated!")
                )
                onDone()
                loadOverview()
            } else {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao atualizar rede", "Failed to update network")
                )
            }
        }
    }

    fun upsertOrganizationOwner(
        orgId: String,
        nome: String,
        email: String,
        senha: String?,
        ativo: Boolean,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null)
            val resp = apiClient.upsertOrganizationOwner(
                orgId = orgId,
                body = UpsertOrgOwnerBody(
                    nome = nome.trim(),
                    email = email.trim(),
                    senha = senha?.takeIf { it.isNotBlank() },
                    ativo = ativo
                )
            )
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    successMessage = resp.message ?: AppLocaleManager.t(
                        "Dono da rede salvo com sucesso!",
                        "Network owner saved successfully!"
                    )
                )
                onDone()
                loadOverview()
            } else {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    error = resp.error ?: AppLocaleManager.t(
                        "Erro ao salvar dono da rede",
                        "Failed to save network owner"
                    )
                )
            }
        }
    }

    fun createStore(body: CreateLojaBody, onDone: () -> Unit) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null)
            val resp = apiClient.createStore(body)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    successMessage = AppLocaleManager.t("Loja criada com sucesso!", "Store created!")
                )
                onDone()
                loadOverview()
            } else {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao criar loja", "Failed to create store")
                )
            }
        }
    }

    fun updateStore(lojaId: String, body: UpdateLojaBody, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null)
            val resp = apiClient.updateStore(lojaId, body)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    successMessage = AppLocaleManager.t("Loja atualizada!", "Store updated!")
                )
                onDone()
                loadOverview()
            } else {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao atualizar loja", "Failed to update store")
                )
            }
        }
    }

    fun toggleStoreActive(loja: SuperAdminLojaApi) {
        updateStore(
            lojaId = loja.id,
            body = UpdateLojaBody(ativa = !loja.ativa)
        )
    }

    fun resetAdminPassword(loja: SuperAdminLojaApi, novaSenha: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null)
            val resp = apiClient.resetStoreAdminPassword(
                lojaId = loja.id,
                body = ResetAdminPasswordBody(
                    novaSenha = novaSenha,
                    usuarioId = loja.adminPrincipalId
                )
            )
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    successMessage = AppLocaleManager.t(
                        "Senha do admin redefinida com sucesso!",
                        "Admin password reset successfully!"
                    )
                )
                onDone()
            } else {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao redefinir senha", "Failed to reset password")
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

