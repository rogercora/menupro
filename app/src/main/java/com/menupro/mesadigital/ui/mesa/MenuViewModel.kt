package com.menupro.mesadigital.ui.mesa

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.repository.MenuRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MenuViewModel @Inject constructor(
    private val repository: MenuRepository
) : ViewModel() {
    
    private val _products = MutableStateFlow<List<Product>>(emptyList())
    val products: StateFlow<List<Product>> = _products.asStateFlow()
    
    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    
    init {
        loadProducts()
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
                    _error.value = exception.message
                    _isLoading.value = false
                    // Fallback to mock data if server is unavailable
                    _products.value = getMockProducts()
                }
        }
    }
    
    private fun getMockProducts(): List<Product> = listOf(
        Product("1", "Classic Burger", "Hamburguer 180g, queijo, alface, tomate", 32.90, "Hamburguers", "https://images.unsplash.com/photo-1568901346375-23c9450c58cd?w=400"),
        Product("2", "Bacon Supreme", "Hamburguer duplo 360g, bacon, queijo", 45.90, "Hamburguers", "https://images.unsplash.com/photo-1553979459-d2229ba7433b?w=400"),
        Product("3", "Batata Frita", "Porcao crocante", 18.90, "Acompanhamentos", "https://images.unsplash.com/photo-1573080496219-bb080dd4f877?w=400"),
        Product("4", "Coca-Cola", "350ml gelada", 7.90, "Bebidas", "https://images.unsplash.com/photo-1554866585-cd94860890b7?w=400"),
        Product("5", "Milkshake", "Chocolate 500ml", 19.90, "Bebidas", "https://images.unsplash.com/photo-1572490122747-3968b75cc699?w=400"),
        Product("6", "Brownie", "Com sorvete", 24.90, "Sobremesas", "https://images.unsplash.com/photo-1606313564200-e75d5e30476c?w=400")
    )
}
