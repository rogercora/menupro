package com.menupro.mesadigital.repository

import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.data.local.dao.MenuDao
import com.menupro.mesadigital.data.local.entity.ProdutoEntity
import com.menupro.mesadigital.data.model.CartItem
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.data.model.ProductVariation
import com.menupro.mesadigital.data.model.VariationOption
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CriarPedidoRequest
import com.menupro.mesadigital.network.ItemPedidoRequest
import com.menupro.mesadigital.network.PedidoApi
import com.menupro.mesadigital.network.ProdutoApi
import com.menupro.mesadigital.network.VariacaoRequest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
data class OrderCreationResult(
    val pedidoId: String,
    val numeroPedido: Int = 0,
    val awaitingTill: Boolean = false,
    val loyaltyCode: String? = null,
    val loyaltyEarned: Int? = null,
    val loyaltyBalance: Int? = null
)

class MenuRepository @Inject constructor(
    private val apiClient: ApiClient,
    private val menuDao: MenuDao,
    private val authDataStore: AuthDataStore
) {

    suspend fun getProducts(): Result<List<Product>> {
        val response = apiClient.getProducts()
        return if (response.success && response.data != null) {
            val lojaId = authDataStore.getLojaId() ?: "default"
            val entities = response.data.mapIndexed { index, dto ->
                ProdutoEntity(
                    id = dto.id,
                    lojaId = lojaId,
                    nome = dto.nome,
                    descricao = dto.descricao,
                    preco = dto.precoPromocional ?: dto.preco,
                    categoria = dto.categoriaNome ?: "Outros",
                    imagemUrl = dto.imagemUrl,
                    disponivel = dto.disponivel,
                    tempoPreparoMinutos = dto.tempoPreparoEstimado,
                    ordem = index,
                    sincronizado = true
                )
            }
            runCatching { menuDao.replaceProdutos(entities) }
            Result.success(response.data.filter { it.disponivel }.map { it.toProduct() })
        } else {
            val cached = runCatching { menuDao.getAllProdutos() }.getOrDefault(emptyList())
            if (cached.isNotEmpty()) {
                Result.success(cached.map { it.toProduct() })
            } else {
                Result.failure(Exception(response.error ?: "Falha ao carregar cardápio"))
            }
        }
    }

    suspend fun createOrder(
        clienteNome: String,
        mesaNumero: Int?,
        items: List<CartItem>,
        subtotal: Double,
        serviceFee: Double,
        total: Double,
        observacoes: String? = null,
        tipoPedido: String = "mesa",
        fluxoTotem: Boolean = false,
        pagamentoTotem: String? = null,
        formaPagamentoTotem: String? = null,
        fidelidadeCodigo: String? = null
    ): Result<String> {
        return createOrderDetailed(
            clienteNome = clienteNome,
            mesaNumero = mesaNumero,
            items = items,
            subtotal = subtotal,
            serviceFee = serviceFee,
            total = total,
            observacoes = observacoes,
            tipoPedido = tipoPedido,
            fluxoTotem = fluxoTotem,
            pagamentoTotem = pagamentoTotem,
            formaPagamentoTotem = formaPagamentoTotem,
            fidelidadeCodigo = fidelidadeCodigo
        ).map { it.pedidoId }
    }

    suspend fun createOrderDetailed(
        clienteNome: String,
        mesaNumero: Int?,
        items: List<CartItem>,
        subtotal: Double,
        serviceFee: Double,
        total: Double,
        observacoes: String? = null,
        tipoPedido: String = "mesa",
        fluxoTotem: Boolean = false,
        pagamentoTotem: String? = null,
        formaPagamentoTotem: String? = null,
        fidelidadeCodigo: String? = null
    ): Result<OrderCreationResult> {
        val request = CriarPedidoRequest(
            clienteNome = clienteNome,
            mesaNumero = mesaNumero,
            itens = items.map { item ->
                val addPrice = item.variations.sumOf { it.additionalPrice }
                val unitFinal = item.product.price + addPrice
                ItemPedidoRequest(
                    produtoId = item.product.id,
                    nomeProduto = item.product.name,
                    quantidade = item.quantity,
                    precoUnitario = unitFinal,
                    precoTotal = unitFinal * item.quantity,
                    observacao = item.notes,
                    variacoes = item.variations.map { v ->
                        VariacaoRequest(
                            opcaoId = v.optionId,
                            nomeVariacao = v.variationName,
                            nomeOpcao = v.optionName,
                            precoAdicional = v.additionalPrice
                        )
                    }
                )
            },
            subtotal = subtotal,
            taxaServico = serviceFee,
            total = total,
            observacoes = observacoes,
            tipoPedido = tipoPedido,
            fluxoTotem = fluxoTotem,
            pagamentoTotem = pagamentoTotem,
            formaPagamentoTotem = formaPagamentoTotem,
            fidelidadeCodigo = fidelidadeCodigo
        )

        val response = apiClient.createOrder(request)
        return if (response.success && response.data != null) {
            Result.success(
                OrderCreationResult(
                    pedidoId = response.data["pedidoId"] ?: "",
                    numeroPedido = response.data["numeroPedido"]?.toIntOrNull() ?: 0,
                    awaitingTill = response.data["aguardandoPagamentoCaixa"] == "true",
                    loyaltyCode = response.data["fidelidadeCodigo"],
                    loyaltyEarned = response.data["fidelidadePontosGanhos"]?.toIntOrNull(),
                    loyaltyBalance = response.data["fidelidadeSaldo"]?.toIntOrNull()
                )
            )
        } else {
            Result.failure(Exception(response.error ?: "Falha ao enviar pedido"))
        }
    }

    suspend fun getActiveTableNumbers(): List<Int> {
        val response = apiClient.getTables()
        return if (response.success && response.data != null) {
            response.data.filter { it.ativa }.map { it.numero }.sorted()
        } else {
            emptyList()
        }
    }

    suspend fun getOrdersByTable(mesaNumero: Int): Result<List<PedidoApi>> {
        val response = apiClient.getOrders(mesaNumero = mesaNumero, apenasAbertos = true)
        return if (response.success && response.data != null) {
            Result.success(response.data)
        } else {
            Result.failure(Exception(response.error ?: "Falha ao carregar pedidos da mesa"))
        }
    }

    suspend fun callWaiter(mesaNumero: Int, motivo: String): Result<String> {
        val tablesResp = apiClient.getTables()
        val table = tablesResp.data?.firstOrNull { it.numero == mesaNumero }
            ?: return Result.failure(Exception("Mesa $mesaNumero não encontrada"))

        val response = apiClient.callWaiter(table.id, motivo)
        return if (response.success) {
            Result.success(response.message ?: "Garçom chamado com sucesso!")
        } else {
            Result.failure(Exception(response.error ?: "Falha ao chamar garçom"))
        }
    }

    suspend fun requestBill(mesaNumero: Int): Result<String> {
        val tablesResp = apiClient.getTables()
        val table = tablesResp.data?.firstOrNull { it.numero == mesaNumero }
            ?: return Result.failure(Exception("Mesa $mesaNumero não encontrada"))

        val response = apiClient.requestBillForTable(table.id)
        return if (response.success) {
            Result.success(response.message ?: "Conta solicitada! O garçom está a caminho.")
        } else {
            Result.failure(Exception(response.error ?: "Falha ao pedir a conta"))
        }
    }

    suspend fun submitFeedback(
        orderId: String,
        rating: Int,
        comment: String?,
        customerName: String?
    ): Result<String> {
        val response = apiClient.submitFeedback(
            orderId = orderId,
            nota = rating,
            comentario = comment?.trim()?.takeIf { it.isNotBlank() },
            clienteNome = customerName?.trim()?.takeIf { it.isNotBlank() }
        )
        return if (response.success) {
            Result.success(response.message ?: "Obrigado pela sua avaliação!")
        } else {
            Result.failure(Exception(response.error ?: "Falha ao enviar avaliação"))
        }
    }
}

private fun ProdutoApi.toProduct(): Product {
    val hasPromo = precoPromocional != null && precoPromocional > 0.0 && precoPromocional < preco
    return Product(
        id = id,
        name = nome,
        description = descricao ?: "",
        price = if (hasPromo) precoPromocional!! else preco,
        originalPrice = if (hasPromo) preco else null,
        imageUrl = imagemUrl,
        category = categoriaNome ?: "Outros",
        available = disponivel,
        preparationTimeMinutes = tempoPreparoEstimado,
        featured = destaque,
        ingredients = ingredientes.orEmpty(),
        removableIngredients = ingredientesRemoviveis,
        allergens = alergenos,
        dietaryTags = tagsDieta,
        calories = calorias,
        variations = variacoes.map { v ->
            ProductVariation(
                id = v.id,
                productId = v.produtoId,
                name = v.nomeVariacao,
                type = v.tipo,
                required = v.obrigatorio,
                order = v.ordemExibicao,
                options = v.opcoes.filter { it.disponivel }.map { o ->
                    VariationOption(
                        id = o.id,
                        variationId = o.variacaoId,
                        name = o.nomeOpcao,
                        description = o.descricao,
                        additionalPrice = o.precoAdicional,
                        order = o.ordemExibicao,
                        available = o.disponivel
                    )
                }
            )
        }
    )
}

private fun ProdutoEntity.toProduct() = Product(
    id = id,
    name = nome,
    description = descricao ?: "",
    price = preco,
    imageUrl = imagemUrl,
    category = categoria,
    available = disponivel,
    preparationTimeMinutes = tempoPreparoMinutos
)
