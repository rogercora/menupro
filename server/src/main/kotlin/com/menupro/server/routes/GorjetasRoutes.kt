package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.ConfiguracoesSistema
import com.menupro.server.database.tables.Gorjetas
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pagamentos
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireModule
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.sql.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

@Serializable
data class GarcomTipDTO(
    val id: String,
    val nome: String
)

@Serializable
data class RateioFuncionarioDTO(
    val id: String,
    val nome: String,
    val perfil: String = "garcom",
    val valor: Double = 0.0
)

@Serializable
data class RateioItemRequest(
    val usuarioId: String,
    val valor: Double? = null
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
    val dataReferencia: String? = null,
    val participantes: List<RateioItemRequest>? = null
)

@Serializable
data class FuncionarioElegivelDTO(
    val id: String,
    val nome: String,
    val perfil: String,
    val recebeGorjeta: Boolean = false,
    val valorPrevistoPendente: Double = 0.0
)

@Serializable
data class AtualizarParticipantesGorjetaRequest(
    val usuarioIds: List<String>
)

@Serializable
data class FuncionarioGorjetaDiaDTO(
    val dataReferencia: String,
    val valor: Double
)

@Serializable
data class FuncionarioGorjetaResumoDTO(
    val id: String,
    val nome: String,
    val perfil: String,
    val totalRecebido: Double,
    val diasParticipados: Int,
    val mediaPorDia: Double,
    val detalhes: List<FuncionarioGorjetaDiaDTO>
)

@Serializable
data class GorjetaDiaDetalheDTO(
    val id: String,
    val dataReferencia: String,
    val turno: String,
    val valorTotalRecebido: Double,
    val quantidadeParticipantes: Int,
    val valorMedioPorPessoa: Double,
    val distribuido: Boolean,
    val horaDistribuicao: String? = null,
    val distribuidoPorNome: String? = null,
    val participantes: List<RateioFuncionarioDTO> = emptyList()
)

@Serializable
data class GorjetaEntradaDTO(
    val pagamentoId: String,
    val pedidoId: String,
    val numeroPedido: Int,
    val mesaNumero: Int? = null,
    val clienteNome: String? = null,
    val forma: String,
    val valorGorjeta: Double,
    val valorTotalCobrado: Double,
    val dataHora: String
)

@Serializable
data class GorjetasRelatorioDTO(
    val periodo: String,
    val gorjetaPadraoSugerida: Int = 10,
    val totalArrecadado: Double = 0.0,
    val totalDistribuido: Double = 0.0,
    val totalPendente: Double = 0.0,
    val diasComGorjeta: Int = 0,
    val funcionariosElegiveis: List<FuncionarioElegivelDTO> = emptyList(),
    val resumoPorFuncionario: List<FuncionarioGorjetaResumoDTO> = emptyList(),
    val dias: List<GorjetaDiaDetalheDTO> = emptyList(),
    val entradas: List<GorjetaEntradaDTO> = emptyList()
)

@Serializable
data class AtualizarGorjetaConfigRequest(
    val gorjetaPadraoSugerida: Int
)

private const val TIP_PARTICIPANTS_KEY = "gorjeta_participantes_ids"
private fun tipsDateTimeFmt(zone: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(zone)
private val tipsJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private fun parseTipsJsonObject(raw: String?): JsonObject {
    if (raw.isNullOrBlank()) return JsonObject(emptyMap())
    return runCatching { tipsJson.parseToJsonElement(raw).jsonObject }
        .getOrDefault(JsonObject(emptyMap()))
}

fun getConfiguredTipParticipantIds(lojaUuid: UUID): Set<String>? {
    val cfgRow = ConfiguracoesSistema.selectAll()
        .where { ConfiguracoesSistema.lojaId eq lojaUuid }
        .singleOrNull()
        ?: return null
    val jsonObj = parseTipsJsonObject(cfgRow[ConfiguracoesSistema.integracoesJson])
    val elem = jsonObj[TIP_PARTICIPANTS_KEY] ?: return null
    return runCatching {
        elem.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() } }.toSet()
    }.getOrNull()
}

fun resolveActiveTipParticipants(lojaUuid: UUID): List<ResultRow> {
    val configuredIds = getConfiguredTipParticipantIds(lojaUuid)
    val activeStaff = Usuarios.selectAll()
        .where {
            (Usuarios.lojaId eq lojaUuid) and
                (Usuarios.ativo eq true) and
                (Usuarios.perfil neq "cliente_mesa")
        }
        .orderBy(Usuarios.nome, SortOrder.ASC)
        .toList()

    return if (configuredIds != null) {
        activeStaff.filter { it[Usuarios.id].value.toString() in configuredIds }
    } else {
        activeStaff.filter { it[Usuarios.perfil] == "garcom" }
    }
}

fun saveConfiguredTipParticipantIds(
    lojaUuid: UUID,
    ids: Set<String>,
    updatedBy: UUID?,
    actorNome: String?,
    actorPerfil: String?
) {
    val now = Instant.now()
    val existing = ConfiguracoesSistema.selectAll()
        .where { ConfiguracoesSistema.lojaId eq lojaUuid }
        .singleOrNull()
    val existingObj = parseTipsJsonObject(existing?.get(ConfiguracoesSistema.integracoesJson))
    val updatedMap = existingObj.toMutableMap().apply {
        put(TIP_PARTICIPANTS_KEY, JsonArray(ids.sorted().map { JsonPrimitive(it) }))
    }
    val updatedJson = tipsJson.encodeToString(JsonObject(updatedMap))

    if (existing == null) {
        ConfiguracoesSistema.insert {
            it[lojaId] = lojaUuid
            it[integracoesJson] = updatedJson
            it[updatedAt] = now
            it[updatedPor] = updatedBy
        }
    } else {
        ConfiguracoesSistema.update({ ConfiguracoesSistema.lojaId eq lojaUuid }) {
            it[integracoesJson] = updatedJson
            it[updatedAt] = now
            it[updatedPor] = updatedBy
        }
    }

    // Keep today's un-distributed pool preview count synced with configured team
    val hoje = LocalDate.now(loadStoreZone(lojaUuid))
    val todayPool = Gorjetas.selectAll()
        .where {
            (Gorjetas.lojaId eq lojaUuid) and
                (Gorjetas.dataReferencia eq hoje) and
                (Gorjetas.turno eq "geral") and
                (Gorjetas.distribuido eq false)
        }
        .singleOrNull()
    if (todayPool != null) {
        val activeCount = resolveActiveTipParticipants(lojaUuid).size
        val poolTotal = todayPool[Gorjetas.valorTotalRecebido]
        val perPerson = if (activeCount > 0) {
            poolTotal.divide(BigDecimal.valueOf(activeCount.toLong()), 2, RoundingMode.HALF_UP)
        } else BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        Gorjetas.update({ Gorjetas.id eq todayPool[Gorjetas.id].value }) {
            it[quantidadeGarcons] = activeCount
            it[valorPorGarcom] = perPerson
        }
    }

    Auditoria.insert {
        it[lojaId] = lojaUuid
        it[tipo] = "update"
        it[tabelaAfetada] = "configuracoes_sistema"
        it[usuarioId] = updatedBy
        it[usuarioNome] = actorNome
        it[perfilUsuario] = actorPerfil?.takeIf { p -> p.isNotBlank() }
        it[descricao] = "Participantes fixos de gorjetas atualizados (${ids.size} funcionário(s))."
        it[createdAt] = now
    }
}

fun setUserTipEligibility(
    lojaUuid: UUID,
    userId: String,
    receivesTips: Boolean,
    updatedBy: UUID?,
    actorNome: String?,
    actorPerfil: String?
) {
    val baseSet = (getConfiguredTipParticipantIds(lojaUuid)
        ?: resolveActiveTipParticipants(lojaUuid).map { it[Usuarios.id].value.toString() }.toSet())
        .toMutableSet()
    if (receivesTips) {
        baseSet.add(userId)
    } else {
        baseSet.remove(userId)
    }
    saveConfiguredTipParticipantIds(lojaUuid, baseSet, updatedBy, actorNome, actorPerfil)
}

private fun parseParticipantesSafe(
    rawJson: String?,
    fallbackValorPorGarcom: Double,
    usersById: Map<String, ResultRow>
): List<RateioFuncionarioDTO> {
    if (rawJson.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = tipsJson.parseToJsonElement(rawJson).jsonArray
        arr.mapNotNull { elem ->
            val obj = elem.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val nome = obj["nome"]?.jsonPrimitive?.contentOrNull
                ?: usersById[id]?.get(Usuarios.nome)
                ?: "Funcionário"
            val perfil = obj["perfil"]?.jsonPrimitive?.contentOrNull
                ?: usersById[id]?.get(Usuarios.perfil)
                ?: "garcom"
            val valor = obj["valor"]?.jsonPrimitive?.doubleOrNull ?: fallbackValorPorGarcom
            RateioFuncionarioDTO(
                id = id,
                nome = nome,
                perfil = perfil,
                valor = BigDecimal.valueOf(valor).setScale(2, RoundingMode.HALF_UP).toDouble()
            )
        }
    }.getOrDefault(emptyList())
}

fun Route.gorjetasRoutes() {
    authenticate("auth-jwt") {
        route("/api/gorjetas") {
            requireModule("gorjetas")

            // GET /api/gorjetas - Quick daily tip pool overview (used by Cashier popup)
            get {
                val principal = call.requireRoles("garcom", "caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val overview = dbQuery {
                        val storeZone = loadStoreZone(lojaUuid)
                        val dtFmt = tipsDateTimeFmt(storeZone)
                        val hoje = LocalDate.now(storeZone)
                        val garcons = resolveActiveTipParticipants(lojaUuid)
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
                                    horaDistribuicao = row[Gorjetas.horaDistribuicao]?.let { dtFmt.format(it) }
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

            // GET /api/gorjetas/relatorio - Full admin/manager tips report by period, employee, day & payment entries
            get("/relatorio") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val periodo = call.request.queryParameters["periodo"]?.trim()?.lowercase()?.ifBlank { "hoje" } ?: "hoje"

                try {
                    val relatorio = dbQuery {
                        val storeZone = loadStoreZone(lojaUuid)
                        val dtFmt = tipsDateTimeFmt(storeZone)
                        val today = LocalDate.now(storeZone)
                        val (startDate, endDateExclusive) = when (periodo) {
                            "hoje" -> today to null
                            "7d" -> today.minusDays(6) to null
                            "30d" -> today.minusDays(29) to null
                            "mes_anterior" -> {
                                val prev = YearMonth.now(storeZone).minusMonths(1)
                                prev.atDay(1) to prev.plusMonths(1).atDay(1)
                            }
                            else -> null to null
                        }

                        val cfgTip = ConfiguracoesSistema.selectAll()
                            .where { ConfiguracoesSistema.lojaId eq lojaUuid }
                            .singleOrNull()
                            ?.get(ConfiguracoesSistema.gorjetaPadraoSugerida)
                            ?: 10

                        val allUsersRows = Usuarios.selectAll()
                            .where { (Usuarios.lojaId eq lojaUuid) and (Usuarios.perfil neq "cliente_mesa") }
                            .orderBy(Usuarios.nome, SortOrder.ASC)
                            .toList()
                        val usersById = allUsersRows.associateBy { it[Usuarios.id].value.toString() }

                        val configuredIds = resolveActiveTipParticipants(lojaUuid)
                            .map { it[Usuarios.id].value.toString() }
                            .toSet()

                        var poolQuery = Gorjetas.selectAll().where { Gorjetas.lojaId eq lojaUuid }
                        if (startDate != null) poolQuery = poolQuery.andWhere { Gorjetas.dataReferencia greaterEq startDate }
                        if (endDateExclusive != null) poolQuery = poolQuery.andWhere { Gorjetas.dataReferencia less endDateExclusive }
                        val poolRows = poolQuery.orderBy(Gorjetas.dataReferencia, SortOrder.DESC).toList()

                        val dias = poolRows.map { row ->
                            val total = row[Gorjetas.valorTotalRecebido].toDouble()
                            val avg = row[Gorjetas.valorPorGarcom].toDouble()
                            val participants = parseParticipantesSafe(row[Gorjetas.garconsTurnoJson], avg, usersById)
                            val distPorNome = row[Gorjetas.distribuidoPor]?.toString()?.let { usersById[it]?.get(Usuarios.nome) }
                            GorjetaDiaDetalheDTO(
                                id = row[Gorjetas.id].value.toString(),
                                dataReferencia = row[Gorjetas.dataReferencia].toString(),
                                turno = row[Gorjetas.turno] ?: "geral",
                                valorTotalRecebido = total,
                                quantidadeParticipantes = if (participants.isNotEmpty()) participants.size else row[Gorjetas.quantidadeGarcons],
                                valorMedioPorPessoa = avg,
                                distribuido = row[Gorjetas.distribuido],
                                horaDistribuicao = row[Gorjetas.horaDistribuicao]?.let { dtFmt.format(it) },
                                distribuidoPorNome = distPorNome,
                                participantes = participants
                            )
                        }

                        // Aggregate earned tips per employee across distributed days
                        data class EmpAcc(val id: String, val nome: String, val perfil: String, val dias: MutableList<FuncionarioGorjetaDiaDTO>)
                        val empMap = linkedMapOf<String, EmpAcc>()
                        dias.filter { it.distribuido }.forEach { dia ->
                            dia.participantes.forEach { p ->
                                val acc = empMap.getOrPut(p.id) { EmpAcc(p.id, p.nome, p.perfil, mutableListOf()) }
                                acc.dias += FuncionarioGorjetaDiaDTO(dataReferencia = dia.dataReferencia, valor = p.valor)
                            }
                        }

                        val resumoPorFuncionario = empMap.values.map { acc ->
                            val totalEmp = BigDecimal.valueOf(acc.dias.sumOf { it.valor }).setScale(2, RoundingMode.HALF_UP)
                            val countDays = acc.dias.size
                            val media = if (countDays > 0) {
                                totalEmp.divide(BigDecimal.valueOf(countDays.toLong()), 2, RoundingMode.HALF_UP).toDouble()
                            } else 0.0
                            FuncionarioGorjetaResumoDTO(
                                id = acc.id,
                                nome = acc.nome,
                                perfil = acc.perfil,
                                totalRecebido = totalEmp.toDouble(),
                                diasParticipados = countDays,
                                mediaPorDia = media,
                                detalhes = acc.dias.sortedByDescending { it.dataReferencia }
                            )
                        }.sortedByDescending { it.totalRecebido }

                        // Tip entries from confirmed payments
                        val startInstant = startDate?.atStartOfDay(storeZone)?.toInstant()
                        val endInstant = endDateExclusive?.atStartOfDay(storeZone)?.toInstant()
                        val paymentRows = Pagamentos.selectAll()
                            .where {
                                (Pagamentos.lojaId eq lojaUuid) and
                                    (Pagamentos.status eq "confirmado") and
                                    (Pagamentos.gorjetaIncluida greater BigDecimal.ZERO)
                            }
                            .orderBy(Pagamentos.horaConfirmacao, SortOrder.DESC)
                            .toList()
                            .filter { row ->
                                val ts = row[Pagamentos.horaConfirmacao] ?: row[Pagamentos.horaSolicitacao]
                                (startInstant == null || !ts.isBefore(startInstant)) &&
                                    (endInstant == null || ts.isBefore(endInstant))
                            }
                            .take(150)

                        val pedIds = paymentRows.map { it[Pagamentos.pedidoId] }.distinct()
                        val pedidosMap = if (pedIds.isNotEmpty()) {
                            Pedidos.selectAll()
                                .where { (Pedidos.lojaId eq lojaUuid) and (Pedidos.id inList pedIds) }
                                .associateBy { it[Pedidos.id].value }
                        } else emptyMap()
                        val mesaIds = pedidosMap.values.mapNotNull { it[Pedidos.mesaId] }.distinct()
                        val mesaNumById = if (mesaIds.isNotEmpty()) {
                            Mesas.selectAll()
                                .where { Mesas.id inList mesaIds }
                                .associate { it[Mesas.id].value to it[Mesas.numero] }
                        } else emptyMap()

                        val entradas = paymentRows.mapNotNull { pRow ->
                            val pedId = pRow[Pagamentos.pedidoId]
                            val pedRow = pedidosMap[pedId] ?: return@mapNotNull null
                            val ts = pRow[Pagamentos.horaConfirmacao] ?: pRow[Pagamentos.horaSolicitacao]
                            GorjetaEntradaDTO(
                                pagamentoId = pRow[Pagamentos.id].value.toString(),
                                pedidoId = pedId.toString(),
                                numeroPedido = pedRow[Pedidos.numeroPedido],
                                mesaNumero = pedRow[Pedidos.mesaId]?.let { mesaNumById[it] },
                                clienteNome = pRow[Pagamentos.nomePagador] ?: pedRow[Pedidos.clienteNome],
                                forma = pRow[Pagamentos.forma],
                                valorGorjeta = pRow[Pagamentos.gorjetaIncluida].toDouble(),
                                valorTotalCobrado = pRow[Pagamentos.valorTotalCobrado].toDouble(),
                                dataHora = dtFmt.format(ts)
                            )
                        }

                        val totalArrecadado = BigDecimal.valueOf(dias.sumOf { it.valorTotalRecebido }).setScale(2, RoundingMode.HALF_UP).toDouble()
                        val totalDistribuido = BigDecimal.valueOf(dias.filter { it.distribuido }.sumOf { it.valorTotalRecebido }).setScale(2, RoundingMode.HALF_UP).toDouble()
                        val totalPendenteBd = BigDecimal.valueOf(dias.filter { !it.distribuido }.sumOf { it.valorTotalRecebido }).setScale(2, RoundingMode.HALF_UP)
                        val totalPendente = totalPendenteBd.toDouble()
                        val activeParticipantCount = allUsersRows.count { it[Usuarios.ativo] && it[Usuarios.id].value.toString() in configuredIds }
                        val projectedPendingShare = if (activeParticipantCount > 0 && totalPendenteBd > BigDecimal.ZERO) {
                            totalPendenteBd.divide(BigDecimal.valueOf(activeParticipantCount.toLong()), 2, RoundingMode.HALF_UP).toDouble()
                        } else 0.0

                        val elegiveis = allUsersRows
                            .filter { it[Usuarios.ativo] }
                            .sortedWith(
                                compareBy<ResultRow> { if (it[Usuarios.id].value.toString() in configuredIds) 0 else 1 }
                                    .thenBy { if (it[Usuarios.perfil] == "garcom") 0 else 1 }
                                    .thenBy { it[Usuarios.nome].lowercase() }
                            )
                            .map {
                                val uId = it[Usuarios.id].value.toString()
                                val receives = uId in configuredIds
                                FuncionarioElegivelDTO(
                                    id = uId,
                                    nome = it[Usuarios.nome],
                                    perfil = it[Usuarios.perfil],
                                    recebeGorjeta = receives,
                                    valorPrevistoPendente = if (receives) projectedPendingShare else 0.0
                                )
                            }

                        GorjetasRelatorioDTO(
                            periodo = periodo,
                            gorjetaPadraoSugerida = cfgTip,
                            totalArrecadado = totalArrecadado,
                            totalDistribuido = totalDistribuido,
                            totalPendente = totalPendente,
                            diasComGorjeta = dias.size,
                            funcionariosElegiveis = elegiveis,
                            resumoPorFuncionario = resumoPorFuncionario,
                            dias = dias,
                            entradas = entradas
                        )
                    }

                    call.respond(ApiResponse(success = true, data = relatorio))
                } catch (e: Exception) {
                    call.application.log.error("Error loading tips report", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<GorjetasRelatorioDTO>(success = false, error = "Erro ao carregar relatório de gorjetas")
                    )
                }
            }

            // PUT /api/gorjetas/participantes - Save store-level permanent tip recipients (gerente/admin)
            put("/participantes") {
                val principal = call.requireRoles("gerente", "admin") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val perfil = principal.getPerfil()

                try {
                    val req = call.receive<AtualizarParticipantesGorjetaRequest>()
                    val cleanIds = req.usuarioIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
                    val uuids = cleanIds.mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }
                    if (uuids.size != cleanIds.size) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "Um ou mais IDs de funcionário são inválidos.")
                        )
                        return@put
                    }

                    val outcome = dbQuery {
                        if (uuids.isNotEmpty()) {
                            val validCount = Usuarios.selectAll()
                                .where {
                                    (Usuarios.lojaId eq lojaUuid) and
                                        (Usuarios.id inList uuids) and
                                        (Usuarios.ativo eq true) and
                                        (Usuarios.perfil neq "cliente_mesa")
                                }
                                .count()
                            if (validCount.toInt() != uuids.size) {
                                return@dbQuery Result.failure<Int>(
                                    IllegalArgumentException("Todos os participantes devem ser funcionários ativos da loja.")
                                )
                            }
                        }

                        saveConfiguredTipParticipantIds(lojaUuid, cleanIds.toSet(), userUuid, userNome, perfil)
                        Result.success(cleanIds.size)
                    }

                    val savedCount = outcome.getOrElse { err ->
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = err.message ?: "Erro ao validar participantes")
                        )
                        return@put
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "tips_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("participantes" to savedCount.toString())
                        ),
                        targetRoles = setOf("caixa", "gerente", "admin", "garcom")
                    )

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("quantidade" to savedCount.toString()),
                            message = "Lista de quem recebe gorjeta atualizada ($savedCount funcionário(s))."
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error saving tip participants", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao salvar participantes de gorjetas")
                    )
                }
            }

            // PUT /api/gorjetas/config - Update default suggested tip percentage (gerente/admin)
            put("/config") {
                val principal = call.requireRoles("gerente", "admin") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val perfil = principal.getPerfil()

                try {
                    val req = call.receive<AtualizarGorjetaConfigRequest>()
                    if (req.gorjetaPadraoSugerida !in 0..30) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "A gorjeta sugerida deve estar entre 0% e 30%.")
                        )
                        return@put
                    }

                    val now = Instant.now()
                    dbQuery {
                        val existing = ConfiguracoesSistema.selectAll()
                            .where { ConfiguracoesSistema.lojaId eq lojaUuid }
                            .singleOrNull()
                        if (existing == null) {
                            ConfiguracoesSistema.insert {
                                it[lojaId] = lojaUuid
                                it[gorjetaPadraoSugerida] = req.gorjetaPadraoSugerida
                                it[updatedAt] = now
                                it[updatedPor] = userUuid
                            }
                        } else {
                            ConfiguracoesSistema.update({ ConfiguracoesSistema.lojaId eq lojaUuid }) {
                                it[gorjetaPadraoSugerida] = req.gorjetaPadraoSugerida
                                it[updatedAt] = now
                                it[updatedPor] = userUuid
                            }
                        }

                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "configuracoes_sistema"
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userNome
                            it[perfilUsuario] = perfil.takeIf { p -> p.isNotBlank() }
                            it[descricao] = "Gorjeta padrão sugerida alterada para ${req.gorjetaPadraoSugerida}%."
                            it[createdAt] = now
                        }
                    }

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("gorjetaPadraoSugerida" to req.gorjetaPadraoSugerida.toString()),
                            message = "Gorjeta padrão atualizada para ${req.gorjetaPadraoSugerida}%!"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error updating tip config", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao atualizar gorjeta padrão")
                    )
                }
            }

            // POST /api/gorjetas/distribuir - Distribute (or edit split as gerente/admin) daily tip pool
            post("/distribuir") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val perfil = principal.getPerfil()

                try {
                    val body = runCatching { call.receive<DistribuirGorjetasRequest>() }.getOrNull()
                    val parsedTargetDate = body?.dataReferencia?.takeIf { it.isNotBlank() }?.let {
                        runCatching { LocalDate.parse(it) }.getOrNull()
                            ?: return@post call.respond(
                                HttpStatusCode.BadRequest,
                                ApiResponse<GorjetaPoolDTO>(success = false, error = "Data inválida. Use AAAA-MM-DD.")
                            )
                    }

                    val requestedParticipants = body?.participantes.orEmpty()
                    val hasManualValues = requestedParticipants.any { it.valor != null }

                    val outcome = dbQuery {
                        val targetDate = parsedTargetDate ?: LocalDate.now(loadStoreZone(lojaUuid))
                        val poolRow = Gorjetas.selectAll()
                            .where {
                                (Gorjetas.lojaId eq lojaUuid) and
                                    (Gorjetas.dataReferencia eq targetDate) and
                                    (Gorjetas.turno eq "geral")
                            }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to ("Nenhuma gorjeta registrada para $targetDate" to null)

                        val alreadyDistributed = poolRow[Gorjetas.distribuido]
                        if ((alreadyDistributed || hasManualValues) && perfil !in setOf("gerente", "admin")) {
                            return@dbQuery HttpStatusCode.Forbidden to
                                ("Apenas Gerente ou Admin pode editar rateio manual ou redistribuir gorjetas já distribuídas." to null)
                        }

                        val total = poolRow[Gorjetas.valorTotalRecebido].setScale(2, RoundingMode.HALF_UP)

                        val finalParticipants: List<RateioFuncionarioDTO> = if (requestedParticipants.isNotEmpty()) {
                            val reqUuids = requestedParticipants.mapNotNull { runCatching { UUID.fromString(it.usuarioId) }.getOrNull() }
                            if (reqUuids.size != requestedParticipants.size) {
                                return@dbQuery HttpStatusCode.BadRequest to ("Um ou mais funcionários selecionados são inválidos." to null)
                            }
                            val usersMap = Usuarios.selectAll()
                                .where {
                                    (Usuarios.lojaId eq lojaUuid) and
                                        (Usuarios.id inList reqUuids) and
                                        (Usuarios.ativo eq true) and
                                        (Usuarios.perfil neq "cliente_mesa")
                                }
                                .associateBy { it[Usuarios.id].value.toString() }

                            if (usersMap.size != reqUuids.distinct().size) {
                                return@dbQuery HttpStatusCode.BadRequest to ("Todos os participantes devem ser funcionários ativos da loja." to null)
                            }

                            if (hasManualValues) {
                                if (requestedParticipants.any { (it.valor ?: -1.0) < 0.0 }) {
                                    return@dbQuery HttpStatusCode.BadRequest to ("Os valores do rateio não podem ser negativos." to null)
                                }
                                val sum = requestedParticipants.fold(BigDecimal.ZERO) { acc, item ->
                                    acc + BigDecimal.valueOf(item.valor ?: 0.0).setScale(2, RoundingMode.HALF_UP)
                                }
                                if ((sum - total).abs() > BigDecimal("0.05")) {
                                    return@dbQuery HttpStatusCode.BadRequest to
                                        ("A soma do rateio (R$ ${sum.toPlainString()}) deve ser igual ao total do dia (R$ ${total.toPlainString()})." to null)
                                }
                                requestedParticipants.map { item ->
                                    val u = usersMap[item.usuarioId]!!
                                    RateioFuncionarioDTO(
                                        id = item.usuarioId,
                                        nome = u[Usuarios.nome],
                                        perfil = u[Usuarios.perfil],
                                        valor = BigDecimal.valueOf(item.valor ?: 0.0).setScale(2, RoundingMode.HALF_UP).toDouble()
                                    )
                                }
                            } else {
                                val distinctIds = requestedParticipants.map { it.usuarioId }.distinct()
                                val count = distinctIds.size
                                val baseShare = total.divide(BigDecimal.valueOf(count.toLong()), 2, RoundingMode.DOWN)
                                val remainder = total - (baseShare * BigDecimal.valueOf(count.toLong()))
                                distinctIds.mapIndexed { idx, id ->
                                    val u = usersMap[id]!!
                                    val share = if (idx == 0) baseShare + remainder else baseShare
                                    RateioFuncionarioDTO(
                                        id = id,
                                        nome = u[Usuarios.nome],
                                        perfil = u[Usuarios.perfil],
                                        valor = share.setScale(2, RoundingMode.HALF_UP).toDouble()
                                    )
                                }
                            }
                        } else {
                            val garcons = resolveActiveTipParticipants(lojaUuid)

                            if (garcons.isEmpty()) {
                                return@dbQuery HttpStatusCode.BadRequest to ("Nenhum funcionário configurado para receber gorjetas. Ative em Gestão de Gorjetas ou Usuários." to null)
                            }
                            val baseShare = total.divide(BigDecimal.valueOf(garcons.size.toLong()), 2, RoundingMode.DOWN)
                            val remainder = total - (baseShare * BigDecimal.valueOf(garcons.size.toLong()))
                            garcons.mapIndexed { idx, row ->
                                val share = if (idx == 0) baseShare + remainder else baseShare
                                RateioFuncionarioDTO(
                                    id = row[Usuarios.id].value.toString(),
                                    nome = row[Usuarios.nome],
                                    perfil = row[Usuarios.perfil],
                                    valor = share.setScale(2, RoundingMode.HALF_UP).toDouble()
                                )
                            }
                        }

                        val count = finalParticipants.size
                        val avgShare = if (count > 0) {
                            total.divide(BigDecimal.valueOf(count.toLong()), 2, RoundingMode.HALF_UP)
                        } else BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                        val now = Instant.now()
                        val poolId = poolRow[Gorjetas.id].value

                        Gorjetas.update({ Gorjetas.id eq poolId }) {
                            it[quantidadeGarcons] = count
                            it[valorPorGarcom] = avgShare
                            it[distribuido] = true
                            it[horaDistribuicao] = now
                            it[distribuidoPor] = userUuid
                            it[garconsTurnoJson] = tipsJson.encodeToString(finalParticipants)
                        }

                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "gorjetas"
                            it[registroId] = poolId
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userNome
                            it[perfilUsuario] = perfil.takeIf { p -> p.isNotBlank() }
                            it[descricao] = "Rateio de gorjetas ($targetDate): R$ ${total.toPlainString()} entre $count funcionário(s)" +
                                (if (alreadyDistributed) " [editado]" else "")
                            it[createdAt] = now
                        }

                        HttpStatusCode.OK to (
                            "Gorjetas distribuídas com sucesso!" to GorjetaPoolDTO(
                                id = poolId.toString(),
                                dataReferencia = targetDate.toString(),
                                turno = "geral",
                                valorTotalRecebido = total.toDouble(),
                                quantidadeGarcons = count,
                                valorPorGarcom = avgShare.toDouble(),
                                distribuido = true,
                                horaDistribuicao = tipsDateTimeFmt(loadStoreZone(lojaUuid)).format(now)
                            )
                        )
                    }

                    val (status, pair) = outcome
                    val (msg, dto) = pair
                    if (status != HttpStatusCode.OK || dto == null) {
                        call.respond(status, ApiResponse<GorjetaPoolDTO>(success = false, error = msg))
                    } else {
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(
                                type = "tips_updated",
                                lojaId = lojaUuid.toString(),
                                payload = mapOf("dataReferencia" to dto.dataReferencia)
                            ),
                            targetRoles = setOf("caixa", "gerente", "admin", "garcom")
                        )
                        call.respond(ApiResponse(success = true, data = dto, message = msg))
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
