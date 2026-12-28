package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.ConfiguracoesSistema
import com.menupro.server.database.tables.Lojas
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.DEFAULT_STORE_MODULES
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.StorePresets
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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.sql.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

private const val REGION_JSON_KEY = "regiao"
private const val OPERATION_JSON_KEY = "operacao"
private val configJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val VALID_COUNTRIES = setOf("BR", "UK")
private val VALID_OPERATION_MODES = setOf("mesa_pos_pago", "totem_pre_pago")
private val VALID_TERMINAL_PROVIDERS = setOf("demo_contactless", "sumup", "stripe_terminal", "dojo")
private val VALID_PAYMENT_METHODS = setOf("pix", "dinheiro", "credito", "debito", "voucher")
private val DEFAULT_BR_METHODS = listOf("pix", "dinheiro", "credito", "debito", "voucher")
private val DEFAULT_UK_METHODS = listOf("credito", "debito", "dinheiro", "voucher")

@Serializable
data class StoreSettingsDTO(
    val nomeEstabelecimento: String = "MesaDigital Pro",
    val mensagemRodapeTicket: String = "Obrigado pela preferencia!",
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val fusoHorario: String = "America/Sao_Paulo",
    val metodosPagamento: List<String> = DEFAULT_BR_METHODS,
    val gorjetaPadraoSugerida: Int = 10,
    val permiteDescontoMaximoPercentual: Double = 20.0,
    val modoOperacao: String = "mesa_pos_pago",
    val totemPermitirPagarNoCaixa: Boolean = true,
    val totemUsarMesasEatIn: Boolean = true,
    val totemTerminalProvedor: String = "demo_contactless",
    val totemTerminalId: String = "",
    val modulosAtivos: Map<String, Boolean> = DEFAULT_STORE_MODULES
)

@Serializable
data class UpdateStoreSettingsRequest(
    val nomeEstabelecimento: String? = null,
    val mensagemRodapeTicket: String? = null,
    val pais: String? = null,
    val idioma: String? = null,
    val moeda: String? = null,
    val simboloMoeda: String? = null,
    val fusoHorario: String? = null,
    val metodosPagamento: List<String>? = null,
    val gorjetaPadraoSugerida: Int? = null,
    val permiteDescontoMaximoPercentual: Double? = null,
    val modoOperacao: String? = null,
    val totemPermitirPagarNoCaixa: Boolean? = null,
    val totemUsarMesasEatIn: Boolean? = null,
    val totemTerminalProvedor: String? = null,
    val totemTerminalId: String? = null
)

private fun parseConfigJsonObject(raw: String?): JsonObject {
    if (raw.isNullOrBlank()) return JsonObject(emptyMap())
    return runCatching { configJson.parseToJsonElement(raw).jsonObject }
        .getOrElse { JsonObject(emptyMap()) }
}

private fun regionPresetDefaults(pais: String): StoreSettingsDTO = if (pais.uppercase() == "UK") {
    StoreSettingsDTO(
        nomeEstabelecimento = "London Met",
        mensagemRodapeTicket = "Thank you for visiting!",
        pais = "UK",
        idioma = "en-GB",
        moeda = "GBP",
        simboloMoeda = "£",
        fusoHorario = "Europe/London",
        metodosPagamento = DEFAULT_UK_METHODS
    )
} else {
    StoreSettingsDTO(
        nomeEstabelecimento = "MesaDigital Pro",
        mensagemRodapeTicket = "Obrigado pela preferencia!",
        pais = "BR",
        idioma = "pt-BR",
        moeda = "BRL",
        simboloMoeda = "R$",
        fusoHorario = "America/Sao_Paulo",
        metodosPagamento = DEFAULT_BR_METHODS
    )
}

/**
 * Ensures store admins/managers cannot change region, language, currency or timezone.
 * Those fields are managed exclusively by Super-Admin.
 * Omitted/blank fields or identical values remain allowed for backward compatibility.
 */
fun validateStoreRegionLock(current: StoreSettingsDTO, req: UpdateStoreSettingsRequest): String? {
    val attemptedPais = req.pais?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
    val attemptedIdioma = req.idioma?.trim()?.takeIf { it.isNotBlank() }
    val attemptedMoeda = req.moeda?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
    val attemptedSimbolo = req.simboloMoeda?.trim()?.takeIf { it.isNotBlank() }
    val attemptedFuso = req.fusoHorario?.trim()?.takeIf { it.isNotBlank() }

    val changed =
        (attemptedPais != null && !attemptedPais.equals(current.pais, ignoreCase = true)) ||
            (attemptedIdioma != null && !attemptedIdioma.equals(current.idioma, ignoreCase = true)) ||
            (attemptedMoeda != null && !attemptedMoeda.equals(current.moeda, ignoreCase = true)) ||
            (attemptedSimbolo != null && attemptedSimbolo != current.simboloMoeda) ||
            (attemptedFuso != null && !attemptedFuso.equals(current.fusoHorario, ignoreCase = true))

    return if (changed) {
        "País, idioma e moeda são definidos exclusivamente pelo Super-Admin."
    } else {
        null
    }
}

/**
 * Loads the store's configured ZoneId inside an active Exposed transaction.
 * Falls back safely to America/Sao_Paulo.
 */
fun loadStoreZone(lojaUuid: UUID): ZoneId {
    val raw = ConfiguracoesSistema.selectAll()
        .where { ConfiguracoesSistema.lojaId eq lojaUuid }
        .singleOrNull()
        ?.get(ConfiguracoesSistema.integracoesJson)
    val regionObj = parseConfigJsonObject(raw)[REGION_JSON_KEY]?.let {
        runCatching { it.jsonObject }.getOrNull()
    }
    val tz = regionObj?.get("fuso_horario")?.jsonPrimitive?.contentOrNull?.trim()
    return if (!tz.isNullOrBlank()) {
        runCatching { ZoneId.of(tz) }.getOrDefault(ZoneId.of("America/Sao_Paulo"))
    } else {
        ZoneId.of("America/Sao_Paulo")
    }
}

/**
 * Loads full store settings inside an active Exposed transaction.
 */
fun loadStoreSettings(lojaUuid: UUID): StoreSettingsDTO {
    val lojaNome = Lojas.selectAll()
        .where { Lojas.id eq lojaUuid }
        .singleOrNull()
        ?.get(Lojas.nome)
        ?.takeIf { it.isNotBlank() }
        ?: "MesaDigital Pro"

    val cfgRow = ConfiguracoesSistema.selectAll()
        .where { ConfiguracoesSistema.lojaId eq lojaUuid }
        .singleOrNull()

    val rootObj = parseConfigJsonObject(cfgRow?.get(ConfiguracoesSistema.integracoesJson))
    val regionObj = rootObj[REGION_JSON_KEY]?.let {
        runCatching { it.jsonObject }.getOrNull()
    }

    val pais = regionObj?.get("pais")?.jsonPrimitive?.contentOrNull?.uppercase()
        ?.takeIf { it in VALID_COUNTRIES } ?: "BR"
    val preset = regionPresetDefaults(pais)

    val idioma = regionObj?.get("idioma")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: preset.idioma
    val moeda = regionObj?.get("moeda")?.jsonPrimitive?.contentOrNull?.uppercase()?.takeIf { it.isNotBlank() } ?: preset.moeda
    val simboloMoeda = regionObj?.get("simbolo_moeda")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: preset.simboloMoeda
    val fusoHorario = regionObj?.get("fuso_horario")?.jsonPrimitive?.contentOrNull?.takeIf { raw ->
        raw.isNotBlank() && runCatching { ZoneId.of(raw) }.isSuccess
    } ?: preset.fusoHorario

    val metodosPagamento = regionObj?.get("metodos_pagamento")?.let { el ->
        runCatching {
            el.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull?.lowercase()?.trim() }
                .filter { it in VALID_PAYMENT_METHODS }
                .distinct()
        }.getOrNull()
    }?.takeIf { it.isNotEmpty() } ?: preset.metodosPagamento

    val nomeEstabelecimento = cfgRow?.get(ConfiguracoesSistema.nomeEstabelecimento)
        ?.takeIf { it.isNotBlank() } ?: lojaNome
    val mensagemRodape = cfgRow?.get(ConfiguracoesSistema.mensagemRodapeTicket)
        ?.takeIf { it.isNotBlank() } ?: preset.mensagemRodapeTicket
    val gorjetaPadrao = cfgRow?.get(ConfiguracoesSistema.gorjetaPadraoSugerida) ?: 10
    val descontoMax = cfgRow?.get(ConfiguracoesSistema.permiteDescontoMaximoPercentual)?.toDouble() ?: 20.0

    val opObj = rootObj[OPERATION_JSON_KEY]?.let {
        runCatching { it.jsonObject }.getOrNull()
    }
    val modoOperacao = opObj?.get("modo_operacao")?.jsonPrimitive?.contentOrNull?.lowercase()
        ?.takeIf { it in VALID_OPERATION_MODES } ?: "mesa_pos_pago"
    val permitirPagarNoCaixa = opObj?.get("totem_permitir_pagar_no_caixa")?.jsonPrimitive?.contentOrNull
        ?.toBooleanStrictOrNull() ?: true
    val usarMesasEatIn = opObj?.get("totem_usar_mesas_eat_in")?.jsonPrimitive?.contentOrNull
        ?.toBooleanStrictOrNull() ?: true
    val terminalProvedor = opObj?.get("totem_terminal_provedor")?.jsonPrimitive?.contentOrNull?.lowercase()
        ?.takeIf { it in VALID_TERMINAL_PROVIDERS } ?: "demo_contactless"
    val terminalId = opObj?.get("totem_terminal_id")?.jsonPrimitive?.contentOrNull.orEmpty()
    val modulosAtivos = StorePresets.parseModulesFromIntegracoes(cfgRow?.get(ConfiguracoesSistema.integracoesJson))

    return StoreSettingsDTO(
        nomeEstabelecimento = nomeEstabelecimento,
        mensagemRodapeTicket = mensagemRodape,
        pais = pais,
        idioma = idioma,
        moeda = moeda,
        simboloMoeda = simboloMoeda,
        fusoHorario = fusoHorario,
        metodosPagamento = metodosPagamento,
        gorjetaPadraoSugerida = gorjetaPadrao,
        permiteDescontoMaximoPercentual = descontoMax,
        modoOperacao = modoOperacao,
        totemPermitirPagarNoCaixa = permitirPagarNoCaixa,
        totemUsarMesasEatIn = usarMesasEatIn,
        totemTerminalProvedor = terminalProvedor,
        totemTerminalId = terminalId,
        modulosAtivos = modulosAtivos
    )
}

fun Route.configuracoesRoutes() {
    authenticate("auth-jwt") {
        route("/api/configuracoes") {

            // GET /api/configuracoes - Available to any authenticated user of the store
            get {
                val principal = call.requireRoles() ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val settings = dbQuery { loadStoreSettings(lojaUuid) }
                    call.respond(ApiResponse(success = true, data = settings))
                } catch (e: Exception) {
                    call.application.log.error("Error loading store settings", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<StoreSettingsDTO>(success = false, error = "Erro ao carregar configurações")
                    )
                }
            }

            // PUT /api/configuracoes - Admin / Gerente only
            put {
                val principal = call.requireRoles("admin", "gerente") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()

                val req = try {
                    call.receive<UpdateStoreSettingsRequest>()
                } catch (_: Exception) {
                    return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<StoreSettingsDTO>(success = false, error = "Dados inválidos")
                    )
                }

                try {
                    val (status, result) = dbQuery {
                        val current = loadStoreSettings(lojaUuid)

                        val regionLockError = validateStoreRegionLock(current, req)
                        if (regionLockError != null) {
                            return@dbQuery HttpStatusCode.Forbidden to ApiResponse<StoreSettingsDTO>(
                                success = false,
                                error = regionLockError
                            )
                        }

                        val targetPais = current.pais
                        val targetIdioma = current.idioma
                        val targetMoeda = current.moeda
                        val targetSimbolo = current.simboloMoeda
                        val targetFuso = current.fusoHorario
                        val countryChanged = false
                        val preset = regionPresetDefaults(targetPais)

                        val rawMethods = req.metodosPagamento ?: current.metodosPagamento
                        val targetMethods = rawMethods
                            .map { it.trim().lowercase() }
                            .filter { it in VALID_PAYMENT_METHODS }
                            .filter { !(targetPais.equals("UK", ignoreCase = true) && it == "pix") }
                            .distinct()
                        if (targetMethods.isEmpty()) {
                            return@dbQuery HttpStatusCode.BadRequest to ApiResponse<StoreSettingsDTO>(
                                success = false,
                                error = "Selecione ao menos uma forma de pagamento válida."
                            )
                        }

                        val targetTip = req.gorjetaPadraoSugerida ?: current.gorjetaPadraoSugerida
                        if (targetTip !in 0..30) {
                            return@dbQuery HttpStatusCode.BadRequest to ApiResponse<StoreSettingsDTO>(
                                success = false,
                                error = "Gorjeta sugerida deve estar entre 0% e 30%."
                            )
                        }

                        val targetMaxDiscount = req.permiteDescontoMaximoPercentual
                            ?: current.permiteDescontoMaximoPercentual
                        if (targetMaxDiscount < 0.0 || targetMaxDiscount > 100.0) {
                            return@dbQuery HttpStatusCode.BadRequest to ApiResponse<StoreSettingsDTO>(
                                success = false,
                                error = "Desconto máximo deve estar entre 0% e 100%."
                            )
                        }

                        val targetNome = req.nomeEstabelecimento?.trim()?.takeIf { it.isNotBlank() }
                            ?: current.nomeEstabelecimento
                        val targetRodape = req.mensagemRodapeTicket?.trim()?.takeIf { it.isNotBlank() }
                            ?: if (countryChanged) preset.mensagemRodapeTicket else current.mensagemRodapeTicket

                        val targetModoOperacao = req.modoOperacao?.trim()?.lowercase() ?: current.modoOperacao
                        if (targetModoOperacao !in VALID_OPERATION_MODES) {
                            return@dbQuery HttpStatusCode.BadRequest to ApiResponse<StoreSettingsDTO>(
                                success = false,
                                error = "Modo de operação inválido. Use mesa_pos_pago ou totem_pre_pago."
                            )
                        }
                        val targetPermitirCaixa = req.totemPermitirPagarNoCaixa ?: current.totemPermitirPagarNoCaixa
                        val targetUsarMesasEatIn = req.totemUsarMesasEatIn ?: current.totemUsarMesasEatIn
                        val targetTerminalProvedor = req.totemTerminalProvedor?.trim()?.lowercase() ?: current.totemTerminalProvedor
                        if (targetTerminalProvedor !in VALID_TERMINAL_PROVIDERS) {
                            return@dbQuery HttpStatusCode.BadRequest to ApiResponse<StoreSettingsDTO>(
                                success = false,
                                error = "Provedor de terminal inválido."
                            )
                        }
                        val targetTerminalId = req.totemTerminalId?.trim() ?: current.totemTerminalId

                        // CRITICAL: Merge only "regiao" and "operacao" inside integracoes_json to preserve other keys
                        val existing = ConfiguracoesSistema.selectAll()
                            .where { ConfiguracoesSistema.lojaId eq lojaUuid }
                            .singleOrNull()
                        val existingJson = parseConfigJsonObject(existing?.get(ConfiguracoesSistema.integracoesJson))
                        val merged = existingJson.toMutableMap()
                        val regionMap = linkedMapOf<String, JsonElement>(
                            "pais" to JsonPrimitive(targetPais),
                            "idioma" to JsonPrimitive(targetIdioma),
                            "moeda" to JsonPrimitive(targetMoeda),
                            "simbolo_moeda" to JsonPrimitive(targetSimbolo),
                            "fuso_horario" to JsonPrimitive(targetFuso),
                            "metodos_pagamento" to JsonArray(targetMethods.map { JsonPrimitive(it) })
                        )
                        merged[REGION_JSON_KEY] = JsonObject(regionMap)
                        val operationMap = linkedMapOf<String, JsonElement>(
                            "modo_operacao" to JsonPrimitive(targetModoOperacao),
                            "totem_permitir_pagar_no_caixa" to JsonPrimitive(targetPermitirCaixa),
                            "totem_usar_mesas_eat_in" to JsonPrimitive(targetUsarMesasEatIn),
                            "totem_terminal_provedor" to JsonPrimitive(targetTerminalProvedor),
                            "totem_terminal_id" to JsonPrimitive(targetTerminalId)
                        )
                        merged[OPERATION_JSON_KEY] = JsonObject(operationMap)
                        val serialized = configJson.encodeToString(JsonObject(merged))
                        val now = Instant.now()
                        val maxDiscBd = BigDecimal.valueOf(targetMaxDiscount).setScale(2, RoundingMode.HALF_UP)

                        if (existing == null) {
                            ConfiguracoesSistema.insert {
                                it[id] = UUID.randomUUID()
                                it[lojaId] = lojaUuid
                                it[nomeEstabelecimento] = targetNome
                                it[mensagemRodapeTicket] = targetRodape
                                it[gorjetaPadraoSugerida] = targetTip
                                it[permiteDescontoMaximoPercentual] = maxDiscBd
                                it[integracoesJson] = serialized
                                it[updatedAt] = now
                                it[updatedPor] = userUuid
                            }
                        } else {
                            ConfiguracoesSistema.update({ ConfiguracoesSistema.lojaId eq lojaUuid }) {
                                it[nomeEstabelecimento] = targetNome
                                it[mensagemRodapeTicket] = targetRodape
                                it[gorjetaPadraoSugerida] = targetTip
                                it[permiteDescontoMaximoPercentual] = maxDiscBd
                                it[integracoesJson] = serialized
                                it[updatedAt] = now
                                it[updatedPor] = userUuid
                            }
                        }

                        // Keep lojas.nome in sync
                        Lojas.update({ Lojas.id eq lojaUuid }) {
                            it[nome] = targetNome
                            it[updatedAt] = now
                        }

                        Auditoria.insert {
                            it[id] = UUID.randomUUID()
                            it[lojaId] = lojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "configuracoes_sistema"
                            it[usuarioId] = userUuid
                            it[usuarioNome] = principal.getNome()
                            it[perfilUsuario] = principal.getPerfil()
                            it[descricao] = "Configurações atualizadas: $targetPais ($targetIdioma / $targetMoeda / $targetFuso / $targetModoOperacao)"
                            it[createdAt] = now
                        }

                        val saved = StoreSettingsDTO(
                            nomeEstabelecimento = targetNome,
                            mensagemRodapeTicket = targetRodape,
                            pais = targetPais,
                            idioma = targetIdioma,
                            moeda = targetMoeda,
                            simboloMoeda = targetSimbolo,
                            fusoHorario = targetFuso,
                            metodosPagamento = targetMethods,
                            gorjetaPadraoSugerida = targetTip,
                            permiteDescontoMaximoPercentual = maxDiscBd.toDouble(),
                            modoOperacao = targetModoOperacao,
                            totemPermitirPagarNoCaixa = targetPermitirCaixa,
                            totemUsarMesasEatIn = targetUsarMesasEatIn,
                            totemTerminalProvedor = targetTerminalProvedor,
                            totemTerminalId = targetTerminalId,
                            modulosAtivos = current.modulosAtivos
                        )
                        HttpStatusCode.OK to ApiResponse(
                            success = true,
                            data = saved,
                            message = if (targetIdioma.startsWith("en")) "Settings saved!" else "Configurações salvas!"
                        )
                    }

                    if (status == HttpStatusCode.OK && result.data != null) {
                        val d = result.data
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(
                                type = "settings_updated",
                                lojaId = lojaUuid.toString(),
                                payload = mapOf(
                                    "pais" to d.pais,
                                    "idioma" to d.idioma,
                                    "moeda" to d.moeda,
                                    "simboloMoeda" to d.simboloMoeda,
                                    "modoOperacao" to d.modoOperacao
                                )
                            ),
                            targetRoles = null
                        )
                    }
                    call.respond(status, result)
                } catch (e: Exception) {
                    call.application.log.error("Error updating store settings", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<StoreSettingsDTO>(success = false, error = "Erro ao salvar configurações")
                    )
                }
            }
        }
    }
}

