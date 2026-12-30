package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.ClientesDelivery
import com.menupro.server.database.tables.Entregadores
import com.menupro.server.database.tables.Gorjetas
import com.menupro.server.database.tables.ItensPedido
import com.menupro.server.database.tables.Pagamentos
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.database.tables.Produtos
import com.menupro.server.database.tables.RotasEntrega
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.ApiResponse
import com.menupro.server.models.VariacaoSelecionadaDTO
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireModule
import com.menupro.server.plugins.requireModuleOrRoles
import com.menupro.server.plugins.requireRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.sql.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private fun delDateFmt(zone: ZoneId): DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(zone)
private val deliveryJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private fun normalizePhoneDigits(raw: String): String = raw.filter { it.isDigit() }

private fun formatStructuredAddress(addr: EnderecoEstruturadoDTO): String {
    val sb = StringBuilder()
    sb.append(addr.rua.trim())
    if (addr.numero.isNotBlank()) {
        sb.append(", ").append(addr.numero.trim())
    }
    addr.complemento?.trim()?.takeIf { it.isNotBlank() }?.let {
        sb.append(" (").append(it).append(")")
    }
    addr.bairro?.trim()?.takeIf { it.isNotBlank() }?.let {
        sb.append(" - ").append(it)
    }
    addr.cep?.trim()?.takeIf { it.isNotBlank() }?.let {
        sb.append(" • CEP ").append(it)
    }
    addr.referencia?.trim()?.takeIf { it.isNotBlank() }?.let {
        sb.append(" • Ref: ").append(it)
    }
    return sb.toString()
}

private val VALID_DELIVERY_ORIGINS = setOf("whatsapp", "telefone", "balcao", "site_proprio", "ifood", "uber_eats")
private val VALID_DELIVERY_PAYMENT_METHODS = setOf("dinheiro", "cartao_credito", "cartao_debito", "pix", "pix_online", "voucher", "outro")

private fun normalizeDeliveryPayment(raw: String): String {
    return when (raw.trim().lowercase()) {
        "credito", "cartao_credito" -> "cartao_credito"
        "debito", "cartao_debito" -> "cartao_debito"
        "pix", "pix_online", "dinheiro", "voucher", "outro" -> raw.trim().lowercase()
        else -> "dinheiro"
    }
}

private data class DeliveryMeta(
    val pagamentoNaEntrega: Boolean = true,
    val formaPagamento: String = "dinheiro",
    val trocoPara: Double? = null,
    val entregaExterna: Boolean = false
)

private val META_REGEX = Regex("\\[DELIVERY_META\\|([^\\]]+)]")

@Serializable
data class CourierOfflineActionRequest(
    val idempotencyKey: String? = null,
    val occurredAt: String? = null
)

internal enum class CourierTransitionDecision { APPLY, ALREADY_APPLIED, CONFLICT }

internal fun evaluateCourierArrivalTransition(currentStatus: String): CourierTransitionDecision = when (currentStatus) {
    "saiu_para_entrega" -> CourierTransitionDecision.APPLY
    "chegou_no_destino", "retornando", "concluida" -> CourierTransitionDecision.ALREADY_APPLIED
    else -> CourierTransitionDecision.CONFLICT
}

internal fun evaluateCourierDeliveryTransition(currentStatus: String): CourierTransitionDecision = when (currentStatus) {
    "saiu_para_entrega", "chegou_no_destino" -> CourierTransitionDecision.APPLY
    "retornando", "concluida" -> CourierTransitionDecision.ALREADY_APPLIED
    else -> CourierTransitionDecision.CONFLICT
}

internal fun resolveOfflineActionInstant(occurredAtRaw: String?, now: Instant = Instant.now()): Instant {
    val parsed = occurredAtRaw?.trim()?.takeIf { it.isNotBlank() }?.let {
        runCatching { Instant.parse(it) }.getOrNull()
    } ?: return now
    val maxFuture = now.plusSeconds(60)
    val minPast = now.minusSeconds(86_400)
    return if (parsed.isAfter(maxFuture) || parsed.isBefore(minPast)) now else parsed
}

private fun encodeDeliveryMeta(meta: DeliveryMeta, obs: String?): String {
    val parts = mutableListOf(
        "pag_entrega=${meta.pagamentoNaEntrega}",
        "forma=${meta.formaPagamento}",
        "externa=${meta.entregaExterna}"
    )
    if (meta.trocoPara != null && meta.trocoPara > 0.0) {
        parts += "troco=${String.format(Locale.US, "%.2f", meta.trocoPara)}"
    }
    val tag = "[DELIVERY_META|${parts.joinToString("|")}]"
    val cleanObs = obs?.trim()?.takeIf { it.isNotBlank() }
    return if (cleanObs != null) "$tag\n$cleanObs" else tag
}

private fun parseDeliveryMeta(raw: String?, fallbackForma: String?, statusPagamento: String): Pair<DeliveryMeta, String?> {
    val match = raw?.let { META_REGEX.find(it) }
    val cleanObs = raw?.replace(META_REGEX, "")?.trim()?.takeIf { it.isNotBlank() }
    if (match == null) {
        return DeliveryMeta(
            pagamentoNaEntrega = statusPagamento != "pago",
            formaPagamento = fallbackForma ?: "dinheiro",
            trocoPara = null,
            entregaExterna = false
        ) to cleanObs
    }
    val kv = match.groupValues[1].split("|").mapNotNull { entry ->
        val idx = entry.indexOf('=')
        if (idx <= 0) null else entry.substring(0, idx) to entry.substring(idx + 1)
    }.toMap()
    return DeliveryMeta(
        pagamentoNaEntrega = kv["pag_entrega"]?.toBooleanStrictOrNull() ?: (statusPagamento != "pago"),
        formaPagamento = kv["forma"]?.takeIf { it in VALID_DELIVERY_PAYMENT_METHODS } ?: fallbackForma ?: "dinheiro",
        trocoPara = kv["troco"]?.toDoubleOrNull(),
        entregaExterna = kv["externa"]?.toBooleanStrictOrNull() ?: false
    ) to cleanObs
}

private fun buildPaymentInstruction(
    meta: DeliveryMeta,
    statusPagamento: String,
    totalPedido: Double
): Pair<String, Double?> {
    if (statusPagamento == "pago" || !meta.pagamentoNaEntrega) {
        return "JA PAGO - NAO COBRAR" to null
    }
    return when (meta.formaPagamento) {
        "cartao_credito" -> "LEVAR MAQUININHA (CREDITO)" to null
        "cartao_debito" -> "LEVAR MAQUININHA (DEBITO)" to null
        "pix", "pix_online" -> "COBRAR PIX NA ENTREGA" to null
        "voucher" -> "LEVAR MAQUININHA (VOUCHER)" to null
        "dinheiro" -> {
            val troco = meta.trocoPara?.let { (it - totalPedido).takeIf { d -> d > 0.0 } }
                ?.let { BigDecimal.valueOf(it).setScale(2, RoundingMode.HALF_UP).toDouble() }
            if (troco != null) {
                "COBRAR DINHEIRO • TROCO R$ ${String.format(Locale.US, "%.2f", troco)}" to troco
            } else {
                "COBRAR DINHEIRO (SEM TROCO)" to null
            }
        }
        else -> "COBRAR NA ENTREGA" to null
    }
}

@Serializable
data class EntregadorDTO(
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
data class SalvarEntregadorRequest(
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
data class EnderecoEstruturadoDTO(
    val cep: String? = null,
    val rua: String,
    val numero: String,
    val bairro: String? = null,
    val complemento: String? = null,
    val referencia: String? = null
)

@Serializable
data class ClienteDeliveryDTO(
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
data class DeliveryItemDTO(
    val produtoId: String,
    val nomeProduto: String,
    val quantidade: Int,
    val precoTotal: Double,
    val observacao: String? = null,
    val variacoes: List<VariacaoSelecionadaDTO> = emptyList()
)

@Serializable
data class DeliveryItemRequest(
    val produtoId: String,
    val quantidade: Int,
    val observacao: String? = null,
    val variacoes: List<VariacaoSelecionadaDTO> = emptyList()
)

@Serializable
data class DeliveryRotaDTO(
    val id: String,
    val pedidoId: String,
    val numeroPedido: Int,
    val origem: String,
    val clienteNome: String,
    val clienteTelefone: String? = null,
    val enderecoEntrega: String,
    val statusRota: String,
    val statusPedido: String,
    val statusPagamento: String,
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
    val subtotal: Double,
    val taxaEntrega: Double,
    val total: Double,
    val tempoEstimadoMinutos: Int? = null,
    val observacoes: String? = null,
    val horaPedido: String,
    val horaSaida: String? = null,
    val horaChegadaDestino: String? = null,
    val horaRetorno: String? = null,
    val horaConclusao: String? = null,
    val sugeridoEntregadorId: String? = null,
    val sugeridoEntregadorNome: String? = null,
    val itens: List<DeliveryItemDTO> = emptyList()
)

private fun pairReadyRoutesWithQueue(
    readyRoutes: List<DeliveryRotaDTO>,
    queueCouriers: List<EntregadorDTO>
): List<DeliveryRotaDTO> {
    return readyRoutes.mapIndexed { idx, rota ->
        val suggested = queueCouriers.getOrNull(idx)
        rota.copy(
            sugeridoEntregadorId = suggested?.id,
            sugeridoEntregadorNome = suggested?.nome
        )
    }
}

@Serializable
data class DespacharLoteRequest(
    val rotaIds: List<String>,
    val entregadorId: String
)

@Serializable
data class CourierDashboardDTO(
    val entregador: EntregadorDTO? = null,
    val todosEntregadores: List<EntregadorDTO> = emptyList(),
    val filaEntregadores: List<EntregadorDTO> = emptyList(),
    val pedidosProntos: List<DeliveryRotaDTO> = emptyList(),
    val minhasEntregas: List<DeliveryRotaDTO> = emptyList(),
    val aguardandoAcerto: List<DeliveryRotaDTO> = emptyList(),
    val concluidasHoje: Int = 0
)

private val ACTIVE_DELIVERY_STATUSES = listOf("saiu_para_entrega", "chegou_no_destino")
private val OPEN_COURIER_ROUTE_STATUSES = listOf("saiu_para_entrega", "chegou_no_destino", "retornando")
private val DELIVERY_STAFF_AND_COURIER_ROLES = setOf("caixa", "gerente", "admin", "entregador")

private fun loadEnrichedCouriers(lojaUuid: UUID): List<EntregadorDTO> {
    val delDateFormatter = delDateFmt(loadStoreZone(lojaUuid))
    val rows = Entregadores.selectAll()
        .where { Entregadores.lojaId eq lojaUuid }
        .toList()
    if (rows.isEmpty()) return emptyList()

    val activeRoutes = RotasEntrega.selectAll()
        .where {
            (RotasEntrega.lojaId eq lojaUuid) and
                (RotasEntrega.entregadorId.isNotNull()) and
                (RotasEntrega.status inList OPEN_COURIER_ROUTE_STATUSES)
        }
        .toList()

    val activeCountByCourier = mutableMapOf<UUID, Int>()
    val pendingSettleByCourier = mutableMapOf<UUID, Int>()
    activeRoutes.forEach { r ->
        val cId = r[RotasEntrega.entregadorId] ?: return@forEach
        if (r[RotasEntrega.status] == "retornando") {
            pendingSettleByCourier[cId] = (pendingSettleByCourier[cId] ?: 0) + 1
        } else {
            activeCountByCourier[cId] = (activeCountByCourier[cId] ?: 0) + 1
        }
    }

    val now = Instant.now()
    val queueRows = rows.filter { row ->
        val cId = row[Entregadores.id].value
        row[Entregadores.ativo] &&
            row[Entregadores.disponivel] &&
            (activeCountByCourier[cId] ?: 0) == 0 &&
            (pendingSettleByCourier[cId] ?: 0) == 0
    }.sortedWith(compareBy<ResultRow> { it[Entregadores.disponivelDesde] }.thenBy { it[Entregadores.nome].lowercase() })

    val queuePosById = queueRows.mapIndexed { idx, row -> row[Entregadores.id].value to (idx + 1) }.toMap()

    return rows.map { row ->
        val cId = row[Entregadores.id].value
        val pos = queuePosById[cId]
        val dispSince = row[Entregadores.disponivelDesde]
        val minInQueue = if (pos != null) Duration.between(dispSince, now).toMinutes().coerceAtLeast(0L) else null
        EntregadorDTO(
            id = cId.toString(),
            usuarioId = row[Entregadores.usuarioId]?.toString(),
            nome = row[Entregadores.nome],
            telefone = row[Entregadores.telefone],
            tipoVeiculo = row[Entregadores.tipoVeiculo],
            placaVeiculo = row[Entregadores.placaVeiculo],
            corVeiculo = row[Entregadores.corVeiculo],
            pixChave = row[Entregadores.pixChave],
            ativo = row[Entregadores.ativo],
            disponivel = row[Entregadores.disponivel],
            disponivelDesde = delDateFormatter.format(dispSince),
            maxPedidosSimultaneos = row[Entregadores.maxPedidosSimultaneos].coerceAtLeast(1),
            entregasAtivas = activeCountByCourier[cId] ?: 0,
            acertosPendentes = pendingSettleByCourier[cId] ?: 0,
            posicaoFila = pos,
            minutosNaFila = minInQueue
        )
    }.sortedWith(
        compareBy<EntregadorDTO>(
            { dto ->
                when {
                    dto.posicaoFila != null -> 0
                    dto.entregasAtivas > 0 -> 1
                    dto.acertosPendentes > 0 -> 2
                    dto.ativo && !dto.disponivel -> 3
                    else -> 4
                }
            },
            { it.posicaoFila ?: Int.MAX_VALUE },
            { it.nome.lowercase() }
        )
    )
}

private fun maybeReturnCourierToQueue(lojaUuid: UUID, courierId: UUID, now: Instant) {
    val openCount = RotasEntrega.selectAll()
        .where {
            (RotasEntrega.lojaId eq lojaUuid) and
                (RotasEntrega.entregadorId eq courierId) and
                (RotasEntrega.status inList OPEN_COURIER_ROUTE_STATUSES)
        }
        .count()
    if (openCount == 0L) {
        Entregadores.update({ (Entregadores.id eq courierId) and (Entregadores.lojaId eq lojaUuid) }) {
            it[disponivel] = true
            it[disponivelDesde] = now
            it[updatedAt] = now
        }
    }
}

private fun resolveTargetCourierId(
    lojaUuid: UUID,
    userUuid: UUID?,
    perfil: String,
    requestedCourierId: String?
): UUID? {
    if (perfil == "entregador") {
        if (userUuid == null) return null
        val byUserId = Entregadores.selectAll()
            .where { (Entregadores.lojaId eq lojaUuid) and (Entregadores.usuarioId eq userUuid) and (Entregadores.ativo eq true) }
            .singleOrNull()
        if (byUserId != null) return byUserId[Entregadores.id].value

        val userEmail = Usuarios.selectAll()
            .where { (Usuarios.id eq userUuid) and (Usuarios.lojaId eq lojaUuid) }
            .singleOrNull()
            ?.get(Usuarios.email)
            ?.trim()
            ?.lowercase()
        if (!userEmail.isNullOrBlank()) {
            val byEmail = Entregadores.selectAll()
                .where { (Entregadores.lojaId eq lojaUuid) and (Entregadores.email.lowerCase() eq userEmail) and (Entregadores.ativo eq true) }
                .singleOrNull()
            if (byEmail != null) return byEmail[Entregadores.id].value
        }
        return null
    }

    // Admin / Gerente preview mode
    val parsedReq = requestedCourierId?.takeIf { it.isNotBlank() }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    if (parsedReq != null) {
        val valid = Entregadores.selectAll()
            .where { (Entregadores.id eq parsedReq) and (Entregadores.lojaId eq lojaUuid) }
            .singleOrNull()
        if (valid != null) return parsedReq
    }
    val enriched = loadEnrichedCouriers(lojaUuid)
    return enriched.firstOrNull { it.ativo }?.id?.let { UUID.fromString(it) }
        ?: enriched.firstOrNull()?.id?.let { UUID.fromString(it) }
}

private fun mapRotasToDTO(rotas: List<ResultRow>): List<DeliveryRotaDTO> {
    if (rotas.isEmpty()) return emptyList()
    val delDateFormatter = delDateFmt(loadStoreZone(rotas.first()[RotasEntrega.lojaId]))

    val pedidoIds = rotas.map { it[RotasEntrega.pedidoId] }.distinct()
    val pedidosMap = Pedidos.selectAll()
        .where { Pedidos.id inList pedidoIds }
        .associateBy { it[Pedidos.id].value }
    val itemsByPedido = ItensPedido.selectAll()
        .where { ItensPedido.pedidoId inList pedidoIds }
        .groupBy { it[ItensPedido.pedidoId] }
    val courierIds = rotas.mapNotNull { it[RotasEntrega.entregadorId] }.distinct()
    val courierNameById = if (courierIds.isNotEmpty()) {
        Entregadores.selectAll()
            .where { Entregadores.id inList courierIds }
            .associate { it[Entregadores.id].value to it[Entregadores.nome] }
    } else emptyMap()
    val staffIds = pedidosMap.values.flatMap {
        listOfNotNull(it[Pedidos.garcomResponsavelId], it[Pedidos.cheffResponsavelId])
    }.distinct()
    val staffNameById = if (staffIds.isNotEmpty()) {
        Usuarios.selectAll()
            .where { Usuarios.id inList staffIds }
            .associate { it[Usuarios.id].value to it[Usuarios.nome] }
    } else emptyMap()

    return rotas.mapNotNull { r ->
        val ped = pedidosMap[r[RotasEntrega.pedidoId]] ?: return@mapNotNull null
        val statusPag = ped[Pedidos.statusPagamento]
        val total = ped[Pedidos.valorTotal].toDouble()
        val (meta, cleanObs) = parseDeliveryMeta(r[RotasEntrega.observacoes], ped[Pedidos.formaPagamento], statusPag)
        val (instr, trocoLevar) = buildPaymentInstruction(meta, statusPag, total)
        val eId = r[RotasEntrega.entregadorId]

        DeliveryRotaDTO(
            id = r[RotasEntrega.id].value.toString(),
            pedidoId = ped[Pedidos.id].value.toString(),
            numeroPedido = ped[Pedidos.numeroPedido],
            origem = ped[Pedidos.origem],
            clienteNome = ped[Pedidos.clienteNome] ?: "Cliente Delivery",
            clienteTelefone = ped[Pedidos.clienteTelefone],
            enderecoEntrega = r[RotasEntrega.enderecoEntrega] ?: ped[Pedidos.clienteEndereco] ?: "",
            statusRota = r[RotasEntrega.status],
            statusPedido = ped[Pedidos.status],
            statusPagamento = statusPag,
            entregaExterna = meta.entregaExterna,
            entregadorId = eId?.toString(),
            entregadorNome = eId?.let { courierNameById[it] },
            atendenteNome = ped[Pedidos.garcomResponsavelId]?.let { staffNameById[it] },
            cheffNome = ped[Pedidos.cheffResponsavelId]?.let { staffNameById[it] },
            pagamentoNaEntrega = meta.pagamentoNaEntrega,
            formaPagamento = meta.formaPagamento,
            trocoPara = meta.trocoPara,
            trocoLevar = trocoLevar,
            instrucaoPagamento = instr,
            subtotal = ped[Pedidos.subtotalItens].toDouble(),
            taxaEntrega = ped[Pedidos.taxaEntrega].toDouble(),
            total = total,
            tempoEstimadoMinutos = r[RotasEntrega.tempoEstimadoMinutos],
            observacoes = cleanObs,
            horaPedido = delDateFormatter.format(ped[Pedidos.horaPedido]),
            horaSaida = r[RotasEntrega.horaSaida]?.let { delDateFormatter.format(it) },
            horaChegadaDestino = r[RotasEntrega.horaChegadaDestino]?.let { delDateFormatter.format(it) },
            horaRetorno = r[RotasEntrega.horaRetorno]?.let { delDateFormatter.format(it) },
            horaConclusao = r[RotasEntrega.horaConclusao]?.let { delDateFormatter.format(it) },
            itens = itemsByPedido[ped[Pedidos.id].value].orEmpty().map { itemRow ->
                val parsedVars = itemRow[ItensPedido.variacoesJson].let { rawJson ->
                    runCatching { deliveryJson.decodeFromString<List<VariacaoSelecionadaDTO>>(rawJson) }.getOrDefault(emptyList())
                }
                DeliveryItemDTO(
                    produtoId = itemRow[ItensPedido.produtoId]?.toString() ?: "",
                    nomeProduto = itemRow[ItensPedido.nomeProduto],
                    quantidade = itemRow[ItensPedido.quantidade],
                    precoTotal = itemRow[ItensPedido.precoTotal].toDouble(),
                    observacao = itemRow[ItensPedido.observacaoItem],
                    variacoes = parsedVars
                )
            }
        )
    }
}

@Serializable
data class CriarDeliveryPedidoRequest(
    val clienteNome: String,
    val clienteTelefone: String,
    val enderecoEntrega: String = "",
    val enderecoEstruturado: EnderecoEstruturadoDTO? = null,
    val origem: String = "whatsapp",
    val taxaEntrega: Double = 0.0,
    val tempoEstimadoMinutos: Int? = 40,
    val pagamentoNaEntrega: Boolean = true,
    val formaPagamento: String = "dinheiro",
    val trocoPara: Double? = null,
    val entregaExterna: Boolean = false,
    val observacoes: String? = null,
    val itens: List<DeliveryItemRequest>
)

@Serializable
data class DespacharEntregaRequest(
    val entregadorId: String? = null
)

@Serializable
data class ConcluirEntregaRequest(
    val confirmarPagamento: Boolean = true,
    val formaPagamentoReal: String? = null,
    val gorjetaIncluida: Double = 0.0,
    val observacao: String? = null
)

fun Route.deliveryRoutes() {
    authenticate("auth-jwt") {

        // ==================== ENTREGADORES ====================
        route("/api/entregadores") {
            requireModule("delivery")
            get {
                val principal = call.requireRoles("caixa", "gerente", "admin", "entregador") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val list = dbQuery { loadEnrichedCouriers(lojaUuid) }
                    call.respond(ApiResponse(success = true, data = list))
                } catch (e: Exception) {
                    call.application.log.error("Error listing couriers", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<List<EntregadorDTO>>(success = false, error = "Erro ao listar entregadores"))
                }
            }

            post {
                val principal = call.requireRoles("gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val req = call.receive<SalvarEntregadorRequest>()
                    if (req.nome.isBlank() || req.telefone.isBlank()) {
                        call.respond(HttpStatusCode.BadRequest, ApiResponse<EntregadorDTO>(success = false, error = "Nome e telefone do entregador são obrigatórios."))
                        return@post
                    }
                    val linkedUserUuid = req.usuarioId?.takeIf { it.isNotBlank() }?.let {
                        runCatching { UUID.fromString(it) }.getOrNull()
                            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<EntregadorDTO>(success = false, error = "usuarioId inválido."))
                    }
                    val maxOrders = req.maxPedidosSimultaneos.coerceIn(1, 10)
                    val now = Instant.now()
                    val dto = dbQuery {
                        if (linkedUserUuid != null) {
                            val existsUser = Usuarios.selectAll()
                                .where { (Usuarios.id eq linkedUserUuid) and (Usuarios.lojaId eq lojaUuid) }
                                .count() > 0
                            if (!existsUser) return@dbQuery null
                        }
                        val inserted = Entregadores.insert {
                            it[lojaId] = lojaUuid
                            it[usuarioId] = linkedUserUuid
                            it[nome] = req.nome.trim()
                            it[telefone] = req.telefone.trim()
                            it[tipoVeiculo] = req.tipoVeiculo?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[placaVeiculo] = req.placaVeiculo?.trim()?.uppercase()?.takeIf { v -> v.isNotBlank() }
                            it[corVeiculo] = req.corVeiculo?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[pixChave] = req.pixChave?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[ativo] = req.ativo
                            it[disponivel] = req.disponivel
                            it[disponivelDesde] = now
                            it[maxPedidosSimultaneos] = maxOrders
                            it[createdAt] = now
                            it[updatedAt] = now
                        }
                        val createdId = inserted[Entregadores.id].value.toString()
                        loadEnrichedCouriers(lojaUuid).first { it.id == createdId }
                    }
                    if (dto == null) {
                        call.respond(HttpStatusCode.BadRequest, ApiResponse<EntregadorDTO>(success = false, error = "Usuário vinculado não encontrado nesta loja."))
                        return@post
                    }
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("entregadorId" to dto.id)),
                        targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                    )
                    call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = dto, message = "Entregador cadastrado!"))
                } catch (e: Exception) {
                    call.application.log.error("Error creating courier", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<EntregadorDTO>(success = false, error = "Erro ao cadastrar entregador"))
                }
            }

            put("/{id}") {
                val principal = call.requireRoles("gerente", "admin") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val idUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<EntregadorDTO>(success = false, error = "ID inválido."))

                try {
                    val req = call.receive<SalvarEntregadorRequest>()
                    if (req.nome.isBlank() || req.telefone.isBlank()) {
                        call.respond(HttpStatusCode.BadRequest, ApiResponse<EntregadorDTO>(success = false, error = "Nome e telefone obrigatórios."))
                        return@put
                    }
                    val linkedUserUuid = req.usuarioId?.takeIf { it.isNotBlank() }?.let {
                        runCatching { UUID.fromString(it) }.getOrNull()
                            ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<EntregadorDTO>(success = false, error = "usuarioId inválido."))
                    }
                    val maxOrders = req.maxPedidosSimultaneos.coerceIn(1, 10)
                    val now = Instant.now()
                    val outcome = dbQuery {
                        val existing = Entregadores.selectAll()
                            .where { (Entregadores.id eq idUuid) and (Entregadores.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to ("Entregador não encontrado." to null as EntregadorDTO?)
                        if (linkedUserUuid != null) {
                            val existsUser = Usuarios.selectAll()
                                .where { (Usuarios.id eq linkedUserUuid) and (Usuarios.lojaId eq lojaUuid) }
                                .count() > 0
                            if (!existsUser) return@dbQuery HttpStatusCode.BadRequest to ("Usuário vinculado não encontrado nesta loja." to null)
                        }
                        val becameAvailable = !existing[Entregadores.disponivel] && req.disponivel
                        Entregadores.update({ (Entregadores.id eq idUuid) and (Entregadores.lojaId eq lojaUuid) }) {
                            it[usuarioId] = linkedUserUuid
                            it[nome] = req.nome.trim()
                            it[telefone] = req.telefone.trim()
                            it[tipoVeiculo] = req.tipoVeiculo?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[placaVeiculo] = req.placaVeiculo?.trim()?.uppercase()?.takeIf { v -> v.isNotBlank() }
                            it[corVeiculo] = req.corVeiculo?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[pixChave] = req.pixChave?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[ativo] = req.ativo
                            it[disponivel] = req.disponivel
                            it[maxPedidosSimultaneos] = maxOrders
                            if (becameAvailable) it[disponivelDesde] = now
                            it[updatedAt] = now
                        }
                        val updatedDto = loadEnrichedCouriers(lojaUuid).firstOrNull { it.id == idUuid.toString() }
                        HttpStatusCode.OK to ("" to updatedDto)
                    }
                    if (outcome.first != HttpStatusCode.OK) {
                        call.respond(outcome.first, ApiResponse<EntregadorDTO>(success = false, error = outcome.second.first))
                        return@put
                    }
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("entregadorId" to idUuid.toString())),
                        targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                    )
                    call.respond(ApiResponse(success = true, data = outcome.second.second, message = "Entregador atualizado!"))
                } catch (e: Exception) {
                    call.application.log.error("Error updating courier", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<EntregadorDTO>(success = false, error = "Erro ao atualizar entregador"))
                }
            }

            patch("/{id}/disponibilidade") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@patch
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val idUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "ID inválido."))

                try {
                    val body = call.receive<Map<String, Boolean>>()
                    val disp = body["disponivel"] ?: true
                    val now = Instant.now()
                    val outcome = dbQuery {
                        val existing = Entregadores.selectAll()
                            .where { (Entregadores.id eq idUuid) and (Entregadores.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to "Entregador não encontrado."

                        if (disp) {
                            val activeCount = RotasEntrega.selectAll()
                                .where {
                                    (RotasEntrega.lojaId eq lojaUuid) and
                                        (RotasEntrega.entregadorId eq idUuid) and
                                        (RotasEntrega.status inList ACTIVE_DELIVERY_STATUSES)
                                }.count()
                            val pendingSettle = RotasEntrega.selectAll()
                                .where {
                                    (RotasEntrega.lojaId eq lojaUuid) and
                                        (RotasEntrega.entregadorId eq idUuid) and
                                        (RotasEntrega.status eq "retornando")
                                }.count()
                            if (pendingSettle > 0) {
                                return@dbQuery HttpStatusCode.Conflict to "Este entregador possui $pendingSettle acerto(s) pendente(s) no Caixa. Confirme o acerto antes de voltar à fila."
                            }
                            if (activeCount > 0) {
                                return@dbQuery HttpStatusCode.Conflict to "Este entregador possui $activeCount entrega(s) ativa(s) em andamento."
                            }
                        }

                        val becameAvailable = !existing[Entregadores.disponivel] && disp
                        Entregadores.update({ (Entregadores.id eq idUuid) and (Entregadores.lojaId eq lojaUuid) }) {
                            it[disponivel] = disp
                            if (becameAvailable) it[disponivelDesde] = now
                            it[updatedAt] = now
                        }
                        HttpStatusCode.OK to ""
                    }
                    if (outcome.first != HttpStatusCode.OK) {
                        call.respond(outcome.first, ApiResponse<Map<String, String>>(success = false, error = outcome.second))
                        return@patch
                    }
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("entregadorId" to idUuid.toString())),
                        targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                    )
                    call.respond(ApiResponse(success = true, data = mapOf("id" to idUuid.toString(), "disponivel" to disp.toString())))
                } catch (e: Exception) {
                    call.application.log.error("Error toggling courier availability", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao alterar disponibilidade"))
                }
            }
        }

        // ==================== DELIVERY ROTAS & PEDIDOS ====================
        route("/api/delivery") {
            requireModule("delivery")
            get("/clientes/buscar") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val rawQuery = call.request.queryParameters["q"]?.trim().orEmpty()
                if (rawQuery.length < 2) {
                    call.respond(ApiResponse(success = true, data = emptyList<ClienteDeliveryDTO>()))
                    return@get
                }

                try {
                    val digits = normalizePhoneDigits(rawQuery)
                    val queryLower = rawQuery.lowercase()
                    val list = dbQuery {
                        ClientesDelivery.selectAll()
                            .where { ClientesDelivery.lojaId eq lojaUuid }
                            .orderBy(ClientesDelivery.ultimoPedidoEm, SortOrder.DESC)
                            .toList()
                            .filter { row ->
                                val telMatch = digits.length >= 2 && row[ClientesDelivery.telefoneNormalizado].contains(digits)
                                val nameMatch = row[ClientesDelivery.nome].lowercase().contains(queryLower)
                                telMatch || nameMatch
                            }
                            .take(10)
                            .map { row ->
                                ClienteDeliveryDTO(
                                    id = row[ClientesDelivery.id].value.toString(),
                                    nome = row[ClientesDelivery.nome],
                                    telefone = row[ClientesDelivery.telefone],
                                    cep = row[ClientesDelivery.cep],
                                    rua = row[ClientesDelivery.rua],
                                    numero = row[ClientesDelivery.numero],
                                    bairro = row[ClientesDelivery.bairro],
                                    complemento = row[ClientesDelivery.complemento],
                                    referencia = row[ClientesDelivery.referencia],
                                    totalPedidos = row[ClientesDelivery.totalPedidos]
                                )
                            }
                    }
                    call.respond(ApiResponse(success = true, data = list))
                } catch (e: Exception) {
                    call.application.log.error("Error searching delivery customers", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<List<ClienteDeliveryDTO>>(success = false, error = "Erro ao buscar clientes"))
                }
            }

            get("/rotas") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val filtro = call.request.queryParameters["filtro"]?.trim()?.lowercase()?.ifBlank { "ativas" } ?: "ativas"

                try {
                    val list = dbQuery {
                        var query = RotasEntrega.selectAll().where { RotasEntrega.lojaId eq lojaUuid }
                        when (filtro) {
                            "ativas" -> query = query.andWhere {
                                RotasEntrega.status inList listOf("aguardando", "saiu_para_entrega", "chegou_no_destino", "retornando")
                            }
                            "prontos" -> query = query.andWhere { RotasEntrega.status eq "aguardando" }
                            "aguardando" -> query = query.andWhere { RotasEntrega.status eq "aguardando" }
                            "saiu_para_entrega" -> query = query.andWhere {
                                RotasEntrega.status inList ACTIVE_DELIVERY_STATUSES
                            }
                            "acerto_pendente" -> query = query.andWhere { RotasEntrega.status eq "retornando" }
                            "concluida" -> query = query.andWhere { RotasEntrega.status eq "concluida" }
                        }

                        val rotas = query.orderBy(RotasEntrega.createdAt, SortOrder.DESC).limit(100).toList()
                        val mapped = mapRotasToDTO(rotas)
                        if (filtro == "prontos") mapped.filter { it.statusPedido == "pronto" } else mapped
                    }

                    call.respond(ApiResponse(success = true, data = list))
                } catch (e: Exception) {
                    call.application.log.error("Error listing delivery routes", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<List<DeliveryRotaDTO>>(success = false, error = "Erro ao listar entregas"))
                }
            }

            post("/pedidos") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()

                try {
                    val req = call.receive<CriarDeliveryPedidoRequest>()
                    val structured = req.enderecoEstruturado?.takeIf { it.rua.isNotBlank() && it.numero.isNotBlank() }
                    val resolvedAddress = structured?.let { formatStructuredAddress(it) } ?: req.enderecoEntrega.trim()
                    if (req.clienteNome.isBlank() || req.clienteTelefone.isBlank() || resolvedAddress.isBlank()) {
                        call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "Nome, telefone e endereço (rua e número) são obrigatórios."))
                        return@post
                    }
                    if (req.itens.isEmpty() || req.itens.any { it.quantidade <= 0 }) {
                        call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "Adicione pelo menos 1 item válido ao pedido."))
                        return@post
                    }
                    val origemValid = req.origem.trim().lowercase().takeIf { it in VALID_DELIVERY_ORIGINS } ?: "whatsapp"
                    val formaValid = normalizeDeliveryPayment(req.formaPagamento)
                    val taxaBd = BigDecimal.valueOf(maxOf(0.0, req.taxaEntrega)).setScale(2, RoundingMode.HALF_UP)

                    val prodUuids = req.itens.mapNotNull { runCatching { UUID.fromString(it.produtoId) }.getOrNull() }.distinct()
                    if (prodUuids.size != req.itens.map { it.produtoId }.distinct().size) {
                        call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "Um ou mais produtoId inválidos."))
                        return@post
                    }

                    val outcome = dbQuery {
                        val prodsMap = Produtos.selectAll()
                            .where { (Produtos.lojaId eq lojaUuid) and (Produtos.id inList prodUuids) and (Produtos.ativo eq true) }
                            .associateBy { it[Produtos.id].value }
                        val variacoesMap = loadVariacoesByProduto(prodUuids)

                        var subtotal = BigDecimal.ZERO
                        data class Line(
                            val prodId: UUID,
                            val nome: String,
                            val qty: Int,
                            val variacoesJson: String,
                            val unitBase: BigDecimal,
                            val unitAdd: BigDecimal,
                            val unitFinal: BigDecimal,
                            val total: BigDecimal,
                            val obs: String?
                        )
                        val lines = mutableListOf<Line>()
                        for (item in req.itens) {
                            val pUuid = UUID.fromString(item.produtoId)
                            val pRow = prodsMap[pUuid]
                                ?: return@dbQuery Result.failure<Map<String, String>>(IllegalArgumentException("Produto não encontrado ou inativo."))

                            val prodVariacoes = variacoesMap[pUuid].orEmpty()
                            val optionsById = prodVariacoes
                                .flatMap { v -> v.opcoes.map { o -> o.id to (v to o) } }
                                .toMap()
                            val optionsByNames = prodVariacoes
                                .flatMap { v ->
                                    v.opcoes.map { o ->
                                        (v.nomeVariacao.trim().lowercase() to o.nomeOpcao.trim().lowercase()) to (v to o)
                                    }
                                }
                                .toMap()

                            val resolvedVariacoes = mutableListOf<VariacaoSelecionadaDTO>()
                            val selectedVariationIds = mutableSetOf<String>()
                            for (sel in item.variacoes) {
                                val match = sel.opcaoId?.takeIf { it.isNotBlank() }?.let { optionsById[it] }
                                    ?: optionsByNames[sel.nomeVariacao.trim().lowercase() to sel.nomeOpcao.trim().lowercase()]
                                    ?: return@dbQuery Result.failure<Map<String, String>>(
                                        IllegalArgumentException("Opção inválida para ${pRow[Produtos.nome]}: ${sel.nomeVariacao} - ${sel.nomeOpcao}")
                                    )
                                val (variacao, opcao) = match
                                if (!opcao.disponivel) {
                                    return@dbQuery Result.failure<Map<String, String>>(
                                        IllegalArgumentException("Opção indisponível: ${opcao.nomeOpcao}")
                                    )
                                }
                                selectedVariationIds += variacao.id
                                resolvedVariacoes += VariacaoSelecionadaDTO(
                                    opcaoId = opcao.id,
                                    nomeVariacao = variacao.nomeVariacao,
                                    nomeOpcao = opcao.nomeOpcao,
                                    precoAdicional = opcao.precoAdicional
                                )
                            }

                            val missingRequired = prodVariacoes.firstOrNull { v ->
                                v.obrigatorio && v.opcoes.any { it.disponivel } && v.id !in selectedVariationIds
                            }
                            if (missingRequired != null) {
                                return@dbQuery Result.failure<Map<String, String>>(
                                    IllegalArgumentException("Selecione uma opção obrigatória para '${missingRequired.nomeVariacao}' em ${pRow[Produtos.nome]}")
                                )
                            }

                            val unitBase = (pRow[Produtos.precoPromocional] ?: pRow[Produtos.precoBase]).setScale(2, RoundingMode.HALF_UP)
                            val unitAdd = resolvedVariacoes
                                .fold(BigDecimal.ZERO) { acc, v -> acc + BigDecimal.valueOf(maxOf(0.0, v.precoAdicional)) }
                                .setScale(2, RoundingMode.HALF_UP)
                            val unitFinal = (unitBase + unitAdd).setScale(2, RoundingMode.HALF_UP)
                            val lineTotal = (unitFinal * BigDecimal.valueOf(item.quantidade.toLong())).setScale(2, RoundingMode.HALF_UP)
                            subtotal += lineTotal
                            lines += Line(
                                prodId = pUuid,
                                nome = pRow[Produtos.nome],
                                qty = item.quantidade,
                                variacoesJson = deliveryJson.encodeToString(resolvedVariacoes),
                                unitBase = unitBase,
                                unitAdd = unitAdd,
                                unitFinal = unitFinal,
                                total = lineTotal,
                                obs = item.observacao?.trim()?.takeIf { it.isNotBlank() }
                            )
                        }

                        subtotal = subtotal.setScale(2, RoundingMode.HALF_UP)
                        val total = (subtotal + taxaBd).setScale(2, RoundingMode.HALF_UP)
                        val now = Instant.now()
                        val pedId = UUID.randomUUID()
                        val initialPayStatus = if (req.pagamentoNaEntrega) "pendente" else "pago"

                        val insertedPed = Pedidos.insert {
                            it[id] = pedId
                            it[lojaId] = lojaUuid
                            it[tipo] = "delivery"
                            it[origem] = origemValid
                            it[clienteNome] = req.clienteNome.trim()
                            it[clienteTelefone] = req.clienteTelefone.trim()
                            it[clienteEndereco] = resolvedAddress
                            it[status] = "pendente"
                            it[horaPedido] = now
                            it[subtotalItens] = subtotal
                            it[descontoValor] = BigDecimal.ZERO
                            it[taxaServicoValor] = BigDecimal.ZERO
                            it[taxaEntrega] = taxaBd
                            it[valorTotal] = total
                            it[observacoesGerais] = req.observacoes?.trim()?.takeIf { o -> o.isNotBlank() }
                            it[statusPagamento] = initialPayStatus
                            it[formaPagamento] = formaValid
                            it[garcomResponsavelId] = userUuid
                            if (!req.pagamentoNaEntrega) it[pagoEm] = now
                            it[createdAt] = now
                        }
                        val numPedido = insertedPed[Pedidos.numeroPedido]

                        lines.forEach { ln ->
                            ItensPedido.insert {
                                it[id] = UUID.randomUUID()
                                it[pedidoId] = pedId
                                it[produtoId] = ln.prodId
                                it[nomeProduto] = ln.nome
                                it[quantidade] = ln.qty
                                it[variacoesJson] = ln.variacoesJson
                                it[precoUnitarioBase] = ln.unitBase
                                it[precoAdicionalVariacoes] = ln.unitAdd
                                it[precoUnitarioFinal] = ln.unitFinal
                                it[precoTotal] = ln.total
                                it[observacaoItem] = ln.obs
                                it[statusItem] = "pendente"
                                it[createdAt] = now
                            }
                        }

                        // Upsert customer address into clientes_delivery for fast future autofill
                        val phoneDigits = normalizePhoneDigits(req.clienteTelefone)
                        if (phoneDigits.length >= 6) {
                            val saveRua = structured?.rua?.trim() ?: req.enderecoEntrega.trim()
                            val saveNumero = structured?.numero?.trim() ?: "S/N"
                            val existingCustomer = ClientesDelivery.selectAll()
                                .where { (ClientesDelivery.lojaId eq lojaUuid) and (ClientesDelivery.telefoneNormalizado eq phoneDigits) }
                                .singleOrNull()
                            if (existingCustomer == null) {
                                ClientesDelivery.insert {
                                    it[lojaId] = lojaUuid
                                    it[telefone] = req.clienteTelefone.trim()
                                    it[telefoneNormalizado] = phoneDigits
                                    it[nome] = req.clienteNome.trim()
                                    it[cep] = structured?.cep?.trim()?.takeIf { c -> c.isNotBlank() }
                                    it[rua] = saveRua
                                    it[numero] = saveNumero
                                    it[bairro] = structured?.bairro?.trim()?.takeIf { b -> b.isNotBlank() }
                                    it[complemento] = structured?.complemento?.trim()?.takeIf { c -> c.isNotBlank() }
                                    it[referencia] = structured?.referencia?.trim()?.takeIf { r -> r.isNotBlank() }
                                    it[ultimoPedidoEm] = now
                                    it[totalPedidos] = 1
                                    it[createdAt] = now
                                    it[updatedAt] = now
                                }
                            } else {
                                ClientesDelivery.update({ ClientesDelivery.id eq existingCustomer[ClientesDelivery.id].value }) {
                                    it[telefone] = req.clienteTelefone.trim()
                                    it[nome] = req.clienteNome.trim()
                                    it[cep] = structured?.cep?.trim()?.takeIf { c -> c.isNotBlank() }
                                    it[rua] = saveRua
                                    it[numero] = saveNumero
                                    it[bairro] = structured?.bairro?.trim()?.takeIf { b -> b.isNotBlank() }
                                    it[complemento] = structured?.complemento?.trim()?.takeIf { c -> c.isNotBlank() }
                                    it[referencia] = structured?.referencia?.trim()?.takeIf { r -> r.isNotBlank() }
                                    it[ultimoPedidoEm] = now
                                    it[totalPedidos] = existingCustomer[ClientesDelivery.totalPedidos] + 1
                                    it[updatedAt] = now
                                }
                            }
                        }

                        if (!req.pagamentoNaEntrega) {
                            Pagamentos.insert {
                                it[id] = UUID.randomUUID()
                                it[lojaId] = lojaUuid
                                it[pedidoId] = pedId
                                it[nomePagador] = req.clienteNome.trim()
                                it[forma] = formaValid
                                it[valor] = total
                                it[gorjetaIncluida] = BigDecimal.ZERO
                                it[valorTotalCobrado] = total
                                it[status] = "confirmado"
                                it[caixaResponsavelId] = userUuid
                                it[horaSolicitacao] = now
                                it[horaConfirmacao] = now
                                it[createdAt] = now
                            }
                            creditLoyaltyPointsOnPayment(
                                lojaUuid = lojaUuid,
                                clienteId = null,
                                fallbackPhone = req.clienteTelefone,
                                orderId = pedId,
                                orderNumber = numPedido,
                                amountPaid = total,
                                operatorUserId = userUuid,
                                operatorName = principal.getNome()
                            )
                        }

                        val meta = DeliveryMeta(
                            pagamentoNaEntrega = req.pagamentoNaEntrega,
                            formaPagamento = formaValid,
                            trocoPara = req.trocoPara?.takeIf { it > 0.0 },
                            entregaExterna = req.entregaExterna
                        )
                        val insertedRota = RotasEntrega.insert {
                            it[lojaId] = lojaUuid
                            it[pedidoId] = pedId
                            it[status] = "aguardando"
                            it[enderecoEntrega] = resolvedAddress
                            it[tempoEstimadoMinutos] = req.tempoEstimadoMinutos ?: 40
                            it[observacoes] = encodeDeliveryMeta(meta, req.observacoes)
                            it[createdAt] = now
                        }

                        Result.success(mapOf(
                            "rotaId" to insertedRota[RotasEntrega.id].value.toString(),
                            "pedidoId" to pedId.toString(),
                            "numeroPedido" to numPedido.toString(),
                            "total" to total.toPlainString()
                        ))
                    }

                    val data = outcome.getOrElse { err ->
                        call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = err.message ?: "Erro ao criar delivery"))
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "order_created",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("pedidoId" to data["pedidoId"].orEmpty(), "numeroPedido" to data["numeroPedido"].orEmpty(), "tipo" to "delivery")
                        )
                    )
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = data),
                        targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                    )

                    call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = data, message = "Pedido Delivery #${data["numeroPedido"]} criado e enviado para a Cozinha!"))
                } catch (e: Exception) {
                    call.application.log.error("Error creating delivery order", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao criar pedido delivery"))
                }
            }

            post("/rotas/despachar-lote") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val perfil = principal.getPerfil()

                try {
                    val req = call.receive<DespacharLoteRequest>()
                    val rotaUuids = req.rotaIds.mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }.distinct()
                    if (rotaUuids.isEmpty() || rotaUuids.size != req.rotaIds.distinct().size) {
                        call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "Selecione pelo menos 1 pedido válido para despachar."))
                        return@post
                    }
                    val courierUuid = runCatching { UUID.fromString(req.entregadorId) }.getOrNull()
                        ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "Entregador inválido."))

                    val outcome = dbQuery {
                        val courierRow = Entregadores.selectAll()
                            .where {
                                (Entregadores.id eq courierUuid) and
                                    (Entregadores.lojaId eq lojaUuid) and
                                    (Entregadores.ativo eq true)
                            }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.BadRequest to ("Entregador não encontrado ou inativo." to emptyList<Pair<String, Int>>())

                        val pendingSettle = RotasEntrega.selectAll()
                            .where {
                                (RotasEntrega.lojaId eq lojaUuid) and
                                    (RotasEntrega.entregadorId eq courierUuid) and
                                    (RotasEntrega.status eq "retornando")
                            }.count()
                        if (pendingSettle > 0) {
                            return@dbQuery HttpStatusCode.Conflict to (
                                "${courierRow[Entregadores.nome]} possui $pendingSettle acerto(s) pendente(s) no Caixa. Confirme o acerto antes de despachar novas entregas." to emptyList()
                            )
                        }

                        val activeCount = RotasEntrega.selectAll()
                            .where {
                                (RotasEntrega.lojaId eq lojaUuid) and
                                    (RotasEntrega.entregadorId eq courierUuid) and
                                    (RotasEntrega.status inList ACTIVE_DELIVERY_STATUSES)
                            }.count().toInt()
                        val maxAllowed = courierRow[Entregadores.maxPedidosSimultaneos].coerceAtLeast(1)
                        if (activeCount + rotaUuids.size > maxAllowed) {
                            return@dbQuery HttpStatusCode.Conflict to (
                                "${courierRow[Entregadores.nome]} já possui $activeCount entrega(s) ativa(s). Limite simultâneo: $maxAllowed pedido(s) por saída." to emptyList()
                            )
                        }

                        val rotas = RotasEntrega.selectAll()
                            .where { (RotasEntrega.lojaId eq lojaUuid) and (RotasEntrega.id inList rotaUuids) }
                            .toList()
                        if (rotas.size != rotaUuids.size) {
                            return@dbQuery HttpStatusCode.NotFound to ("Uma ou mais rotas não foram encontradas." to emptyList())
                        }

                        val pedIds = rotas.map { it[RotasEntrega.pedidoId] }.distinct()
                        val pedidosMap = Pedidos.selectAll().where { Pedidos.id inList pedIds }.associateBy { it[Pedidos.id].value }

                        val dispatched = mutableListOf<Pair<String, Int>>()
                        for (r in rotas) {
                            val ped = pedidosMap[r[RotasEntrega.pedidoId]]
                                ?: return@dbQuery HttpStatusCode.NotFound to ("Pedido vinculado não encontrado." to emptyList())
                            val meta = parseDeliveryMeta(r[RotasEntrega.observacoes], ped[Pedidos.formaPagamento], ped[Pedidos.statusPagamento]).first
                            if (meta.entregaExterna) {
                                return@dbQuery HttpStatusCode.BadRequest to ("Pedido #${ped[Pedidos.numeroPedido]} é de entrega externa e não pode ser agrupado com entregador interno." to emptyList())
                            }
                            if (r[RotasEntrega.status] != "aguardando") {
                                return@dbQuery HttpStatusCode.Conflict to ("Pedido #${ped[Pedidos.numeroPedido]} já foi despachado ou finalizado." to emptyList())
                            }
                            if (ped[Pedidos.status] != "pronto") {
                                return@dbQuery HttpStatusCode.Conflict to ("Pedido #${ped[Pedidos.numeroPedido]} ainda não está pronto na Cozinha." to emptyList())
                            }
                            dispatched += ped[Pedidos.id].value.toString() to ped[Pedidos.numeroPedido]
                        }

                        val now = Instant.now()
                        Entregadores.update({ (Entregadores.id eq courierUuid) and (Entregadores.lojaId eq lojaUuid) }) {
                            it[disponivel] = false
                            it[updatedAt] = now
                        }
                        RotasEntrega.update({ (RotasEntrega.lojaId eq lojaUuid) and (RotasEntrega.id inList rotaUuids) }) {
                            it[status] = "saiu_para_entrega"
                            it[entregadorId] = courierUuid
                            it[horaSaida] = now
                        }
                        Pedidos.update({ (Pedidos.lojaId eq lojaUuid) and (Pedidos.id inList pedIds) }) {
                            it[status] = "em_entrega"
                            it[horaSaidaEntrega] = now
                            it[entregadorId] = courierUuid
                        }
                        val orderNums = dispatched.joinToString(", ") { "#${it.second}" }
                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "rotas_entrega"
                            it[registroId] = rotaUuids.first()
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userNome
                            it[perfilUsuario] = perfil.takeIf { p -> p.isNotBlank() }
                            it[descricao] = "Despacho em lote ($orderNums) para ${courierRow[Entregadores.nome]}"
                            it[createdAt] = now
                        }
                        HttpStatusCode.OK to (courierRow[Entregadores.nome] to dispatched)
                    }

                    if (outcome.first != HttpStatusCode.OK) {
                        call.respond(outcome.first, ApiResponse<Map<String, String>>(success = false, error = outcome.second.first))
                        return@post
                    }

                    val courierNome = outcome.second.first
                    val dispatchedList = outcome.second.second
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "delivery_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("entregadorId" to courierUuid.toString(), "count" to dispatchedList.size.toString())
                        ),
                        targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                    )
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "delivery_assigned",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "entregadorId" to courierUuid.toString(),
                                "entregadorNome" to courierNome,
                                "pedidos" to dispatchedList.joinToString(",") { "#${it.second}" }
                            )
                        ),
                        targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                    )
                    dispatchedList.forEach { (pedIdStr, _) ->
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(type = "order_status_updated", lojaId = lojaUuid.toString(), payload = mapOf("pedidoId" to pedIdStr, "status" to "em_entrega"))
                        )
                    }

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("count" to dispatchedList.size.toString(), "entregadorId" to courierUuid.toString()),
                            message = "${dispatchedList.size} pedido(s) despachado(s) com $courierNome!"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error batch dispatching delivery", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao despachar pedidos em lote"))
                }
            }

            post("/rotas/{id}/despachar") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val rotaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "ID inválido."))

                try {
                    val req = runCatching { call.receive<DespacharEntregaRequest>() }.getOrNull()
                    val courierUuid = req?.entregadorId?.takeIf { it.isNotBlank() }?.let {
                        runCatching { UUID.fromString(it) }.getOrNull()
                            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "entregadorId inválido."))
                    }

                    val outcome = dbQuery {
                        val rota = RotasEntrega.selectAll()
                            .where { (RotasEntrega.id eq rotaUuid) and (RotasEntrega.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to ("Rota não encontrada." to 0)

                        val pedId = rota[RotasEntrega.pedidoId]
                        val pedRow = Pedidos.selectAll().where { Pedidos.id eq pedId }.single()

                        // Rule 1: Kitchen must finish preparing before dispatch
                        if (rota[RotasEntrega.status] != "aguardando") {
                            return@dbQuery HttpStatusCode.Conflict to ("Esta entrega já foi despachada ou finalizada." to 0)
                        }
                        if (pedRow[Pedidos.status] != "pronto") {
                            return@dbQuery HttpStatusCode.Conflict to (
                                "Pedido #${pedRow[Pedidos.numeroPedido]} ainda não está pronto na Cozinha (status atual: ${pedRow[Pedidos.status]}). Aguarde a Cozinha finalizar antes de despachar." to 0
                            )
                        }

                        // Rule 2: Own delivery requires an active assigned courier with no pending settlement and free capacity
                        val meta = parseDeliveryMeta(
                            rota[RotasEntrega.observacoes],
                            pedRow[Pedidos.formaPagamento],
                            pedRow[Pedidos.statusPagamento]
                        ).first
                        if (!meta.entregaExterna) {
                            if (courierUuid == null) {
                                return@dbQuery HttpStatusCode.BadRequest to (
                                    "Selecione um entregador cadastrado para despachar pedidos de entrega própria." to 0
                                )
                            }
                            val validCourier = Entregadores.selectAll()
                                .where {
                                    (Entregadores.id eq courierUuid) and
                                        (Entregadores.lojaId eq lojaUuid) and
                                        (Entregadores.ativo eq true)
                                }
                                .singleOrNull()
                                ?: return@dbQuery HttpStatusCode.BadRequest to ("Entregador selecionado não encontrado ou inativo." to 0)

                            val pendingSettle = RotasEntrega.selectAll()
                                .where {
                                    (RotasEntrega.lojaId eq lojaUuid) and
                                        (RotasEntrega.entregadorId eq courierUuid) and
                                        (RotasEntrega.status eq "retornando")
                                }.count()
                            if (pendingSettle > 0) {
                                return@dbQuery HttpStatusCode.Conflict to (
                                    "${validCourier[Entregadores.nome]} possui $pendingSettle acerto(s) pendente(s) no Caixa. Confirme o acerto antes de despachar." to 0
                                )
                            }

                            val activeCount = RotasEntrega.selectAll()
                                .where {
                                    (RotasEntrega.lojaId eq lojaUuid) and
                                        (RotasEntrega.entregadorId eq courierUuid) and
                                        (RotasEntrega.status inList ACTIVE_DELIVERY_STATUSES)
                                }.count().toInt()
                            val maxAllowed = validCourier[Entregadores.maxPedidosSimultaneos].coerceAtLeast(1)
                            if (activeCount >= maxAllowed) {
                                return@dbQuery HttpStatusCode.Conflict to (
                                    "${validCourier[Entregadores.nome]} atingiu o limite simultâneo ($activeCount/$maxAllowed pedidos)." to 0
                                )
                            }
                        }

                        val now = Instant.now()

                        if (courierUuid != null) {
                            Entregadores.update({ (Entregadores.id eq courierUuid) and (Entregadores.lojaId eq lojaUuid) }) {
                                it[disponivel] = false
                                it[updatedAt] = now
                            }
                        }

                        RotasEntrega.update({ RotasEntrega.id eq rotaUuid }) {
                            it[status] = "saiu_para_entrega"
                            it[entregadorId] = courierUuid
                            it[horaSaida] = now
                        }
                        Pedidos.update({ (Pedidos.id eq pedId) and (Pedidos.lojaId eq lojaUuid) }) {
                            it[status] = "em_entrega"
                            it[horaSaidaEntrega] = now
                            it[entregadorId] = courierUuid
                        }
                        HttpStatusCode.OK to (pedId.toString() to pedRow[Pedidos.numeroPedido])
                    }

                    if (outcome.first != HttpStatusCode.OK) {
                        call.respond(outcome.first, ApiResponse<Map<String, String>>(success = false, error = outcome.second.first))
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("rotaId" to rotaUuid.toString())),
                        targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                    )
                    if (courierUuid != null) {
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(
                                type = "delivery_assigned",
                                lojaId = lojaUuid.toString(),
                                payload = mapOf(
                                    "rotaId" to rotaUuid.toString(),
                                    "entregadorId" to courierUuid.toString(),
                                    "numeroPedido" to outcome.second.second.toString()
                                )
                            ),
                            targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                        )
                    }
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(type = "order_status_updated", lojaId = lojaUuid.toString(), payload = mapOf("pedidoId" to outcome.second.first, "status" to "em_entrega"))
                    )
                    call.respond(ApiResponse(success = true, data = mapOf("rotaId" to rotaUuid.toString()), message = "Pedido despachado para entrega!"))
                } catch (e: Exception) {
                    call.application.log.error("Error dispatching delivery", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao despachar entrega"))
                }
            }

            post("/rotas/{id}/concluir") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val rotaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "ID inválido."))

                try {
                    val req = runCatching { call.receive<ConcluirEntregaRequest>() }.getOrDefault(ConcluirEntregaRequest())

                    val outcome = dbQuery {
                        val rota = RotasEntrega.selectAll()
                            .where { (RotasEntrega.id eq rotaUuid) and (RotasEntrega.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to ("Rota não encontrada." to false)

                        // Rule 3: Must be dispatched, arrived, or returning for cashier settlement before completing
                        if (rota[RotasEntrega.status] !in OPEN_COURIER_ROUTE_STATUSES) {
                            return@dbQuery HttpStatusCode.Conflict to ("Despache o pedido com um entregador antes de concluir a entrega." to false)
                        }

                        val pedId = rota[RotasEntrega.pedidoId]
                        val pedRow = Pedidos.selectAll().where { Pedidos.id eq pedId }.single()
                        val courierId = rota[RotasEntrega.entregadorId]
                        val now = Instant.now()

                        RotasEntrega.update({ RotasEntrega.id eq rotaUuid }) {
                            it[status] = "concluida"
                            it[horaConclusao] = now
                        }
                        if (courierId != null) {
                            maybeReturnCourierToQueue(lojaUuid, courierId, now)
                        }

                        var paymentRegistered = false
                        val needsPay = pedRow[Pedidos.statusPagamento] == "pendente" && req.confirmarPagamento
                        Pedidos.update({ Pedidos.id eq pedId }) {
                            it[status] = "entregue"
                            it[horaEntregue] = pedRow[Pedidos.horaEntregue] ?: now
                            if (needsPay) {
                                it[statusPagamento] = "pago"
                                it[formaPagamento] = req.formaPagamentoReal?.let { f -> normalizeDeliveryPayment(f) } ?: pedRow[Pedidos.formaPagamento] ?: "dinheiro"
                                it[pagoEm] = now
                            }
                        }

                        if (needsPay) {
                            val formaReal = req.formaPagamentoReal?.let { f -> normalizeDeliveryPayment(f) } ?: pedRow[Pedidos.formaPagamento] ?: "dinheiro"
                            val total = pedRow[Pedidos.valorTotal].setScale(2, RoundingMode.HALF_UP)
                            val tipBd = BigDecimal.valueOf(maxOf(0.0, req.gorjetaIncluida)).setScale(2, RoundingMode.HALF_UP)
                            Pagamentos.insert {
                                it[id] = UUID.randomUUID()
                                it[lojaId] = lojaUuid
                                it[pedidoId] = pedId
                                it[nomePagador] = pedRow[Pedidos.clienteNome]
                                it[forma] = formaReal
                                it[valor] = total
                                it[gorjetaIncluida] = tipBd
                                it[valorTotalCobrado] = total + tipBd
                                it[status] = "confirmado"
                                it[caixaResponsavelId] = userUuid
                                it[horaSolicitacao] = now
                                it[horaConfirmacao] = now
                                it[createdAt] = now
                            }
                            creditLoyaltyPointsOnPayment(
                                lojaUuid = lojaUuid,
                                clienteId = null,
                                fallbackPhone = pedRow[Pedidos.clienteTelefone],
                                orderId = pedId,
                                orderNumber = pedRow[Pedidos.numeroPedido],
                                amountPaid = total,
                                operatorUserId = userUuid,
                                operatorName = principal.getNome()
                            )
                            if (tipBd > BigDecimal.ZERO) {
                                val hoje = LocalDate.now(loadStoreZone(lojaUuid))
                                val countPart = resolveActiveTipParticipants(lojaUuid).size
                                val pool = Gorjetas.selectAll()
                                    .where { (Gorjetas.lojaId eq lojaUuid) and (Gorjetas.dataReferencia eq hoje) and (Gorjetas.turno eq "geral") }
                                    .singleOrNull()
                                if (pool == null) {
                                    Gorjetas.insert {
                                        it[lojaId] = lojaUuid
                                        it[dataReferencia] = hoje
                                        it[turno] = "geral"
                                        it[valorTotalRecebido] = tipBd
                                        it[quantidadeGarcons] = countPart
                                        it[valorPorGarcom] = if (countPart > 0) tipBd.divide(BigDecimal.valueOf(countPart.toLong()), 2, RoundingMode.HALF_UP) else BigDecimal.ZERO
                                        it[distribuido] = false
                                        it[createdAt] = now
                                    }
                                } else {
                                    val newTotal = pool[Gorjetas.valorTotalRecebido] + tipBd
                                    Gorjetas.update({ Gorjetas.id eq pool[Gorjetas.id].value }) {
                                        it[valorTotalRecebido] = newTotal
                                        it[quantidadeGarcons] = countPart
                                        it[valorPorGarcom] = if (countPart > 0) newTotal.divide(BigDecimal.valueOf(countPart.toLong()), 2, RoundingMode.HALF_UP) else BigDecimal.ZERO
                                        it[distribuido] = false
                                    }
                                }
                            }
                            paymentRegistered = true
                        }

                        HttpStatusCode.OK to (pedId.toString() to paymentRegistered)
                    }

                    if (outcome.first != HttpStatusCode.OK) {
                        call.respond(outcome.first, ApiResponse<Map<String, String>>(success = false, error = outcome.second.first))
                        return@post
                    }

                    val (pedIdStr, paidNow) = outcome.second
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("rotaId" to rotaUuid.toString())),
                        targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                    )
                    if (paidNow) {
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(type = "payment_registered", lojaId = lojaUuid.toString(), payload = mapOf("pedidoId" to pedIdStr, "pedidoQuitado" to "true"))
                        )
                    }
                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("rotaId" to rotaUuid.toString(), "pago" to paidNow.toString()),
                            message = if (paidNow) "Acerto confirmado e pagamento registrado!" else "Entrega concluída!"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error completing delivery", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao concluir entrega"))
                }
            }

            post("/rotas/{id}/cancelar") {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val perfil = principal.getPerfil()
                val rotaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "ID inválido."))

                try {
                    val body = runCatching { call.receive<Map<String, String>>() }.getOrNull()
                    val motivo = body?.get("motivo")?.trim()?.ifBlank { "Cancelado no delivery" } ?: "Cancelado no delivery"
                    val now = Instant.now()

                    val ok = dbQuery {
                        val rota = RotasEntrega.selectAll()
                            .where { (RotasEntrega.id eq rotaUuid) and (RotasEntrega.lojaId eq lojaUuid) }
                            .singleOrNull() ?: return@dbQuery false

                        val pedId = rota[RotasEntrega.pedidoId]
                        val courierId = rota[RotasEntrega.entregadorId]

                        RotasEntrega.update({ RotasEntrega.id eq rotaUuid }) {
                            it[status] = "cancelada"
                        }
                        Pedidos.update({ Pedidos.id eq pedId }) {
                            it[status] = "cancelado"
                            it[statusPagamento] = "cancelado"
                            it[motivoCancelamento] = motivo
                            it[canceladoPor] = userUuid
                        }
                        if (courierId != null) {
                            maybeReturnCourierToQueue(lojaUuid, courierId, now)
                        }
                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "alerta"
                            it[tabelaAfetada] = "rotas_entrega"
                            it[registroId] = rotaUuid
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userNome
                            it[perfilUsuario] = perfil.takeIf { p -> p.isNotBlank() }
                            it[descricao] = "Delivery cancelado: $motivo"
                            it[createdAt] = now
                        }
                        true
                    }
                    if (!ok) {
                        call.respond(HttpStatusCode.NotFound, ApiResponse<Map<String, String>>(success = false, error = "Rota não encontrada."))
                        return@post
                    }
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("rotaId" to rotaUuid.toString())),
                        targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                    )
                    call.respond(ApiResponse(success = true, data = mapOf("rotaId" to rotaUuid.toString()), message = "Entrega cancelada."))
                } catch (e: Exception) {
                    call.application.log.error("Error cancelling delivery", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao cancelar entrega"))
                }
            }

            // ==================== MODO ENTREGADOR MOBILE ====================
            route("/entregador") {
                get("/painel") {
                    val principal = call.requireModuleOrRoles("delivery", "entregador", "gerente", "admin") ?: return@get
                    val lojaUuid = UUID.fromString(principal.getLojaId())
                    val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                    val perfil = principal.getPerfil()
                    val requestedCourierId = call.request.queryParameters["entregadorId"]

                    try {
                        val dashboard = dbQuery {
                            val allCouriers = loadEnrichedCouriers(lojaUuid)
                            val queueCouriers = allCouriers.filter { it.posicaoFila != null }
                            val targetId = resolveTargetCourierId(lojaUuid, userUuid, perfil, requestedCourierId)
                            val currentCourier = targetId?.let { tid -> allCouriers.firstOrNull { it.id == tid.toString() } }

                            val readyRoutes = pairReadyRoutesWithQueue(
                                readyRoutes = mapRotasToDTO(
                                    RotasEntrega.selectAll()
                                        .where { (RotasEntrega.lojaId eq lojaUuid) and (RotasEntrega.status eq "aguardando") }
                                        .orderBy(RotasEntrega.createdAt, SortOrder.ASC)
                                        .toList()
                                ).filter { it.statusPedido == "pronto" && !it.entregaExterna },
                                queueCouriers = queueCouriers
                            )

                            val myActiveRoutes = if (targetId != null) {
                                mapRotasToDTO(
                                    RotasEntrega.selectAll()
                                        .where {
                                            (RotasEntrega.lojaId eq lojaUuid) and
                                                (RotasEntrega.entregadorId eq targetId) and
                                                (RotasEntrega.status inList ACTIVE_DELIVERY_STATUSES)
                                        }
                                        .orderBy(RotasEntrega.horaSaida, SortOrder.ASC)
                                        .toList()
                                )
                            } else emptyList()

                            val myPendingSettlement = if (targetId != null) {
                                mapRotasToDTO(
                                    RotasEntrega.selectAll()
                                        .where {
                                            (RotasEntrega.lojaId eq lojaUuid) and
                                                (RotasEntrega.entregadorId eq targetId) and
                                                (RotasEntrega.status eq "retornando")
                                        }
                                        .orderBy(RotasEntrega.horaRetorno, SortOrder.DESC)
                                        .toList()
                                )
                            } else emptyList()

                            val storeZone = loadStoreZone(lojaUuid)
                            val todayStart = LocalDate.now(storeZone).atStartOfDay(storeZone).toInstant()
                            val doneToday = if (targetId != null) {
                                RotasEntrega.selectAll()
                                    .where {
                                        (RotasEntrega.lojaId eq lojaUuid) and
                                            (RotasEntrega.entregadorId eq targetId) and
                                            (RotasEntrega.status eq "concluida") and
                                            (RotasEntrega.horaConclusao greaterEq todayStart)
                                    }
                                    .count()
                                    .toInt()
                            } else 0

                            CourierDashboardDTO(
                                entregador = currentCourier,
                                todosEntregadores = if (perfil in setOf("admin", "gerente")) allCouriers else emptyList(),
                                filaEntregadores = queueCouriers,
                                pedidosProntos = readyRoutes,
                                minhasEntregas = myActiveRoutes,
                                aguardandoAcerto = myPendingSettlement,
                                concluidasHoje = doneToday
                            )
                        }
                        call.respond(ApiResponse(success = true, data = dashboard))
                    } catch (e: Exception) {
                        call.application.log.error("Error loading courier dashboard", e)
                        call.respond(HttpStatusCode.InternalServerError, ApiResponse<CourierDashboardDTO>(success = false, error = "Erro ao carregar painel do entregador"))
                    }
                }

                patch("/disponibilidade") {
                    val principal = call.requireModuleOrRoles("delivery", "entregador", "gerente", "admin") ?: return@patch
                    val lojaUuid = UUID.fromString(principal.getLojaId())
                    val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                    val perfil = principal.getPerfil()
                    val requestedCourierId = call.request.queryParameters["entregadorId"]

                    try {
                        val body = call.receive<Map<String, Boolean>>()
                        val disp = body["disponivel"] ?: true
                        val now = Instant.now()
                        val outcome = dbQuery {
                            val targetId = resolveTargetCourierId(lojaUuid, userUuid, perfil, requestedCourierId)
                                ?: return@dbQuery HttpStatusCode.NotFound to "Nenhum entregador vinculado a este usuário."
                            val existing = Entregadores.selectAll()
                                .where { (Entregadores.id eq targetId) and (Entregadores.lojaId eq lojaUuid) }
                                .singleOrNull()
                                ?: return@dbQuery HttpStatusCode.NotFound to "Entregador não encontrado."

                            if (disp) {
                                val pendingSettle = RotasEntrega.selectAll()
                                    .where {
                                        (RotasEntrega.lojaId eq lojaUuid) and
                                            (RotasEntrega.entregadorId eq targetId) and
                                            (RotasEntrega.status eq "retornando")
                                    }.count()
                                if (pendingSettle > 0) {
                                    return@dbQuery HttpStatusCode.Conflict to "Você possui $pendingSettle acerto(s) pendente(s) no Caixa. Finalize o acerto no balcão antes de voltar à fila."
                                }
                                val activeCount = RotasEntrega.selectAll()
                                    .where {
                                        (RotasEntrega.lojaId eq lojaUuid) and
                                            (RotasEntrega.entregadorId eq targetId) and
                                            (RotasEntrega.status inList ACTIVE_DELIVERY_STATUSES)
                                    }.count()
                                if (activeCount > 0) {
                                    return@dbQuery HttpStatusCode.Conflict to "Finalize suas $activeCount entrega(s) ativa(s) antes de voltar para a fila."
                                }
                            }

                            val becameAvailable = !existing[Entregadores.disponivel] && disp
                            Entregadores.update({ (Entregadores.id eq targetId) and (Entregadores.lojaId eq lojaUuid) }) {
                                it[disponivel] = disp
                                if (becameAvailable) it[disponivelDesde] = now
                                it[updatedAt] = now
                            }
                            HttpStatusCode.OK to targetId.toString()
                        }
                        if (outcome.first != HttpStatusCode.OK) {
                            call.respond(outcome.first, ApiResponse<Map<String, String>>(success = false, error = outcome.second))
                            return@patch
                        }
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("entregadorId" to outcome.second)),
                            targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                        )
                        call.respond(ApiResponse(success = true, data = mapOf("id" to outcome.second, "disponivel" to disp.toString())))
                    } catch (e: Exception) {
                        call.application.log.error("Error toggling courier self availability", e)
                        call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao atualizar status"))
                    }
                }

                post("/rotas/{id}/retirar") {
                    val principal = call.requireModuleOrRoles("delivery", "entregador", "gerente", "admin") ?: return@post
                    val lojaUuid = UUID.fromString(principal.getLojaId())
                    val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                    val perfil = principal.getPerfil()
                    val requestedCourierId = call.request.queryParameters["entregadorId"]
                    val rotaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                        ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "ID inválido."))

                    try {
                        val outcome = dbQuery {
                            val targetId = resolveTargetCourierId(lojaUuid, userUuid, perfil, requestedCourierId)
                                ?: return@dbQuery HttpStatusCode.NotFound to ("Nenhum entregador vinculado." to "")
                            val allCouriers = loadEnrichedCouriers(lojaUuid)
                            val me = allCouriers.firstOrNull { it.id == targetId.toString() }
                                ?: return@dbQuery HttpStatusCode.NotFound to ("Entregador não encontrado." to "")
                            if (!me.ativo) {
                                return@dbQuery HttpStatusCode.Forbidden to ("Entregador inativo." to "")
                            }
                            if (me.acertosPendentes > 0) {
                                return@dbQuery HttpStatusCode.Conflict to ("Acerte seus ${me.acertosPendentes} pedido(s) pendente(s) no Caixa antes de retirar outra entrega." to "")
                            }
                            if (me.entregasAtivas > 0) {
                                return@dbQuery HttpStatusCode.Conflict to ("Você já está com entrega ativa. Para levar mais de 1 pedido juntos, solicite o agrupamento no Balcão/Delivery." to "")
                            }
                            if (!me.disponivel || me.posicaoFila == null) {
                                return@dbQuery HttpStatusCode.Conflict to ("Ative o status Online para entrar na fila e retirar pedidos." to "")
                            }

                            val rota = RotasEntrega.selectAll()
                                .where { (RotasEntrega.id eq rotaUuid) and (RotasEntrega.lojaId eq lojaUuid) }
                                .singleOrNull()
                                ?: return@dbQuery HttpStatusCode.NotFound to ("Entrega não encontrada." to "")
                            val pedId = rota[RotasEntrega.pedidoId]
                            val pedRow = Pedidos.selectAll().where { Pedidos.id eq pedId }.single()
                            val meta = parseDeliveryMeta(rota[RotasEntrega.observacoes], pedRow[Pedidos.formaPagamento], pedRow[Pedidos.statusPagamento]).first
                            if (meta.entregaExterna) {
                                return@dbQuery HttpStatusCode.BadRequest to ("Pedido de entrega externa (app)." to "")
                            }
                            if (rota[RotasEntrega.status] != "aguardando") {
                                return@dbQuery HttpStatusCode.Conflict to ("Este pedido já foi retirado." to "")
                            }
                            if (pedRow[Pedidos.status] != "pronto") {
                                return@dbQuery HttpStatusCode.Conflict to ("Pedido #${pedRow[Pedidos.numeroPedido]} ainda não está pronto na Cozinha." to "")
                            }

                            // Fair 1-to-1 FIFO pairing: order idx matches queue courier idx
                            val queueCouriers = allCouriers.filter { it.posicaoFila != null }
                            val pairedReady = pairReadyRoutesWithQueue(
                                readyRoutes = mapRotasToDTO(
                                    RotasEntrega.selectAll()
                                        .where { (RotasEntrega.lojaId eq lojaUuid) and (RotasEntrega.status eq "aguardando") }
                                        .orderBy(RotasEntrega.createdAt, SortOrder.ASC)
                                        .toList()
                                ).filter { it.statusPedido == "pronto" && !it.entregaExterna },
                                queueCouriers = queueCouriers
                            )
                            val targetRota = pairedReady.firstOrNull { it.id == rotaUuid.toString() }
                            if (targetRota?.sugeridoEntregadorId != targetId.toString()) {
                                val msg = if (!targetRota?.sugeridoEntregadorNome.isNullOrBlank()) {
                                    "Este pedido está na vez de ${targetRota?.sugeridoEntregadorNome}. Retire o pedido reservado para a sua vez."
                                } else {
                                    "Aguarde sua vez na fila (#${me.posicaoFila})."
                                }
                                return@dbQuery HttpStatusCode.Conflict to (msg to "")
                            }

                            val now = Instant.now()
                            Entregadores.update({ (Entregadores.id eq targetId) and (Entregadores.lojaId eq lojaUuid) }) {
                                it[disponivel] = false
                                it[updatedAt] = now
                            }
                            RotasEntrega.update({ RotasEntrega.id eq rotaUuid }) {
                                it[status] = "saiu_para_entrega"
                                it[entregadorId] = targetId
                                it[horaSaida] = now
                            }
                            Pedidos.update({ (Pedidos.id eq pedId) and (Pedidos.lojaId eq lojaUuid) }) {
                                it[status] = "em_entrega"
                                it[horaSaidaEntrega] = now
                                it[entregadorId] = targetId
                            }
                            HttpStatusCode.OK to (pedId.toString() to pedRow[Pedidos.numeroPedido].toString())
                        }

                        if (outcome.first != HttpStatusCode.OK) {
                            call.respond(outcome.first, ApiResponse<Map<String, String>>(success = false, error = outcome.second.first))
                            return@post
                        }

                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("rotaId" to rotaUuid.toString())),
                            targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                        )
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(type = "order_status_updated", lojaId = lojaUuid.toString(), payload = mapOf("pedidoId" to outcome.second.first, "status" to "em_entrega"))
                        )
                        call.respond(ApiResponse(success = true, data = mapOf("rotaId" to rotaUuid.toString()), message = "Pedido #${outcome.second.second} retirado! Boa entrega."))
                    } catch (e: Exception) {
                        call.application.log.error("Error picking up delivery route", e)
                        call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao retirar pedido"))
                    }
                }

                post("/rotas/{id}/cheguei") {
                    val principal = call.requireModuleOrRoles("delivery", "entregador", "gerente", "admin") ?: return@post
                    val lojaUuid = UUID.fromString(principal.getLojaId())
                    val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                    val perfil = principal.getPerfil()
                    val requestedCourierId = call.request.queryParameters["entregadorId"]
                    val rotaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                        ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "ID inválido."))
                    val offlineReq = runCatching { call.receiveNullable<CourierOfflineActionRequest>() }.getOrNull()
                    val actionTime = resolveOfflineActionInstant(offlineReq?.occurredAt)

                    try {
                        val outcome = dbQuery {
                            val targetId = resolveTargetCourierId(lojaUuid, userUuid, perfil, requestedCourierId)
                                ?: return@dbQuery Triple(HttpStatusCode.NotFound, "Nenhum entregador vinculado.", "")
                            val rota = RotasEntrega.selectAll()
                                .where { (RotasEntrega.id eq rotaUuid) and (RotasEntrega.lojaId eq lojaUuid) }
                                .singleOrNull()
                                ?: return@dbQuery Triple(HttpStatusCode.NotFound, "Entrega não encontrada.", "")
                            if (rota[RotasEntrega.entregadorId] != targetId) {
                                return@dbQuery Triple(HttpStatusCode.Forbidden, "Esta entrega não pertence a este entregador.", "")
                            }
                            val currentStatus = rota[RotasEntrega.status]
                            when (evaluateCourierArrivalTransition(currentStatus)) {
                                CourierTransitionDecision.APPLY -> {
                                    RotasEntrega.update({ RotasEntrega.id eq rotaUuid }) {
                                        it[status] = "chegou_no_destino"
                                        it[horaChegadaDestino] = actionTime
                                    }
                                    Triple(HttpStatusCode.OK, "applied", currentStatus)
                                }
                                CourierTransitionDecision.ALREADY_APPLIED -> {
                                    Triple(HttpStatusCode.OK, "idempotent", currentStatus)
                                }
                                CourierTransitionDecision.CONFLICT -> {
                                    Triple(HttpStatusCode.Conflict, "Não é possível marcar chegada neste status.", currentStatus)
                                }
                            }
                        }
                        if (outcome.first != HttpStatusCode.OK) {
                            call.respond(outcome.first, ApiResponse<Map<String, String>>(success = false, error = outcome.second))
                            return@post
                        }
                        val wasIdempotent = outcome.second == "idempotent"
                        if (!wasIdempotent) {
                            RealtimeHub.broadcast(
                                lojaId = lojaUuid.toString(),
                                event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("rotaId" to rotaUuid.toString())),
                                targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                            )
                        }
                        call.respond(
                            ApiResponse(
                                success = true,
                                data = if (wasIdempotent) {
                                    mapOf("rotaId" to rotaUuid.toString(), "idempotent" to "true", "status" to outcome.third)
                                } else {
                                    mapOf("rotaId" to rotaUuid.toString(), "idempotent" to "false")
                                },
                                message = if (wasIdempotent) "Chegada na porta já registrada!" else "Chegada na porta registrada!"
                            )
                        )
                    } catch (e: Exception) {
                        call.application.log.error("Error marking courier arrived", e)
                        call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao registrar chegada"))
                    }
                }

                post("/rotas/{id}/entregar") {
                    val principal = call.requireModuleOrRoles("delivery", "entregador", "gerente", "admin") ?: return@post
                    val lojaUuid = UUID.fromString(principal.getLojaId())
                    val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                    val perfil = principal.getPerfil()
                    val requestedCourierId = call.request.queryParameters["entregadorId"]
                    val rotaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                        ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<Map<String, String>>(success = false, error = "ID inválido."))
                    val offlineReq = runCatching { call.receiveNullable<CourierOfflineActionRequest>() }.getOrNull()
                    val actionTime = resolveOfflineActionInstant(offlineReq?.occurredAt)

                    try {
                        val outcome = dbQuery {
                            val targetId = resolveTargetCourierId(lojaUuid, userUuid, perfil, requestedCourierId)
                                ?: return@dbQuery HttpStatusCode.NotFound to listOf("Nenhum entregador vinculado.", "false", "0", "error")
                            val rota = RotasEntrega.selectAll()
                                .where { (RotasEntrega.id eq rotaUuid) and (RotasEntrega.lojaId eq lojaUuid) }
                                .singleOrNull()
                                ?: return@dbQuery HttpStatusCode.NotFound to listOf("Entrega não encontrada.", "false", "0", "error")
                            if (rota[RotasEntrega.entregadorId] != targetId) {
                                return@dbQuery HttpStatusCode.Forbidden to listOf("Esta entrega não pertence a este entregador.", "false", "0", "error")
                            }
                            val currentStatus = rota[RotasEntrega.status]
                            when (evaluateCourierDeliveryTransition(currentStatus)) {
                                CourierTransitionDecision.ALREADY_APPLIED -> {
                                    val awaiting = currentStatus == "retornando"
                                    HttpStatusCode.OK to listOf(rota[RotasEntrega.pedidoId].toString(), awaiting.toString(), "0", "idempotent")
                                }
                                CourierTransitionDecision.CONFLICT -> {
                                    HttpStatusCode.Conflict to listOf("Esta entrega já foi finalizada ou não está em rota.", "false", "0", "error")
                                }
                                CourierTransitionDecision.APPLY -> {
                                    val pedId = rota[RotasEntrega.pedidoId]
                                    val pedRow = Pedidos.selectAll().where { Pedidos.id eq pedId }.single()
                                    val meta = parseDeliveryMeta(rota[RotasEntrega.observacoes], pedRow[Pedidos.formaPagamento], pedRow[Pedidos.statusPagamento]).first
                                    val needsSettlement = pedRow[Pedidos.statusPagamento] == "pendente" && meta.pagamentoNaEntrega

                                    if (needsSettlement) {
                                        // Option A: Keep waiting for Cashier settlement before returning courier to FIFO queue
                                        RotasEntrega.update({ RotasEntrega.id eq rotaUuid }) {
                                            it[status] = "retornando"
                                            it[horaRetorno] = actionTime
                                            if (rota[RotasEntrega.horaChegadaDestino] == null) it[horaChegadaDestino] = actionTime
                                        }
                                        Pedidos.update({ Pedidos.id eq pedId }) {
                                            it[status] = "entregue"
                                            it[horaEntregue] = actionTime
                                        }
                                    } else {
                                        RotasEntrega.update({ RotasEntrega.id eq rotaUuid }) {
                                            it[status] = "concluida"
                                            it[horaConclusao] = actionTime
                                            if (rota[RotasEntrega.horaChegadaDestino] == null) it[horaChegadaDestino] = actionTime
                                        }
                                        Pedidos.update({ Pedidos.id eq pedId }) {
                                            it[status] = "entregue"
                                            it[horaEntregue] = actionTime
                                        }
                                        maybeReturnCourierToQueue(lojaUuid, targetId, actionTime)
                                    }
                                    HttpStatusCode.OK to listOf(pedId.toString(), needsSettlement.toString(), pedRow[Pedidos.numeroPedido].toString(), "applied")
                                }
                            }
                        }

                        if (outcome.first != HttpStatusCode.OK) {
                            call.respond(outcome.first, ApiResponse<Map<String, String>>(success = false, error = outcome.second[0]))
                            return@post
                        }

                        val pedIdStr = outcome.second[0]
                        val awaitingSettlement = outcome.second[1] == "true"
                        val numPedido = outcome.second[2]
                        val wasIdempotent = outcome.second[3] == "idempotent"

                        if (!wasIdempotent) {
                            RealtimeHub.broadcast(
                                lojaId = lojaUuid.toString(),
                                event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("rotaId" to rotaUuid.toString())),
                                targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                            )
                            RealtimeHub.broadcast(
                                lojaId = lojaUuid.toString(),
                                event = RealtimeEvent(type = "order_status_updated", lojaId = lojaUuid.toString(), payload = mapOf("pedidoId" to pedIdStr, "status" to "entregue"))
                            )
                            if (awaitingSettlement) {
                                RealtimeHub.broadcast(
                                    lojaId = lojaUuid.toString(),
                                    event = RealtimeEvent(
                                        type = "delivery_settlement_pending",
                                        lojaId = lojaUuid.toString(),
                                        payload = mapOf(
                                            "rotaId" to rotaUuid.toString(),
                                            "pedidoId" to pedIdStr,
                                            "numeroPedido" to numPedido
                                        )
                                    ),
                                    targetRoles = DELIVERY_STAFF_AND_COURIER_ROLES
                                )
                            }
                        }

                        call.respond(
                            ApiResponse(
                                success = true,
                                data = mapOf(
                                    "rotaId" to rotaUuid.toString(),
                                    "aguardandoAcerto" to awaitingSettlement.toString(),
                                    "idempotent" to wasIdempotent.toString()
                                ),
                                message = if (awaitingSettlement) {
                                    "Entrega confirmada! Volte ao balcão para acertar o pagamento no Caixa."
                                } else {
                                    "Entrega concluída com sucesso!"
                                }
                            )
                        )
                    } catch (e: Exception) {
                        call.application.log.error("Error confirming courier delivery", e)
                        call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao confirmar entrega"))
                    }
                }
            }
        }
    }
}

