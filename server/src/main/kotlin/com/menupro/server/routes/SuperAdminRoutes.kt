package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.ConfiguracoesSistema
import com.menupro.server.database.tables.Lojas
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Organizacoes
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.database.tables.SessoesRefresh
import com.menupro.server.database.tables.Usuarios
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.DEFAULT_STORE_MODULES
import com.menupro.server.plugins.MODULES_JSON_KEY
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.SessionSecurityGuard
import com.menupro.server.plugins.StoreModuleCache
import com.menupro.server.plugins.StorePresetDTO
import com.menupro.server.plugins.StorePresets
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireRoles
import com.menupro.server.plugins.validatePasswordStrength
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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.sql.*
import org.mindrot.jbcrypt.BCrypt
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val superAdminJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val saDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.of("UTC"))
private val VALID_SA_COUNTRIES = setOf("BR", "UK")
private val VALID_SA_MODES = setOf("mesa_pos_pago", "totem_pre_pago")

data class OrgRegionDefaults(
    val pais: String,
    val idioma: String,
    val moeda: String,
    val simboloMoeda: String
)

fun orgRegionDefaults(pais: String): OrgRegionDefaults {
    val isUk = pais.trim().uppercase() == "UK"
    return if (isUk) {
        OrgRegionDefaults(pais = "UK", idioma = "en-GB", moeda = "GBP", simboloMoeda = "£")
    } else {
        OrgRegionDefaults(pais = "BR", idioma = "pt-BR", moeda = "BRL", simboloMoeda = "R$")
    }
}

fun validateNetworkStoreCountryMatch(orgPais: String, storePais: String): String? {
    val normOrg = orgPais.trim().uppercase().ifBlank { "BR" }
    val normStore = storePais.trim().uppercase().ifBlank { "BR" }
    return if (normOrg != normStore) {
        "Esta rede é de $normOrg. Lojas vinculadas precisam ser do mesmo país."
    } else {
        null
    }
}

@Serializable
data class OrganizacaoDTO(
    val id: String,
    val nome: String,
    val documento: String? = null,
    val email: String? = null,
    val telefone: String? = null,
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val ativa: Boolean = true,
    val totalLojas: Int = 0,
    val donoId: String? = null,
    val donoNome: String? = null,
    val donoEmail: String? = null,
    val donoAtivo: Boolean = false,
    val createdAt: String = ""
)

@Serializable
data class UpsertOrgOwnerRequest(
    val nome: String,
    val email: String,
    val senha: String? = null,
    val ativo: Boolean? = null
)

@Serializable
data class SuperAdminLojaDTO(
    val id: String,
    val nome: String,
    val organizacaoId: String? = null,
    val organizacaoNome: String? = null,
    val endereco: String? = null,
    val telefone: String? = null,
    val email: String? = null,
    val ativa: Boolean = true,
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val fusoHorario: String = "America/Sao_Paulo",
    val modoOperacao: String = "mesa_pos_pago",
    val modulosAtivos: Map<String, Boolean> = DEFAULT_STORE_MODULES,
    val totalUsuarios: Int = 0,
    val totalPedidos: Int = 0,
    val adminPrincipalId: String? = null,
    val adminPrincipalNome: String? = null,
    val adminPrincipalEmail: String? = null,
    val createdAt: String = ""
)

@Serializable
data class SuperAdminOverviewDTO(
    val totalLojas: Int = 0,
    val lojasAtivas: Int = 0,
    val lojasSuspensas: Int = 0,
    val totalOrganizacoes: Int = 0,
    val totalUsuarios: Int = 0,
    val totalPedidos: Int = 0,
    val organizacoes: List<OrganizacaoDTO> = emptyList(),
    val lojas: List<SuperAdminLojaDTO> = emptyList(),
    val presets: List<StorePresetDTO> = StorePresets.ALL
)

@Serializable
data class CreateOrganizacaoRequest(
    val nome: String,
    val documento: String? = null,
    val email: String? = null,
    val telefone: String? = null,
    val pais: String = "BR"
)

@Serializable
data class UpdateOrganizacaoRequest(
    val nome: String? = null,
    val documento: String? = null,
    val email: String? = null,
    val telefone: String? = null,
    val pais: String? = null,
    val ativa: Boolean? = null,
    val donoNome: String? = null,
    val donoEmail: String? = null,
    val donoNovaSenha: String? = null,
    val donoAtivo: Boolean? = null
)

@Serializable
data class CreateLojaRequest(
    val nome: String,
    val organizacaoId: String? = null,
    val endereco: String? = null,
    val telefone: String? = null,
    val email: String? = null,
    val pais: String = "BR",
    val modoOperacao: String? = null,
    val preset: String? = "restaurante_completo",
    val modulosAtivos: Map<String, Boolean>? = null,
    val quantidadeMesas: Int? = null,
    val adminNome: String,
    val adminEmail: String,
    val adminSenha: String
)

@Serializable
data class UpdateLojaRequest(
    val nome: String? = null,
    val organizacaoId: String? = null,
    val limparOrganizacao: Boolean = false,
    val endereco: String? = null,
    val telefone: String? = null,
    val email: String? = null,
    val ativa: Boolean? = null,
    val pais: String? = null,
    val modoOperacao: String? = null,
    val modulosAtivos: Map<String, Boolean>? = null,
    val adminNome: String? = null,
    val adminEmail: String? = null,
    val adminNovaSenha: String? = null
)

@Serializable
data class ResetAdminPasswordRequest(
    val novaSenha: String,
    val usuarioId: String? = null
)

private fun parseIntegracoesObj(raw: String?): JsonObject {
    if (raw.isNullOrBlank()) return JsonObject(emptyMap())
    return runCatching { superAdminJson.parseToJsonElement(raw).jsonObject }
        .getOrElse { JsonObject(emptyMap()) }
}

private fun buildRegionJsonObject(pais: String): JsonObject {
    val isUk = pais.uppercase() == "UK"
    val methods = if (isUk) listOf("credito", "debito", "dinheiro", "voucher")
    else listOf("pix", "dinheiro", "credito", "debito", "voucher")
    return JsonObject(
        linkedMapOf<String, JsonElement>(
            "pais" to JsonPrimitive(if (isUk) "UK" else "BR"),
            "idioma" to JsonPrimitive(if (isUk) "en-GB" else "pt-BR"),
            "moeda" to JsonPrimitive(if (isUk) "GBP" else "BRL"),
            "simbolo_moeda" to JsonPrimitive(if (isUk) "£" else "R$"),
            "fuso_horario" to JsonPrimitive(if (isUk) "Europe/London" else "America/Sao_Paulo"),
            "metodos_pagamento" to JsonArray(methods.map { JsonPrimitive(it) })
        )
    )
}

private fun buildModulesJsonObject(modules: Map<String, Boolean>): JsonObject {
    val normalized = StorePresets.normalizeModules(modules)
    return JsonObject(normalized.mapValues { JsonPrimitive(it.value) })
}

private fun loadStoreDtoTx(lojaUuid: UUID): SuperAdminLojaDTO? {
    val lojaRow = Lojas.selectAll()
        .where { Lojas.id eq lojaUuid }
        .singleOrNull() ?: return null

    val orgId = lojaRow[Lojas.organizacaoId]
    val orgNome = orgId?.let { oid ->
        Organizacoes.selectAll()
            .where { Organizacoes.id eq oid }
            .singleOrNull()
            ?.get(Organizacoes.nome)
    }

    val settings = loadStoreSettings(lojaUuid)
    val userCount = Usuarios.selectAll()
        .where { (Usuarios.lojaId eq lojaUuid) and (Usuarios.perfil notInList listOf("super_admin", "admin_rede")) }
        .count()
        .toInt()
    val orderCount = Pedidos.selectAll()
        .where { Pedidos.lojaId eq lojaUuid }
        .count()
        .toInt()

    val primaryAdmin = Usuarios.selectAll()
        .where { (Usuarios.lojaId eq lojaUuid) and (Usuarios.perfil eq "admin") }
        .orderBy(Usuarios.ativo to SortOrder.DESC, Usuarios.createdAt to SortOrder.ASC)
        .limit(1)
        .singleOrNull()

    return SuperAdminLojaDTO(
        id = lojaUuid.toString(),
        nome = lojaRow[Lojas.nome],
        organizacaoId = orgId?.toString(),
        organizacaoNome = orgNome,
        endereco = lojaRow[Lojas.endereco],
        telefone = lojaRow[Lojas.telefone],
        email = lojaRow[Lojas.email],
        ativa = lojaRow[Lojas.ativa],
        pais = settings.pais,
        idioma = settings.idioma,
        moeda = settings.moeda,
        simboloMoeda = settings.simboloMoeda,
        fusoHorario = settings.fusoHorario,
        modoOperacao = settings.modoOperacao,
        modulosAtivos = settings.modulosAtivos,
        totalUsuarios = userCount,
        totalPedidos = orderCount,
        adminPrincipalId = primaryAdmin?.get(Usuarios.id)?.value?.toString(),
        adminPrincipalNome = primaryAdmin?.get(Usuarios.nome),
        adminPrincipalEmail = primaryAdmin?.get(Usuarios.email),
        createdAt = saDateFmt.format(lojaRow[Lojas.createdAt])
    )
}

fun Route.superAdminRoutes() {
    authenticate("auth-jwt") {
        route("/api/superadmin") {

            // GET /api/superadmin/overview - Global SaaS dashboard (organizations, stores, KPIs, presets)
            get("/overview") {
                call.requireRoles("super_admin") ?: return@get

                try {
                    val overview = dbQuery {
                        val orgRows = Organizacoes.selectAll()
                            .orderBy(Organizacoes.nome to SortOrder.ASC)
                            .toList()
                        val orgNameMap = orgRows.associate { it[Organizacoes.id].value to it[Organizacoes.nome] }

                        val lojaRows = Lojas.selectAll()
                            .orderBy(Lojas.createdAt to SortOrder.ASC)
                            .toList()

                        val cfgMap = ConfiguracoesSistema.selectAll()
                            .associateBy { it[ConfiguracoesSistema.lojaId] }

                        val allUsers = Usuarios.selectAll()
                            .where { Usuarios.perfil notInList listOf("super_admin", "admin_rede") }
                            .toList()
                        val usersByLoja = allUsers.groupBy { it[Usuarios.lojaId] }

                        val ownersByOrg = Usuarios.selectAll()
                            .where { Usuarios.perfil eq "admin_rede" }
                            .orderBy(Usuarios.ativo to SortOrder.DESC, Usuarios.createdAt to SortOrder.ASC)
                            .toList()
                            .mapNotNull { row -> row[Usuarios.organizacaoId]?.let { it to row } }
                            .groupBy({ it.first }, { it.second })
                            .mapValues { it.value.first() }

                        val pedidoCountExpr = Pedidos.id.count()
                        val ordersByLoja = Pedidos
                            .select(Pedidos.lojaId, pedidoCountExpr)
                            .groupBy(Pedidos.lojaId)
                            .associate { it[Pedidos.lojaId] to it[pedidoCountExpr].toInt() }

                        val storesCountByOrg = lojaRows
                            .mapNotNull { it[Lojas.organizacaoId] }
                            .groupingBy { it }
                            .eachCount()

                        val orgDtos = orgRows.map { row ->
                            val oid = row[Organizacoes.id].value
                            val ownerRow = ownersByOrg[oid]
                            val reg = orgRegionDefaults(row[Organizacoes.pais])
                            OrganizacaoDTO(
                                id = oid.toString(),
                                nome = row[Organizacoes.nome],
                                documento = row[Organizacoes.documento],
                                email = row[Organizacoes.email],
                                telefone = row[Organizacoes.telefone],
                                pais = reg.pais,
                                idioma = reg.idioma,
                                moeda = reg.moeda,
                                simboloMoeda = reg.simboloMoeda,
                                ativa = row[Organizacoes.ativa],
                                totalLojas = storesCountByOrg[oid] ?: 0,
                                donoId = ownerRow?.get(Usuarios.id)?.value?.toString(),
                                donoNome = ownerRow?.get(Usuarios.nome),
                                donoEmail = ownerRow?.get(Usuarios.email),
                                donoAtivo = ownerRow?.get(Usuarios.ativo) ?: false,
                                createdAt = saDateFmt.format(row[Organizacoes.createdAt])
                            )
                        }

                        val lojaDtos = lojaRows.map { row ->
                            val lid = row[Lojas.id].value
                            val oid = row[Lojas.organizacaoId]
                            val cfgRow = cfgMap[lid]
                            val rootObj = parseIntegracoesObj(cfgRow?.get(ConfiguracoesSistema.integracoesJson))
                            val regObj = rootObj["regiao"]?.let { runCatching { it.jsonObject }.getOrNull() }
                            val opObj = rootObj["operacao"]?.let { runCatching { it.jsonObject }.getOrNull() }

                            val pais = regObj?.get("pais")?.jsonPrimitive?.contentOrNull?.uppercase()
                                ?.takeIf { it in VALID_SA_COUNTRIES } ?: "BR"
                            val isUk = pais == "UK"
                            val idioma = regObj?.get("idioma")?.jsonPrimitive?.contentOrNull
                                ?.takeIf { it.isNotBlank() } ?: if (isUk) "en-GB" else "pt-BR"
                            val moeda = regObj?.get("moeda")?.jsonPrimitive?.contentOrNull?.uppercase()
                                ?.takeIf { it.isNotBlank() } ?: if (isUk) "GBP" else "BRL"
                            val simbolo = regObj?.get("simbolo_moeda")?.jsonPrimitive?.contentOrNull
                                ?.takeIf { it.isNotBlank() } ?: if (isUk) "£" else "R$"
                            val fuso = regObj?.get("fuso_horario")?.jsonPrimitive?.contentOrNull
                                ?.takeIf { it.isNotBlank() } ?: if (isUk) "Europe/London" else "America/Sao_Paulo"
                            val modoOp = opObj?.get("modo_operacao")?.jsonPrimitive?.contentOrNull?.lowercase()
                                ?.takeIf { it in VALID_SA_MODES } ?: "mesa_pos_pago"
                            val modulos = StorePresets.parseModulesFromIntegracoes(cfgRow?.get(ConfiguracoesSistema.integracoesJson))

                            val lojaUsers = usersByLoja[lid].orEmpty()
                            val adminRow = lojaUsers
                                .filter { it[Usuarios.perfil] == "admin" }
                                .sortedWith(compareByDescending<ResultRow> { it[Usuarios.ativo] }.thenBy { it[Usuarios.createdAt] })
                                .firstOrNull()

                            SuperAdminLojaDTO(
                                id = lid.toString(),
                                nome = row[Lojas.nome],
                                organizacaoId = oid?.toString(),
                                organizacaoNome = oid?.let { orgNameMap[it] },
                                endereco = row[Lojas.endereco],
                                telefone = row[Lojas.telefone],
                                email = row[Lojas.email],
                                ativa = row[Lojas.ativa],
                                pais = pais,
                                idioma = idioma,
                                moeda = moeda,
                                simboloMoeda = simbolo,
                                fusoHorario = fuso,
                                modoOperacao = modoOp,
                                modulosAtivos = modulos,
                                totalUsuarios = lojaUsers.size,
                                totalPedidos = ordersByLoja[lid] ?: 0,
                                adminPrincipalId = adminRow?.get(Usuarios.id)?.value?.toString(),
                                adminPrincipalNome = adminRow?.get(Usuarios.nome),
                                adminPrincipalEmail = adminRow?.get(Usuarios.email),
                                createdAt = saDateFmt.format(row[Lojas.createdAt])
                            )
                        }

                        SuperAdminOverviewDTO(
                            totalLojas = lojaDtos.size,
                            lojasAtivas = lojaDtos.count { it.ativa },
                            lojasSuspensas = lojaDtos.count { !it.ativa },
                            totalOrganizacoes = orgDtos.size,
                            totalUsuarios = allUsers.size,
                            totalPedidos = ordersByLoja.values.sum(),
                            organizacoes = orgDtos,
                            lojas = lojaDtos,
                            presets = StorePresets.ALL
                        )
                    }

                    call.respond(ApiResponse(success = true, data = overview))
                } catch (e: Exception) {
                    call.application.log.error("Error loading superadmin overview", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<SuperAdminOverviewDTO>(success = false, error = "Erro ao carregar painel Super-Admin")
                    )
                }
            }

            // POST /api/superadmin/organizacoes - Create a new network/organization
            post("/organizacoes") {
                val principal = call.requireRoles("super_admin") ?: return@post
                val actorUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val actorLojaUuid = UUID.fromString(principal.getLojaId())

                val req = try {
                    call.receive<CreateOrganizacaoRequest>()
                } catch (_: Exception) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "Dados inválidos")
                    )
                }

                val cleanName = req.nome.trim()
                if (cleanName.isBlank()) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "Nome da rede é obrigatório")
                    )
                }
                val targetPais = req.pais.trim().uppercase()
                if (targetPais !in VALID_SA_COUNTRIES) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "País inválido. Use BR ou UK.")
                    )
                }
                val reg = orgRegionDefaults(targetPais)

                try {
                    val created = dbQuery {
                        val now = Instant.now()
                        val orgUuid = UUID.randomUUID()
                        Organizacoes.insert {
                            it[id] = orgUuid
                            it[nome] = cleanName
                            it[documento] = req.documento?.trim()?.takeIf { s -> s.isNotBlank() }
                            it[email] = req.email?.trim()?.lowercase()?.takeIf { s -> s.isNotBlank() }
                            it[telefone] = req.telefone?.trim()?.takeIf { s -> s.isNotBlank() }
                            it[pais] = reg.pais
                            it[ativa] = true
                            it[createdAt] = now
                            it[updatedAt] = now
                        }
                        Auditoria.insert {
                            it[id] = UUID.randomUUID()
                            it[lojaId] = actorLojaUuid
                            it[tipo] = "insert"
                            it[tabelaAfetada] = "organizacoes"
                            it[registroId] = orgUuid
                            it[usuarioId] = actorUuid
                            it[usuarioNome] = principal.getNome()
                            it[perfilUsuario] = principal.getPerfil()
                            it[descricao] = "Organização/Rede criada: $cleanName (${reg.pais})"
                            it[createdAt] = now
                        }
                        OrganizacaoDTO(
                            id = orgUuid.toString(),
                            nome = cleanName,
                            documento = req.documento?.trim()?.takeIf { s -> s.isNotBlank() },
                            email = req.email?.trim()?.lowercase()?.takeIf { s -> s.isNotBlank() },
                            telefone = req.telefone?.trim()?.takeIf { s -> s.isNotBlank() },
                            pais = reg.pais,
                            idioma = reg.idioma,
                            moeda = reg.moeda,
                            simboloMoeda = reg.simboloMoeda,
                            ativa = true,
                            totalLojas = 0,
                            createdAt = saDateFmt.format(now)
                        )
                    }
                    call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = created, message = "Rede criada com sucesso"))
                } catch (e: Exception) {
                    call.application.log.error("Error creating organization", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "Erro ao criar rede")
                    )
                }
            }

            // PUT /api/superadmin/organizacoes/{id} - Update organization/network
            put("/organizacoes/{id}") {
                val principal = call.requireRoles("super_admin") ?: return@put
                val actorUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val actorLojaUuid = UUID.fromString(principal.getLojaId())
                val orgUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "ID inválido")
                    )

                val req = try {
                    call.receive<UpdateOrganizacaoRequest>()
                } catch (_: Exception) {
                    return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "Dados inválidos")
                    )
                }

                val cleanDonoNome = req.donoNome?.trim()?.takeIf { it.isNotBlank() }
                val cleanDonoEmail = req.donoEmail?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                val cleanDonoSenha = req.donoNovaSenha?.takeIf { it.isNotBlank() }

                if (cleanDonoEmail != null && !cleanDonoEmail.contains("@")) {
                    return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "E-mail do dono da rede inválido")
                    )
                }
                if (cleanDonoSenha != null) {
                    val pwdError = validatePasswordStrength(cleanDonoSenha)
                    if (pwdError != null) {
                        return@put call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<OrganizacaoDTO>(success = false, error = pwdError)
                        )
                    }
                }

                try {
                    var invalidatedOwnerId: UUID? = null
                    val outcome = dbQuery {
                        val existing = Organizacoes.selectAll()
                            .where { Organizacoes.id eq orgUuid }
                            .singleOrNull() ?: return@dbQuery HttpStatusCode.NotFound to ApiResponse<OrganizacaoDTO>(
                            success = false,
                            error = "Rede não encontrada"
                        )

                        val existingPais = existing[Organizacoes.pais].trim().uppercase().ifBlank { "BR" }
                        val requestedPais = req.pais?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
                        if (requestedPais != null && requestedPais !in VALID_SA_COUNTRIES) {
                            return@dbQuery HttpStatusCode.BadRequest to ApiResponse<OrganizacaoDTO>(
                                success = false,
                                error = "País inválido. Use BR ou UK."
                            )
                        }
                        val newPais = requestedPais ?: existingPais

                        if (newPais != existingPais) {
                            val linkedStoreIds = Lojas.selectAll()
                                .where { Lojas.organizacaoId eq orgUuid }
                                .map { it[Lojas.id].value }
                            if (linkedStoreIds.isNotEmpty()) {
                                val cfgByLoja = ConfiguracoesSistema.selectAll()
                                    .where { ConfiguracoesSistema.lojaId inList linkedStoreIds }
                                    .associateBy { it[ConfiguracoesSistema.lojaId] }
                                val hasDifferentCountryStore = linkedStoreIds.any { lid ->
                                    val rootObj = parseIntegracoesObj(cfgByLoja[lid]?.get(ConfiguracoesSistema.integracoesJson))
                                    val regObj = rootObj["regiao"]?.let { runCatching { it.jsonObject }.getOrNull() }
                                    val storePais = regObj?.get("pais")?.jsonPrimitive?.contentOrNull?.uppercase()
                                        ?.takeIf { it in VALID_SA_COUNTRIES } ?: "BR"
                                    storePais != newPais
                                }
                                if (hasDifferentCountryStore) {
                                    return@dbQuery HttpStatusCode.BadRequest to ApiResponse<OrganizacaoDTO>(
                                        success = false,
                                        error = "Não é possível alterar o país da rede enquanto houver filiais vinculadas de outro país."
                                    )
                                }
                            }
                        }

                        val newNome = req.nome?.trim()?.takeIf { it.isNotBlank() } ?: existing[Organizacoes.nome]
                        val newDoc = if (req.documento != null) req.documento.trim().takeIf { it.isNotBlank() } else existing[Organizacoes.documento]
                        val newEmail = if (req.email != null) req.email.trim().lowercase().takeIf { it.isNotBlank() } else existing[Organizacoes.email]
                        val newTel = if (req.telefone != null) req.telefone.trim().takeIf { it.isNotBlank() } else existing[Organizacoes.telefone]
                        val newAtiva = req.ativa ?: existing[Organizacoes.ativa]
                        val now = Instant.now()
                        val newReg = orgRegionDefaults(newPais)

                        Organizacoes.update({ Organizacoes.id eq orgUuid }) {
                            it[nome] = newNome
                            it[documento] = newDoc
                            it[email] = newEmail
                            it[telefone] = newTel
                            it[pais] = newReg.pais
                            it[ativa] = newAtiva
                            it[updatedAt] = now
                        }
                        val totalLojas = Lojas.selectAll()
                            .where { Lojas.organizacaoId eq orgUuid }
                            .count()
                            .toInt()
                        val ownerRows = Usuarios.selectAll()
                            .where { (Usuarios.organizacaoId eq orgUuid) and (Usuarios.perfil eq "admin_rede") }
                            .orderBy(Usuarios.ativo to SortOrder.DESC, Usuarios.createdAt to SortOrder.ASC)
                            .toList()
                        val existingOwner = ownerRows.firstOrNull()

                        var resultDonoId = existingOwner?.get(Usuarios.id)?.value?.toString()
                        var resultDonoNome = existingOwner?.get(Usuarios.nome)
                        var resultDonoEmail = existingOwner?.get(Usuarios.email)
                        var resultDonoAtivo = existingOwner?.get(Usuarios.ativo) ?: false

                        val shouldTouchOwner = cleanDonoNome != null || cleanDonoEmail != null || cleanDonoSenha != null ||
                            (req.donoAtivo != null && existingOwner != null)

                        if (shouldTouchOwner) {
                            if (existingOwner != null) {
                                val ownerId = existingOwner[Usuarios.id].value
                                val nextOwnerNome = cleanDonoNome ?: existingOwner[Usuarios.nome]
                                val nextOwnerEmail = cleanDonoEmail ?: existingOwner[Usuarios.email].orEmpty()
                                val nextOwnerAtivo = req.donoAtivo ?: existingOwner[Usuarios.ativo]
                                val emailChanged = !nextOwnerEmail.equals(existingOwner[Usuarios.email], ignoreCase = true)
                                val pwdChanged = cleanDonoSenha != null

                                if (emailChanged) {
                                    val conflict = Usuarios.selectAll()
                                        .where {
                                            (Usuarios.email.lowerCase() eq nextOwnerEmail) and
                                                (Usuarios.id neq ownerId)
                                        }
                                        .count() > 0
                                    if (conflict) {
                                        return@dbQuery HttpStatusCode.Conflict to ApiResponse<OrganizacaoDTO>(
                                            success = false,
                                            error = "O e-mail '$nextOwnerEmail' já está em uso"
                                        )
                                    }
                                }

                                Usuarios.update({ Usuarios.id eq ownerId }) {
                                    it[nome] = nextOwnerNome
                                    it[email] = nextOwnerEmail
                                    it[ativo] = nextOwnerAtivo
                                    if (pwdChanged) {
                                        it[senhaHash] = BCrypt.hashpw(cleanDonoSenha, BCrypt.gensalt(10))
                                    }
                                    it[updatedAt] = now
                                }

                                if (pwdChanged || emailChanged || !nextOwnerAtivo) {
                                    SessoesRefresh.update({ SessoesRefresh.usuarioId eq ownerId }) {
                                        it[revogado] = true
                                    }
                                    invalidatedOwnerId = ownerId
                                }

                                Auditoria.insert {
                                    it[id] = UUID.randomUUID()
                                    it[lojaId] = actorLojaUuid
                                    it[tipo] = "update"
                                    it[tabelaAfetada] = "usuarios"
                                    it[registroId] = ownerId
                                    it[usuarioId] = actorUuid
                                    it[usuarioNome] = principal.getNome()
                                    it[perfilUsuario] = principal.getPerfil()
                                    it[descricao] = "Dono da rede atualizado via Editar Rede: $nextOwnerEmail (org=$newNome, ativo=$nextOwnerAtivo, senhaAlterada=$pwdChanged)"
                                    it[createdAt] = now
                                }

                                resultDonoId = ownerId.toString()
                                resultDonoNome = nextOwnerNome
                                resultDonoEmail = nextOwnerEmail
                                resultDonoAtivo = nextOwnerAtivo
                            } else if (cleanDonoNome != null && cleanDonoEmail != null) {
                                if (cleanDonoSenha == null) {
                                    return@dbQuery HttpStatusCode.BadRequest to ApiResponse<OrganizacaoDTO>(
                                        success = false,
                                        error = "Informe uma senha para criar o login do Dono da Rede"
                                    )
                                }
                                val conflict = Usuarios.selectAll()
                                    .where { Usuarios.email.lowerCase() eq cleanDonoEmail }
                                    .count() > 0
                                if (conflict) {
                                    return@dbQuery HttpStatusCode.Conflict to ApiResponse<OrganizacaoDTO>(
                                        success = false,
                                        error = "O e-mail '$cleanDonoEmail' já está em uso"
                                    )
                                }
                                val anchorLojaUuid = Lojas.selectAll()
                                    .where { Lojas.organizacaoId eq orgUuid }
                                    .orderBy(Lojas.createdAt to SortOrder.ASC)
                                    .limit(1)
                                    .singleOrNull()
                                    ?.get(Lojas.id)?.value
                                    ?: Lojas.selectAll()
                                        .orderBy(Lojas.createdAt to SortOrder.ASC)
                                        .limit(1)
                                        .singleOrNull()
                                        ?.get(Lojas.id)?.value
                                    ?: return@dbQuery HttpStatusCode.BadRequest to ApiResponse<OrganizacaoDTO>(
                                        success = false,
                                        error = "Crie ao menos uma loja antes de criar o Dono da Rede"
                                    )

                                val newOwnerId = UUID.randomUUID()
                                val newOwnerAtivo = req.donoAtivo ?: true
                                Usuarios.insert {
                                    it[id] = newOwnerId
                                    it[lojaId] = anchorLojaUuid
                                    it[organizacaoId] = orgUuid
                                    it[nome] = cleanDonoNome
                                    it[email] = cleanDonoEmail
                                    it[perfil] = "admin_rede"
                                    it[senhaHash] = BCrypt.hashpw(cleanDonoSenha, BCrypt.gensalt(10))
                                    it[ativo] = newOwnerAtivo
                                    it[createdAt] = now
                                    it[updatedAt] = now
                                }

                                Auditoria.insert {
                                    it[id] = UUID.randomUUID()
                                    it[lojaId] = actorLojaUuid
                                    it[tipo] = "insert"
                                    it[tabelaAfetada] = "usuarios"
                                    it[registroId] = newOwnerId
                                    it[usuarioId] = actorUuid
                                    it[usuarioNome] = principal.getNome()
                                    it[perfilUsuario] = principal.getPerfil()
                                    it[descricao] = "Dono da rede criado via Editar Rede: $cleanDonoEmail (org=$newNome)"
                                    it[createdAt] = now
                                }

                                resultDonoId = newOwnerId.toString()
                                resultDonoNome = cleanDonoNome
                                resultDonoEmail = cleanDonoEmail
                                resultDonoAtivo = newOwnerAtivo
                            }
                        }

                        if (!newAtiva && ownerRows.isNotEmpty()) {
                            val ownerIds = ownerRows.map { it[Usuarios.id].value }
                            SessoesRefresh.update({ SessoesRefresh.usuarioId inList ownerIds }) {
                                it[revogado] = true
                            }
                        }
                        Auditoria.insert {
                            it[id] = UUID.randomUUID()
                            it[lojaId] = actorLojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "organizacoes"
                            it[registroId] = orgUuid
                            it[usuarioId] = actorUuid
                            it[usuarioNome] = principal.getNome()
                            it[perfilUsuario] = principal.getPerfil()
                            it[descricao] = "Organização/Rede atualizada: $newNome (ativa=$newAtiva)"
                            it[createdAt] = now
                        }
                        HttpStatusCode.OK to ApiResponse(
                            success = true,
                            data = OrganizacaoDTO(
                                id = orgUuid.toString(),
                                nome = newNome,
                                documento = newDoc,
                                email = newEmail,
                                telefone = newTel,
                                pais = newReg.pais,
                                idioma = newReg.idioma,
                                moeda = newReg.moeda,
                                simboloMoeda = newReg.simboloMoeda,
                                ativa = newAtiva,
                                totalLojas = totalLojas,
                                donoId = resultDonoId,
                                donoNome = resultDonoNome,
                                donoEmail = resultDonoEmail,
                                donoAtivo = resultDonoAtivo,
                                createdAt = saDateFmt.format(existing[Organizacoes.createdAt])
                            ),
                            message = "Rede atualizada"
                        )
                    }

                    if (outcome.first == HttpStatusCode.OK) {
                        if (req.ativa != null) {
                            SessionSecurityGuard.invalidateOrganization(orgUuid)
                        }
                        invalidatedOwnerId?.let { SessionSecurityGuard.invalidateUser(it) }
                    }

                    call.respond(outcome.first, outcome.second)
                } catch (e: Exception) {
                    call.application.log.error("Error updating organization", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "Erro ao atualizar rede")
                    )
                }
            }

            // POST /api/superadmin/organizacoes/{id}/dono - Create or update the Network Owner (admin_rede)
            post("/organizacoes/{id}/dono") {
                val principal = call.requireRoles("super_admin") ?: return@post
                val actorUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val actorLojaUuid = UUID.fromString(principal.getLojaId())
                val orgUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "ID da rede inválido")
                    )

                val req = try {
                    call.receive<UpsertOrgOwnerRequest>()
                } catch (_: Exception) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "Dados inválidos")
                    )
                }

                val cleanNome = req.nome.trim()
                val cleanEmail = req.email.trim().lowercase()
                val cleanSenha = req.senha?.takeIf { it.isNotBlank() }

                if (cleanNome.isBlank() || cleanEmail.isBlank() || !cleanEmail.contains("@")) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "Nome e e-mail válidos são obrigatórios")
                    )
                }
                if (cleanSenha != null) {
                    val pwdError = validatePasswordStrength(cleanSenha)
                    if (pwdError != null) {
                        return@post call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<OrganizacaoDTO>(success = false, error = pwdError)
                        )
                    }
                }

                try {
                    var invalidatedOwnerId: UUID? = null
                    val outcome = dbQuery {
                        val orgRow = Organizacoes.selectAll()
                            .where { Organizacoes.id eq orgUuid }
                            .singleOrNull() ?: return@dbQuery HttpStatusCode.NotFound to ApiResponse<OrganizacaoDTO>(
                            success = false,
                            error = "Rede não encontrada"
                        )

                        val existingOwner = Usuarios.selectAll()
                            .where { (Usuarios.organizacaoId eq orgUuid) and (Usuarios.perfil eq "admin_rede") }
                            .orderBy(Usuarios.ativo to SortOrder.DESC, Usuarios.createdAt to SortOrder.ASC)
                            .limit(1)
                            .singleOrNull()

                        val now = Instant.now()
                        val targetOwnerId: UUID
                        val targetOwnerActive: Boolean

                        if (existingOwner != null) {
                            targetOwnerId = existingOwner[Usuarios.id].value
                            val conflict = Usuarios.selectAll()
                                .where {
                                    (Usuarios.email.lowerCase() eq cleanEmail) and
                                        (Usuarios.id neq targetOwnerId)
                                }
                                .count() > 0
                            if (conflict) {
                                return@dbQuery HttpStatusCode.Conflict to ApiResponse<OrganizacaoDTO>(
                                    success = false,
                                    error = "O e-mail '$cleanEmail' já está em uso"
                                )
                            }

                            targetOwnerActive = req.ativo ?: existingOwner[Usuarios.ativo]
                            Usuarios.update({ Usuarios.id eq targetOwnerId }) {
                                it[nome] = cleanNome
                                it[email] = cleanEmail
                                it[ativo] = targetOwnerActive
                                if (cleanSenha != null) {
                                    it[senhaHash] = BCrypt.hashpw(cleanSenha, BCrypt.gensalt(10))
                                }
                                it[updatedAt] = now
                            }

                            if (cleanSenha != null || !targetOwnerActive) {
                                SessoesRefresh.update({ SessoesRefresh.usuarioId eq targetOwnerId }) {
                                    it[revogado] = true
                                }
                            }
                            invalidatedOwnerId = targetOwnerId

                            Auditoria.insert {
                                it[id] = UUID.randomUUID()
                                it[lojaId] = actorLojaUuid
                                it[tipo] = "update"
                                it[tabelaAfetada] = "usuarios"
                                it[registroId] = targetOwnerId
                                it[usuarioId] = actorUuid
                                it[usuarioNome] = principal.getNome()
                                it[perfilUsuario] = principal.getPerfil()
                                it[descricao] = "Dono da rede atualizado: $cleanEmail (org=${orgRow[Organizacoes.nome]}, ativo=$targetOwnerActive, senhaAlterada=${cleanSenha != null})"
                                it[createdAt] = now
                            }
                        } else {
                            if (cleanSenha == null) {
                                return@dbQuery HttpStatusCode.BadRequest to ApiResponse<OrganizacaoDTO>(
                                    success = false,
                                    error = "Senha é obrigatória ao criar o Dono da Rede"
                                )
                            }
                            val conflict = Usuarios.selectAll()
                                .where { Usuarios.email.lowerCase() eq cleanEmail }
                                .count() > 0
                            if (conflict) {
                                return@dbQuery HttpStatusCode.Conflict to ApiResponse<OrganizacaoDTO>(
                                    success = false,
                                    error = "O e-mail '$cleanEmail' já está em uso"
                                )
                            }

                            val anchorLojaUuid = Lojas.selectAll()
                                .where { Lojas.organizacaoId eq orgUuid }
                                .orderBy(Lojas.createdAt to SortOrder.ASC)
                                .limit(1)
                                .singleOrNull()
                                ?.get(Lojas.id)?.value
                                ?: Lojas.selectAll()
                                    .orderBy(Lojas.createdAt to SortOrder.ASC)
                                    .limit(1)
                                    .singleOrNull()
                                    ?.get(Lojas.id)?.value
                                ?: return@dbQuery HttpStatusCode.BadRequest to ApiResponse<OrganizacaoDTO>(
                                    success = false,
                                    error = "Crie ao menos uma loja no sistema antes de criar o Dono da Rede"
                                )

                            targetOwnerId = UUID.randomUUID()
                            targetOwnerActive = req.ativo ?: true
                            Usuarios.insert {
                                it[id] = targetOwnerId
                                it[lojaId] = anchorLojaUuid
                                it[organizacaoId] = orgUuid
                                it[nome] = cleanNome
                                it[email] = cleanEmail
                                it[perfil] = "admin_rede"
                                it[senhaHash] = BCrypt.hashpw(cleanSenha, BCrypt.gensalt(10))
                                it[ativo] = targetOwnerActive
                                it[createdAt] = now
                                it[updatedAt] = now
                            }

                            Auditoria.insert {
                                it[id] = UUID.randomUUID()
                                it[lojaId] = actorLojaUuid
                                it[tipo] = "insert"
                                it[tabelaAfetada] = "usuarios"
                                it[registroId] = targetOwnerId
                                it[usuarioId] = actorUuid
                                it[usuarioNome] = principal.getNome()
                                it[perfilUsuario] = principal.getPerfil()
                                it[descricao] = "Dono da rede criado: $cleanEmail (org=${orgRow[Organizacoes.nome]})"
                                it[createdAt] = now
                            }
                        }

                        val totalLojas = Lojas.selectAll()
                            .where { Lojas.organizacaoId eq orgUuid }
                            .count()
                            .toInt()

                        val orgReg = orgRegionDefaults(orgRow[Organizacoes.pais])
                        HttpStatusCode.OK to ApiResponse(
                            success = true,
                            data = OrganizacaoDTO(
                                id = orgUuid.toString(),
                                nome = orgRow[Organizacoes.nome],
                                documento = orgRow[Organizacoes.documento],
                                email = orgRow[Organizacoes.email],
                                telefone = orgRow[Organizacoes.telefone],
                                pais = orgReg.pais,
                                idioma = orgReg.idioma,
                                moeda = orgReg.moeda,
                                simboloMoeda = orgReg.simboloMoeda,
                                ativa = orgRow[Organizacoes.ativa],
                                totalLojas = totalLojas,
                                donoId = targetOwnerId.toString(),
                                donoNome = cleanNome,
                                donoEmail = cleanEmail,
                                donoAtivo = targetOwnerActive,
                                createdAt = saDateFmt.format(orgRow[Organizacoes.createdAt])
                            ),
                            message = if (existingOwner != null) "Dono da rede atualizado!" else "Dono da rede criado!"
                        )
                    }

                    invalidatedOwnerId?.let { SessionSecurityGuard.invalidateUser(it) }
                    call.respond(outcome.first, outcome.second)
                } catch (e: Exception) {
                    call.application.log.error("Error upserting org owner", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<OrganizacaoDTO>(success = false, error = "Erro ao salvar dono da rede")
                    )
                }
            }

            // POST /api/superadmin/lojas - Create a new tenant store with preset/modules & initial admin
            post("/lojas") {
                val principal = call.requireRoles("super_admin") ?: return@post
                val actorUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val actorLojaUuid = UUID.fromString(principal.getLojaId())

                val req = try {
                    call.receive<CreateLojaRequest>()
                } catch (_: Exception) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "Dados inválidos")
                    )
                }

                val storeName = req.nome.trim()
                val adminNome = req.adminNome.trim()
                val adminEmail = req.adminEmail.trim().lowercase()
                val targetPais = req.pais.trim().uppercase()

                if (storeName.isBlank() || adminNome.isBlank() || adminEmail.isBlank()) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "Nome da loja, nome e e-mail do admin são obrigatórios")
                    )
                }
                if (targetPais !in VALID_SA_COUNTRIES) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "País inválido. Use BR ou UK.")
                    )
                }
                val pwdError = validatePasswordStrength(req.adminSenha)
                if (pwdError != null) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = pwdError)
                    )
                }

                val preset = StorePresets.byCode(req.preset) ?: StorePresets.RESTAURANTE_COMPLETO
                val targetMode = req.modoOperacao?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: preset.modoOperacao
                if (targetMode !in VALID_SA_MODES) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "Modo de operação inválido")
                    )
                }

                val targetModules = if (req.modulosAtivos != null) {
                    StorePresets.normalizeModules(req.modulosAtivos)
                } else {
                    StorePresets.normalizeModules(preset.modulosAtivos)
                }

                val tableCount = (req.quantidadeMesas ?: preset.quantidadeMesasSugerida).coerceIn(0, 100)
                val orgUuid = req.organizacaoId?.trim()?.takeIf { it.isNotBlank() }?.let {
                    runCatching { UUID.fromString(it) }.getOrNull()
                        ?: return@post call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<SuperAdminLojaDTO>(success = false, error = "organizacaoId inválido")
                        )
                }

                try {
                    val (status, response) = dbQuery {
                        if (orgUuid != null) {
                            val orgRow = Organizacoes.selectAll()
                                .where { Organizacoes.id eq orgUuid }
                                .singleOrNull()
                                ?: return@dbQuery HttpStatusCode.BadRequest to ApiResponse<SuperAdminLojaDTO>(
                                    success = false,
                                    error = "Organização/Rede informada não encontrada"
                                )
                            val countryError = validateNetworkStoreCountryMatch(orgRow[Organizacoes.pais], targetPais)
                            if (countryError != null) {
                                return@dbQuery HttpStatusCode.BadRequest to ApiResponse<SuperAdminLojaDTO>(
                                    success = false,
                                    error = countryError
                                )
                            }
                        }

                        val emailTaken = Usuarios.selectAll()
                            .where { Usuarios.email.lowerCase() eq adminEmail }
                            .count() > 0
                        if (emailTaken) {
                            return@dbQuery HttpStatusCode.Conflict to ApiResponse<SuperAdminLojaDTO>(
                                success = false,
                                error = "O e-mail '$adminEmail' já está cadastrado no sistema"
                            )
                        }

                        val now = Instant.now()
                        val newLojaUuid = UUID.randomUUID()
                        val newAdminUuid = UUID.randomUUID()
                        val adminHash = BCrypt.hashpw(req.adminSenha, BCrypt.gensalt(10))
                        val isUk = targetPais == "UK"

                        Lojas.insert {
                            it[id] = newLojaUuid
                            it[organizacaoId] = orgUuid
                            it[nome] = storeName
                            it[endereco] = req.endereco?.trim()?.takeIf { s -> s.isNotBlank() }
                            it[telefone] = req.telefone?.trim()?.takeIf { s -> s.isNotBlank() }
                            it[email] = req.email?.trim()?.lowercase()?.takeIf { s -> s.isNotBlank() } ?: adminEmail
                            it[ativa] = true
                            it[createdAt] = now
                            it[updatedAt] = now
                        }

                        val integracoes = JsonObject(
                            linkedMapOf<String, JsonElement>(
                                "regiao" to buildRegionJsonObject(targetPais),
                                "operacao" to JsonObject(
                                    linkedMapOf<String, JsonElement>(
                                        "modo_operacao" to JsonPrimitive(targetMode),
                                        "totem_permitir_pagar_no_caixa" to JsonPrimitive(true),
                                        "totem_usar_mesas_eat_in" to JsonPrimitive(preset.totemUsarMesasEatIn),
                                        "totem_terminal_provedor" to JsonPrimitive("demo_contactless"),
                                        "totem_terminal_id" to JsonPrimitive("")
                                    )
                                ),
                                MODULES_JSON_KEY to buildModulesJsonObject(targetModules)
                            )
                        )

                        ConfiguracoesSistema.insert {
                            it[id] = UUID.randomUUID()
                            it[lojaId] = newLojaUuid
                            it[nomeEstabelecimento] = storeName
                            it[mensagemRodapeTicket] = if (isUk) "Thank you for visiting $storeName!" else "Obrigado pela preferência!"
                            it[gorjetaPadraoSugerida] = 10
                            it[integracoesJson] = superAdminJson.encodeToString(integracoes)
                            it[updatedAt] = now
                            it[updatedPor] = actorUuid
                        }

                        Usuarios.insert {
                            it[id] = newAdminUuid
                            it[lojaId] = newLojaUuid
                            it[nome] = adminNome
                            it[email] = adminEmail
                            it[perfil] = "admin"
                            it[senhaHash] = adminHash
                            it[ativo] = true
                            it[createdAt] = now
                            it[updatedAt] = now
                        }

                        val qrPrefix = newLojaUuid.toString().take(8).uppercase()
                        for (num in 1..tableCount) {
                            Mesas.insert {
                                it[id] = UUID.randomUUID()
                                it[lojaId] = newLojaUuid
                                it[numero] = num
                                it[status] = "livre"
                                it[capacidade] = 4
                                it[localizacao] = if (isUk) "Main Floor" else "Salão"
                                it[qrCodeIdentificador] = "$qrPrefix-M$num"
                                it[ativa] = true
                            }
                        }

                        Auditoria.insert {
                            it[id] = UUID.randomUUID()
                            it[lojaId] = actorLojaUuid
                            it[tipo] = "insert"
                            it[tabelaAfetada] = "lojas"
                            it[registroId] = newLojaUuid
                            it[usuarioId] = actorUuid
                            it[usuarioNome] = principal.getNome()
                            it[perfilUsuario] = principal.getPerfil()
                            it[descricao] = "Loja criada: $storeName ($targetPais / $targetMode / preset=${preset.code} / admin=$adminEmail)"
                            it[createdAt] = now
                        }

                        val dto = loadStoreDtoTx(newLojaUuid)
                        HttpStatusCode.Created to ApiResponse(
                            success = true,
                            data = dto,
                            message = "Loja criada com sucesso!"
                        )
                    }

                    call.respond(status, response)
                } catch (e: Exception) {
                    call.application.log.error("Error creating store", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "Erro ao criar loja")
                    )
                }
            }

            // PUT /api/superadmin/lojas/{id} - Update store details, organization, active status, region, mode & modules
            put("/lojas/{id}") {
                val principal = call.requireRoles("super_admin") ?: return@put
                val actorUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val actorLojaUuid = UUID.fromString(principal.getLojaId())
                val targetLojaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "ID da loja inválido")
                    )

                val req = try {
                    call.receive<UpdateLojaRequest>()
                } catch (_: Exception) {
                    return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "Dados inválidos")
                    )
                }

                if (req.pais != null && req.pais.trim().uppercase() !in VALID_SA_COUNTRIES) {
                    return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "País inválido. Use BR ou UK.")
                    )
                }
                if (req.modoOperacao != null && req.modoOperacao.trim().lowercase() !in VALID_SA_MODES) {
                    return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "Modo de operação inválido.")
                    )
                }

                val parsedOrgUuid = req.organizacaoId?.trim()?.takeIf { it.isNotBlank() }?.let {
                    runCatching { UUID.fromString(it) }.getOrNull()
                        ?: return@put call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<SuperAdminLojaDTO>(success = false, error = "organizacaoId inválido")
                        )
                }

                val cleanAdminNome = req.adminNome?.trim()?.takeIf { it.isNotBlank() }
                val cleanAdminEmail = req.adminEmail?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                val cleanAdminSenha = req.adminNovaSenha?.takeIf { it.isNotBlank() }

                if (cleanAdminEmail != null && !cleanAdminEmail.contains("@")) {
                    return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "E-mail do admin inválido.")
                    )
                }
                if (cleanAdminSenha != null) {
                    val pwdError = validatePasswordStrength(cleanAdminSenha)
                    if (pwdError != null) {
                        return@put call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<SuperAdminLojaDTO>(success = false, error = pwdError)
                        )
                    }
                }

                try {
                    var invalidatedAdminUuid: UUID? = null
                    val outcome = dbQuery {
                        val existingLoja = Lojas.selectAll()
                            .where { Lojas.id eq targetLojaUuid }
                            .singleOrNull() ?: return@dbQuery HttpStatusCode.NotFound to ApiResponse<SuperAdminLojaDTO>(
                            success = false,
                            error = "Loja não encontrada"
                        )

                        if (!req.limparOrganizacao && parsedOrgUuid != null) {
                            val orgExists = Organizacoes.selectAll()
                                .where { Organizacoes.id eq parsedOrgUuid }
                                .count() > 0
                            if (!orgExists) {
                                return@dbQuery HttpStatusCode.BadRequest to ApiResponse<SuperAdminLojaDTO>(
                                    success = false,
                                    error = "Organização/Rede informada não encontrada"
                                )
                            }
                        }

                        val newNome = req.nome?.trim()?.takeIf { it.isNotBlank() } ?: existingLoja[Lojas.nome]
                        val newOrgId = when {
                            req.limparOrganizacao -> null
                            parsedOrgUuid != null -> parsedOrgUuid
                            else -> existingLoja[Lojas.organizacaoId]
                        }
                        val cfgRow = ConfiguracoesSistema.selectAll()
                            .where { ConfiguracoesSistema.lojaId eq targetLojaUuid }
                            .singleOrNull()
                        val merged = parseIntegracoesObj(cfgRow?.get(ConfiguracoesSistema.integracoesJson)).toMutableMap()
                        val currentRegObj = merged["regiao"]?.let { runCatching { it.jsonObject }.getOrNull() }
                        val currentPais = currentRegObj?.get("pais")?.jsonPrimitive?.contentOrNull?.uppercase()
                            ?.takeIf { it in VALID_SA_COUNTRIES } ?: "BR"
                        val effectivePais = req.pais?.trim()?.uppercase() ?: currentPais

                        if (newOrgId != null) {
                            val targetOrgRow = Organizacoes.selectAll()
                                .where { Organizacoes.id eq newOrgId }
                                .singleOrNull()
                                ?: return@dbQuery HttpStatusCode.BadRequest to ApiResponse<SuperAdminLojaDTO>(
                                    success = false,
                                    error = "Organização/Rede informada não encontrada"
                                )
                            val countryError = validateNetworkStoreCountryMatch(targetOrgRow[Organizacoes.pais], effectivePais)
                            if (countryError != null) {
                                return@dbQuery HttpStatusCode.BadRequest to ApiResponse<SuperAdminLojaDTO>(
                                    success = false,
                                    error = countryError
                                )
                            }
                        }

                        val newEndereco = if (req.endereco != null) req.endereco.trim().takeIf { it.isNotBlank() } else existingLoja[Lojas.endereco]
                        val newTelefone = if (req.telefone != null) req.telefone.trim().takeIf { it.isNotBlank() } else existingLoja[Lojas.telefone]
                        val newEmail = if (req.email != null) req.email.trim().lowercase().takeIf { it.isNotBlank() } else existingLoja[Lojas.email]
                        val newAtiva = req.ativa ?: existingLoja[Lojas.ativa]
                        val now = Instant.now()

                        Lojas.update({ Lojas.id eq targetLojaUuid }) {
                            it[nome] = newNome
                            it[organizacaoId] = newOrgId
                            it[endereco] = newEndereco
                            it[telefone] = newTelefone
                            it[email] = newEmail
                            it[ativa] = newAtiva
                            it[updatedAt] = now
                        }

                        if (req.pais != null) {
                            merged["regiao"] = buildRegionJsonObject(req.pais.trim().uppercase())
                        }
                        if (req.modoOperacao != null) {
                            val currentOp = merged["operacao"]?.let { runCatching { it.jsonObject }.getOrNull() }
                                ?.toMutableMap() ?: mutableMapOf()
                            currentOp["modo_operacao"] = JsonPrimitive(req.modoOperacao.trim().lowercase())
                            merged["operacao"] = JsonObject(currentOp)
                        }
                        if (req.modulosAtivos != null) {
                            merged[MODULES_JSON_KEY] = buildModulesJsonObject(req.modulosAtivos)
                        }

                        val serialized = superAdminJson.encodeToString(JsonObject(merged))
                        if (cfgRow == null) {
                            ConfiguracoesSistema.insert {
                                it[id] = UUID.randomUUID()
                                it[lojaId] = targetLojaUuid
                                it[nomeEstabelecimento] = newNome
                                it[mensagemRodapeTicket] = "Obrigado pela preferência!"
                                it[integracoesJson] = serialized
                                it[updatedAt] = now
                                it[updatedPor] = actorUuid
                            }
                        } else {
                            ConfiguracoesSistema.update({ ConfiguracoesSistema.lojaId eq targetLojaUuid }) {
                                it[nomeEstabelecimento] = newNome
                                it[integracoesJson] = serialized
                                it[updatedAt] = now
                                it[updatedPor] = actorUuid
                            }
                        }

                        if (!newAtiva) {
                            SessoesRefresh.update({ SessoesRefresh.lojaId eq targetLojaUuid }) {
                                it[revogado] = true
                            }
                        }

                        val shouldTouchAdmin = cleanAdminNome != null || cleanAdminEmail != null || cleanAdminSenha != null
                        if (shouldTouchAdmin) {
                            val primaryAdmin = Usuarios.selectAll()
                                .where { (Usuarios.lojaId eq targetLojaUuid) and (Usuarios.perfil eq "admin") }
                                .orderBy(Usuarios.ativo to SortOrder.DESC, Usuarios.createdAt to SortOrder.ASC)
                                .limit(1)
                                .singleOrNull()

                            if (primaryAdmin != null) {
                                val adminUuid = primaryAdmin[Usuarios.id].value
                                val nextAdminNome = cleanAdminNome ?: primaryAdmin[Usuarios.nome]
                                val nextAdminEmail = cleanAdminEmail ?: primaryAdmin[Usuarios.email].orEmpty()
                                val emailChanged = !nextAdminEmail.equals(primaryAdmin[Usuarios.email], ignoreCase = true)
                                val pwdChanged = cleanAdminSenha != null

                                if (emailChanged) {
                                    val conflict = Usuarios.selectAll()
                                        .where {
                                            (Usuarios.email.lowerCase() eq nextAdminEmail) and
                                                (Usuarios.id neq adminUuid)
                                        }
                                        .count() > 0
                                    if (conflict) {
                                        return@dbQuery HttpStatusCode.Conflict to ApiResponse<SuperAdminLojaDTO>(
                                            success = false,
                                            error = "O e-mail '$nextAdminEmail' já está cadastrado no sistema"
                                        )
                                    }
                                }

                                Usuarios.update({ Usuarios.id eq adminUuid }) {
                                    it[nome] = nextAdminNome
                                    it[email] = nextAdminEmail
                                    if (pwdChanged) {
                                        it[senhaHash] = BCrypt.hashpw(cleanAdminSenha, BCrypt.gensalt(10))
                                    }
                                    it[updatedAt] = now
                                }

                                if (pwdChanged || emailChanged) {
                                    SessoesRefresh.update({ SessoesRefresh.usuarioId eq adminUuid }) {
                                        it[revogado] = true
                                    }
                                    invalidatedAdminUuid = adminUuid
                                    Auditoria.insert {
                                        it[id] = UUID.randomUUID()
                                        it[lojaId] = actorLojaUuid
                                        it[tipo] = "update"
                                        it[tabelaAfetada] = "usuarios"
                                        it[registroId] = adminUuid
                                        it[usuarioId] = actorUuid
                                        it[usuarioNome] = principal.getNome()
                                        it[perfilUsuario] = principal.getPerfil()
                                        it[descricao] = "Admin da loja atualizado: $nextAdminEmail (loja=$newNome, senhaAlterada=$pwdChanged)"
                                        it[createdAt] = now
                                    }
                                }
                            } else if (cleanAdminNome != null && cleanAdminEmail != null && cleanAdminSenha != null) {
                                val conflict = Usuarios.selectAll()
                                    .where { Usuarios.email.lowerCase() eq cleanAdminEmail }
                                    .count() > 0
                                if (conflict) {
                                    return@dbQuery HttpStatusCode.Conflict to ApiResponse<SuperAdminLojaDTO>(
                                        success = false,
                                        error = "O e-mail '$cleanAdminEmail' já está cadastrado no sistema"
                                    )
                                }
                                val newAdminId = UUID.randomUUID()
                                Usuarios.insert {
                                    it[id] = newAdminId
                                    it[lojaId] = targetLojaUuid
                                    it[nome] = cleanAdminNome
                                    it[email] = cleanAdminEmail
                                    it[perfil] = "admin"
                                    it[senhaHash] = BCrypt.hashpw(cleanAdminSenha, BCrypt.gensalt(10))
                                    it[ativo] = true
                                    it[createdAt] = now
                                    it[updatedAt] = now
                                }
                                Auditoria.insert {
                                    it[id] = UUID.randomUUID()
                                    it[lojaId] = actorLojaUuid
                                    it[tipo] = "insert"
                                    it[tabelaAfetada] = "usuarios"
                                    it[registroId] = newAdminId
                                    it[usuarioId] = actorUuid
                                    it[usuarioNome] = principal.getNome()
                                    it[perfilUsuario] = principal.getPerfil()
                                    it[descricao] = "Admin criado via Editar Loja: $cleanAdminEmail (loja=$newNome)"
                                    it[createdAt] = now
                                }
                            }
                        }

                        Auditoria.insert {
                            it[id] = UUID.randomUUID()
                            it[lojaId] = actorLojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "lojas"
                            it[registroId] = targetLojaUuid
                            it[usuarioId] = actorUuid
                            it[usuarioNome] = principal.getNome()
                            it[perfilUsuario] = principal.getPerfil()
                            it[descricao] = "Loja atualizada: $newNome (ativa=$newAtiva, pais=${req.pais ?: "-"}, modo=${req.modoOperacao ?: "-"}, modulosAlterados=${req.modulosAtivos != null})"
                            it[createdAt] = now
                        }

                        HttpStatusCode.OK to ApiResponse(
                            success = true,
                            data = loadStoreDtoTx(targetLojaUuid),
                            message = "Loja atualizada!"
                        )
                    }

                    if (outcome.first == HttpStatusCode.OK) {
                        StoreModuleCache.invalidate(targetLojaUuid)
                        if (req.ativa != null || req.organizacaoId != null || req.limparOrganizacao) {
                            SessionSecurityGuard.invalidateStore(targetLojaUuid)
                        }
                        invalidatedAdminUuid?.let { SessionSecurityGuard.invalidateUser(it) }
                        outcome.second.data?.let { d ->
                            RealtimeHub.broadcast(
                                lojaId = targetLojaUuid.toString(),
                                event = RealtimeEvent(
                                    type = "settings_updated",
                                    lojaId = targetLojaUuid.toString(),
                                    payload = mapOf(
                                        "pais" to d.pais,
                                        "idioma" to d.idioma,
                                        "moeda" to d.moeda,
                                        "simboloMoeda" to d.simboloMoeda,
                                        "modoOperacao" to d.modoOperacao,
                                        "ativa" to d.ativa.toString()
                                    )
                                ),
                                targetRoles = null
                            )
                        }
                    }

                    call.respond(outcome.first, outcome.second)
                } catch (e: Exception) {
                    call.application.log.error("Error updating store", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<SuperAdminLojaDTO>(success = false, error = "Erro ao atualizar loja")
                    )
                }
            }

            // POST /api/superadmin/lojas/{id}/reset-admin-senha - Reset store admin password with audit
            post("/lojas/{id}/reset-admin-senha") {
                val principal = call.requireRoles("super_admin") ?: return@post
                val actorUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val actorLojaUuid = UUID.fromString(principal.getLojaId())
                val targetLojaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "ID da loja inválido")
                    )

                val req = try {
                    call.receive<ResetAdminPasswordRequest>()
                } catch (_: Exception) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "Dados inválidos")
                    )
                }

                val pwdError = validatePasswordStrength(req.novaSenha)
                if (pwdError != null) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = pwdError)
                    )
                }

                val requestedUserUuid = req.usuarioId?.trim()?.takeIf { it.isNotBlank() }?.let {
                    runCatching { UUID.fromString(it) }.getOrNull()
                        ?: return@post call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "usuarioId inválido")
                        )
                }

                try {
                    val result = dbQuery {
                        val targetUser = if (requestedUserUuid != null) {
                            Usuarios.selectAll()
                                .where {
                                    (Usuarios.id eq requestedUserUuid) and
                                        (Usuarios.lojaId eq targetLojaUuid) and
                                        (Usuarios.perfil neq "super_admin")
                                }
                                .singleOrNull()
                        } else {
                            Usuarios.selectAll()
                                .where {
                                    (Usuarios.lojaId eq targetLojaUuid) and
                                        (Usuarios.perfil eq "admin")
                                }
                                .orderBy(Usuarios.ativo to SortOrder.DESC, Usuarios.createdAt to SortOrder.ASC)
                                .limit(1)
                                .singleOrNull()
                        } ?: return@dbQuery null

                        val targetUserUuid = targetUser[Usuarios.id].value
                        val targetEmail = targetUser[Usuarios.email].orEmpty()
                        val newHash = BCrypt.hashpw(req.novaSenha, BCrypt.gensalt(10))
                        val now = Instant.now()

                        Usuarios.update({ Usuarios.id eq targetUserUuid }) {
                            it[senhaHash] = newHash
                            it[updatedAt] = now
                        }

                        SessoesRefresh.update({ SessoesRefresh.usuarioId eq targetUserUuid }) {
                            it[revogado] = true
                        }

                        Auditoria.insert {
                            it[id] = UUID.randomUUID()
                            it[lojaId] = actorLojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "usuarios"
                            it[registroId] = targetUserUuid
                            it[usuarioId] = actorUuid
                            it[usuarioNome] = principal.getNome()
                            it[perfilUsuario] = principal.getPerfil()
                            it[descricao] = "Senha resetada pelo Super-Admin para $targetEmail (loja=$targetLojaUuid)"
                            it[createdAt] = now
                        }

                        targetUserUuid to targetEmail
                    }

                    if (result == null) {
                        return@post call.respond(
                            HttpStatusCode.NotFound,
                            ApiResponse<Map<String, String>>(success = false, error = "Admin da loja não encontrado")
                        )
                    }

                    SessionSecurityGuard.invalidateUser(result.first)
                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("usuarioId" to result.first.toString(), "email" to result.second),
                            message = "Senha redefinida com sucesso!"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error resetting store admin password", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao redefinir senha")
                    )
                }
            }
        }
    }
}
