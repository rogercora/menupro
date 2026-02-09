package com.menupro.mesadigital.network

import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.data.model.LoginRequest
import com.menupro.mesadigital.data.model.LoginResponse
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.android.*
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
    
    // Server IP - change to your server's IP on the network
    // Android emulator localhost alias: 10.0.2.2
    // Physical device: use your PC's local IP (e.g., 192.168.1.100)
    private val baseUrl = "http://192.168.15.29:8080"
    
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
    
    private val client = HttpClient(Android) {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
                prettyPrint = false
            })
        }
        install(Logging) {
            level = LogLevel.BODY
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
            client.get("$baseUrl/api/categorias") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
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
    
    suspend fun getOrders(): ApiResponse<List<PedidoApi>> {
        return try {
            client.get("$baseUrl/api/pedidos") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    // ==================== ADMIN - USERS ENDPOINTS ====================
    
    suspend fun getUsers(): ApiResponse<List<UserApi>> {
        return try {
            client.get("$baseUrl/api/usuarios") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun createUser(nome: String, email: String, senha: String, perfil: String): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/usuarios") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("nome" to nome, "email" to email, "senha" to senha, "perfil" to perfil))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun updateUser(id: String, nome: String, email: String, perfil: String, ativo: Boolean): ApiResponse<Map<String, String>> {
        return try {
            client.put("$baseUrl/api/usuarios/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("nome" to nome, "email" to email, "perfil" to perfil, "ativo" to ativo))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun deleteUser(id: String): ApiResponse<Map<String, String>> {
        return try {
            client.delete("$baseUrl/api/usuarios/$id") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    // ==================== ADMIN - TABLES ENDPOINTS ====================
    
    suspend fun getTables(): ApiResponse<List<TableApi>> {
        return try {
            client.get("$baseUrl/api/mesas") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun createTable(numero: Int, capacidade: Int, localizacao: String): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/mesas") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("numero" to numero, "capacidade" to capacidade, "localizacao" to localizacao))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun updateTable(id: String, numero: Int, capacidade: Int, localizacao: String, ativa: Boolean): ApiResponse<Map<String, String>> {
        return try {
            client.put("$baseUrl/api/mesas/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("numero" to numero, "capacidade" to capacidade, "localizacao" to localizacao, "ativa" to ativa))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun deleteTable(id: String): ApiResponse<Map<String, String>> {
        return try {
            client.delete("$baseUrl/api/mesas/$id") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    // ==================== ADMIN - PRODUCTS ENDPOINTS ====================
    
    suspend fun createProduct(
        nome: String, descricao: String, preco: Double, categoriaId: String,
        imagemUrl: String, tempoPreparo: Int, destaque: Boolean
    ): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/produtos") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf(
                    "nome" to nome, "descricao" to descricao, "preco" to preco,
                    "categoriaId" to categoriaId, "imagemUrl" to imagemUrl,
                    "tempoPreparoEstimado" to tempoPreparo, "destaque" to destaque
                ))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun updateProduct(
        id: String, nome: String, descricao: String, preco: Double, categoriaId: String,
        imagemUrl: String, tempoPreparo: Int, disponivel: Boolean, ativo: Boolean, destaque: Boolean
    ): ApiResponse<Map<String, String>> {
        return try {
            client.put("$baseUrl/api/produtos/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf(
                    "nome" to nome, "descricao" to descricao, "preco" to preco,
                    "categoriaId" to categoriaId, "imagemUrl" to imagemUrl,
                    "tempoPreparoEstimado" to tempoPreparo, "disponivel" to disponivel,
                    "ativo" to ativo, "destaque" to destaque
                ))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }
    
    suspend fun deleteProduct(id: String): ApiResponse<Map<String, String>> {
        return try {
            client.delete("$baseUrl/api/produtos/$id") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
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
    val subtotal: Double,
    val taxaServico: Double,
    val desconto: Double,
    val total: Double,
    val horaPedido: String,
    val observacoes: String? = null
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
