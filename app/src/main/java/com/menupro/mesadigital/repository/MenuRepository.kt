package com.menupro.mesadigital.repository

import com.menupro.mesadigital.data.model.CartItem
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CriarPedidoRequest
import com.menupro.mesadigital.network.ItemPedidoRequest
import com.menupro.mesadigital.network.ProdutoApi
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MenuRepository @Inject constructor(
    private val apiClient: ApiClient
) {
    
    suspend fun getProducts(): Result<List<Product>> {
        val response = apiClient.getProducts()
        return if (response.success && response.data != null) {
            Result.success(response.data.map { it.toProduct() })
        } else {
            Result.failure(Exception(response.error ?: "Failed to load products"))
        }
    }
    
    suspend fun createOrder(
        clienteNome: String,
        mesaNumero: Int?,
        items: List<CartItem>,
        total: Double
    ): Result<String> {
        val request = CriarPedidoRequest(
            clienteNome = clienteNome,
            mesaNumero = mesaNumero,
            itens = items.map { item ->
                ItemPedidoRequest(
                    produtoId = item.product.id,
                    nomeProduto = item.product.name,
                    quantidade = item.quantity,
                    precoUnitario = item.product.price,
                    precoTotal = item.product.price * item.quantity
                )
            },
            subtotal = total,
            total = total
        )
        
        val response = apiClient.createOrder(request)
        return if (response.success && response.data != null) {
            Result.success(response.data["pedidoId"] ?: "")
        } else {
            Result.failure(Exception(response.error ?: "Failed to create order"))
        }
    }
}

private fun ProdutoApi.toProduct() = Product(
    id = id,
    name = nome,
    description = descricao ?: "",
    price = preco,
    imageUrl = imagemUrl,
    category = categoriaNome ?: "Outros"
)
