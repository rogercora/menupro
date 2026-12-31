package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.ConfiguracoesSistema
import com.menupro.server.database.tables.EstoqueFornecedores
import com.menupro.server.database.tables.EstoqueItensSessao
import com.menupro.server.database.tables.EstoquePedidosCompra
import com.menupro.server.database.tables.EstoquePedidosCompraItens
import com.menupro.server.database.tables.EstoqueProdutos
import com.menupro.server.database.tables.EstoqueRecebimentos
import com.menupro.server.database.tables.EstoqueRecebimentosItens
import com.menupro.server.database.tables.EstoqueSessoes
import com.menupro.server.database.tables.EstoqueZonas
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.StoreModuleCache
import com.menupro.server.plugins.UserModuleCache
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireModule
import com.menupro.server.plugins.resolveUserModulesMap
import com.menupro.server.plugins.serializeUserModulesMap
import com.menupro.server.services.EstoqueVisionService
import com.menupro.server.services.InvoiceProductCandidate
import com.menupro.server.services.InvoiceSupplierCandidate
import com.menupro.server.services.ReconcileProductInput
import com.menupro.server.services.STOCK_BATCH_STATUSES
import com.menupro.server.services.STOCK_CATEGORIES
import com.menupro.server.services.STOCK_DELIVERY_CONDITIONS
import com.menupro.server.services.VisionPhotoInput
import com.menupro.server.services.VisionProductPrompt
import com.menupro.server.services.VisionServiceException
import com.menupro.server.services.canAccessStock
import com.menupro.server.services.canManageStock
import com.menupro.server.services.classifyExpiry
import com.menupro.server.services.computeRestock
import com.menupro.server.services.csvEscape
import com.menupro.server.services.normalizeCodeTag
import com.menupro.server.services.parseAllowedZoneIds
import com.menupro.server.services.reconcileShelfReading
import com.menupro.server.services.roundDouble
import com.menupro.server.services.serializeAllowedZoneIds
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

private val stockJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private data class StockCaller(
    val userUuid: UUID,
    val lojaUuid: UUID,
    val perfil: String,
    val nome: String,
    val canManage: Boolean,
    val canStock: Boolean = true,
    val canPurchase: Boolean = false,
    val unrestrictedZones: Boolean = canManage,
    val allowedZoneUuids: Set<UUID> = emptySet()
) {
    fun canAccessZone(zoneId: UUID): Boolean =
        canManage || unrestrictedZones || (zoneId in allowedZoneUuids)
}

private suspend fun ApplicationCall.requireStockAccess(): StockCaller? {
    val principal = principal<JWTPrincipal>() ?: run {
        respond(HttpStatusCode.Unauthorized, ApiResponse<String>(success = false, error = "Unauthorized"))
        return null
    }
    val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull() ?: run {
        respond(HttpStatusCode.Unauthorized, ApiResponse<String>(success = false, error = "Invalid user"))
        return null
    }
    val lojaUuid = runCatching { UUID.fromString(principal.getLojaId()) }.getOrNull() ?: run {
        respond(HttpStatusCode.Unauthorized, ApiResponse<String>(success = false, error = "Invalid store"))
        return null
    }
    val perfil = principal.getPerfil()
    if (perfil == "admin" || perfil == "super_admin") {
        return StockCaller(
            userUuid = userUuid,
            lojaUuid = lojaUuid,
            perfil = perfil,
            nome = principal.getNome(),
            canManage = true,
            canStock = true,
            canPurchase = true,
            unrestrictedZones = true
        )
    }
    val caller = dbQuery {
        val row = Usuarios.selectAll()
            .where { (Usuarios.id eq userUuid) and (Usuarios.lojaId eq lojaUuid) and (Usuarios.ativo eq true) }
            .singleOrNull() ?: return@dbQuery null
        val rowPerfil = row[Usuarios.perfil]
        val isManager = canManageStock(rowPerfil)
        val mods = resolveUserModulesMap(
            perfil = rowPerfil,
            acessoEstoque = row[Usuarios.acessoEstoque],
            rawJson = row[Usuarios.modulosPermitidos]
        )
        val hasStock = isManager || (mods["estoque"] == true) || canAccessStock(rowPerfil, row[Usuarios.acessoEstoque])
        val hasPurchase = mods["compras"] ?: isManager
        if (!hasStock && !hasPurchase) return@dbQuery null
        val tokens = parseAllowedZoneIds(row[Usuarios.estoqueZonasPermitidas])
        val unrestricted = isManager || ("*" in tokens)
        val zoneUuids = if (unrestricted) {
            emptySet()
        } else {
            tokens.mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }.toSet()
        }
        StockCaller(
            userUuid = userUuid,
            lojaUuid = lojaUuid,
            perfil = rowPerfil,
            nome = principal.getNome(),
            canManage = isManager,
            canStock = hasStock,
            canPurchase = hasPurchase,
            unrestrictedZones = unrestricted,
            allowedZoneUuids = zoneUuids
        )
    }
    if (caller == null) {
        respond(
            HttpStatusCode.Forbidden,
            ApiResponse<String>(success = false, error = "Stock or purchasing access is not enabled for this user.")
        )
        return null
    }
    return caller
}

private suspend fun ApplicationCall.requireStockOperationalAccess(): StockCaller? {
    val caller = requireStockAccess() ?: return null
    if (!caller.canStock) {
        respond(
            HttpStatusCode.Forbidden,
            ApiResponse<String>(success = false, error = "Stock operations access is not enabled for this user.")
        )
        return null
    }
    return caller
}

private suspend fun ApplicationCall.requirePurchasingAccess(): StockCaller? {
    val caller = requireStockAccess() ?: return null
    if (!StoreModuleCache.isEnabled(caller.lojaUuid, "compras") || !caller.canPurchase) {
        respond(
            HttpStatusCode.Forbidden,
            ApiResponse<String>(success = false, error = "Purchasing (PO) access is not enabled for this user.")
        )
        return null
    }
    return caller
}

private suspend fun ApplicationCall.requireStockManager(): StockCaller? {
    val caller = requireStockAccess() ?: return null
    if (!caller.canManage) {
        respond(
            HttpStatusCode.Forbidden,
            ApiResponse<String>(success = false, error = "Only Admin or Manager can modify stock setup or approve POs.")
        )
        return null
    }
    return caller
}

private suspend fun loadStoreRegionAndZone(lojaUuid: UUID): Pair<String, ZoneId> = dbQuery {
    val raw = ConfiguracoesSistema.selectAll()
        .where { ConfiguracoesSistema.lojaId eq lojaUuid }
        .singleOrNull()
        ?.get(ConfiguracoesSistema.integracoesJson)
    val regiao = raw?.let {
        runCatching { stockJson.parseToJsonElement(it).jsonObject["regiao"]?.jsonObject }.getOrNull()
    }
    val pais = regiao?.get("pais")?.jsonPrimitive?.contentOrNull?.uppercase() ?: "BR"
    val tzStr = regiao?.get("fuso_horario")?.jsonPrimitive?.contentOrNull
        ?: if (pais == "UK") "Europe/London" else "America/Sao_Paulo"
    val zoneId = runCatching { ZoneId.of(tzStr) }.getOrDefault(ZoneId.of("UTC"))
    pais to zoneId
}

private fun BigDecimal.toCleanDouble(scale: Int = 3): Double =
    this.setScale(scale, RoundingMode.HALF_UP).toDouble()

private fun Double.toBd(scale: Int = 3): BigDecimal =
    BigDecimal.valueOf(if (this.isFinite()) this else 0.0).setScale(scale, RoundingMode.HALF_UP)

private fun parseStringList(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        stockJson.parseToJsonElement(raw).jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }
    }.getOrDefault(emptyList())
}

private fun recordStockAudit(
    caller: StockCaller,
    tipo: String,
    tabela: String,
    registroId: UUID?,
    descricao: String
) {
    Auditoria.insert {
        it[lojaId] = caller.lojaUuid
        it[Auditoria.tipo] = tipo
        it[tabelaAfetada] = tabela.take(50)
        it[Auditoria.registroId] = registroId
        it[usuarioId] = caller.userUuid
        it[usuarioNome] = caller.nome.take(255)
        it[perfilUsuario] = caller.perfil.takeIf { p -> p.isNotBlank() }
        it[Auditoria.descricao] = descricao.take(800)
        it[createdAt] = Instant.now()
    }
}

// ==================== DTOs ====================

@Serializable
data class StockZoneDTO(
    val id: String,
    val nome: String,
    val descricao: String? = null,
    val ordem: Int = 0,
    val ativo: Boolean = true,
    val totalProdutos: Int = 0,
    val abaixoMinimo: Int = 0,
    val sessaoHojeStatus: String? = null, // null | draft | completed
    val sessaoHojeId: String? = null,
    val sessaoHojePor: String? = null,
    val sessaoHojeEm: String? = null
)

@Serializable
data class UpsertStockZoneRequest(
    val nome: String,
    val descricao: String? = null,
    val ordem: Int = 0
)

@Serializable
data class StockSupplierDTO(
    val id: String,
    val nome: String,
    val email: String? = null,
    val telefone: String? = null,
    val prazoDias: Int = 1,
    val observacoes: String? = null,
    val ativo: Boolean = true
)

@Serializable
data class UpsertStockSupplierRequest(
    val nome: String,
    val email: String? = null,
    val telefone: String? = null,
    val prazoDias: Int = 1,
    val observacoes: String? = null
)

@Serializable
data class StockProductDTO(
    val id: String,
    val zonaId: String,
    val zonaNome: String? = null,
    val fornecedorId: String? = null,
    val fornecedorNome: String? = null,
    val codigoTag: String,
    val etiquetaManuscrita: Boolean = false,
    val nome: String,
    val marca: String? = null,
    val categoria: String = "other",
    val dicasVisuais: String? = null,
    val unidadeContagem: String = "unit",
    val unidadePedido: String = "case",
    val fatorConversao: Double = 1.0,
    val profundidadePrateleira: Int = 1,
    val permiteFracaoAberta: Boolean = true,
    val estoqueMinimo: Double = 0.0,
    val estoqueAlvo: Double = 0.0,
    val margemSeguranca: Double = 0.0,
    val arredondarPedido: Boolean = true,
    val custoUnitario: Double = 0.0,
    val estoqueAtual: Double = 0.0,
    val ativo: Boolean = true
)

@Serializable
data class UpsertStockProductRequest(
    val zonaId: String,
    val fornecedorId: String? = null,
    val codigoTag: String,
    val etiquetaManuscrita: Boolean = false,
    val nome: String,
    val marca: String? = null,
    val categoria: String = "other",
    val dicasVisuais: String? = null,
    val unidadeContagem: String = "unit",
    val unidadePedido: String = "case",
    val fatorConversao: Double = 1.0,
    val profundidadePrateleira: Int = 1,
    val permiteFracaoAberta: Boolean = true,
    val estoqueMinimo: Double = 0.0,
    val estoqueAlvo: Double = 0.0,
    val margemSeguranca: Double = 0.0,
    val arredondarPedido: Boolean = true,
    val custoUnitario: Double = 0.0,
    val estoqueAtual: Double? = null
)

@Serializable
data class StockTeamMemberDTO(
    val id: String,
    val nome: String,
    val email: String,
    val perfil: String,
    val cargoNome: String? = null,
    val acessoEstoque: Boolean,
    val alwaysAllowed: Boolean,
    val estoqueZonasPermitidas: List<String> = emptyList()
)

@Serializable
data class ToggleStockTeamRequest(
    val acessoEstoque: Boolean,
    val estoqueZonasPermitidas: List<String>? = null
)

@Serializable
data class ExpirySummaryDTO(
    val expiredCount: Int = 0,
    val expiringSoonCount: Int = 0,
    val upcomingCount: Int = 0
)

@Serializable
data class StockRestockNeedDTO(
    val produtoId: String,
    val codigoTag: String,
    val nome: String,
    val zonaId: String,
    val zonaNome: String = "",
    val fornecedorId: String? = null,
    val fornecedorNome: String? = null,
    val estoqueAtual: Double = 0.0,
    val estoqueMinimo: Double = 0.0,
    val estoqueAlvo: Double = 0.0,
    val unidadeContagem: String = "unit",
    val unidadePedido: String = "case",
    val fatorConversao: Double = 1.0,
    val custoUnitario: Double = 0.0,
    val qtdPedidoSugerida: Double = 0.0,
    val custoEstimado: Double = 0.0,
    val belowMin: Boolean = false
)

@Serializable
data class StockAuditEntryDTO(
    val id: String,
    val tipo: String,
    val tabela: String,
    val registroId: String? = null,
    val usuarioNome: String? = null,
    val perfilUsuario: String? = null,
    val descricao: String,
    val createdAt: String
)

@Serializable
data class StockDashboardDTO(
    val canManage: Boolean,
    val canStock: Boolean = true,
    val canPurchase: Boolean = false,
    val aiConfigured: Boolean,
    val zones: List<StockZoneDTO>,
    val expirySummary: ExpirySummaryDTO,
    val openPoCount: Int,
    val recentDeliveriesCount: Int,
    val lowStockCount: Int = 0,
    val restockNeededCount: Int = 0,
    val restockEstimatedTotal: Double = 0.0,
    val lowStockItems: List<StockRestockNeedDTO> = emptyList()
)

@Serializable
data class StockSessionItemDTO(
    val itemId: String,
    val produtoId: String,
    val codigoTag: String,
    val nome: String,
    val marca: String? = null,
    val unidadeContagem: String,
    val unidadePedido: String,
    val permiteFracaoAberta: Boolean,
    val fatorConversao: Double,
    val estoqueMinimo: Double,
    val estoqueAlvo: Double,
    val margemSeguranca: Double,
    val arredondarPedido: Boolean,
    val custoUnitario: Double,
    val estoqueAtual: Double,
    val status: String, // needs_review | confirmed | unseen
    val reasons: List<String> = emptyList(),
    val aiConfianca: Double? = null,
    val aiFechadas: Double? = null,
    val aiFracaoAberta: Double? = null,
    val aiOcultasEstimadas: Double? = null,
    val aiAlertaOclusao: Boolean = false,
    val aiCaixaAberta: Boolean = false,
    val aiEvidencia: String? = null,
    val finalFechadas: Double = 0.0,
    val finalFracaoAberta: Double = 0.0,
    val ocultasFundo: Double = 0.0,
    val totalContado: Double = 0.0,
    val revisado: Boolean = false,
    val qtdPedidoSugerida: Double = 0.0,
    val custoEstimado: Double = 0.0
)

@Serializable
data class StockAiMetaDTO(
    val model: String? = null,
    val latencyMs: Long? = null,
    val unmatchedTagsSeen: List<String> = emptyList(),
    val imageQualityIssues: List<String> = emptyList()
)

@Serializable
data class StockSessionDetailDTO(
    val sessionId: String? = null,
    val zoneId: String,
    val zoneName: String,
    val status: String? = null,
    val contadoPorNome: String? = null,
    val createdAt: String? = null,
    val lastCompletedBy: String? = null,
    val lastCompletedAt: String? = null,
    val totalProdutos: Int = 0,
    val summaryConfirmed: Int = 0,
    val summaryNeedsReview: Int = 0,
    val summaryUnseen: Int = 0,
    val aiMeta: StockAiMetaDTO? = null,
    val items: List<StockSessionItemDTO> = emptyList()
)

@Serializable
data class StartManualSessionRequest(
    val zoneId: String
)

@Serializable
data class AnalyzeShelfPhotoDTO(
    val mimeType: String = "image/jpeg",
    val base64: String
)

@Serializable
data class AnalyzeShelfRequest(
    val zoneId: String,
    val sessionId: String? = null,
    val photos: List<AnalyzeShelfPhotoDTO>
)

@Serializable
data class PatchSessionItemDTO(
    val itemId: String,
    val finalFechadas: Double,
    val finalFracaoAberta: Double = 0.0,
    val ocultasFundo: Double = 0.0,
    val revisado: Boolean = false
)

@Serializable
data class PatchSessionRequest(
    val complete: Boolean = false,
    val items: List<PatchSessionItemDTO>
)

@Serializable
data class PurchaseOrderLineDTO(
    val id: String,
    val produtoId: String,
    val codigoTag: String,
    val nome: String,
    val unidadePedido: String,
    val unidadeContagem: String,
    val fatorConversao: Double,
    val qtdPedida: Double,
    val qtdRecebida: Double,
    val custoUnitario: Double,
    val totalLinha: Double
)

@Serializable
data class PurchaseOrderDTO(
    val id: String,
    val fornecedorId: String,
    val fornecedorNome: String,
    val fornecedorEmail: String? = null,
    val fornecedorTelefone: String? = null,
    val prazoDias: Int = 1,
    val status: String,
    val criadoPorNome: String? = null,
    val totalEstimado: Double,
    val observacoes: String? = null,
    val createdAt: String,
    val aprovadoEm: String? = null,
    val enviadoEm: String? = null,
    val recebidoEm: String? = null,
    val itens: List<PurchaseOrderLineDTO> = emptyList()
)

@Serializable
data class GeneratePoRequest(
    val source: String = "today_sessions" // today_sessions | current_stock
)

@Serializable
data class GeneratePoResponseDTO(
    val createdIds: List<String>,
    val skippedNoSupplier: Int,
    val message: String? = null
)

@Serializable
data class UpdatePoStatusRequest(
    val status: String
)

@Serializable
data class ReceiveDeliveryItemRequest(
    val produtoId: String,
    val quantidade: Double,
    val modoUnidade: String = "order", // order | count
    val dataValidade: String? = null, // YYYY-MM-DD
    val lote: String? = null,
    val condicao: String = "ok", // ok | damaged | rejected | short
    val observacoes: String? = null,
    val atualizarCusto: Boolean = false,
    val novoCustoUnitario: Double? = null
)

@Serializable
data class AnalyzeInvoiceRequest(
    val photos: List<AnalyzeShelfPhotoDTO>
)

@Serializable
data class AnalyzeInvoiceMatchedLineDTO(
    val produtoId: String,
    val codigoTag: String,
    val nome: String,
    val rawDescription: String,
    val quantidade: Double,
    val modoUnidade: String = "order",
    val unidadePedido: String,
    val unidadeContagem: String,
    val dataValidade: String? = null,
    val lote: String? = null,
    val condicao: String = "ok",
    val custoAtual: Double? = null,
    val precoNota: Double? = null,
    val confidence: Double = 0.0
)

@Serializable
data class AnalyzeInvoiceUnmatchedLineDTO(
    val rawDescription: String,
    val quantidade: Double,
    val unitLabel: String = "case",
    val dataValidade: String? = null,
    val lote: String? = null,
    val precoNota: Double? = null,
    val confidence: Double = 0.0
)

@Serializable
data class AnalyzeInvoiceResponseDTO(
    val model: String,
    val latencyMs: Long,
    val canPurchase: Boolean = false,
    val matchedSupplierId: String? = null,
    val supplierNameRaw: String? = null,
    val deliveryNoteNumber: String? = null,
    val deliveryDate: String? = null,
    val temperatureC: Double? = null,
    val matchedLines: List<AnalyzeInvoiceMatchedLineDTO> = emptyList(),
    val unmatchedLines: List<AnalyzeInvoiceUnmatchedLineDTO> = emptyList(),
    val warnings: List<String> = emptyList()
)

@Serializable
data class CreateDeliveryRequest(
    val fornecedorId: String,
    val pedidoCompraId: String? = null,
    val notaEntrega: String? = null,
    val temperaturaC: Double? = null,
    val observacoes: String? = null,
    val itens: List<ReceiveDeliveryItemRequest>
)

@Serializable
data class DeliveryLineDTO(
    val id: String,
    val produtoId: String,
    val codigoTag: String,
    val nome: String,
    val qtdRecebidaPedido: Double,
    val qtdRecebidaContagem: Double,
    val unidadeUsada: String,
    val unidadePedido: String,
    val unidadeContagem: String,
    val dataValidade: String? = null,
    val lote: String? = null,
    val condicao: String,
    val statusLote: String,
    val observacoes: String? = null
)

@Serializable
data class DeliveryDTO(
    val id: String,
    val fornecedorId: String,
    val fornecedorNome: String,
    val pedidoCompraId: String? = null,
    val recebidoPorNome: String? = null,
    val notaEntrega: String? = null,
    val temperaturaC: Double? = null,
    val observacoes: String? = null,
    val recebidoEm: String,
    val itens: List<DeliveryLineDTO> = emptyList()
)

@Serializable
data class ExpiryBatchDTO(
    val id: String,
    val recebimentoId: String,
    val fornecedorNome: String,
    val produtoId: String,
    val codigoTag: String,
    val nome: String,
    val zonaNome: String? = null,
    val qtdRecebidaContagem: Double,
    val unidadeContagem: String,
    val dataValidade: String,
    val daysRemaining: Long,
    val expiryStatus: String, // expired | expiring_soon | upcoming | ok
    val lote: String? = null,
    val condicao: String,
    val statusLote: String
)

@Serializable
data class UpdateBatchStatusRequest(
    val statusLote: String // active | consumed | discarded
)

// ==================== HELPERS ====================

private fun parseAiMeta(raw: String?): StockAiMetaDTO? {
    if (raw.isNullOrBlank() || raw == "{}") return null
    val obj = runCatching { stockJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
    val model = obj["model"]?.jsonPrimitive?.contentOrNull
    val latency = obj["latencyMs"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
    val unmatched = runCatching {
        obj["unmatchedTagsSeen"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
    }.getOrDefault(emptyList())
    val issues = runCatching {
        obj["imageQualityIssues"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
    }.getOrDefault(emptyList())
    return StockAiMetaDTO(model = model, latencyMs = latency, unmatchedTagsSeen = unmatched, imageQualityIssues = issues)
}

private fun buildSessionDetail(
    lojaUuid: UUID,
    zoneUuid: UUID,
    zoneName: String,
    sessionRow: ResultRow?,
    lastCompletedRow: ResultRow?
): StockSessionDetailDTO {
    val activeProducts = EstoqueProdutos.selectAll()
        .where {
            (EstoqueProdutos.lojaId eq lojaUuid) and
                (EstoqueProdutos.zonaId eq zoneUuid) and
                (EstoqueProdutos.ativo eq true)
        }
        .orderBy(EstoqueProdutos.codigoTag)
        .toList()

    if (sessionRow == null) {
        return StockSessionDetailDTO(
            sessionId = null,
            zoneId = zoneUuid.toString(),
            zoneName = zoneName,
            lastCompletedBy = lastCompletedRow?.get(EstoqueSessoes.contadoPorNome),
            lastCompletedAt = lastCompletedRow?.get(EstoqueSessoes.completedAt)?.toString(),
            totalProdutos = activeProducts.size
        )
    }

    val sessUuid = sessionRow[EstoqueSessoes.id].value
    val byId = activeProducts.associateBy { it[EstoqueProdutos.id].value }
    val itemRows = EstoqueItensSessao.selectAll()
        .where { EstoqueItensSessao.sessaoId eq sessUuid }
        .toList()

    val orderRank = mapOf("needs_review" to 0, "confirmed" to 1, "unseen" to 2)
    val items = itemRows.mapNotNull { row ->
        val prodRow = byId[row[EstoqueItensSessao.produtoId]] ?: return@mapNotNull null
        val reasons = parseStringList(row[EstoqueItensSessao.aiMotivosRevisao])
        val aiConf = row[EstoqueItensSessao.aiConfianca]?.toCleanDouble(3)
        val revisado = row[EstoqueItensSessao.revisado]
        val status = when {
            revisado -> "confirmed"
            aiConf == null -> "unseen"
            reasons.isNotEmpty() -> "needs_review"
            else -> "confirmed"
        }
        val finalClosed = row[EstoqueItensSessao.finalFechadas].toCleanDouble(3)
        val finalOpen = row[EstoqueItensSessao.finalFracaoAberta].toCleanDouble(3)
        val hidden = row[EstoqueItensSessao.ocultasFundo].toCleanDouble(3)
        val total = roundDouble(finalClosed + finalOpen + hidden, 3)
        val unitCost = prodRow[EstoqueProdutos.custoUnitario].toCleanDouble(2)
        val calc = computeRestock(
            targetStock = prodRow[EstoqueProdutos.estoqueAlvo].toCleanDouble(3),
            safetyMargin = prodRow[EstoqueProdutos.margemSeguranca].toCleanDouble(3),
            minStock = prodRow[EstoqueProdutos.estoqueMinimo].toCleanDouble(3),
            conversionFactor = prodRow[EstoqueProdutos.fatorConversao].toCleanDouble(3),
            roundUpOrder = prodRow[EstoqueProdutos.arredondarPedido],
            unitCost = unitCost,
            totalCounted = total
        )

        StockSessionItemDTO(
            itemId = row[EstoqueItensSessao.id].value.toString(),
            produtoId = prodRow[EstoqueProdutos.id].value.toString(),
            codigoTag = prodRow[EstoqueProdutos.codigoTag],
            nome = prodRow[EstoqueProdutos.nome],
            marca = prodRow[EstoqueProdutos.marca],
            unidadeContagem = prodRow[EstoqueProdutos.unidadeContagem],
            unidadePedido = prodRow[EstoqueProdutos.unidadePedido],
            permiteFracaoAberta = prodRow[EstoqueProdutos.permiteFracaoAberta],
            fatorConversao = prodRow[EstoqueProdutos.fatorConversao].toCleanDouble(3),
            estoqueMinimo = prodRow[EstoqueProdutos.estoqueMinimo].toCleanDouble(3),
            estoqueAlvo = prodRow[EstoqueProdutos.estoqueAlvo].toCleanDouble(3),
            margemSeguranca = prodRow[EstoqueProdutos.margemSeguranca].toCleanDouble(3),
            arredondarPedido = prodRow[EstoqueProdutos.arredondarPedido],
            custoUnitario = unitCost,
            estoqueAtual = prodRow[EstoqueProdutos.estoqueAtual].toCleanDouble(3),
            status = status,
            reasons = reasons,
            aiConfianca = aiConf,
            aiFechadas = row[EstoqueItensSessao.aiFechadas]?.toCleanDouble(3),
            aiFracaoAberta = row[EstoqueItensSessao.aiFracaoAberta]?.toCleanDouble(3),
            aiOcultasEstimadas = row[EstoqueItensSessao.aiOcultasEstimadas]?.toCleanDouble(3),
            aiAlertaOclusao = row[EstoqueItensSessao.aiAlertaOclusao],
            aiCaixaAberta = row[EstoqueItensSessao.aiCaixaAberta],
            aiEvidencia = row[EstoqueItensSessao.aiEvidencia],
            finalFechadas = finalClosed,
            finalFracaoAberta = finalOpen,
            ocultasFundo = hidden,
            totalContado = total,
            revisado = revisado,
            qtdPedidoSugerida = calc.orderQty,
            custoEstimado = calc.estimatedCost
        )
    }.sortedWith(compareBy({ orderRank[it.status] ?: 9 }, { it.codigoTag }))

    return StockSessionDetailDTO(
        sessionId = sessUuid.toString(),
        zoneId = zoneUuid.toString(),
        zoneName = zoneName,
        status = sessionRow[EstoqueSessoes.status],
        contadoPorNome = sessionRow[EstoqueSessoes.contadoPorNome],
        createdAt = sessionRow[EstoqueSessoes.createdAt].toString(),
        lastCompletedBy = lastCompletedRow?.get(EstoqueSessoes.contadoPorNome),
        lastCompletedAt = lastCompletedRow?.get(EstoqueSessoes.completedAt)?.toString(),
        totalProdutos = activeProducts.size,
        summaryConfirmed = items.count { it.status == "confirmed" },
        summaryNeedsReview = items.count { it.status == "needs_review" },
        summaryUnseen = items.count { it.status == "unseen" },
        aiMeta = parseAiMeta(sessionRow[EstoqueSessoes.aiMetaJson]),
        items = items
    )
}

// ==================== ROUTES ====================

fun Route.estoqueRoutes() {
    authenticate("auth-jwt") {
        route("/api/estoque") {
            requireModule("estoque")

            // GET /api/estoque/painel - Overview dashboard
            get("/painel") {
                val caller = call.requireStockAccess() ?: return@get
                try {
                    val (_, zoneId) = loadStoreRegionAndZone(caller.lojaUuid)
                    val today = LocalDate.now(zoneId)
                    val startOfDayInstant = today.atStartOfDay(zoneId).toInstant()

                    val dto = dbQuery {
                        val zones = EstoqueZonas.selectAll()
                            .where { (EstoqueZonas.lojaId eq caller.lojaUuid) and (EstoqueZonas.ativo eq true) }
                            .orderBy(EstoqueZonas.ordem to SortOrder.ASC, EstoqueZonas.nome to SortOrder.ASC)
                            .toList()
                            .filter { caller.canAccessZone(it[EstoqueZonas.id].value) }

                        val allowedZoneIds = zones.map { it[EstoqueZonas.id].value }.toSet()
                        val products = EstoqueProdutos.selectAll()
                            .where { (EstoqueProdutos.lojaId eq caller.lojaUuid) and (EstoqueProdutos.ativo eq true) }
                            .toList()
                            .filter { it[EstoqueProdutos.zonaId] in allowedZoneIds }
                        val allowedProdIds = products.map { it[EstoqueProdutos.id].value }.toSet()

                        val sessions = EstoqueSessoes.selectAll()
                            .where { EstoqueSessoes.lojaId eq caller.lojaUuid }
                            .orderBy(EstoqueSessoes.createdAt to SortOrder.DESC)
                            .toList()

                        val zoneDtos = zones.map { z ->
                            val zId = z[EstoqueZonas.id].value
                            val zProds = products.filter { it[EstoqueProdutos.zonaId] == zId }
                            val belowMin = zProds.count {
                                it[EstoqueProdutos.estoqueAtual] < it[EstoqueProdutos.estoqueMinimo]
                            }
                            val draftToday = sessions.firstOrNull {
                                it[EstoqueSessoes.zonaId] == zId && it[EstoqueSessoes.status] == "draft"
                            }
                            val completedToday = sessions.firstOrNull {
                                it[EstoqueSessoes.zonaId] == zId &&
                                    it[EstoqueSessoes.status] == "completed" &&
                                    (it[EstoqueSessoes.completedAt] ?: it[EstoqueSessoes.createdAt]) >= startOfDayInstant
                            }
                            val picked = draftToday ?: completedToday
                            StockZoneDTO(
                                id = zId.toString(),
                                nome = z[EstoqueZonas.nome],
                                descricao = z[EstoqueZonas.descricao],
                                ordem = z[EstoqueZonas.ordem],
                                ativo = z[EstoqueZonas.ativo],
                                totalProdutos = zProds.size,
                                abaixoMinimo = belowMin,
                                sessaoHojeStatus = picked?.get(EstoqueSessoes.status),
                                sessaoHojeId = picked?.get(EstoqueSessoes.id)?.value?.toString(),
                                sessaoHojePor = picked?.get(EstoqueSessoes.contadoPorNome),
                                sessaoHojeEm = picked?.let {
                                    (it[EstoqueSessoes.completedAt] ?: it[EstoqueSessoes.createdAt]).toString()
                                }
                            )
                        }

                        val activeExpiryDates = EstoqueRecebimentosItens.selectAll()
                            .where {
                                (EstoqueRecebimentosItens.lojaId eq caller.lojaUuid) and
                                    (EstoqueRecebimentosItens.statusLote eq "active") and
                                    EstoqueRecebimentosItens.dataValidade.isNotNull()
                            }
                            .toList()
                            .filter { it[EstoqueRecebimentosItens.produtoId] in allowedProdIds }
                            .map { classifyExpiry(it[EstoqueRecebimentosItens.dataValidade], today) }

                        val openPoCount = EstoquePedidosCompra.selectAll()
                            .where {
                                (EstoquePedidosCompra.lojaId eq caller.lojaUuid) and
                                    (EstoquePedidosCompra.status inList listOf("draft", "approved", "sent", "partially_received"))
                            }
                            .count()
                            .toInt()

                        val weekAgo = Instant.now().minus(7, ChronoUnit.DAYS)
                        val recentDeliveries = EstoqueRecebimentos.selectAll()
                            .where {
                                (EstoqueRecebimentos.lojaId eq caller.lojaUuid) and
                                    (EstoqueRecebimentos.recebidoEm greaterEq weekAgo)
                            }
                            .count()
                            .toInt()

                        val zoneNameById = zones.associate { it[EstoqueZonas.id].value to it[EstoqueZonas.nome] }
                        val supNameById = EstoqueFornecedores.selectAll()
                            .where { EstoqueFornecedores.lojaId eq caller.lojaUuid }
                            .associate { it[EstoqueFornecedores.id].value to it[EstoqueFornecedores.nome] }

                        val lowStockItems = products.mapNotNull { p ->
                            val cur = p[EstoqueProdutos.estoqueAtual].toCleanDouble(3)
                            val min = p[EstoqueProdutos.estoqueMinimo].toCleanDouble(3)
                            val target = p[EstoqueProdutos.estoqueAlvo].toCleanDouble(3)
                            val safety = p[EstoqueProdutos.margemSeguranca].toCleanDouble(3)
                            val factor = p[EstoqueProdutos.fatorConversao].toCleanDouble(3)
                            val cost = p[EstoqueProdutos.custoUnitario].toCleanDouble(2)
                            val calc = computeRestock(
                                targetStock = target,
                                safetyMargin = safety,
                                minStock = min,
                                conversionFactor = factor,
                                roundUpOrder = p[EstoqueProdutos.arredondarPedido],
                                unitCost = cost,
                                totalCounted = cur
                            )
                            if (!calc.belowMin && calc.orderQty <= 0.0) return@mapNotNull null
                            val zId = p[EstoqueProdutos.zonaId]
                            val sId = p[EstoqueProdutos.fornecedorId]
                            StockRestockNeedDTO(
                                produtoId = p[EstoqueProdutos.id].value.toString(),
                                codigoTag = p[EstoqueProdutos.codigoTag],
                                nome = p[EstoqueProdutos.nome],
                                zonaId = zId.toString(),
                                zonaNome = zoneNameById[zId] ?: "",
                                fornecedorId = sId?.toString(),
                                fornecedorNome = sId?.let { supNameById[it] },
                                estoqueAtual = cur,
                                estoqueMinimo = min,
                                estoqueAlvo = target,
                                unidadeContagem = p[EstoqueProdutos.unidadeContagem],
                                unidadePedido = p[EstoqueProdutos.unidadePedido],
                                fatorConversao = factor,
                                custoUnitario = if (caller.canPurchase) cost else 0.0,
                                qtdPedidoSugerida = calc.orderQty,
                                custoEstimado = if (caller.canPurchase) calc.estimatedCost else 0.0,
                                belowMin = calc.belowMin
                            )
                        }.sortedWith(
                            compareByDescending<StockRestockNeedDTO> { it.belowMin }
                                .thenByDescending { it.custoEstimado }
                                .thenBy { it.codigoTag }
                        )

                        StockDashboardDTO(
                            canManage = caller.canManage,
                            canStock = caller.canStock,
                            canPurchase = caller.canPurchase,
                            aiConfigured = EstoqueVisionService.isConfigured(),
                            zones = if (caller.canStock || caller.canManage) zoneDtos else emptyList(),
                            expirySummary = if (caller.canStock || caller.canManage) {
                                ExpirySummaryDTO(
                                    expiredCount = activeExpiryDates.count { it == "expired" },
                                    expiringSoonCount = activeExpiryDates.count { it == "expiring_soon" },
                                    upcomingCount = activeExpiryDates.count { it == "upcoming" }
                                )
                            } else ExpirySummaryDTO(),
                            openPoCount = if (caller.canPurchase) openPoCount else 0,
                            recentDeliveriesCount = if (caller.canStock || caller.canManage) recentDeliveries else 0,
                            lowStockCount = lowStockItems.count { it.belowMin },
                            restockNeededCount = lowStockItems.count { it.qtdPedidoSugerida > 0.0 },
                            restockEstimatedTotal = if (caller.canPurchase) roundDouble(lowStockItems.sumOf { it.custoEstimado }, 2) else 0.0,
                            lowStockItems = lowStockItems
                        )
                    }

                    call.respond(ApiResponse(success = true, data = dto))
                } catch (e: Exception) {
                    call.application.log.error("Error loading stock dashboard", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<StockDashboardDTO>(success = false, error = "Failed to load stock dashboard"))
                }
            }

            // GET /api/estoque/auditoria - Responsibility & audit trail
            get("/auditoria") {
                val caller = call.requireStockAccess() ?: return@get
                val list = dbQuery {
                    Auditoria.selectAll()
                        .where {
                            (Auditoria.lojaId eq caller.lojaUuid) and
                                (Auditoria.tabelaAfetada like "estoque_%")
                        }
                        .orderBy(Auditoria.createdAt to SortOrder.DESC)
                        .limit(100)
                        .map { row ->
                            StockAuditEntryDTO(
                                id = row[Auditoria.id].value.toString(),
                                tipo = row[Auditoria.tipo],
                                tabela = row[Auditoria.tabelaAfetada] ?: "",
                                registroId = row[Auditoria.registroId]?.toString(),
                                usuarioNome = row[Auditoria.usuarioNome],
                                perfilUsuario = row[Auditoria.perfilUsuario],
                                descricao = row[Auditoria.descricao] ?: "",
                                createdAt = row[Auditoria.createdAt].toString()
                            )
                        }
                }
                call.respond(ApiResponse(success = true, data = list))
            }

            // POST /api/estoque/zonas/iniciais - Seed 5 starter zones in store language
            post("/zonas/iniciais") {
                val caller = call.requireStockManager() ?: return@post
                try {
                    val (pais, _) = loadStoreRegionAndZone(caller.lojaUuid)
                    val isUk = pais == "UK"
                    val defaults = if (isUk) {
                        listOf(
                            Triple("Front Display", "Front counter and display fridge", 10),
                            Triple("Dry Store / Stockroom", "Ambient shelving: coffee, syrups, dry goods", 20),
                            Triple("Chiller / Fridge", "Walk-in chiller and under-counter fridges", 30),
                            Triple("Kitchen", "Kitchen prep and cooking ingredients", 40),
                            Triple("Packaging", "Cups, lids, bags and takeaway packaging", 50)
                        )
                    } else {
                        listOf(
                            Triple("Vitrine / Balcão", "Balcão frontal e geladeira expositora", 10),
                            Triple("Sala de Estoque", "Prateleiras secas: café, xaropes e secos", 20),
                            Triple("Geladeira / Câmara Fria", "Câmara fria e refrigeradores", 30),
                            Triple("Cozinha", "Insumos de preparo e produção", 40),
                            Triple("Embalagens", "Copos, tampas, sacolas e descartáveis", 50)
                        )
                    }
                    val created = dbQuery {
                        val existingNames = EstoqueZonas.selectAll()
                            .where { (EstoqueZonas.lojaId eq caller.lojaUuid) and (EstoqueZonas.ativo eq true) }
                            .map { it[EstoqueZonas.nome].trim().lowercase() }
                            .toSet()
                        var count = 0
                        val now = Instant.now()
                        for ((name, desc, ord) in defaults) {
                            if (name.lowercase() in existingNames) continue
                            EstoqueZonas.insert {
                                it[id] = UUID.randomUUID()
                                it[lojaId] = caller.lojaUuid
                                it[nome] = name
                                it[descricao] = desc
                                it[ordem] = ord
                                it[ativo] = true
                                it[createdAt] = now
                                it[updatedAt] = now
                            }
                            count++
                        }
                        if (count > 0) {
                            recordStockAudit(caller, "insert", "estoque_zonas", null, "Starter zones created ($count)")
                        }
                        count
                    }
                    call.respond(ApiResponse(success = true, data = mapOf("created" to created)))
                } catch (e: Exception) {
                    call.application.log.error("Error seeding starter zones", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<String>(success = false, error = "Failed to create starter zones"))
                }
            }

            // ==================== ZONES ====================
            get("/zonas") {
                val caller = call.requireStockAccess() ?: return@get
                val list = dbQuery {
                    val prodCounts = EstoqueProdutos.selectAll()
                        .where { (EstoqueProdutos.lojaId eq caller.lojaUuid) and (EstoqueProdutos.ativo eq true) }
                        .groupingBy { it[EstoqueProdutos.zonaId] }
                        .eachCount()
                    EstoqueZonas.selectAll()
                        .where { (EstoqueZonas.lojaId eq caller.lojaUuid) and (EstoqueZonas.ativo eq true) }
                        .orderBy(EstoqueZonas.ordem to SortOrder.ASC, EstoqueZonas.nome to SortOrder.ASC)
                        .toList()
                        .filter { caller.canAccessZone(it[EstoqueZonas.id].value) }
                        .map { z ->
                            val zId = z[EstoqueZonas.id].value
                            StockZoneDTO(
                                id = zId.toString(),
                                nome = z[EstoqueZonas.nome],
                                descricao = z[EstoqueZonas.descricao],
                                ordem = z[EstoqueZonas.ordem],
                                ativo = z[EstoqueZonas.ativo],
                                totalProdutos = prodCounts[zId] ?: 0
                            )
                        }
                }
                call.respond(ApiResponse(success = true, data = list))
            }

            post("/zonas") {
                val caller = call.requireStockManager() ?: return@post
                val req = runCatching { call.receive<UpsertStockZoneRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val name = req.nome.trim()
                if (name.isEmpty()) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Zone name is required"))
                }
                val newId = UUID.randomUUID()
                val now = Instant.now()
                dbQuery {
                    EstoqueZonas.insert {
                        it[id] = newId
                        it[lojaId] = caller.lojaUuid
                        it[nome] = name.take(120)
                        it[descricao] = req.descricao?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[ordem] = req.ordem
                        it[ativo] = true
                        it[createdAt] = now
                        it[updatedAt] = now
                    }
                    recordStockAudit(caller, "insert", "estoque_zonas", newId, "Zone created: $name")
                }
                call.respond(
                    HttpStatusCode.Created,
                    ApiResponse(
                        success = true,
                        data = StockZoneDTO(
                            id = newId.toString(),
                            nome = name,
                            descricao = req.descricao?.trim()?.takeIf { s -> s.isNotEmpty() },
                            ordem = req.ordem
                        )
                    )
                )
            }

            put("/zonas/{id}") {
                val caller = call.requireStockManager() ?: return@put
                val zUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid zone ID"))
                val req = runCatching { call.receive<UpsertStockZoneRequest>() }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val name = req.nome.trim()
                if (name.isEmpty()) {
                    return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Zone name is required"))
                }
                val updated = dbQuery {
                    EstoqueZonas.update({ (EstoqueZonas.id eq zUuid) and (EstoqueZonas.lojaId eq caller.lojaUuid) }) {
                        it[nome] = name.take(120)
                        it[descricao] = req.descricao?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[ordem] = req.ordem
                        it[updatedAt] = Instant.now()
                    }.also { count ->
                        if (count > 0) recordStockAudit(caller, "update", "estoque_zonas", zUuid, "Zone updated: $name")
                    }
                }
                if (updated == 0) {
                    return@put call.respond(HttpStatusCode.NotFound, ApiResponse<String>(success = false, error = "Zone not found"))
                }
                call.respond(ApiResponse(success = true, data = mapOf("id" to zUuid.toString())))
            }

            delete("/zonas/{id}") {
                val caller = call.requireStockManager() ?: return@delete
                val zUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid zone ID"))
                val activeProds = dbQuery {
                    EstoqueProdutos.selectAll()
                        .where {
                            (EstoqueProdutos.lojaId eq caller.lojaUuid) and
                                (EstoqueProdutos.zonaId eq zUuid) and
                                (EstoqueProdutos.ativo eq true)
                        }
                        .count()
                }
                if (activeProds > 0) {
                    return@delete call.respond(
                        HttpStatusCode.Conflict,
                        ApiResponse<String>(success = false, error = "Move or remove active products in this zone first.")
                    )
                }
                dbQuery {
                    EstoqueZonas.update({ (EstoqueZonas.id eq zUuid) and (EstoqueZonas.lojaId eq caller.lojaUuid) }) {
                        it[ativo] = false
                        it[updatedAt] = Instant.now()
                    }
                    recordStockAudit(caller, "delete", "estoque_zonas", zUuid, "Zone archived: $zUuid")
                }
                call.respond(ApiResponse(success = true, data = mapOf("id" to zUuid.toString())))
            }

            // ==================== SUPPLIERS ====================
            get("/fornecedores") {
                val caller = call.requireStockAccess() ?: return@get
                val list = dbQuery {
                    EstoqueFornecedores.selectAll()
                        .where { (EstoqueFornecedores.lojaId eq caller.lojaUuid) and (EstoqueFornecedores.ativo eq true) }
                        .orderBy(EstoqueFornecedores.nome to SortOrder.ASC)
                        .map { s ->
                            StockSupplierDTO(
                                id = s[EstoqueFornecedores.id].value.toString(),
                                nome = s[EstoqueFornecedores.nome],
                                email = s[EstoqueFornecedores.email],
                                telefone = s[EstoqueFornecedores.telefone],
                                prazoDias = s[EstoqueFornecedores.prazoDias],
                                observacoes = s[EstoqueFornecedores.observacoes],
                                ativo = s[EstoqueFornecedores.ativo]
                            )
                        }
                }
                call.respond(ApiResponse(success = true, data = list))
            }

            post("/fornecedores") {
                val caller = call.requireStockManager() ?: return@post
                val req = runCatching { call.receive<UpsertStockSupplierRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val name = req.nome.trim()
                if (name.isEmpty()) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Supplier name is required"))
                }
                val newId = UUID.randomUUID()
                val now = Instant.now()
                dbQuery {
                    EstoqueFornecedores.insert {
                        it[id] = newId
                        it[lojaId] = caller.lojaUuid
                        it[nome] = name.take(180)
                        it[email] = req.email?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[telefone] = req.telefone?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[prazoDias] = req.prazoDias.coerceIn(0, 90)
                        it[observacoes] = req.observacoes?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[ativo] = true
                        it[createdAt] = now
                        it[updatedAt] = now
                    }
                    recordStockAudit(caller, "insert", "estoque_fornecedores", newId, "Supplier created: $name")
                }
                call.respond(
                    HttpStatusCode.Created,
                    ApiResponse(
                        success = true,
                        data = StockSupplierDTO(
                            id = newId.toString(),
                            nome = name,
                            email = req.email?.trim()?.takeIf { s -> s.isNotEmpty() },
                            telefone = req.telefone?.trim()?.takeIf { s -> s.isNotEmpty() },
                            prazoDias = req.prazoDias.coerceIn(0, 90),
                            observacoes = req.observacoes?.trim()?.takeIf { s -> s.isNotEmpty() }
                        )
                    )
                )
            }

            put("/fornecedores/{id}") {
                val caller = call.requireStockManager() ?: return@put
                val sUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid supplier ID"))
                val req = runCatching { call.receive<UpsertStockSupplierRequest>() }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val name = req.nome.trim()
                if (name.isEmpty()) {
                    return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Supplier name is required"))
                }
                val updated = dbQuery {
                    EstoqueFornecedores.update({
                        (EstoqueFornecedores.id eq sUuid) and (EstoqueFornecedores.lojaId eq caller.lojaUuid)
                    }) {
                        it[nome] = name.take(180)
                        it[email] = req.email?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[telefone] = req.telefone?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[prazoDias] = req.prazoDias.coerceIn(0, 90)
                        it[observacoes] = req.observacoes?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[updatedAt] = Instant.now()
                    }.also { count ->
                        if (count > 0) recordStockAudit(caller, "update", "estoque_fornecedores", sUuid, "Supplier updated: $name")
                    }
                }
                if (updated == 0) {
                    return@put call.respond(HttpStatusCode.NotFound, ApiResponse<String>(success = false, error = "Supplier not found"))
                }
                call.respond(ApiResponse(success = true, data = mapOf("id" to sUuid.toString())))
            }

            delete("/fornecedores/{id}") {
                val caller = call.requireStockManager() ?: return@delete
                val sUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid supplier ID"))
                dbQuery {
                    EstoqueFornecedores.update({
                        (EstoqueFornecedores.id eq sUuid) and (EstoqueFornecedores.lojaId eq caller.lojaUuid)
                    }) {
                        it[ativo] = false
                        it[updatedAt] = Instant.now()
                    }
                    recordStockAudit(caller, "delete", "estoque_fornecedores", sUuid, "Supplier archived: $sUuid")
                }
                call.respond(ApiResponse(success = true, data = mapOf("id" to sUuid.toString())))
            }

            // ==================== PRODUCTS ====================
            get("/produtos") {
                val caller = call.requireStockAccess() ?: return@get
                val zoneFilter = call.request.queryParameters["zonaId"]
                    ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                val list = dbQuery {
                    val zoneNames = EstoqueZonas.selectAll()
                        .where { EstoqueZonas.lojaId eq caller.lojaUuid }
                        .associate { it[EstoqueZonas.id].value to it[EstoqueZonas.nome] }
                    val supNames = EstoqueFornecedores.selectAll()
                        .where { EstoqueFornecedores.lojaId eq caller.lojaUuid }
                        .associate { it[EstoqueFornecedores.id].value to it[EstoqueFornecedores.nome] }

                    val query = EstoqueProdutos.selectAll().where {
                        var cond = (EstoqueProdutos.lojaId eq caller.lojaUuid) and (EstoqueProdutos.ativo eq true)
                        if (zoneFilter != null) cond = cond and (EstoqueProdutos.zonaId eq zoneFilter)
                        cond
                    }
                    query.orderBy(EstoqueProdutos.codigoTag to SortOrder.ASC)
                        .toList()
                        .filter { caller.canAccessZone(it[EstoqueProdutos.zonaId]) }
                        .map { p ->
                        val zId = p[EstoqueProdutos.zonaId]
                        val sId = p[EstoqueProdutos.fornecedorId]
                        StockProductDTO(
                            id = p[EstoqueProdutos.id].value.toString(),
                            zonaId = zId.toString(),
                            zonaNome = zoneNames[zId],
                            fornecedorId = sId?.toString(),
                            fornecedorNome = sId?.let { supNames[it] },
                            codigoTag = p[EstoqueProdutos.codigoTag],
                            etiquetaManuscrita = p[EstoqueProdutos.etiquetaManuscrita],
                            nome = p[EstoqueProdutos.nome],
                            marca = p[EstoqueProdutos.marca],
                            categoria = p[EstoqueProdutos.categoria],
                            dicasVisuais = p[EstoqueProdutos.dicasVisuais],
                            unidadeContagem = p[EstoqueProdutos.unidadeContagem],
                            unidadePedido = p[EstoqueProdutos.unidadePedido],
                            fatorConversao = p[EstoqueProdutos.fatorConversao].toCleanDouble(3),
                            profundidadePrateleira = p[EstoqueProdutos.profundidadePrateleira],
                            permiteFracaoAberta = p[EstoqueProdutos.permiteFracaoAberta],
                            estoqueMinimo = p[EstoqueProdutos.estoqueMinimo].toCleanDouble(3),
                            estoqueAlvo = p[EstoqueProdutos.estoqueAlvo].toCleanDouble(3),
                            margemSeguranca = p[EstoqueProdutos.margemSeguranca].toCleanDouble(3),
                            arredondarPedido = p[EstoqueProdutos.arredondarPedido],
                            custoUnitario = p[EstoqueProdutos.custoUnitario].toCleanDouble(2),
                            estoqueAtual = p[EstoqueProdutos.estoqueAtual].toCleanDouble(3),
                            ativo = p[EstoqueProdutos.ativo]
                        )
                    }
                }
                call.respond(ApiResponse(success = true, data = list))
            }

            post("/produtos") {
                val caller = call.requireStockManager() ?: return@post
                val req = runCatching { call.receive<UpsertStockProductRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val tag = normalizeCodeTag(req.codigoTag)
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<String>(success = false, error = "Code tag must be 2–12 letters/numbers (e.g. CF01, CP12).")
                    )
                val zUuid = runCatching { UUID.fromString(req.zonaId) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid zone ID"))
                val sUuid = req.fornecedorId?.takeIf { it.isNotBlank() }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                val name = req.nome.trim()
                if (name.isEmpty()) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Product name is required"))
                }
                val category = req.categoria.trim().lowercase().let { if (it in STOCK_CATEGORIES) it else "other" }

                val duplicate = dbQuery {
                    EstoqueProdutos.selectAll()
                        .where {
                            (EstoqueProdutos.lojaId eq caller.lojaUuid) and
                                (EstoqueProdutos.ativo eq true) and
                                (EstoqueProdutos.codigoTag.upperCase() eq tag)
                        }
                        .count() > 0
                }
                if (duplicate) {
                    return@post call.respond(
                        HttpStatusCode.Conflict,
                        ApiResponse<String>(success = false, error = "Code tag '$tag' is already in use.")
                    )
                }

                val zoneExists = dbQuery {
                    EstoqueZonas.selectAll()
                        .where { (EstoqueZonas.id eq zUuid) and (EstoqueZonas.lojaId eq caller.lojaUuid) and (EstoqueZonas.ativo eq true) }
                        .count() > 0
                }
                if (!zoneExists) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Zone not found"))
                }

                val newId = UUID.randomUUID()
                val now = Instant.now()
                dbQuery {
                    EstoqueProdutos.insert {
                        it[id] = newId
                        it[lojaId] = caller.lojaUuid
                        it[zonaId] = zUuid
                        it[fornecedorId] = sUuid
                        it[codigoTag] = tag
                        it[etiquetaManuscrita] = req.etiquetaManuscrita
                        it[nome] = name.take(255)
                        it[marca] = req.marca?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[categoria] = category
                        it[dicasVisuais] = req.dicasVisuais?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[unidadeContagem] = req.unidadeContagem.trim().ifBlank { "unit" }.take(40)
                        it[unidadePedido] = req.unidadePedido.trim().ifBlank { "case" }.take(40)
                        it[fatorConversao] = req.fatorConversao.coerceAtLeast(0.001).toBd(3)
                        it[profundidadePrateleira] = req.profundidadePrateleira.coerceIn(1, 20)
                        it[permiteFracaoAberta] = req.permiteFracaoAberta
                        it[estoqueMinimo] = req.estoqueMinimo.coerceAtLeast(0.0).toBd(3)
                        it[estoqueAlvo] = req.estoqueAlvo.coerceAtLeast(0.0).toBd(3)
                        it[margemSeguranca] = req.margemSeguranca.coerceAtLeast(0.0).toBd(3)
                        it[arredondarPedido] = req.arredondarPedido
                        it[custoUnitario] = req.custoUnitario.coerceAtLeast(0.0).toBd(2)
                        it[estoqueAtual] = (req.estoqueAtual ?: 0.0).coerceAtLeast(0.0).toBd(3)
                        it[ativo] = true
                        it[createdAt] = now
                        it[updatedAt] = now
                    }
                    recordStockAudit(caller, "insert", "estoque_produtos", newId, "Product created: [$tag] $name")
                }
                call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = mapOf("id" to newId.toString())))
            }

            put("/produtos/{id}") {
                val caller = call.requireStockManager() ?: return@put
                val pUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid product ID"))
                val req = runCatching { call.receive<UpsertStockProductRequest>() }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val tag = normalizeCodeTag(req.codigoTag)
                    ?: return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<String>(success = false, error = "Code tag must be 2–12 letters/numbers.")
                    )
                val zUuid = runCatching { UUID.fromString(req.zonaId) }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid zone ID"))
                val sUuid = req.fornecedorId?.takeIf { it.isNotBlank() }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                val category = req.categoria.trim().lowercase().let { if (it in STOCK_CATEGORIES) it else "other" }

                val duplicate = dbQuery {
                    EstoqueProdutos.selectAll()
                        .where {
                            (EstoqueProdutos.lojaId eq caller.lojaUuid) and
                                (EstoqueProdutos.ativo eq true) and
                                (EstoqueProdutos.codigoTag.upperCase() eq tag) and
                                (EstoqueProdutos.id neq pUuid)
                        }
                        .count() > 0
                }
                if (duplicate) {
                    return@put call.respond(
                        HttpStatusCode.Conflict,
                        ApiResponse<String>(success = false, error = "Code tag '$tag' is already in use.")
                    )
                }

                val updated = dbQuery {
                    EstoqueProdutos.update({
                        (EstoqueProdutos.id eq pUuid) and (EstoqueProdutos.lojaId eq caller.lojaUuid)
                    }) {
                        it[zonaId] = zUuid
                        it[fornecedorId] = sUuid
                        it[codigoTag] = tag
                        it[etiquetaManuscrita] = req.etiquetaManuscrita
                        it[nome] = req.nome.trim().take(255)
                        it[marca] = req.marca?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[categoria] = category
                        it[dicasVisuais] = req.dicasVisuais?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[unidadeContagem] = req.unidadeContagem.trim().ifBlank { "unit" }.take(40)
                        it[unidadePedido] = req.unidadePedido.trim().ifBlank { "case" }.take(40)
                        it[fatorConversao] = req.fatorConversao.coerceAtLeast(0.001).toBd(3)
                        it[profundidadePrateleira] = req.profundidadePrateleira.coerceIn(1, 20)
                        it[permiteFracaoAberta] = req.permiteFracaoAberta
                        it[estoqueMinimo] = req.estoqueMinimo.coerceAtLeast(0.0).toBd(3)
                        it[estoqueAlvo] = req.estoqueAlvo.coerceAtLeast(0.0).toBd(3)
                        it[margemSeguranca] = req.margemSeguranca.coerceAtLeast(0.0).toBd(3)
                        it[arredondarPedido] = req.arredondarPedido
                        it[custoUnitario] = req.custoUnitario.coerceAtLeast(0.0).toBd(2)
                        if (req.estoqueAtual != null) {
                            it[estoqueAtual] = req.estoqueAtual.coerceAtLeast(0.0).toBd(3)
                        }
                        it[updatedAt] = Instant.now()
                    }.also { count ->
                        if (count > 0) recordStockAudit(caller, "update", "estoque_produtos", pUuid, "Product updated: [$tag] ${req.nome.trim()}")
                    }
                }
                if (updated == 0) {
                    return@put call.respond(HttpStatusCode.NotFound, ApiResponse<String>(success = false, error = "Product not found"))
                }
                call.respond(ApiResponse(success = true, data = mapOf("id" to pUuid.toString())))
            }

            delete("/produtos/{id}") {
                val caller = call.requireStockManager() ?: return@delete
                val pUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid product ID"))
                dbQuery {
                    EstoqueProdutos.update({
                        (EstoqueProdutos.id eq pUuid) and (EstoqueProdutos.lojaId eq caller.lojaUuid)
                    }) {
                        it[ativo] = false
                        it[updatedAt] = Instant.now()
                    }
                    recordStockAudit(caller, "delete", "estoque_produtos", pUuid, "Product archived: $pUuid")
                }
                call.respond(ApiResponse(success = true, data = mapOf("id" to pUuid.toString())))
            }

            // ==================== TEAM STOCK ACCESS ====================
            get("/equipe") {
                val caller = call.requireStockManager() ?: return@get
                val list = dbQuery {
                    Usuarios.selectAll()
                        .where {
                            (Usuarios.lojaId eq caller.lojaUuid) and
                                (Usuarios.ativo eq true) and
                                (Usuarios.perfil notInList listOf("super_admin", "admin_rede", "cliente_mesa"))
                        }
                        .orderBy(Usuarios.nome to SortOrder.ASC)
                        .map { u ->
                            val role = u[Usuarios.perfil]
                            val always = canManageStock(role)
                            val mods = resolveUserModulesMap(
                                perfil = role,
                                acessoEstoque = u[Usuarios.acessoEstoque],
                                rawJson = u[Usuarios.modulosPermitidos]
                            )
                            val zones = if (always) listOf("*") else parseAllowedZoneIds(u[Usuarios.estoqueZonasPermitidas])
                            StockTeamMemberDTO(
                                id = u[Usuarios.id].value.toString(),
                                nome = u[Usuarios.nome],
                                email = u[Usuarios.email] ?: "",
                                perfil = role,
                                cargoNome = u[Usuarios.cargoNome],
                                acessoEstoque = always || (mods["estoque"] == true),
                                alwaysAllowed = always,
                                estoqueZonasPermitidas = zones
                            )
                        }
                }
                call.respond(ApiResponse(success = true, data = list))
            }

            patch("/equipe/{userId}") {
                val caller = call.requireStockManager() ?: return@patch
                val targetUuid = call.parameters["userId"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid user ID"))
                val req = runCatching { call.receive<ToggleStockTeamRequest>() }.getOrNull()
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val outcome = dbQuery {
                    val target = Usuarios.selectAll()
                        .where { (Usuarios.id eq targetUuid) and (Usuarios.lojaId eq caller.lojaUuid) }
                        .singleOrNull() ?: return@dbQuery HttpStatusCode.NotFound to "User not found"
                    val targetRole = target[Usuarios.perfil]
                    if (caller.perfil == "gerente" && targetRole == "admin") {
                        return@dbQuery HttpStatusCode.Forbidden to "Managers cannot edit Admin permissions"
                    }
                    val effective = if (canManageStock(targetRole)) true else req.acessoEstoque
                    val updatedZonesJson = when {
                        canManageStock(targetRole) -> serializeAllowedZoneIds(listOf("*"))
                        req.estoqueZonasPermitidas != null -> serializeAllowedZoneIds(req.estoqueZonasPermitidas)
                        else -> target[Usuarios.estoqueZonasPermitidas]
                    }
                    val mergedModules = resolveUserModulesMap(
                        perfil = targetRole,
                        acessoEstoque = target[Usuarios.acessoEstoque],
                        rawJson = target[Usuarios.modulosPermitidos]
                    ).toMutableMap()
                    mergedModules["estoque"] = effective

                    Usuarios.update({ (Usuarios.id eq targetUuid) and (Usuarios.lojaId eq caller.lojaUuid) }) {
                        it[acessoEstoque] = effective
                        it[modulosPermitidos] = serializeUserModulesMap(mergedModules)
                        it[estoqueZonasPermitidas] = updatedZonesJson
                        it[updatedAt] = Instant.now()
                    }
                    val zonesList = parseAllowedZoneIds(updatedZonesJson)
                    val zoneSummary = when {
                        "*" in zonesList -> "all zones"
                        zonesList.isEmpty() -> "0 zones"
                        else -> "${zonesList.size} zone(s)"
                    }
                    recordStockAudit(
                        caller,
                        "update",
                        "estoque_equipe",
                        targetUuid,
                        "Stock access ${if (effective) "enabled" else "disabled"} ($zoneSummary) for ${target[Usuarios.nome]}"
                    )
                    HttpStatusCode.OK to "OK"
                }
                if (outcome.first != HttpStatusCode.OK) {
                    return@patch call.respond(outcome.first, ApiResponse<String>(success = false, error = outcome.second))
                }
                UserModuleCache.invalidate(targetUuid)
                call.respond(ApiResponse(success = true, data = mapOf("id" to targetUuid.toString())))
            }

            // ==================== STOCKTAKE SESSIONS ====================
            get("/zonas/{zoneId}/sessao-atual") {
                val caller = call.requireStockOperationalAccess() ?: return@get
                val zUuid = call.parameters["zoneId"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@get call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid zone ID"))
                if (!caller.canAccessZone(zUuid)) {
                    return@get call.respond(HttpStatusCode.Forbidden, ApiResponse<String>(success = false, error = "Zone access is restricted for this user."))
                }
                val detail = dbQuery {
                    val zone = EstoqueZonas.selectAll()
                        .where { (EstoqueZonas.id eq zUuid) and (EstoqueZonas.lojaId eq caller.lojaUuid) and (EstoqueZonas.ativo eq true) }
                        .singleOrNull() ?: return@dbQuery null
                    val draft = EstoqueSessoes.selectAll()
                        .where {
                            (EstoqueSessoes.lojaId eq caller.lojaUuid) and
                                (EstoqueSessoes.zonaId eq zUuid) and
                                (EstoqueSessoes.status eq "draft")
                        }
                        .orderBy(EstoqueSessoes.createdAt to SortOrder.DESC)
                        .limit(1)
                        .singleOrNull()
                    val lastCompleted = EstoqueSessoes.selectAll()
                        .where {
                            (EstoqueSessoes.lojaId eq caller.lojaUuid) and
                                (EstoqueSessoes.zonaId eq zUuid) and
                                (EstoqueSessoes.status eq "completed")
                        }
                        .orderBy(EstoqueSessoes.completedAt to SortOrder.DESC)
                        .limit(1)
                        .singleOrNull()
                    buildSessionDetail(caller.lojaUuid, zUuid, zone[EstoqueZonas.nome], draft, lastCompleted)
                } ?: return@get call.respond(HttpStatusCode.NotFound, ApiResponse<String>(success = false, error = "Zone not found"))
                call.respond(ApiResponse(success = true, data = detail))
            }

            post("/sessoes/manual") {
                val caller = call.requireStockOperationalAccess() ?: return@post
                val req = runCatching { call.receive<StartManualSessionRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val zUuid = runCatching { UUID.fromString(req.zoneId) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid zone ID"))
                if (!caller.canAccessZone(zUuid)) {
                    return@post call.respond(HttpStatusCode.Forbidden, ApiResponse<StockSessionDetailDTO>(success = false, error = "Zone access is restricted for this user."))
                }

                val detail = dbQuery {
                    val zone = EstoqueZonas.selectAll()
                        .where { (EstoqueZonas.id eq zUuid) and (EstoqueZonas.lojaId eq caller.lojaUuid) and (EstoqueZonas.ativo eq true) }
                        .singleOrNull() ?: return@dbQuery null
                    val products = EstoqueProdutos.selectAll()
                        .where {
                            (EstoqueProdutos.lojaId eq caller.lojaUuid) and
                                (EstoqueProdutos.zonaId eq zUuid) and
                                (EstoqueProdutos.ativo eq true)
                        }
                        .orderBy(EstoqueProdutos.codigoTag)
                        .toList()
                    if (products.isEmpty()) return@dbQuery "EMPTY"

                    var sessionRow = EstoqueSessoes.selectAll()
                        .where {
                            (EstoqueSessoes.lojaId eq caller.lojaUuid) and
                                (EstoqueSessoes.zonaId eq zUuid) and
                                (EstoqueSessoes.status eq "draft")
                        }
                        .orderBy(EstoqueSessoes.createdAt to SortOrder.DESC)
                        .limit(1)
                        .singleOrNull()

                    val now = Instant.now()
                    val sessionUuid = if (sessionRow != null) {
                        sessionRow[EstoqueSessoes.id].value
                    } else {
                        val created = UUID.randomUUID()
                        EstoqueSessoes.insert {
                            it[id] = created
                            it[lojaId] = caller.lojaUuid
                            it[zonaId] = zUuid
                            it[contadoPor] = caller.userUuid
                            it[contadoPorNome] = caller.nome
                            it[status] = "draft"
                            it[aiMetaJson] = "{}"
                            it[createdAt] = now
                        }
                        sessionRow = EstoqueSessoes.selectAll().where { EstoqueSessoes.id eq created }.single()
                        created
                    }

                    val existingProdIds = EstoqueItensSessao.selectAll()
                        .where { EstoqueItensSessao.sessaoId eq sessionUuid }
                        .map { it[EstoqueItensSessao.produtoId] }
                        .toSet()

                    for (p in products) {
                        val pId = p[EstoqueProdutos.id].value
                        if (pId in existingProdIds) continue
                        val calc = computeRestock(
                            targetStock = p[EstoqueProdutos.estoqueAlvo].toCleanDouble(3),
                            safetyMargin = p[EstoqueProdutos.margemSeguranca].toCleanDouble(3),
                            minStock = p[EstoqueProdutos.estoqueMinimo].toCleanDouble(3),
                            conversionFactor = p[EstoqueProdutos.fatorConversao].toCleanDouble(3),
                            roundUpOrder = p[EstoqueProdutos.arredondarPedido],
                            unitCost = p[EstoqueProdutos.custoUnitario].toCleanDouble(2),
                            totalCounted = 0.0
                        )
                        EstoqueItensSessao.insert {
                            it[id] = UUID.randomUUID()
                            it[sessaoId] = sessionUuid
                            it[produtoId] = pId
                            it[aiAlertaOclusao] = false
                            it[aiCaixaAberta] = false
                            it[aiMotivosRevisao] = "[]"
                            it[finalFechadas] = BigDecimal.ZERO
                            it[finalFracaoAberta] = BigDecimal.ZERO
                            it[ocultasFundo] = BigDecimal.ZERO
                            it[totalContado] = BigDecimal.ZERO
                            it[revisado] = false
                            it[qtdPedidoSugerida] = calc.orderQty.toBd(3)
                            it[createdAt] = now
                        }
                    }

                    val lastCompleted = EstoqueSessoes.selectAll()
                        .where {
                            (EstoqueSessoes.lojaId eq caller.lojaUuid) and
                                (EstoqueSessoes.zonaId eq zUuid) and
                                (EstoqueSessoes.status eq "completed")
                        }
                        .orderBy(EstoqueSessoes.completedAt to SortOrder.DESC)
                        .limit(1)
                        .singleOrNull()
                    buildSessionDetail(caller.lojaUuid, zUuid, zone[EstoqueZonas.nome], sessionRow, lastCompleted)
                }

                when (detail) {
                    null -> call.respond(HttpStatusCode.NotFound, ApiResponse<StockSessionDetailDTO>(success = false, error = "Zone not found"))
                    "EMPTY" -> call.respond(HttpStatusCode.UnprocessableEntity, ApiResponse<StockSessionDetailDTO>(success = false, error = "This zone has no active products yet."))
                    is StockSessionDetailDTO -> call.respond(ApiResponse(success = true, data = detail))
                }
            }

            // POST /api/estoque/analisar-prateleira - Gemini Vision shelf counting (in-memory, zero photo storage)
            post("/analisar-prateleira") {
                val caller = call.requireStockOperationalAccess() ?: return@post
                val req = runCatching { call.receive<AnalyzeShelfRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<StockSessionDetailDTO>(success = false, error = "Invalid payload"))
                val zUuid = runCatching { UUID.fromString(req.zoneId) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<StockSessionDetailDTO>(success = false, error = "Invalid zone ID"))
                if (!caller.canAccessZone(zUuid)) {
                    return@post call.respond(HttpStatusCode.Forbidden, ApiResponse<StockSessionDetailDTO>(success = false, error = "Zone access is restricted for this user."))
                }
                val requestedSessUuid = req.sessionId?.takeIf { it.isNotBlank() }?.let { runCatching { UUID.fromString(it) }.getOrNull() }

                val (zoneName, products) = dbQuery {
                    val zone = EstoqueZonas.selectAll()
                        .where { (EstoqueZonas.id eq zUuid) and (EstoqueZonas.lojaId eq caller.lojaUuid) and (EstoqueZonas.ativo eq true) }
                        .singleOrNull() ?: return@dbQuery null to emptyList()
                    val prods = EstoqueProdutos.selectAll()
                        .where {
                            (EstoqueProdutos.lojaId eq caller.lojaUuid) and
                                (EstoqueProdutos.zonaId eq zUuid) and
                                (EstoqueProdutos.ativo eq true)
                        }
                        .orderBy(EstoqueProdutos.codigoTag)
                        .toList()
                    zone[EstoqueZonas.nome] to prods
                }
                if (zoneName == null) {
                    return@post call.respond(HttpStatusCode.NotFound, ApiResponse<StockSessionDetailDTO>(success = false, error = "Zone not found"))
                }
                if (products.isEmpty()) {
                    return@post call.respond(HttpStatusCode.UnprocessableEntity, ApiResponse<StockSessionDetailDTO>(success = false, error = "Add active products to this zone before running AI count."))
                }

                val visionPrompts = products.map { p ->
                    VisionProductPrompt(
                        codeTag = p[EstoqueProdutos.codigoTag],
                        name = p[EstoqueProdutos.nome],
                        brand = p[EstoqueProdutos.marca],
                        countUnit = p[EstoqueProdutos.unidadeContagem],
                        defaultShelfDepth = p[EstoqueProdutos.profundidadePrateleira],
                        hasHandwrittenTag = p[EstoqueProdutos.etiquetaManuscrita],
                        allowOpenFraction = p[EstoqueProdutos.permiteFracaoAberta],
                        visualHints = p[EstoqueProdutos.dicasVisuais]
                    )
                }

                val visionResult = try {
                    EstoqueVisionService.analyzeShelf(
                        zoneName = zoneName,
                        products = visionPrompts,
                        photos = req.photos.map { VisionPhotoInput(it.mimeType, it.base64) }
                    )
                } catch (e: VisionServiceException) {
                    return@post call.respond(
                        HttpStatusCode.fromValue(e.statusCode),
                        ApiResponse<StockSessionDetailDTO>(success = false, error = e.message)
                    )
                }

                val reconciled = reconcileShelfReading(
                    result = visionResult.parsed,
                    products = products.map { p ->
                        ReconcileProductInput(
                            id = p[EstoqueProdutos.id].value.toString(),
                            codeTag = p[EstoqueProdutos.codigoTag],
                            hasHandwrittenTag = p[EstoqueProdutos.etiquetaManuscrita],
                            allowOpenFraction = p[EstoqueProdutos.permiteFracaoAberta]
                        )
                    }
                )

                val metaJson = stockJson.encodeToString(
                    StockAiMetaDTO(
                        model = visionResult.model,
                        latencyMs = visionResult.latencyMs,
                        unmatchedTagsSeen = visionResult.parsed.unmatchedTagsSeen,
                        imageQualityIssues = visionResult.parsed.imageQualityIssues
                    )
                )

                val detail = dbQuery {
                    val now = Instant.now()
                    var sessRow = if (requestedSessUuid != null) {
                        EstoqueSessoes.selectAll()
                            .where {
                                (EstoqueSessoes.id eq requestedSessUuid) and
                                    (EstoqueSessoes.lojaId eq caller.lojaUuid) and
                                    (EstoqueSessoes.zonaId eq zUuid) and
                                    (EstoqueSessoes.status eq "draft")
                            }
                            .singleOrNull()
                    } else null

                    val sessUuid = if (sessRow != null) {
                        sessRow[EstoqueSessoes.id].value
                    } else {
                        val existingDraft = EstoqueSessoes.selectAll()
                            .where {
                                (EstoqueSessoes.lojaId eq caller.lojaUuid) and
                                    (EstoqueSessoes.zonaId eq zUuid) and
                                    (EstoqueSessoes.status eq "draft")
                            }
                            .orderBy(EstoqueSessoes.createdAt to SortOrder.DESC)
                            .limit(1)
                            .singleOrNull()
                        if (existingDraft != null) {
                            sessRow = existingDraft
                            existingDraft[EstoqueSessoes.id].value
                        } else {
                            val newId = UUID.randomUUID()
                            EstoqueSessoes.insert {
                                it[id] = newId
                                it[lojaId] = caller.lojaUuid
                                it[zonaId] = zUuid
                                it[contadoPor] = caller.userUuid
                                it[contadoPorNome] = caller.nome
                                it[status] = "draft"
                                it[aiMetaJson] = metaJson
                                it[createdAt] = now
                            }
                            newId
                        }
                    }

                    EstoqueSessoes.update({ EstoqueSessoes.id eq sessUuid }) {
                        it[aiMetaJson] = metaJson
                    }
                    sessRow = EstoqueSessoes.selectAll().where { EstoqueSessoes.id eq sessUuid }.single()

                    val existingByProd = EstoqueItensSessao.selectAll()
                        .where { EstoqueItensSessao.sessaoId eq sessUuid }
                        .associateBy { it[EstoqueItensSessao.produtoId] }

                    for (p in products) {
                        val pId = p[EstoqueProdutos.id].value
                        val existingItem = existingByProd[pId]
                        if (existingItem != null && existingItem[EstoqueItensSessao.revisado]) {
                            continue // Never overwrite a count already confirmed by a human
                        }
                        val reading = reconciled.readings[pId.toString()]
                        val closed = reading?.closedUnits ?: 0.0
                        val openFrac = reading?.openFraction ?: 0.0
                        val total = roundDouble(closed + openFrac, 3)
                        val calc = computeRestock(
                            targetStock = p[EstoqueProdutos.estoqueAlvo].toCleanDouble(3),
                            safetyMargin = p[EstoqueProdutos.margemSeguranca].toCleanDouble(3),
                            minStock = p[EstoqueProdutos.estoqueMinimo].toCleanDouble(3),
                            conversionFactor = p[EstoqueProdutos.fatorConversao].toCleanDouble(3),
                            roundUpOrder = p[EstoqueProdutos.arredondarPedido],
                            unitCost = p[EstoqueProdutos.custoUnitario].toCleanDouble(2),
                            totalCounted = total
                        )
                        val reasonsJson = stockJson.encodeToString(reading?.reasons ?: emptyList())

                        if (existingItem == null) {
                            EstoqueItensSessao.insert {
                                it[id] = UUID.randomUUID()
                                it[sessaoId] = sessUuid
                                it[produtoId] = pId
                                it[aiFechadas] = reading?.closedUnits?.toBd(3)
                                it[aiFracaoAberta] = reading?.openFraction?.toBd(3)
                                it[aiOcultasEstimadas] = reading?.hiddenUnitsEstimate?.toBd(3)
                                it[aiConfianca] = reading?.confidence?.toBd(3)
                                it[aiAlertaOclusao] = reading?.occlusionWarning ?: false
                                it[aiCaixaAberta] = reading?.openBoxDetected ?: false
                                it[aiEvidencia] = reading?.evidence
                                it[aiMotivosRevisao] = reasonsJson
                                it[finalFechadas] = closed.toBd(3)
                                it[finalFracaoAberta] = openFrac.toBd(3)
                                it[ocultasFundo] = BigDecimal.ZERO
                                it[totalContado] = total.toBd(3)
                                it[revisado] = false
                                it[qtdPedidoSugerida] = calc.orderQty.toBd(3)
                                it[createdAt] = now
                            }
                        } else {
                            EstoqueItensSessao.update({ EstoqueItensSessao.id eq existingItem[EstoqueItensSessao.id].value }) {
                                it[aiFechadas] = reading?.closedUnits?.toBd(3)
                                it[aiFracaoAberta] = reading?.openFraction?.toBd(3)
                                it[aiOcultasEstimadas] = reading?.hiddenUnitsEstimate?.toBd(3)
                                it[aiConfianca] = reading?.confidence?.toBd(3)
                                it[aiAlertaOclusao] = reading?.occlusionWarning ?: false
                                it[aiCaixaAberta] = reading?.openBoxDetected ?: false
                                it[aiEvidencia] = reading?.evidence
                                it[aiMotivosRevisao] = reasonsJson
                                it[finalFechadas] = closed.toBd(3)
                                it[finalFracaoAberta] = openFrac.toBd(3)
                                it[ocultasFundo] = BigDecimal.ZERO
                                it[totalContado] = total.toBd(3)
                                it[qtdPedidoSugerida] = calc.orderQty.toBd(3)
                            }
                        }
                    }

                    val lastCompleted = EstoqueSessoes.selectAll()
                        .where {
                            (EstoqueSessoes.lojaId eq caller.lojaUuid) and
                                (EstoqueSessoes.zonaId eq zUuid) and
                                (EstoqueSessoes.status eq "completed")
                        }
                        .orderBy(EstoqueSessoes.completedAt to SortOrder.DESC)
                        .limit(1)
                        .singleOrNull()
                    recordStockAudit(caller, "insert", "estoque_sessoes", sessUuid, "AI vision shelf analysis: $zoneName (${visionResult.model})")
                    buildSessionDetail(caller.lojaUuid, zUuid, zoneName, sessRow, lastCompleted)
                }

                call.respond(ApiResponse(success = true, data = detail))
            }

            // PATCH /api/estoque/sessoes/{sessionId} - Save draft or complete stocktake
            patch("/sessoes/{sessionId}") {
                val caller = call.requireStockOperationalAccess() ?: return@patch
                val sessUuid = call.parameters["sessionId"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid session ID"))
                val req = runCatching { call.receive<PatchSessionRequest>() }.getOrNull()
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))

                val result = dbQuery {
                    val sess = EstoqueSessoes.selectAll()
                        .where { (EstoqueSessoes.id eq sessUuid) and (EstoqueSessoes.lojaId eq caller.lojaUuid) }
                        .singleOrNull() ?: return@dbQuery HttpStatusCode.NotFound to "Session not found"
                    if (!caller.canAccessZone(sess[EstoqueSessoes.zonaId])) {
                        return@dbQuery HttpStatusCode.Forbidden to "Zone access is restricted for this user."
                    }
                    if (sess[EstoqueSessoes.status] == "completed") {
                        return@dbQuery HttpStatusCode.Conflict to "This stocktake is already completed."
                    }

                    val sessionItems = EstoqueItensSessao.selectAll()
                        .where { EstoqueItensSessao.sessaoId eq sessUuid }
                        .associateBy { it[EstoqueItensSessao.id].value }
                    val prodMap = EstoqueProdutos.selectAll()
                        .where { EstoqueProdutos.lojaId eq caller.lojaUuid }
                        .associateBy { it[EstoqueProdutos.id].value }

                    val now = Instant.now()
                    for (patch in req.items) {
                        val itemUuid = runCatching { UUID.fromString(patch.itemId) }.getOrNull() ?: continue
                        val row = sessionItems[itemUuid] ?: continue
                        val pRow = prodMap[row[EstoqueItensSessao.produtoId]] ?: continue
                        val closed = patch.finalFechadas.coerceAtLeast(0.0)
                        val open = if (pRow[EstoqueProdutos.permiteFracaoAberta]) {
                            patch.finalFracaoAberta.coerceIn(0.0, 1.0)
                        } else {
                            0.0
                        }
                        val hidden = patch.ocultasFundo.coerceAtLeast(0.0)
                        val total = roundDouble(closed + open + hidden, 3)
                        val calc = computeRestock(
                            targetStock = pRow[EstoqueProdutos.estoqueAlvo].toCleanDouble(3),
                            safetyMargin = pRow[EstoqueProdutos.margemSeguranca].toCleanDouble(3),
                            minStock = pRow[EstoqueProdutos.estoqueMinimo].toCleanDouble(3),
                            conversionFactor = pRow[EstoqueProdutos.fatorConversao].toCleanDouble(3),
                            roundUpOrder = pRow[EstoqueProdutos.arredondarPedido],
                            unitCost = pRow[EstoqueProdutos.custoUnitario].toCleanDouble(2),
                            totalCounted = total
                        )
                        EstoqueItensSessao.update({ EstoqueItensSessao.id eq itemUuid }) {
                            it[finalFechadas] = closed.toBd(3)
                            it[finalFracaoAberta] = open.toBd(3)
                            it[ocultasFundo] = hidden.toBd(3)
                            it[totalContado] = total.toBd(3)
                            it[revisado] = if (req.complete) true else patch.revisado
                            it[qtdPedidoSugerida] = calc.orderQty.toBd(3)
                        }
                        if (req.complete) {
                            EstoqueProdutos.update({ EstoqueProdutos.id eq pRow[EstoqueProdutos.id].value }) {
                                it[estoqueAtual] = total.toBd(3)
                                it[updatedAt] = now
                            }
                        }
                    }

                    if (req.complete) {
                        EstoqueSessoes.update({ EstoqueSessoes.id eq sessUuid }) {
                            it[status] = "completed"
                            it[completedAt] = now
                        }
                        val zoneNome = EstoqueZonas.selectAll()
                            .where { EstoqueZonas.id eq sess[EstoqueSessoes.zonaId] }
                            .singleOrNull()?.get(EstoqueZonas.nome) ?: "Zone"
                        recordStockAudit(
                            caller,
                            "update",
                            "estoque_sessoes",
                            sessUuid,
                            "Stocktake completed: $zoneNome (${req.items.size} items)"
                        )
                    } else {
                        recordStockAudit(
                            caller,
                            "update",
                            "estoque_sessoes",
                            sessUuid,
                            "Stocktake draft saved (${req.items.size} items)"
                        )
                    }
                    HttpStatusCode.OK to "OK"
                }

                if (result.first != HttpStatusCode.OK) {
                    return@patch call.respond(result.first, ApiResponse<String>(success = false, error = result.second))
                }
                call.respond(ApiResponse(success = true, data = mapOf("sessionId" to sessUuid.toString(), "completed" to req.complete.toString())))
            }

            // ==================== PURCHASE ORDERS ====================
            get("/pedidos-compra") {
                val caller = call.requirePurchasingAccess() ?: return@get
                val list = dbQuery {
                    val suppliers = EstoqueFornecedores.selectAll()
                        .where { EstoqueFornecedores.lojaId eq caller.lojaUuid }
                        .associateBy { it[EstoqueFornecedores.id].value }
                    val products = EstoqueProdutos.selectAll()
                        .where { EstoqueProdutos.lojaId eq caller.lojaUuid }
                        .toList()
                        .filter { caller.canAccessZone(it[EstoqueProdutos.zonaId]) }
                        .associateBy { it[EstoqueProdutos.id].value }
                    val orders = EstoquePedidosCompra.selectAll()
                        .where { EstoquePedidosCompra.lojaId eq caller.lojaUuid }
                        .orderBy(EstoquePedidosCompra.createdAt to SortOrder.DESC)
                        .limit(80)
                        .toList()
                    val orderIds = orders.map { it[EstoquePedidosCompra.id].value }
                    val allLines = if (orderIds.isEmpty()) emptyList() else {
                        EstoquePedidosCompraItens.selectAll()
                            .where { EstoquePedidosCompraItens.pedidoCompraId inList orderIds }
                            .toList()
                    }
                    val linesByPo = allLines.groupBy { it[EstoquePedidosCompraItens.pedidoCompraId] }

                    orders.mapNotNull { po ->
                        val poId = po[EstoquePedidosCompra.id].value
                        val sup = suppliers[po[EstoquePedidosCompra.fornecedorId]]
                        val lines = (linesByPo[poId] ?: emptyList()).mapNotNull { l ->
                            val p = products[l[EstoquePedidosCompraItens.produtoId]] ?: return@mapNotNull null
                            PurchaseOrderLineDTO(
                                id = l[EstoquePedidosCompraItens.id].value.toString(),
                                produtoId = p[EstoqueProdutos.id].value.toString(),
                                codigoTag = p[EstoqueProdutos.codigoTag],
                                nome = p[EstoqueProdutos.nome],
                                unidadePedido = l[EstoquePedidosCompraItens.unidadePedido],
                                unidadeContagem = p[EstoqueProdutos.unidadeContagem],
                                fatorConversao = p[EstoqueProdutos.fatorConversao].toCleanDouble(3),
                                qtdPedida = l[EstoquePedidosCompraItens.qtdPedida].toCleanDouble(3),
                                qtdRecebida = l[EstoquePedidosCompraItens.qtdRecebida].toCleanDouble(3),
                                custoUnitario = l[EstoquePedidosCompraItens.custoUnitario].toCleanDouble(2),
                                totalLinha = l[EstoquePedidosCompraItens.totalLinha].toCleanDouble(2)
                            )
                        }.sortedBy { it.codigoTag }
                        if (!caller.canManage && !caller.unrestrictedZones && lines.isEmpty()) {
                            return@mapNotNull null
                        }

                        PurchaseOrderDTO(
                            id = poId.toString(),
                            fornecedorId = po[EstoquePedidosCompra.fornecedorId].toString(),
                            fornecedorNome = sup?.get(EstoqueFornecedores.nome) ?: "Supplier",
                            fornecedorEmail = sup?.get(EstoqueFornecedores.email),
                            fornecedorTelefone = sup?.get(EstoqueFornecedores.telefone),
                            prazoDias = sup?.get(EstoqueFornecedores.prazoDias) ?: 1,
                            status = po[EstoquePedidosCompra.status],
                            criadoPorNome = po[EstoquePedidosCompra.criadoPorNome],
                            totalEstimado = po[EstoquePedidosCompra.totalEstimado].toCleanDouble(2),
                            observacoes = po[EstoquePedidosCompra.observacoes],
                            createdAt = po[EstoquePedidosCompra.createdAt].toString(),
                            aprovadoEm = po[EstoquePedidosCompra.aprovadoEm]?.toString(),
                            enviadoEm = po[EstoquePedidosCompra.enviadoEm]?.toString(),
                            recebidoEm = po[EstoquePedidosCompra.recebidoEm]?.toString(),
                            itens = lines
                        )
                    }
                }
                call.respond(ApiResponse(success = true, data = list))
            }

            post("/pedidos-compra/gerar") {
                val caller = call.requirePurchasingAccess() ?: return@post
                val reqBody = runCatching { call.receiveNullable<GeneratePoRequest>() }.getOrNull()
                val sourceMode = if (reqBody?.source.equals("current_stock", ignoreCase = true)) {
                    "current_stock"
                } else {
                    "today_sessions"
                }
                val (_, zoneId) = loadStoreRegionAndZone(caller.lojaUuid)
                val today = LocalDate.now(zoneId)
                val startOfDay = today.atStartOfDay(zoneId).toInstant()

                val outcome = dbQuery {
                    val products = EstoqueProdutos.selectAll()
                        .where { (EstoqueProdutos.lojaId eq caller.lojaUuid) and (EstoqueProdutos.ativo eq true) }
                        .toList()
                        .filter { caller.canAccessZone(it[EstoqueProdutos.zonaId]) }
                        .associateBy { it[EstoqueProdutos.id].value }

                    data class PoDraftLine(
                        val prodId: UUID,
                        var qty: Double,
                        val orderUnit: String,
                        val unitCost: Double
                    )

                    val bySupplier = LinkedHashMap<UUID, LinkedHashMap<UUID, PoDraftLine>>()
                    var skippedNoSupplier = 0
                    val sourceSessionIds = mutableListOf<UUID>()

                    if (sourceMode == "current_stock") {
                        for (p in products.values) {
                            val calc = computeRestock(
                                targetStock = p[EstoqueProdutos.estoqueAlvo].toCleanDouble(3),
                                safetyMargin = p[EstoqueProdutos.margemSeguranca].toCleanDouble(3),
                                minStock = p[EstoqueProdutos.estoqueMinimo].toCleanDouble(3),
                                conversionFactor = p[EstoqueProdutos.fatorConversao].toCleanDouble(3),
                                roundUpOrder = p[EstoqueProdutos.arredondarPedido],
                                unitCost = p[EstoqueProdutos.custoUnitario].toCleanDouble(2),
                                totalCounted = p[EstoqueProdutos.estoqueAtual].toCleanDouble(3)
                            )
                            if (calc.orderQty <= 0.0) continue
                            val supId = p[EstoqueProdutos.fornecedorId]
                            if (supId == null) {
                                skippedNoSupplier++
                                continue
                            }
                            val map = bySupplier.getOrPut(supId) { LinkedHashMap() }
                            map[p[EstoqueProdutos.id].value] = PoDraftLine(
                                prodId = p[EstoqueProdutos.id].value,
                                qty = calc.orderQty,
                                orderUnit = p[EstoqueProdutos.unidadePedido],
                                unitCost = p[EstoqueProdutos.custoUnitario].toCleanDouble(2)
                            )
                        }
                    } else {
                        val completedToday = EstoqueSessoes.selectAll()
                            .where {
                                (EstoqueSessoes.lojaId eq caller.lojaUuid) and
                                    (EstoqueSessoes.status eq "completed") and
                                    (EstoqueSessoes.completedAt greaterEq startOfDay)
                            }
                            .orderBy(EstoqueSessoes.completedAt to SortOrder.DESC)
                            .toList()

                        val latestByZone = LinkedHashMap<UUID, UUID>()
                        for (s in completedToday) {
                            val zId = s[EstoqueSessoes.zonaId]
                            if (zId !in latestByZone) latestByZone[zId] = s[EstoqueSessoes.id].value
                        }
                        sourceSessionIds.addAll(latestByZone.values)
                        if (sourceSessionIds.isEmpty()) {
                            return@dbQuery GeneratePoResponseDTO(
                                createdIds = emptyList(),
                                skippedNoSupplier = 0,
                                message = "No completed stocktakes found today."
                            )
                        }

                        val items = EstoqueItensSessao.selectAll()
                            .where { EstoqueItensSessao.sessaoId inList sourceSessionIds }
                            .toList()

                        for (item in items) {
                            val p = products[item[EstoqueItensSessao.produtoId]] ?: continue
                            val calc = computeRestock(
                                targetStock = p[EstoqueProdutos.estoqueAlvo].toCleanDouble(3),
                                safetyMargin = p[EstoqueProdutos.margemSeguranca].toCleanDouble(3),
                                minStock = p[EstoqueProdutos.estoqueMinimo].toCleanDouble(3),
                                conversionFactor = p[EstoqueProdutos.fatorConversao].toCleanDouble(3),
                                roundUpOrder = p[EstoqueProdutos.arredondarPedido],
                                unitCost = p[EstoqueProdutos.custoUnitario].toCleanDouble(2),
                                totalCounted = item[EstoqueItensSessao.totalContado].toCleanDouble(3)
                            )
                            if (calc.orderQty <= 0.0) continue
                            val supId = p[EstoqueProdutos.fornecedorId]
                            if (supId == null) {
                                skippedNoSupplier++
                                continue
                            }
                            val map = bySupplier.getOrPut(supId) { LinkedHashMap() }
                            val prev = map[p[EstoqueProdutos.id].value]
                            if (prev != null) {
                                prev.qty = roundDouble(prev.qty + calc.orderQty, 3)
                            } else {
                                map[p[EstoqueProdutos.id].value] = PoDraftLine(
                                    prodId = p[EstoqueProdutos.id].value,
                                    qty = calc.orderQty,
                                    orderUnit = p[EstoqueProdutos.unidadePedido],
                                    unitCost = p[EstoqueProdutos.custoUnitario].toCleanDouble(2)
                                )
                            }
                        }
                    }

                    if (bySupplier.isEmpty()) {
                        return@dbQuery GeneratePoResponseDTO(
                            createdIds = emptyList(),
                            skippedNoSupplier = skippedNoSupplier,
                            message = if (skippedNoSupplier > 0) {
                                "Items need restock but have no supplier assigned."
                            } else {
                                "All items are at or above target stock."
                            }
                        )
                    }

                    val now = Instant.now()
                    val sessJson = stockJson.encodeToString(sourceSessionIds.map { it.toString() })
                    val createdIds = mutableListOf<String>()

                    for ((supId, lineMap) in bySupplier) {
                        val totalEst = roundDouble(lineMap.values.sumOf { it.qty * it.unitCost }, 2)
                        val poId = UUID.randomUUID()
                        EstoquePedidosCompra.insert {
                            it[id] = poId
                            it[lojaId] = caller.lojaUuid
                            it[fornecedorId] = supId
                            it[status] = "draft"
                            it[criadoPor] = caller.userUuid
                            it[criadoPorNome] = caller.nome
                            it[sessoesOrigemJson] = sessJson
                            it[totalEstimado] = totalEst.toBd(2)
                            it[createdAt] = now
                        }
                        for (line in lineMap.values) {
                            EstoquePedidosCompraItens.insert {
                                it[id] = UUID.randomUUID()
                                it[pedidoCompraId] = poId
                                it[produtoId] = line.prodId
                                it[qtdPedida] = line.qty.toBd(3)
                                it[qtdRecebida] = BigDecimal.ZERO
                                it[unidadePedido] = line.orderUnit
                                it[custoUnitario] = line.unitCost.toBd(2)
                                it[totalLinha] = roundDouble(line.qty * line.unitCost, 2).toBd(2)
                            }
                        }
                        createdIds.add(poId.toString())
                    }

                    recordStockAudit(
                        caller,
                        "insert",
                        "estoque_pedidos_compra",
                        createdIds.firstOrNull()?.let { UUID.fromString(it) },
                        "Generated ${createdIds.size} draft PO(s) ($sourceMode)"
                    )

                    GeneratePoResponseDTO(createdIds = createdIds, skippedNoSupplier = skippedNoSupplier)
                }

                call.respond(ApiResponse(success = true, data = outcome))
            }

            patch("/pedidos-compra/{id}/status") {
                val caller = call.requirePurchasingAccess() ?: return@patch
                if (!caller.canManage) {
                    return@patch call.respond(HttpStatusCode.Forbidden, ApiResponse<String>(success = false, error = "Only Admin or Manager can approve or mark POs as sent."))
                }
                val poUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid PO ID"))
                val req = runCatching { call.receive<UpdatePoStatusRequest>() }.getOrNull()
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val targetStatus = req.status.trim().lowercase()
                if (targetStatus !in setOf("approved", "sent")) {
                    return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Status must be 'approved' or 'sent'."))
                }
                val now = Instant.now()
                val updated = dbQuery {
                    EstoquePedidosCompra.update({
                        (EstoquePedidosCompra.id eq poUuid) and (EstoquePedidosCompra.lojaId eq caller.lojaUuid)
                    }) {
                        it[status] = targetStatus
                        if (targetStatus == "approved") {
                            it[aprovadoPor] = caller.userUuid
                            it[aprovadoEm] = now
                        } else if (targetStatus == "sent") {
                            it[enviadoEm] = now
                        }
                    }.also { count ->
                        if (count > 0) recordStockAudit(caller, "update", "estoque_pedidos_compra", poUuid, "PO marked $targetStatus")
                    }
                }
                if (updated == 0) {
                    return@patch call.respond(HttpStatusCode.NotFound, ApiResponse<String>(success = false, error = "Purchase order not found"))
                }
                call.respond(ApiResponse(success = true, data = mapOf("id" to poUuid.toString(), "status" to targetStatus)))
            }

            delete("/pedidos-compra/{id}") {
                val caller = call.requirePurchasingAccess() ?: return@delete
                if (!caller.canManage) {
                    return@delete call.respond(HttpStatusCode.Forbidden, ApiResponse<String>(success = false, error = "Only Admin or Manager can delete draft POs."))
                }
                val poUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid PO ID"))
                val deleted = dbQuery {
                    EstoquePedidosCompra.deleteWhere {
                        (id eq poUuid) and (lojaId eq caller.lojaUuid) and (status eq "draft")
                    }.also { count ->
                        if (count > 0) recordStockAudit(caller, "delete", "estoque_pedidos_compra", poUuid, "Draft PO deleted")
                    }
                }
                if (deleted == 0) {
                    return@delete call.respond(
                        HttpStatusCode.Conflict,
                        ApiResponse<String>(success = false, error = "Only draft purchase orders can be deleted.")
                    )
                }
                call.respond(ApiResponse(success = true, data = mapOf("id" to poUuid.toString())))
            }

            get("/pedidos-compra/exportar-csv") {
                val caller = call.requirePurchasingAccess() ?: return@get
                val poFilter = call.request.queryParameters["poId"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                val csv = dbQuery {
                    val suppliers = EstoqueFornecedores.selectAll()
                        .where { EstoqueFornecedores.lojaId eq caller.lojaUuid }
                        .associate { it[EstoqueFornecedores.id].value to it[EstoqueFornecedores.nome] }
                    val products = EstoqueProdutos.selectAll()
                        .where { EstoqueProdutos.lojaId eq caller.lojaUuid }
                        .toList()
                        .filter { caller.canAccessZone(it[EstoqueProdutos.zonaId]) }
                        .associateBy { it[EstoqueProdutos.id].value }
                    val orders = EstoquePedidosCompra.selectAll().where {
                        var cond = EstoquePedidosCompra.lojaId eq caller.lojaUuid
                        if (poFilter != null) cond = cond and (EstoquePedidosCompra.id eq poFilter)
                        cond
                    }.orderBy(EstoquePedidosCompra.createdAt to SortOrder.DESC).toList()
                    val orderIds = orders.map { it[EstoquePedidosCompra.id].value }
                    val lines = if (orderIds.isEmpty()) emptyList() else {
                        EstoquePedidosCompraItens.selectAll()
                            .where { EstoquePedidosCompraItens.pedidoCompraId inList orderIds }
                            .toList()
                    }
                    val linesByPo = lines.groupBy { it[EstoquePedidosCompraItens.pedidoCompraId] }

                    buildString {
                        appendLine("PO_ID,Status,Created_At,Supplier,Code_Tag,Product,Qty_Ordered,Qty_Received,Order_Unit,Unit_Cost,Line_Total")
                        for (po in orders) {
                            val poId = po[EstoquePedidosCompra.id].value
                            val supName = suppliers[po[EstoquePedidosCompra.fornecedorId]] ?: ""
                            for (l in linesByPo[poId] ?: emptyList()) {
                                val p = products[l[EstoquePedidosCompraItens.produtoId]] ?: continue
                                appendLine(
                                    listOf(
                                        poId.toString().take(8),
                                        po[EstoquePedidosCompra.status],
                                        po[EstoquePedidosCompra.createdAt].toString(),
                                        supName,
                                        p[EstoqueProdutos.codigoTag],
                                        p[EstoqueProdutos.nome],
                                        l[EstoquePedidosCompraItens.qtdPedida].toCleanDouble(3),
                                        l[EstoquePedidosCompraItens.qtdRecebida].toCleanDouble(3),
                                        l[EstoquePedidosCompraItens.unidadePedido],
                                        l[EstoquePedidosCompraItens.custoUnitario].toCleanDouble(2),
                                        l[EstoquePedidosCompraItens.totalLinha].toCleanDouble(2)
                                    ).joinToString(",") { csvEscape(it) }
                                )
                            }
                        }
                    }
                }
                call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"purchase-orders.csv\"")
                call.respondText(csv, ContentType.Text.CSV.withCharset(Charsets.UTF_8))
            }

            // ==================== GOODS RECEIVING (DELIVERIES) & EXPIRY ====================
            get("/recebimentos") {
                val caller = call.requireStockOperationalAccess() ?: return@get
                val list = dbQuery {
                    val suppliers = EstoqueFornecedores.selectAll()
                        .where { EstoqueFornecedores.lojaId eq caller.lojaUuid }
                        .associate { it[EstoqueFornecedores.id].value to it[EstoqueFornecedores.nome] }
                    val products = EstoqueProdutos.selectAll()
                        .where { EstoqueProdutos.lojaId eq caller.lojaUuid }
                        .toList()
                        .filter { caller.canAccessZone(it[EstoqueProdutos.zonaId]) }
                        .associateBy { it[EstoqueProdutos.id].value }
                    val deliveries = EstoqueRecebimentos.selectAll()
                        .where { EstoqueRecebimentos.lojaId eq caller.lojaUuid }
                        .orderBy(EstoqueRecebimentos.recebidoEm to SortOrder.DESC)
                        .limit(50)
                        .toList()
                    val recIds = deliveries.map { it[EstoqueRecebimentos.id].value }
                    val allLines = if (recIds.isEmpty()) emptyList() else {
                        EstoqueRecebimentosItens.selectAll()
                            .where { EstoqueRecebimentosItens.recebimentoId inList recIds }
                            .toList()
                    }
                    val linesByRec = allLines.groupBy { it[EstoqueRecebimentosItens.recebimentoId] }

                    deliveries.mapNotNull { rec ->
                        val recId = rec[EstoqueRecebimentos.id].value
                        val lines = (linesByRec[recId] ?: emptyList()).mapNotNull { l ->
                            val p = products[l[EstoqueRecebimentosItens.produtoId]] ?: return@mapNotNull null
                            DeliveryLineDTO(
                                id = l[EstoqueRecebimentosItens.id].value.toString(),
                                produtoId = p[EstoqueProdutos.id].value.toString(),
                                codigoTag = p[EstoqueProdutos.codigoTag],
                                nome = p[EstoqueProdutos.nome],
                                qtdRecebidaPedido = l[EstoqueRecebimentosItens.qtdRecebidaPedido].toCleanDouble(3),
                                qtdRecebidaContagem = l[EstoqueRecebimentosItens.qtdRecebidaContagem].toCleanDouble(3),
                                unidadeUsada = l[EstoqueRecebimentosItens.unidadeUsada],
                                unidadePedido = p[EstoqueProdutos.unidadePedido],
                                unidadeContagem = p[EstoqueProdutos.unidadeContagem],
                                dataValidade = l[EstoqueRecebimentosItens.dataValidade]?.toString(),
                                lote = l[EstoqueRecebimentosItens.lote],
                                condicao = l[EstoqueRecebimentosItens.condicao],
                                statusLote = l[EstoqueRecebimentosItens.statusLote],
                                observacoes = l[EstoqueRecebimentosItens.observacoes]
                            )
                        }
                        if (!caller.canManage && !caller.unrestrictedZones && lines.isEmpty()) {
                            return@mapNotNull null
                        }
                        DeliveryDTO(
                            id = recId.toString(),
                            fornecedorId = rec[EstoqueRecebimentos.fornecedorId].toString(),
                            fornecedorNome = suppliers[rec[EstoqueRecebimentos.fornecedorId]] ?: "Supplier",
                            pedidoCompraId = rec[EstoqueRecebimentos.pedidoCompraId]?.toString(),
                            recebidoPorNome = rec[EstoqueRecebimentos.recebidoPorNome],
                            notaEntrega = rec[EstoqueRecebimentos.notaEntrega],
                            temperaturaC = rec[EstoqueRecebimentos.temperaturaC]?.toCleanDouble(2),
                            observacoes = rec[EstoqueRecebimentos.observacoes],
                            recebidoEm = rec[EstoqueRecebimentos.recebidoEm].toString(),
                            itens = lines
                        )
                    }
                }
                call.respond(ApiResponse(success = true, data = list))
            }

            post("/recebimentos/analisar-nota") {
                val caller = call.requireStockOperationalAccess() ?: return@post
                val req = runCatching { call.receive<AnalyzeInvoiceRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<AnalyzeInvoiceResponseDTO>(success = false, error = "Invalid payload"))

                val (supCandidates, prodRows) = dbQuery {
                    val sups = EstoqueFornecedores.selectAll()
                        .where { (EstoqueFornecedores.lojaId eq caller.lojaUuid) and (EstoqueFornecedores.ativo eq true) }
                        .orderBy(EstoqueFornecedores.nome)
                        .map {
                            InvoiceSupplierCandidate(
                                id = it[EstoqueFornecedores.id].value.toString(),
                                name = it[EstoqueFornecedores.nome]
                            )
                        }
                    val prods = EstoqueProdutos.selectAll()
                        .where { (EstoqueProdutos.lojaId eq caller.lojaUuid) and (EstoqueProdutos.ativo eq true) }
                        .orderBy(EstoqueProdutos.codigoTag)
                        .toList()
                        .filter { caller.canAccessZone(it[EstoqueProdutos.zonaId]) }
                    sups to prods
                }

                val prodById = prodRows.associateBy { it[EstoqueProdutos.id].value.toString() }
                val prodCandidates = prodRows.map { p ->
                    InvoiceProductCandidate(
                        id = p[EstoqueProdutos.id].value.toString(),
                        codeTag = p[EstoqueProdutos.codigoTag],
                        name = p[EstoqueProdutos.nome],
                        brand = p[EstoqueProdutos.marca],
                        orderUnit = p[EstoqueProdutos.unidadePedido],
                        countUnit = p[EstoqueProdutos.unidadeContagem]
                    )
                }

                val visionResult = try {
                    EstoqueVisionService.analyzeInvoice(
                        suppliers = supCandidates,
                        products = prodCandidates,
                        photos = req.photos.map { VisionPhotoInput(it.mimeType, it.base64) },
                        includePrices = caller.canPurchase
                    )
                } catch (e: VisionServiceException) {
                    return@post call.respond(
                        HttpStatusCode.fromValue(e.statusCode),
                        ApiResponse<AnalyzeInvoiceResponseDTO>(success = false, error = e.message)
                    )
                }

                val matchedDto = visionResult.parsed.matchedLines.mapNotNull { m ->
                    val row = prodById[m.produtoId] ?: return@mapNotNull null
                    val currentCost = row[EstoqueProdutos.custoUnitario].toCleanDouble(2)
                    AnalyzeInvoiceMatchedLineDTO(
                        produtoId = m.produtoId,
                        codigoTag = row[EstoqueProdutos.codigoTag],
                        nome = row[EstoqueProdutos.nome],
                        rawDescription = m.rawDescription,
                        quantidade = m.quantity,
                        modoUnidade = m.unitMode,
                        unidadePedido = row[EstoqueProdutos.unidadePedido],
                        unidadeContagem = row[EstoqueProdutos.unidadeContagem],
                        dataValidade = m.expiryDate,
                        lote = m.batchLot,
                        condicao = m.condition,
                        custoAtual = if (caller.canPurchase) currentCost else null,
                        precoNota = if (caller.canPurchase) m.unitPrice else null,
                        confidence = m.confidence
                    )
                }

                val unmatchedDto = visionResult.parsed.unmatchedLines.map { u ->
                    AnalyzeInvoiceUnmatchedLineDTO(
                        rawDescription = u.rawDescription,
                        quantidade = u.quantity,
                        unitLabel = u.unitLabel,
                        dataValidade = u.expiryDate,
                        lote = u.batchLot,
                        precoNota = if (caller.canPurchase) u.unitPrice else null,
                        confidence = u.confidence
                    )
                }

                call.respond(
                    ApiResponse(
                        success = true,
                        data = AnalyzeInvoiceResponseDTO(
                            model = visionResult.model,
                            latencyMs = visionResult.latencyMs,
                            canPurchase = caller.canPurchase,
                            matchedSupplierId = visionResult.parsed.matchedSupplierId,
                            supplierNameRaw = visionResult.parsed.supplierNameRaw,
                            deliveryNoteNumber = visionResult.parsed.deliveryNoteNumber,
                            deliveryDate = visionResult.parsed.deliveryDate,
                            temperatureC = visionResult.parsed.temperatureC,
                            matchedLines = matchedDto,
                            unmatchedLines = unmatchedDto,
                            warnings = visionResult.parsed.warnings
                        )
                    )
                )
            }

            post("/recebimentos") {
                val caller = call.requireStockOperationalAccess() ?: return@post
                val req = runCatching { call.receive<CreateDeliveryRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val supUuid = runCatching { UUID.fromString(req.fornecedorId) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid supplier ID"))
                val poUuid = req.pedidoCompraId?.takeIf { it.isNotBlank() }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                val validItems = req.itens.filter { it.quantidade > 0.0 }
                if (validItems.isEmpty()) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Add at least one delivered product with quantity > 0."))
                }

                val outcome = dbQuery {
                    val supExists = EstoqueFornecedores.selectAll()
                        .where { (EstoqueFornecedores.id eq supUuid) and (EstoqueFornecedores.lojaId eq caller.lojaUuid) }
                        .count() > 0
                    if (!supExists) return@dbQuery HttpStatusCode.NotFound to "Supplier not found"

                    val prodMap = EstoqueProdutos.selectAll()
                        .where { EstoqueProdutos.lojaId eq caller.lojaUuid }
                        .associateBy { it[EstoqueProdutos.id].value }

                    for (item in validItems) {
                        val pUuid = runCatching { UUID.fromString(item.produtoId) }.getOrNull() ?: continue
                        val pRow = prodMap[pUuid] ?: continue
                        if (!caller.canAccessZone(pRow[EstoqueProdutos.zonaId])) {
                            return@dbQuery HttpStatusCode.Forbidden to "Zone access is restricted for product ${pRow[EstoqueProdutos.nome]}"
                        }
                    }

                    val now = Instant.now()
                    val recId = UUID.randomUUID()
                    EstoqueRecebimentos.insert {
                        it[id] = recId
                        it[lojaId] = caller.lojaUuid
                        it[fornecedorId] = supUuid
                        it[pedidoCompraId] = poUuid
                        it[recebidoPor] = caller.userUuid
                        it[recebidoPorNome] = caller.nome
                        it[notaEntrega] = req.notaEntrega?.trim()?.takeIf { s -> s.isNotEmpty() }?.take(120)
                        it[temperaturaC] = req.temperaturaC?.toBd(2)
                        it[observacoes] = req.observacoes?.trim()?.takeIf { s -> s.isNotEmpty() }
                        it[recebidoEm] = now
                        it[createdAt] = now
                    }

                    val poLineMap = if (poUuid != null) {
                        EstoquePedidosCompraItens.selectAll()
                            .where { EstoquePedidosCompraItens.pedidoCompraId eq poUuid }
                            .associateBy { it[EstoquePedidosCompraItens.produtoId] }
                    } else emptyMap()

                    for (item in validItems) {
                        val pUuid = runCatching { UUID.fromString(item.produtoId) }.getOrNull() ?: continue
                        val pRow = prodMap[pUuid] ?: continue
                        val factor = pRow[EstoqueProdutos.fatorConversao].toCleanDouble(3).let { if (it > 0.0) it else 1.0 }
                        val mode = if (item.modoUnidade.equals("count", ignoreCase = true)) "count" else "order"
                        val qtyOrder = if (mode == "order") item.quantidade else roundDouble(item.quantidade / factor, 3)
                        val qtyCount = if (mode == "order") roundDouble(item.quantidade * factor, 3) else item.quantidade
                        val cond = item.condicao.trim().lowercase().let { if (it in STOCK_DELIVERY_CONDITIONS) it else "ok" }
                        val expiry = item.dataValidade?.trim()?.takeIf { it.isNotEmpty() }
                            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

                        EstoqueRecebimentosItens.insert {
                            it[id] = UUID.randomUUID()
                            it[recebimentoId] = recId
                            it[lojaId] = caller.lojaUuid
                            it[produtoId] = pUuid
                            it[qtdRecebidaPedido] = qtyOrder.toBd(3)
                            it[qtdRecebidaContagem] = qtyCount.toBd(3)
                            it[unidadeUsada] = mode
                            it[dataValidade] = expiry
                            it[lote] = item.lote?.trim()?.takeIf { s -> s.isNotEmpty() }?.take(80)
                            it[condicao] = cond
                            it[statusLote] = if (cond == "rejected") "discarded" else "active"
                            it[observacoes] = item.observacoes?.trim()?.takeIf { s -> s.isNotEmpty() }
                            it[createdAt] = now
                        }

                        if (cond != "rejected") {
                            val newStock = roundDouble(pRow[EstoqueProdutos.estoqueAtual].toCleanDouble(3) + qtyCount, 3)
                            val updatedCost = if (
                                caller.canPurchase &&
                                item.atualizarCusto &&
                                item.novoCustoUnitario != null &&
                                item.novoCustoUnitario > 0.0
                            ) {
                                roundDouble(item.novoCustoUnitario, 2).toBd(2)
                            } else null
                            EstoqueProdutos.update({ EstoqueProdutos.id eq pUuid }) {
                                it[estoqueAtual] = newStock.toBd(3)
                                if (updatedCost != null) {
                                    it[custoUnitario] = updatedCost
                                }
                                it[updatedAt] = now
                            }
                            if (poUuid != null && pUuid in poLineMap) {
                                val line = poLineMap[pUuid]!!
                                val updatedReceived = roundDouble(line[EstoquePedidosCompraItens.qtdRecebida].toCleanDouble(3) + qtyOrder, 3)
                                EstoquePedidosCompraItens.update({ EstoquePedidosCompraItens.id eq line[EstoquePedidosCompraItens.id].value }) {
                                    it[qtdRecebida] = updatedReceived.toBd(3)
                                }
                            }
                        }
                    }

                    if (poUuid != null) {
                        val updatedLines = EstoquePedidosCompraItens.selectAll()
                            .where { EstoquePedidosCompraItens.pedidoCompraId eq poUuid }
                            .toList()
                        val allFulfilled = updatedLines.isNotEmpty() && updatedLines.all {
                            it[EstoquePedidosCompraItens.qtdRecebida] >= it[EstoquePedidosCompraItens.qtdPedida]
                        }
                        val nextStatus = if (allFulfilled) "received" else "partially_received"
                        EstoquePedidosCompra.update({
                            (EstoquePedidosCompra.id eq poUuid) and (EstoquePedidosCompra.lojaId eq caller.lojaUuid)
                        }) {
                            it[status] = nextStatus
                            if (allFulfilled) it[recebidoEm] = now
                        }
                    }

                    recordStockAudit(
                        caller,
                        "insert",
                        "estoque_recebimentos",
                        recId,
                        "Delivery recorded (${validItems.size} item(s))" + (req.notaEntrega?.takeIf { it.isNotBlank() }?.let { " #$it" } ?: "")
                    )
                    HttpStatusCode.Created to recId.toString()
                }

                if (outcome.first != HttpStatusCode.Created) {
                    return@post call.respond(outcome.first, ApiResponse<String>(success = false, error = outcome.second))
                }
                call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = mapOf("id" to outcome.second)))
            }

            get("/validades") {
                val caller = call.requireStockOperationalAccess() ?: return@get
                val (_, zoneId) = loadStoreRegionAndZone(caller.lojaUuid)
                val today = LocalDate.now(zoneId)

                val list = dbQuery {
                    val products = EstoqueProdutos.selectAll()
                        .where { EstoqueProdutos.lojaId eq caller.lojaUuid }
                        .toList()
                        .filter { caller.canAccessZone(it[EstoqueProdutos.zonaId]) }
                        .associateBy { it[EstoqueProdutos.id].value }
                    val zoneNames = EstoqueZonas.selectAll()
                        .where { EstoqueZonas.lojaId eq caller.lojaUuid }
                        .associate { it[EstoqueZonas.id].value to it[EstoqueZonas.nome] }
                    val recs = EstoqueRecebimentos.selectAll()
                        .where { EstoqueRecebimentos.lojaId eq caller.lojaUuid }
                        .associateBy { it[EstoqueRecebimentos.id].value }
                    val suppliers = EstoqueFornecedores.selectAll()
                        .where { EstoqueFornecedores.lojaId eq caller.lojaUuid }
                        .associate { it[EstoqueFornecedores.id].value to it[EstoqueFornecedores.nome] }

                    EstoqueRecebimentosItens.selectAll()
                        .where {
                            (EstoqueRecebimentosItens.lojaId eq caller.lojaUuid) and
                                (EstoqueRecebimentosItens.statusLote eq "active") and
                                EstoqueRecebimentosItens.dataValidade.isNotNull()
                        }
                        .orderBy(EstoqueRecebimentosItens.dataValidade to SortOrder.ASC)
                        .mapNotNull { row ->
                            val expiry = row[EstoqueRecebimentosItens.dataValidade] ?: return@mapNotNull null
                            val p = products[row[EstoqueRecebimentosItens.produtoId]] ?: return@mapNotNull null
                            val rec = recs[row[EstoqueRecebimentosItens.recebimentoId]]
                            val supName = rec?.get(EstoqueRecebimentos.fornecedorId)?.let { suppliers[it] } ?: "Supplier"
                            val days = ChronoUnit.DAYS.between(today, expiry)
                            ExpiryBatchDTO(
                                id = row[EstoqueRecebimentosItens.id].value.toString(),
                                recebimentoId = row[EstoqueRecebimentosItens.recebimentoId].toString(),
                                fornecedorNome = supName,
                                produtoId = p[EstoqueProdutos.id].value.toString(),
                                codigoTag = p[EstoqueProdutos.codigoTag],
                                nome = p[EstoqueProdutos.nome],
                                zonaNome = zoneNames[p[EstoqueProdutos.zonaId]],
                                qtdRecebidaContagem = row[EstoqueRecebimentosItens.qtdRecebidaContagem].toCleanDouble(3),
                                unidadeContagem = p[EstoqueProdutos.unidadeContagem],
                                dataValidade = expiry.toString(),
                                daysRemaining = days,
                                expiryStatus = classifyExpiry(expiry, today),
                                lote = row[EstoqueRecebimentosItens.lote],
                                condicao = row[EstoqueRecebimentosItens.condicao],
                                statusLote = row[EstoqueRecebimentosItens.statusLote]
                            )
                        }
                }
                call.respond(ApiResponse(success = true, data = list))
            }

            patch("/validades/{itemId}") {
                val caller = call.requireStockOperationalAccess() ?: return@patch
                val itemUuid = call.parameters["itemId"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid batch ID"))
                val req = runCatching { call.receive<UpdateBatchStatusRequest>() }.getOrNull()
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid payload"))
                val nextStatus = req.statusLote.trim().lowercase()
                if (nextStatus !in STOCK_BATCH_STATUSES) {
                    return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid batch status"))
                }
                val outcome = dbQuery {
                    val batchRow = EstoqueRecebimentosItens.selectAll()
                        .where { (EstoqueRecebimentosItens.id eq itemUuid) and (EstoqueRecebimentosItens.lojaId eq caller.lojaUuid) }
                        .singleOrNull() ?: return@dbQuery HttpStatusCode.NotFound to "Batch not found"
                    val prodRow = EstoqueProdutos.selectAll()
                        .where { (EstoqueProdutos.id eq batchRow[EstoqueRecebimentosItens.produtoId]) and (EstoqueProdutos.lojaId eq caller.lojaUuid) }
                        .singleOrNull()
                    if (prodRow != null && !caller.canAccessZone(prodRow[EstoqueProdutos.zonaId])) {
                        return@dbQuery HttpStatusCode.Forbidden to "Zone access is restricted for this user."
                    }
                    EstoqueRecebimentosItens.update({
                        (EstoqueRecebimentosItens.id eq itemUuid) and (EstoqueRecebimentosItens.lojaId eq caller.lojaUuid)
                    }) {
                        it[statusLote] = nextStatus
                    }.also { count ->
                        if (count > 0) {
                            recordStockAudit(
                                caller,
                                if (nextStatus == "discarded") "alerta" else "update",
                                "estoque_recebimentos_itens",
                                itemUuid,
                                "Expiry batch marked $nextStatus"
                            )
                        }
                    }
                    HttpStatusCode.OK to "OK"
                }
                if (outcome.first != HttpStatusCode.OK) {
                    return@patch call.respond(outcome.first, ApiResponse<String>(success = false, error = outcome.second))
                }
                call.respond(ApiResponse(success = true, data = mapOf("id" to itemUuid.toString(), "statusLote" to nextStatus)))
            }
        }
    }
}

