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
        val authHeader = call.request.headers["Authorization"]
        val bearerToken = authHeader?.removePrefix("Bearer ")?.trim()?.takeIf { it.isNotBlank() }
        val queryToken = call.request.queryParameters["token"]?.trim()?.takeIf { it.isNotBlank() }
        val rawToken = bearerToken ?: queryToken

        if (rawToken == null) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Token obrigatório"))
            return@webSocket
        }

        val decoded = try {
            JWTConfig.getVerifier().verify(rawToken)
        } catch (_: Exception) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Token inválido ou expirado"))
            return@webSocket
        }

        val userId = decoded.getClaim("userId").asString().orEmpty()
        val lojaId = decoded.getClaim("lojaId").asString().orEmpty()
        val perfil = decoded.getClaim("perfil").asString().orEmpty()

        if (userId.isBlank() || lojaId.isBlank() || perfil !in VALID_PERFIS) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Claims inválidos"))
            return@webSocket
        }

        val connectionId = UUID.randomUUID().toString()
        val connection = ConnectedSession(
            id = connectionId,
            userId = userId,
            lojaId = lojaId,
            perfil = perfil,
            session = this
        )
        RealtimeHub.register(connection)

        try {
            val welcome = RealtimeEvent(
                type = "connected",
                lojaId = lojaId,
                payload = mapOf(
                    "userId" to userId,
                    "perfil" to perfil,
                    "connections" to RealtimeHub.connectionCount().toString()
                )
            )
            send(Frame.Text(wsJson.encodeToString(welcome)))

            for (frame in incoming) {
                if (frame is Frame.Text) {
                    val text = frame.readText()
                    if (text.equals("ping", ignoreCase = true)) {
                        send(Frame.Text(wsJson.encodeToString(RealtimeEvent(type = "pong", lojaId = lojaId))))
                        continue
                    }

                    val incomingMsg = try {
                        wsJson.decodeFromString<IncomingWsMessage>(text)
                    } catch (_: Exception) {
                        null
                    }

                    when (incomingMsg?.type) {
                        "ping" -> {
                            send(Frame.Text(wsJson.encodeToString(RealtimeEvent(type = "pong", lojaId = lojaId))))
                        }
                        "waiter_call", "security_alert" -> {
                            RealtimeHub.broadcast(
                                lojaId = lojaId,
                                event = RealtimeEvent(
                                    type = incomingMsg.type,
                                    lojaId = lojaId,
                                    payload = incomingMsg.payload + ("senderId" to userId)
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

