package com.menupro.server.plugins

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.ConfiguracoesSistema
import com.menupro.server.models.ApiResponse
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.sql.selectAll
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

const val MODULES_JSON_KEY = "modulos_ativos"

val ALL_STORE_MODULES = listOf(
    "mesas",
    "cozinha",
    "delivery",
    "reservas",
    "fidelidade",
    "gorjetas",
    "kiosk",
    "relatorios",
    "avaliacoes",
    "impressora",
    "estoque"
)

val DEFAULT_STORE_MODULES: Map<String, Boolean> = ALL_STORE_MODULES.associateWith { true }

private val moduleJson = Json { ignoreUnknownKeys = true }

@Serializable
data class StorePresetDTO(
    val code: String,
    val modoOperacao: String,
    val totemUsarMesasEatIn: Boolean,
    val quantidadeMesasSugerida: Int,
    val modulosAtivos: Map<String, Boolean>
)

object StorePresets {
    val RESTAURANTE_COMPLETO = StorePresetDTO(
        code = "restaurante_completo",
        modoOperacao = "mesa_pos_pago",
        totemUsarMesasEatIn = true,
        quantidadeMesasSugerida = 8,
        modulosAtivos = DEFAULT_STORE_MODULES
    )

    val CAFETERIA_TOTEM = StorePresetDTO(
        code = "cafeteria_totem",
        modoOperacao = "totem_pre_pago",
        totemUsarMesasEatIn = false,
        quantidadeMesasSugerida = 0,
        modulosAtivos = linkedMapOf(
            "mesas" to false,
            "cozinha" to true,
            "delivery" to false,
            "reservas" to false,
            "fidelidade" to true,
            "gorjetas" to false,
            "kiosk" to true,
            "relatorios" to true,
            "avaliacoes" to true,
            "impressora" to true,
            "estoque" to true
        )
    )

    val DELIVERY_EXPRESS = StorePresetDTO(
        code = "delivery_express",
        modoOperacao = "mesa_pos_pago",
        totemUsarMesasEatIn = false,
        quantidadeMesasSugerida = 0,
        modulosAtivos = linkedMapOf(
            "mesas" to false,
            "cozinha" to true,
            "delivery" to true,
            "reservas" to false,
            "fidelidade" to true,
            "gorjetas" to false,
            "kiosk" to false,
            "relatorios" to true,
            "avaliacoes" to true,
            "impressora" to true,
            "estoque" to true
        )
    )

    val ALL: List<StorePresetDTO> = listOf(
        RESTAURANTE_COMPLETO,
        CAFETERIA_TOTEM,
        DELIVERY_EXPRESS
    )

    fun byCode(code: String?): StorePresetDTO? =
        ALL.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) }

    fun normalizeModules(raw: Map<String, Boolean>?): Map<String, Boolean> {
        val result = LinkedHashMap<String, Boolean>(ALL_STORE_MODULES.size)
        for (key in ALL_STORE_MODULES) {
            result[key] = raw?.get(key) ?: true
        }
        return result
    }

    fun parseModulesFromIntegracoes(integracoesRaw: String?): Map<String, Boolean> {
        if (integracoesRaw.isNullOrBlank()) return DEFAULT_STORE_MODULES
        val obj = runCatching { moduleJson.parseToJsonElement(integracoesRaw).jsonObject }
            .getOrNull() ?: return DEFAULT_STORE_MODULES
        val modObj = obj[MODULES_JSON_KEY]?.let {
            runCatching { it.jsonObject }.getOrNull()
        } ?: return DEFAULT_STORE_MODULES
        val parsed = mutableMapOf<String, Boolean>()
        for (key in ALL_STORE_MODULES) {
            val prim = modObj[key]?.let { runCatching { it.jsonPrimitive }.getOrNull() }
            if (prim != null) {
                parsed[key] = prim.booleanOrNull
                    ?: prim.contentOrNull?.toBooleanStrictOrNull()
                    ?: true
            }
        }
        return normalizeModules(parsed)
    }
}

object StoreModuleCache {
    private data class CachedModules(
        val modules: Map<String, Boolean>,
        val expiresAtMs: Long
    )

    private const val TTL_MS = 30_000L
    private val cache = ConcurrentHashMap<UUID, CachedModules>()

    fun invalidate(lojaId: UUID) {
        cache.remove(lojaId)
    }

    fun resetForTests() {
        cache.clear()
    }

    suspend fun getModules(lojaId: UUID): Map<String, Boolean> {
        val now = System.currentTimeMillis()
        val cached = cache[lojaId]
        if (cached != null && now < cached.expiresAtMs) {
            return cached.modules
        }

        val modules = try {
            dbQuery {
                val raw = ConfiguracoesSistema.selectAll()
                    .where { ConfiguracoesSistema.lojaId eq lojaId }
                    .singleOrNull()
                    ?.get(ConfiguracoesSistema.integracoesJson)
                StorePresets.parseModulesFromIntegracoes(raw)
            }
        } catch (_: Exception) {
            DEFAULT_STORE_MODULES
        }

        if (cache.size > 5_000) {
            cache.entries.removeIf { now >= it.value.expiresAtMs }
        }
        cache[lojaId] = CachedModules(modules = modules, expiresAtMs = now + TTL_MS)
        return modules
    }

    suspend fun isEnabled(lojaId: UUID, moduleKey: String): Boolean {
        return getModules(lojaId)[moduleKey] != false
    }
}

suspend fun ApplicationCall.requireModuleEnabled(principal: JWTPrincipal, moduleKey: String): Boolean {
    if (principal.getPerfil() == "super_admin") return true
    val lojaUuid = runCatching { UUID.fromString(principal.getLojaId()) }.getOrNull() ?: return false
    if (!StoreModuleCache.isEnabled(lojaUuid, moduleKey)) {
        respond(
            HttpStatusCode.Forbidden,
            ApiResponse<Map<String, String>>(
                success = false,
                error = "Módulo '$moduleKey' está desativado para esta loja."
            )
        )
        return false
    }
    return true
}

fun Route.requireModule(moduleKey: String) {
    intercept(ApplicationCallPipeline.Call) {
        val principal = call.principal<JWTPrincipal>() ?: return@intercept
        if (principal.getPerfil() == "super_admin") return@intercept
        val lojaUuid = runCatching { UUID.fromString(principal.getLojaId()) }.getOrNull() ?: return@intercept
        if (!StoreModuleCache.isEnabled(lojaUuid, moduleKey)) {
            call.respond(
                HttpStatusCode.Forbidden,
                ApiResponse<Map<String, String>>(
                    success = false,
                    error = "Módulo '$moduleKey' está desativado para esta loja."
                )
            )
            finish()
        }
    }
}

