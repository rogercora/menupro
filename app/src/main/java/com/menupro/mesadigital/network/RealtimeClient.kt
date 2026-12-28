package com.menupro.mesadigital.network

import com.menupro.mesadigital.BuildConfig
import com.menupro.mesadigital.data.local.AuthDataStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class RealtimeEvent(
    val type: String,
    val lojaId: String = "",
    val payload: Map<String, String> = emptyMap(),
    val timestamp: Long = 0L
)

@Serializable
private data class OutgoingWsMessage(
    val type: String,
    val payload: Map<String, String> = emptyMap()
)

@Singleton
class RealtimeClient @Inject constructor(
    private val authDataStore: AuthDataStore,
    private val apiClient: ApiClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    private val client = HttpClient(OkHttp) {
        install(WebSockets) {
            pingIntervalMillis = 15_000L
        }
    }

    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<RealtimeEvent> = _events.asSharedFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private var connectionJob: Job? = null
    @Volatile
    private var activeSession: DefaultClientWebSocketSession? = null

    @Volatile
    private var customBaseUrl: String? = null

    fun setCustomServerUrl(url: String?) {
        customBaseUrl = url?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
    }

    private suspend fun buildWsUrl(): String {
        val stored = customBaseUrl ?: authDataStore.getCustomServerUrl()
        val base = (stored?.takeIf { it.isNotBlank() } ?: BuildConfig.API_BASE_URL).trim().trimEnd('/')
        val wsBase = when {
            base.startsWith("https://", ignoreCase = true) -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://", ignoreCase = true) -> "ws://" + base.removePrefix("http://")
            else -> "ws://$base"
        }
        return "$wsBase/ws"
    }

    @Synchronized
    fun connect() {
        if (connectionJob?.isActive == true) {
            return
        }

        connectionJob = scope.launch {
            var backoffMs = 2_000L
            while (isActive) {
                var token = authDataStore.getToken()
                if (token.isNullOrBlank()) {
                    _isConnected.value = false
                    break
                }

                try {
                    val wsUrl = buildWsUrl()
                    Timber.d("Connecting WebSocket to server...")
                    client.webSocket(
                        urlString = wsUrl,
                        request = {
                            header(HttpHeaders.Authorization, "Bearer $token")
                        }
                    ) {
                        activeSession = this
                        _isConnected.value = true
                        backoffMs = 2_000L
                        Timber.d("WebSocket connected")

                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                val raw = frame.readText()
                                try {
                                    val event = json.decodeFromString<RealtimeEvent>(raw)
                                    if (event.type != "pong") {
                                        _events.emit(event)
                                    }
                                } catch (e: Exception) {
                                    Timber.w(e, "Failed to parse WS event: $raw")
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Timber.w(e, "WebSocket disconnected, attempting refresh before retry in ${backoffMs}ms")
                    val msg = e.message.orEmpty()
                    if (msg.contains("401") || msg.contains("VIOLATED_POLICY", ignoreCase = true) ||
                        msg.contains("expirado", ignoreCase = true) || msg.contains("inválido", ignoreCase = true)
                    ) {
                        token = apiClient.tryRefreshAccessToken()
                    }
                } finally {
                    activeSession = null
                    _isConnected.value = false
                }

                if (!isActive) break
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(15_000L)
            }
        }
    }

    @Synchronized
    fun disconnect() {
        val job = connectionJob
        connectionJob = null
        val session = activeSession
        activeSession = null
        _isConnected.value = false

        scope.launch {
            try {
                session?.close()
            } catch (_: Exception) {
                // Ignore close error
            }
            job?.cancel()
        }
    }

    fun sendEvent(type: String, payload: Map<String, String> = emptyMap()) {
        val session = activeSession
        if (session == null || !_isConnected.value) {
            Timber.w("WebSocket offline; cannot send event '$type'")
            return
        }
        scope.launch {
            try {
                val encoded = json.encodeToString(OutgoingWsMessage(type = type, payload = payload))
                session.send(Frame.Text(encoded))
            } catch (e: Exception) {
                Timber.w(e, "Failed to send WS event '$type'")
            }
        }
    }
}
