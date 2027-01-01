package com.menupro.mesadigital.network

import com.menupro.mesadigital.BuildConfig
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.data.model.LoginRequest
import com.menupro.mesadigital.data.model.LoginResponse
import com.menupro.mesadigital.data.model.LogoutRequest
import com.menupro.mesadigital.data.model.RefreshTokenRequest
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.logging.*
import io.ktor.client.request.*
import io.ktor.client.statement.request
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ApiClient @Inject constructor(
    private val authDataStore: AuthDataStore
) {
    
    // Configured via local.properties (API_BASE_URL) or overridden at runtime for LAN/tunnel devices
    @Volatile
    private var customBaseUrl: String? = null
    private val baseUrl: String
        get() = customBaseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
            ?: BuildConfig.API_BASE_URL.trim().trimEnd('/')

    fun getEffectiveBaseUrl(): String = baseUrl

    fun setCustomServerUrl(url: String?) {
        customBaseUrl = url?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
    }
    
    // Token provider - will be set by AuthRepository or restored from DataStore
    private var authToken: String? = null

    private val _sessionExpired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sessionExpired: SharedFlow<Unit> = _sessionExpired.asSharedFlow()

    private val refreshMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // Restore token and custom server URL from DataStore on initialization
        scope.launch {
            try {
                customBaseUrl = authDataStore.getCustomServerUrl()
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

    fun hasAuthToken(): Boolean = !authToken.isNullOrBlank()

    private val refreshClient = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
                prettyPrint = false
                encodeDefaults = true
            })
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 15000
            connectTimeoutMillis = 10000
            socketTimeoutMillis = 15000
        }
    }

    suspend fun tryRefreshAccessToken(): String? = refreshMutex.withLock {
        val currentRefresh = authDataStore.getRefreshToken()?.takeIf { it.isNotBlank() }
            ?: return@withLock null
        return@withLock try {
            val response: LoginResponse = refreshClient.post("$baseUrl/api/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody(RefreshTokenRequest(currentRefresh))
            }.body()
            if (response.success && !response.token.isNullOrBlank()) {
                authToken = response.token
                authDataStore.updateTokens(response.token, response.refreshToken)
                Timber.d("Access token refreshed silently")
                response.token
            } else {
                null
            }
        } catch (e: Exception) {
            Timber.w(e, "Silent token refresh failed")
            null
        }
    }
    
    private val client = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
                prettyPrint = false
                encodeDefaults = true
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
    }.apply {
        plugin(HttpSend).intercept { request ->
            val path = request.url.encodedPath
            val isAuthBypass = path.endsWith("/api/auth/login") ||
                path.endsWith("/api/auth/refresh") ||
                path.endsWith("/api/auth/logout")

            val originalCall = execute(request)
            if (originalCall.response.status == HttpStatusCode.Unauthorized && !isAuthBypass) {
                val refreshedToken = tryRefreshAccessToken()
                if (!refreshedToken.isNullOrBlank()) {
                    request.headers.remove(HttpHeaders.Authorization)
                    request.header(HttpHeaders.Authorization, "Bearer $refreshedToken")
                    execute(request)
                } else {
                    authToken = null
                    _sessionExpired.tryEmit(Unit)
                    originalCall
                }
            } else {
                originalCall
            }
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
            val refresh = authDataStore.getRefreshToken()
            client.post("$baseUrl/api/auth/logout") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(LogoutRequest(refreshToken = refresh))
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
    
    suspend fun getCargos(): ApiResponse<List<CargoApi>> = try {
        client.get("$baseUrl/api/cargos") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = "Erro ao listar cargos: ${e.message}")
    }

    suspend fun createCargo(body: UpsertCargoRequestBody): ApiResponse<CargoApi> = try {
        client.post("$baseUrl/api/cargos") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = "Erro ao criar cargo: ${e.message}")
    }

    suspend fun updateCargo(id: String, body: UpsertCargoRequestBody): ApiResponse<CargoApi> = try {
        client.put("$baseUrl/api/cargos/$id") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = "Erro ao atualizar cargo: ${e.message}")
    }

    suspend fun deleteCargo(id: String): ApiResponse<Map<String, String>> = try {
        client.delete("$baseUrl/api/cargos/$id") {
            addAuthHeader()
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = "Erro ao excluir cargo: ${e.message}")
    }

    suspend fun createUser(
        nome: String,
        email: String,
        senha: String,
        perfil: String,
        cargoId: String? = null,
        recebeGorjeta: Boolean? = null,
        acessoEstoque: Boolean? = null,
        modulosPermitidos: Map<String, Boolean>? = null,
        estoqueZonasPermitidas: List<String>? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Creating user: $nome, $email, $perfil")
            val response = client.post("$baseUrl/api/usuarios") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(
                    CreateUserRequestBody(
                        nome = nome,
                        email = email,
                        senha = senha,
                        perfil = perfil,
                        cargoId = cargoId,
                        recebeGorjeta = recebeGorjeta,
                        acessoEstoque = acessoEstoque,
                        modulosPermitidos = modulosPermitidos,
                        estoqueZonasPermitidas = estoqueZonasPermitidas
                    )
                )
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
    
    suspend fun updateUser(
        id: String,
        nome: String,
        email: String,
        perfil: String,
        ativo: Boolean,
        cargoId: String? = null,
        recebeGorjeta: Boolean? = null,
        acessoEstoque: Boolean? = null,
        modulosPermitidos: Map<String, Boolean>? = null,
        estoqueZonasPermitidas: List<String>? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Updating user: $id, nome=$nome, email=$email, perfil=$perfil, ativo=$ativo")
            val requestBody = UpdateUserRequestBody(
                nome = nome,
                email = email,
                perfil = perfil,
                ativo = ativo,
                cargoId = cargoId,
                recebeGorjeta = recebeGorjeta,
                acessoEstoque = acessoEstoque,
                modulosPermitidos = modulosPermitidos,
                estoqueZonasPermitidas = estoqueZonasPermitidas
            )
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

    suspend fun updateTableStatus(tableId: String, status: String): ApiResponse<Map<String, String>> {
        return try {
            client.patch("$baseUrl/api/mesas/$tableId/status") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("status" to status))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = "Erro ao atualizar status da mesa: ${e.message}")
        }
    }

    suspend fun freeTableWithPending(tableId: String, motivo: String): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/mesas/$tableId/liberar-com-pendencia") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(LiberarComPendenciaBody(motivo = motivo))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = "Erro ao liberar mesa com pendência: ${e.message}")
        }
    }

    // ==================== PRODUCT VARIATIONS ENDPOINTS ====================

    suspend fun getProductVariations(productId: String): ApiResponse<List<VariacaoApi>> {
        return try {
            client.get("$baseUrl/api/produtos/$productId/variacoes") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun createVariation(
        productId: String,
        nomeVariacao: String,
        tipo: String,
        obrigatorio: Boolean,
        ordemExibicao: Int = 0
    ): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/produtos/$productId/variacoes") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(CreateVariacaoBody(nomeVariacao, tipo, obrigatorio, ordemExibicao))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = "Erro ao criar variação: ${e.message}")
        }
    }

    suspend fun deleteVariation(variationId: String): ApiResponse<Map<String, String>> {
        return try {
            client.delete("$baseUrl/api/variacoes/$variationId") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = "Erro ao excluir variação: ${e.message}")
        }
    }

    suspend fun createVariationOption(
        variationId: String,
        nomeOpcao: String,
        precoAdicional: Double,
        descricao: String? = null,
        ordemExibicao: Int = 0
    ): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/variacoes/$variationId/opcoes") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(CreateOpcaoVariacaoBody(nomeOpcao, descricao, precoAdicional, ordemExibicao, true))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = "Erro ao criar opção: ${e.message}")
        }
    }

    suspend fun deleteVariationOption(optionId: String): ApiResponse<Map<String, String>> {
        return try {
            client.delete("$baseUrl/api/opcoes/$optionId") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = "Erro ao excluir opção: ${e.message}")
        }
    }
    
    // ==================== ADMIN - PRODUCTS ENDPOINTS ====================
    
    suspend fun createProduct(
        nome: String, descricao: String, preco: Double, categoriaId: String,
        imagemUrl: String, tempoPreparo: Int, destaque: Boolean,
        codigoBarras: String? = null,
        atalhoCaixa: Boolean = false,
        corBotaoCaixa: String? = null,
        ordemCaixa: Int = 0,
        enviarCozinha: Boolean = true,
        precoPromocional: Double? = null,
        ingredientes: String? = null,
        ingredientesRemoviveis: List<String> = emptyList(),
        alergenos: List<String> = emptyList(),
        tagsDieta: List<String> = emptyList(),
        calorias: Int? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Creating product: $nome")
            val requestBody = CreateProductRequestBody(
                nome = nome,
                descricao = descricao,
                preco = preco,
                precoPromocional = precoPromocional,
                categoriaId = categoriaId,
                imagemUrl = imagemUrl,
                tempoPreparoEstimado = tempoPreparo,
                destaque = destaque,
                codigoBarras = codigoBarras?.trim()?.takeIf { it.isNotEmpty() },
                atalhoCaixa = atalhoCaixa,
                corBotaoCaixa = corBotaoCaixa?.trim()?.takeIf { it.isNotEmpty() },
                ordemCaixa = ordemCaixa,
                enviarCozinha = enviarCozinha,
                ingredientes = ingredientes?.trim()?.takeIf { it.isNotEmpty() },
                ingredientesRemoviveis = ingredientesRemoviveis,
                alergenos = alergenos,
                tagsDieta = tagsDieta,
                calorias = calorias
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
        imagemUrl: String, tempoPreparo: Int, disponivel: Boolean, ativo: Boolean, destaque: Boolean,
        codigoBarras: String? = null,
        atalhoCaixa: Boolean = false,
        corBotaoCaixa: String? = null,
        ordemCaixa: Int = 0,
        enviarCozinha: Boolean = true,
        precoPromocional: Double? = null,
        ingredientes: String? = null,
        ingredientesRemoviveis: List<String> = emptyList(),
        alergenos: List<String> = emptyList(),
        tagsDieta: List<String> = emptyList(),
        calorias: Int? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            Timber.d("Updating product: $id")
            val requestBody = UpdateProductRequestBody(
                nome = nome,
                descricao = descricao,
                preco = preco,
                precoPromocional = precoPromocional,
                categoriaId = categoriaId,
                imagemUrl = imagemUrl,
                tempoPreparoEstimado = tempoPreparo,
                disponivel = disponivel,
                ativo = ativo,
                destaque = destaque,
                codigoBarras = codigoBarras?.trim()?.takeIf { it.isNotEmpty() },
                atalhoCaixa = atalhoCaixa,
                corBotaoCaixa = corBotaoCaixa?.trim()?.takeIf { it.isNotEmpty() },
                ordemCaixa = ordemCaixa,
                enviarCozinha = enviarCozinha,
                ingredientes = ingredientes?.trim()?.takeIf { it.isNotEmpty() },
                ingredientesRemoviveis = ingredientesRemoviveis,
                alergenos = alergenos,
                tagsDieta = tagsDieta,
                calorias = calorias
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

    suspend fun patchProductTillShortcut(
        id: String,
        atalhoCaixa: Boolean? = null,
        corBotaoCaixa: String? = null,
        ordemCaixa: Int? = null,
        enviarCozinha: Boolean? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            val response = client.patch("$baseUrl/api/produtos/$id/caixa-atalho") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(
                    PatchProductTillShortcutBody(
                        atalhoCaixa = atalhoCaixa,
                        corBotaoCaixa = corBotaoCaixa,
                        ordemCaixa = ordemCaixa,
                        enviarCozinha = enviarCozinha
                    )
                )
            }
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout updating quick till shortcut")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error updating quick till shortcut")
            ApiResponse(success = false, error = "Erro ao atualizar atalho: ${e.message}")
        }
    }

    suspend fun getProductByBarcode(barcode: String): ApiResponse<ProdutoApi> {
        return try {
            val encoded = barcode.trim().encodeURLPathPart()
            client.get("$baseUrl/api/produtos/codigo-barras/$encoded") {
                addAuthHeader()
            }.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout looking up barcode")
            ApiResponse(success = false, error = "Tempo esgotado. Servidor não respondeu.")
        } catch (e: Exception) {
            Timber.e(e, "Error looking up barcode")
            ApiResponse(success = false, error = "Erro ao buscar código de barras: ${e.message}")
        }
    }
    
    suspend fun uploadProductImage(
        bytes: ByteArray,
        contentType: String = "image/webp",
        previousImageUrl: String? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            val base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            val response = client.post("$baseUrl/api/produtos/upload-imagem") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(
                    UploadProductImageRequestBody(
                        imageBase64 = base64,
                        contentType = contentType,
                        previousImageUrl = previousImageUrl?.takeIf { it.isNotBlank() }
                    )
                )
            }
            response.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout uploading product image")
            ApiResponse(success = false, error = "Tempo esgotado ao enviar imagem.")
        } catch (e: Exception) {
            Timber.e(e, "Error uploading product image")
            ApiResponse(success = false, error = "Erro ao enviar imagem: ${e.message}")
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
        statusPagamento: String? = null,
        apenasHoje: Boolean = false
    ): ApiResponse<List<CashierOrderApi>> {
        return try {
            client.get("$baseUrl/api/caixa/pedidos") {
                addAuthHeader()
                if (statusPagamento != null || apenasHoje) {
                    url {
                        if (statusPagamento != null) {
                            parameters.append("status_pagamento", statusPagamento)
                        }
                        if (apenasHoje) {
                            parameters.append("apenas_hoje", "true")
                        }
                    }
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun getCashierConfig(): ApiResponse<CashierConfigApi> {
        return try {
            client.get("$baseUrl/api/caixa/config") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun registerPayment(
        orderId: String,
        formaPagamento: String,
        valorPago: Double? = null,
        gorjetaIncluida: Double = 0.0,
        nomePagador: String? = null,
        observacao: String? = null,
        fidelidadeClienteId: String? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/caixa/pedidos/$orderId/pagamento") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(
                    RegisterPaymentRequestBody(
                        formaPagamento = formaPagamento,
                        valorPago = valorPago,
                        gorjetaIncluida = gorjetaIncluida,
                        nomePagador = nomePagador,
                        observacao = observacao,
                        fidelidadeClienteId = fidelidadeClienteId
                    )
                )
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun applyDiscount(
        orderId: String,
        descontoPercentual: Double? = null,
        descontoValor: Double? = null,
        motivo: String? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            client.patch("$baseUrl/api/caixa/pedidos/$orderId/desconto") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(
                    ApplyDiscountRequestBody(
                        descontoPercentual = descontoPercentual,
                        descontoValor = descontoValor,
                        motivo = motivo
                    )
                )
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== TIPS POOL (GORJETAS) ENDPOINTS ====================

    suspend fun getTipsOverview(): ApiResponse<GorjetasOverviewApi> {
        return try {
            client.get("$baseUrl/api/gorjetas") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun distributeTips(dataReferencia: String? = null): ApiResponse<GorjetaPoolApi> {
        return try {
            client.post("$baseUrl/api/gorjetas/distribuir") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(DistribuirGorjetasBody(dataReferencia))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== FEEDBACK ENDPOINTS ====================

    suspend fun submitFeedback(
        orderId: String,
        nota: Int,
        comentario: String? = null,
        clienteNome: String? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/pedidos/$orderId/feedback") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(SubmitFeedbackBody(nota = nota, comentario = comentario, clienteNome = clienteNome))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun getFeedbackSummary(): ApiResponse<FeedbackSummaryApi> {
        return try {
            client.get("$baseUrl/api/feedback") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== EXPEDIENTE (BUSINESS DAY) ENDPOINTS ====================

    suspend fun getCurrentExpediente(): ApiResponse<ExpedienteAtualApi> {
        return try {
            client.get("$baseUrl/api/expediente/atual") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun closeExpediente(
        observacao: String? = null,
        confirmarComPendencias: Boolean = false
    ): ApiResponse<ExpedienteHistoricoApi> {
        return try {
            client.post("$baseUrl/api/expediente/encerrar") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(
                    EncerrarExpedienteBody(
                        observacao = observacao,
                        confirmarComPendencias = confirmarComPendencias
                    )
                )
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== KIOSK SECURITY ENDPOINTS ====================

    suspend fun createSecurityAlert(
        mesaNumero: Int? = null,
        tabletId: String? = null,
        tipo: String = "tentativa_sair_app",
        nivel: String = "atencao",
        descricao: String? = null,
        tentativasAcumuladas: Int = 1
    ): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/seguranca/alertas") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(
                    CriarAlertaSegurancaBody(
                        mesaNumero = mesaNumero,
                        tabletId = tabletId,
                        tipo = tipo,
                        nivel = nivel,
                        descricao = descricao,
                        tentativasAcumuladas = tentativasAcumuladas
                    )
                )
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun getSecurityAlerts(apenasNaoVistos: Boolean = false): ApiResponse<AlertasResumoApi> {
        return try {
            client.get("$baseUrl/api/seguranca/alertas") {
                addAuthHeader()
                if (apenasNaoVistos) {
                    url { parameters.append("apenas_nao_vistos", "true") }
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun acknowledgeSecurityAlert(
        id: String,
        acaoTomada: String? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            client.patch("$baseUrl/api/seguranca/alertas/$id/visto") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(MarcarAlertaVistoBody(acaoTomada = acaoTomada))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun validateKioskExit(
        pin: String? = null,
        email: String? = null,
        senha: String? = null,
        mesaNumero: Int? = null,
        tabletId: String? = null
    ): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/seguranca/kiosk/validar-saida") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(
                    ValidarSaidaKioskBody(
                        pin = pin,
                        email = email,
                        senha = senha,
                        mesaNumero = mesaNumero,
                        tabletId = tabletId
                    )
                )
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun getKioskConfig(): ApiResponse<KioskConfigApi> {
        return try {
            client.get("$baseUrl/api/seguranca/kiosk/config") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateKioskPin(novoPin: String): ApiResponse<Map<String, String>> {
        return try {
            client.put("$baseUrl/api/seguranca/kiosk/pin") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(AtualizarPinKioskBody(novoPin = novoPin))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== TRANSACTIONS HISTORY ENDPOINT ====================

    suspend fun getTransactions(
        periodo: String = "hoje",
        forma: String? = null,
        busca: String? = null
    ): ApiResponse<TransacoesResumoApi> {
        return try {
            client.get("$baseUrl/api/caixa/transacoes") {
                addAuthHeader()
                url {
                    parameters.append("periodo", periodo)
                    if (!forma.isNullOrBlank()) {
                        parameters.append("forma", forma)
                    }
                    if (!busca.isNullOrBlank()) {
                        parameters.append("busca", busca)
                    }
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== TIPS MANAGEMENT ENDPOINTS ====================

    suspend fun getTipsReport(periodo: String = "hoje"): ApiResponse<GorjetasRelatorioApi> {
        return try {
            client.get("$baseUrl/api/gorjetas/relatorio") {
                addAuthHeader()
                url { parameters.append("periodo", periodo) }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun distributeTipsCustom(
        dataReferencia: String,
        participantes: List<RateioItemBody>
    ): ApiResponse<GorjetaPoolApi> {
        return try {
            client.post("$baseUrl/api/gorjetas/distribuir") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(DistribuirGorjetasCustomBody(dataReferencia = dataReferencia, participantes = participantes))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateDefaultTipPercent(percent: Int): ApiResponse<Map<String, String>> {
        return try {
            client.put("$baseUrl/api/gorjetas/config") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(AtualizarGorjetaConfigBody(gorjetaPadraoSugerida = percent))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateTipParticipants(usuarioIds: List<String>): ApiResponse<Map<String, String>> {
        return try {
            client.put("$baseUrl/api/gorjetas/participantes") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(AtualizarParticipantesGorjetaBody(usuarioIds = usuarioIds))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== RESERVATIONS ENDPOINTS ====================

    suspend fun getReservations(
        filtro: String = "hoje",
        status: String? = null,
        busca: String? = null
    ): ApiResponse<List<ReservaApi>> {
        return try {
            client.get("$baseUrl/api/reservas") {
                addAuthHeader()
                url {
                    parameters.append("filtro", filtro)
                    if (!status.isNullOrBlank()) parameters.append("status", status)
                    if (!busca.isNullOrBlank()) parameters.append("busca", busca)
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun createReservation(body: CriarReservaBody): ApiResponse<ReservaApi> {
        return try {
            client.post("$baseUrl/api/reservas") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateReservation(id: String, body: CriarReservaBody): ApiResponse<ReservaApi> {
        return try {
            client.put("$baseUrl/api/reservas/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateReservationStatus(
        id: String,
        status: String,
        mesaId: String? = null,
        motivo: String? = null
    ): ApiResponse<ReservaApi> {
        return try {
            client.patch("$baseUrl/api/reservas/$id/status") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(AtualizarStatusReservaBody(status = status, mesaId = mesaId, motivo = motivo))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== DELIVERY & COURIERS ENDPOINTS ====================

    suspend fun getCouriers(): ApiResponse<List<EntregadorApi>> {
        return try {
            client.get("$baseUrl/api/entregadores") { addAuthHeader() }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun createCourier(body: SalvarEntregadorBody): ApiResponse<EntregadorApi> {
        return try {
            client.post("$baseUrl/api/entregadores") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateCourier(id: String, body: SalvarEntregadorBody): ApiResponse<EntregadorApi> {
        return try {
            client.put("$baseUrl/api/entregadores/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun toggleCourierAvailability(id: String, disponivel: Boolean): ApiResponse<Map<String, String>> {
        return try {
            client.patch("$baseUrl/api/entregadores/$id/disponibilidade") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("disponivel" to disponivel))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun searchDeliveryCustomers(query: String): ApiResponse<List<ClienteDeliveryApi>> {
        return try {
            client.get("$baseUrl/api/delivery/clientes/buscar") {
                addAuthHeader()
                url { parameters.append("q", query) }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun getDeliveryRoutes(filtro: String = "ativas"): ApiResponse<List<DeliveryRotaApi>> {
        return try {
            client.get("$baseUrl/api/delivery/rotas") {
                addAuthHeader()
                url { parameters.append("filtro", filtro) }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun createDeliveryOrder(body: CriarDeliveryPedidoBody): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/delivery/pedidos") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun dispatchDeliveryRoute(rotaId: String, entregadorId: String?): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/delivery/rotas/$rotaId/despachar") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(DespacharEntregaBody(entregadorId = entregadorId))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun dispatchDeliveryBatch(rotaIds: List<String>, entregadorId: String): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/delivery/rotas/despachar-lote") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(DespacharLoteBody(rotaIds = rotaIds, entregadorId = entregadorId))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun getCourierDashboard(entregadorId: String? = null): ApiResponse<CourierDashboardApi> {
        return try {
            client.get("$baseUrl/api/delivery/entregador/painel") {
                addAuthHeader()
                if (!entregadorId.isNullOrBlank()) {
                    parameter("entregadorId", entregadorId)
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun toggleMyCourierAvailability(disponivel: Boolean, entregadorId: String? = null): ApiResponse<Map<String, String>> {
        return try {
            client.patch("$baseUrl/api/delivery/entregador/disponibilidade") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                if (!entregadorId.isNullOrBlank()) {
                    parameter("entregadorId", entregadorId)
                }
                setBody(mapOf("disponivel" to disponivel))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun pickupDeliveryRoute(rotaId: String, entregadorId: String? = null): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/delivery/entregador/rotas/$rotaId/retirar") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                if (!entregadorId.isNullOrBlank()) {
                    parameter("entregadorId", entregadorId)
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun markCourierArrivedDetailed(
        rotaId: String,
        entregadorId: String? = null,
        idempotencyKey: String? = null,
        occurredAt: String? = null
    ): CourierActionCallResult {
        return postCourierOfflineAction(
            path = "/api/delivery/entregador/rotas/$rotaId/cheguei",
            entregadorId = entregadorId,
            idempotencyKey = idempotencyKey,
            occurredAt = occurredAt
        )
    }

    suspend fun markCourierDeliveredDetailed(
        rotaId: String,
        entregadorId: String? = null,
        idempotencyKey: String? = null,
        occurredAt: String? = null
    ): CourierActionCallResult {
        return postCourierOfflineAction(
            path = "/api/delivery/entregador/rotas/$rotaId/entregar",
            entregadorId = entregadorId,
            idempotencyKey = idempotencyKey,
            occurredAt = occurredAt
        )
    }

    private suspend fun postCourierOfflineAction(
        path: String,
        entregadorId: String?,
        idempotencyKey: String?,
        occurredAt: String?
    ): CourierActionCallResult {
        return try {
            val httpResponse = client.post("$baseUrl$path") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                if (!entregadorId.isNullOrBlank()) {
                    parameter("entregadorId", entregadorId)
                }
                if (!idempotencyKey.isNullOrBlank()) {
                    header("X-Idempotency-Key", idempotencyKey)
                }
                setBody(CourierOfflineActionBody(idempotencyKey = idempotencyKey, occurredAt = occurredAt))
            }
            val code = httpResponse.status.value
            if (code >= 502) {
                return CourierActionCallResult(
                    response = ApiResponse(success = false, error = "HTTP $code"),
                    isTransientNetworkError = true,
                    httpStatus = code
                )
            }
            val parsed: ApiResponse<Map<String, String>> = httpResponse.body()
            CourierActionCallResult(
                response = parsed,
                isTransientNetworkError = false,
                httpStatus = code
            )
        } catch (e: SerializationException) {
            CourierActionCallResult(
                response = ApiResponse(success = false, error = e.message),
                isTransientNetworkError = false
            )
        } catch (e: IOException) {
            CourierActionCallResult(
                response = ApiResponse(success = false, error = e.message),
                isTransientNetworkError = true
            )
        } catch (e: Exception) {
            CourierActionCallResult(
                response = ApiResponse(success = false, error = e.message),
                isTransientNetworkError = true
            )
        }
    }

    suspend fun markCourierArrived(rotaId: String, entregadorId: String? = null): ApiResponse<Map<String, String>> {
        return markCourierArrivedDetailed(rotaId = rotaId, entregadorId = entregadorId).response
    }

    suspend fun markCourierDelivered(rotaId: String, entregadorId: String? = null): ApiResponse<Map<String, String>> {
        return markCourierDeliveredDetailed(rotaId = rotaId, entregadorId = entregadorId).response
    }

    suspend fun completeDeliveryRoute(
        rotaId: String,
        confirmarPagamento: Boolean,
        formaPagamentoReal: String?,
        gorjetaIncluida: Double = 0.0
    ): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/delivery/rotas/$rotaId/concluir") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(
                    ConcluirEntregaBody(
                        confirmarPagamento = confirmarPagamento,
                        formaPagamentoReal = formaPagamentoReal,
                        gorjetaIncluida = gorjetaIncluida
                    )
                )
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun cancelDeliveryRoute(rotaId: String, motivo: String = "Cancelado no delivery"): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/delivery/rotas/$rotaId/cancelar") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(mapOf("motivo" to motivo))
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== STORE SETTINGS (REGION / LOCALE / CURRENCY) ====================

    suspend fun getStoreSettings(): ApiResponse<StoreSettingsApi> {
        return try {
            client.get("$baseUrl/api/configuracoes") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateStoreSettings(body: UpdateStoreSettingsBody): ApiResponse<StoreSettingsApi> {
        return try {
            client.put("$baseUrl/api/configuracoes") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun uploadKioskMedia(
        imageBytes: ByteArray,
        contentType: String = "image/webp",
        previousImageUrl: String? = null
    ): ApiResponse<UploadKioskMediaApi> {
        return try {
            val base64 = android.util.Base64.encodeToString(imageBytes, android.util.Base64.NO_WRAP)
            client.post("$baseUrl/api/configuracoes/kiosk-midia") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(
                    UploadKioskMediaBody(
                        imageBase64 = base64,
                        contentType = contentType,
                        previousImageUrl = previousImageUrl?.takeIf { it.isNotBlank() }
                    )
                )
            }.body()
        } catch (e: HttpRequestTimeoutException) {
            Timber.e(e, "Timeout uploading kiosk media")
            ApiResponse(success = false, error = "Tempo esgotado ao enviar imagem do quiosque.")
        } catch (e: Exception) {
            Timber.e(e, "Error uploading kiosk media")
            ApiResponse(success = false, error = "Erro ao enviar mídia: ${e.message}")
        }
    }

    // ==================== REPORTS ENDPOINTS ====================

    suspend fun getFinancialDashboard(): ApiResponse<AdminFinancialDashboardApi> {
        return try {
            client.get("$baseUrl/api/relatorios/dashboard") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun getCompleteReport(
        periodo: String = "hoje",
        dataInicio: String? = null,
        dataFim: String? = null
    ): ApiResponse<RelatorioCompletoApi> {
        return try {
            client.get("$baseUrl/api/relatorios/completo") {
                addAuthHeader()
                url {
                    parameters.append("periodo", periodo)
                    if (!dataInicio.isNullOrBlank()) parameters.append("dataInicio", dataInicio)
                    if (!dataFim.isNullOrBlank()) parameters.append("dataFim", dataFim)
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun downloadReportCsv(
        periodo: String = "hoje",
        dataInicio: String? = null,
        dataFim: String? = null,
        lang: String = "pt"
    ): ApiResponse<String> {
        return try {
            val response = client.get("$baseUrl/api/relatorios/export-csv") {
                addAuthHeader()
                url {
                    parameters.append("periodo", periodo)
                    parameters.append("lang", lang)
                    if (!dataInicio.isNullOrBlank()) parameters.append("dataInicio", dataInicio)
                    if (!dataFim.isNullOrBlank()) parameters.append("dataFim", dataFim)
                }
            }
            if (response.status.value in 200..299) {
                ApiResponse(success = true, data = response.body<String>())
            } else {
                ApiResponse(success = false, error = "Erro HTTP ${response.status.value}")
            }
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== LOYALTY ENDPOINTS ====================

    suspend fun getLoyaltyConfig(): ApiResponse<ConfigFidelidadeApi> {
        return try {
            client.get("$baseUrl/api/fidelidade/config") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateLoyaltyConfig(body: UpdateConfigFidelidadeBody): ApiResponse<ConfigFidelidadeApi> {
        return try {
            client.put("$baseUrl/api/fidelidade/config") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun getLoyaltySummary(): ApiResponse<FidelidadeResumoAdminApi> {
        return try {
            client.get("$baseUrl/api/fidelidade/resumo") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun searchLoyaltyCustomers(query: String = ""): ApiResponse<List<ClienteFidelidadeApi>> {
        return try {
            client.get("$baseUrl/api/fidelidade/clientes/buscar") {
                addAuthHeader()
                if (query.isNotBlank()) {
                    url {
                        parameters.append("q", query.trim())
                    }
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun createLoyaltyCustomer(body: CriarClienteFidelidadeBody): ApiResponse<ClienteFidelidadeApi> {
        return try {
            client.post("$baseUrl/api/fidelidade/clientes") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun adjustLoyaltyPoints(clientId: String, body: AjustarPontosBody): ApiResponse<ClienteFidelidadeApi> {
        return try {
            client.post("$baseUrl/api/fidelidade/clientes/$clientId/ajustar") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun redeemLoyaltyReward(body: ResgatarFidelidadeBody): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/fidelidade/resgatar") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun consultLoyaltyBalance(codigo: String): ApiResponse<ConsultaFidelidadeClienteApi> {
        return try {
            client.get("$baseUrl/api/fidelidade/consultar") {
                addAuthHeader()
                url {
                    parameters.append("codigo", codigo.trim())
                }
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== SUPER-ADMIN MULTI-TENANT ENDPOINTS ====================

    suspend fun getSuperAdminOverview(): ApiResponse<SuperAdminOverviewApi> {
        return try {
            client.get("$baseUrl/api/superadmin/overview") {
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun createOrganization(body: CreateOrganizacaoBody): ApiResponse<OrganizacaoApi> {
        return try {
            client.post("$baseUrl/api/superadmin/organizacoes") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateOrganization(id: String, body: UpdateOrganizacaoBody): ApiResponse<OrganizacaoApi> {
        return try {
            client.put("$baseUrl/api/superadmin/organizacoes/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun createStore(body: CreateLojaBody): ApiResponse<SuperAdminLojaApi> {
        return try {
            client.post("$baseUrl/api/superadmin/lojas") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun updateStore(id: String, body: UpdateLojaBody): ApiResponse<SuperAdminLojaApi> {
        return try {
            client.put("$baseUrl/api/superadmin/lojas/$id") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun resetStoreAdminPassword(lojaId: String, body: ResetAdminPasswordBody): ApiResponse<Map<String, String>> {
        return try {
            client.post("$baseUrl/api/superadmin/lojas/$lojaId/reset-admin-senha") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun upsertOrganizationOwner(orgId: String, body: UpsertOrgOwnerBody): ApiResponse<OrganizacaoApi> {
        return try {
            client.post("$baseUrl/api/superadmin/organizacoes/$orgId/dono") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
                setBody(body)
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    // ==================== NETWORK OWNER (ADMIN_REDE) ENDPOINTS ====================

    suspend fun getNetworkOverview(
        periodo: String = "hoje",
        dataInicio: String? = null,
        dataFim: String? = null
    ): ApiResponse<NetworkOverviewApi> {
        return try {
            client.get("$baseUrl/api/rede/overview") {
                parameter("periodo", periodo)
                if (!dataInicio.isNullOrBlank()) parameter("dataInicio", dataInicio)
                if (!dataFim.isNullOrBlank()) parameter("dataFim", dataFim)
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message)
        }
    }

    suspend fun selectNetworkBranch(lojaId: String): LoginResponse {
        return try {
            client.post("$baseUrl/api/rede/selecionar-loja/$lojaId") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            LoginResponse(success = false, message = e.message)
        }
    }

    suspend fun returnToNetwork(): LoginResponse {
        return try {
            client.post("$baseUrl/api/rede/voltar-rede") {
                contentType(ContentType.Application.Json)
                addAuthHeader()
            }.body()
        } catch (e: Exception) {
            LoginResponse(success = false, message = e.message)
        }
    }

    // ==================== STOCK MANAGEMENT & AI VISION ====================

    suspend fun getStockDashboard(): ApiResponse<StockDashboardApi> = try {
        client.get("$baseUrl/api/estoque/painel") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun getStockAudit(): ApiResponse<List<StockAuditEntryApi>> = try {
        client.get("$baseUrl/api/estoque/auditoria") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun seedStarterStockZones(): ApiResponse<Map<String, Int>> = try {
        client.post("$baseUrl/api/estoque/zonas/iniciais") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun getStockZones(): ApiResponse<List<StockZoneApi>> = try {
        client.get("$baseUrl/api/estoque/zonas") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun createStockZone(body: UpsertStockZoneBody): ApiResponse<StockZoneApi> = try {
        client.post("$baseUrl/api/estoque/zonas") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun updateStockZone(id: String, body: UpsertStockZoneBody): ApiResponse<Map<String, String>> = try {
        client.put("$baseUrl/api/estoque/zonas/$id") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun deleteStockZone(id: String): ApiResponse<Map<String, String>> = try {
        client.delete("$baseUrl/api/estoque/zonas/$id") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun getStockSuppliers(): ApiResponse<List<StockSupplierApi>> = try {
        client.get("$baseUrl/api/estoque/fornecedores") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun createStockSupplier(body: UpsertStockSupplierBody): ApiResponse<StockSupplierApi> = try {
        client.post("$baseUrl/api/estoque/fornecedores") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun updateStockSupplier(id: String, body: UpsertStockSupplierBody): ApiResponse<Map<String, String>> = try {
        client.put("$baseUrl/api/estoque/fornecedores/$id") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun deleteStockSupplier(id: String): ApiResponse<Map<String, String>> = try {
        client.delete("$baseUrl/api/estoque/fornecedores/$id") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun getStockProducts(zoneId: String? = null): ApiResponse<List<StockProductApi>> = try {
        val q = if (zoneId != null) "?zonaId=$zoneId" else ""
        client.get("$baseUrl/api/estoque/produtos$q") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun createStockProduct(body: UpsertStockProductBody): ApiResponse<Map<String, String>> = try {
        client.post("$baseUrl/api/estoque/produtos") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun updateStockProduct(id: String, body: UpsertStockProductBody): ApiResponse<Map<String, String>> = try {
        client.put("$baseUrl/api/estoque/produtos/$id") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun deleteStockProduct(id: String): ApiResponse<Map<String, String>> = try {
        client.delete("$baseUrl/api/estoque/produtos/$id") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun getStockTeam(): ApiResponse<List<StockTeamMemberApi>> = try {
        client.get("$baseUrl/api/estoque/equipe") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun toggleStockTeamAccess(
        userId: String,
        acessoEstoque: Boolean,
        estoqueZonasPermitidas: List<String>? = null
    ): ApiResponse<Map<String, String>> = try {
        client.patch("$baseUrl/api/estoque/equipe/$userId") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(ToggleStockTeamBody(acessoEstoque = acessoEstoque, estoqueZonasPermitidas = estoqueZonasPermitidas))
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun getStockCurrentSession(zoneId: String): ApiResponse<StockSessionDetailApi> = try {
        client.get("$baseUrl/api/estoque/zonas/$zoneId/sessao-atual") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun startManualStockSession(zoneId: String): ApiResponse<StockSessionDetailApi> = try {
        client.post("$baseUrl/api/estoque/sessoes/manual") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(StartManualStockSessionBody(zoneId = zoneId))
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun analyzeShelfPhotos(body: AnalyzeShelfBody): ApiResponse<StockSessionDetailApi> = try {
        client.post("$baseUrl/api/estoque/analisar-prateleira") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun patchStockSession(sessionId: String, body: PatchStockSessionBody): ApiResponse<Map<String, String>> = try {
        client.patch("$baseUrl/api/estoque/sessoes/$sessionId") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun getPurchaseOrders(): ApiResponse<List<PurchaseOrderApi>> = try {
        client.get("$baseUrl/api/estoque/pedidos-compra") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun generatePurchaseOrders(source: String = "today_sessions"): ApiResponse<GeneratePoResponseApi> = try {
        client.post("$baseUrl/api/estoque/pedidos-compra/gerar") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(GeneratePoBody(source = source))
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun updatePurchaseOrderStatus(id: String, status: String): ApiResponse<Map<String, String>> = try {
        client.patch("$baseUrl/api/estoque/pedidos-compra/$id/status") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(UpdatePoStatusBody(status = status))
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun deletePurchaseOrder(id: String): ApiResponse<Map<String, String>> = try {
        client.delete("$baseUrl/api/estoque/pedidos-compra/$id") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun getStockDeliveries(): ApiResponse<List<DeliveryApi>> = try {
        client.get("$baseUrl/api/estoque/recebimentos") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun createStockDelivery(body: CreateDeliveryBody): ApiResponse<Map<String, String>> = try {
        client.post("$baseUrl/api/estoque/recebimentos") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun analyzeInvoicePhotos(body: AnalyzeInvoiceBody): ApiResponse<AnalyzeInvoiceResponseApi> = try {
        client.post("$baseUrl/api/estoque/recebimentos/analisar-nota") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun getStockExpiryBatches(): ApiResponse<List<ExpiryBatchApi>> = try {
        client.get("$baseUrl/api/estoque/validades") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun updateStockBatchStatus(itemId: String, statusLote: String): ApiResponse<Map<String, String>> = try {
        client.patch("$baseUrl/api/estoque/validades/$itemId") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(UpdateBatchStatusBody(statusLote = statusLote))
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    // ==================== HOSPITALITY & CATERING B2B ====================

    suspend fun getHospitalityDashboard(): ApiResponse<HospitalityDashboardApi> = try {
        client.get("$baseUrl/api/hospitality/dashboard") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun getHospitalityKitchenPrep(): ApiResponse<List<HospitalityEventApi>> = try {
        client.get("$baseUrl/api/hospitality/kitchen-prep") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun updateHospitalityConfig(body: UpdateHospitalityConfigBody): ApiResponse<HospitalityConfigApi> = try {
        client.put("$baseUrl/api/hospitality/config") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun createHospitalityPackage(body: UpsertHospitalityPackageBody): ApiResponse<HospitalityPackageApi> = try {
        client.post("$baseUrl/api/hospitality/packages") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun updateHospitalityPackage(id: String, body: UpsertHospitalityPackageBody): ApiResponse<HospitalityPackageApi> = try {
        client.put("$baseUrl/api/hospitality/packages/$id") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun deleteHospitalityPackage(id: String): ApiResponse<Map<String, String>> = try {
        client.delete("$baseUrl/api/hospitality/packages/$id") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun createHospitalityClient(body: UpsertHospitalityClientBody): ApiResponse<HospitalityClientApi> = try {
        client.post("$baseUrl/api/hospitality/clients") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun deleteHospitalityClient(id: String): ApiResponse<Map<String, String>> = try {
        client.delete("$baseUrl/api/hospitality/clients/$id") { addAuthHeader() }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun createHospitalityEvent(body: CreateInternalHospitalityEventBody): ApiResponse<HospitalityEventApi> = try {
        client.post("$baseUrl/api/hospitality/events") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun updateHospitalityQuote(id: String, body: UpdateHospitalityQuoteBody): ApiResponse<HospitalityEventApi> = try {
        client.put("$baseUrl/api/hospitality/events/$id/quote") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun updateHospitalityStatus(id: String, body: UpdateHospitalityStatusBody): ApiResponse<HospitalityEventApi> = try {
        client.patch("$baseUrl/api/hospitality/events/$id/status") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun updateHospitalityBilling(id: String, body: UpdateHospitalityBillingBody): ApiResponse<HospitalityEventApi> = try {
        client.patch("$baseUrl/api/hospitality/events/$id/billing") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(body)
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }

    suspend fun postHospitalityMessage(id: String, mensagem: String, canal: String = "internal_prep"): ApiResponse<HospitalityMessageApi> = try {
        client.post("$baseUrl/api/hospitality/events/$id/messages") {
            contentType(ContentType.Application.Json)
            addAuthHeader()
            setBody(HospitalityMessageBody(mensagem = mensagem, canal = canal))
        }.body()
    } catch (e: Exception) {
        ApiResponse(success = false, error = e.message)
    }
}

@Serializable
data class UploadKioskMediaBody(
    val imageBase64: String,
    val contentType: String = "image/webp",
    val previousImageUrl: String? = null
)

@Serializable
data class UploadKioskMediaApi(
    val imageUrl: String
)

@Serializable
data class StoreSettingsApi(
    val nomeEstabelecimento: String = "MesaDigital Pro",
    val mensagemRodapeTicket: String = "Obrigado pela preferencia!",
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val fusoHorario: String = "America/Sao_Paulo",
    val metodosPagamento: List<String> = listOf("pix", "dinheiro", "credito", "debito", "voucher"),
    val gorjetaPadraoSugerida: Int = 10,
    val permiteDescontoMaximoPercentual: Double = 20.0,
    val modoOperacao: String = "mesa_pos_pago",
    val totemPermitirPagarNoCaixa: Boolean = true,
    val totemUsarMesasEatIn: Boolean = true,
    val totemTerminalProvedor: String = "demo_contactless",
    val totemTerminalId: String = "",
    val totemOrientacao: String = "horizontal",
    val totemLogoUrl: String = "",
    val totemCorDestaque: String = "#EA580C",
    val totemCorBotaoPrincipal: String = "#15803D",
    val totemTituloEspera: String = "",
    val totemSubtituloEspera: String = "",
    val totemImagensEspera: List<String> = emptyList(),
    val totemMostrarBannerTopo: Boolean = false,
    val totemTextoBannerTopo: String = "",
    val totemMostrarTelaTipoPedido: Boolean = true,
    val totemTempoInatividadeSegundos: Int = 60,
    val totemMostrarAbaDestaque: Boolean = true,
    val totemNomeAbaDestaque: String = "",
    val modulosAtivos: Map<String, Boolean> = emptyMap()
)

@Serializable
data class UpdateStoreSettingsBody(
    val nomeEstabelecimento: String? = null,
    val mensagemRodapeTicket: String? = null,
    val pais: String? = null,
    val idioma: String? = null,
    val moeda: String? = null,
    val simboloMoeda: String? = null,
    val fusoHorario: String? = null,
    val metodosPagamento: List<String>? = null,
    val gorjetaPadraoSugerida: Int? = null,
    val permiteDescontoMaximoPercentual: Double? = null,
    val modoOperacao: String? = null,
    val totemPermitirPagarNoCaixa: Boolean? = null,
    val totemUsarMesasEatIn: Boolean? = null,
    val totemTerminalProvedor: String? = null,
    val totemTerminalId: String? = null,
    val totemOrientacao: String? = null,
    val totemLogoUrl: String? = null,
    val totemCorDestaque: String? = null,
    val totemCorBotaoPrincipal: String? = null,
    val totemTituloEspera: String? = null,
    val totemSubtituloEspera: String? = null,
    val totemImagensEspera: List<String>? = null,
    val totemMostrarBannerTopo: Boolean? = null,
    val totemTextoBannerTopo: String? = null,
    val totemMostrarTelaTipoPedido: Boolean? = null,
    val totemTempoInatividadeSegundos: Int? = null,
    val totemMostrarAbaDestaque: Boolean? = null,
    val totemNomeAbaDestaque: String? = null
)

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
    val ativo: Boolean = true,
    val cargoId: String? = null,
    val cargoNome: String? = null,
    val recebeGorjeta: Boolean = false,
    val acessoEstoque: Boolean = false,
    val modulosPermitidos: Map<String, Boolean> = emptyMap(),
    val estoqueZonasPermitidas: List<String> = emptyList()
)

@Serializable
data class CargoApi(
    val id: String = "",
    val nome: String = "",
    val descricao: String? = null,
    val slug: String = "",
    val perfilBase: String = "garcom",
    val modulosPermitidos: Map<String, Boolean> = emptyMap(),
    val estoqueZonasPermitidas: List<String> = emptyList(),
    val recebeGorjetaPadrao: Boolean = false,
    val sistema: Boolean = false,
    val ativo: Boolean = true,
    val usuariosCount: Int = 0
)

@Serializable
data class UpsertCargoRequestBody(
    val nome: String,
    val descricao: String? = null,
    val perfilBase: String,
    val modulosPermitidos: Map<String, Boolean> = emptyMap(),
    val estoqueZonasPermitidas: List<String> = emptyList(),
    val recebeGorjetaPadrao: Boolean = false,
    val aplicarNosUsuarios: Boolean = true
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
data class OpcaoVariacaoApi(
    val id: String,
    val variacaoId: String,
    val nomeOpcao: String,
    val descricao: String? = null,
    val precoAdicional: Double = 0.0,
    val ordemExibicao: Int = 0,
    val disponivel: Boolean = true
)

@Serializable
data class VariacaoApi(
    val id: String,
    val produtoId: String,
    val nomeVariacao: String,
    val tipo: String = "radio",
    val obrigatorio: Boolean = false,
    val ordemExibicao: Int = 0,
    val ativa: Boolean = true,
    val opcoes: List<OpcaoVariacaoApi> = emptyList()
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
    val destaque: Boolean = false,
    val codigoBarras: String? = null,
    val atalhoCaixa: Boolean = false,
    val corBotaoCaixa: String? = null,
    val ordemCaixa: Int = 0,
    val enviarCozinha: Boolean = true,
    val ingredientes: String? = null,
    val ingredientesRemoviveis: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val calorias: Int? = null,
    val variacoes: List<VariacaoApi> = emptyList()
)

@Serializable
data class QuickTillPaymentRequest(
    val forma: String,
    val valor: Double,
    val observacao: String? = null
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
    val observacoes: String? = null,
    val tipoPedido: String = "mesa",
    val fluxoTotem: Boolean = false,
    val pagamentoTotem: String? = null,
    val formaPagamentoTotem: String? = null,
    val fidelidadeCodigo: String? = null,
    val fluxoCaixaRapido: Boolean = false,
    val pagamentosBalcao: List<QuickTillPaymentRequest> = emptyList()
)

@Serializable
data class ItemPedidoRequest(
    val produtoId: String = "",
    val nomeProduto: String,
    val quantidade: Int,
    val precoUnitario: Double,
    val precoTotal: Double,
    val observacao: String? = null,
    val variacoes: List<VariacaoRequest> = emptyList(),
    val itemAvulso: Boolean = false,
    val enviarCozinha: Boolean? = null
)

@Serializable
data class VariacaoRequest(
    val opcaoId: String? = null,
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
    val statusPagamento: String = "pendente",
    val motivoCancelamento: String? = null,
    val canceladoPorNome: String? = null,
    val canceladoPorPerfil: String? = null,
    val canceladoEm: String? = null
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
    val observacao: String? = null,
    val variacoes: List<PedidoItemVariacaoApi> = emptyList()
)

// ==================== CASHIER DTOs ====================

@Serializable
data class CashierConfigApi(
    val gorjetaPadraoSugerida: Int = 10,
    val permiteDescontoMaximoPercentual: Double = 20.0
)

@Serializable
data class CashierPaymentItemApi(
    val id: String,
    val pedidoId: String,
    val nomePagador: String? = null,
    val forma: String,
    val valor: Double,
    val gorjetaIncluida: Double = 0.0,
    val valorTotalCobrado: Double,
    val status: String,
    val horaConfirmacao: String? = null
)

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
    val descontoPercentual: Double = 0.0,
    val total: Double,
    val valorPago: Double = 0.0,
    val valorRestante: Double = total,
    val gorjetaTotal: Double = 0.0,
    val horaPedido: String,
    val formaPagamento: String? = null,
    val pagoEm: String? = null,
    val pagamentos: List<CashierPaymentItemApi> = emptyList(),
    val pendenciaSemPagamento: Boolean = false,
    val aguardandoLiberacaoTotem: Boolean = false,
    val mesaOrigemPendencia: Int? = null,
    val observacoes: String? = null
)

// ==================== TIPS & FEEDBACK DTOs ====================

@Serializable
data class GarcomTipApi(
    val id: String,
    val nome: String
)

@Serializable
data class GorjetaPoolApi(
    val id: String? = null,
    val dataReferencia: String,
    val turno: String = "geral",
    val valorTotalRecebido: Double = 0.0,
    val quantidadeGarcons: Int = 0,
    val valorPorGarcom: Double = 0.0,
    val distribuido: Boolean = false,
    val horaDistribuicao: String? = null
)

@Serializable
data class GorjetasOverviewApi(
    val hoje: GorjetaPoolApi,
    val historico: List<GorjetaPoolApi> = emptyList(),
    val garconsAtivos: List<GarcomTipApi> = emptyList()
)

@Serializable
data class FeedbackItemApi(
    val id: String,
    val pedidoId: String,
    val numeroPedido: Int? = null,
    val mesaNumero: Int? = null,
    val nota: Int,
    val comentario: String? = null,
    val clienteNome: String? = null,
    val createdAt: String
)

@Serializable
data class FeedbackSummaryApi(
    val mediaNotas: Double = 0.0,
    val totalAvaliacoes: Int = 0,
    val distribuicao: Map<Int, Int> = emptyMap(),
    val feedbacks: List<FeedbackItemApi> = emptyList()
)

// ==================== REQUEST BODIES ====================

@Serializable
data class CreateUserRequestBody(
    val nome: String,
    val email: String,
    val senha: String,
    val perfil: String,
    val cargoId: String? = null,
    val recebeGorjeta: Boolean? = null,
    val acessoEstoque: Boolean? = null,
    val modulosPermitidos: Map<String, Boolean>? = null,
    val estoqueZonasPermitidas: List<String>? = null
)

@Serializable
data class UpdateUserRequestBody(
    val nome: String,
    val email: String,
    val perfil: String,
    val ativo: Boolean,
    val cargoId: String? = null,
    val recebeGorjeta: Boolean? = null,
    val acessoEstoque: Boolean? = null,
    val modulosPermitidos: Map<String, Boolean>? = null,
    val estoqueZonasPermitidas: List<String>? = null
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
data class UploadProductImageRequestBody(
    val imageBase64: String,
    val contentType: String = "image/webp",
    val previousImageUrl: String? = null
)

@Serializable
data class CreateProductRequestBody(
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val precoPromocional: Double? = null,
    val categoriaId: String? = null,
    val imagemUrl: String? = null,
    val tempoPreparoEstimado: Int? = null,
    val destaque: Boolean = false,
    val codigoBarras: String? = null,
    val atalhoCaixa: Boolean = false,
    val corBotaoCaixa: String? = null,
    val ordemCaixa: Int = 0,
    val enviarCozinha: Boolean = true,
    val ingredientes: String? = null,
    val ingredientesRemoviveis: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val calorias: Int? = null
)

@Serializable
data class UpdateProductRequestBody(
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val precoPromocional: Double? = null,
    val categoriaId: String? = null,
    val imagemUrl: String? = null,
    val tempoPreparoEstimado: Int? = null,
    val disponivel: Boolean = true,
    val ativo: Boolean = true,
    val destaque: Boolean = false,
    val codigoBarras: String? = null,
    val atalhoCaixa: Boolean = false,
    val corBotaoCaixa: String? = null,
    val ordemCaixa: Int = 0,
    val enviarCozinha: Boolean = true,
    val ingredientes: String? = null,
    val ingredientesRemoviveis: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val calorias: Int? = null
)

@Serializable
data class PatchProductTillShortcutBody(
    val atalhoCaixa: Boolean? = null,
    val corBotaoCaixa: String? = null,
    val ordemCaixa: Int? = null,
    val enviarCozinha: Boolean? = null
)

@Serializable
data class CreateVariacaoBody(
    val nomeVariacao: String,
    val tipo: String = "radio",
    val obrigatorio: Boolean = false,
    val ordemExibicao: Int = 0
)

@Serializable
data class CreateOpcaoVariacaoBody(
    val nomeOpcao: String,
    val descricao: String? = null,
    val precoAdicional: Double = 0.0,
    val ordemExibicao: Int = 0,
    val disponivel: Boolean = true
)

@Serializable
data class RegisterPaymentRequestBody(
    val formaPagamento: String,
    val valorPago: Double? = null,
    val gorjetaIncluida: Double = 0.0,
    val nomePagador: String? = null,
    val observacao: String? = null,
    val fidelidadeClienteId: String? = null
)

@Serializable
data class ApplyDiscountRequestBody(
    val descontoPercentual: Double? = null,
    val descontoValor: Double? = null,
    val motivo: String? = null
)

@Serializable
data class DistribuirGorjetasBody(
    val dataReferencia: String? = null
)

@Serializable
data class SubmitFeedbackBody(
    val nota: Int,
    val comentario: String? = null,
    val clienteNome: String? = null
)

@Serializable
data class LiberarComPendenciaBody(
    val motivo: String? = null
)

@Serializable
data class EncerrarExpedienteBody(
    val observacao: String? = null,
    val confirmarComPendencias: Boolean = false
)

@Serializable
data class ExpedienteHistoricoApi(
    val id: String,
    val dataReferencia: String,
    val abertoEm: String,
    val encerradoEm: String? = null,
    val totalPedidos: Int = 0,
    val faturamentoTotal: Double = 0.0,
    val gorjetasTotal: Double = 0.0,
    val pendenciasNoFechamento: Int = 0,
    val observacao: String? = null
)

@Serializable
data class ExpedienteAtualApi(
    val inicioExpediente: String,
    val totalPedidosHoje: Int = 0,
    val faturamentoHoje: Double = 0.0,
    val faturamentoPorForma: Map<String, Double> = emptyMap(),
    val gorjetasHoje: Double = 0.0,
    val mesasOcupadas: Int = 0,
    val totalMesasAtivas: Int = 0,
    val contasEmAbertoCount: Int = 0,
    val contasEmAbertoValor: Double = 0.0,
    val evasoesPendentesCount: Int = 0,
    val evasoesPendentesValor: Double = 0.0,
    val ultimoFechamento: ExpedienteHistoricoApi? = null,
    val historico: List<ExpedienteHistoricoApi> = emptyList()
)

@Serializable
data class CriarAlertaSegurancaBody(
    val mesaNumero: Int? = null,
    val tabletId: String? = null,
    val tipo: String = "tentativa_sair_app",
    val nivel: String = "atencao",
    val descricao: String? = null,
    val tentativasAcumuladas: Int = 1
)

@Serializable
data class AlertaSegurancaApi(
    val id: String,
    val mesaNumero: Int? = null,
    val tabletId: String? = null,
    val tipo: String,
    val nivel: String,
    val descricao: String? = null,
    val tentativasAcumuladas: Int = 1,
    val visto: Boolean = false,
    val acaoTomada: String? = null,
    val createdAt: String
)

@Serializable
data class AlertasResumoApi(
    val naoVistosCount: Int = 0,
    val alertas: List<AlertaSegurancaApi> = emptyList()
)

@Serializable
data class MarcarAlertaVistoBody(
    val acaoTomada: String? = null
)

@Serializable
data class ValidarSaidaKioskBody(
    val pin: String? = null,
    val email: String? = null,
    val senha: String? = null,
    val mesaNumero: Int? = null,
    val tabletId: String? = null
)

@Serializable
data class KioskConfigApi(
    val usandoPinPadrao: Boolean = true,
    val tentativasAntesAlertaGarcom: Int = 2,
    val tentativasAntesAlertaGerente: Int = 4,
    val mensagemBloqueioCliente: String = "Mesa monitorada para sua segurança. Garçom a caminho."
)

@Serializable
data class AtualizarPinKioskBody(
    val novoPin: String
)

@Serializable
data class TransacaoApi(
    val id: String,
    val pedidoId: String,
    val numeroPedido: Int,
    val mesaNumero: Int? = null,
    val tipoPedido: String,
    val clienteNome: String? = null,
    val nomePagador: String? = null,
    val operadorNome: String? = null,
    val forma: String,
    val subtotalPedido: Double = 0.0,
    val taxaServicoPedido: Double = 0.0,
    val descontoPedido: Double = 0.0,
    val totalPedido: Double = 0.0,
    val valorPago: Double = 0.0,
    val gorjetaIncluida: Double = 0.0,
    val valorTotalCobrado: Double = 0.0,
    val dataHora: String,
    val timestampMs: Long = 0L,
    val status: String = "confirmado"
)

@Serializable
data class TransacoesResumoApi(
    val periodo: String,
    val quantidade: Int = 0,
    val totalRecebido: Double = 0.0,
    val totalGorjetas: Double = 0.0,
    val transacoes: List<TransacaoApi> = emptyList()
)

@Serializable
data class RateioFuncionarioApi(
    val id: String,
    val nome: String,
    val perfil: String = "garcom",
    val valor: Double = 0.0
)

@Serializable
data class FuncionarioElegivelApi(
    val id: String,
    val nome: String,
    val perfil: String,
    val recebeGorjeta: Boolean = false,
    val valorPrevistoPendente: Double = 0.0
)

@Serializable
data class AtualizarParticipantesGorjetaBody(
    val usuarioIds: List<String>
)

@Serializable
data class FuncionarioGorjetaDiaApi(
    val dataReferencia: String,
    val valor: Double
)

@Serializable
data class FuncionarioGorjetaResumoApi(
    val id: String,
    val nome: String,
    val perfil: String,
    val totalRecebido: Double,
    val diasParticipados: Int,
    val mediaPorDia: Double,
    val detalhes: List<FuncionarioGorjetaDiaApi> = emptyList()
)

@Serializable
data class GorjetaDiaDetalheApi(
    val id: String,
    val dataReferencia: String,
    val turno: String = "geral",
    val valorTotalRecebido: Double = 0.0,
    val quantidadeParticipantes: Int = 0,
    val valorMedioPorPessoa: Double = 0.0,
    val distribuido: Boolean = false,
    val horaDistribuicao: String? = null,
    val distribuidoPorNome: String? = null,
    val participantes: List<RateioFuncionarioApi> = emptyList()
)

@Serializable
data class GorjetaEntradaApi(
    val pagamentoId: String,
    val pedidoId: String,
    val numeroPedido: Int,
    val mesaNumero: Int? = null,
    val clienteNome: String? = null,
    val forma: String,
    val valorGorjeta: Double = 0.0,
    val valorTotalCobrado: Double = 0.0,
    val dataHora: String
)

@Serializable
data class GorjetasRelatorioApi(
    val periodo: String,
    val gorjetaPadraoSugerida: Int = 10,
    val totalArrecadado: Double = 0.0,
    val totalDistribuido: Double = 0.0,
    val totalPendente: Double = 0.0,
    val diasComGorjeta: Int = 0,
    val funcionariosElegiveis: List<FuncionarioElegivelApi> = emptyList(),
    val resumoPorFuncionario: List<FuncionarioGorjetaResumoApi> = emptyList(),
    val dias: List<GorjetaDiaDetalheApi> = emptyList(),
    val entradas: List<GorjetaEntradaApi> = emptyList()
)

@Serializable
data class RateioItemBody(
    val usuarioId: String,
    val valor: Double? = null
)

@Serializable
data class DistribuirGorjetasCustomBody(
    val dataReferencia: String,
    val participantes: List<RateioItemBody>
)

@Serializable
data class AtualizarGorjetaConfigBody(
    val gorjetaPadraoSugerida: Int
)

@Serializable
data class ReservaApi(
    val id: String,
    val mesaId: String? = null,
    val mesaNumero: Int? = null,
    val nomeCliente: String,
    val telefone: String,
    val email: String? = null,
    val dataHora: String,
    val dataHoraIso: String,
    val quantidadePessoas: Int,
    val ocasiao: String? = null,
    val observacoes: String? = null,
    val status: String = "confirmada",
    val horaChegada: String? = null,
    val horaSaida: String? = null,
    val motivoCancelamento: String? = null
)

@Serializable
data class CriarReservaBody(
    val mesaId: String? = null,
    val nomeCliente: String,
    val telefone: String,
    val email: String? = null,
    val dataHoraIso: String,
    val quantidadePessoas: Int,
    val ocasiao: String? = null,
    val observacoes: String? = null
)

@Serializable
data class AtualizarStatusReservaBody(
    val status: String,
    val mesaId: String? = null,
    val motivo: String? = null
)

@Serializable
data class EntregadorApi(
    val id: String,
    val usuarioId: String? = null,
    val nome: String,
    val telefone: String,
    val tipoVeiculo: String? = null,
    val placaVeiculo: String? = null,
    val corVeiculo: String? = null,
    val pixChave: String? = null,
    val ativo: Boolean = true,
    val disponivel: Boolean = true,
    val disponivelDesde: String? = null,
    val maxPedidosSimultaneos: Int = 3,
    val entregasAtivas: Int = 0,
    val acertosPendentes: Int = 0,
    val posicaoFila: Int? = null,
    val minutosNaFila: Long? = null
)

@Serializable
data class SalvarEntregadorBody(
    val usuarioId: String? = null,
    val nome: String,
    val telefone: String,
    val tipoVeiculo: String? = null,
    val placaVeiculo: String? = null,
    val corVeiculo: String? = null,
    val pixChave: String? = null,
    val ativo: Boolean = true,
    val disponivel: Boolean = true,
    val maxPedidosSimultaneos: Int = 3
)

@Serializable
data class EnderecoEstruturadoBody(
    val cep: String? = null,
    val rua: String,
    val numero: String,
    val bairro: String? = null,
    val complemento: String? = null,
    val referencia: String? = null
)

@Serializable
data class ClienteDeliveryApi(
    val id: String,
    val nome: String,
    val telefone: String,
    val cep: String? = null,
    val rua: String,
    val numero: String,
    val bairro: String? = null,
    val complemento: String? = null,
    val referencia: String? = null,
    val totalPedidos: Int = 0
)

@Serializable
data class DeliveryItemApi(
    val produtoId: String,
    val nomeProduto: String,
    val quantidade: Int,
    val precoTotal: Double = 0.0,
    val observacao: String? = null,
    val variacoes: List<PedidoItemVariacaoApi> = emptyList()
)

@Serializable
data class DeliveryRotaApi(
    val id: String,
    val pedidoId: String,
    val numeroPedido: Int,
    val origem: String = "whatsapp",
    val clienteNome: String,
    val clienteTelefone: String? = null,
    val enderecoEntrega: String = "",
    val statusRota: String = "aguardando",
    val statusPedido: String = "pendente",
    val statusPagamento: String = "pendente",
    val entregaExterna: Boolean = false,
    val entregadorId: String? = null,
    val entregadorNome: String? = null,
    val atendenteNome: String? = null,
    val cheffNome: String? = null,
    val pagamentoNaEntrega: Boolean = true,
    val formaPagamento: String = "dinheiro",
    val trocoPara: Double? = null,
    val trocoLevar: Double? = null,
    val instrucaoPagamento: String = "",
    val subtotal: Double = 0.0,
    val taxaEntrega: Double = 0.0,
    val total: Double = 0.0,
    val tempoEstimadoMinutos: Int? = null,
    val observacoes: String? = null,
    val horaPedido: String = "",
    val horaSaida: String? = null,
    val horaChegadaDestino: String? = null,
    val horaRetorno: String? = null,
    val horaConclusao: String? = null,
    val sugeridoEntregadorId: String? = null,
    val sugeridoEntregadorNome: String? = null,
    val itens: List<DeliveryItemApi> = emptyList()
)

@Serializable
data class CourierOfflineActionBody(
    val idempotencyKey: String? = null,
    val occurredAt: String? = null
)

data class CourierActionCallResult(
    val response: ApiResponse<Map<String, String>>,
    val isTransientNetworkError: Boolean,
    val httpStatus: Int? = null
)

@Serializable
data class DespacharLoteBody(
    val rotaIds: List<String>,
    val entregadorId: String
)

@Serializable
data class CourierDashboardApi(
    val entregador: EntregadorApi? = null,
    val todosEntregadores: List<EntregadorApi> = emptyList(),
    val filaEntregadores: List<EntregadorApi> = emptyList(),
    val pedidosProntos: List<DeliveryRotaApi> = emptyList(),
    val minhasEntregas: List<DeliveryRotaApi> = emptyList(),
    val aguardandoAcerto: List<DeliveryRotaApi> = emptyList(),
    val concluidasHoje: Int = 0
)

@Serializable
data class DeliveryItemRequestBody(
    val produtoId: String,
    val quantidade: Int,
    val observacao: String? = null,
    val variacoes: List<VariacaoRequest> = emptyList()
)

@Serializable
data class CriarDeliveryPedidoBody(
    val clienteNome: String,
    val clienteTelefone: String,
    val enderecoEntrega: String = "",
    val enderecoEstruturado: EnderecoEstruturadoBody? = null,
    val origem: String = "whatsapp",
    val taxaEntrega: Double = 0.0,
    val tempoEstimadoMinutos: Int? = 40,
    val pagamentoNaEntrega: Boolean = true,
    val formaPagamento: String = "dinheiro",
    val trocoPara: Double? = null,
    val entregaExterna: Boolean = false,
    val observacoes: String? = null,
    val itens: List<DeliveryItemRequestBody>
)

@Serializable
data class DespacharEntregaBody(
    val entregadorId: String? = null
)

@Serializable
data class ConcluirEntregaBody(
    val confirmarPagamento: Boolean = true,
    val formaPagamentoReal: String? = null,
    val gorjetaIncluida: Double = 0.0,
    val observacao: String? = null
)

// ==================== REPORTS DTOs ====================

@Serializable
data class RelatorioResumoApi(
    val faturamentoBruto: Double = 0.0,
    val faturamentoLiquido: Double = 0.0,
    val totalRecebido: Double = 0.0,
    val totalDescontos: Double = 0.0,
    val totalTaxasServico: Double = 0.0,
    val totalTaxasEntrega: Double = 0.0,
    val totalGorjetas: Double = 0.0,
    val totalPedidos: Int = 0,
    val pedidosPagos: Int = 0,
    val pedidosPendentes: Int = 0,
    val pedidosCancelados: Int = 0,
    val valorCancelados: Double = 0.0,
    val evasoesPerdasCount: Int = 0,
    val evasoesPerdasValor: Double = 0.0,
    val ticketMedio: Double = 0.0,
    val hospitalityFaturamento: Double = 0.0,
    val hospitalityEventosCount: Int = 0,
    val estoqueEntregasCusto: Double = 0.0,
    val estoqueEntregasCount: Int = 0
)

@Serializable
data class RelatorioComparativoApi(
    val disponivel: Boolean = false,
    val periodoAnteriorLabel: String? = null,
    val faturamentoAnterior: Double = 0.0,
    val pedidosAnterior: Int = 0,
    val ticketAnterior: Double = 0.0,
    val faturamentoDeltaPct: Double? = null,
    val pedidosDeltaPct: Double? = null,
    val ticketDeltaPct: Double? = null
)

@Serializable
data class AdminFinancialDashboardApi(
    val geradoEm: String = "",
    val resumoHoje: RelatorioResumoApi = RelatorioResumoApi(),
    val faturamentoOntem: Double = 0.0,
    val pedidosOntem: Int = 0,
    val deltaFaturamentoPct: Double? = null,
    val deltaPedidosPct: Double? = null,
    val porFormaPagamentoHoje: List<RelatorioBreakdownApi> = emptyList(),
    val porCanalHoje: List<RelatorioBreakdownApi> = emptyList(),
    val ultimos7Dias: List<RelatorioSerieDiariaApi> = emptyList(),
    val topProdutos7d: List<RelatorioProdutoApi> = emptyList(),
    val hospitalityMesValor: Double = 0.0,
    val hospitalityMesCount: Int = 0,
    val estoqueComprasMesValor: Double = 0.0,
    val estoqueEntregasMesCount: Int = 0
)

@Serializable
data class RelatorioBreakdownApi(
    val codigo: String = "",
    val quantidade: Int = 0,
    val valor: Double = 0.0,
    val percentual: Double = 0.0
)

@Serializable
data class RelatorioSerieDiariaApi(
    val data: String = "",
    val dataIso: String = "",
    val pedidos: Int = 0,
    val faturamento: Double = 0.0
)

@Serializable
data class RelatorioProdutoApi(
    val produtoId: String? = null,
    val nome: String = "",
    val categoria: String = "",
    val quantidade: Int = 0,
    val receita: Double = 0.0
)

@Serializable
data class RelatorioCategoriaApi(
    val nome: String = "",
    val itensVendidos: Int = 0,
    val receita: Double = 0.0,
    val percentual: Double = 0.0
)

@Serializable
data class RelatorioStaffApi(
    val id: String = "",
    val nome: String = "",
    val quantidade: Int = 0,
    val valorTotal: Double = 0.0,
    val tempoMedioMin: Double? = null
)

@Serializable
data class RelatorioEquipeApi(
    val tempoMedioPreparoMin: Double? = null,
    val atendentes: List<RelatorioStaffApi> = emptyList(),
    val cozinha: List<RelatorioStaffApi> = emptyList(),
    val caixaOperadores: List<RelatorioStaffApi> = emptyList(),
    val entregadores: List<RelatorioStaffApi> = emptyList()
)

@Serializable
data class RelatorioOperacaoApi(
    val deliveryTotalPedidos: Int = 0,
    val deliveryReceita: Double = 0.0,
    val deliveryTaxaTotal: Double = 0.0,
    val deliveryProprioCount: Int = 0,
    val deliveryAppsCount: Int = 0,
    val deliveryTempoMedioMin: Double? = null,
    val reservasTotal: Int = 0,
    val reservasConfirmadas: Int = 0,
    val reservasConcluidas: Int = 0,
    val reservasCanceladas: Int = 0,
    val reservasNoShow: Int = 0,
    val reservasTotalPessoas: Int = 0,
    val avaliacoesTotal: Int = 0,
    val avaliacoesMedia: Double = 0.0,
    val avaliacoesDistribuicao: Map<Int, Int> = emptyMap()
)

@Serializable
data class RelatorioCancelamentoApi(
    val pedidoId: String = "",
    val numeroPedido: Int = 0,
    val mesaNumero: Int? = null,
    val tipo: String = "mesa",
    val clienteNome: String? = null,
    val valorTotal: Double = 0.0,
    val horaPedido: String = "",
    val motivoCancelamento: String? = null,
    val canceladoPorNome: String? = null,
    val canceladoPorPerfil: String? = null,
    val canceladoEm: String? = null,
    val isPerdaEvasao: Boolean = false
)

@Serializable
data class RelatorioCompletoApi(
    val periodo: String = "hoje",
    val dataInicioLabel: String = "",
    val dataFimLabel: String = "",
    val dataInicioIso: String = "",
    val dataFimIso: String = "",
    val geradoEm: String = "",
    val resumo: RelatorioResumoApi = RelatorioResumoApi(),
    val comparativo: RelatorioComparativoApi = RelatorioComparativoApi(),
    val porFormaPagamento: List<RelatorioBreakdownApi> = emptyList(),
    val porCanal: List<RelatorioBreakdownApi> = emptyList(),
    val evolucaoDiaria: List<RelatorioSerieDiariaApi> = emptyList(),
    val topProdutos: List<RelatorioProdutoApi> = emptyList(),
    val porCategoria: List<RelatorioCategoriaApi> = emptyList(),
    val equipe: RelatorioEquipeApi = RelatorioEquipeApi(),
    val operacao: RelatorioOperacaoApi = RelatorioOperacaoApi(),
    val cancelamentos: List<RelatorioCancelamentoApi> = emptyList()
)

// ==================== LOYALTY DTOs ====================

@Serializable
data class RecompensaFidelidadeApi(
    val id: String = "",
    val titulo: String = "",
    val pontosNecessarios: Int = 50,
    val valorDesconto: Double = 0.0,
    val tipo: String = "desconto",
    val ativa: Boolean = true
)

@Serializable
data class ConfigFidelidadeApi(
    val ativo: Boolean = false,
    val tipoRegra: String = "valor_gasto",
    val taxaConversao: Double = 1.0,
    val pontosExpiramEmDias: Int = 365,
    val pontosMaximosPorTransacao: Int? = null,
    val recompensas: List<RecompensaFidelidadeApi> = emptyList()
)

@Serializable
data class UpdateConfigFidelidadeBody(
    val ativo: Boolean,
    val tipoRegra: String,
    val taxaConversao: Double,
    val pontosExpiramEmDias: Int = 365,
    val pontosMaximosPorTransacao: Int? = null,
    val recompensas: List<RecompensaFidelidadeApi> = emptyList()
)

@Serializable
data class ClienteFidelidadeApi(
    val id: String = "",
    val codigoCartao: String = "",
    val nome: String? = null,
    val telefone: String? = null,
    val email: String? = null,
    val saldoPontos: Int = 0,
    val totalPontosGanhos: Int = 0,
    val totalPontosUsados: Int = 0,
    val ultimaAtividade: String? = null,
    val recompensasDisponiveis: List<RecompensaFidelidadeApi> = emptyList()
)

@Serializable
data class ConsultaFidelidadeClienteApi(
    val codigoCartao: String = "",
    val nome: String? = null,
    val saldoPontos: Int = 0,
    val recompensasDisponiveis: List<RecompensaFidelidadeApi> = emptyList()
)

@Serializable
data class CriarClienteFidelidadeBody(
    val nome: String? = null,
    val telefone: String? = null,
    val email: String? = null
)

@Serializable
data class AjustarPontosBody(
    val pontosDelta: Int,
    val motivo: String
)

@Serializable
data class ResgatarFidelidadeBody(
    val clienteId: String,
    val recompensaId: String,
    val pedidoId: String
)

@Serializable
data class ResgateFidelidadeApi(
    val id: String = "",
    val clienteId: String = "",
    val clienteCodigo: String = "",
    val clienteNome: String? = null,
    val pontosUtilizados: Int = 0,
    val recompensaDescricao: String = "",
    val valorRecompensa: Double = 0.0,
    val pedidoNumero: Int? = null,
    val atendenteNome: String? = null,
    val criadoEm: String = ""
)

@Serializable
data class FidelidadeResumoAdminApi(
    val config: ConfigFidelidadeApi = ConfigFidelidadeApi(),
    val totalClientes: Int = 0,
    val totalPontosEmCirculacao: Int = 0,
    val totalResgates: Int = 0,
    val clientes: List<ClienteFidelidadeApi> = emptyList(),
    val resgatesRecentes: List<ResgateFidelidadeApi> = emptyList()
)

// ==================== SUPER-ADMIN MULTI-TENANT DTOs ====================

@Serializable
data class StorePresetApi(
    val code: String = "",
    val modoOperacao: String = "mesa_pos_pago",
    val totemUsarMesasEatIn: Boolean = true,
    val quantidadeMesasSugerida: Int = 8,
    val modulosAtivos: Map<String, Boolean> = emptyMap()
)

@Serializable
data class OrganizacaoApi(
    val id: String = "",
    val nome: String = "",
    val documento: String? = null,
    val email: String? = null,
    val telefone: String? = null,
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val ativa: Boolean = true,
    val totalLojas: Int = 0,
    val donoId: String? = null,
    val donoNome: String? = null,
    val donoEmail: String? = null,
    val donoAtivo: Boolean = false,
    val createdAt: String = ""
)

@Serializable
data class UpsertOrgOwnerBody(
    val nome: String,
    val email: String,
    val senha: String? = null,
    val ativo: Boolean? = null
)

@Serializable
data class SuperAdminLojaApi(
    val id: String = "",
    val nome: String = "",
    val organizacaoId: String? = null,
    val organizacaoNome: String? = null,
    val endereco: String? = null,
    val telefone: String? = null,
    val email: String? = null,
    val ativa: Boolean = true,
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val fusoHorario: String = "America/Sao_Paulo",
    val modoOperacao: String = "mesa_pos_pago",
    val modulosAtivos: Map<String, Boolean> = emptyMap(),
    val totalUsuarios: Int = 0,
    val totalPedidos: Int = 0,
    val adminPrincipalId: String? = null,
    val adminPrincipalNome: String? = null,
    val adminPrincipalEmail: String? = null,
    val createdAt: String = ""
)

@Serializable
data class SuperAdminOverviewApi(
    val totalLojas: Int = 0,
    val lojasAtivas: Int = 0,
    val lojasSuspensas: Int = 0,
    val totalOrganizacoes: Int = 0,
    val totalUsuarios: Int = 0,
    val totalPedidos: Int = 0,
    val organizacoes: List<OrganizacaoApi> = emptyList(),
    val lojas: List<SuperAdminLojaApi> = emptyList(),
    val presets: List<StorePresetApi> = emptyList()
)

@Serializable
data class CreateOrganizacaoBody(
    val nome: String,
    val documento: String? = null,
    val email: String? = null,
    val telefone: String? = null,
    val pais: String = "BR"
)

@Serializable
data class UpdateOrganizacaoBody(
    val nome: String? = null,
    val documento: String? = null,
    val email: String? = null,
    val telefone: String? = null,
    val pais: String? = null,
    val ativa: Boolean? = null,
    val donoNome: String? = null,
    val donoEmail: String? = null,
    val donoNovaSenha: String? = null,
    val donoAtivo: Boolean? = null
)

@Serializable
data class CreateLojaBody(
    val nome: String,
    val organizacaoId: String? = null,
    val endereco: String? = null,
    val telefone: String? = null,
    val email: String? = null,
    val pais: String = "BR",
    val modoOperacao: String? = null,
    val preset: String? = "restaurante_completo",
    val modulosAtivos: Map<String, Boolean>? = null,
    val quantidadeMesas: Int? = null,
    val adminNome: String,
    val adminEmail: String,
    val adminSenha: String
)

@Serializable
data class UpdateLojaBody(
    val nome: String? = null,
    val organizacaoId: String? = null,
    val limparOrganizacao: Boolean = false,
    val endereco: String? = null,
    val telefone: String? = null,
    val email: String? = null,
    val ativa: Boolean? = null,
    val pais: String? = null,
    val modoOperacao: String? = null,
    val modulosAtivos: Map<String, Boolean>? = null,
    val adminNome: String? = null,
    val adminEmail: String? = null,
    val adminNovaSenha: String? = null
)

@Serializable
data class ResetAdminPasswordBody(
    val novaSenha: String,
    val usuarioId: String? = null
)

// ==================== NETWORK OWNER (MULTI-BRANCH) DTOs ====================

@Serializable
data class NetworkCurrencyTotalApi(
    val pais: String = "BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val faturamento: Double = 0.0,
    val ticketMedio: Double = 0.0,
    val pedidosPagos: Int = 0,
    val lojasCount: Int = 0
)

@Serializable
data class NetworkBranchSummaryApi(
    val id: String = "",
    val nome: String = "",
    val endereco: String? = null,
    val ativa: Boolean = true,
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val fusoHorario: String = "America/Sao_Paulo",
    val modoOperacao: String = "mesa_pos_pago",
    val modulosAtivos: Map<String, Boolean> = emptyMap(),
    val faturamento: Double = 0.0,
    val totalPedidos: Int = 0,
    val pedidosPagos: Int = 0,
    val pedidosAbertos: Int = 0,
    val pedidosCancelados: Int = 0,
    val ticketMedio: Double = 0.0,
    val mesasOcupadas: Int = 0,
    val totalMesas: Int = 0
)

@Serializable
data class NetworkOverviewApi(
    val organizacaoId: String = "",
    val organizacaoNome: String = "",
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val periodo: String = "hoje",
    val totalLojas: Int = 0,
    val lojasAtivas: Int = 0,
    val lojasSuspensas: Int = 0,
    val totalPedidos: Int = 0,
    val pedidosAbertos: Int = 0,
    val pedidosCancelados: Int = 0,
    val mesasOcupadas: Int = 0,
    val totalMesas: Int = 0,
    val faturamentoPorMoeda: List<NetworkCurrencyTotalApi> = emptyList(),
    val lojas: List<NetworkBranchSummaryApi> = emptyList()
)

// ==================== STOCK MANAGEMENT & AI VISION DTOs ====================

@Serializable
data class StockZoneApi(
    val id: String = "",
    val nome: String = "",
    val descricao: String? = null,
    val ordem: Int = 0,
    val ativo: Boolean = true,
    val totalProdutos: Int = 0,
    val abaixoMinimo: Int = 0,
    val sessaoHojeStatus: String? = null,
    val sessaoHojeId: String? = null,
    val sessaoHojePor: String? = null,
    val sessaoHojeEm: String? = null
)

@Serializable
data class UpsertStockZoneBody(
    val nome: String,
    val descricao: String? = null,
    val ordem: Int = 0
)

@Serializable
data class StockSupplierApi(
    val id: String = "",
    val nome: String = "",
    val email: String? = null,
    val telefone: String? = null,
    val prazoDias: Int = 1,
    val observacoes: String? = null,
    val ativo: Boolean = true
)

@Serializable
data class UpsertStockSupplierBody(
    val nome: String,
    val email: String? = null,
    val telefone: String? = null,
    val prazoDias: Int = 1,
    val observacoes: String? = null
)

@Serializable
data class StockProductApi(
    val id: String = "",
    val zonaId: String = "",
    val zonaNome: String? = null,
    val fornecedorId: String? = null,
    val fornecedorNome: String? = null,
    val codigoTag: String = "",
    val etiquetaManuscrita: Boolean = false,
    val nome: String = "",
    val marca: String? = null,
    val categoria: String = "other",
    val dicasVisuais: String? = null,
    val unidadeContagem: String = "unit",
    val unidadePedido: String = "case",
    val fatorConversao: Double = 1.0,
    val profundidadePrateleira: Int = 1,
    val permiteFracaoAberta: Boolean = true,
    val estoqueMinimo: Double = 0.0,
    val estoqueAlvo: Double = 0.0,
    val margemSeguranca: Double = 0.0,
    val arredondarPedido: Boolean = true,
    val custoUnitario: Double = 0.0,
    val estoqueAtual: Double = 0.0,
    val ativo: Boolean = true
)

@Serializable
data class UpsertStockProductBody(
    val zonaId: String,
    val fornecedorId: String? = null,
    val codigoTag: String,
    val etiquetaManuscrita: Boolean = false,
    val nome: String,
    val marca: String? = null,
    val categoria: String = "other",
    val dicasVisuais: String? = null,
    val unidadeContagem: String = "unit",
    val unidadePedido: String = "case",
    val fatorConversao: Double = 1.0,
    val profundidadePrateleira: Int = 1,
    val permiteFracaoAberta: Boolean = true,
    val estoqueMinimo: Double = 0.0,
    val estoqueAlvo: Double = 0.0,
    val margemSeguranca: Double = 0.0,
    val arredondarPedido: Boolean = true,
    val custoUnitario: Double = 0.0,
    val estoqueAtual: Double? = null
)

@Serializable
data class StockTeamMemberApi(
    val id: String = "",
    val nome: String = "",
    val email: String = "",
    val perfil: String = "",
    val cargoNome: String? = null,
    val acessoEstoque: Boolean = false,
    val alwaysAllowed: Boolean = false,
    val estoqueZonasPermitidas: List<String> = emptyList()
)

@Serializable
data class ToggleStockTeamBody(
    val acessoEstoque: Boolean,
    val estoqueZonasPermitidas: List<String>? = null
)

@Serializable
data class ExpirySummaryApi(
    val expiredCount: Int = 0,
    val expiringSoonCount: Int = 0,
    val upcomingCount: Int = 0
)

@Serializable
data class StockRestockNeedApi(
    val produtoId: String = "",
    val codigoTag: String = "",
    val nome: String = "",
    val zonaId: String = "",
    val zonaNome: String = "",
    val fornecedorId: String? = null,
    val fornecedorNome: String? = null,
    val estoqueAtual: Double = 0.0,
    val estoqueMinimo: Double = 0.0,
    val estoqueAlvo: Double = 0.0,
    val unidadeContagem: String = "unit",
    val unidadePedido: String = "case",
    val fatorConversao: Double = 1.0,
    val custoUnitario: Double = 0.0,
    val qtdPedidoSugerida: Double = 0.0,
    val custoEstimado: Double = 0.0,
    val belowMin: Boolean = false
)

@Serializable
data class StockAuditEntryApi(
    val id: String = "",
    val tipo: String = "",
    val tabela: String = "",
    val registroId: String? = null,
    val usuarioNome: String? = null,
    val perfilUsuario: String? = null,
    val descricao: String = "",
    val createdAt: String = ""
)

@Serializable
data class StockDashboardApi(
    val canManage: Boolean = false,
    val canStock: Boolean = true,
    val canPurchase: Boolean = false,
    val aiConfigured: Boolean = false,
    val zones: List<StockZoneApi> = emptyList(),
    val expirySummary: ExpirySummaryApi = ExpirySummaryApi(),
    val openPoCount: Int = 0,
    val recentDeliveriesCount: Int = 0,
    val lowStockCount: Int = 0,
    val restockNeededCount: Int = 0,
    val restockEstimatedTotal: Double = 0.0,
    val lowStockItems: List<StockRestockNeedApi> = emptyList()
)

@Serializable
data class StockSessionItemApi(
    val itemId: String = "",
    val produtoId: String = "",
    val codigoTag: String = "",
    val nome: String = "",
    val marca: String? = null,
    val unidadeContagem: String = "unit",
    val unidadePedido: String = "case",
    val permiteFracaoAberta: Boolean = true,
    val fatorConversao: Double = 1.0,
    val estoqueMinimo: Double = 0.0,
    val estoqueAlvo: Double = 0.0,
    val margemSeguranca: Double = 0.0,
    val arredondarPedido: Boolean = true,
    val custoUnitario: Double = 0.0,
    val estoqueAtual: Double = 0.0,
    val status: String = "unseen",
    val reasons: List<String> = emptyList(),
    val aiConfianca: Double? = null,
    val aiFechadas: Double? = null,
    val aiFracaoAberta: Double? = null,
    val aiOcultasEstimadas: Double? = null,
    val aiAlertaOclusao: Boolean = false,
    val aiCaixaAberta: Boolean = false,
    val aiEvidencia: String? = null,
    val finalFechadas: Double = 0.0,
    val finalFracaoAberta: Double = 0.0,
    val ocultasFundo: Double = 0.0,
    val totalContado: Double = 0.0,
    val revisado: Boolean = false,
    val qtdPedidoSugerida: Double = 0.0,
    val custoEstimado: Double = 0.0
)

@Serializable
data class StockAiMetaApi(
    val model: String? = null,
    val latencyMs: Long? = null,
    val unmatchedTagsSeen: List<String> = emptyList(),
    val imageQualityIssues: List<String> = emptyList()
)

@Serializable
data class StockSessionDetailApi(
    val sessionId: String? = null,
    val zoneId: String = "",
    val zoneName: String = "",
    val status: String? = null,
    val contadoPorNome: String? = null,
    val createdAt: String? = null,
    val lastCompletedBy: String? = null,
    val lastCompletedAt: String? = null,
    val totalProdutos: Int = 0,
    val summaryConfirmed: Int = 0,
    val summaryNeedsReview: Int = 0,
    val summaryUnseen: Int = 0,
    val aiMeta: StockAiMetaApi? = null,
    val items: List<StockSessionItemApi> = emptyList()
)

@Serializable
data class StartManualStockSessionBody(
    val zoneId: String
)

@Serializable
data class AnalyzeShelfPhotoBody(
    val mimeType: String = "image/jpeg",
    val base64: String
)

@Serializable
data class AnalyzeShelfBody(
    val zoneId: String,
    val sessionId: String? = null,
    val photos: List<AnalyzeShelfPhotoBody>
)

@Serializable
data class PatchSessionItemBody(
    val itemId: String,
    val finalFechadas: Double,
    val finalFracaoAberta: Double = 0.0,
    val ocultasFundo: Double = 0.0,
    val revisado: Boolean = false
)

@Serializable
data class PatchStockSessionBody(
    val complete: Boolean = false,
    val items: List<PatchSessionItemBody>
)

@Serializable
data class PurchaseOrderLineApi(
    val id: String = "",
    val produtoId: String = "",
    val codigoTag: String = "",
    val nome: String = "",
    val unidadePedido: String = "",
    val unidadeContagem: String = "",
    val fatorConversao: Double = 1.0,
    val qtdPedida: Double = 0.0,
    val qtdRecebida: Double = 0.0,
    val custoUnitario: Double = 0.0,
    val totalLinha: Double = 0.0
)

@Serializable
data class PurchaseOrderApi(
    val id: String = "",
    val fornecedorId: String = "",
    val fornecedorNome: String = "",
    val fornecedorEmail: String? = null,
    val fornecedorTelefone: String? = null,
    val prazoDias: Int = 1,
    val status: String = "draft",
    val criadoPorNome: String? = null,
    val totalEstimado: Double = 0.0,
    val observacoes: String? = null,
    val createdAt: String = "",
    val aprovadoEm: String? = null,
    val enviadoEm: String? = null,
    val recebidoEm: String? = null,
    val itens: List<PurchaseOrderLineApi> = emptyList()
)

@Serializable
data class GeneratePoBody(
    val source: String = "today_sessions"
)

@Serializable
data class GeneratePoResponseApi(
    val createdIds: List<String> = emptyList(),
    val skippedNoSupplier: Int = 0,
    val message: String? = null
)

@Serializable
data class UpdatePoStatusBody(
    val status: String
)

@Serializable
data class ReceiveDeliveryItemBody(
    val produtoId: String,
    val quantidade: Double,
    val modoUnidade: String = "order",
    val dataValidade: String? = null,
    val lote: String? = null,
    val condicao: String = "ok",
    val observacoes: String? = null,
    val atualizarCusto: Boolean = false,
    val novoCustoUnitario: Double? = null
)

@Serializable
data class AnalyzeInvoiceBody(
    val photos: List<AnalyzeShelfPhotoBody>
)

@Serializable
data class AnalyzeInvoiceMatchedLineApi(
    val produtoId: String = "",
    val codigoTag: String = "",
    val nome: String = "",
    val rawDescription: String = "",
    val quantidade: Double = 0.0,
    val modoUnidade: String = "order",
    val unidadePedido: String = "case",
    val unidadeContagem: String = "unit",
    val dataValidade: String? = null,
    val lote: String? = null,
    val condicao: String = "ok",
    val custoAtual: Double? = null,
    val precoNota: Double? = null,
    val confidence: Double = 0.0
)

@Serializable
data class AnalyzeInvoiceUnmatchedLineApi(
    val rawDescription: String = "",
    val quantidade: Double = 0.0,
    val unitLabel: String = "case",
    val dataValidade: String? = null,
    val lote: String? = null,
    val precoNota: Double? = null,
    val confidence: Double = 0.0
)

@Serializable
data class AnalyzeInvoiceResponseApi(
    val model: String = "",
    val latencyMs: Long = 0L,
    val canPurchase: Boolean = false,
    val matchedSupplierId: String? = null,
    val supplierNameRaw: String? = null,
    val deliveryNoteNumber: String? = null,
    val deliveryDate: String? = null,
    val temperatureC: Double? = null,
    val matchedLines: List<AnalyzeInvoiceMatchedLineApi> = emptyList(),
    val unmatchedLines: List<AnalyzeInvoiceUnmatchedLineApi> = emptyList(),
    val warnings: List<String> = emptyList()
)

@Serializable
data class CreateDeliveryBody(
    val fornecedorId: String,
    val pedidoCompraId: String? = null,
    val notaEntrega: String? = null,
    val temperaturaC: Double? = null,
    val observacoes: String? = null,
    val itens: List<ReceiveDeliveryItemBody>
)

@Serializable
data class DeliveryLineApi(
    val id: String = "",
    val produtoId: String = "",
    val codigoTag: String = "",
    val nome: String = "",
    val qtdRecebidaPedido: Double = 0.0,
    val qtdRecebidaContagem: Double = 0.0,
    val unidadeUsada: String = "order",
    val unidadePedido: String = "",
    val unidadeContagem: String = "",
    val dataValidade: String? = null,
    val lote: String? = null,
    val condicao: String = "ok",
    val statusLote: String = "active",
    val observacoes: String? = null
)

@Serializable
data class DeliveryApi(
    val id: String = "",
    val fornecedorId: String = "",
    val fornecedorNome: String = "",
    val pedidoCompraId: String? = null,
    val recebidoPorNome: String? = null,
    val notaEntrega: String? = null,
    val temperaturaC: Double? = null,
    val observacoes: String? = null,
    val recebidoEm: String = "",
    val itens: List<DeliveryLineApi> = emptyList()
)

@Serializable
data class ExpiryBatchApi(
    val id: String = "",
    val recebimentoId: String = "",
    val fornecedorNome: String = "",
    val produtoId: String = "",
    val codigoTag: String = "",
    val nome: String = "",
    val zonaNome: String? = null,
    val qtdRecebidaContagem: Double = 0.0,
    val unidadeContagem: String = "",
    val dataValidade: String = "",
    val daysRemaining: Long = 0L,
    val expiryStatus: String = "ok",
    val lote: String? = null,
    val condicao: String = "ok",
    val statusLote: String = "active"
)

@Serializable
data class UpdateBatchStatusBody(
    val statusLote: String
)

// ==================== HOSPITALITY DTOs ====================

@Serializable
data class HospitalityConfigApi(
    val lojaId: String = "",
    val slug: String = "",
    val publicPath: String = "",
    val antecedenciaMinimaHoras: Int = 24,
    val tituloPortal: String? = null,
    val descricaoPortal: String? = null,
    val itensDevolucaoPadrao: List<String> = emptyList(),
    val ativo: Boolean = true
)

@Serializable
data class UpdateHospitalityConfigBody(
    val slug: String? = null,
    val antecedenciaMinimaHoras: Int = 24,
    val tituloPortal: String? = null,
    val descricaoPortal: String? = null,
    val itensDevolucaoPadrao: List<String> = emptyList(),
    val ativo: Boolean = true
)

@Serializable
data class HospitalityClientApi(
    val id: String = "",
    val organizacaoNome: String = "",
    val contatoNome: String = "",
    val contatoEmail: String = "",
    val contatoTelefone: String? = null,
    val costCentrePadrao: String? = null,
    val notas: String? = null,
    val eventosCount: Int = 0
)

@Serializable
data class UpsertHospitalityClientBody(
    val organizacaoNome: String,
    val contatoNome: String,
    val contatoEmail: String,
    val contatoTelefone: String? = null,
    val costCentrePadrao: String? = null,
    val notas: String? = null
)

@Serializable
data class HospitalityPackageApi(
    val id: String = "",
    val tipo: String = "package",
    val nome: String = "",
    val descricao: String? = null,
    val categoria: String = "Catering",
    val preco: Double = 0.0,
    val minimoPessoas: Int = 5,
    val duracaoPadraoMin: Int = 120,
    val itensInclusos: List<String> = emptyList(),
    val equipamentosRetorno: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val envolveCozinha: Boolean = false,
    val ativo: Boolean = true,
    val ordem: Int = 0
)

@Serializable
data class UpsertHospitalityPackageBody(
    val tipo: String = "package",
    val nome: String,
    val descricao: String? = null,
    val categoria: String = "Catering",
    val preco: Double = 0.0,
    val minimoPessoas: Int = 5,
    val duracaoPadraoMin: Int = 120,
    val itensInclusos: List<String> = emptyList(),
    val equipamentosRetorno: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val envolveCozinha: Boolean = false,
    val ativo: Boolean = true,
    val ordem: Int = 0
)

@Serializable
data class HospitalityEventItemApi(
    val id: String? = null,
    val pacoteId: String? = null,
    val tipo: String = "package",
    val nome: String = "",
    val quantidade: Int = 1,
    val precoUnitario: Double = 0.0,
    val subtotal: Double = 0.0,
    val observacao: String? = null
)

@Serializable
data class HospitalityMessageApi(
    val id: String = "",
    val canal: String = "internal_prep",
    val autorTipo: String = "",
    val autorNome: String = "",
    val mensagem: String = "",
    val createdAt: String = ""
)

@Serializable
data class HospitalityEventApi(
    val id: String = "",
    val lojaId: String = "",
    val codigo: String = "",
    val tokenAcompanhamento: String = "",
    val trackPath: String = "",
    val clienteB2bId: String? = null,
    val organizacaoNome: String = "",
    val contatoNome: String = "",
    val contatoEmail: String = "",
    val contatoTelefone: String? = null,
    val costCentrePo: String? = null,
    val tituloEvento: String = "",
    val dataEvento: String = "",
    val horaInicio: String = "",
    val horaFim: String? = null,
    val horaRecolhimento: String? = null,
    val localSala: String = "",
    val quantidadePessoas: Int = 10,
    val pacoteId: String? = null,
    val pacoteNome: String? = null,
    val sobMedida: Boolean = false,
    val status: String = "quote_requested",
    val subtotal: Double = 0.0,
    val ajusteValor: Double = 0.0,
    val taxaEntregaMontagem: Double = 0.0,
    val totalFinal: Double = 0.0,
    val pagamentoStatus: String = "unbilled",
    val pagamentoMetodo: String = "b2b_invoice",
    val faturaReferencia: String? = null,
    val envolveCozinha: Boolean = false,
    val alergenosEvento: List<String> = emptyList(),
    val restricoesDieteticas: List<String> = emptyList(),
    val observacoesCliente: String? = null,
    val respostaGerente: String? = null,
    val notasCozinhaChef: String? = null,
    val equipamentosRetorno: List<String> = emptyList(),
    val equipamentosRecolhidos: Boolean = false,
    val criadoPorCliente: Boolean = true,
    val responsavelId: String? = null,
    val responsavelNome: String? = null,
    val createdAt: String = "",
    val itens: List<HospitalityEventItemApi> = emptyList(),
    val mensagens: List<HospitalityMessageApi> = emptyList()
)

@Serializable
data class HospitalitySummaryApi(
    val pendingQuotes: Int = 0,
    val quotesSent: Int = 0,
    val todayEvents: Int = 0,
    val upcomingEvents: Int = 0,
    val awaitingCollection: Int = 0,
    val unbilledTotal: Double = 0.0
)

@Serializable
data class HospitalityDashboardApi(
    val storeName: String = "",
    val currency: String = "GBP",
    val currencySymbol: String = "£",
    val language: String = "en-GB",
    val isManager: Boolean = false,
    val summary: HospitalitySummaryApi = HospitalitySummaryApi(),
    val config: HospitalityConfigApi = HospitalityConfigApi(),
    val packages: List<HospitalityPackageApi> = emptyList(),
    val clients: List<HospitalityClientApi> = emptyList(),
    val events: List<HospitalityEventApi> = emptyList(),
    val validAllergens: List<String> = emptyList()
)

@Serializable
data class PublicRequestExtraItemBody(
    val pacoteId: String,
    val quantidade: Int = 1
)

@Serializable
data class CreateInternalHospitalityEventBody(
    val organizacaoNome: String,
    val contatoNome: String,
    val contatoEmail: String,
    val contatoTelefone: String? = null,
    val costCentrePo: String? = null,
    val clienteB2bId: String? = null,
    val tituloEvento: String,
    val dataEvento: String,
    val horaInicio: String,
    val horaFim: String? = null,
    val horaRecolhimento: String? = null,
    val localSala: String,
    val quantidadePessoas: Int = 10,
    val pacoteId: String? = null,
    val sobMedida: Boolean = false,
    val status: String = "confirmed",
    val envolveCozinha: Boolean = false,
    val extras: List<PublicRequestExtraItemBody> = emptyList(),
    val customItems: List<HospitalityEventItemApi> = emptyList(),
    val ajusteValor: Double = 0.0,
    val taxaEntregaMontagem: Double = 0.0,
    val alergenosEvento: List<String> = emptyList(),
    val restricoesDieteticas: List<String> = emptyList(),
    val equipamentosRetorno: List<String> = emptyList(),
    val observacoesCliente: String? = null,
    val respostaGerente: String? = null,
    val notasCozinhaChef: String? = null
)

@Serializable
data class UpdateHospitalityQuoteBody(
    val status: String? = null,
    val itens: List<HospitalityEventItemApi>? = null,
    val ajusteValor: Double = 0.0,
    val taxaEntregaMontagem: Double = 0.0,
    val envolveCozinha: Boolean? = null,
    val respostaGerente: String? = null,
    val notasCozinhaChef: String? = null,
    val equipamentosRetorno: List<String>? = null,
    val costCentrePo: String? = null,
    val horaRecolhimento: String? = null
)

@Serializable
data class UpdateHospitalityStatusBody(
    val status: String? = null,
    val equipamentosRecolhidos: Boolean? = null,
    val notasCozinhaChef: String? = null,
    val assumeOwnership: Boolean = false
)

@Serializable
data class UpdateHospitalityBillingBody(
    val pagamentoStatus: String,
    val pagamentoMetodo: String = "b2b_invoice",
    val faturaReferencia: String? = null,
    val costCentrePo: String? = null
)

@Serializable
data class HospitalityMessageBody(
    val mensagem: String,
    val canal: String = "internal_prep"
)
