package com.menupro.mesadigital.ui.mesa

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.ConfigFidelidadeApi
import com.menupro.mesadigital.network.ConsultaFidelidadeClienteApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.repository.MenuRepository
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MenuViewModel @Inject constructor(
    private val repository: MenuRepository,
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient
) : ViewModel() {

    private val _products = MutableStateFlow<List<Product>>(emptyList())
    val products: StateFlow<List<Product>> = _products.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _loyaltyConfig = MutableStateFlow<ConfigFidelidadeApi?>(null)
    val loyaltyConfig: StateFlow<ConfigFidelidadeApi?> = _loyaltyConfig.asStateFlow()

    private val _loyaltyLookupResult = MutableStateFlow<ConsultaFidelidadeClienteApi?>(null)
    val loyaltyLookupResult: StateFlow<ConsultaFidelidadeClienteApi?> = _loyaltyLookupResult.asStateFlow()

    private val _isLookingUpLoyalty = MutableStateFlow(false)
    val isLookingUpLoyalty: StateFlow<Boolean> = _isLookingUpLoyalty.asStateFlow()

    private val _loyaltyLookupError = MutableStateFlow<String?>(null)
    val loyaltyLookupError: StateFlow<String?> = _loyaltyLookupError.asStateFlow()

    init {
        loadProducts()
        loadLoyaltyConfig()
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                if (event.type == "loyalty_updated") {
                    loadLoyaltyConfig()
                }
            }
        }
    }

    fun loadProducts() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            repository.getProducts()
                .onSuccess { productList ->
                    _products.value = productList
                    _isLoading.value = false
                }
                .onFailure { exception ->
                    _error.value = exception.message ?: AppLocaleManager.t("Erro ao carregar cardápio", "Failed to load menu")
                    _isLoading.value = false
                }
        }
    }

    fun loadLoyaltyConfig() {
        viewModelScope.launch {
            val resp = apiClient.getLoyaltyConfig()
            if (resp.success && resp.data != null) {
                _loyaltyConfig.value = resp.data
            }
        }
    }

    fun consultLoyaltyBalance(query: String) {
        val clean = query.trim()
        if (clean.length < 3) {
            _loyaltyLookupError.value = AppLocaleManager.t(
                "Informe código FID-XXXX, telefone ou e-mail.",
                "Enter FID-XXXX code, phone or email."
            )
            return
        }
        viewModelScope.launch {
            _isLookingUpLoyalty.value = true
            _loyaltyLookupError.value = null
            _loyaltyLookupResult.value = null
            val resp = apiClient.consultLoyaltyBalance(clean)
            if (resp.success && resp.data != null) {
                _loyaltyLookupResult.value = resp.data
            } else {
                _loyaltyLookupError.value = resp.error ?: AppLocaleManager.t(
                    "Cartão não encontrado nesta loja.",
                    "Card not found at this store."
                )
            }
            _isLookingUpLoyalty.value = false
        }
    }

    fun clearLoyaltyLookup() {
        _loyaltyLookupResult.value = null
        _loyaltyLookupError.value = null
    }
}
