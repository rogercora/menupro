package com.menupro.server.plugins

import io.ktor.server.application.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class RealtimeEvent(
    val type: String,
    val lojaId: String,
    val payload: Map<String, String> = emptyMap(),
    val timestamp: Long = System.currentTimeMillis()
)

@Serializable
data class IncomingWsMessage(
    val type: String,
    val payload: Map<String, String> = emptyMap()
)

data class ConnectedSession(
    val id: String,
    val userId: String,
    val lojaId: String,
    val perfil: String,
    val session: DefaultWebSocketServerSession
)

object RealtimeHub {
    private val sessions = ConcurrentHashMap<String, ConnectedSession>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun register(connection: ConnectedSession) {
        sessions[connection.id] = connection
    }

    fun unregister(connectionId: String) {
        sessions.remove(connectionId)
    }

    fun connectionCount(): Int = sessions.size

    suspend fun broadcast(
        lojaId: String,
        event: RealtimeEvent,
        targetRoles: Set<String>? = null
    ) {
        val text = json.encodeToString(event)
        val targets = sessions.values.filter { conn ->
            conn.lojaId == lojaId && (targetRoles == null || conn.perfil in targetRoles)
        }

        targets.forEach { conn ->
            try {
                conn.session.send(Frame.Text(text))
            } catch (_: Exception) {
                sessions.remove(conn.id)
            }
        }
    }
}

fun Application.configureWebSockets() {
    install(WebSockets) {
        pingPeriod = Duration.ofSeconds(15)
        timeout = Duration.ofSeconds(30)
        maxFrameSize = Long.MAX_VALUE
        masking = false
    }
}

fun Route.realtimeRoutes() {
    val wsJson = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    webSocket("/ws") {
        // Security: never accept long-lived JWT in query string (?token=).
        // Accept either Authorization: Bearer <jwt> (native Android/OkHttp)
        // or single-use short-lived ?ticket=<ticket> (from POST /api/auth/ws-ticket for Web/PWA).
        val authHeader = call.request.headers["Authorization"]
        val bearerToken = authHeader?.removePrefix("Bearer ")?.trim()?.takeIf { it.isNotBlank() }
        val ticketParam = call.request.queryParameters["ticket"]?.trim()?.takeIf { it.isNotBlank() }

        val authData = when {
            bearerToken != null -> {
                val decoded = try {
                    JWTConfig.getVerifier().verify(bearerToken)
                } catch (_: Exception) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Token inválido ou expirado"))
                    return@webSocket
                }
                val jti = decoded.id.orEmpty()
                if (SessionSecurityGuard.isJtiRevoked(jti)) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Sessão revogada"))
                    return@webSocket
                }
                WsTicketData(
                    userId = decoded.getClaim("userId").asString().orEmpty(),
                    lojaId = decoded.getClaim("lojaId").asString().orEmpty(),
                    perfil = decoded.getClaim("perfil").asString().orEmpty(),
                    nome = decoded.getClaim("nome").asString().orEmpty(),
                    jti = jti,
                    expiresAtMs = decoded.expiresAt?.time ?: 0L
                )
            }
            ticketParam != null -> {
                val consumed = WsTicketStore.consume(ticketParam)
                if (consumed == null || SessionSecurityGuard.isJtiRevoked(consumed.jti)) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Ticket inválido ou expirado"))
                    return@webSocket
                }
                consumed
            }
            else -> {
                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Autenticação obrigatória (header Authorization ou ticket)"))
                return@webSocket
            }
        }

        val userUuid = runCatching { UUID.fromString(authData.userId) }.getOrNull()
        val lojaUuid = runCatching { UUID.fromString(authData.lojaId) }.getOrNull()

        if (userUuid == null || lojaUuid == null || authData.perfil !in VALID_PERFIS) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Claims inválidos"))
            return@webSocket
        }

        if (!SessionSecurityGuard.isUserAndStoreActive(userUuid, lojaUuid, authData.perfil)) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Usuário ou loja inativos"))
            return@webSocket
        }

        val connectionId = UUID.randomUUID().toString()
        val connection = ConnectedSession(
            id = connectionId,
            userId = authData.userId,
            lojaId = authData.lojaId,
            perfil = authData.perfil,
            session = this
        )
        RealtimeHub.register(connection)

        try {
            val welcome = RealtimeEvent(
                type = "connected",
                lojaId = authData.lojaId,
                payload = mapOf(
                    "userId" to authData.userId,
                    "perfil" to authData.perfil,
                    "connections" to RealtimeHub.connectionCount().toString()
                )
            )
            send(Frame.Text(wsJson.encodeToString(welcome)))

            for (frame in incoming) {
                if (frame is Frame.Text) {
                    val text = frame.readText()
                    if (text.equals("ping", ignoreCase = true)) {
                        send(Frame.Text(wsJson.encodeToString(RealtimeEvent(type = "pong", lojaId = authData.lojaId))))
                        continue
                    }

                    val incomingMsg = try {
                        wsJson.decodeFromString<IncomingWsMessage>(text)
                    } catch (_: Exception) {
                        null
                    }

                    when (incomingMsg?.type) {
                        "ping" -> {
                            send(Frame.Text(wsJson.encodeToString(RealtimeEvent(type = "pong", lojaId = authData.lojaId))))
                        }
                        "waiter_call", "security_alert" -> {
                            RealtimeHub.broadcast(
                                lojaId = authData.lojaId,
                                event = RealtimeEvent(
                                    type = incomingMsg.type,
                                    lojaId = authData.lojaId,
                                    payload = incomingMsg.payload + ("senderId" to authData.userId)
                                ),
                                targetRoles = setOf("garcom", "gerente", "admin")
                            )
                        }
                    }
                }
            }
        } finally {
            RealtimeHub.unregister(connectionId)
        }
    }
}
