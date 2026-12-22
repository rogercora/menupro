package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.Expedientes
import com.menupro.server.database.tables.Gorjetas
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pagamentos
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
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
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*

private val DEFAULT_APP_ZONE: ZoneId = runCatching {
    ZoneId.of(System.getenv("APP_TIMEZONE")?.takeIf { it.isNotBlank() } ?: "America/Sao_Paulo")
}.getOrDefault(ZoneId.of("America/Sao_Paulo"))

private fun dateTimeFmt(zone: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(zone)

private val EX_MESA_REGEX = Regex("\\[PENDENCIA_EVASAO\\|Ex-Mesa (\\d+)]")

fun resolveExpedienteStart(lojaUuid: UUID, zone: ZoneId? = null): Instant {
    val activeZone = zone ?: loadStoreZone(lojaUuid)
    val startOfToday = LocalDate.now(activeZone).atStartOfDay(activeZone).toInstant()
    val latest = Expedientes.selectAll()
        .where { Expedientes.lojaId eq lojaUuid }
        .orderBy(Expedientes.abertoEm, SortOrder.DESC)
        .limit(1)
        .singleOrNull()
        ?: return startOfToday

    val encerrado = latest[Expedientes.encerradoEm]
    return if (encerrado == null) {
        latest[Expedientes.abertoEm]
    } else {
        maxOf(encerrado, startOfToday)
    }
}

fun isWalkoutPending(obs: String?, statusPagamento: String, mesaStatus: String?): Boolean {
    return statusPagamento == "pendente" &&
        (obs?.contains("[PENDENCIA_EVASAO") == true || mesaStatus == "livre")
}

fun extractExMesaNumero(obs: String?, fallbackMesaNumero: Int?): Int? {
    if (fallbackMesaNumero != null) return fallbackMesaNumero
    return obs?.let { EX_MESA_REGEX.find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
}

@Serializable
data class ExpedienteHistoricoDTO(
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
data class ExpedienteAtualDTO(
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
    val ultimoFechamento: ExpedienteHistoricoDTO? = null,
    val historico: List<ExpedienteHistoricoDTO> = emptyList()
)

@Serializable
data class EncerrarExpedienteRequest(
    val observacao: String? = null,
    val confirmarComPendencias: Boolean = false
)

private data class ShiftSnapshot(
    val inicio: Instant,
    val totalPedidosHoje: Int,
    val faturamentoHoje: BigDecimal,
    val faturamentoPorForma: Map<String, Double>,
    val gorjetasHoje: BigDecimal,
    val mesasOcupadas: Int,
    val totalMesasAtivas: Int,
    val contasEmAbertoCount: Int,
    val contasEmAbertoValor: BigDecimal,
    val evasoesPendentesCount: Int,
    val evasoesPendentesValor: BigDecimal
)

private fun computeShiftSnapshot(lojaUuid: UUID, zone: ZoneId = loadStoreZone(lojaUuid)): ShiftSnapshot {
    val inicio = resolveExpedienteStart(lojaUuid, zone)

    val pedidosHojeCount = Pedidos.selectAll()
        .where {
            (Pedidos.lojaId eq lojaUuid) and
                (Pedidos.status neq "cancelado") and
                (Pedidos.horaPedido greaterEq inicio)
        }
        .count()
        .toInt()

    val paidRows = Pedidos.selectAll()
        .where {
            (Pedidos.lojaId eq lojaUuid) and
                (Pedidos.statusPagamento eq "pago") and
                (
                    (Pedidos.pagoEm greaterEq inicio) or
                        (Pedidos.pagoEm.isNull() and (Pedidos.horaPedido greaterEq inicio))
                )
        }
        .toList()

    val faturamentoHoje = paidRows
        .fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.valorTotal] }
        .setScale(2, RoundingMode.HALF_UP)

    val paymentRows = Pagamentos.selectAll()
        .where {
            (Pagamentos.lojaId eq lojaUuid) and
                (Pagamentos.status eq "confirmado") and
                (
                    (Pagamentos.horaConfirmacao greaterEq inicio) or
                        (Pagamentos.horaConfirmacao.isNull() and (Pagamentos.horaSolicitacao greaterEq inicio))
                )
        }
        .toList()

    val porForma = if (paymentRows.isNotEmpty()) {
        paymentRows.groupBy { it[Pagamentos.forma] }
            .mapValues { (_, list) ->
                list.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pagamentos.valor] }
                    .setScale(2, RoundingMode.HALF_UP)
                    .toDouble()
            }
    } else {
        paidRows.groupBy { it[Pedidos.formaPagamento] ?: "outro" }
            .mapValues { (_, list) ->
                list.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pedidos.valorTotal] }
                    .setScale(2, RoundingMode.HALF_UP)
                    .toDouble()
            }
    }

    val gorjetasHoje = if (paymentRows.isNotEmpty()) {
        paymentRows.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pagamentos.gorjetaIncluida] }
            .setScale(2, RoundingMode.HALF_UP)
    } else {
        val hoje = LocalDate.now(zone)
        Gorjetas.selectAll()
            .where { (Gorjetas.lojaId eq lojaUuid) and (Gorjetas.dataReferencia eq hoje) }
            .fold(BigDecimal.ZERO) { acc, r -> acc + r[Gorjetas.valorTotalRecebido] }
            .setScale(2, RoundingMode.HALF_UP)
    }

    val activeTables = Mesas.selectAll()
        .where { (Mesas.lojaId eq lojaUuid) and (Mesas.ativa eq true) }
        .toList()
    val mesasOcupadas = activeTables.count { it[Mesas.status] in setOf("ocupada", "conta_pedida") }
    val mesaStatusById = activeTables.associate { it[Mesas.id].value to it[Mesas.status] }

    // Scan ALL unpaid non-cancelled orders across all dates so debts never vanish on day rollover
    val unpaidRows = Pedidos.selectAll()
        .where {
            (Pedidos.lojaId eq lojaUuid) and
                (Pedidos.status neq "cancelado") and
                (Pedidos.statusPagamento eq "pendente")
        }
        .toList()

    val unpaidIds = unpaidRows.map { it[Pedidos.id].value }
    val paidPartialByPedido = if (unpaidIds.isNotEmpty()) {
        Pagamentos.selectAll()
            .where {
                (Pagamentos.lojaId eq lojaUuid) and
                    (Pagamentos.pedidoId inList unpaidIds) and
                    (Pagamentos.status eq "confirmado")
            }
            .groupBy { it[Pagamentos.pedidoId] }
            .mapValues { (_, list) ->
                list.fold(BigDecimal.ZERO) { acc, r -> acc + r[Pagamentos.valor] }
            }
    } else {
        emptyMap()
    }

    var contasValor = BigDecimal.ZERO
    var evasoesCount = 0
    var evasoesValor = BigDecimal.ZERO

    unpaidRows.forEach { row ->
        val pId = row[Pedidos.id].value
        val remaining = (row[Pedidos.valorTotal] - (paidPartialByPedido[pId] ?: BigDecimal.ZERO))
            .max(BigDecimal.ZERO)
        contasValor += remaining

        val mesaStatus = row[Pedidos.mesaId]?.let { mesaStatusById[it] }
        if (isWalkoutPending(row[Pedidos.observacoesGerais], row[Pedidos.statusPagamento], mesaStatus)) {
            evasoesCount++
            evasoesValor += remaining
        }
    }

    return ShiftSnapshot(
        inicio = inicio,
        totalPedidosHoje = pedidosHojeCount,
        faturamentoHoje = faturamentoHoje,
        faturamentoPorForma = porForma,
        gorjetasHoje = gorjetasHoje,
        mesasOcupadas = mesasOcupadas,
        totalMesasAtivas = activeTables.size,
        contasEmAbertoCount = unpaidRows.size,
        contasEmAbertoValor = contasValor.setScale(2, RoundingMode.HALF_UP),
        evasoesPendentesCount = evasoesCount,
        evasoesPendentesValor = evasoesValor.setScale(2, RoundingMode.HALF_UP)
    )
}

private fun rowToHistoricoDTO(row: ResultRow, fmt: DateTimeFormatter): ExpedienteHistoricoDTO = ExpedienteHistoricoDTO(
    id = row[Expedientes.id].value.toString(),
    dataReferencia = row[Expedientes.dataReferencia].toString(),
    abertoEm = fmt.format(row[Expedientes.abertoEm]),
    encerradoEm = row[Expedientes.encerradoEm]?.let { fmt.format(it) },
    totalPedidos = row[Expedientes.totalPedidos],
    faturamentoTotal = row[Expedientes.faturamentoTotal].toDouble(),
    gorjetasTotal = row[Expedientes.gorjetasTotal].toDouble(),
    pendenciasNoFechamento = row[Expedientes.pendenciasNoFechamento],
    observacao = row[Expedientes.observacao]
)

fun Route.expedientesRoutes() {
    authenticate("auth-jwt") {
        route("/api/expediente") {

            // GET /api/expediente/atual - Current business-day KPIs + all-time unpaid/walkout alerts
            get("/atual") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val dto = dbQuery {
                        val zone = loadStoreZone(lojaUuid)
                        val fmt = dateTimeFmt(zone)
                        val snap = computeShiftSnapshot(lojaUuid, zone)
                        val history = Expedientes.selectAll()
                            .where { Expedientes.lojaId eq lojaUuid }
                            .orderBy(Expedientes.abertoEm, SortOrder.DESC)
                            .limit(15)
                            .map { rowToHistoricoDTO(it, fmt) }

                        ExpedienteAtualDTO(
                            inicioExpediente = fmt.format(snap.inicio),
                            totalPedidosHoje = snap.totalPedidosHoje,
                            faturamentoHoje = snap.faturamentoHoje.toDouble(),
                            faturamentoPorForma = snap.faturamentoPorForma,
                            gorjetasHoje = snap.gorjetasHoje.toDouble(),
                            mesasOcupadas = snap.mesasOcupadas,
                            totalMesasAtivas = snap.totalMesasAtivas,
                            contasEmAbertoCount = snap.contasEmAbertoCount,
                            contasEmAbertoValor = snap.contasEmAbertoValor.toDouble(),
                            evasoesPendentesCount = snap.evasoesPendentesCount,
                            evasoesPendentesValor = snap.evasoesPendentesValor.toDouble(),
                            ultimoFechamento = history.firstOrNull { it.encerradoEm != null },
                            historico = history
                        )
                    }

                    call.respond(ApiResponse(success = true, data = dto))
                } catch (e: Exception) {
                    call.application.log.error("Error loading current expediente", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<ExpedienteAtualDTO>(success = false, error = "Erro ao carregar resumo do dia")
                    )
                }
            }

            // POST /api/expediente/encerrar - Close current business day and start fresh counters
            post("/encerrar") {
                val principal = call.requireRoles("gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val perfil = principal.getPerfil()

                try {
                    val req = runCatching { call.receive<EncerrarExpedienteRequest>() }
                        .getOrDefault(EncerrarExpedienteRequest())

                    val outcome = dbQuery {
                        val snap = computeShiftSnapshot(lojaUuid)
                        val hasPending = snap.contasEmAbertoCount > 0 || snap.mesasOcupadas > 0
                        if (hasPending && !req.confirmarComPendencias) {
                            val parts = mutableListOf<String>()
                            if (snap.mesasOcupadas > 0) parts += "${snap.mesasOcupadas} mesa(s) ocupada(s)"
                            if (snap.contasEmAbertoCount > 0) {
                                parts += "${snap.contasEmAbertoCount} conta(s) em aberto (R$ ${snap.contasEmAbertoValor.toPlainString()})"
                            }
                            return@dbQuery Result.failure<ExpedienteHistoricoDTO>(
                                IllegalStateException(
                                    "Ainda há pendências: ${parts.joinToString(" e ")}. Confirme explicitamente para encerrar o dia mesmo assim."
                                )
                            )
                        }

                        val zone = loadStoreZone(lojaUuid)
                        val fmt = dateTimeFmt(zone)
                        val now = Instant.now()
                        val hoje = LocalDate.now(zone)
                        val obsClean = req.observacao?.trim()?.takeIf { it.isNotBlank() }

                        val inserted = Expedientes.insert {
                            it[lojaId] = lojaUuid
                            it[dataReferencia] = hoje
                            it[abertoEm] = snap.inicio
                            it[encerradoEm] = now
                            it[abertoPor] = userUuid
                            it[encerradoPor] = userUuid
                            it[totalPedidos] = snap.totalPedidosHoje
                            it[faturamentoTotal] = snap.faturamentoHoje
                            it[gorjetasTotal] = snap.gorjetasHoje
                            it[pendenciasNoFechamento] = snap.contasEmAbertoCount
                            it[observacao] = obsClean
                            it[createdAt] = now
                        }

                        val expId = inserted[Expedientes.id].value
                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "expedientes"
                            it[registroId] = expId
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userNome
                            it[perfilUsuario] = perfil.takeIf { p -> p.isNotBlank() }
                            it[descricao] = "Expediente encerrado: ${snap.totalPedidosHoje} pedido(s), " +
                                "faturamento R$ ${snap.faturamentoHoje.toPlainString()}, " +
                                "gorjetas R$ ${snap.gorjetasHoje.toPlainString()}, " +
                                "pendências ${snap.contasEmAbertoCount}" +
                                (obsClean?.let { o -> " | Obs: $o" } ?: "")
                            it[createdAt] = now
                        }

                        Result.success(
                            ExpedienteHistoricoDTO(
                                id = expId.toString(),
                                dataReferencia = hoje.toString(),
                                abertoEm = fmt.format(snap.inicio),
                                encerradoEm = fmt.format(now),
                                totalPedidos = snap.totalPedidosHoje,
                                faturamentoTotal = snap.faturamentoHoje.toDouble(),
                                gorjetasTotal = snap.gorjetasHoje.toDouble(),
                                pendenciasNoFechamento = snap.contasEmAbertoCount,
                                observacao = obsClean
                            )
                        )
                    }

                    val saved = outcome.getOrElse { err ->
                        call.respond(
                            HttpStatusCode.Conflict,
                            ApiResponse<ExpedienteHistoricoDTO>(
                                success = false,
                                error = err.message ?: "Não foi possível encerrar o dia"
                            )
                        )
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "day_closed",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "expedienteId" to saved.id,
                                "totalPedidos" to saved.totalPedidos.toString(),
                                "faturamentoTotal" to saved.faturamentoTotal.toString(),
                                "pendencias" to saved.pendenciasNoFechamento.toString()
                            )
                        )
                    )

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = saved,
                            message = "Dia encerrado com sucesso! Os indicadores foram zerados para o próximo expediente."
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error closing expediente", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<ExpedienteHistoricoDTO>(success = false, error = "Erro ao encerrar o dia")
                    )
                }
            }
        }
    }
}

