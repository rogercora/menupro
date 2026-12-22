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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private val DEL_ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")
private val delDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(DEL_ZONE)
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
    val nome: String,
    val telefone: String,
    val tipoVeiculo: String? = null,
    val placaVeiculo: String? = null,
    val corVeiculo: String? = null,
    val pixChave: String? = null,
    val ativo: Boolean = true,
    val disponivel: Boolean = true
)

@Serializable
data class SalvarEntregadorRequest(
    val nome: String,
    val telefone: String,
    val tipoVeiculo: String? = null,
    val placaVeiculo: String? = null,
    val corVeiculo: String? = null,
    val pixChave: String? = null,
    val ativo: Boolean = true,
    val disponivel: Boolean = true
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
    val horaConclusao: String? = null,
    val itens: List<DeliveryItemDTO> = emptyList()
)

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
            get {
                val principal = call.requireRoles("caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val list = dbQuery {
                        Entregadores.selectAll()
                            .where { Entregadores.lojaId eq lojaUuid }
                            .orderBy(Entregadores.ativo to SortOrder.DESC, Entregadores.disponivel to SortOrder.DESC, Entregadores.nome to SortOrder.ASC)
                            .map { row ->
                                EntregadorDTO(
                                    id = row[Entregadores.id].value.toString(),
                                    nome = row[Entregadores.nome],
                                    telefone = row[Entregadores.telefone],
                                    tipoVeiculo = row[Entregadores.tipoVeiculo],
                                    placaVeiculo = row[Entregadores.placaVeiculo],
                                    corVeiculo = row[Entregadores.corVeiculo],
                                    pixChave = row[Entregadores.pixChave],
                                    ativo = row[Entregadores.ativo],
                                    disponivel = row[Entregadores.disponivel]
                                )
                            }
                    }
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
                    val now = Instant.now()
                    val dto = dbQuery {
                        val inserted = Entregadores.insert {
                            it[lojaId] = lojaUuid
                            it[nome] = req.nome.trim()
                            it[telefone] = req.telefone.trim()
                            it[tipoVeiculo] = req.tipoVeiculo?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[placaVeiculo] = req.placaVeiculo?.trim()?.uppercase()?.takeIf { v -> v.isNotBlank() }
                            it[corVeiculo] = req.corVeiculo?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[pixChave] = req.pixChave?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[ativo] = req.ativo
                            it[disponivel] = req.disponivel
                            it[createdAt] = now
                            it[updatedAt] = now
                        }
                        EntregadorDTO(
                            id = inserted[Entregadores.id].value.toString(),
                            nome = req.nome.trim(),
                            telefone = req.telefone.trim(),
                            tipoVeiculo = req.tipoVeiculo?.trim()?.takeIf { v -> v.isNotBlank() },
                            placaVeiculo = req.placaVeiculo?.trim()?.uppercase()?.takeIf { v -> v.isNotBlank() },
                            corVeiculo = req.corVeiculo?.trim()?.takeIf { v -> v.isNotBlank() },
                            pixChave = req.pixChave?.trim()?.takeIf { v -> v.isNotBlank() },
                            ativo = req.ativo,
                            disponivel = req.disponivel
                        )
                    }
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
                    val updated = dbQuery {
                        Entregadores.update({ (Entregadores.id eq idUuid) and (Entregadores.lojaId eq lojaUuid) }) {
                            it[nome] = req.nome.trim()
                            it[telefone] = req.telefone.trim()
                            it[tipoVeiculo] = req.tipoVeiculo?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[placaVeiculo] = req.placaVeiculo?.trim()?.uppercase()?.takeIf { v -> v.isNotBlank() }
                            it[corVeiculo] = req.corVeiculo?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[pixChave] = req.pixChave?.trim()?.takeIf { v -> v.isNotBlank() }
                            it[ativo] = req.ativo
                            it[disponivel] = req.disponivel
                            it[updatedAt] = Instant.now()
                        } > 0
                    }
                    if (!updated) {
                        call.respond(HttpStatusCode.NotFound, ApiResponse<EntregadorDTO>(success = false, error = "Entregador não encontrado."))
                        return@put
                    }
                    call.respond(ApiResponse(success = true, data = EntregadorDTO(
                        id = idUuid.toString(),
                        nome = req.nome.trim(),
                        telefone = req.telefone.trim(),
                        tipoVeiculo = req.tipoVeiculo,
                        placaVeiculo = req.placaVeiculo?.uppercase(),
                        corVeiculo = req.corVeiculo,
                        pixChave = req.pixChave,
                        ativo = req.ativo,
                        disponivel = req.disponivel
                    ), message = "Entregador atualizado!"))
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
                    val updated = dbQuery {
                        Entregadores.update({ (Entregadores.id eq idUuid) and (Entregadores.lojaId eq lojaUuid) }) {
                            it[disponivel] = disp
                            it[updatedAt] = Instant.now()
                        } > 0
                    }
                    if (!updated) {
                        call.respond(HttpStatusCode.NotFound, ApiResponse<Map<String, String>>(success = false, error = "Entregador não encontrado."))
                        return@patch
                    }
                    call.respond(ApiResponse(success = true, data = mapOf("id" to idUuid.toString(), "disponivel" to disp.toString())))
                } catch (e: Exception) {
                    call.application.log.error("Error toggling courier availability", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao alterar disponibilidade"))
                }
            }
        }

        // ==================== DELIVERY ROTAS & PEDIDOS ====================
        route("/api/delivery") {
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
                            "ativas" -> query = query.andWhere { RotasEntrega.status inList listOf("aguardando", "saiu_para_entrega") }
                            "prontos" -> query = query.andWhere { RotasEntrega.status eq "aguardando" }
                            "aguardando" -> query = query.andWhere { RotasEntrega.status eq "aguardando" }
                            "saiu_para_entrega" -> query = query.andWhere { RotasEntrega.status eq "saiu_para_entrega" }
                            "concluida" -> query = query.andWhere { RotasEntrega.status eq "concluida" }
                        }

                        val rotas = query.orderBy(RotasEntrega.createdAt, SortOrder.DESC).limit(100).toList()
                        if (rotas.isEmpty()) return@dbQuery emptyList()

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

                        rotas.mapNotNull { r ->
                            val ped = pedidosMap[r[RotasEntrega.pedidoId]] ?: return@mapNotNull null
                            if (filtro == "prontos" && ped[Pedidos.status] != "pronto") return@mapNotNull null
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
                        targetRoles = setOf("caixa", "gerente", "admin")
                    )

                    call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = data, message = "Pedido Delivery #${data["numeroPedido"]} criado e enviado para a Cozinha!"))
                } catch (e: Exception) {
                    call.application.log.error("Error creating delivery order", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao criar pedido delivery"))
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
                            ?: return@dbQuery HttpStatusCode.NotFound to "Rota não encontrada."

                        val pedId = rota[RotasEntrega.pedidoId]
                        val pedRow = Pedidos.selectAll().where { Pedidos.id eq pedId }.single()

                        // Rule 1: Kitchen must finish preparing before dispatch
                        if (rota[RotasEntrega.status] != "aguardando") {
                            return@dbQuery HttpStatusCode.Conflict to "Esta entrega já foi despachada ou finalizada."
                        }
                        if (pedRow[Pedidos.status] != "pronto") {
                            return@dbQuery HttpStatusCode.Conflict to
                                "Pedido #${pedRow[Pedidos.numeroPedido]} ainda não está pronto na Cozinha (status atual: ${pedRow[Pedidos.status]}). Aguarde a Cozinha finalizar antes de despachar."
                        }

                        // Rule 2: Own delivery requires an active assigned courier
                        val meta = parseDeliveryMeta(
                            rota[RotasEntrega.observacoes],
                            pedRow[Pedidos.formaPagamento],
                            pedRow[Pedidos.statusPagamento]
                        ).first
                        if (!meta.entregaExterna) {
                            if (courierUuid == null) {
                                return@dbQuery HttpStatusCode.BadRequest to
                                    "Selecione um entregador cadastrado para despachar pedidos de entrega própria."
                            }
                            val validCourier = Entregadores.selectAll()
                                .where {
                                    (Entregadores.id eq courierUuid) and
                                        (Entregadores.lojaId eq lojaUuid) and
                                        (Entregadores.ativo eq true)
                                }
                                .singleOrNull()
                                ?: return@dbQuery HttpStatusCode.BadRequest to "Entregador selecionado não encontrado ou inativo."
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
                        HttpStatusCode.OK to pedId.toString()
                    }

                    if (outcome.first != HttpStatusCode.OK) {
                        call.respond(outcome.first, ApiResponse<Map<String, String>>(success = false, error = outcome.second))
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(type = "delivery_updated", lojaId = lojaUuid.toString(), payload = mapOf("rotaId" to rotaUuid.toString())),
                        targetRoles = setOf("caixa", "gerente", "admin")
                    )
                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(type = "order_status_updated", lojaId = lojaUuid.toString(), payload = mapOf("pedidoId" to outcome.second, "status" to "em_entrega"))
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

                        // Rule 3: Must be dispatched before completing
                        if (rota[RotasEntrega.status] != "saiu_para_entrega") {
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
                            Entregadores.update({ (Entregadores.id eq courierId) and (Entregadores.lojaId eq lojaUuid) }) {
                                it[disponivel] = true
                                it[updatedAt] = now
                            }
                        }

                        var paymentRegistered = false
                        val needsPay = pedRow[Pedidos.statusPagamento] == "pendente" && req.confirmarPagamento
                        Pedidos.update({ Pedidos.id eq pedId }) {
                            it[status] = "entregue"
                            it[horaEntregue] = now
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
                            if (tipBd > BigDecimal.ZERO) {
                                val hoje = LocalDate.now(DEL_ZONE)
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
                        targetRoles = setOf("caixa", "gerente", "admin")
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
                            message = if (paidNow) "Entrega concluída e pagamento registrado!" else "Entrega concluída!"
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
                            Entregadores.update({ (Entregadores.id eq courierId) and (Entregadores.lojaId eq lojaUuid) }) {
                                it[disponivel] = true
                                it[updatedAt] = now
                            }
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
                        targetRoles = setOf("caixa", "gerente", "admin")
                    )
                    call.respond(ApiResponse(success = true, data = mapOf("rotaId" to rotaUuid.toString()), message = "Entrega cancelada."))
                } catch (e: Exception) {
                    call.application.log.error("Error cancelling delivery", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<Map<String, String>>(success = false, error = "Erro ao cancelar entrega"))
                }
            }
        }
    }
}

