package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.HospitalityClientes
import com.menupro.server.database.tables.HospitalityConfiguracoes
import com.menupro.server.database.tables.HospitalityEventoItens
import com.menupro.server.database.tables.HospitalityEventos
import com.menupro.server.database.tables.HospitalityMensagens
import com.menupro.server.database.tables.HospitalityPacotes
import com.menupro.server.database.tables.Lojas
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.StoreModuleCache
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.resolveUserModulesMap
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.http.content.staticResources
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.SecureRandom
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID

private val hospJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val hospRandom = SecureRandom()

private val VALID_EVENT_STATUSES = setOf(
    "quote_requested",
    "quote_sent",
    "confirmed",
    "preparing",
    "serving",
    "completed",
    "cancelled"
)

private val VALID_PAYMENT_STATUSES = setOf("unbilled", "invoiced", "paid")
private val VALID_PAYMENT_METHODS = setOf("b2b_invoice", "card", "bank_transfer", "cash")
private val HH_MM_REGEX = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

// ======================== PURE DOMAIN HELPERS ========================

internal fun normalizeHospitalitySlug(raw: String): String {
    val ascii = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
        .replace("\\p{Mn}+".toRegex(), "")
        .lowercase()
        .replace("[^a-z0-9]+".toRegex(), "-")
        .trim('-')
        .take(80)
    return ascii.ifBlank { "hospitality" }
}

internal fun isValidHhMm(value: String?): Boolean =
    !value.isNullOrBlank() && HH_MM_REGEX.matches(value.trim())

internal fun validateLeadTime(
    eventDate: LocalDate,
    startTime: String,
    zoneId: ZoneId,
    minLeadHours: Int,
    nowInstant: Instant = Instant.now()
): Boolean {
    if (!isValidHhMm(startTime)) return false
    val localTime = LocalTime.parse(startTime.trim())
    val eventInstant = LocalDateTime.of(eventDate, localTime).atZone(zoneId).toInstant()
    val requiredHours = minLeadHours.coerceAtLeast(0).toLong()
    val earliestAllowed = nowInstant.plus(requiredHours, ChronoUnit.HOURS)
    return !eventInstant.isBefore(earliestAllowed)
}

data class HospitalityCalcItem(
    val quantidade: Int,
    val precoUnitario: Double
)

data class HospitalityTotals(
    val subtotal: Double,
    val totalFinal: Double
)

internal fun computeHospitalityTotals(
    items: List<HospitalityCalcItem>,
    ajusteValor: Double,
    taxaEntregaMontagem: Double
): HospitalityTotals {
    val subtotal = items.sumOf { item ->
        item.quantidade.coerceAtLeast(0) * item.precoUnitario.coerceAtLeast(0.0)
    }
    val roundedSub = BigDecimal.valueOf(subtotal).setScale(2, RoundingMode.HALF_UP).toDouble()
    val total = (roundedSub + ajusteValor + taxaEntregaMontagem.coerceAtLeast(0.0)).coerceAtLeast(0.0)
    val roundedTotal = BigDecimal.valueOf(total).setScale(2, RoundingMode.HALF_UP).toDouble()
    return HospitalityTotals(subtotal = roundedSub, totalFinal = roundedTotal)
}

internal fun canTransitionHospitalityStatus(
    current: String,
    target: String,
    isManager: Boolean
): Boolean {
    if (current == target) return true
    if (target !in VALID_EVENT_STATUSES) return false
    return when {
        current == "quote_requested" && target in setOf("quote_sent", "confirmed", "cancelled") -> isManager
        current == "quote_sent" && target in setOf("confirmed", "cancelled") -> isManager
        current == "confirmed" && target == "preparing" -> true
        current == "confirmed" && target in setOf("serving", "completed", "cancelled") -> isManager
        current == "preparing" && target == "serving" -> true
        current == "preparing" && target in setOf("completed", "cancelled") -> isManager
        current == "serving" && target == "completed" -> true
        current == "serving" && target == "cancelled" -> isManager
        current == "cancelled" && target == "confirmed" -> isManager
        else -> false
    }
}

internal fun normalizeStringList(items: List<String>, maxItems: Int = 30, maxLen: Int = 120): List<String> =
    items.mapNotNull { it.trim().take(maxLen).takeIf(String::isNotBlank) }
        .distinctBy { it.lowercase() }
        .take(maxItems)

private fun decodeListJson(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { hospJson.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
}

private fun encodeListJson(items: List<String>): String =
    hospJson.encodeToString(items)

private fun generateTrackingToken(): String {
    val bytes = ByteArray(24)
    hospRandom.nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

private fun generateBookingCode(): String {
    val num = 1000 + hospRandom.nextInt(9000)
    val suffix = ('A'..'Z').random()
    return "HSP-$num$suffix"
}

// ======================== DTOs ========================

@Serializable
data class HospitalityConfigDTO(
    val lojaId: String,
    val slug: String,
    val publicPath: String,
    val antecedenciaMinimaHoras: Int = 24,
    val tituloPortal: String? = null,
    val descricaoPortal: String? = null,
    val itensDevolucaoPadrao: List<String> = emptyList(),
    val ativo: Boolean = true
)

@Serializable
data class UpdateHospitalityConfigRequest(
    val slug: String? = null,
    val antecedenciaMinimaHoras: Int = 24,
    val tituloPortal: String? = null,
    val descricaoPortal: String? = null,
    val itensDevolucaoPadrao: List<String> = emptyList(),
    val ativo: Boolean = true
)

@Serializable
data class HospitalityClientDTO(
    val id: String,
    val organizacaoNome: String,
    val contatoNome: String,
    val contatoEmail: String,
    val contatoTelefone: String? = null,
    val costCentrePadrao: String? = null,
    val notas: String? = null,
    val eventosCount: Int = 0
)

@Serializable
data class UpsertHospitalityClientRequest(
    val organizacaoNome: String,
    val contatoNome: String,
    val contatoEmail: String,
    val contatoTelefone: String? = null,
    val costCentrePadrao: String? = null,
    val notas: String? = null
)

@Serializable
data class HospitalityPackageDTO(
    val id: String,
    val tipo: String = "package", // package | extra
    val nome: String,
    val descricao: String? = null,
    val categoria: String = "Catering",
    val preco: Double = 0.0,
    val minimoPessoas: Int = 5,
    val duracaoPadraoMin: Int = 120,
    val itensInclusos: List<String> = emptyList(),
    val equipamentosRetorno: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val envolveCozinha: Boolean = false,
    val ativo: Boolean = true,
    val ordem: Int = 0
)

@Serializable
data class UpsertHospitalityPackageRequest(
    val tipo: String = "package",
    val nome: String,
    val descricao: String? = null,
    val categoria: String = "Catering",
    val preco: Double = 0.0,
    val minimoPessoas: Int = 5,
    val duracaoPadraoMin: Int = 120,
    val itensInclusos: List<String> = emptyList(),
    val equipamentosRetorno: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val envolveCozinha: Boolean = false,
    val ativo: Boolean = true,
    val ordem: Int = 0
)

@Serializable
data class HospitalityEventItemDTO(
    val id: String? = null,
    val pacoteId: String? = null,
    val tipo: String = "package", // package | extra | custom
    val nome: String,
    val quantidade: Int = 1,
    val precoUnitario: Double = 0.0,
    val subtotal: Double = 0.0,
    val observacao: String? = null
)

@Serializable
data class HospitalityMessageDTO(
    val id: String,
    val canal: String,
    val autorTipo: String,
    val autorNome: String,
    val mensagem: String,
    val createdAt: String
)

@Serializable
data class HospitalityEventDTO(
    val id: String,
    val lojaId: String,
    val codigo: String,
    val tokenAcompanhamento: String,
    val trackPath: String,
    val clienteB2bId: String? = null,
    val organizacaoNome: String,
    val contatoNome: String,
    val contatoEmail: String,
    val contatoTelefone: String? = null,
    val costCentrePo: String? = null,
    val tituloEvento: String,
    val dataEvento: String,
    val horaInicio: String,
    val horaFim: String? = null,
    val horaRecolhimento: String? = null,
    val localSala: String,
    val quantidadePessoas: Int,
    val pacoteId: String? = null,
    val pacoteNome: String? = null,
    val sobMedida: Boolean = false,
    val status: String,
    val subtotal: Double = 0.0,
    val ajusteValor: Double = 0.0,
    val taxaEntregaMontagem: Double = 0.0,
    val totalFinal: Double = 0.0,
    val pagamentoStatus: String = "unbilled",
    val pagamentoMetodo: String = "b2b_invoice",
    val faturaReferencia: String? = null,
    val envolveCozinha: Boolean = false,
    val alergenosEvento: List<String> = emptyList(),
    val restricoesDieteticas: List<String> = emptyList(),
    val observacoesCliente: String? = null,
    val respostaGerente: String? = null,
    val notasCozinhaChef: String? = null,
    val equipamentosRetorno: List<String> = emptyList(),
    val equipamentosRecolhidos: Boolean = false,
    val criadoPorCliente: Boolean = true,
    val responsavelId: String? = null,
    val responsavelNome: String? = null,
    val createdAt: String,
    val itens: List<HospitalityEventItemDTO> = emptyList(),
    val mensagens: List<HospitalityMessageDTO> = emptyList()
)

@Serializable
data class HospitalitySummaryDTO(
    val pendingQuotes: Int = 0,
    val quotesSent: Int = 0,
    val todayEvents: Int = 0,
    val upcomingEvents: Int = 0,
    val awaitingCollection: Int = 0,
    val unbilledTotal: Double = 0.0
)

@Serializable
data class HospitalityDashboardDTO(
    val storeName: String,
    val currency: String,
    val currencySymbol: String,
    val language: String,
    val isManager: Boolean,
    val summary: HospitalitySummaryDTO,
    val config: HospitalityConfigDTO,
    val packages: List<HospitalityPackageDTO>,
    val clients: List<HospitalityClientDTO>,
    val events: List<HospitalityEventDTO>,
    val validAllergens: List<String> = UK_14_ALLERGENS
)

@Serializable
data class PublicHospitalityStoreDTO(
    val lojaId: String,
    val slug: String,
    val storeName: String,
    val logoUrl: String = "",
    val accentColor: String = "#EA580C",
    val country: String = "UK",
    val language: String = "en-GB",
    val currency: String = "GBP",
    val currencySymbol: String = "£",
    val timezone: String = "Europe/London",
    val antecedenciaMinimaHoras: Int = 24,
    val tituloPortal: String? = null,
    val descricaoPortal: String? = null,
    val packages: List<HospitalityPackageDTO> = emptyList(),
    val extras: List<HospitalityPackageDTO> = emptyList(),
    val validAllergens: List<String> = UK_14_ALLERGENS
)

@Serializable
data class PublicRequestExtraItem(
    val pacoteId: String,
    val quantidade: Int = 1
)

@Serializable
data class PublicHospitalityRequestPayload(
    val organizacaoNome: String,
    val contatoNome: String,
    val contatoEmail: String,
    val contatoTelefone: String? = null,
    val costCentrePo: String? = null,
    val tituloEvento: String,
    val dataEvento: String, // YYYY-MM-DD
    val horaInicio: String, // HH:mm
    val horaFim: String? = null,
    val horaRecolhimento: String? = null,
    val localSala: String,
    val quantidadePessoas: Int,
    val pacoteId: String? = null,
    val sobMedida: Boolean = false,
    val extras: List<PublicRequestExtraItem> = emptyList(),
    val alergenosEvento: List<String> = emptyList(),
    val restricoesDieteticas: List<String> = emptyList(),
    val observacoesCliente: String? = null
)

@Serializable
data class PublicTrackHospitalityDTO(
    val storeName: String,
    val logoUrl: String = "",
    val accentColor: String = "#EA580C",
    val language: String = "en-GB",
    val currency: String = "GBP",
    val currencySymbol: String = "£",
    val event: HospitalityEventDTO
)

@Serializable
data class HospitalityMessageInput(
    val mensagem: String,
    val canal: String = "internal_prep"
)

@Serializable
data class CreateInternalHospitalityEventRequest(
    val organizacaoNome: String,
    val contatoNome: String,
    val contatoEmail: String,
    val contatoTelefone: String? = null,
    val costCentrePo: String? = null,
    val clienteB2bId: String? = null,
    val tituloEvento: String,
    val dataEvento: String,
    val horaInicio: String,
    val horaFim: String? = null,
    val horaRecolhimento: String? = null,
    val localSala: String,
    val quantidadePessoas: Int = 10,
    val pacoteId: String? = null,
    val sobMedida: Boolean = false,
    val status: String = "confirmed",
    val envolveCozinha: Boolean = false,
    val extras: List<PublicRequestExtraItem> = emptyList(),
    val customItems: List<HospitalityEventItemDTO> = emptyList(),
    val ajusteValor: Double = 0.0,
    val taxaEntregaMontagem: Double = 0.0,
    val alergenosEvento: List<String> = emptyList(),
    val restricoesDieteticas: List<String> = emptyList(),
    val equipamentosRetorno: List<String> = emptyList(),
    val observacoesCliente: String? = null,
    val respostaGerente: String? = null,
    val notasCozinhaChef: String? = null
)

@Serializable
data class UpdateHospitalityQuoteRequest(
    val status: String? = null, // quote_sent | confirmed | null (keep)
    val itens: List<HospitalityEventItemDTO>? = null,
    val ajusteValor: Double = 0.0,
    val taxaEntregaMontagem: Double = 0.0,
    val envolveCozinha: Boolean? = null,
    val respostaGerente: String? = null,
    val notasCozinhaChef: String? = null,
    val equipamentosRetorno: List<String>? = null,
    val costCentrePo: String? = null,
    val horaRecolhimento: String? = null
)

@Serializable
data class UpdateHospitalityStatusRequest(
    val status: String? = null,
    val equipamentosRecolhidos: Boolean? = null,
    val notasCozinhaChef: String? = null,
    val assumeOwnership: Boolean = false
)

@Serializable
data class UpdateHospitalityBillingRequest(
    val pagamentoStatus: String,
    val pagamentoMetodo: String = "b2b_invoice",
    val faturaReferencia: String? = null,
    val costCentrePo: String? = null
)

// ======================== INTERNAL DB HELPERS ========================

private data class HospitalityCaller(
    val userId: String,
    val userUuid: UUID,
    val userName: String,
    val lojaId: String,
    val lojaUuid: UUID,
    val perfil: String,
    val isManager: Boolean,
    val hasHospitality: Boolean,
    val hasKitchen: Boolean
)

private suspend fun ApplicationCall.resolveHospitalityCaller(): HospitalityCaller? {
    val principal = principal<JWTPrincipal>()
    if (principal == null) {
        respond(HttpStatusCode.Unauthorized, ApiResponse<Unit>(success = false, error = "Unauthorized"))
        return null
    }
    val lojaId = principal.getLojaId()
    val userId = principal.getUserId()
    val lojaUuid = runCatching { UUID.fromString(lojaId) }.getOrNull()
    val userUuid = runCatching { UUID.fromString(userId) }.getOrNull()
    if (lojaUuid == null || userUuid == null) {
        respond(HttpStatusCode.Unauthorized, ApiResponse<Unit>(success = false, error = "Invalid session"))
        return null
    }
    if (!StoreModuleCache.isEnabled(lojaUuid, "hospitality")) {
        respond(HttpStatusCode.Forbidden, ApiResponse<Unit>(success = false, error = "Hospitality module disabled for this store"))
        return null
    }
    val perfil = principal.getPerfil()
    if (perfil == "cliente_mesa" || perfil == "super_admin" || perfil == "admin_rede") {
        respond(HttpStatusCode.Forbidden, ApiResponse<Unit>(success = false, error = "Insufficient permissions"))
        return null
    }
    val caller = dbQuery {
        val row = Usuarios.selectAll()
            .where { (Usuarios.id eq userUuid) and (Usuarios.lojaId eq lojaUuid) and (Usuarios.ativo eq true) }
            .singleOrNull() ?: return@dbQuery null
        val rowPerfil = row[Usuarios.perfil]
        val isManager = rowPerfil == "admin" || rowPerfil == "gerente"
        val mods = resolveUserModulesMap(
            perfil = rowPerfil,
            acessoEstoque = row[Usuarios.acessoEstoque],
            rawJson = row[Usuarios.modulosPermitidos]
        )
        val hasHospitality = isManager || (mods["hospitality"] == true)
        val hasKitchen = isManager || (mods["cozinha"] == true) || rowPerfil == "cheff"
        HospitalityCaller(
            userId = userId,
            userUuid = userUuid,
            userName = principal.getNome().ifBlank { row[Usuarios.nome] },
            lojaId = lojaId,
            lojaUuid = lojaUuid,
            perfil = rowPerfil,
            isManager = isManager,
            hasHospitality = hasHospitality,
            hasKitchen = hasKitchen
        )
    }
    if (caller == null) {
        respond(HttpStatusCode.Forbidden, ApiResponse<Unit>(success = false, error = "User account inactive or unauthorized"))
    }
    return caller
}

private suspend fun ApplicationCall.requireHospitalityAccess(): HospitalityCaller? {
    val caller = resolveHospitalityCaller() ?: return null
    if (!caller.hasHospitality) {
        respond(HttpStatusCode.Forbidden, ApiResponse<Unit>(success = false, error = "Hospitality access required"))
        return null
    }
    return caller
}

private suspend fun ApplicationCall.requireHospitalityManager(): HospitalityCaller? {
    val caller = resolveHospitalityCaller() ?: return null
    if (!caller.isManager) {
        respond(HttpStatusCode.Forbidden, ApiResponse<Unit>(success = false, error = "Manager or Admin role required"))
        return null
    }
    return caller
}

private suspend fun ApplicationCall.requireHospitalityOrKitchen(): HospitalityCaller? {
    val caller = resolveHospitalityCaller() ?: return null
    if (!caller.hasHospitality && !caller.hasKitchen) {
        respond(HttpStatusCode.Forbidden, ApiResponse<Unit>(success = false, error = "Hospitality or Kitchen access required"))
        return null
    }
    return caller
}

private fun ensureHospitalityConfigAndStarterData(lojaUuid: UUID): ResultRow {
    val existing = HospitalityConfiguracoes.selectAll()
        .where { HospitalityConfiguracoes.lojaId eq lojaUuid }
        .singleOrNull()
    if (existing != null) return existing

    val settings = loadStoreSettings(lojaUuid)
    val baseSlug = normalizeHospitalitySlug(settings.nomeEstabelecimento)
    var candidate = baseSlug
    var counter = 2
    while (HospitalityConfiguracoes.selectAll().where { HospitalityConfiguracoes.slug eq candidate }.count() > 0) {
        candidate = "$baseSlug-$counter".take(95)
        counter++
    }

    val isUk = settings.pais.equals("UK", ignoreCase = true)
    val now = Instant.now()
    val defaultReturnItems = if (isUk) {
        listOf("Thermal Coffee Flasks", "Serving Platters & Lids", "Milk Jugs & Sugar Bowls", "Water Glasses")
    } else {
        listOf("Garrafas Térmicas", "Bandejas e Tampas", "Jarras de Leite/Água", "Taças / Copos")
    }

    HospitalityConfiguracoes.insert {
        it[id] = UUID.randomUUID()
        it[lojaId] = lojaUuid
        it[slug] = candidate
        it[antecedenciaMinimaHoras] = 24
        it[tituloPortal] = if (isUk) "${settings.nomeEstabelecimento} Hospitality" else "Hospitality — ${settings.nomeEstabelecimento}"
        it[descricaoPortal] = if (isUk) {
            "Freshly prepared catering for meetings, workshops, university events and formal dinners."
        } else {
            "Catering preparado na hora para reuniões, workshops, eventos corporativos e jantares especiais."
        }
        it[itensDevolucaoPadraoJson] = encodeListJson(defaultReturnItems)
        it[ativo] = true
        it[createdAt] = now
        it[updatedAt] = now
    }

    // Seed 3 starter packages + 2 add-on extras once so store managers can immediately customize or publish
    val existingPkgCount = HospitalityPacotes.selectAll().where { HospitalityPacotes.lojaId eq lojaUuid }.count()
    if (existingPkgCount == 0L) {
        seedStarterPackages(lojaUuid, isUk, now)
    }

    return HospitalityConfiguracoes.selectAll()
        .where { HospitalityConfiguracoes.lojaId eq lojaUuid }
        .single()
}

private fun seedStarterPackages(lojaUuid: UUID, isUk: Boolean, now: Instant) {
    val starters = if (isUk) {
        listOf(
            UpsertHospitalityPackageRequest(
                tipo = "package",
                nome = "Morning Coffee & Artisan Pastries",
                descricao = "Ideal for briefings, lectures and morning workshops.",
                categoria = "Coffee & Breakfast",
                preco = 6.95,
                minimoPessoas = 8,
                duracaoPadraoMin = 90,
                itensInclusos = listOf("Fresh Filter Coffee & Decaf", "Yorkshire & Herbal Teas", "Semi-Skimmed & Oat Milk", "Assorted Butter Croissants & Pain au Chocolat"),
                equipamentosRetorno = listOf("Thermal Coffee & Hot Water Flasks", "Pastry Platters", "Ceramic Cups & Saucers"),
                alergenos = listOf("gluten", "milk", "eggs"),
                tagsDieta = listOf("Vegetarian"),
                envolveCozinha = false,
                ordem = 1
            ),
            UpsertHospitalityPackageRequest(
                tipo = "package",
                nome = "Executive Working Sandwich Lunch",
                descricao = "Artisan sandwich platter, crisps, seasonal fruit and soft drinks.",
                categoria = "Working Lunch",
                preco = 12.50,
                minimoPessoas = 10,
                duracaoPadraoMin = 120,
                itensInclusos = listOf("1.5 Rounds Chef Artisan Sandwiches", "Kettle Crisps", "Seasonal Whole Fruit Basket", "Still & Sparkling Mineral Water", "Orange & Apple Juice"),
                equipamentosRetorno = listOf("Slate Sandwich Platters", "Water Carafes", "Glassware"),
                alergenos = listOf("gluten", "milk", "eggs", "mustard"),
                tagsDieta = listOf("Vegan option available"),
                envolveCozinha = true,
                ordem = 2
            ),
            UpsertHospitalityPackageRequest(
                tipo = "package",
                nome = "Hot Buffet & Gala Celebration",
                descricao = "Two-course hot buffet or plated service prepared by the Head Chef.",
                categoria = "Gala & Hot Food",
                preco = 28.00,
                minimoPessoas = 20,
                duracaoPadraoMin = 240,
                itensInclusos = listOf("Chef's Hot Main Selection", "Roasted Seasonal Sides & Salads", "Artisan Dessert Selection", "Chilled Water & Glassware Setup"),
                equipamentosRetorno = listOf("Chafing Dishes & Fuel Burners", "Serving Tongs & Spoons", "Table Linen & Glassware"),
                alergenos = listOf("gluten", "milk", "celery", "sulphites"),
                tagsDieta = listOf("Halal / Vegan pre-order"),
                envolveCozinha = true,
                ordem = 3
            ),
            UpsertHospitalityPackageRequest(
                tipo = "extra",
                nome = "Prosecco / Sparkling Wine Bottle (750ml)",
                descricao = "Chilled sparkling wine served with flutes.",
                categoria = "Wines & Drinks",
                preco = 24.00,
                minimoPessoas = 1,
                duracaoPadraoMin = 60,
                itensInclusos = listOf("1x 750ml Chilled Bottle", "Flute Glasses"),
                equipamentosRetorno = listOf("Champagne Flutes & Ice Bucket"),
                alergenos = listOf("sulphites"),
                envolveCozinha = false,
                ordem = 10
            ),
            UpsertHospitalityPackageRequest(
                tipo = "extra",
                nome = "Extra Filter Coffee Flask (12 Cups)",
                descricao = "Additional freshly brewed coffee urn with cups & milks.",
                categoria = "Beverage Extras",
                preco = 18.00,
                minimoPessoas = 1,
                duracaoPadraoMin = 60,
                itensInclusos = listOf("12-cup Thermal Coffee Flask", "Cups, Stirrers & Sugar"),
                equipamentosRetorno = listOf("Thermal Coffee Flask"),
                alergenos = emptyList(),
                envolveCozinha = false,
                ordem = 11
            )
        )
    } else {
        listOf(
            UpsertHospitalityPackageRequest(
                tipo = "package",
                nome = "Coffee Break Executivo",
                descricao = "Ideal para reuniões matinais, treinamentos e palestras.",
                categoria = "Coffee Break",
                preco = 32.00,
                minimoPessoas = 10,
                duracaoPadraoMin = 90,
                itensInclusos = listOf("Café coado especial & Chá", "Leite integral e vegetal", "Mini croissants e pães de queijo", "Bolo caseiro do dia"),
                equipamentosRetorno = listOf("Garrafas Térmicas", "Bandejas", "Xícaras"),
                alergenos = listOf("gluten", "milk", "eggs"),
                tagsDieta = listOf("Vegetariano"),
                envolveCozinha = false,
                ordem = 1
            ),
            UpsertHospitalityPackageRequest(
                tipo = "package",
                nome = "Almoço Corporativo & Brunch",
                descricao = "Sanduíches artesanais, saladas, frutas frescas e bebidas.",
                categoria = "Almoço / Brunch",
                preco = 58.00,
                minimoPessoas = 12,
                duracaoPadraoMin = 120,
                itensInclusos = listOf("Sanduíches artesanais variados", "Salada sazonal", "Frutas da estação", "Água com/sem gás e Sucos naturais"),
                equipamentosRetorno = listOf("Travessas de Serviço", "Jarras de Suco", "Copos"),
                alergenos = listOf("gluten", "milk", "eggs", "mustard"),
                envolveCozinha = true,
                ordem = 2
            ),
            UpsertHospitalityPackageRequest(
                tipo = "package",
                nome = "Jantar de Gala & Coquetel",
                descricao = "Menu completo preparado pelo Chefe de Cozinha para eventos formais.",
                categoria = "Gala & Jantar",
                preco = 125.00,
                minimoPessoas = 20,
                duracaoPadraoMin = 240,
                itensInclusos = listOf("Entradas & Canapés quentes", "Prato principal à escolha do Chef", "Sobremesas finas", "Serviço de mesa completo"),
                equipamentosRetorno = listOf("Rechauds", "Talheres de Serviço", "Toalhas e Taças"),
                alergenos = listOf("gluten", "milk", "sulphites"),
                envolveCozinha = true,
                ordem = 3
            ),
            UpsertHospitalityPackageRequest(
                tipo = "extra",
                nome = "Garrafa de Espumante / Vinho (750ml)",
                descricao = "Servido gelado com taças.",
                categoria = "Vinhos & Bebidas",
                preco = 95.00,
                minimoPessoas = 1,
                duracaoPadraoMin = 60,
                itensInclusos = listOf("1x Garrafa 750ml gelada", "Taças"),
                equipamentosRetorno = listOf("Balde de Gelo & Taças"),
                alergenos = listOf("sulphites"),
                envolveCozinha = false,
                ordem = 10
            ),
            UpsertHospitalityPackageRequest(
                tipo = "extra",
                nome = "Garrafa Térmica Extra de Café (2L)",
                descricao = "Refil adicional de café com copos e açúcar.",
                categoria = "Extras de Copa",
                preco = 45.00,
                minimoPessoas = 1,
                duracaoPadraoMin = 60,
                itensInclusos = listOf("Garrafa térmica 2L", "Xícaras e mexedores"),
                equipamentosRetorno = listOf("Garrafa Térmica"),
                alergenos = emptyList(),
                envolveCozinha = false,
                ordem = 11
            )
        )
    }

    for (pkg in starters) {
        HospitalityPacotes.insert {
            it[id] = UUID.randomUUID()
            it[lojaId] = lojaUuid
            it[tipo] = pkg.tipo
            it[nome] = pkg.nome
            it[descricao] = pkg.descricao
            it[categoria] = pkg.categoria
            it[preco] = BigDecimal.valueOf(pkg.preco).setScale(2, RoundingMode.HALF_UP)
            it[minimoPessoas] = pkg.minimoPessoas
            it[duracaoPadraoMin] = pkg.duracaoPadraoMin
            it[itensInclusosJson] = encodeListJson(pkg.itensInclusos)
            it[equipamentosRetornoJson] = encodeListJson(pkg.equipamentosRetorno)
            it[alergenosJson] = encodeListJson(normalizeAllergens(pkg.alergenos))
            it[tagsDietaJson] = encodeListJson(pkg.tagsDieta)
            it[envolveCozinha] = pkg.envolveCozinha
            it[ativo] = true
            it[ordem] = pkg.ordem
            it[createdAt] = now
            it[updatedAt] = now
        }
    }
}

private fun ResultRow.toConfigDTO() = HospitalityConfigDTO(
    lojaId = this[HospitalityConfiguracoes.lojaId].toString(),
    slug = this[HospitalityConfiguracoes.slug],
    publicPath = "/hospitality/${this[HospitalityConfiguracoes.slug]}",
    antecedenciaMinimaHoras = this[HospitalityConfiguracoes.antecedenciaMinimaHoras],
    tituloPortal = this[HospitalityConfiguracoes.tituloPortal],
    descricaoPortal = this[HospitalityConfiguracoes.descricaoPortal],
    itensDevolucaoPadrao = decodeListJson(this[HospitalityConfiguracoes.itensDevolucaoPadraoJson]),
    ativo = this[HospitalityConfiguracoes.ativo]
)

private fun ResultRow.toPackageDTO() = HospitalityPackageDTO(
    id = this[HospitalityPacotes.id].value.toString(),
    tipo = this[HospitalityPacotes.tipo],
    nome = this[HospitalityPacotes.nome],
    descricao = this[HospitalityPacotes.descricao],
    categoria = this[HospitalityPacotes.categoria],
    preco = this[HospitalityPacotes.preco].toDouble(),
    minimoPessoas = this[HospitalityPacotes.minimoPessoas],
    duracaoPadraoMin = this[HospitalityPacotes.duracaoPadraoMin],
    itensInclusos = decodeListJson(this[HospitalityPacotes.itensInclusosJson]),
    equipamentosRetorno = decodeListJson(this[HospitalityPacotes.equipamentosRetornoJson]),
    alergenos = decodeListJson(this[HospitalityPacotes.alergenosJson]),
    tagsDieta = decodeListJson(this[HospitalityPacotes.tagsDietaJson]),
    envolveCozinha = this[HospitalityPacotes.envolveCozinha],
    ativo = this[HospitalityPacotes.ativo],
    ordem = this[HospitalityPacotes.ordem]
)

private fun loadEventItemsMap(eventIds: List<UUID>): Map<UUID, List<HospitalityEventItemDTO>> {
    if (eventIds.isEmpty()) return emptyMap()
    return HospitalityEventoItens.selectAll()
        .where { HospitalityEventoItens.eventoId inList eventIds }
        .groupBy { it[HospitalityEventoItens.eventoId] }
        .mapValues { (_, rows) ->
            rows.map { r ->
                HospitalityEventItemDTO(
                    id = r[HospitalityEventoItens.id].value.toString(),
                    pacoteId = r[HospitalityEventoItens.pacoteId]?.toString(),
                    tipo = r[HospitalityEventoItens.tipo],
                    nome = r[HospitalityEventoItens.nome],
                    quantidade = r[HospitalityEventoItens.quantidade],
                    precoUnitario = r[HospitalityEventoItens.precoUnitario].toDouble(),
                    subtotal = r[HospitalityEventoItens.subtotal].toDouble(),
                    observacao = r[HospitalityEventoItens.observacao]
                )
            }
        }
}

private fun loadEventMessagesMap(
    eventIds: List<UUID>,
    publicOnly: Boolean = false
): Map<UUID, List<HospitalityMessageDTO>> {
    if (eventIds.isEmpty()) return emptyMap()
    return HospitalityMensagens.selectAll()
        .where {
            val base = HospitalityMensagens.eventoId inList eventIds
            if (publicOnly) base and (HospitalityMensagens.canal eq "client_quote") else base
        }
        .orderBy(HospitalityMensagens.createdAt to SortOrder.ASC)
        .groupBy { it[HospitalityMensagens.eventoId] }
        .mapValues { (_, rows) ->
            rows.map { m ->
                HospitalityMessageDTO(
                    id = m[HospitalityMensagens.id].value.toString(),
                    canal = m[HospitalityMensagens.canal],
                    autorTipo = m[HospitalityMensagens.autorTipo],
                    autorNome = m[HospitalityMensagens.autorNome],
                    mensagem = m[HospitalityMensagens.mensagem],
                    createdAt = m[HospitalityMensagens.createdAt].toString()
                )
            }
        }
}

private fun ResultRow.toEventDTO(
    items: List<HospitalityEventItemDTO>,
    messages: List<HospitalityMessageDTO>
): HospitalityEventDTO {
    val token = this[HospitalityEventos.tokenAcompanhamento]
    return HospitalityEventDTO(
        id = this[HospitalityEventos.id].value.toString(),
        lojaId = this[HospitalityEventos.lojaId].toString(),
        codigo = this[HospitalityEventos.codigo],
        tokenAcompanhamento = token,
        trackPath = "/hospitality/track/$token",
        clienteB2bId = this[HospitalityEventos.clienteB2bId]?.toString(),
        organizacaoNome = this[HospitalityEventos.organizacaoNome],
        contatoNome = this[HospitalityEventos.contatoNome],
        contatoEmail = this[HospitalityEventos.contatoEmail],
        contatoTelefone = this[HospitalityEventos.contatoTelefone],
        costCentrePo = this[HospitalityEventos.costCentrePo],
        tituloEvento = this[HospitalityEventos.tituloEvento],
        dataEvento = this[HospitalityEventos.dataEvento].toString(),
        horaInicio = this[HospitalityEventos.horaInicio],
        horaFim = this[HospitalityEventos.horaFim],
        horaRecolhimento = this[HospitalityEventos.horaRecolhimento],
        localSala = this[HospitalityEventos.localSala],
        quantidadePessoas = this[HospitalityEventos.quantidadePessoas],
        pacoteId = this[HospitalityEventos.pacoteId]?.toString(),
        pacoteNome = this[HospitalityEventos.pacoteNome],
        sobMedida = this[HospitalityEventos.sobMedida],
        status = this[HospitalityEventos.status],
        subtotal = this[HospitalityEventos.subtotal].toDouble(),
        ajusteValor = this[HospitalityEventos.ajusteValor].toDouble(),
        taxaEntregaMontagem = this[HospitalityEventos.taxaEntregaMontagem].toDouble(),
        totalFinal = this[HospitalityEventos.totalFinal].toDouble(),
        pagamentoStatus = this[HospitalityEventos.pagamentoStatus],
        pagamentoMetodo = this[HospitalityEventos.pagamentoMetodo],
        faturaReferencia = this[HospitalityEventos.faturaReferencia],
        envolveCozinha = this[HospitalityEventos.envolveCozinha],
        alergenosEvento = decodeListJson(this[HospitalityEventos.alergenosEventoJson]),
        restricoesDieteticas = decodeListJson(this[HospitalityEventos.restricoesDieteticasJson]),
        observacoesCliente = this[HospitalityEventos.observacoesCliente],
        respostaGerente = this[HospitalityEventos.respostaGerente],
        notasCozinhaChef = this[HospitalityEventos.notasCozinhaChef],
        equipamentosRetorno = decodeListJson(this[HospitalityEventos.equipamentosRetornoJson]),
        equipamentosRecolhidos = this[HospitalityEventos.equipamentosRecolhidos],
        criadoPorCliente = this[HospitalityEventos.criadoPorCliente],
        responsavelId = this[HospitalityEventos.responsavelId]?.toString(),
        responsavelNome = this[HospitalityEventos.responsavelNome],
        createdAt = this[HospitalityEventos.createdAt].toString(),
        itens = items,
        mensagens = messages
    )
}

private fun upsertB2bClientInTx(
    lojaUuid: UUID,
    orgNome: String,
    contatoNome: String,
    contatoEmail: String,
    contatoTelefone: String?,
    costCentre: String?
): UUID {
    val orgClean = orgNome.trim().take(255)
    val emailClean = contatoEmail.trim().lowercase().take(255)
    val existing = HospitalityClientes.selectAll()
        .where { (HospitalityClientes.lojaId eq lojaUuid) and (HospitalityClientes.ativo eq true) }
        .firstOrNull {
            it[HospitalityClientes.organizacaoNome].equals(orgClean, ignoreCase = true) &&
                it[HospitalityClientes.contatoEmail].equals(emailClean, ignoreCase = true)
        }
    val now = Instant.now()
    if (existing != null) {
        val cid = existing[HospitalityClientes.id].value
        HospitalityClientes.update({ HospitalityClientes.id eq cid }) {
            it[HospitalityClientes.contatoNome] = contatoNome.trim().take(255)
            if (!contatoTelefone.isNullOrBlank()) it[HospitalityClientes.contatoTelefone] = contatoTelefone.trim().take(40)
            if (!costCentre.isNullOrBlank()) it[costCentrePadrao] = costCentre.trim().take(120)
            it[updatedAt] = now
        }
        return cid
    }
    val newId = UUID.randomUUID()
    HospitalityClientes.insert {
        it[id] = newId
        it[lojaId] = lojaUuid
        it[organizacaoNome] = orgClean
        it[HospitalityClientes.contatoNome] = contatoNome.trim().take(255)
        it[HospitalityClientes.contatoEmail] = emailClean
        it[HospitalityClientes.contatoTelefone] = contatoTelefone?.trim()?.take(40)
        it[costCentrePadrao] = costCentre?.trim()?.take(120)
        it[ativo] = true
        it[createdAt] = now
        it[updatedAt] = now
    }
    return newId
}

private suspend fun broadcastHospitalityEvent(
    lojaId: String,
    eventId: String,
    status: String,
    action: String,
    envolveCozinha: Boolean
) {
    val roles = buildSet {
        add("admin")
        add("gerente")
        add("colaborador")
        if (envolveCozinha) add("cheff")
    }
    RealtimeHub.broadcast(
        lojaId = lojaId,
        event = RealtimeEvent(
            type = "HOSPITALITY_EVENT_UPDATED",
            lojaId = lojaId,
            payload = mapOf(
                "eventId" to eventId,
                "status" to status,
                "action" to action
            )
        ),
        targetRoles = roles
    )
}

private suspend fun ApplicationCall.serveHospitalityPortalHtml() {
    val stream = Thread.currentThread().contextClassLoader.getResourceAsStream("hospitality/index.html")
        ?: return respond(HttpStatusCode.NotFound, "Hospitality portal not found")
    val bytes = stream.use { it.readBytes() }
    response.headers.append(HttpHeaders.CacheControl, "no-cache, no-store, must-revalidate")
    respondBytes(bytes = bytes, contentType = ContentType.Text.Html.withCharset(Charsets.UTF_8), status = HttpStatusCode.OK)
}

// ======================== ROUTE DEFINITIONS ========================

fun Route.hospitalityRoutes() {
    // Customer Web/PWA pages
    staticResources("/hospitality/static", "hospitality")
    get("/hospitality") { call.serveHospitalityPortalHtml() }
    get("/hospitality/{slug}") { call.serveHospitalityPortalHtml() }
    get("/hospitality/track/{token}") { call.serveHospitalityPortalHtml() }

    // -------- PUBLIC STOREFRONT & QUOTE TRACKING APIs --------
    route("/api/public/hospitality") {
        // Resolve default store slug ONLY for single-tenant instances (never leak another store in multi-tenant setups)
        get("/default-store") {
            val activeLojas = dbQuery {
                Lojas.selectAll()
                    .where { Lojas.ativa eq true }
                    .orderBy(Lojas.createdAt to SortOrder.ASC)
                    .map { it[Lojas.id].value }
            }
            val enabledStores = activeLojas.filter { StoreModuleCache.isEnabled(it, "hospitality") }
            if (enabledStores.size != 1) {
                return@get call.respond(
                    HttpStatusCode.NotFound,
                    ApiResponse<PublicHospitalityStoreDTO>(
                        success = false,
                        error = "Use your venue's dedicated hospitality link (/hospitality/<store-code>)."
                    )
                )
            }
            val singleSlug = dbQuery {
                val cfg = ensureHospitalityConfigAndStarterData(enabledStores.first())
                if (!cfg[HospitalityConfiguracoes.ativo]) null else cfg[HospitalityConfiguracoes.slug]
            } ?: return@get call.respond(HttpStatusCode.NotFound, ApiResponse<PublicHospitalityStoreDTO>(success = false, error = "Hospitality portal is inactive"))

            call.respond(ApiResponse(success = true, data = mapOf("slug" to singleSlug)))
        }

        // Get store branding, lead time, packages & extras by slug
        get("/store/{slug}") {
            val slugParam = call.parameters["slug"]?.trim()?.lowercase()
                ?: return@get call.respond(HttpStatusCode.BadRequest, ApiResponse<PublicHospitalityStoreDTO>(success = false, error = "Missing store slug"))

            val loaded = dbQuery {
                val cfg = HospitalityConfiguracoes.selectAll()
                    .where { HospitalityConfiguracoes.slug eq slugParam }
                    .singleOrNull()
                    ?: run {
                        // Also allow resolving an active store whose normalized name matches slugParam
                        val matchingLoja = Lojas.selectAll()
                            .where { Lojas.ativa eq true }
                            .firstOrNull { normalizeHospitalitySlug(it[Lojas.nome]) == slugParam }
                            ?: return@run null
                        ensureHospitalityConfigAndStarterData(matchingLoja[Lojas.id].value)
                    }
                    ?: return@dbQuery null
                if (!cfg[HospitalityConfiguracoes.ativo]) return@dbQuery null
                val lojaUuid = cfg[HospitalityConfiguracoes.lojaId]
                val settings = loadStoreSettings(lojaUuid)
                val allPkgs = HospitalityPacotes.selectAll()
                    .where { (HospitalityPacotes.lojaId eq lojaUuid) and (HospitalityPacotes.ativo eq true) }
                    .orderBy(HospitalityPacotes.ordem to SortOrder.ASC, HospitalityPacotes.nome to SortOrder.ASC)
                    .map { it.toPackageDTO() }
                Triple(lojaUuid, cfg, Pair(settings, allPkgs))
            } ?: return@get call.respond(HttpStatusCode.NotFound, ApiResponse<PublicHospitalityStoreDTO>(success = false, error = "Hospitality portal not found"))

            val (lojaUuid, cfg, pair) = loaded
            if (!StoreModuleCache.isEnabled(lojaUuid, "hospitality")) {
                return@get call.respond(HttpStatusCode.Forbidden, ApiResponse<PublicHospitalityStoreDTO>(success = false, error = "Hospitality module is disabled"))
            }
            val (settings, allPkgs) = pair
            call.respond(
                ApiResponse(
                    success = true,
                    data = PublicHospitalityStoreDTO(
                        lojaId = lojaUuid.toString(),
                        slug = cfg[HospitalityConfiguracoes.slug],
                        storeName = settings.nomeEstabelecimento,
                        logoUrl = settings.totemLogoUrl,
                        accentColor = settings.totemCorDestaque,
                        country = settings.pais,
                        language = settings.idioma,
                        currency = settings.moeda,
                        currencySymbol = settings.simboloMoeda,
                        timezone = settings.fusoHorario,
                        antecedenciaMinimaHoras = cfg[HospitalityConfiguracoes.antecedenciaMinimaHoras],
                        tituloPortal = cfg[HospitalityConfiguracoes.tituloPortal],
                        descricaoPortal = cfg[HospitalityConfiguracoes.descricaoPortal],
                        packages = allPkgs.filter { it.tipo == "package" },
                        extras = allPkgs.filter { it.tipo == "extra" }
                    )
                )
            )
        }

        // Submit public quote/booking request (enforces minimum lead time!)
        post("/store/{slug}/request") {
            val slugParam = call.parameters["slug"]?.trim()?.lowercase()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Missing store slug"))
            val req = runCatching { call.receive<PublicHospitalityRequestPayload>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid payload"))

            if (req.organizacaoNome.isBlank() || req.contatoNome.isBlank() || req.contatoEmail.isBlank() ||
                req.tituloEvento.isBlank() || req.localSala.isBlank()
            ) {
                return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Organization, contact, title and room/location are required"))
            }
            val parsedDate = runCatching { LocalDate.parse(req.dataEvento.trim()) }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid event date"))
            if (!isValidHhMm(req.horaInicio)) {
                return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid start time (HH:mm)"))
            }

            val result = dbQuery {
                val cfg = HospitalityConfiguracoes.selectAll()
                    .where { HospitalityConfiguracoes.slug eq slugParam }
                    .singleOrNull()
                    ?: return@dbQuery Pair<HttpStatusCode, String>(HttpStatusCode.NotFound, "Store not found") to null
                if (!cfg[HospitalityConfiguracoes.ativo]) {
                    return@dbQuery Pair(HttpStatusCode.Forbidden, "Hospitality portal is closed") to null
                }
                val lojaUuid = cfg[HospitalityConfiguracoes.lojaId]
                val zoneId = loadStoreZone(lojaUuid)
                val minHours = cfg[HospitalityConfiguracoes.antecedenciaMinimaHoras]
                if (!validateLeadTime(parsedDate, req.horaInicio, zoneId, minHours)) {
                    return@dbQuery Pair(
                        HttpStatusCode.BadRequest,
                        "Minimum notice of ${minHours}h required. Contact the store manager directly for urgent requests."
                    ) to null
                }

                val guests = req.quantidadePessoas.coerceIn(1, 5000)
                val pkgRow = req.pacoteId?.let { runCatching { UUID.fromString(it) }.getOrNull() }?.let { pid ->
                    HospitalityPacotes.selectAll()
                        .where { (HospitalityPacotes.id eq pid) and (HospitalityPacotes.lojaId eq lojaUuid) and (HospitalityPacotes.ativo eq true) }
                        .singleOrNull()
                }
                if (pkgRow != null && guests < pkgRow[HospitalityPacotes.minimoPessoas]) {
                    return@dbQuery Pair(
                        HttpStatusCode.BadRequest,
                        "Minimum ${pkgRow[HospitalityPacotes.minimoPessoas]} guests required for ${pkgRow[HospitalityPacotes.nome]}"
                    ) to null
                }

                val extraRows = if (req.extras.isNotEmpty()) {
                    val extraIds = req.extras.mapNotNull { runCatching { UUID.fromString(it.pacoteId) }.getOrNull() }
                    HospitalityPacotes.selectAll()
                        .where { (HospitalityPacotes.lojaId eq lojaUuid) and (HospitalityPacotes.id inList extraIds) and (HospitalityPacotes.ativo eq true) }
                        .associateBy { it[HospitalityPacotes.id].value }
                } else emptyMap()

                val itemsToInsert = mutableListOf<HospitalityEventItemDTO>()
                val mergedEquipment = linkedSetOf<String>()
                mergedEquipment.addAll(decodeListJson(cfg[HospitalityConfiguracoes.itensDevolucaoPadraoJson]))
                val mergedAllergens = linkedSetOf<String>()
                mergedAllergens.addAll(normalizeAllergens(req.alergenosEvento))
                var envolveCozinha = false

                if (pkgRow != null) {
                    val unitPrice = pkgRow[HospitalityPacotes.preco].toDouble()
                    itemsToInsert += HospitalityEventItemDTO(
                        pacoteId = pkgRow[HospitalityPacotes.id].value.toString(),
                        tipo = "package",
                        nome = pkgRow[HospitalityPacotes.nome],
                        quantidade = guests,
                        precoUnitario = unitPrice,
                        subtotal = BigDecimal.valueOf(guests * unitPrice).setScale(2, RoundingMode.HALF_UP).toDouble()
                    )
                    mergedEquipment.addAll(decodeListJson(pkgRow[HospitalityPacotes.equipamentosRetornoJson]))
                    mergedAllergens.addAll(decodeListJson(pkgRow[HospitalityPacotes.alergenosJson]))
                    if (pkgRow[HospitalityPacotes.envolveCozinha]) envolveCozinha = true
                } else if (req.sobMedida) {
                    envolveCozinha = true
                    itemsToInsert += HospitalityEventItemDTO(
                        tipo = "custom",
                        nome = "Bespoke / Custom Event Request (${guests} guests)",
                        quantidade = guests,
                        precoUnitario = 0.0,
                        subtotal = 0.0,
                        observacao = req.observacoesCliente?.take(200)
                    )
                }

                for (exReq in req.extras) {
                    val exUuid = runCatching { UUID.fromString(exReq.pacoteId) }.getOrNull() ?: continue
                    val exRow = extraRows[exUuid] ?: continue
                    val qty = exReq.quantidade.coerceIn(1, 500)
                    val unit = exRow[HospitalityPacotes.preco].toDouble()
                    itemsToInsert += HospitalityEventItemDTO(
                        pacoteId = exUuid.toString(),
                        tipo = "extra",
                        nome = exRow[HospitalityPacotes.nome],
                        quantidade = qty,
                        precoUnitario = unit,
                        subtotal = BigDecimal.valueOf(qty * unit).setScale(2, RoundingMode.HALF_UP).toDouble()
                    )
                    mergedEquipment.addAll(decodeListJson(exRow[HospitalityPacotes.equipamentosRetornoJson]))
                    mergedAllergens.addAll(decodeListJson(exRow[HospitalityPacotes.alergenosJson]))
                    if (exRow[HospitalityPacotes.envolveCozinha]) envolveCozinha = true
                }

                val totals = computeHospitalityTotals(
                    items = itemsToInsert.map { HospitalityCalcItem(it.quantidade, it.precoUnitario) },
                    ajusteValor = 0.0,
                    taxaEntregaMontagem = 0.0
                )

                val clienteId = upsertB2bClientInTx(
                    lojaUuid = lojaUuid,
                    orgNome = req.organizacaoNome,
                    contatoNome = req.contatoNome,
                    contatoEmail = req.contatoEmail,
                    contatoTelefone = req.contatoTelefone,
                    costCentre = req.costCentrePo
                )

                val eventId = UUID.randomUUID()
                val token = generateTrackingToken()
                val codigo = generateBookingCode()
                val now = Instant.now()
                val cleanEquip = normalizeStringList(mergedEquipment.toList())
                val cleanAllergens = normalizeAllergens(mergedAllergens.toList())
                val cleanDiets = normalizeStringList(req.restricoesDieteticas)

                HospitalityEventos.insert {
                    it[id] = eventId
                    it[lojaId] = lojaUuid
                    it[HospitalityEventos.codigo] = codigo
                    it[tokenAcompanhamento] = token
                    it[clienteB2bId] = clienteId
                    it[organizacaoNome] = req.organizacaoNome.trim().take(255)
                    it[contatoNome] = req.contatoNome.trim().take(255)
                    it[contatoEmail] = req.contatoEmail.trim().lowercase().take(255)
                    it[contatoTelefone] = req.contatoTelefone?.trim()?.take(40)
                    it[costCentrePo] = req.costCentrePo?.trim()?.take(120)
                    it[tituloEvento] = req.tituloEvento.trim().take(255)
                    it[dataEvento] = parsedDate
                    it[horaInicio] = req.horaInicio.trim()
                    it[horaFim] = req.horaFim?.trim()?.takeIf(::isValidHhMm)
                    it[horaRecolhimento] = req.horaRecolhimento?.trim()?.takeIf(::isValidHhMm) ?: req.horaFim?.trim()?.takeIf(::isValidHhMm)
                    it[localSala] = req.localSala.trim().take(255)
                    it[quantidadePessoas] = guests
                    it[pacoteId] = pkgRow?.get(HospitalityPacotes.id)?.value
                    it[pacoteNome] = pkgRow?.get(HospitalityPacotes.nome) ?: if (req.sobMedida) "Bespoke / Sob Medida" else null
                    it[sobMedida] = req.sobMedida || pkgRow == null
                    it[status] = "quote_requested"
                    it[subtotal] = BigDecimal.valueOf(totals.subtotal).setScale(2, RoundingMode.HALF_UP)
                    it[ajusteValor] = BigDecimal.ZERO
                    it[taxaEntregaMontagem] = BigDecimal.ZERO
                    it[totalFinal] = BigDecimal.valueOf(totals.totalFinal).setScale(2, RoundingMode.HALF_UP)
                    it[pagamentoStatus] = "unbilled"
                    it[pagamentoMetodo] = "b2b_invoice"
                    it[HospitalityEventos.envolveCozinha] = envolveCozinha
                    it[alergenosEventoJson] = encodeListJson(cleanAllergens)
                    it[restricoesDieteticasJson] = encodeListJson(cleanDiets)
                    it[observacoesCliente] = req.observacoesCliente?.trim()?.take(2000)
                    it[equipamentosRetornoJson] = encodeListJson(cleanEquip)
                    it[equipamentosRecolhidos] = false
                    it[criadoPorCliente] = true
                    it[createdAt] = now
                    it[updatedAt] = now
                }

                for (item in itemsToInsert) {
                    HospitalityEventoItens.insert {
                        it[id] = UUID.randomUUID()
                        it[eventoId] = eventId
                        it[pacoteId] = item.pacoteId?.let { p -> runCatching { UUID.fromString(p) }.getOrNull() }
                        it[tipo] = item.tipo
                        it[nome] = item.nome.take(255)
                        it[quantidade] = item.quantidade
                        it[precoUnitario] = BigDecimal.valueOf(item.precoUnitario).setScale(2, RoundingMode.HALF_UP)
                        it[subtotal] = BigDecimal.valueOf(item.subtotal).setScale(2, RoundingMode.HALF_UP)
                        it[observacao] = item.observacao
                    }
                }

                if (!req.observacoesCliente.isNullOrBlank()) {
                    HospitalityMensagens.insert {
                        it[id] = UUID.randomUUID()
                        it[eventoId] = eventId
                        it[canal] = "client_quote"
                        it[autorTipo] = "client"
                        it[autorNome] = req.contatoNome.trim().take(255)
                        it[mensagem] = req.observacoesCliente.trim().take(1500)
                        it[createdAt] = now
                    }
                }

                val evRow = HospitalityEventos.selectAll().where { HospitalityEventos.id eq eventId }.single()
                val itemsMap = loadEventItemsMap(listOf(eventId))
                val msgsMap = loadEventMessagesMap(listOf(eventId), publicOnly = true)
                Pair(HttpStatusCode.Created, "") to evRow.toEventDTO(
                    itemsMap[eventId].orEmpty(),
                    msgsMap[eventId].orEmpty()
                )
            }

            val (statusPair, dto) = result
            if (dto == null) {
                return@post call.respond(statusPair.first, ApiResponse<HospitalityEventDTO>(success = false, error = statusPair.second))
            }
            if (!StoreModuleCache.isEnabled(UUID.fromString(dto.lojaId), "hospitality")) {
                return@post call.respond(HttpStatusCode.Forbidden, ApiResponse<HospitalityEventDTO>(success = false, error = "Hospitality module disabled"))
            }
            broadcastHospitalityEvent(dto.lojaId, dto.id, dto.status, "quote_requested", dto.envolveCozinha)
            call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = dto))
        }

        // Public quote tracking
        get("/track/{token}") {
            val token = call.parameters["token"]?.trim()?.takeIf { it.isNotBlank() }
                ?: return@get call.respond(HttpStatusCode.BadRequest, ApiResponse<PublicTrackHospitalityDTO>(success = false, error = "Missing tracking token"))

            val payload = dbQuery {
                val ev = HospitalityEventos.selectAll()
                    .where { HospitalityEventos.tokenAcompanhamento eq token }
                    .singleOrNull() ?: return@dbQuery null
                val eid = ev[HospitalityEventos.id].value
                val lojaUuid = ev[HospitalityEventos.lojaId]
                val settings = loadStoreSettings(lojaUuid)
                val items = loadEventItemsMap(listOf(eid))[eid].orEmpty()
                val msgs = loadEventMessagesMap(listOf(eid), publicOnly = true)[eid].orEmpty()
                PublicTrackHospitalityDTO(
                    storeName = settings.nomeEstabelecimento,
                    logoUrl = settings.totemLogoUrl,
                    accentColor = settings.totemCorDestaque,
                    language = settings.idioma,
                    currency = settings.moeda,
                    currencySymbol = settings.simboloMoeda,
                    event = ev.toEventDTO(items, msgs)
                )
            } ?: return@get call.respond(HttpStatusCode.NotFound, ApiResponse<PublicTrackHospitalityDTO>(success = false, error = "Booking not found"))

            call.respond(ApiResponse(success = true, data = payload))
        }

        // Client replies on their quote tracking link
        post("/track/{token}/message") {
            val token = call.parameters["token"]?.trim()?.takeIf { it.isNotBlank() }
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityMessageDTO>(success = false, error = "Missing tracking token"))
            val body = runCatching { call.receive<HospitalityMessageInput>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityMessageDTO>(success = false, error = "Invalid payload"))
            val msgText = body.mensagem.trim().take(1500)
            if (msgText.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityMessageDTO>(success = false, error = "Message cannot be empty"))
            }

            val created = dbQuery {
                val ev = HospitalityEventos.selectAll()
                    .where { HospitalityEventos.tokenAcompanhamento eq token }
                    .singleOrNull() ?: return@dbQuery null
                val eid = ev[HospitalityEventos.id].value
                val msgId = UUID.randomUUID()
                val now = Instant.now()
                HospitalityMensagens.insert {
                    it[id] = msgId
                    it[eventoId] = eid
                    it[canal] = "client_quote"
                    it[autorTipo] = "client"
                    it[autorNome] = ev[HospitalityEventos.contatoNome]
                    it[mensagem] = msgText
                    it[createdAt] = now
                }
                Triple(
                    ev[HospitalityEventos.lojaId].toString(),
                    eid.toString(),
                    HospitalityMessageDTO(msgId.toString(), "client_quote", "client", ev[HospitalityEventos.contatoNome], msgText, now.toString())
                )
            } ?: return@post call.respond(HttpStatusCode.NotFound, ApiResponse<HospitalityMessageDTO>(success = false, error = "Booking not found"))

            broadcastHospitalityEvent(created.first, created.second, "quote_message", "client_message", false)
            call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = created.third))
        }

        // Client approves quote on tracking link
        post("/track/{token}/approve") {
            val token = call.parameters["token"]?.trim()?.takeIf { it.isNotBlank() }
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Missing tracking token"))

            val approved = dbQuery {
                val ev = HospitalityEventos.selectAll()
                    .where { HospitalityEventos.tokenAcompanhamento eq token }
                    .singleOrNull() ?: return@dbQuery Pair(HttpStatusCode.NotFound, "Booking not found") to null
                val current = ev[HospitalityEventos.status]
                if (current != "quote_sent" && current != "quote_requested") {
                    return@dbQuery Pair(HttpStatusCode.BadRequest, "Event status ($current) cannot be approved now") to null
                }
                val eid = ev[HospitalityEventos.id].value
                val now = Instant.now()
                HospitalityEventos.update({ HospitalityEventos.id eq eid }) {
                    it[status] = "confirmed"
                    it[updatedAt] = now
                }
                HospitalityMensagens.insert {
                    it[id] = UUID.randomUUID()
                    it[eventoId] = eid
                    it[canal] = "client_quote"
                    it[autorTipo] = "client"
                    it[autorNome] = ev[HospitalityEventos.contatoNome]
                    it[mensagem] = "Quote approved and confirmed by client."
                    it[createdAt] = now
                }
                val refreshed = HospitalityEventos.selectAll().where { HospitalityEventos.id eq eid }.single()
                Pair(HttpStatusCode.OK, "") to refreshed.toEventDTO(
                    loadEventItemsMap(listOf(eid))[eid].orEmpty(),
                    loadEventMessagesMap(listOf(eid), publicOnly = true)[eid].orEmpty()
                )
            }

            val (statusPair, dto) = approved
            if (dto == null) {
                return@post call.respond(statusPair.first, ApiResponse<HospitalityEventDTO>(success = false, error = statusPair.second))
            }
            broadcastHospitalityEvent(dto.lojaId, dto.id, dto.status, "client_approved", dto.envolveCozinha)
            call.respond(ApiResponse(success = true, data = dto))
        }
    }

    // -------- AUTHENTICATED STAFF / MANAGER / KITCHEN APIs --------
    authenticate("auth-jwt") {
        route("/api/hospitality") {

            // GET /api/hospitality/dashboard
            get("/dashboard") {
                val caller = call.requireHospitalityAccess() ?: return@get

                val dto = dbQuery {
                    val cfg = ensureHospitalityConfigAndStarterData(caller.lojaUuid)
                    val settings = loadStoreSettings(caller.lojaUuid)
                    val zoneId = loadStoreZone(caller.lojaUuid)
                    val today = LocalDate.now(zoneId)

                    val pkgs = HospitalityPacotes.selectAll()
                        .where { HospitalityPacotes.lojaId eq caller.lojaUuid }
                        .orderBy(HospitalityPacotes.ordem to SortOrder.ASC, HospitalityPacotes.nome to SortOrder.ASC)
                        .map { it.toPackageDTO() }

                    val eventRows = HospitalityEventos.selectAll()
                        .where { HospitalityEventos.lojaId eq caller.lojaUuid }
                        .orderBy(HospitalityEventos.dataEvento to SortOrder.ASC, HospitalityEventos.horaInicio to SortOrder.ASC)
                        .toList()

                    val clientCounts = eventRows.mapNotNull { it[HospitalityEventos.clienteB2bId] }
                        .groupingBy { it }
                        .eachCount()

                    val clients = if (caller.isManager) {
                        HospitalityClientes.selectAll()
                            .where { (HospitalityClientes.lojaId eq caller.lojaUuid) and (HospitalityClientes.ativo eq true) }
                            .orderBy(HospitalityClientes.organizacaoNome to SortOrder.ASC)
                            .map { c ->
                                val cid = c[HospitalityClientes.id].value
                                HospitalityClientDTO(
                                    id = cid.toString(),
                                    organizacaoNome = c[HospitalityClientes.organizacaoNome],
                                    contatoNome = c[HospitalityClientes.contatoNome],
                                    contatoEmail = c[HospitalityClientes.contatoEmail],
                                    contatoTelefone = c[HospitalityClientes.contatoTelefone],
                                    costCentrePadrao = c[HospitalityClientes.costCentrePadrao],
                                    notas = c[HospitalityClientes.notas],
                                    eventosCount = clientCounts[cid] ?: 0
                                )
                            }
                    } else emptyList()

                    val visibleRows = if (caller.isManager) {
                        eventRows
                    } else {
                        // Operational staff sees execution-ready / active events
                        eventRows.filter { it[HospitalityEventos.status] in setOf("confirmed", "preparing", "serving", "completed") }
                    }

                    val eventIds = visibleRows.map { it[HospitalityEventos.id].value }
                    val itemsMap = loadEventItemsMap(eventIds)
                    val msgsMap = loadEventMessagesMap(eventIds, publicOnly = false)
                    val events = visibleRows.map { r ->
                        val eid = r[HospitalityEventos.id].value
                        r.toEventDTO(itemsMap[eid].orEmpty(), msgsMap[eid].orEmpty())
                    }

                    val summary = HospitalitySummaryDTO(
                        pendingQuotes = eventRows.count { it[HospitalityEventos.status] == "quote_requested" },
                        quotesSent = eventRows.count { it[HospitalityEventos.status] == "quote_sent" },
                        todayEvents = eventRows.count {
                            it[HospitalityEventos.dataEvento] == today &&
                                it[HospitalityEventos.status] in setOf("confirmed", "preparing", "serving")
                        },
                        upcomingEvents = eventRows.count {
                            !it[HospitalityEventos.dataEvento].isBefore(today) &&
                                it[HospitalityEventos.status] in setOf("confirmed", "preparing", "serving")
                        },
                        awaitingCollection = eventRows.count {
                            it[HospitalityEventos.status] == "completed" &&
                                !it[HospitalityEventos.equipamentosRecolhidos] &&
                                decodeListJson(it[HospitalityEventos.equipamentosRetornoJson]).isNotEmpty()
                        },
                        unbilledTotal = if (caller.isManager) {
                            eventRows.filter {
                                it[HospitalityEventos.status] !in setOf("quote_requested", "cancelled") &&
                                    it[HospitalityEventos.pagamentoStatus] != "paid"
                            }.sumOf { it[HospitalityEventos.totalFinal].toDouble() }
                        } else 0.0
                    )

                    HospitalityDashboardDTO(
                        storeName = settings.nomeEstabelecimento,
                        currency = settings.moeda,
                        currencySymbol = settings.simboloMoeda,
                        language = settings.idioma,
                        isManager = caller.isManager,
                        summary = summary,
                        config = cfg.toConfigDTO(),
                        packages = pkgs,
                        clients = clients,
                        events = events
                    )
                }
                call.respond(ApiResponse(success = true, data = dto))
            }

            // GET /api/hospitality/kitchen-prep - For Chef / Kitchen & Hospitality staff
            get("/kitchen-prep") {
                val caller = call.requireHospitalityOrKitchen() ?: return@get
                val prepEvents = dbQuery {
                    val zoneId = loadStoreZone(caller.lojaUuid)
                    val fromDate = LocalDate.now(zoneId).minusDays(1)
                    val rows = HospitalityEventos.selectAll()
                        .where {
                            (HospitalityEventos.lojaId eq caller.lojaUuid) and
                                (HospitalityEventos.envolveCozinha eq true) and
                                (HospitalityEventos.dataEvento greaterEq fromDate)
                        }
                        .orderBy(HospitalityEventos.dataEvento to SortOrder.ASC, HospitalityEventos.horaInicio to SortOrder.ASC)
                        .filter { it[HospitalityEventos.status] in setOf("confirmed", "preparing", "serving") }
                    val ids = rows.map { it[HospitalityEventos.id].value }
                    val itemsMap = loadEventItemsMap(ids)
                    val msgsMap = loadEventMessagesMap(ids, publicOnly = false)
                    rows.map { r ->
                        val eid = r[HospitalityEventos.id].value
                        r.toEventDTO(
                            itemsMap[eid].orEmpty(),
                            msgsMap[eid].orEmpty().filter { it.canal == "internal_prep" }
                        )
                    }
                }
                call.respond(ApiResponse(success = true, data = prepEvents))
            }

            // PUT /api/hospitality/config
            put("/config") {
                val caller = call.requireHospitalityManager() ?: return@put
                val req = runCatching { call.receive<UpdateHospitalityConfigRequest>() }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityConfigDTO>(success = false, error = "Invalid payload"))

                val updated = dbQuery {
                    val existing = ensureHospitalityConfigAndStarterData(caller.lojaUuid)
                    val newSlug = req.slug?.takeIf { it.isNotBlank() }?.let(::normalizeHospitalitySlug)
                        ?: existing[HospitalityConfiguracoes.slug]
                    val collision = HospitalityConfiguracoes.selectAll()
                        .where { (HospitalityConfiguracoes.slug eq newSlug) and (HospitalityConfiguracoes.lojaId neq caller.lojaUuid) }
                        .count() > 0
                    if (collision) return@dbQuery null

                    HospitalityConfiguracoes.update({ HospitalityConfiguracoes.lojaId eq caller.lojaUuid }) {
                        it[slug] = newSlug
                        it[antecedenciaMinimaHoras] = req.antecedenciaMinimaHoras.coerceIn(0, 720)
                        it[tituloPortal] = req.tituloPortal?.trim()?.take(180)
                        it[descricaoPortal] = req.descricaoPortal?.trim()?.take(1000)
                        it[itensDevolucaoPadraoJson] = encodeListJson(normalizeStringList(req.itensDevolucaoPadrao))
                        it[ativo] = req.ativo
                        it[updatedAt] = Instant.now()
                    }
                    HospitalityConfiguracoes.selectAll()
                        .where { HospitalityConfiguracoes.lojaId eq caller.lojaUuid }
                        .single()
                        .toConfigDTO()
                } ?: return@put call.respond(HttpStatusCode.Conflict, ApiResponse<HospitalityConfigDTO>(success = false, error = "Portal link slug already taken"))

                call.respond(ApiResponse(success = true, data = updated))
            }

            // POST /api/hospitality/packages
            post("/packages") {
                val caller = call.requireHospitalityManager() ?: return@post
                val req = runCatching { call.receive<UpsertHospitalityPackageRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityPackageDTO>(success = false, error = "Invalid payload"))
                if (req.nome.isBlank()) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityPackageDTO>(success = false, error = "Package name is required"))
                }

                val created = dbQuery {
                    val pkgId = UUID.randomUUID()
                    val now = Instant.now()
                    val cleanType = if (req.tipo == "extra") "extra" else "package"
                    HospitalityPacotes.insert {
                        it[id] = pkgId
                        it[lojaId] = caller.lojaUuid
                        it[tipo] = cleanType
                        it[nome] = req.nome.trim().take(180)
                        it[descricao] = req.descricao?.trim()?.take(1000)
                        it[categoria] = req.categoria.trim().take(100).ifBlank { "Catering" }
                        it[preco] = BigDecimal.valueOf(req.preco.coerceAtLeast(0.0)).setScale(2, RoundingMode.HALF_UP)
                        it[minimoPessoas] = if (cleanType == "extra") 1 else req.minimoPessoas.coerceIn(1, 2000)
                        it[duracaoPadraoMin] = req.duracaoPadraoMin.coerceIn(15, 1440)
                        it[itensInclusosJson] = encodeListJson(normalizeStringList(req.itensInclusos))
                        it[equipamentosRetornoJson] = encodeListJson(normalizeStringList(req.equipamentosRetorno))
                        it[alergenosJson] = encodeListJson(normalizeAllergens(req.alergenos))
                        it[tagsDietaJson] = encodeListJson(normalizeStringList(req.tagsDieta))
                        it[envolveCozinha] = req.envolveCozinha
                        it[ativo] = req.ativo
                        it[ordem] = req.ordem
                        it[createdAt] = now
                        it[updatedAt] = now
                    }
                    HospitalityPacotes.selectAll().where { HospitalityPacotes.id eq pkgId }.single().toPackageDTO()
                }
                call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = created))
            }

            // PUT /api/hospitality/packages/{id}
            put("/packages/{id}") {
                val caller = call.requireHospitalityManager() ?: return@put
                val pkgUuid = runCatching { UUID.fromString(call.parameters["id"]) }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityPackageDTO>(success = false, error = "Invalid package ID"))
                val req = runCatching { call.receive<UpsertHospitalityPackageRequest>() }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityPackageDTO>(success = false, error = "Invalid payload"))
                if (req.nome.isBlank()) {
                    return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityPackageDTO>(success = false, error = "Package name is required"))
                }

                val updated = dbQuery {
                    val count = HospitalityPacotes.update({
                        (HospitalityPacotes.id eq pkgUuid) and (HospitalityPacotes.lojaId eq caller.lojaUuid)
                    }) {
                        val cleanType = if (req.tipo == "extra") "extra" else "package"
                        it[tipo] = cleanType
                        it[nome] = req.nome.trim().take(180)
                        it[descricao] = req.descricao?.trim()?.take(1000)
                        it[categoria] = req.categoria.trim().take(100).ifBlank { "Catering" }
                        it[preco] = BigDecimal.valueOf(req.preco.coerceAtLeast(0.0)).setScale(2, RoundingMode.HALF_UP)
                        it[minimoPessoas] = if (cleanType == "extra") 1 else req.minimoPessoas.coerceIn(1, 2000)
                        it[duracaoPadraoMin] = req.duracaoPadraoMin.coerceIn(15, 1440)
                        it[itensInclusosJson] = encodeListJson(normalizeStringList(req.itensInclusos))
                        it[equipamentosRetornoJson] = encodeListJson(normalizeStringList(req.equipamentosRetorno))
                        it[alergenosJson] = encodeListJson(normalizeAllergens(req.alergenos))
                        it[tagsDietaJson] = encodeListJson(normalizeStringList(req.tagsDieta))
                        it[envolveCozinha] = req.envolveCozinha
                        it[ativo] = req.ativo
                        it[ordem] = req.ordem
                        it[updatedAt] = Instant.now()
                    }
                    if (count == 0) return@dbQuery null
                    HospitalityPacotes.selectAll().where { HospitalityPacotes.id eq pkgUuid }.single().toPackageDTO()
                } ?: return@put call.respond(HttpStatusCode.NotFound, ApiResponse<HospitalityPackageDTO>(success = false, error = "Package not found"))

                call.respond(ApiResponse(success = true, data = updated))
            }

            // DELETE /api/hospitality/packages/{id}
            delete("/packages/{id}") {
                val caller = call.requireHospitalityManager() ?: return@delete
                val pkgUuid = runCatching { UUID.fromString(call.parameters["id"]) }.getOrNull()
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiResponse<Unit>(success = false, error = "Invalid package ID"))
                val deleted = dbQuery {
                    HospitalityPacotes.deleteWhere {
                        (HospitalityPacotes.id eq pkgUuid) and (HospitalityPacotes.lojaId eq caller.lojaUuid)
                    } > 0
                }
                if (!deleted) {
                    return@delete call.respond(HttpStatusCode.NotFound, ApiResponse<Unit>(success = false, error = "Package not found"))
                }
                call.respond(ApiResponse(success = true, data = Unit))
            }

            // POST /api/hospitality/clients
            post("/clients") {
                val caller = call.requireHospitalityManager() ?: return@post
                val req = runCatching { call.receive<UpsertHospitalityClientRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityClientDTO>(success = false, error = "Invalid payload"))
                if (req.organizacaoNome.isBlank() || req.contatoNome.isBlank() || req.contatoEmail.isBlank()) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityClientDTO>(success = false, error = "Organization, contact name and email required"))
                }

                val dto = dbQuery {
                    val cid = UUID.randomUUID()
                    val now = Instant.now()
                    HospitalityClientes.insert {
                        it[id] = cid
                        it[lojaId] = caller.lojaUuid
                        it[organizacaoNome] = req.organizacaoNome.trim().take(255)
                        it[contatoNome] = req.contatoNome.trim().take(255)
                        it[contatoEmail] = req.contatoEmail.trim().lowercase().take(255)
                        it[contatoTelefone] = req.contatoTelefone?.trim()?.take(40)
                        it[costCentrePadrao] = req.costCentrePadrao?.trim()?.take(120)
                        it[notas] = req.notas?.trim()?.take(1000)
                        it[ativo] = true
                        it[createdAt] = now
                        it[updatedAt] = now
                    }
                    HospitalityClientDTO(
                        id = cid.toString(),
                        organizacaoNome = req.organizacaoNome.trim(),
                        contatoNome = req.contatoNome.trim(),
                        contatoEmail = req.contatoEmail.trim().lowercase(),
                        contatoTelefone = req.contatoTelefone?.trim(),
                        costCentrePadrao = req.costCentrePadrao?.trim(),
                        notas = req.notas?.trim()
                    )
                }
                call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = dto))
            }

            // DELETE /api/hospitality/clients/{id}
            delete("/clients/{id}") {
                val caller = call.requireHospitalityManager() ?: return@delete
                val clientUuid = runCatching { UUID.fromString(call.parameters["id"]) }.getOrNull()
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiResponse<Unit>(success = false, error = "Invalid client ID"))
                dbQuery {
                    HospitalityClientes.update({
                        (HospitalityClientes.id eq clientUuid) and (HospitalityClientes.lojaId eq caller.lojaUuid)
                    }) {
                        it[ativo] = false
                        it[updatedAt] = Instant.now()
                    }
                }
                call.respond(ApiResponse(success = true, data = Unit))
            }

            // POST /api/hospitality/events - Manager creates internal booking (can bypass lead time)
            post("/events") {
                val caller = call.requireHospitalityManager() ?: return@post
                val req = runCatching { call.receive<CreateInternalHospitalityEventRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid payload"))
                val parsedDate = runCatching { LocalDate.parse(req.dataEvento.trim()) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid date"))
                if (!isValidHhMm(req.horaInicio) || req.tituloEvento.isBlank() || req.localSala.isBlank() || req.organizacaoNome.isBlank()) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Title, organization, time and location required"))
                }

                val dto = dbQuery {
                    val cfg = ensureHospitalityConfigAndStarterData(caller.lojaUuid)
                    val guests = req.quantidadePessoas.coerceIn(1, 5000)
                    val pkgRow = req.pacoteId?.let { runCatching { UUID.fromString(it) }.getOrNull() }?.let { pid ->
                        HospitalityPacotes.selectAll().where { (HospitalityPacotes.id eq pid) and (HospitalityPacotes.lojaId eq caller.lojaUuid) }.singleOrNull()
                    }
                    val itemsToInsert = mutableListOf<HospitalityEventItemDTO>()
                    val equip = linkedSetOf<String>()
                    equip.addAll(decodeListJson(cfg[HospitalityConfiguracoes.itensDevolucaoPadraoJson]))
                    equip.addAll(normalizeStringList(req.equipamentosRetorno))
                    val allergens = linkedSetOf<String>()
                    allergens.addAll(normalizeAllergens(req.alergenosEvento))
                    var involvesKitchen = req.envolveCozinha

                    if (pkgRow != null) {
                        val unit = pkgRow[HospitalityPacotes.preco].toDouble()
                        itemsToInsert += HospitalityEventItemDTO(
                            pacoteId = pkgRow[HospitalityPacotes.id].value.toString(),
                            tipo = "package",
                            nome = pkgRow[HospitalityPacotes.nome],
                            quantidade = guests,
                            precoUnitario = unit,
                            subtotal = BigDecimal.valueOf(guests * unit).setScale(2, RoundingMode.HALF_UP).toDouble()
                        )
                        equip.addAll(decodeListJson(pkgRow[HospitalityPacotes.equipamentosRetornoJson]))
                        allergens.addAll(decodeListJson(pkgRow[HospitalityPacotes.alergenosJson]))
                        if (pkgRow[HospitalityPacotes.envolveCozinha]) involvesKitchen = true
                    }

                    if (req.extras.isNotEmpty()) {
                        val extraIds = req.extras.mapNotNull { runCatching { UUID.fromString(it.pacoteId) }.getOrNull() }
                        val extraMap = HospitalityPacotes.selectAll()
                            .where { (HospitalityPacotes.lojaId eq caller.lojaUuid) and (HospitalityPacotes.id inList extraIds) }
                            .associateBy { it[HospitalityPacotes.id].value }
                        for (ex in req.extras) {
                            val eid = runCatching { UUID.fromString(ex.pacoteId) }.getOrNull() ?: continue
                            val row = extraMap[eid] ?: continue
                            val qty = ex.quantidade.coerceIn(1, 500)
                            val unit = row[HospitalityPacotes.preco].toDouble()
                            itemsToInsert += HospitalityEventItemDTO(
                                pacoteId = eid.toString(),
                                tipo = "extra",
                                nome = row[HospitalityPacotes.nome],
                                quantidade = qty,
                                precoUnitario = unit,
                                subtotal = BigDecimal.valueOf(qty * unit).setScale(2, RoundingMode.HALF_UP).toDouble()
                            )
                            equip.addAll(decodeListJson(row[HospitalityPacotes.equipamentosRetornoJson]))
                            if (row[HospitalityPacotes.envolveCozinha]) involvesKitchen = true
                        }
                    }

                    for (ci in req.customItems) {
                        val qty = ci.quantidade.coerceIn(1, 5000)
                        val unit = ci.precoUnitario.coerceAtLeast(0.0)
                        itemsToInsert += HospitalityEventItemDTO(
                            tipo = if (ci.tipo in setOf("package", "extra", "custom")) ci.tipo else "custom",
                            nome = ci.nome.trim().take(255),
                            quantidade = qty,
                            precoUnitario = unit,
                            subtotal = BigDecimal.valueOf(qty * unit).setScale(2, RoundingMode.HALF_UP).toDouble(),
                            observacao = ci.observacao
                        )
                    }

                    val totals = computeHospitalityTotals(
                        itemsToInsert.map { HospitalityCalcItem(it.quantidade, it.precoUnitario) },
                        req.ajusteValor,
                        req.taxaEntregaMontagem
                    )
                    val clientId = req.clienteB2bId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                        ?: upsertB2bClientInTx(
                            caller.lojaUuid,
                            req.organizacaoNome,
                            req.contatoNome,
                            req.contatoEmail,
                            req.contatoTelefone,
                            req.costCentrePo
                        )

                    val eventId = UUID.randomUUID()
                    val now = Instant.now()
                    val cleanStatus = if (req.status in setOf("quote_requested", "quote_sent", "confirmed")) req.status else "confirmed"

                    HospitalityEventos.insert {
                        it[id] = eventId
                        it[lojaId] = caller.lojaUuid
                        it[codigo] = generateBookingCode()
                        it[tokenAcompanhamento] = generateTrackingToken()
                        it[clienteB2bId] = clientId
                        it[organizacaoNome] = req.organizacaoNome.trim().take(255)
                        it[contatoNome] = req.contatoNome.trim().take(255)
                        it[contatoEmail] = req.contatoEmail.trim().lowercase().take(255)
                        it[contatoTelefone] = req.contatoTelefone?.trim()?.take(40)
                        it[costCentrePo] = req.costCentrePo?.trim()?.take(120)
                        it[tituloEvento] = req.tituloEvento.trim().take(255)
                        it[dataEvento] = parsedDate
                        it[horaInicio] = req.horaInicio.trim()
                        it[horaFim] = req.horaFim?.trim()?.takeIf(::isValidHhMm)
                        it[horaRecolhimento] = req.horaRecolhimento?.trim()?.takeIf(::isValidHhMm) ?: req.horaFim?.trim()?.takeIf(::isValidHhMm)
                        it[localSala] = req.localSala.trim().take(255)
                        it[quantidadePessoas] = guests
                        it[pacoteId] = pkgRow?.get(HospitalityPacotes.id)?.value
                        it[pacoteNome] = pkgRow?.get(HospitalityPacotes.nome) ?: if (req.sobMedida) "Bespoke / Sob Medida" else null
                        it[sobMedida] = req.sobMedida || pkgRow == null
                        it[status] = cleanStatus
                        it[subtotal] = BigDecimal.valueOf(totals.subtotal).setScale(2, RoundingMode.HALF_UP)
                        it[ajusteValor] = BigDecimal.valueOf(req.ajusteValor).setScale(2, RoundingMode.HALF_UP)
                        it[taxaEntregaMontagem] = BigDecimal.valueOf(req.taxaEntregaMontagem.coerceAtLeast(0.0)).setScale(2, RoundingMode.HALF_UP)
                        it[totalFinal] = BigDecimal.valueOf(totals.totalFinal).setScale(2, RoundingMode.HALF_UP)
                        it[pagamentoStatus] = "unbilled"
                        it[pagamentoMetodo] = "b2b_invoice"
                        it[envolveCozinha] = involvesKitchen
                        it[alergenosEventoJson] = encodeListJson(normalizeAllergens(allergens.toList()))
                        it[restricoesDieteticasJson] = encodeListJson(normalizeStringList(req.restricoesDieteticas))
                        it[observacoesCliente] = req.observacoesCliente?.trim()?.take(2000)
                        it[respostaGerente] = req.respostaGerente?.trim()?.take(2000)
                        it[notasCozinhaChef] = req.notasCozinhaChef?.trim()?.take(2000)
                        it[equipamentosRetornoJson] = encodeListJson(normalizeStringList(equip.toList()))
                        it[equipamentosRecolhidos] = false
                        it[criadoPorCliente] = false
                        it[createdAt] = now
                        it[updatedAt] = now
                    }

                    for (item in itemsToInsert) {
                        HospitalityEventoItens.insert {
                            it[id] = UUID.randomUUID()
                            it[eventoId] = eventId
                            it[pacoteId] = item.pacoteId?.let { p -> runCatching { UUID.fromString(p) }.getOrNull() }
                            it[tipo] = item.tipo
                            it[nome] = item.nome.take(255)
                            it[quantidade] = item.quantidade
                            it[precoUnitario] = BigDecimal.valueOf(item.precoUnitario).setScale(2, RoundingMode.HALF_UP)
                            it[subtotal] = BigDecimal.valueOf(item.subtotal).setScale(2, RoundingMode.HALF_UP)
                            it[observacao] = item.observacao
                        }
                    }

                    val row = HospitalityEventos.selectAll().where { HospitalityEventos.id eq eventId }.single()
                    row.toEventDTO(
                        loadEventItemsMap(listOf(eventId))[eventId].orEmpty(),
                        loadEventMessagesMap(listOf(eventId), publicOnly = false)[eventId].orEmpty()
                    )
                }

                broadcastHospitalityEvent(dto.lojaId, dto.id, dto.status, "created", dto.envolveCozinha)
                call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = dto))
            }

            // PUT /api/hospitality/events/{id}/quote - Manager prices/edits quote, sends or confirms
            put("/events/{id}/quote") {
                val caller = call.requireHospitalityManager() ?: return@put
                val eventUuid = runCatching { UUID.fromString(call.parameters["id"]) }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid event ID"))
                val req = runCatching { call.receive<UpdateHospitalityQuoteRequest>() }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid payload"))

                val updated = dbQuery {
                    val ev = HospitalityEventos.selectAll()
                        .where { (HospitalityEventos.id eq eventUuid) and (HospitalityEventos.lojaId eq caller.lojaUuid) }
                        .singleOrNull() ?: return@dbQuery null
                    val currentStatus = ev[HospitalityEventos.status]
                    val targetStatus = req.status?.takeIf { it in VALID_EVENT_STATUSES } ?: currentStatus
                    if (!canTransitionHospitalityStatus(currentStatus, targetStatus, isManager = true)) {
                        return@dbQuery null
                    }

                    val itemsToSave = if (req.itens != null) {
                        HospitalityEventoItens.deleteWhere { HospitalityEventoItens.eventoId eq eventUuid }
                        req.itens.map { item ->
                            val qty = item.quantidade.coerceIn(1, 5000)
                            val unit = item.precoUnitario.coerceAtLeast(0.0)
                            val sub = BigDecimal.valueOf(qty * unit).setScale(2, RoundingMode.HALF_UP).toDouble()
                            HospitalityEventoItens.insert {
                                it[id] = UUID.randomUUID()
                                it[eventoId] = eventUuid
                                it[pacoteId] = item.pacoteId?.let { p -> runCatching { UUID.fromString(p) }.getOrNull() }
                                it[tipo] = if (item.tipo in setOf("package", "extra", "custom")) item.tipo else "custom"
                                it[nome] = item.nome.trim().take(255)
                                it[quantidade] = qty
                                it[precoUnitario] = BigDecimal.valueOf(unit).setScale(2, RoundingMode.HALF_UP)
                                it[subtotal] = BigDecimal.valueOf(sub).setScale(2, RoundingMode.HALF_UP)
                                it[observacao] = item.observacao
                            }
                            HospitalityCalcItem(qty, unit)
                        }
                    } else {
                        HospitalityEventoItens.selectAll()
                            .where { HospitalityEventoItens.eventoId eq eventUuid }
                            .map { HospitalityCalcItem(it[HospitalityEventoItens.quantidade], it[HospitalityEventoItens.precoUnitario].toDouble()) }
                    }

                    val totals = computeHospitalityTotals(itemsToSave, req.ajusteValor, req.taxaEntregaMontagem)
                    val now = Instant.now()
                    HospitalityEventos.update({ HospitalityEventos.id eq eventUuid }) {
                        it[status] = targetStatus
                        it[subtotal] = BigDecimal.valueOf(totals.subtotal).setScale(2, RoundingMode.HALF_UP)
                        it[ajusteValor] = BigDecimal.valueOf(req.ajusteValor).setScale(2, RoundingMode.HALF_UP)
                        it[taxaEntregaMontagem] = BigDecimal.valueOf(req.taxaEntregaMontagem.coerceAtLeast(0.0)).setScale(2, RoundingMode.HALF_UP)
                        it[totalFinal] = BigDecimal.valueOf(totals.totalFinal).setScale(2, RoundingMode.HALF_UP)
                        if (req.envolveCozinha != null) it[envolveCozinha] = req.envolveCozinha
                        if (req.respostaGerente != null) it[respostaGerente] = req.respostaGerente.trim().take(2000)
                        if (req.notasCozinhaChef != null) it[notasCozinhaChef] = req.notasCozinhaChef.trim().take(2000)
                        if (req.equipamentosRetorno != null) it[equipamentosRetornoJson] = encodeListJson(normalizeStringList(req.equipamentosRetorno))
                        if (req.costCentrePo != null) it[costCentrePo] = req.costCentrePo.trim().take(120)
                        if (req.horaRecolhimento != null && isValidHhMm(req.horaRecolhimento)) it[horaRecolhimento] = req.horaRecolhimento.trim()
                        it[updatedAt] = now
                    }

                    if (!req.respostaGerente.isNullOrBlank()) {
                        HospitalityMensagens.insert {
                            it[id] = UUID.randomUUID()
                            it[eventoId] = eventUuid
                            it[canal] = "client_quote"
                            it[autorTipo] = "manager"
                            it[autorNome] = caller.userName
                            it[mensagem] = req.respostaGerente.trim().take(1500)
                            it[createdAt] = now
                        }
                    }

                    val row = HospitalityEventos.selectAll().where { HospitalityEventos.id eq eventUuid }.single()
                    row.toEventDTO(
                        loadEventItemsMap(listOf(eventUuid))[eventUuid].orEmpty(),
                        loadEventMessagesMap(listOf(eventUuid), publicOnly = false)[eventUuid].orEmpty()
                    )
                } ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Event not found or invalid quote state"))

                broadcastHospitalityEvent(updated.lojaId, updated.id, updated.status, "quote_updated", updated.envolveCozinha)
                call.respond(ApiResponse(success = true, data = updated))
            }

            // PATCH /api/hospitality/events/{id}/status - Staff / Manager updates execution stage & return equipment
            patch("/events/{id}/status") {
                val caller = call.requireHospitalityAccess() ?: return@patch
                val eventUuid = runCatching { UUID.fromString(call.parameters["id"]) }.getOrNull()
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid event ID"))
                val req = runCatching { call.receive<UpdateHospitalityStatusRequest>() }.getOrNull()
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid payload"))

                val result = dbQuery {
                    val ev = HospitalityEventos.selectAll()
                        .where { (HospitalityEventos.id eq eventUuid) and (HospitalityEventos.lojaId eq caller.lojaUuid) }
                        .singleOrNull() ?: return@dbQuery Pair(HttpStatusCode.NotFound, "Event not found") to null

                    val currentStatus = ev[HospitalityEventos.status]
                    val targetStatus = req.status?.trim()?.takeIf { it.isNotBlank() } ?: currentStatus
                    if (!canTransitionHospitalityStatus(currentStatus, targetStatus, caller.isManager)) {
                        return@dbQuery Pair(HttpStatusCode.Forbidden, "Transition $currentStatus -> $targetStatus not allowed") to null
                    }

                    HospitalityEventos.update({ HospitalityEventos.id eq eventUuid }) {
                        it[status] = targetStatus
                        if (req.equipamentosRecolhidos != null) it[equipamentosRecolhidos] = req.equipamentosRecolhidos
                        if (req.notasCozinhaChef != null) it[notasCozinhaChef] = req.notasCozinhaChef.trim().take(2000)
                        if (req.assumeOwnership || (targetStatus == "preparing" && ev[HospitalityEventos.responsavelId] == null)) {
                            it[responsavelId] = caller.userUuid
                            it[responsavelNome] = caller.userName
                        }
                        it[updatedAt] = Instant.now()
                    }
                    val row = HospitalityEventos.selectAll().where { HospitalityEventos.id eq eventUuid }.single()
                    Pair(HttpStatusCode.OK, "") to row.toEventDTO(
                        loadEventItemsMap(listOf(eventUuid))[eventUuid].orEmpty(),
                        loadEventMessagesMap(listOf(eventUuid), publicOnly = false)[eventUuid].orEmpty()
                    )
                }

                val (errPair, dto) = result
                if (dto == null) {
                    return@patch call.respond(errPair.first, ApiResponse<HospitalityEventDTO>(success = false, error = errPair.second))
                }
                broadcastHospitalityEvent(dto.lojaId, dto.id, dto.status, "status_updated", dto.envolveCozinha)
                call.respond(ApiResponse(success = true, data = dto))
            }

            // PATCH /api/hospitality/events/{id}/billing - Manager B2B invoice / payment status
            patch("/events/{id}/billing") {
                val caller = call.requireHospitalityManager() ?: return@patch
                val eventUuid = runCatching { UUID.fromString(call.parameters["id"]) }.getOrNull()
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid event ID"))
                val req = runCatching { call.receive<UpdateHospitalityBillingRequest>() }.getOrNull()
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid payload"))

                val cleanPayStatus = req.pagamentoStatus.lowercase().takeIf { it in VALID_PAYMENT_STATUSES }
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityEventDTO>(success = false, error = "Invalid payment status"))
                val cleanMethod = req.pagamentoMetodo.lowercase().takeIf { it in VALID_PAYMENT_METHODS } ?: "b2b_invoice"

                val dto = dbQuery {
                    val count = HospitalityEventos.update({
                        (HospitalityEventos.id eq eventUuid) and (HospitalityEventos.lojaId eq caller.lojaUuid)
                    }) {
                        it[pagamentoStatus] = cleanPayStatus
                        it[pagamentoMetodo] = cleanMethod
                        it[faturaReferencia] = req.faturaReferencia?.trim()?.take(100)
                        if (req.costCentrePo != null) it[costCentrePo] = req.costCentrePo.trim().take(120)
                        it[updatedAt] = Instant.now()
                    }
                    if (count == 0) return@dbQuery null
                    val row = HospitalityEventos.selectAll().where { HospitalityEventos.id eq eventUuid }.single()
                    row.toEventDTO(
                        loadEventItemsMap(listOf(eventUuid))[eventUuid].orEmpty(),
                        loadEventMessagesMap(listOf(eventUuid), publicOnly = false)[eventUuid].orEmpty()
                    )
                } ?: return@patch call.respond(HttpStatusCode.NotFound, ApiResponse<HospitalityEventDTO>(success = false, error = "Event not found"))

                call.respond(ApiResponse(success = true, data = dto))
            }

            // POST /api/hospitality/events/{id}/messages - Internal Chef/Hospitality notes OR Manager client quote reply
            post("/events/{id}/messages") {
                val caller = call.requireHospitalityOrKitchen() ?: return@post
                val eventUuid = runCatching { UUID.fromString(call.parameters["id"]) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityMessageDTO>(success = false, error = "Invalid event ID"))
                val req = runCatching { call.receive<HospitalityMessageInput>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityMessageDTO>(success = false, error = "Invalid payload"))

                val msgText = req.mensagem.trim().take(1500)
                if (msgText.isBlank()) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<HospitalityMessageDTO>(success = false, error = "Message cannot be empty"))
                }
                val channel = if (req.canal == "client_quote") "client_quote" else "internal_prep"
                if (channel == "client_quote" && !caller.isManager) {
                    return@post call.respond(HttpStatusCode.Forbidden, ApiResponse<HospitalityMessageDTO>(success = false, error = "Only managers can reply to client quotes"))
                }

                val authorType = when {
                    caller.isManager -> "manager"
                    caller.hasKitchen && !caller.hasHospitality -> "chef"
                    else -> "hospitality"
                }

                val created = dbQuery {
                    val ev = HospitalityEventos.selectAll()
                        .where { (HospitalityEventos.id eq eventUuid) and (HospitalityEventos.lojaId eq caller.lojaUuid) }
                        .singleOrNull() ?: return@dbQuery null
                    val mid = UUID.randomUUID()
                    val now = Instant.now()
                    HospitalityMensagens.insert {
                        it[id] = mid
                        it[eventoId] = eventUuid
                        it[canal] = channel
                        it[autorTipo] = authorType
                        it[autorNome] = caller.userName
                        it[mensagem] = msgText
                        it[createdAt] = now
                    }
                    Triple(
                        ev[HospitalityEventos.envolveCozinha],
                        ev[HospitalityEventos.status],
                        HospitalityMessageDTO(mid.toString(), channel, authorType, caller.userName, msgText, now.toString())
                    )
                } ?: return@post call.respond(HttpStatusCode.NotFound, ApiResponse<HospitalityMessageDTO>(success = false, error = "Event not found"))

                broadcastHospitalityEvent(caller.lojaId, eventUuid.toString(), created.second, "message_added", created.first || channel == "internal_prep")
                call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = created.third))
            }
        }
    }
}
