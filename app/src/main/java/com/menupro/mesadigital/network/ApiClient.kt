package com.menupro.mesadigital.network

import com.menupro.mesadigital.BuildConfig
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.data.model.LoginRequest
import com.menupro.mesadigital.data.model.LoginResponse
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.logging.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ApiClient @Inject constructor(
    private val authDataStore: AuthDataStore
) {
    
    // Configured via local.properties (API_BASE_URL); defaults to 10.0.2.2:8080 for emulator
    private val baseUrl = BuildConfig.API_BASE_URL
    
    // Token provider - will be set by AuthRepository or restored from DataStore
    private var authToken: String? = null
    
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    
    init {
        // Restore token from DataStore on initialization
        scope.launch {
            try {
                authToken = authDataStore.getToken()
                if (authToken != null) {
                    Timber.d("Auth token restored from DataStore")
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to restore auth token")
            }
        }
    }
    
    fun setAuthToken(token: String?) {
        authToken = token
    }
    
    private val client = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
                prettyPrint = false
            })
        }
        install(Logging) {
            level = if (BuildConfig.DEBUG) LogLevel.BODY else LogLevel.NONE
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 15000  // 15 seconds
            connectTimeoutMillis = 10000  // 10 seconds
            socketTimeoutMillis = 15000   // 15 seconds
        }
    }
    
    // Helper to add auth header - also checks DataStore if token is null
    private suspend fun HttpRequestBuilder.addAuthHeader() {
        val token = authToken ?: authDataStore.getToken()
        token?.let {
            header(HttpHeaders.Authorization, "Bearer $it")
        }
    }
    
    // ==================== AUTH ENDPOINTS ====================
    
    suspend fun login(request: LoginRequest): LoginResponse {
        return try {
            Timber.d("Attempting login to $baseUrl/api/auth/login")
            client.post("$baseUrl/api/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }.body()
        } catch (e: Exception) {
            Timber.e(e, "Login failed")
            val errorMsg = when {
                e.message?.contains("Unable to resolve host") == true -> 
                    "Servidor não encontrado. Verifique se está na mesma rede WiFi."
                e.message?.contains("Connection refused") == true -> 
                    "Conexão recusada. O servidor está rodando?"
                e.message?.contains("timeout") == true -> 
                    "Tempo esgotado. Servidor não respondeu."
                else -> "Erro: ${e::class.simpleName} - ${e.message}"
            }
            LoginResponse(success = false, message = errorMsg)
        }
    }
    
    suspend fun logout() {
        try {
            client.post("$baseUrl/api/auth/logout") {
                addAuthHeader()
            }
        } catch (_: Exception) {
            // Ignore errors on logout
        }
        authToken = null
    }
    
    // ==================== DATA ENDPOINTS ====================
    
    suspend fun getCategories(): ApiResponse<List<CategoriaApi>> {
        return try {
            Timber.d("Fetching categories from $baseUrl/api/categorias")
            client.get("$baseUrl/api/categorias") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            Timber.e(e, "Error fetching categories")
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun createCategory(
        nome: String,
        descricao: String?,
        ordemExibicao: Int,
        imagemUrl: String?
    ): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Creating category: $nome")
            val requestBody = CreateCategoryRequestBody(
                nome = nome,
                descricao = descricao,
                ordemExibicao = ordemExibicao,
                imagemUrl = imagemUrl
            )
            val response = client.post("$baseUrl/api/categorias") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(requestBody)
            }
            Timber.d("Create category response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout creating category")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error creating category")
            ApiResponse(success = false, error = "Erro ao criar categoria: ${e.message}")
        }
    }
    
    suspend fun updateCategory(
        id: String,
        nome: String,
        descricao: String?,
        ordemExibicao: Int,
        imagemUrl: String?,
        ativa: Boolean
    ): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Updating category: $id")
            val requestBody = UpdateCategoryRequestBody(
                nome = nome,
                descricao = descricao,
                ordemExibicao = ordemExibicao,
                imagemUrl = imagemUrl,
                ativa = ativa
            )
            val response = client.put("$baseUrl/api/categorias/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(requestBody)
            }
            Timber.d("Update category response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout updating category")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error updating category")
            ApiResponse(success = false, error = "Erro ao atualizar categoria: ${e.message}")
        }
    }
    
    suspend fun deleteCategory(id: String): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Deleting category: $id")
            val response = client.delete("$baseUrl/api/categorias/$id") {
                addAuthHeader()
            }
            Timber.d("Delete category response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout deleting category")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error deleting category")
            ApiResponse(success = false, error = "Erro ao excluir categoria: ${e.message}")
        }
    }
    
    suspend fun getProducts(): ApiResponse<List<ProdutoApi>> {
        return try {
            client.get("$baseUrl/api/produtos") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun createOrder(request: CriarPedidoRequest): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/pedidos") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(request)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun getOrders(
        mesaNumero: Int? = null,
        apenasAbertos: Boolean = false
    ): ApiResponse<List<PedidoApi>> {
        return try {
            client.get("$baseUrl/api/pedidos") {
                addAuthHeader()
                if (mesaNumero != null || apenasAbertos) {
                    url {
                        if (mesaNumero != null) {
                            parameters.append("mesa", mesaNumero.toString())
                        }
                        if (apenasAbertos) {
                            parameters.append("apenas_abertos", "true")
                        }
                    }
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateOrderStatus(
        orderId: String,
        status: String,
        motivo: String? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            client.patch("$baseUrl/api/pedidos/$orderId/status") {
                addAuthHeader()
                url {
                    parameters.append("status", status)
                    if (!motivo.isNullOrBlank()) {
                        parameters.append("motivo", motivo)
                    }
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    // ==================== ADMIN - USERS ENDPOINTS ====================
    
    suspend fun getUsers(): ApiResponse<List<UserApi>> {
        return try {
            Timber.d("Fetching users from $baseUrl/api/usuarios")
            val response = client.get("$baseUrl/api/usuarios") {
                addAuthHeader()
            }
            Timber.d("Users response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout fetching users")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error fetching users")
            ApiResponse(success = false, error = "Erro: ${e.message}")
        }
    }
    
    suspend fun createUser(nome: String, email: String, senha: String, perfil: String): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Creating user: $nome, $email, $perfil")
            val response = client.post("$baseUrl/api/usuarios") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("nome" to nome, "email" to email, "senha" to senha, "perfil" to perfil))
            }
            Timber.d("Create user response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout creating user")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error creating user")
            ApiResponse(success = false, error = "Erro ao criar usuário: ${e.message}")
        }
    }
    
    suspend fun updateUser(id: String, nome: String, email: String, perfil: String, ativo: Boolean): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Updating user: $id, nome=$nome, email=$email, perfil=$perfil, ativo=$ativo")
            val requestBody = UpdateUserRequestBody(nome = nome, email = email, perfil = perfil, ativo = ativo)
            Timber.d("Request body: $requestBody")
            val response = client.put("$baseUrl/api/usuarios/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(requestBody)
            }
            Timber.d("Update user response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout updating user")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error updating user")
            ApiResponse(success = false, error = "Erro ao atualizar: ${e.message}")
        }
    }
    
    suspend fun deleteUser(id: String): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Deleting user: $id")
            val response = client.delete("$baseUrl/api/usuarios/$id") {
                addAuthHeader()
            }
            Timber.d("Delete user response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout deleting user")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error deleting user")
            ApiResponse(success = false, error = "Erro ao excluir: ${e.message}")
        }
    }
    
    // ==================== ADMIN - TABLES ENDPOINTS ====================
    
    suspend fun getTables(): ApiResponse<List<TableApi>> {
        return try {
            Timber.d("Fetching tables")
            val response = client.get("$baseUrl/api/mesas") {
                addAuthHeader()
            }
            Timber.d("Tables response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout fetching tables")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error fetching tables")
            ApiResponse(success = false, error = "Erro: ${e.message}")
        }
    }
    
    suspend fun createTable(numero: Int, capacidade: Int, localizacao: String): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Creating table: numero=$numero, capacidade=$capacidade, localizacao=$localizacao")
            val requestBody = CreateTableRequestBody(numero = numero, capacidade = capacidade, localizacao = localizacao)
            Timber.d("Request body: $requestBody")
            val response = client.post("$baseUrl/api/mesas") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(requestBody)
            }
            Timber.d("Create table response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout creating table")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error creating table")
            ApiResponse(success = false, error = "Erro ao criar mesa: ${e.message}")
        }
    }
    
    suspend fun updateTable(id: String, numero: Int, capacidade: Int, localizacao: String, ativa: Boolean): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Updating table: id=$id, numero=$numero, capacidade=$capacidade, localizacao=$localizacao, ativa=$ativa")
            val requestBody = UpdateTableRequestBody(numero = numero, capacidade = capacidade, localizacao = localizacao, ativa = ativa)
            Timber.d("Request body: $requestBody")
            val response = client.put("$baseUrl/api/mesas/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(requestBody)
            }
            Timber.d("Update table response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout updating table")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error updating table")
            ApiResponse(success = false, error = "Erro ao atualizar: ${e.message}")
        }
    }
    
    suspend fun deleteTable(id: String): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Deleting table: $id")
            val response = client.delete("$baseUrl/api/mesas/$id") {
                addAuthHeader()
            }
            Timber.d("Delete table response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout deleting table")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error deleting table")
            ApiResponse(success = false, error = "Erro ao excluir: ${e.message}")
        }
    }

    suspend fun requestBillForTable(tableId: String): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Requesting bill for table: $tableId")
            val response = client.post("$baseUrl/api/mesas/$tableId/pedir-conta") {
                addAuthHeader()
            }
            response.body()
        } catch (e: Exception) {
            Timber.e(e, "Error requesting bill for table")
            ApiResponse(success = false, error = "Erro ao pedir conta: ${e.message}")
        }
    }

    suspend fun callWaiter(tableId: String, motivo: String): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Calling waiter for table: $tableId ($motivo)")
            val response = client.post("$baseUrl/api/mesas/$tableId/chamar-garcom") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("motivo" to motivo))
            }
            response.body()
        } catch (e: Exception) {
            Timber.e(e, "Error calling waiter for table")
            ApiResponse(success = false, error = "Erro ao chamar garçom: ${e.message}")
        }
    }
    
    // ==================== ADMIN - PRODUCTS ENDPOINTS ====================
    
    suspend fun createProduct(
        nome: String, descricao: String, preco: Double, categoriaId: String,
        imagemUrl: String, tempoPreparo: Int, destaque: Boolean
    ): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Creating product: $nome")
            val requestBody = CreateProductRequestBody(
                nome = nome,
                descricao = descricao,
                preco = preco,
                categoriaId = categoriaId,
                imagemUrl = imagemUrl,
                tempoPreparoEstimado = tempoPreparo,
                destaque = destaque
            )
            val response = client.post("$baseUrl/api/produtos") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(requestBody)
            }
            Timber.d("Create product response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout creating product")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error creating product")
            ApiResponse(success = false, error = "Erro ao criar produto: ${e.message}")
        }
    }
    
    suspend fun updateProduct(
        id: String, nome: String, descricao: String, preco: Double, categoriaId: String,
        imagemUrl: String, tempoPreparo: Int, disponivel: Boolean, ativo: Boolean, destaque: Boolean
    ): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Updating product: $id")
            val requestBody = UpdateProductRequestBody(
                nome = nome,
                descricao = descricao,
                preco = preco,
                categoriaId = categoriaId,
                imagemUrl = imagemUrl,
                tempoPreparoEstimado = tempoPreparo,
                disponivel = disponivel,
                ativo = ativo,
                destaque = destaque
            )
            val response = client.put("$baseUrl/api/produtos/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(requestBody)
            }
            Timber.d("Update product response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout updating product")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error updating product")
            ApiResponse(success = false, error = "Erro ao atualizar: ${e.message}")
        }
    }
    
    suspend fun deleteProduct(id: String): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Deleting product: $id")
            val response = client.delete("$baseUrl/api/produtos/$id") {
                addAuthHeader()
            }
            Timber.d("Delete product response status: ${response.status}")
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout deleting product")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error deleting product")
            ApiResponse(success = false, error = "Erro ao excluir: ${e.message}")
        }
    }
    
    // ==================== KITCHEN ENDPOINTS ====================
    
    suspend fun getKitchenQueue(): ApiResponse<List<KitchenOrderApi>> {
        return try {
            client.get("$baseUrl/api/cozinha/fila") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun updateKitchenOrderStatus(orderId: String, status: String): ApiResponse<Map<String, String>> {
        return try {
            client.patch("$baseUrl/api/cozinha/$orderId/status") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("status" to status))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== CASHIER (CAIXA) ENDPOINTS ====================

    suspend fun getCashierOrders(
        statusPagamento: String? = null
    ): ApiResponse<List<CashierOrderApi>> {
        return try {
            client.get("$baseUrl/api/caixa/pedidos") {
                addAuthHeader()
                if (statusPagamento != null) {
                    url {
                        parameters.append("status_pagamento", statusPagamento)
                    }
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun registerPayment(
        orderId: String,
        formaPagamento: String
    ): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/caixa/pedidos/$orderId/pagamento") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("formaPagamento" to formaPagamento))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
}

// API Response DTOs
@Serializable
data class ApiResponse<T>(
    val success: Boolean,
    val data: T? = null,
    val message: String? = null,
    val error: String? = null
)

@Serializable
data class UserApi(
    val id: String,
    val nome: String,
    val email: String,
    val perfil: String,
    val ativo: Boolean = true
)

@Serializable
data class TableApi(
    val id: String,
    val numero: Int,
    val capacidade: Int = 4,
    val localizacao: String = "",
    val status: String = "livre",
    val qrCode: String = "",
    val ativa: Boolean = true
)

@Serializable
data class CategoryApi(
    val id: String,
    val nome: String,
    val descricao: String? = null,
    val ordemExibicao: Int = 0,
    val imagemUrl: String? = null,
    val ativa: Boolean = true
)

@Serializable
data class CategoriaApi(
    val id: String,
    val nome: String,
    val descricao: String? = null,
    val ordemExibicao: Int = 0,
    val imagemUrl: String? = null,
    val ativa: Boolean = true
)

@Serializable
data class ProdutoApi(
    val id: String,
    val categoriaId: String? = null,
    val categoriaNome: String? = null,
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val precoPromocional: Double? = null,
    val imagemUrl: String? = null,
    val tempoPreparoEstimado: Int? = null,
    val disponivel: Boolean = true,
    val destaque: Boolean = false
)

@Serializable
data class CriarPedidoRequest(
    val mesaId: String? = null,
    val mesaNumero: Int? = null,
    val clienteNome: String,
    val clienteTelefone: String? = null,
    val itens: List<ItemPedidoRequest>,
    val subtotal: Double,
    val taxaServico: Double = 0.0,
    val desconto: Double = 0.0,
    val total: Double,
    val observacoes: String? = null
)

@Serializable
data class ItemPedidoRequest(
    val produtoId: String,
    val nomeProduto: String,
    val quantidade: Int,
    val precoUnitario: Double,
    val precoTotal: Double,
    val observacao: String? = null,
    val variacoes: List<VariacaoRequest> = emptyList()
)

@Serializable
data class VariacaoRequest(
    val nomeVariacao: String,
    val nomeOpcao: String,
    val precoAdicional: Double = 0.0
)

@Serializable
data class PedidoApi(
    val id: String,
    val numeroPedido: Int,
    val mesaNumero: Int? = null,
    val clienteNome: String?,
    val status: String,
    val itens: List<PedidoItemApi> = emptyList(),
    val subtotal: Double,
    val taxaServico: Double,
    val desconto: Double,
    val total: Double,
    val horaPedido: String,
    val observacoes: String? = null,
    val statusPagamento: String = "pendente"
)

@Serializable
data class PedidoItemVariacaoApi(
    val nomeVariacao: String,
    val nomeOpcao: String,
    val precoAdicional: Double = 0.0
)

@Serializable
data class PedidoItemApi(
    val produtoId: String,
    val nomeProduto: String,
    val quantidade: Int,
    val precoUnitario: Double,
    val precoTotal: Double,
    val observacao: String? = null,
    val variacoes: List<PedidoItemVariacaoApi> = emptyList()
)

// ==================== KITCHEN DTOs ====================

@Serializable
data class KitchenOrderApi(
    val id: String,
    val numeroPedido: Int,
    val tipo: String,
    val mesaNumero: Int? = null,
    val clienteNome: String? = null,
    val status: String,
    val itens: List<KitchenOrderItemApi>,
    val horaPedido: Long
)

@Serializable
data class KitchenOrderItemApi(
    val id: String,
    val nomeProduto: String,
    val quantidade: Int,
    val observacao: String? = null
)

// ==================== CASHIER DTOs ====================

@Serializable
data class CashierOrderApi(
    val id: String,
    val numeroPedido: Int,
    val mesaNumero: Int? = null,
    val clienteNome: String? = null,
    val tipo: String,
    val statusPedido: String,
    val statusPagamento: String,
    val subtotal: Double,
    val taxaServico: Double,
    val desconto: Double,
    val total: Double,
    val horaPedido: String,
    val formaPagamento: String? = null,
    val pagoEm: String? = null
)

// ==================== REQUEST BODIES ====================

@Serializable
data class UpdateUserRequestBody(
    val nome: String,
    val email: String,
    val perfil: String,
    val ativo: Boolean
)

@Serializable
data class CreateTableRequestBody(
    val numero: Int,
    val capacidade: Int,
    val localizacao: String
)

@Serializable
data class UpdateTableRequestBody(
    val numero: Int,
    val capacidade: Int,
    val localizacao: String,
    val ativa: Boolean
)

@Serializable
data class CreateCategoryRequestBody(
    val nome: String,
    val descricao: String? = null,
    val ordemExibicao: Int = 0,
    val imagemUrl: String? = null
)

@Serializable
data class UpdateCategoryRequestBody(
    val nome: String,
    val descricao: String? = null,
    val ordemExibicao: Int = 0,
    val imagemUrl: String? = null,
    val ativa: Boolean = true
)

@Serializable
data class CreateProductRequestBody(
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val categoriaId: String? = null,
    val imagemUrl: String? = null,
    val tempoPreparoEstimado: Int? = null,
    val destaque: Boolean = false
)

@Serializable
data class UpdateProductRequestBody(
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val categoriaId: String? = null,
    val imagemUrl: String? = null,
    val tempoPreparoEstimado: Int? = null,
    val disponivel: Boolean = true,
    val ativo: Boolean = true,
    val destaque: Boolean = false
)
