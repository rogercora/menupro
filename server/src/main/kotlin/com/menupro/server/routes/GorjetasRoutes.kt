package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Gorjetas
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.sql.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Serializable
data class GarcomTipDTO(
    val id: String,
    val nome: String
)

@Serializable
data class GorjetaPoolDTO(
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
data class GorjetasOverviewDTO(
    val hoje: GorjetaPoolDTO,
    val historico: List<GorjetaPoolDTO>,
    val garconsAtivos: List<GarcomTipDTO>
)

@Serializable
data class DistribuirGorjetasRequest(
    val dataReferencia: String? = null
)

private val tipsJson = Json { ignoreUnknownKeys = true }

fun Route.gorjetasRoutes() {
    authenticate("auth-jwt") {
        route("/api/gorjetas") {

            // GET /api/gorjetas - Current day tip pool, active waiters and recent history
            get {
                val principal = call.requireRoles("garcom", "caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val overview = dbQuery {
                        val hoje = LocalDate.now()
                        val garcons = Usuarios.selectAll()
                            .where {
                                (Usuarios.lojaId eq lojaUuid) and
                                    (Usuarios.perfil eq "garcom") and
                                    (Usuarios.ativo eq true)
                            }
                            .orderBy(Usuarios.nome, SortOrder.ASC)
                            .map { GarcomTipDTO(id = it[Usuarios.id].value.toString(), nome = it[Usuarios.nome]) }

                        val rows = Gorjetas.selectAll()
                            .where { Gorjetas.lojaId eq lojaUuid }
                            .orderBy(Gorjetas.dataReferencia, SortOrder.DESC)
                            .limit(30)
                            .map { row ->
                                GorjetaPoolDTO(
                                    id = row[Gorjetas.id].value.toString(),
                                    dataReferencia = row[Gorjetas.dataReferencia].toString(),
                                    turno = row[Gorjetas.turno] ?: "geral",
                                    valorTotalRecebido = row[Gorjetas.valorTotalRecebido].toDouble(),
                                    quantidadeGarcons = row[Gorjetas.quantidadeGarcons],
                                    valorPorGarcom = row[Gorjetas.valorPorGarcom].toDouble(),
                                    distribuido = row[Gorjetas.distribuido],
                                    horaDistribuicao = row[Gorjetas.horaDistribuicao]?.toString()
                                )
                            }

                        val poolHoje = rows.firstOrNull { it.dataReferencia == hoje.toString() && it.turno == "geral" }
                            ?: GorjetaPoolDTO(
                                dataReferencia = hoje.toString(),
                                turno = "geral",
                                valorTotalRecebido = 0.0,
                                quantidadeGarcons = garcons.size,
                                valorPorGarcom = 0.0,
                                distribuido = false
                            )

                        GorjetasOverviewDTO(
                            hoje = poolHoje,
                            historico = rows,
                            garconsAtivos = garcons
                        )
                    }

                    call.respond(ApiResponse(success = true, data = overview))
                } catch (e: Exception) {
                    call.application.log.error("Error loading tips overview", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<GorjetasOverviewDTO>(success = false, error = "Erro ao carregar gorjetas")
                    )
                }
            }

            // POST /api/gorjetas/distribuir - Distribute daily tip pool equally among active waiters
            post("/distribuir") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()

                try {
                    val body = runCatching { call.receive<DistribuirGorjetasRequest>() }.getOrNull()
                    val targetDate = body?.dataReferencia?.takeIf { it.isNotBlank() }?.let {
                        runCatching { LocalDate.parse(it) }.getOrNull()
                            ?: return@post call.respond(
                                HttpStatusCode.BadRequest,
                                ApiResponse<GorjetaPoolDTO>(success = false, error = "Data inválida. Use AAAA-MM-DD.")
                            )
                    } ?: LocalDate.now()

                    val outcome = dbQuery {
                        val poolRow = Gorjetas.selectAll()
                            .where {
                                (Gorjetas.lojaId eq lojaUuid) and
                                    (Gorjetas.dataReferencia eq targetDate) and
                                    (Gorjetas.turno eq "geral")
                            }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to null

                        val garcons = Usuarios.selectAll()
                            .where {
                                (Usuarios.lojaId eq lojaUuid) and
                                    (Usuarios.perfil eq "garcom") and
                                    (Usuarios.ativo eq true)
                            }
                            .orderBy(Usuarios.nome, SortOrder.ASC)
                            .map { GarcomTipDTO(id = it[Usuarios.id].value.toString(), nome = it[Usuarios.nome]) }

                        val total = poolRow[Gorjetas.valorTotalRecebido].setScale(2, RoundingMode.HALF_UP)
                        val count = garcons.size
                        val perWaiter = if (count > 0) {
                            total.divide(BigDecimal.valueOf(count.toLong()), 2, RoundingMode.HALF_UP)
                        } else {
                            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                        }
                        val now = Instant.now()

                        Gorjetas.update({ Gorjetas.id eq poolRow[Gorjetas.id].value }) {
                            it[quantidadeGarcons] = count
                            it[valorPorGarcom] = perWaiter
                            it[distribuido] = true
                            it[horaDistribuicao] = now
                            it[distribuidoPor] = userUuid
                            it[garconsTurnoJson] = tipsJson.encodeToString(garcons)
                        }

                        HttpStatusCode.OK to GorjetaPoolDTO(
                            id = poolRow[Gorjetas.id].value.toString(),
                            dataReferencia = targetDate.toString(),
                            turno = "geral",
                            valorTotalRecebido = total.toDouble(),
                            quantidadeGarcons = count,
                            valorPorGarcom = perWaiter.toDouble(),
                            distribuido = true,
                            horaDistribuicao = now.toString()
                        )
                    }

                    val (status, dto) = outcome
                    if (status != HttpStatusCode.OK || dto == null) {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ApiResponse<GorjetaPoolDTO>(success = false, error = "Nenhuma gorjeta registrada para $targetDate")
                        )
                    } else {
                        call.respond(
                            ApiResponse(
                                success = true,
                                data = dto,
                                message = "Gorjetas distribuídas com sucesso!"
                            )
                        )
                    }
                } catch (e: Exception) {
                    call.application.log.error("Error distributing tips", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<GorjetaPoolDTO>(success = false, error = "Erro ao distribuir gorjetas")
                    )
                }
            }
        }
    }
}

