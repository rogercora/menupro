package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Cargos
import com.menupro.server.database.tables.ConfiguracoesSistema
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.USER_ASSIGNABLE_MODULES
import com.menupro.server.plugins.UserModuleCache
import com.menupro.server.plugins.defaultUserModulesForRole
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.parseUserModulesJson
import com.menupro.server.plugins.requireRoles
import com.menupro.server.plugins.serializeUserModulesMap
import com.menupro.server.services.parseAllowedZoneIds
import com.menupro.server.services.serializeAllowedZoneIds
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import java.text.Normalizer
import java.time.Instant
import java.util.UUID

private val CUSTOM_CARGO_BASE_PERFIS = setOf("colaborador", "gerente", "cheff", "garcom", "caixa", "entregador")
private val cargoJson = Json { ignoreUnknownKeys = true }

private data class StarterCargoSpec(
    val slug: String,
    val namePt: String,
    val nameEn: String,
    val descPt: String,
    val descEn: String,
    val perfilBase: String,
    val recebeGorjeta: Boolean
)

private val STARTER_CARGOS = listOf(
    StarterCargoSpec("admin", "Administrador", "Admin", "Acesso administrativo total da loja", "Full store administrative access", "admin", false),
    StarterCargoSpec("gerente", "Gerente", "Manager", "Gestão operacional da loja", "Store operations management", "gerente", false),
    StarterCargoSpec("cheff", "Cozinha / Cheff", "Kitchen / Chef", "Fila de pedidos na cozinha (KDS)", "Kitchen order queue (KDS)", "cheff", false),
    StarterCargoSpec("garcom", "Garçom", "Waiter", "Atendimento de mesas e salão", "Table service and floor", "garcom", true),
    StarterCargoSpec("caixa", "Caixa", "Till / Cashier", "Pagamentos, fechamento e venda rápida", "Payments, billing & quick sale", "caixa", false),
    StarterCargoSpec("entregador", "Entregador", "Courier / Driver", "Entregas e rotas", "Deliveries and routes", "entregador", false),
    StarterCargoSpec("hospitality", "Hospitality & Eventos", "Hospitality Coordinator", "Execução de eventos e catering B2B", "B2B events & catering execution", "colaborador", false)
)

@Serializable
data class CargoDTO(
    val id: String,
    val nome: String,
    val descricao: String? = null,
    val slug: String,
    val perfilBase: String,
    val modulosPermitidos: Map<String, Boolean> = emptyMap(),
    val estoqueZonasPermitidas: List<String> = emptyList(),
    val recebeGorjetaPadrao: Boolean = false,
    val sistema: Boolean = false,
    val ativo: Boolean = true,
    val usuariosCount: Int = 0
)

@Serializable
data class UpsertCargoRequest(
    val nome: String,
    val descricao: String? = null,
    val perfilBase: String,
    val modulosPermitidos: Map<String, Boolean> = emptyMap(),
    val estoqueZonasPermitidas: List<String> = emptyList(),
    val recebeGorjetaPadrao: Boolean = false,
    val aplicarNosUsuarios: Boolean = true
)

private fun isUkStore(lojaUuid: UUID): Boolean {
    val raw = ConfiguracoesSistema.selectAll()
        .where { ConfiguracoesSistema.lojaId eq lojaUuid }
        .singleOrNull()
        ?.get(ConfiguracoesSistema.integracoesJson)
        ?: return false
    return runCatching {
        val regiao = cargoJson.parseToJsonElement(raw).jsonObject["regiao"]?.jsonObject
        regiao?.get("pais")?.jsonPrimitive?.content.equals("UK", ignoreCase = true)
    }.getOrDefault(false)
}

internal fun ensureStarterCargosForStore(lojaUuid: UUID) {
    val existingSlugs = Cargos.selectAll()
        .where { Cargos.lojaId eq lojaUuid }
        .map { it[Cargos.slug] }
        .toSet()
    val missing = STARTER_CARGOS.filter { it.slug !in existingSlugs }
    if (missing.isEmpty()) return

    val uk = isUkStore(lojaUuid)
    val now = Instant.now()
    for (spec in missing) {
        val mods = defaultUserModulesForRole(spec.perfilBase, acessoEstoque = (spec.perfilBase == "admin" || spec.perfilBase == "gerente"))
            .toMutableMap()
        if (spec.slug == "hospitality") {
            mods["hospitality"] = true
        }
        val zonesJson = if (spec.perfilBase == "admin" || spec.perfilBase == "gerente") {
            serializeAllowedZoneIds(listOf("*"))
        } else {
            serializeAllowedZoneIds(emptyList())
        }
        Cargos.insert {
            it[id] = UUID.randomUUID()
            it[lojaId] = lojaUuid
            it[nome] = if (uk) spec.nameEn else spec.namePt
            it[descricao] = if (uk) spec.descEn else spec.descPt
            it[slug] = spec.slug
            it[perfilBase] = spec.perfilBase
            it[modulosPermitidos] = serializeUserModulesMap(mods)
            it[estoqueZonasPermitidas] = zonesJson
            it[recebeGorjetaPadrao] = spec.recebeGorjeta
            it[sistema] = true
            it[ativo] = true
            it[createdAt] = now
            it[updatedAt] = now
        }
    }
}

private fun normalizeCargoSlug(name: String, existingSlugs: Set<String>): String {
    val ascii = Normalizer.normalize(name.trim(), Normalizer.Form.NFD)
        .replace("\\p{Mn}+".toRegex(), "")
        .lowercase()
        .replace("[^a-z0-9]+".toRegex(), "-")
        .trim('-')
        .ifBlank { "cargo" }
        .take(45)
    if (ascii !in existingSlugs) return ascii
    var counter = 2
    while ("$ascii-$counter" in existingSlugs) counter++
    return "$ascii-$counter".take(60)
}

private fun buildCargoModsMap(perfilBase: String, requested: Map<String, Boolean>): Map<String, Boolean> {
    if (perfilBase == "admin") return USER_ASSIGNABLE_MODULES.associateWith { true }
    val normalized = defaultUserModulesForRole(perfilBase, acessoEstoque = (perfilBase == "gerente")).toMutableMap()
    for ((k, v) in requested) {
        if (k in normalized) normalized[k] = v
    }
    if (perfilBase == "gerente") {
        normalized["estoque"] = true
    }
    return normalized
}

private fun ResultRow.toCargoDTO(userCounts: Map<UUID, Int>): CargoDTO {
    val cId = this[Cargos.id].value
    val base = this[Cargos.perfilBase]
    val rawMods = parseUserModulesJson(this[Cargos.modulosPermitidos]) ?: defaultUserModulesForRole(base, base == "gerente")
    val zones = if (base == "admin" || base == "gerente") {
        listOf("*")
    } else {
        parseAllowedZoneIds(this[Cargos.estoqueZonasPermitidas])
    }
    return CargoDTO(
        id = cId.toString(),
        nome = this[Cargos.nome],
        descricao = this[Cargos.descricao],
        slug = this[Cargos.slug],
        perfilBase = base,
        modulosPermitidos = rawMods,
        estoqueZonasPermitidas = zones,
        recebeGorjetaPadrao = this[Cargos.recebeGorjetaPadrao],
        sistema = this[Cargos.sistema],
        ativo = this[Cargos.ativo],
        usuariosCount = userCounts[cId] ?: 0
    )
}

fun Route.cargosRoutes() {
    authenticate("auth-jwt") {
        route("/api/cargos") {

            // GET /api/cargos - List store roles (Admin & Manager read, auto-seeding starter roles)
            get {
                val principal = call.requireRoles("admin", "gerente") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                val list = dbQuery {
                    ensureStarterCargosForStore(lojaUuid)
                    val counts = Usuarios.selectAll()
                        .where { (Usuarios.lojaId eq lojaUuid) and Usuarios.cargoId.isNotNull() }
                        .mapNotNull { it[Usuarios.cargoId] }
                        .groupingBy { it }
                        .eachCount()

                    Cargos.selectAll()
                        .where { (Cargos.lojaId eq lojaUuid) and (Cargos.ativo eq true) }
                        .orderBy(Cargos.sistema to SortOrder.DESC, Cargos.nome to SortOrder.ASC)
                        .map { it.toCargoDTO(counts) }
                        .sortedWith(
                            compareByDescending<CargoDTO> { it.slug == "admin" }
                                .thenByDescending { it.sistema }
                                .thenBy { it.nome.lowercase() }
                        )
                }
                call.respond(ApiResponse(success = true, data = list))
            }

            // POST /api/cargos - Admin only creates custom roles
            post {
                val principal = call.requireRoles("admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val req = runCatching { call.receive<UpsertCargoRequest>() }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<CargoDTO>(success = false, error = "Invalid payload"))

                val nameClean = req.nome.trim().take(100)
                if (nameClean.isBlank()) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse<CargoDTO>(success = false, error = "Role name is required"))
                }
                val baseRole = req.perfilBase.trim().lowercase()
                if (baseRole !in CUSTOM_CARGO_BASE_PERFIS) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<CargoDTO>(success = false, error = "Invalid base tier for custom role")
                    )
                }

                val outcome = dbQuery {
                    ensureStarterCargosForStore(lojaUuid)
                    val duplicate = Cargos.selectAll()
                        .where {
                            (Cargos.lojaId eq lojaUuid) and
                                (Cargos.ativo eq true) and
                                (Cargos.nome.lowerCase() eq nameClean.lowercase())
                        }
                        .count() > 0
                    if (duplicate) {
                        return@dbQuery HttpStatusCode.Conflict to null
                    }

                    val existingSlugs = Cargos.selectAll()
                        .where { Cargos.lojaId eq lojaUuid }
                        .map { it[Cargos.slug] }
                        .toSet()
                    val slug = normalizeCargoSlug(nameClean, existingSlugs)
                    val mods = buildCargoModsMap(baseRole, req.modulosPermitidos)
                    val zonesJson = if (baseRole == "gerente") {
                        serializeAllowedZoneIds(listOf("*"))
                    } else {
                        serializeAllowedZoneIds(req.estoqueZonasPermitidas)
                    }
                    val newId = UUID.randomUUID()
                    val now = Instant.now()
                    Cargos.insert {
                        it[id] = newId
                        it[lojaId] = lojaUuid
                        it[nome] = nameClean
                        it[descricao] = req.descricao?.trim()?.takeIf { s -> s.isNotEmpty() }?.take(255)
                        it[Cargos.slug] = slug
                        it[perfilBase] = baseRole
                        it[modulosPermitidos] = serializeUserModulesMap(mods)
                        it[estoqueZonasPermitidas] = zonesJson
                        it[recebeGorjetaPadrao] = req.recebeGorjetaPadrao
                        it[sistema] = false
                        it[ativo] = true
                        it[createdAt] = now
                        it[updatedAt] = now
                    }
                    val created = Cargos.selectAll().where { Cargos.id eq newId }.single().toCargoDTO(emptyMap())
                    HttpStatusCode.Created to created
                }

                if (outcome.second == null) {
                    return@post call.respond(outcome.first, ApiResponse<CargoDTO>(success = false, error = "Role name already exists"))
                }
                call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = outcome.second))
            }

            // PUT /api/cargos/{id} - Admin only edits non-admin roles
            put("/{id}") {
                val principal = call.requireRoles("admin") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val cargoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<CargoDTO>(success = false, error = "Invalid role ID"))
                val req = runCatching { call.receive<UpsertCargoRequest>() }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<CargoDTO>(success = false, error = "Invalid payload"))

                val nameClean = req.nome.trim().take(100)
                if (nameClean.isBlank()) {
                    return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<CargoDTO>(success = false, error = "Role name is required"))
                }

                val affectedUserIds = mutableListOf<UUID>()
                val outcome = dbQuery {
                    val existing = Cargos.selectAll()
                        .where { (Cargos.id eq cargoUuid) and (Cargos.lojaId eq lojaUuid) and (Cargos.ativo eq true) }
                        .singleOrNull() ?: return@dbQuery HttpStatusCode.NotFound to "Role not found"

                    if (existing[Cargos.slug] == "admin" || existing[Cargos.perfilBase] == "admin") {
                        return@dbQuery HttpStatusCode.Forbidden to "System Admin role cannot be modified"
                    }

                    val duplicate = Cargos.selectAll()
                        .where {
                            (Cargos.lojaId eq lojaUuid) and
                                (Cargos.ativo eq true) and
                                (Cargos.nome.lowerCase() eq nameClean.lowercase()) and
                                (Cargos.id neq cargoUuid)
                        }
                        .count() > 0
                    if (duplicate) {
                        return@dbQuery HttpStatusCode.Conflict to "Role name already exists"
                    }

                    val nextBase = if (existing[Cargos.sistema]) {
                        existing[Cargos.perfilBase]
                    } else {
                        val candidate = req.perfilBase.trim().lowercase()
                        if (candidate !in CUSTOM_CARGO_BASE_PERFIS) {
                            return@dbQuery HttpStatusCode.BadRequest to "Invalid base tier for custom role"
                        }
                        candidate
                    }

                    val mods = buildCargoModsMap(nextBase, req.modulosPermitidos)
                    val modsJson = serializeUserModulesMap(mods)
                    val zonesJson = if (nextBase == "gerente") {
                        serializeAllowedZoneIds(listOf("*"))
                    } else {
                        serializeAllowedZoneIds(req.estoqueZonasPermitidas)
                    }
                    val now = Instant.now()

                    Cargos.update({ (Cargos.id eq cargoUuid) and (Cargos.lojaId eq lojaUuid) }) {
                        it[nome] = nameClean
                        it[descricao] = req.descricao?.trim()?.takeIf { s -> s.isNotEmpty() }?.take(255)
                        it[perfilBase] = nextBase
                        it[modulosPermitidos] = modsJson
                        it[estoqueZonasPermitidas] = zonesJson
                        it[recebeGorjetaPadrao] = req.recebeGorjetaPadrao
                        it[updatedAt] = now
                    }

                    val linkedIds = Usuarios.selectAll()
                        .where { (Usuarios.lojaId eq lojaUuid) and (Usuarios.cargoId eq cargoUuid) }
                        .map { it[Usuarios.id].value }
                    affectedUserIds.addAll(linkedIds)

                    if (req.aplicarNosUsuarios && linkedIds.isNotEmpty()) {
                        val stockEnabled = (nextBase == "gerente") || (mods["estoque"] == true)
                        Usuarios.update({ (Usuarios.lojaId eq lojaUuid) and (Usuarios.cargoId eq cargoUuid) }) {
                            it[perfil] = nextBase
                            it[cargoNome] = nameClean
                            it[modulosPermitidos] = modsJson
                            it[acessoEstoque] = stockEnabled
                            it[estoqueZonasPermitidas] = zonesJson
                            it[updatedAt] = now
                        }
                    } else if (linkedIds.isNotEmpty()) {
                        Usuarios.update({ (Usuarios.lojaId eq lojaUuid) and (Usuarios.cargoId eq cargoUuid) }) {
                            it[cargoNome] = nameClean
                            it[updatedAt] = now
                        }
                    }

                    HttpStatusCode.OK to "OK"
                }

                if (outcome.first != HttpStatusCode.OK) {
                    return@put call.respond(outcome.first, ApiResponse<String>(success = false, error = outcome.second))
                }
                affectedUserIds.forEach { UserModuleCache.invalidate(it) }
                val updated = dbQuery {
                    val count = Usuarios.selectAll()
                        .where { (Usuarios.lojaId eq lojaUuid) and (Usuarios.cargoId eq cargoUuid) }
                        .count().toInt()
                    Cargos.selectAll().where { Cargos.id eq cargoUuid }.single().toCargoDTO(mapOf(cargoUuid to count))
                }
                call.respond(ApiResponse(success = true, data = updated))
            }

            // DELETE /api/cargos/{id} - Admin only deletes custom roles
            delete("/{id}") {
                val principal = call.requireRoles("admin") ?: return@delete
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val cargoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiResponse<String>(success = false, error = "Invalid role ID"))

                val outcome = dbQuery {
                    val existing = Cargos.selectAll()
                        .where { (Cargos.id eq cargoUuid) and (Cargos.lojaId eq lojaUuid) and (Cargos.ativo eq true) }
                        .singleOrNull() ?: return@dbQuery HttpStatusCode.NotFound to "Role not found"
                    if (existing[Cargos.sistema]) {
                        return@dbQuery HttpStatusCode.Conflict to "System starter roles cannot be deleted"
                    }
                    val now = Instant.now()
                    Cargos.update({ (Cargos.id eq cargoUuid) and (Cargos.lojaId eq lojaUuid) }) {
                        it[ativo] = false
                        it[updatedAt] = now
                    }
                    Usuarios.update({ (Usuarios.lojaId eq lojaUuid) and (Usuarios.cargoId eq cargoUuid) }) {
                        it[cargoId] = null
                        it[cargoNome] = null
                        it[updatedAt] = now
                    }
                    HttpStatusCode.OK to "OK"
                }

                if (outcome.first != HttpStatusCode.OK) {
                    return@delete call.respond(outcome.first, ApiResponse<String>(success = false, error = outcome.second))
                }
                call.respond(ApiResponse(success = true, data = mapOf("id" to cargoUuid.toString())))
            }
        }
    }
}

