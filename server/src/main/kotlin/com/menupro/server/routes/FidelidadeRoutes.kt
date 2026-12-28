package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.ConfigFidelidade
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.database.tables.PontosCliente
import com.menupro.server.database.tables.ResgatesFidelidade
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
import org.jetbrains.exposed.sql.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.floor

private val loyaltyJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val CARD_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
private val cardRandom = SecureRandom()
private val VALID_LOYALTY_RULES = setOf("valor_gasto", "quantidade_pedidos")
private val FIDELIDADE_TAG_REGEX = Regex("\\[FIDELIDADE\\|[^\\]]+]")

@Serializable
data class RecompensaFidelidadeDTO(
    val id: String = UUID.randomUUID().toString(),
    val titulo: String = "",
    val pontosNecessarios: Int = 50,
    val valorDesconto: Double = 0.0,
    val tipo: String = "desconto",
    val ativa: Boolean = true
)

@Serializable
data class ConfigFidelidadeDTO(
    val ativo: Boolean = false,
    val tipoRegra: String = "valor_gasto",
    val taxaConversao: Double = 1.0,
    val pontosExpiramEmDias: Int = 365,
    val pontosMaximosPorTransacao: Int? = null,
    val recompensas: List<RecompensaFidelidadeDTO> = emptyList()
)

@Serializable
data class UpdateConfigFidelidadeRequest(
    val ativo: Boolean = false,
    val tipoRegra: String = "valor_gasto",
    val taxaConversao: Double = 1.0,
    val pontosExpiramEmDias: Int = 365,
    val pontosMaximosPorTransacao: Int? = null,
    val recompensas: List<RecompensaFidelidadeDTO> = emptyList()
)

@Serializable
data class ClienteFidelidadeDTO(
    val id: String,
    val codigoCartao: String,
    val nome: String? = null,
    val telefone: String? = null,
    val email: String? = null,
    val saldoPontos: Int = 0,
    val totalPontosGanhos: Int = 0,
    val totalPontosUsados: Int = 0,
    val ultimaAtividade: String? = null,
    val recompensasDisponiveis: List<RecompensaFidelidadeDTO> = emptyList()
)

@Serializable
data class ConsultaFidelidadeClienteDTO(
    val codigoCartao: String,
    val nome: String? = null,
    val saldoPontos: Int = 0,
    val recompensasDisponiveis: List<RecompensaFidelidadeDTO> = emptyList()
)

@Serializable
data class CriarClienteFidelidadeRequest(
    val nome: String? = null,
    val telefone: String? = null,
    val email: String? = null
)

@Serializable
data class AjustarPontosRequest(
    val pontosDelta: Int,
    val motivo: String
)

@Serializable
data class ResgatarFidelidadeRequest(
    val clienteId: String,
    val recompensaId: String,
    val pedidoId: String
)

@Serializable
data class ResgateFidelidadeDTO(
    val id: String,
    val clienteId: String,
    val clienteCodigo: String,
    val clienteNome: String? = null,
    val pontosUtilizados: Int,
    val recompensaDescricao: String,
    val valorRecompensa: Double,
    val pedidoNumero: Int? = null,
    val atendenteNome: String? = null,
    val criadoEm: String
)

@Serializable
data class FidelidadeResumoAdminDTO(
    val config: ConfigFidelidadeDTO,
    val totalClientes: Int = 0,
    val totalPontosEmCirculacao: Int = 0,
    val totalResgates: Int = 0,
    val clientes: List<ClienteFidelidadeDTO> = emptyList(),
    val resgatesRecentes: List<ResgateFidelidadeDTO> = emptyList()
)

@Serializable
private data class LoyaltyHistoryEntry(
    val tipo: String, // "credito", "resgate", "ajuste"
    val pontos: Int,
    val saldoApos: Int,
    val pedidoId: String? = null,
    val numeroPedido: Int? = null,
    val descricao: String = "",
    val operador: String? = null,
    val em: String = ""
)

data class LoyaltyAccrualResult(
    val clienteId: UUID,
    val codigoCartao: String,
    val clienteNome: String?,
    val pontosGanhos: Int,
    val novoSaldo: Int
)

private fun normalizeDigits(raw: String?): String? {
    val digits = raw?.filter { it.isDigit() }?.takeIf { it.length >= 6 }
    return digits
}

private fun loyaltyDateTimeFmt(zone: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(zone)

private fun parseRewards(raw: String?): List<RecompensaFidelidadeDTO> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { loyaltyJson.decodeFromString<List<RecompensaFidelidadeDTO>>(raw) }
        .getOrDefault(emptyList())
}

private fun parseHistory(raw: String?): MutableList<LoyaltyHistoryEntry> {
    if (raw.isNullOrBlank()) return mutableListOf()
    return runCatching { loyaltyJson.decodeFromString<List<LoyaltyHistoryEntry>>(raw).toMutableList() }
        .getOrElse { mutableListOf() }
}

private fun defaultRewards(isUk: Boolean): List<RecompensaFidelidadeDTO> = if (isUk) {
    listOf(
        RecompensaFidelidadeDTO(
            id = "rew-coffee",
            titulo = "Free Coffee / Drink",
            pontosNecessarios = 50,
            valorDesconto = 4.0,
            tipo = "desconto",
            ativa = true
        ),
        RecompensaFidelidadeDTO(
            id = "rew-ten-off",
            titulo = "£10 Off Bill",
            pontosNecessarios = 100,
            valorDesconto = 10.0,
            tipo = "desconto",
            ativa = true
        )
    )
} else {
    listOf(
        RecompensaFidelidadeDTO(
            id = "rew-cafe",
            titulo = "Desconto Café / Bebida",
            pontosNecessarios = 50,
            valorDesconto = 10.0,
            tipo = "desconto",
            ativa = true
        ),
        RecompensaFidelidadeDTO(
            id = "rew-desc-20",
            titulo = "R$ 20 de Desconto",
            pontosNecessarios = 100,
            valorDesconto = 20.0,
            tipo = "desconto",
            ativa = true
        )
    )
}

private fun fallbackCardCode(id: UUID): String =
    "FID-" + id.toString().replace("-", "").take(4).uppercase()

private fun upsertLoyaltyTagOnOrder(orderId: UUID, lojaUuid: UUID, codigo: String, ganhos: Int, saldo: Int) {
    val obs = Pedidos.selectAll()
        .where { (Pedidos.id eq orderId) and (Pedidos.lojaId eq lojaUuid) }
        .singleOrNull()
        ?.get(Pedidos.observacoesGerais)
    val tag = "[FIDELIDADE|codigo=$codigo|ganhos=$ganhos|saldo=$saldo]"
    val cleaned = obs?.replace(FIDELIDADE_TAG_REGEX, "")?.trim().orEmpty()
    val updated = if (cleaned.isBlank()) tag else "$cleaned\n$tag"
    Pedidos.update({ (Pedidos.id eq orderId) and (Pedidos.lojaId eq lojaUuid) }) {
        it[observacoesGerais] = updated
    }
}

/**
 * Generates a unique privacy-first loyalty card code (FID-XXXX) for a store.
 * Must be called inside an active Exposed transaction.
 */
fun generateUniqueLoyaltyCardCode(lojaUuid: UUID): String {
    repeat(25) {
        val code = buildString {
            append("FID-")
            repeat(4) { append(CARD_CODE_ALPHABET[cardRandom.nextInt(CARD_CODE_ALPHABET.length)]) }
        }
        val exists = PontosCliente.selectAll()
            .where { (PontosCliente.lojaId eq lojaUuid) and (PontosCliente.codigoCartao eq code) }
            .count() > 0L
        if (!exists) return code
    }
    val fallback = "FID-" + UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
    return fallback
}

/**
 * Loads the loyalty configuration for a store inside an active Exposed transaction.
 */
fun loadLoyaltyConfig(lojaUuid: UUID): ConfigFidelidadeDTO {
    val row = ConfigFidelidade.selectAll()
        .where { ConfigFidelidade.lojaId eq lojaUuid }
        .singleOrNull()
    if (row == null) {
        val settings = loadStoreSettings(lojaUuid)
        return ConfigFidelidadeDTO(
            ativo = false,
            tipoRegra = "valor_gasto",
            taxaConversao = 1.0,
            pontosExpiramEmDias = 365,
            pontosMaximosPorTransacao = null,
            recompensas = defaultRewards(settings.pais.equals("UK", ignoreCase = true))
        )
    }
    val savedRewards = parseRewards(row[ConfigFidelidade.regrasResgateJson])
    return ConfigFidelidadeDTO(
        ativo = row[ConfigFidelidade.ativo],
        tipoRegra = row[ConfigFidelidade.tipoRegra],
        taxaConversao = row[ConfigFidelidade.taxaConversao].toDouble(),
        pontosExpiramEmDias = row[ConfigFidelidade.pontosExpiramEmDias],
        pontosMaximosPorTransacao = row[ConfigFidelidade.pontosMaximosPorTransacao],
        recompensas = savedRewards
    )
}

private fun toClienteDTO(
    row: ResultRow,
    rewards: List<RecompensaFidelidadeDTO>,
    fmt: DateTimeFormatter
): ClienteFidelidadeDTO {
    val saldo = row[PontosCliente.saldoPontos]
    val id = row[PontosCliente.id].value
    return ClienteFidelidadeDTO(
        id = id.toString(),
        codigoCartao = row[PontosCliente.codigoCartao]?.takeIf { it.isNotBlank() } ?: fallbackCardCode(id),
        nome = row[PontosCliente.nome],
        telefone = row[PontosCliente.telefone],
        email = row[PontosCliente.email],
        saldoPontos = saldo,
        totalPontosGanhos = row[PontosCliente.totalPontosGanhos],
        totalPontosUsados = row[PontosCliente.totalPontosUsados],
        ultimaAtividade = row[PontosCliente.ultimaAtividade]?.let { fmt.format(it) },
        recompensasDisponiveis = rewards.filter { it.ativa && saldo >= it.pontosNecessarios }
    )
}

/**
 * Credits loyalty points/stamps on payment confirmation when the store's program is active.
 * Matches explicit `clienteId` first, then normalized `fallbackPhone` (for enrolled Delivery customers).
 * Must be called inside an active Exposed transaction.
 */
fun creditLoyaltyPointsOnPayment(
    lojaUuid: UUID,
    clienteId: UUID?,
    fallbackPhone: String?,
    orderId: UUID,
    orderNumber: Int,
    amountPaid: BigDecimal,
    operatorUserId: UUID?,
    operatorName: String?
): LoyaltyAccrualResult? {
    val config = loadLoyaltyConfig(lojaUuid)
    if (!config.ativo) return null

    val customerRow = when {
        clienteId != null -> PontosCliente.selectAll()
            .where { (PontosCliente.id eq clienteId) and (PontosCliente.lojaId eq lojaUuid) }
            .singleOrNull()
        !fallbackPhone.isNullOrBlank() -> {
            val digits = normalizeDigits(fallbackPhone) ?: return null
            PontosCliente.selectAll()
                .where { PontosCliente.lojaId eq lojaUuid }
                .firstOrNull { row -> normalizeDigits(row[PontosCliente.telefone]) == digits }
        }
        else -> null
    } ?: return null

    val history = parseHistory(customerRow[PontosCliente.historicoJson])
    val rawPoints = if (config.tipoRegra == "quantidade_pedidos") {
        // Prevent double-stamping when an order is paid in multiple split transactions
        val alreadyStamped = history.any { it.tipo == "credito" && it.pedidoId == orderId.toString() }
        if (alreadyStamped) return null
        maxOf(1, config.taxaConversao.toInt())
    } else {
        floor(amountPaid.toDouble() * config.taxaConversao).toInt()
    }

    val cappedPoints = config.pontosMaximosPorTransacao?.let { max ->
        if (max > 0) minOf(rawPoints, max) else rawPoints
    } ?: rawPoints

    if (cappedPoints <= 0) return null

    val custId = customerRow[PontosCliente.id].value
    val cardCode = customerRow[PontosCliente.codigoCartao]?.takeIf { it.isNotBlank() } ?: fallbackCardCode(custId)
    val newBalance = customerRow[PontosCliente.saldoPontos] + cappedPoints
    val newTotalEarned = customerRow[PontosCliente.totalPontosGanhos] + cappedPoints
    val now = Instant.now()

    val nextHistory = (listOf(
        LoyaltyHistoryEntry(
            tipo = "credito",
            pontos = cappedPoints,
            saldoApos = newBalance,
            pedidoId = orderId.toString(),
            numeroPedido = orderNumber,
            descricao = if (config.tipoRegra == "quantidade_pedidos") "Selo/Pedido #$orderNumber" else "Pagamento Pedido #$orderNumber",
            operador = operatorName,
            em = now.toString()
        )
    ) + history).take(50)

    PontosCliente.update({ (PontosCliente.id eq custId) and (PontosCliente.lojaId eq lojaUuid) }) {
        it[codigoCartao] = cardCode
        it[saldoPontos] = newBalance
        it[totalPontosGanhos] = newTotalEarned
        it[historicoJson] = loyaltyJson.encodeToString(nextHistory)
        it[ultimaAtividade] = now
        it[updatedAt] = now
    }

    upsertLoyaltyTagOnOrder(orderId, lojaUuid, cardCode, cappedPoints, newBalance)

    return LoyaltyAccrualResult(
        clienteId = custId,
        codigoCartao = cardCode,
        clienteNome = customerRow[PontosCliente.nome],
        pontosGanhos = cappedPoints,
        novoSaldo = newBalance
    )
}

fun Route.fidelidadeRoutes() {
    authenticate("auth-jwt") {
        route("/api/fidelidade") {
            requireModule("fidelidade")

            // GET /api/fidelidade/config - Accessible to all authenticated store users (including Table/Customer view)
            get("/config") {
                val principal = call.requireRoles() ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val cfg = dbQuery { loadLoyaltyConfig(lojaUuid) }
                    call.respond(ApiResponse(success = true, data = cfg))
                } catch (e: Exception) {
                    call.application.log.error("Error loading loyalty config", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<ConfigFidelidadeDTO>(success = false, error = "Erro ao carregar configuração de fidelidade")
                    )
                }
            }

            // GET /api/fidelidade/consultar?codigo=... - Privacy-safe balance lookup for customer Table/Kiosk view
            // Returns only card code, nickname, balance and unlocked rewards (never phone/email)
            get("/consultar") {
                val principal = call.requireRoles() ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val rawQuery = call.request.queryParameters["codigo"]?.trim().orEmpty()
                if (rawQuery.length < 3) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<ConsultaFidelidadeClienteDTO>(
                            success = false,
                            error = "Informe ao menos 3 caracteres (ex.: FID-XXXX, telefone ou e-mail)"
                        )
                    )
                    return@get
                }

                val qLower = rawQuery.lowercase()
                val qDigits = normalizeDigits(rawQuery)

                try {
                    val result = dbQuery {
                        val cfg = loadLoyaltyConfig(lojaUuid)
                        val rows = PontosCliente.selectAll()
                            .where { PontosCliente.lojaId eq lojaUuid }
                            .toList()

                        val match = rows.firstOrNull { row ->
                            val id = row[PontosCliente.id].value
                            val code = (row[PontosCliente.codigoCartao] ?: fallbackCardCode(id)).lowercase()
                            val email = row[PontosCliente.email]?.lowercase()
                            val phoneDigits = normalizeDigits(row[PontosCliente.telefone])

                            code == qLower ||
                                (email != null && email == qLower) ||
                                (qDigits != null && phoneDigits != null && phoneDigits == qDigits)
                        } ?: return@dbQuery null

                        val saldo = match[PontosCliente.saldoPontos]
                        val id = match[PontosCliente.id].value
                        ConsultaFidelidadeClienteDTO(
                            codigoCartao = match[PontosCliente.codigoCartao]?.takeIf { it.isNotBlank() } ?: fallbackCardCode(id),
                            nome = match[PontosCliente.nome],
                            saldoPontos = saldo,
                            recompensasDisponiveis = cfg.recompensas.filter { it.ativa && saldo >= it.pontosNecessarios }
                        )
                    }

                    if (result == null) {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ApiResponse<ConsultaFidelidadeClienteDTO>(
                                success = false,
                                error = "Cartão ou cadastro não encontrado nesta loja"
                            )
                        )
                    } else {
                        call.respond(ApiResponse(success = true, data = result))
                    }
                } catch (e: Exception) {
                    call.application.log.error("Error consulting customer loyalty balance", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<ConsultaFidelidadeClienteDTO>(success = false, error = "Erro ao consultar saldo")
                    )
                }
            }

            // PUT /api/fidelidade/config - Manager and Admin only
            put("/config") {
                val principal = call.requireRoles("gerente", "admin") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userName = principal.getNome()
                val userPerfil = principal.getPerfil()

                try {
                    val body = call.receive<UpdateConfigFidelidadeRequest>()
                    val rule = body.tipoRegra.trim().lowercase()
                    if (rule !in VALID_LOYALTY_RULES) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<ConfigFidelidadeDTO>(success = false, error = "tipoRegra inválido: $rule")
                        )
                        return@put
                    }
                    if (body.taxaConversao <= 0.0) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<ConfigFidelidadeDTO>(success = false, error = "Taxa de conversão deve ser maior que zero")
                        )
                        return@put
                    }
                    if (body.pontosExpiramEmDias < 0) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<ConfigFidelidadeDTO>(success = false, error = "Validade dos pontos não pode ser negativa")
                        )
                        return@put
                    }

                    val sanitizedRewards = body.recompensas
                        .filter { it.titulo.isNotBlank() && it.pontosNecessarios > 0 && it.valorDesconto >= 0.0 }
                        .map { r ->
                            r.copy(
                                id = r.id.ifBlank { UUID.randomUUID().toString() },
                                titulo = r.titulo.trim(),
                                valorDesconto = BigDecimal.valueOf(r.valorDesconto).setScale(2, RoundingMode.HALF_UP).toDouble()
                            )
                        }

                    val saved = dbQuery {
                        val now = Instant.now()
                        val existing = ConfigFidelidade.selectAll()
                            .where { ConfigFidelidade.lojaId eq lojaUuid }
                            .singleOrNull()
                        val rateBd = BigDecimal.valueOf(body.taxaConversao).setScale(4, RoundingMode.HALF_UP)
                        val maxTx = body.pontosMaximosPorTransacao?.takeIf { it > 0 }
                        val rewardsStr = loyaltyJson.encodeToString(sanitizedRewards)

                        if (existing == null) {
                            ConfigFidelidade.insert {
                                it[lojaId] = lojaUuid
                                it[ativo] = body.ativo
                                it[ativadoEm] = if (body.ativo) now else null
                                it[ativadoPor] = userUuid
                                it[tipoRegra] = rule
                                it[taxaConversao] = rateBd
                                it[regrasResgateJson] = rewardsStr
                                it[pontosExpiramEmDias] = body.pontosExpiramEmDias
                                it[pontosMaximosPorTransacao] = maxTx
                                it[createdAt] = now
                                it[updatedAt] = now
                            }
                        } else {
                            ConfigFidelidade.update({ ConfigFidelidade.lojaId eq lojaUuid }) {
                                it[ativo] = body.ativo
                                if (body.ativo && existing[ConfigFidelidade.ativadoEm] == null) {
                                    it[ativadoEm] = now
                                    it[ativadoPor] = userUuid
                                }
                                it[tipoRegra] = rule
                                it[taxaConversao] = rateBd
                                it[regrasResgateJson] = rewardsStr
                                it[pontosExpiramEmDias] = body.pontosExpiramEmDias
                                it[pontosMaximosPorTransacao] = maxTx
                                it[updatedAt] = now
                            }
                        }

                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "config_fidelidade"
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userName
                            it[perfilUsuario] = userPerfil
                            it[descricao] = "Fidelidade atualizada: ativo=${body.ativo}, regra=$rule, taxa=$rateBd, recompensas=${sanitizedRewards.size}"
                        }

                        loadLoyaltyConfig(lojaUuid)
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "loyalty_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("ativo" to saved.ativo.toString())
                        )
                    )

                    call.respond(ApiResponse(success = true, data = saved, message = "Configuração de fidelidade salva"))
                } catch (e: Exception) {
                    call.application.log.error("Error updating loyalty config", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<ConfigFidelidadeDTO>(success = false, error = "Erro ao salvar configuração de fidelidade")
                    )
                }
            }

            // GET /api/fidelidade/resumo - Full admin/manager summary
            get("/resumo") {
                val principal = call.requireRoles("gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val summary = dbQuery {
                        val zone = loadStoreZone(lojaUuid)
                        val fmt = loyaltyDateTimeFmt(zone)
                        val cfg = loadLoyaltyConfig(lojaUuid)

                        val clientRows = PontosCliente.selectAll()
                            .where { PontosCliente.lojaId eq lojaUuid }
                            .orderBy(PontosCliente.ultimaAtividade to SortOrder.DESC, PontosCliente.createdAt to SortOrder.DESC)
                            .toList()

                        val clientsById = clientRows.associateBy { it[PontosCliente.id].value }
                        val clientDTOs = clientRows.map { toClienteDTO(it, cfg.recompensas, fmt) }

                        val totalRedemptionsCount = ResgatesFidelidade.selectAll()
                            .where { ResgatesFidelidade.lojaId eq lojaUuid }
                            .count()
                            .toInt()

                        val redemptionRows = ResgatesFidelidade.selectAll()
                            .where { ResgatesFidelidade.lojaId eq lojaUuid }
                            .orderBy(ResgatesFidelidade.createdAt, SortOrder.DESC)
                            .limit(50)
                            .toList()

                        val pedidoIds = redemptionRows.mapNotNull { it[ResgatesFidelidade.utilizadoEmPedidoId] }.distinct()
                        val pedidoNumbers = if (pedidoIds.isNotEmpty()) {
                            Pedidos.selectAll()
                                .where { Pedidos.id inList pedidoIds }
                                .associate { it[Pedidos.id].value to it[Pedidos.numeroPedido] }
                        } else emptyMap()

                        val staffIds = redemptionRows.mapNotNull { it[ResgatesFidelidade.atendenteId] }.distinct()
                        val staffNames = if (staffIds.isNotEmpty()) {
                            Usuarios.selectAll()
                                .where { Usuarios.id inList staffIds }
                                .associate { it[Usuarios.id].value to it[Usuarios.nome] }
                        } else emptyMap()

                        val redemptionDTOs = redemptionRows.map { r ->
                            val cId = r[ResgatesFidelidade.clienteId]
                            val cRow = clientsById[cId]
                            val code = cRow?.get(PontosCliente.codigoCartao)?.takeIf { it.isNotBlank() } ?: fallbackCardCode(cId)
                            ResgateFidelidadeDTO(
                                id = r[ResgatesFidelidade.id].value.toString(),
                                clienteId = cId.toString(),
                                clienteCodigo = code,
                                clienteNome = cRow?.get(PontosCliente.nome),
                                pontosUtilizados = r[ResgatesFidelidade.pontosUtilizados],
                                recompensaDescricao = r[ResgatesFidelidade.recompensaDescricao] ?: "",
                                valorRecompensa = r[ResgatesFidelidade.valorRecompensa]?.toDouble() ?: 0.0,
                                pedidoNumero = r[ResgatesFidelidade.utilizadoEmPedidoId]?.let { pedidoNumbers[it] },
                                atendenteNome = r[ResgatesFidelidade.atendenteId]?.let { staffNames[it] },
                                criadoEm = fmt.format(r[ResgatesFidelidade.createdAt])
                            )
                        }

                        FidelidadeResumoAdminDTO(
                            config = cfg,
                            totalClientes = clientRows.size,
                            totalPontosEmCirculacao = clientRows.sumOf { it[PontosCliente.saldoPontos] },
                            totalResgates = totalRedemptionsCount,
                            clientes = clientDTOs,
                            resgatesRecentes = redemptionDTOs
                        )
                    }

                    call.respond(ApiResponse(success = true, data = summary))
                } catch (e: Exception) {
                    call.application.log.error("Error loading loyalty summary", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<FidelidadeResumoAdminDTO>(success = false, error = "Erro ao carregar resumo de fidelidade")
                    )
                }
            }

            // GET /api/fidelidade/clientes/buscar?q=... - Search by card code, phone, email or name
            get("/clientes/buscar") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val rawQuery = call.request.queryParameters["q"]?.trim().orEmpty()
                val queryLower = rawQuery.lowercase()
                val queryDigits = rawQuery.filter { it.isDigit() }

                try {
                    val results = dbQuery {
                        val zone = loadStoreZone(lojaUuid)
                        val fmt = loyaltyDateTimeFmt(zone)
                        val cfg = loadLoyaltyConfig(lojaUuid)

                        val rows = PontosCliente.selectAll()
                            .where { PontosCliente.lojaId eq lojaUuid }
                            .orderBy(PontosCliente.ultimaAtividade to SortOrder.DESC, PontosCliente.createdAt to SortOrder.DESC)
                            .toList()

                        val filtered = if (queryLower.isBlank()) {
                            rows.take(20)
                        } else {
                            rows.filter { row ->
                                val id = row[PontosCliente.id].value
                                val code = (row[PontosCliente.codigoCartao] ?: fallbackCardCode(id)).lowercase()
                                val nome = row[PontosCliente.nome]?.lowercase().orEmpty()
                                val email = row[PontosCliente.email]?.lowercase().orEmpty()
                                val phoneRaw = row[PontosCliente.telefone]?.lowercase().orEmpty()
                                val phoneDigits = row[PontosCliente.telefone]?.filter { it.isDigit() }.orEmpty()

                                code.contains(queryLower) ||
                                    nome.contains(queryLower) ||
                                    email.contains(queryLower) ||
                                    phoneRaw.contains(queryLower) ||
                                    (queryDigits.length >= 3 && phoneDigits.contains(queryDigits))
                            }.take(20)
                        }

                        filtered.map { toClienteDTO(it, cfg.recompensas, fmt) }
                    }

                    call.respond(ApiResponse(success = true, data = results))
                } catch (e: Exception) {
                    call.application.log.error("Error searching loyalty customers", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<List<ClienteFidelidadeDTO>>(success = false, error = "Erro ao buscar clientes")
                    )
                }
            }

            // POST /api/fidelidade/clientes - Create customer OR instant anonymous card (FID-XXXX)
            post("/clientes") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userName = principal.getNome()
                val userPerfil = principal.getPerfil()

                try {
                    val body = call.receive<CriarClienteFidelidadeRequest>()
                    val cleanName = body.nome?.trim()?.takeIf { it.isNotBlank() }
                    val cleanPhone = body.telefone?.trim()?.takeIf { it.isNotBlank() }
                    val cleanEmail = body.email?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                    val phoneDigits = normalizeDigits(cleanPhone)

                    val outcome = dbQuery {
                        val zone = loadStoreZone(lojaUuid)
                        val fmt = loyaltyDateTimeFmt(zone)
                        val cfg = loadLoyaltyConfig(lojaUuid)

                        if (phoneDigits != null) {
                            val dupPhone = PontosCliente.selectAll()
                                .where { PontosCliente.lojaId eq lojaUuid }
                                .firstOrNull { normalizeDigits(it[PontosCliente.telefone]) == phoneDigits }
                            if (dupPhone != null) {
                                return@dbQuery HttpStatusCode.Conflict to (null to "Já existe cliente cadastrado com este telefone")
                            }
                        }
                        if (cleanEmail != null) {
                            val dupEmail = PontosCliente.selectAll()
                                .where { PontosCliente.lojaId eq lojaUuid }
                                .firstOrNull { it[PontosCliente.email]?.lowercase() == cleanEmail }
                            if (dupEmail != null) {
                                return@dbQuery HttpStatusCode.Conflict to (null to "Já existe cliente cadastrado com este e-mail")
                            }
                        }

                        val newId = UUID.randomUUID()
                        val code = generateUniqueLoyaltyCardCode(lojaUuid)
                        val now = Instant.now()

                        PontosCliente.insert {
                            it[id] = newId
                            it[lojaId] = lojaUuid
                            it[codigoCartao] = code
                            it[nome] = cleanName
                            it[telefone] = cleanPhone
                            it[email] = cleanEmail
                            it[saldoPontos] = 0
                            it[totalPontosGanhos] = 0
                            it[totalPontosUsados] = 0
                            it[historicoJson] = "[]"
                            it[ultimaAtividade] = now
                            it[createdAt] = now
                            it[updatedAt] = now
                        }

                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "insert"
                            it[tabelaAfetada] = "pontos_cliente"
                            it[registroId] = newId
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userName
                            it[perfilUsuario] = userPerfil
                            it[descricao] = "Cartão fidelidade criado: $code (${cleanName ?: "Anônimo"})"
                        }

                        val row = PontosCliente.selectAll()
                            .where { PontosCliente.id eq newId }
                            .single()
                        HttpStatusCode.Created to (toClienteDTO(row, cfg.recompensas, fmt) to null)
                    }

                    val (status, pair) = outcome
                    if (status != HttpStatusCode.Created || pair.first == null) {
                        call.respond(status, ApiResponse<ClienteFidelidadeDTO>(success = false, error = pair.second))
                        return@post
                    }

                    val created = pair.first!!
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "loyalty_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("clienteId" to created.id, "codigoCartao" to created.codigoCartao)
                        )
                    )

                    call.respond(
                        HttpStatusCode.Created,
                        ApiResponse(success = true, data = created, message = "Cartão ${created.codigoCartao} criado")
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error creating loyalty customer", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<ClienteFidelidadeDTO>(success = false, error = "Erro ao criar cartão fidelidade")
                    )
                }
            }

            // POST /api/fidelidade/clientes/{id}/ajustar - Manager/Admin manual points adjustment
            post("/clientes/{id}/ajustar") {
                val principal = call.requireRoles("gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userName = principal.getNome()
                val userPerfil = principal.getPerfil()
                val clientUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<ClienteFidelidadeDTO>(success = false, error = "clienteId inválido")
                    )

                try {
                    val body = call.receive<AjustarPontosRequest>()
                    val motivo = body.motivo.trim()
                    if (body.pontosDelta == 0) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<ClienteFidelidadeDTO>(success = false, error = "Informe um ajuste diferente de zero")
                        )
                        return@post
                    }
                    if (motivo.isBlank()) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<ClienteFidelidadeDTO>(success = false, error = "Informe o motivo do ajuste")
                        )
                        return@post
                    }

                    val outcome = dbQuery {
                        val zone = loadStoreZone(lojaUuid)
                        val fmt = loyaltyDateTimeFmt(zone)
                        val cfg = loadLoyaltyConfig(lojaUuid)
                        val row = PontosCliente.selectAll()
                            .where { (PontosCliente.id eq clientUuid) and (PontosCliente.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to (null to "Cliente não encontrado")

                        val oldBalance = row[PontosCliente.saldoPontos]
                        val newBalance = (oldBalance + body.pontosDelta).coerceAtLeast(0)
                        val actualDelta = newBalance - oldBalance
                        val now = Instant.now()
                        val code = row[PontosCliente.codigoCartao]?.takeIf { it.isNotBlank() } ?: fallbackCardCode(clientUuid)
                        val history = parseHistory(row[PontosCliente.historicoJson])
                        val nextHistory = (listOf(
                            LoyaltyHistoryEntry(
                                tipo = "ajuste",
                                pontos = actualDelta,
                                saldoApos = newBalance,
                                descricao = motivo,
                                operador = userName,
                                em = now.toString()
                            )
                        ) + history).take(50)

                        PontosCliente.update({ (PontosCliente.id eq clientUuid) and (PontosCliente.lojaId eq lojaUuid) }) {
                            it[saldoPontos] = newBalance
                            if (actualDelta > 0) {
                                it[totalPontosGanhos] = row[PontosCliente.totalPontosGanhos] + actualDelta
                            }
                            it[historicoJson] = loyaltyJson.encodeToString(nextHistory)
                            it[ultimaAtividade] = now
                            it[updatedAt] = now
                        }

                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "pontos_cliente"
                            it[registroId] = clientUuid
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userName
                            it[perfilUsuario] = userPerfil
                            it[descricao] = "Ajuste de pontos em $code: $actualDelta ($oldBalance -> $newBalance). Motivo: $motivo"
                        }

                        val updated = PontosCliente.selectAll()
                            .where { PontosCliente.id eq clientUuid }
                            .single()
                        HttpStatusCode.OK to (toClienteDTO(updated, cfg.recompensas, fmt) to null)
                    }

                    val (status, pair) = outcome
                    if (status != HttpStatusCode.OK || pair.first == null) {
                        call.respond(status, ApiResponse<ClienteFidelidadeDTO>(success = false, error = pair.second))
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "loyalty_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("clienteId" to clientUuid.toString())
                        )
                    )

                    call.respond(ApiResponse(success = true, data = pair.first, message = "Saldo ajustado com sucesso"))
                } catch (e: Exception) {
                    call.application.log.error("Error adjusting loyalty points", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<ClienteFidelidadeDTO>(success = false, error = "Erro ao ajustar pontos")
                    )
                }
            }

            // POST /api/fidelidade/resgatar - Redeem reward as discount on an unpaid order
            post("/resgatar") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userName = principal.getNome()
                val userPerfil = principal.getPerfil()

                try {
                    val body = call.receive<ResgatarFidelidadeRequest>()
                    val clientUuid = runCatching { UUID.fromString(body.clienteId) }.getOrNull()
                        ?: return@post call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "clienteId inválido")
                        )
                    val pedidoUuid = runCatching { UUID.fromString(body.pedidoId) }.getOrNull()
                        ?: return@post call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "pedidoId inválido")
                        )

                    val outcome = dbQuery {
                        val cfg = loadLoyaltyConfig(lojaUuid)
                        if (!cfg.ativo) {
                            return@dbQuery HttpStatusCode.BadRequest to mapOf("error" to "Programa de fidelidade está desativado")
                        }
                        val reward = cfg.recompensas.firstOrNull { it.id == body.recompensaId && it.ativa }
                            ?: return@dbQuery HttpStatusCode.NotFound to mapOf("error" to "Recompensa não encontrada ou inativa")

                        val clientRow = PontosCliente.selectAll()
                            .where { (PontosCliente.id eq clientUuid) and (PontosCliente.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to mapOf("error" to "Cliente fidelidade não encontrado")

                        val saldoAtual = clientRow[PontosCliente.saldoPontos]
                        if (saldoAtual < reward.pontosNecessarios) {
                            return@dbQuery HttpStatusCode.BadRequest to mapOf(
                                "error" to "Saldo insuficiente ($saldoAtual < ${reward.pontosNecessarios})"
                            )
                        }

                        val pedidoRow = Pedidos.selectAll()
                            .where { (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to mapOf("error" to "Pedido não encontrado")

                        if (pedidoRow[Pedidos.statusPagamento] == "pago") {
                            return@dbQuery HttpStatusCode.BadRequest to mapOf("error" to "Não é possível resgatar em pedido já pago")
                        }

                        val subtotal = pedidoRow[Pedidos.subtotalItens].setScale(2, RoundingMode.HALF_UP)
                        val taxaServico = pedidoRow[Pedidos.taxaServicoValor].setScale(2, RoundingMode.HALF_UP)
                        val taxaEntrega = pedidoRow[Pedidos.taxaEntrega].setScale(2, RoundingMode.HALF_UP)
                        val currentDiscount = pedidoRow[Pedidos.descontoValor].setScale(2, RoundingMode.HALF_UP)
                        val rewardDiscount = BigDecimal.valueOf(reward.valorDesconto).setScale(2, RoundingMode.HALF_UP)
                        val newDiscount = (currentDiscount + rewardDiscount).min(subtotal).setScale(2, RoundingMode.HALF_UP)
                        val appliedDiscount = (newDiscount - currentDiscount).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                        val newDescPct = if (subtotal > BigDecimal.ZERO) {
                            newDiscount.multiply(BigDecimal("100")).divide(subtotal, 2, RoundingMode.HALF_UP)
                        } else BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                        val newTotal = (subtotal - newDiscount + taxaServico + taxaEntrega).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)

                        val novoSaldo = saldoAtual - reward.pontosNecessarios
                        val code = clientRow[PontosCliente.codigoCartao]?.takeIf { it.isNotBlank() } ?: fallbackCardCode(clientUuid)
                        val numPedido = pedidoRow[Pedidos.numeroPedido]
                        val now = Instant.now()

                        val history = parseHistory(clientRow[PontosCliente.historicoJson])
                        val nextHistory = (listOf(
                            LoyaltyHistoryEntry(
                                tipo = "resgate",
                                pontos = -reward.pontosNecessarios,
                                saldoApos = novoSaldo,
                                pedidoId = pedidoUuid.toString(),
                                numeroPedido = numPedido,
                                descricao = reward.titulo,
                                operador = userName,
                                em = now.toString()
                            )
                        ) + history).take(50)

                        PontosCliente.update({ (PontosCliente.id eq clientUuid) and (PontosCliente.lojaId eq lojaUuid) }) {
                            it[saldoPontos] = novoSaldo
                            it[totalPontosUsados] = clientRow[PontosCliente.totalPontosUsados] + reward.pontosNecessarios
                            it[historicoJson] = loyaltyJson.encodeToString(nextHistory)
                            it[ultimaAtividade] = now
                            it[updatedAt] = now
                        }

                        val resgateId = UUID.randomUUID()
                        ResgatesFidelidade.insert {
                            it[id] = resgateId
                            it[lojaId] = lojaUuid
                            it[clienteId] = clientUuid
                            it[pontosUtilizados] = reward.pontosNecessarios
                            it[recompensaTipo] = reward.tipo
                            it[recompensaDescricao] = reward.titulo
                            it[valorRecompensa] = appliedDiscount
                            it[status] = "concluido"
                            it[utilizadoEmPedidoId] = pedidoUuid
                            it[atendenteId] = userUuid
                            it[createdAt] = now
                        }

                        Pedidos.update({ (Pedidos.id eq pedidoUuid) and (Pedidos.lojaId eq lojaUuid) }) {
                            it[descontoValor] = newDiscount
                            it[descontoPercentual] = newDescPct
                            it[valorTotal] = newTotal
                        }
                        upsertLoyaltyTagOnOrder(pedidoUuid, lojaUuid, code, 0, novoSaldo)

                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "insert"
                            it[tabelaAfetada] = "resgates_fidelidade"
                            it[registroId] = resgateId
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userName
                            it[perfilUsuario] = userPerfil
                            it[descricao] = "Resgate fidelidade $code no Pedido #$numPedido: ${reward.titulo} (-${reward.pontosNecessarios} pts, desc ${appliedDiscount.toPlainString()})"
                        }

                        HttpStatusCode.OK to mapOf(
                            "resgateId" to resgateId.toString(),
                            "codigoCartao" to code,
                            "recompensa" to reward.titulo,
                            "pontosUtilizados" to reward.pontosNecessarios.toString(),
                            "valorDescontoAplicado" to appliedDiscount.toPlainString(),
                            "novoSaldo" to novoSaldo.toString(),
                            "valorTotal" to newTotal.toPlainString(),
                            "pedidoId" to pedidoUuid.toString()
                        )
                    }

                    val (status, dataMap) = outcome
                    if (status != HttpStatusCode.OK) {
                        call.respond(status, ApiResponse<Map<String, String>>(success = false, error = dataMap["error"]))
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "order_status_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("pedidoId" to pedidoUuid.toString(), "valorTotal" to dataMap["valorTotal"].orEmpty())
                        )
                    )
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "loyalty_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("clienteId" to clientUuid.toString())
                        )
                    )

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = dataMap,
                            message = "Recompensa resgatada e desconto aplicado!"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error redeeming loyalty reward", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao resgatar recompensa")
                    )
                }
            }
        }
    }
}

