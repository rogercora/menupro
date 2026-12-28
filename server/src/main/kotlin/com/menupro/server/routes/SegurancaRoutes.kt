package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.AlertasSeguranca
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.ConfiguracoesSistema
import com.menupro.server.database.tables.Mesas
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
import java.util.*

private const val DEFAULT_KIOSK_PIN = "1234"
private const val KIOSK_PIN_HASH_KEY = "kiosk_pin_hash"

private val VALID_ALERT_TYPES = setOf(
    "tentativa_sair_app",
    "botao_hardware_pressionado",
    "perdeu_foco_tela",
    "tentativa_desligar",
    "movimento_suspeito",
    "tablet_destamperado"
)

private val VALID_ALERT_LEVELS = setOf("aviso", "atencao", "critico", "emergencia")

private val alertJson = Json { ignoreUnknownKeys = true }
private fun alertFmt(zone: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(zone)

private fun mapReasonToAlertType(raw: String): String {
    val normalized = raw.trim().lowercase()
    return when {
        normalized in VALID_ALERT_TYPES -> normalized
        normalized.contains("back") || normalized.contains("hardware") -> "botao_hardware_pressionado"
        normalized.contains("focus") || normalized.contains("foco") -> "perdeu_foco_tela"
        normalized.contains("power") || normalized.contains("deslig") -> "tentativa_desligar"
        normalized.contains("tamper") -> "tablet_destamperado"
        normalized.contains("moviment") -> "movimento_suspeito"
        else -> "tentativa_sair_app"
    }
}

private fun parseJsonObjectSafe(raw: String?): JsonObject {
    if (raw.isNullOrBlank()) return JsonObject(emptyMap())
    return runCatching { alertJson.parseToJsonElement(raw).jsonObject }
        .getOrDefault(JsonObject(emptyMap()))
}

@Serializable
data class CriarAlertaSegurancaRequest(
    val mesaNumero: Int? = null,
    val tabletId: String? = null,
    val tipo: String = "tentativa_sair_app",
    val nivel: String = "atencao",
    val descricao: String? = null,
    val tentativasAcumuladas: Int = 1
)

@Serializable
data class AlertaSegurancaDTO(
    val id: String,
    val mesaNumero: Int? = null,
    val tabletId: String? = null,
    val tipo: String,
    val nivel: String,
    val descricao: String? = null,
    val tentativasAcumuladas: Int = 1,
    val visto: Boolean = false,
    val acaoTomada: String? = null,
    val createdAt: String
)

@Serializable
data class AlertasResumoDTO(
    val naoVistosCount: Int = 0,
    val alertas: List<AlertaSegurancaDTO> = emptyList()
)

@Serializable
data class MarcarAlertaVistoRequest(
    val acaoTomada: String? = null
)

@Serializable
data class ValidarSaidaKioskRequest(
    val pin: String? = null,
    val email: String? = null,
    val senha: String? = null,
    val mesaNumero: Int? = null,
    val tabletId: String? = null
)

@Serializable
data class KioskConfigDTO(
    val usandoPinPadrao: Boolean = true,
    val tentativasAntesAlertaGarcom: Int = 2,
    val tentativasAntesAlertaGerente: Int = 4,
    val mensagemBloqueioCliente: String = "Mesa monitorada para sua segurança. Garçom a caminho."
)

@Serializable
data class AtualizarPinKioskRequest(
    val novoPin: String
)

fun Route.segurancaRoutes() {
    authenticate("auth-jwt") {
        route("/api/seguranca") {
            requireModule("kiosk")

            // POST /api/seguranca/alertas - Persist Kiosk security alert and notify staff via WS
            post("/alertas") {
                val principal = call.requireRoles("cliente_mesa", "garcom", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val req = call.receive<CriarAlertaSegurancaRequest>()
                    val mappedType = mapReasonToAlertType(req.tipo)
                    val mappedLevel = req.nivel.trim().lowercase().takeIf { it in VALID_ALERT_LEVELS } ?: "atencao"
                    val now = Instant.now()

                    val saved = dbQuery {
                        val mesaId = req.mesaNumero?.let { num ->
                            Mesas.selectAll()
                                .where { (Mesas.lojaId eq lojaUuid) and (Mesas.numero eq num) }
                                .singleOrNull()
                                ?.get(Mesas.id)?.value
                        }

                        val inserted = AlertasSeguranca.insert {
                            it[lojaId] = lojaUuid
                            it[AlertasSeguranca.mesaId] = mesaId
                            it[tabletId] = req.tabletId?.takeIf { t -> t.isNotBlank() }?.take(100)
                            it[tipo] = mappedType
                            it[nivel] = mappedLevel
                            it[descricao] = req.descricao?.trim()?.takeIf { d -> d.isNotBlank() }
                            it[tentativasAcumuladas] = maxOf(1, req.tentativasAcumuladas)
                            it[notificadoGarcom] = true
                            it[notificadoGerente] = mappedLevel in setOf("critico", "emergencia")
                            it[createdAt] = now
                        }

                        inserted[AlertasSeguranca.id].value.toString()
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "security_alert",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "alertaId" to saved,
                                "tableNumber" to (req.mesaNumero?.toString() ?: "0"),
                                "reason" to mappedType,
                                "nivel" to mappedLevel,
                                "descricao" to (req.descricao.orEmpty())
                            )
                        ),
                        targetRoles = setOf("garcom", "gerente", "admin")
                    )

                    call.respond(
                        HttpStatusCode.Created,
                        ApiResponse(
                            success = true,
                            data = mapOf("id" to saved, "tipo" to mappedType, "nivel" to mappedLevel),
                            message = "Alerta de segurança registrado"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error creating security alert", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao registrar alerta de segurança")
                    )
                }
            }

            // GET /api/seguranca/alertas - List recent Kiosk security alerts
            get("/alertas") {
                val principal = call.requireRoles("garcom", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val apenasNaoVistos = call.request.queryParameters["apenas_nao_vistos"]
                    ?.equals("true", ignoreCase = true) == true

                try {
                    val resumo = dbQuery {
                        var query = AlertasSeguranca
                            .leftJoin(Mesas, { AlertasSeguranca.mesaId }, { Mesas.id })
                            .selectAll()
                            .where { AlertasSeguranca.lojaId eq lojaUuid }

                        if (apenasNaoVistos) {
                            query = query.andWhere { AlertasSeguranca.vistoPor.isNull() }
                        }

                        val rows = query
                            .orderBy(AlertasSeguranca.createdAt, SortOrder.DESC)
                            .limit(50)
                            .toList()

                        val naoVistosCount = AlertasSeguranca.selectAll()
                            .where { (AlertasSeguranca.lojaId eq lojaUuid) and AlertasSeguranca.vistoPor.isNull() }
                            .count()
                            .toInt()

                        val fmt = alertFmt(loadStoreZone(lojaUuid))
                        AlertasResumoDTO(
                            naoVistosCount = naoVistosCount,
                            alertas = rows.map { row ->
                                AlertaSegurancaDTO(
                                    id = row[AlertasSeguranca.id].value.toString(),
                                    mesaNumero = row.getOrNull(Mesas.numero),
                                    tabletId = row[AlertasSeguranca.tabletId],
                                    tipo = row[AlertasSeguranca.tipo],
                                    nivel = row[AlertasSeguranca.nivel],
                                    descricao = row[AlertasSeguranca.descricao],
                                    tentativasAcumuladas = row[AlertasSeguranca.tentativasAcumuladas],
                                    visto = row[AlertasSeguranca.vistoPor] != null,
                                    acaoTomada = row[AlertasSeguranca.acaoTomada],
                                    createdAt = fmt.format(row[AlertasSeguranca.createdAt])
                                )
                            }
                        )
                    }

                    call.respond(ApiResponse(success = true, data = resumo))
                } catch (e: Exception) {
                    call.application.log.error("Error listing security alerts", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<AlertasResumoDTO>(success = false, error = "Erro ao listar alertas de segurança")
                    )
                }
            }

            // PATCH /api/seguranca/alertas/{id}/visto - Acknowledge alert
            patch("/alertas/{id}/visto") {
                val principal = call.requireRoles("garcom", "gerente", "admin") ?: return@patch
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val alertaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "ID de alerta inválido")
                    )

                try {
                    val body = runCatching { call.receive<MarcarAlertaVistoRequest>() }.getOrNull()
                    val now = Instant.now()
                    val updated = dbQuery {
                        AlertasSeguranca.update({
                            (AlertasSeguranca.id eq alertaUuid) and (AlertasSeguranca.lojaId eq lojaUuid)
                        }) {
                            it[vistoPor] = userUuid
                            it[horaVisto] = now
                            if (!body?.acaoTomada.isNullOrBlank()) {
                                it[acaoTomada] = body?.acaoTomada?.trim()
                            }
                        } > 0
                    }

                    if (!updated) {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ApiResponse<Map<String, String>>(success = false, error = "Alerta não encontrado")
                        )
                        return@patch
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "security_alert_resolved",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("alertaId" to alertaUuid.toString())
                        ),
                        targetRoles = setOf("garcom", "gerente", "admin")
                    )

                    call.respond(ApiResponse(success = true, data = mapOf("id" to alertaUuid.toString()), message = "Alerta marcado como visto"))
                } catch (e: Exception) {
                    call.application.log.error("Error acknowledging security alert", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao atualizar alerta")
                    )
                }
            }

            // POST /api/seguranca/kiosk/validar-saida - Hybrid exit (team PIN OR Manager/Admin credentials)
            post("/kiosk/validar-saida") {
                val principal = call.requireRoles() ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val userPerfil = principal.getPerfil()

                try {
                    val req = call.receive<ValidarSaidaKioskRequest>()
                    val now = Instant.now()

                    val outcome = dbQuery {
                        val pinClean = req.pin?.trim()
                        if (!pinClean.isNullOrBlank()) {
                            val cfgRow = ConfiguracoesSistema.selectAll()
                                .where { ConfiguracoesSistema.lojaId eq lojaUuid }
                                .singleOrNull()
                            val jsonObj = parseJsonObjectSafe(cfgRow?.get(ConfiguracoesSistema.integracoesJson))
                            val storedHash = jsonObj[KIOSK_PIN_HASH_KEY]?.jsonPrimitive?.contentOrNull

                            val valid = if (!storedHash.isNullOrBlank()) {
                                runCatching { BCrypt.checkpw(pinClean, storedHash) }.getOrDefault(false)
                            } else {
                                pinClean == DEFAULT_KIOSK_PIN
                            }

                            if (!valid) {
                                return@dbQuery Result.failure<Pair<String, String>>(
                                    IllegalArgumentException("PIN da equipe incorreto.")
                                )
                            }

                            Auditoria.insert {
                                it[lojaId] = lojaUuid
                                it[tipo] = "alerta"
                                it[tabelaAfetada] = "kiosk"
                                it[usuarioId] = userUuid
                                it[usuarioNome] = userNome
                                it[perfilUsuario] = userPerfil.takeIf { p -> p.isNotBlank() }
                                it[descricao] = "Kiosk destravado via PIN da equipe (Mesa ${req.mesaNumero ?: "?"})"
                                it[createdAt] = now
                            }
                            return@dbQuery Result.success("pin" to "PIN da equipe")
                        }

                        val emailClean = req.email?.trim()?.lowercase().orEmpty()
                        val senhaClean = req.senha.orEmpty()
                        if (emailClean.isNotBlank() && senhaClean.isNotBlank()) {
                            val managerRow = Usuarios.selectAll()
                                .where {
                                    (Usuarios.lojaId eq lojaUuid) and
                                        (Usuarios.email.lowerCase() eq emailClean) and
                                        (Usuarios.ativo eq true)
                                }
                                .singleOrNull()

                            val role = managerRow?.get(Usuarios.perfil)
                            val hash = managerRow?.get(Usuarios.senhaHash)
                            val isPrivileged = role in setOf("gerente", "admin")
                            val passwordOk = !hash.isNullOrBlank() &&
                                runCatching { BCrypt.checkpw(senhaClean, hash) }.getOrDefault(false)

                            if (managerRow == null || !isPrivileged || !passwordOk) {
                                return@dbQuery Result.failure<Pair<String, String>>(
                                    IllegalArgumentException("Credenciais de Gerente/Admin inválidas.")
                                )
                            }

                            val mgrName = managerRow[Usuarios.nome]
                            val mgrId = managerRow[Usuarios.id].value
                            Auditoria.insert {
                                it[lojaId] = lojaUuid
                                it[tipo] = "alerta"
                                it[tabelaAfetada] = "kiosk"
                                it[usuarioId] = mgrId
                                it[usuarioNome] = mgrName
                                it[perfilUsuario] = role
                                it[descricao] = "Kiosk destravado por $mgrName ($role) na Mesa ${req.mesaNumero ?: "?"}"
                                it[createdAt] = now
                            }
                            return@dbQuery Result.success("credencial" to mgrName)
                        }

                        Result.failure(IllegalArgumentException("Informe o PIN da equipe ou email/senha de Gerente/Admin."))
                    }

                    val (metodo, autorizadoPor) = outcome.getOrElse { err ->
                        call.respond(
                            HttpStatusCode.Unauthorized,
                            ApiResponse<Map<String, String>>(success = false, error = err.message ?: "Não autorizado")
                        )
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "kiosk_unlocked",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf(
                                "mesaNumero" to (req.mesaNumero?.toString() ?: ""),
                                "metodo" to metodo,
                                "autorizadoPor" to autorizadoPor
                            )
                        ),
                        targetRoles = setOf("gerente", "admin")
                    )

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("autorizado" to "true", "metodo" to metodo, "autorizadoPor" to autorizadoPor),
                            message = "Saída do Modo Kiosk autorizada."
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error validating kiosk exit", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao validar saída do Kiosk")
                    )
                }
            }

            // GET /api/seguranca/kiosk/config - Read Kiosk exit PIN status & thresholds
            get("/kiosk/config") {
                val principal = call.requireRoles("gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val cfg = dbQuery {
                        val row = ConfiguracoesSistema.selectAll()
                            .where { ConfiguracoesSistema.lojaId eq lojaUuid }
                            .singleOrNull()
                        val jsonObj = parseJsonObjectSafe(row?.get(ConfiguracoesSistema.integracoesJson))
                        val hasCustomPin = !jsonObj[KIOSK_PIN_HASH_KEY]?.jsonPrimitive?.contentOrNull.isNullOrBlank()

                        KioskConfigDTO(
                            usandoPinPadrao = !hasCustomPin,
                            tentativasAntesAlertaGarcom = row?.get(ConfiguracoesSistema.tentativasAntesAlertaGarcom) ?: 2,
                            tentativasAntesAlertaGerente = row?.get(ConfiguracoesSistema.tentativasAntesAlertaGerente) ?: 4,
                            mensagemBloqueioCliente = row?.get(ConfiguracoesSistema.mensagemBloqueioCliente)
                                ?: "Mesa monitorada para sua segurança. Garçom a caminho."
                        )
                    }
                    call.respond(ApiResponse(success = true, data = cfg))
                } catch (e: Exception) {
                    call.application.log.error("Error loading kiosk config", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<KioskConfigDTO>(success = false, error = "Erro ao carregar configuração do Kiosk")
                    )
                }
            }

            // PUT /api/seguranca/kiosk/pin - Update team Kiosk exit PIN (4-6 numeric digits)
            put("/kiosk/pin") {
                val principal = call.requireRoles("gerente", "admin") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val perfil = principal.getPerfil()

                try {
                    val req = call.receive<AtualizarPinKioskRequest>()
                    val newPin = req.novoPin.trim()
                    if (!newPin.matches(Regex("^\\d{4,6}$"))) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "O PIN deve ter entre 4 e 6 dígitos numéricos.")
                        )
                        return@put
                    }

                    val hash = BCrypt.hashpw(newPin, BCrypt.gensalt(10))
                    val now = Instant.now()

                    dbQuery {
                        val existing = ConfiguracoesSistema.selectAll()
                            .where { ConfiguracoesSistema.lojaId eq lojaUuid }
                            .singleOrNull()
                        val existingJson = parseJsonObjectSafe(existing?.get(ConfiguracoesSistema.integracoesJson))
                        val updatedMap = existingJson.toMutableMap().apply {
                            put(KIOSK_PIN_HASH_KEY, JsonPrimitive(hash))
                        }
                        val updatedJsonString = alertJson.encodeToString(JsonObject(updatedMap))

                        if (existing == null) {
                            ConfiguracoesSistema.insert {
                                it[lojaId] = lojaUuid
                                it[integracoesJson] = updatedJsonString
                                it[updatedAt] = now
                                it[updatedPor] = userUuid
                            }
                        } else {
                            ConfiguracoesSistema.update({ ConfiguracoesSistema.lojaId eq lojaUuid }) {
                                it[integracoesJson] = updatedJsonString
                                it[updatedAt] = now
                                it[updatedPor] = userUuid
                            }
                        }

                        Auditoria.insert {
                            it[lojaId] = lojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "configuracoes_sistema"
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userNome
                            it[perfilUsuario] = perfil.takeIf { p -> p.isNotBlank() }
                            it[descricao] = "PIN de saída do Modo Kiosk atualizado por $userNome."
                            it[createdAt] = now
                        }
                    }

                    call.respond(
                        ApiResponse(
                            success = true,
                            data = mapOf("usandoPinPadrao" to "false"),
                            message = "PIN de saída do Kiosk atualizado com sucesso!"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error updating kiosk PIN", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao atualizar PIN do Kiosk")
                    )
                }
            }
        }
    }
}

