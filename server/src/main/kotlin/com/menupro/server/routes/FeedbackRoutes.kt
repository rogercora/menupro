package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.FeedbackPedido
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.requireModuleEnabled
import com.menupro.server.plugins.requireRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

@Serializable
data class CreateFeedbackRequest(
    val nota: Int,
    val comentario: String? = null,
    val clienteNome: String? = null,
    val clienteTelefone: String? = null
)

@Serializable
data class FeedbackItemDTO(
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
data class FeedbackSummaryDTO(
    val mediaNotas: Double = 0.0,
    val totalAvaliacoes: Int = 0,
    val distribuicao: Map<Int, Int> = emptyMap(),
    val feedbacks: List<FeedbackItemDTO> = emptyList()
)

private val feedbackDateFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault())

fun Route.feedbackRoutes() {
    authenticate("auth-jwt") {
        // POST /api/pedidos/{id}/feedback - Submit post-payment customer rating (upsert per order)
        post("/api/pedidos/{id}/feedback") {
            val principal = call.requireRoles("cliente_mesa", "garcom", "caixa", "gerente", "admin") ?: return@post
            if (!call.requireModuleEnabled(principal, "avaliacoes")) return@post
            val lojaUuid = UUID.fromString(principal.getLojaId())
            val pedidoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "pedidoId inválido")
                )

            try {
                val request = call.receive<CreateFeedbackRequest>()
                if (request.nota !in 1..5) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "A nota deve ser entre 1 e 5")
                    )
                    return@post
                }

                val saved = dbQuery {
                    val pedidoRow = Pedidos.selectAll()
                        .where { (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }
                        .singleOrNull()
                        ?: return@dbQuery null

                    val existing = FeedbackPedido.selectAll()
                        .where { (FeedbackPedido.lojaId eq lojaUuid) and (FeedbackPedido.pedidoId eq pedidoUuid) }
                        .singleOrNull()

                    val feedbackId = existing?.get(FeedbackPedido.id)?.value ?: UUID.randomUUID()
                    val nome = request.clienteNome?.trim()?.takeIf { it.isNotBlank() }
                        ?: pedidoRow[Pedidos.clienteNome]
                    val comentario = request.comentario?.trim()?.takeIf { it.isNotBlank() }
                    val telefone = request.clienteTelefone?.trim()?.takeIf { it.isNotBlank() }

                    if (existing == null) {
                        FeedbackPedido.insert {
                            it[id] = feedbackId
                            it[lojaId] = lojaUuid
                            it[pedidoId] = pedidoUuid
                            it[nota] = request.nota
                            it[FeedbackPedido.comentario] = comentario
                            it[clienteNome] = nome
                            it[clienteTelefone] = telefone
                            it[createdAt] = Instant.now()
                        }
                    } else {
                        FeedbackPedido.update({ FeedbackPedido.id eq feedbackId }) {
                            it[nota] = request.nota
                            it[FeedbackPedido.comentario] = comentario
                            it[clienteNome] = nome
                            it[clienteTelefone] = telefone
                        }
                    }
                    feedbackId to pedidoRow[Pedidos.numeroPedido]
                } ?: return@post call.respond(
                    HttpStatusCode.NotFound,
                    ApiResponse<Map<String, String>>(success = false, error = "Pedido não encontrado")
                )

                val (feedbackId, numeroPedido) = saved
                RealtimeHub.broadcast(
                    lojaId = lojaUuid.toString(),
                    event = RealtimeEvent(
                        type = "feedback_received",
                        lojaId = lojaUuid.toString(),
                        payload = mapOf(
                            "feedbackId" to feedbackId.toString(),
                            "pedidoId" to pedidoUuid.toString(),
                            "numeroPedido" to numeroPedido.toString(),
                            "nota" to request.nota.toString()
                        )
                    ),
                    targetRoles = setOf("gerente", "admin")
                )

                call.respond(
                    HttpStatusCode.Created,
                    ApiResponse(
                        success = true,
                        data = mapOf("id" to feedbackId.toString()),
                        message = "Obrigado pela sua avaliação!"
                    )
                )
            } catch (e: Exception) {
                call.application.log.error("Error submitting feedback", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = "Erro ao enviar avaliação")
                )
            }
        }

        // GET /api/feedback - Feedback summary for manager/admin
        get("/api/feedback") {
            val principal = call.requireRoles("gerente", "admin") ?: return@get
            if (!call.requireModuleEnabled(principal, "avaliacoes")) return@get
            val lojaUuid = UUID.fromString(principal.getLojaId())

            try {
                val summary = dbQuery {
                    val rows = FeedbackPedido
                        .leftJoin(Pedidos, { FeedbackPedido.pedidoId }, { Pedidos.id })
                        .leftJoin(Mesas, { Pedidos.mesaId }, { Mesas.id })
                        .selectAll()
                        .where { FeedbackPedido.lojaId eq lojaUuid }
                        .orderBy(FeedbackPedido.createdAt, SortOrder.DESC)
                        .limit(100)
                        .toList()

                    if (rows.isEmpty()) {
                        return@dbQuery FeedbackSummaryDTO(
                            mediaNotas = 0.0,
                            totalAvaliacoes = 0,
                            distribuicao = (1..5).associateWith { 0 },
                            feedbacks = emptyList()
                        )
                    }

                    val total = rows.size
                    val avg = BigDecimal.valueOf(rows.sumOf { it[FeedbackPedido.nota] }.toDouble() / total)
                        .setScale(1, RoundingMode.HALF_UP)
                        .toDouble()
                    val dist = (1..5).associateWith { star -> rows.count { it[FeedbackPedido.nota] == star } }

                    val items = rows.map { row ->
                        FeedbackItemDTO(
                            id = row[FeedbackPedido.id].value.toString(),
                            pedidoId = row[FeedbackPedido.pedidoId].toString(),
                            numeroPedido = row.getOrNull(Pedidos.numeroPedido),
                            mesaNumero = row.getOrNull(Mesas.numero),
                            nota = row[FeedbackPedido.nota],
                            comentario = row[FeedbackPedido.comentario],
                            clienteNome = row[FeedbackPedido.clienteNome],
                            createdAt = feedbackDateFormatter.format(row[FeedbackPedido.createdAt])
                        )
                    }

                    FeedbackSummaryDTO(
                        mediaNotas = avg,
                        totalAvaliacoes = total,
                        distribuicao = dist,
                        feedbacks = items
                    )
                }

                call.respond(ApiResponse(success = true, data = summary))
            } catch (e: Exception) {
                call.application.log.error("Error loading feedback summary", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<FeedbackSummaryDTO>(success = false, error = "Erro ao carregar avaliações")
                )
            }
        }
    }
}

