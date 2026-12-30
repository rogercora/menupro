package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Auditoria
import com.menupro.server.database.tables.Mesas
import com.menupro.server.database.tables.Pedidos
import com.menupro.server.database.tables.Reservas
import com.menupro.server.models.ApiResponse
import com.menupro.server.plugins.RealtimeEvent
import com.menupro.server.plugins.RealtimeHub
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.requireModule
import com.menupro.server.plugins.requireModuleOrRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private fun resDisplayFmt(zone: ZoneId): DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(zone)
private fun resIsoFmt(zone: ZoneId): DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm").withZone(zone)
private val VALID_RESERVATION_STATUSES = setOf("confirmada", "em_andamento", "concluida", "cancelada", "nao_compareceu")
private val RESERVATION_CONFLICT_WINDOW: Duration = Duration.ofMinutes(90)

private fun parseLocalDateTimeIso(raw: String, zone: ZoneId): Instant? {
    val clean = raw.trim()
    return runCatching {
        LocalDateTime.parse(clean, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")).atZone(zone).toInstant()
    }.getOrElse {
        runCatching { LocalDateTime.parse(clean).atZone(zone).toInstant() }
            .getOrElse { runCatching { Instant.parse(clean) }.getOrNull() }
    }
}

private fun releaseTableIfIdle(lojaUuid: UUID, mesaUuid: UUID, excludeReservaId: UUID? = null): Boolean {
    val mesaRow = Mesas.selectAll()
        .where { (Mesas.id eq mesaUuid) and (Mesas.lojaId eq lojaUuid) }
        .singleOrNull() ?: return false

    if (mesaRow[Mesas.status] !in setOf("reservada", "ocupada")) return false

    val hasUnpaidOrders = Pedidos.selectAll()
        .where {
            (Pedidos.lojaId eq lojaUuid) and
                (Pedidos.mesaId eq mesaUuid) and
                (Pedidos.status neq "cancelado") and
                (Pedidos.statusPagamento eq "pendente")
        }
        .count() > 0L

    if (hasUnpaidOrders) return false

    val storeZone = loadStoreZone(lojaUuid)
    val todayStart = LocalDate.now(storeZone).atStartOfDay(storeZone).toInstant()
    val tomorrowStart = LocalDate.now(storeZone).plusDays(1).atStartOfDay(storeZone).toInstant()
    val hasOtherActiveToday = Reservas.selectAll()
        .where {
            (Reservas.lojaId eq lojaUuid) and
                (Reservas.mesaId eq mesaUuid) and
                (Reservas.status inList listOf("confirmada", "em_andamento")) and
                (Reservas.dataHora greaterEq todayStart) and
                (Reservas.dataHora less tomorrowStart)
        }
        .any { excludeReservaId == null || it[Reservas.id].value != excludeReservaId }

    if (hasOtherActiveToday) return false

    Mesas.update({ (Mesas.id eq mesaUuid) and (Mesas.lojaId eq lojaUuid) }) {
        it[status] = "livre"
    }
    return true
}

@Serializable
data class ReservaDTO(
    val id: String,
    val mesaId: String? = null,
    val mesaNumero: Int? = null,
    val nomeCliente: String,
    val telefone: String,
    val email: String? = null,
    val dataHora: String,
    val dataHoraIso: String,
    val quantidadePessoas: Int,
    val ocasiao: String? = null,
    val observacoes: String? = null,
    val status: String,
    val horaChegada: String? = null,
    val horaSaida: String? = null,
    val motivoCancelamento: String? = null
)

@Serializable
data class CriarReservaRequest(
    val mesaId: String? = null,
    val nomeCliente: String,
    val telefone: String,
    val email: String? = null,
    val dataHoraIso: String,
    val quantidadePessoas: Int,
    val ocasiao: String? = null,
    val observacoes: String? = null
)

@Serializable
data class AtualizarStatusReservaRequest(
    val status: String,
    val mesaId: String? = null,
    val motivo: String? = null
)

private fun rowToReservaDTO(row: ResultRow, mesaNumeroById: Map<UUID, Int>, zone: ZoneId): ReservaDTO {
    val displayFmt = resDisplayFmt(zone)
    val isoFmt = resIsoFmt(zone)
    val mId = row[Reservas.mesaId]
    val dh = row[Reservas.dataHora]
    return ReservaDTO(
        id = row[Reservas.id].value.toString(),
        mesaId = mId?.toString(),
        mesaNumero = mId?.let { mesaNumeroById[it] },
        nomeCliente = row[Reservas.nomeCliente],
        telefone = row[Reservas.telefone],
        email = row[Reservas.email],
        dataHora = displayFmt.format(dh),
        dataHoraIso = isoFmt.format(dh),
        quantidadePessoas = row[Reservas.quantidadePessoas],
        ocasiao = row[Reservas.ocasiao],
        observacoes = row[Reservas.observacoes],
        status = row[Reservas.status],
        horaChegada = row[Reservas.horaChegada]?.let { displayFmt.format(it) },
        horaSaida = row[Reservas.horaSaida]?.let { displayFmt.format(it) },
        motivoCancelamento = row[Reservas.motivoCancelamento]
    )
}

fun Route.reservasRoutes() {
    authenticate("auth-jwt") {
        route("/api/reservas") {
            requireModule("reservas")

            // GET /api/reservas - Accessible to garcom, caixa, gerente, admin
            get {
                val principal = call.requireModuleOrRoles("reservas", "garcom", "caixa", "gerente", "admin") ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val filtro = call.request.queryParameters["filtro"]?.trim()?.lowercase()?.ifBlank { "hoje" } ?: "hoje"
                val statusFilter = call.request.queryParameters["status"]?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                val busca = call.request.queryParameters["busca"]?.trim()?.lowercase().orEmpty()

                if (statusFilter != null && statusFilter !in VALID_RESERVATION_STATUSES) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<List<ReservaDTO>>(success = false, error = "Status de reserva inválido: $statusFilter")
                    )
                    return@get
                }

                try {
                    val list = dbQuery {
                        val storeZone = loadStoreZone(lojaUuid)
                        val today = LocalDate.now(storeZone)
                        val todayStart = today.atStartOfDay(storeZone).toInstant()
                        val tomorrowStart = today.plusDays(1).atStartOfDay(storeZone).toInstant()

                        var query = Reservas.selectAll().where { Reservas.lojaId eq lojaUuid }
                        when (filtro) {
                            "hoje" -> query = query.andWhere {
                                (Reservas.dataHora greaterEq todayStart) and (Reservas.dataHora less tomorrowStart)
                            }
                            "proximas" -> query = query.andWhere {
                                (Reservas.dataHora greaterEq todayStart) and
                                    (Reservas.status inList listOf("confirmada", "em_andamento"))
                            }
                        }
                        if (statusFilter != null) {
                            query = query.andWhere { Reservas.status eq statusFilter }
                        }

                        val rows = query
                            .orderBy(Reservas.dataHora, SortOrder.ASC)
                            .limit(150)
                            .toList()

                        val mesaIds = rows.mapNotNull { it[Reservas.mesaId] }.distinct()
                        val mesaNumById = if (mesaIds.isNotEmpty()) {
                            Mesas.selectAll()
                                .where { Mesas.id inList mesaIds }
                                .associate { it[Mesas.id].value to it[Mesas.numero] }
                        } else emptyMap()

                        rows.map { rowToReservaDTO(it, mesaNumById, storeZone) }
                            .filter { dto ->
                                busca.isBlank() ||
                                    dto.nomeCliente.lowercase().contains(busca) ||
                                    dto.telefone.lowercase().contains(busca) ||
                                    (dto.mesaNumero?.let { "mesa $it".contains(busca) || it.toString() == busca } == true)
                            }
                    }

                    call.respond(ApiResponse(success = true, data = list))
                } catch (e: Exception) {
                    call.application.log.error("Error listing reservations", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<List<ReservaDTO>>(success = false, error = "Erro ao listar reservas")
                    )
                }
            }

            // POST /api/reservas - Create reservation with table conflict protection
            post {
                val principal = call.requireModuleOrRoles("reservas", "garcom", "caixa", "gerente", "admin") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()

                try {
                    val req = call.receive<CriarReservaRequest>()
                    if (req.nomeCliente.isBlank() || req.telefone.isBlank()) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<ReservaDTO>(success = false, error = "Nome e telefone do cliente são obrigatórios.")
                        )
                        return@post
                    }
                    if (req.quantidadePessoas <= 0) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<ReservaDTO>(success = false, error = "Quantidade de pessoas deve ser maior que zero.")
                        )
                        return@post
                    }
                    val mesaUuid = req.mesaId?.takeIf { it.isNotBlank() }?.let {
                        runCatching { UUID.fromString(it) }.getOrNull()
                            ?: return@post call.respond(
                                HttpStatusCode.BadRequest,
                                ApiResponse<ReservaDTO>(success = false, error = "mesaId inválido.")
                            )
                    }

                    val outcome = dbQuery {
                        val storeZone = loadStoreZone(lojaUuid)
                        val targetInstant = parseLocalDateTimeIso(req.dataHoraIso, storeZone)
                            ?: return@dbQuery HttpStatusCode.BadRequest to ("Data/hora inválida. Use AAAA-MM-DDTHH:mm." to null)
                        var mesaNum: Int? = null
                        var tableMarkedReserved = false
                        if (mesaUuid != null) {
                            val mesaRow = Mesas.selectAll()
                                .where { (Mesas.id eq mesaUuid) and (Mesas.lojaId eq lojaUuid) }
                                .singleOrNull()
                                ?: return@dbQuery HttpStatusCode.NotFound to ("Mesa não encontrada." to null)
                            mesaNum = mesaRow[Mesas.numero]

                            val conflict = Reservas.selectAll()
                                .where {
                                    (Reservas.lojaId eq lojaUuid) and
                                        (Reservas.mesaId eq mesaUuid) and
                                        (Reservas.status inList listOf("confirmada", "em_andamento")) and
                                        (Reservas.dataHora greaterEq targetInstant.minus(RESERVATION_CONFLICT_WINDOW)) and
                                        (Reservas.dataHora lessEq targetInstant.plus(RESERVATION_CONFLICT_WINDOW))
                                }
                                .count() > 0L

                            if (conflict) {
                                return@dbQuery HttpStatusCode.Conflict to
                                    ("A Mesa $mesaNum já possui uma reserva ativa próxima a este horário (±90 min)." to null)
                            }

                            val isToday = LocalDate.ofInstant(targetInstant, storeZone) == LocalDate.now(storeZone)
                            if (isToday && mesaRow[Mesas.status] == "livre") {
                                Mesas.update({ (Mesas.id eq mesaUuid) and (Mesas.lojaId eq lojaUuid) }) {
                                    it[status] = "reservada"
                                }
                                tableMarkedReserved = true
                            }
                        }

                        val now = Instant.now()
                        val inserted = Reservas.insert {
                            it[lojaId] = lojaUuid
                            it[mesaId] = mesaUuid
                            it[nomeCliente] = req.nomeCliente.trim()
                            it[telefone] = req.telefone.trim()
                            it[email] = req.email?.trim()?.takeIf { e -> e.isNotBlank() }
                            it[dataHora] = targetInstant
                            it[quantidadePessoas] = req.quantidadePessoas
                            it[ocasiao] = req.ocasiao?.trim()?.takeIf { o -> o.isNotBlank() }
                            it[observacoes] = req.observacoes?.trim()?.takeIf { o -> o.isNotBlank() }
                            it[status] = "confirmada"
                            it[criadoPor] = userUuid
                            it[createdAt] = now
                            it[updatedAt] = now
                        }

                        val dto = ReservaDTO(
                            id = inserted[Reservas.id].value.toString(),
                            mesaId = mesaUuid?.toString(),
                            mesaNumero = mesaNum,
                            nomeCliente = req.nomeCliente.trim(),
                            telefone = req.telefone.trim(),
                            email = req.email?.trim()?.takeIf { e -> e.isNotBlank() },
                            dataHora = resDisplayFmt(storeZone).format(targetInstant),
                            dataHoraIso = resIsoFmt(storeZone).format(targetInstant),
                            quantidadePessoas = req.quantidadePessoas,
                            ocasiao = req.ocasiao?.trim()?.takeIf { o -> o.isNotBlank() },
                            observacoes = req.observacoes?.trim()?.takeIf { o -> o.isNotBlank() },
                            status = "confirmada"
                        )
                        HttpStatusCode.Created to ((if (tableMarkedReserved) "table_reserved" else "ok") to dto)
                    }

                    val (httpStatus, pair) = outcome
                    val (flag, dto) = pair
                    if (httpStatus != HttpStatusCode.Created || dto == null) {
                        call.respond(httpStatus, ApiResponse<ReservaDTO>(success = false, error = flag))
                        return@post
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "reservation_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("reservaId" to dto.id, "status" to dto.status)
                        ),
                        targetRoles = setOf("garcom", "caixa", "gerente", "admin")
                    )
                    if (flag == "table_reserved" && dto.mesaId != null) {
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(
                                type = "table_status_updated",
                                lojaId = lojaUuid.toString(),
                                payload = mapOf("mesaId" to dto.mesaId, "status" to "reservada")
                            )
                        )
                    }

                    call.respond(HttpStatusCode.Created, ApiResponse(success = true, data = dto, message = "Reserva criada com sucesso!"))
                } catch (e: Exception) {
                    call.application.log.error("Error creating reservation", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<ReservaDTO>(success = false, error = "Erro ao criar reserva")
                    )
                }
            }

            // PUT /api/reservas/{id} - Edit reservation
            put("/{id}") {
                val principal = call.requireModuleOrRoles("reservas", "garcom", "caixa", "gerente", "admin") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val reservaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<ReservaDTO>(success = false, error = "ID inválido."))

                try {
                    val req = call.receive<CriarReservaRequest>()
                    if (req.nomeCliente.isBlank() || req.telefone.isBlank() || req.quantidadePessoas <= 0) {
                        call.respond(HttpStatusCode.BadRequest, ApiResponse<ReservaDTO>(success = false, error = "Nome, telefone e pessoas (> 0) são obrigatórios."))
                        return@put
                    }
                    val newMesaUuid = req.mesaId?.takeIf { it.isNotBlank() }?.let {
                        runCatching { UUID.fromString(it) }.getOrNull()
                            ?: return@put call.respond(HttpStatusCode.BadRequest, ApiResponse<ReservaDTO>(success = false, error = "mesaId inválido."))
                    }

                    val outcome = dbQuery {
                        val storeZone = loadStoreZone(lojaUuid)
                        val targetInstant = parseLocalDateTimeIso(req.dataHoraIso, storeZone)
                            ?: return@dbQuery HttpStatusCode.BadRequest to ("Data/hora inválida." to null)
                        val existing = Reservas.selectAll()
                            .where { (Reservas.id eq reservaUuid) and (Reservas.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to ("Reserva não encontrada." to null)

                        val oldMesaUuid = existing[Reservas.mesaId]
                        if (newMesaUuid != null) {
                            val mesaRow = Mesas.selectAll()
                                .where { (Mesas.id eq newMesaUuid) and (Mesas.lojaId eq lojaUuid) }
                                .singleOrNull()
                                ?: return@dbQuery HttpStatusCode.NotFound to ("Mesa não encontrada." to null)

                            val conflict = Reservas.selectAll()
                                .where {
                                    (Reservas.lojaId eq lojaUuid) and
                                        (Reservas.mesaId eq newMesaUuid) and
                                        (Reservas.id neq reservaUuid) and
                                        (Reservas.status inList listOf("confirmada", "em_andamento")) and
                                        (Reservas.dataHora greaterEq targetInstant.minus(RESERVATION_CONFLICT_WINDOW)) and
                                        (Reservas.dataHora lessEq targetInstant.plus(RESERVATION_CONFLICT_WINDOW))
                                }
                                .count() > 0L

                            if (conflict) {
                                return@dbQuery HttpStatusCode.Conflict to
                                    ("A Mesa ${mesaRow[Mesas.numero]} já possui outra reserva próxima a este horário (±90 min)." to null)
                            }
                        }

                        Reservas.update({ (Reservas.id eq reservaUuid) and (Reservas.lojaId eq lojaUuid) }) {
                            it[mesaId] = newMesaUuid
                            it[nomeCliente] = req.nomeCliente.trim()
                            it[telefone] = req.telefone.trim()
                            it[email] = req.email?.trim()?.takeIf { e -> e.isNotBlank() }
                            it[dataHora] = targetInstant
                            it[quantidadePessoas] = req.quantidadePessoas
                            it[ocasiao] = req.ocasiao?.trim()?.takeIf { o -> o.isNotBlank() }
                            it[observacoes] = req.observacoes?.trim()?.takeIf { o -> o.isNotBlank() }
                            it[updatedAt] = Instant.now()
                        }

                        if (oldMesaUuid != null && oldMesaUuid != newMesaUuid) {
                            releaseTableIfIdle(lojaUuid, oldMesaUuid, excludeReservaId = reservaUuid)
                        }

                        val isToday = LocalDate.ofInstant(targetInstant, storeZone) == LocalDate.now(storeZone)
                        if (newMesaUuid != null && isToday && existing[Reservas.status] == "confirmada") {
                            val newRow = Mesas.selectAll().where { (Mesas.id eq newMesaUuid) and (Mesas.lojaId eq lojaUuid) }.singleOrNull()
                            if (newRow != null && newRow[Mesas.status] == "livre") {
                                Mesas.update({ (Mesas.id eq newMesaUuid) and (Mesas.lojaId eq lojaUuid) }) {
                                    it[status] = "reservada"
                                }
                            }
                        }

                        val mesaNumMap = newMesaUuid?.let { id ->
                            Mesas.selectAll().where { Mesas.id eq id }.singleOrNull()?.let { mapOf(id to it[Mesas.numero]) }
                        }.orEmpty()
                        val updatedRow = Reservas.selectAll().where { Reservas.id eq reservaUuid }.single()
                        HttpStatusCode.OK to ("ok" to rowToReservaDTO(updatedRow, mesaNumMap, storeZone))
                    }

                    val (httpStatus, pair) = outcome
                    val (msg, dto) = pair
                    if (httpStatus != HttpStatusCode.OK || dto == null) {
                        call.respond(httpStatus, ApiResponse<ReservaDTO>(success = false, error = msg))
                        return@put
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "reservation_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("reservaId" to dto.id, "status" to dto.status)
                        ),
                        targetRoles = setOf("garcom", "caixa", "gerente", "admin")
                    )

                    call.respond(ApiResponse(success = true, data = dto, message = "Reserva atualizada!"))
                } catch (e: Exception) {
                    call.application.log.error("Error updating reservation", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<ReservaDTO>(success = false, error = "Erro ao atualizar reserva"))
                }
            }

            // PATCH /api/reservas/{id}/status - Check-in / Concluir / Cancelar / Não compareceu
            patch("/{id}/status") {
                val principal = call.requireModuleOrRoles("reservas", "garcom", "caixa", "gerente", "admin") ?: return@patch
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                val userNome = principal.getNome()
                val perfil = principal.getPerfil()
                val reservaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiResponse<ReservaDTO>(success = false, error = "ID inválido."))

                try {
                    val req = call.receive<AtualizarStatusReservaRequest>()
                    val newStatus = req.status.trim().lowercase()
                    if (newStatus !in VALID_RESERVATION_STATUSES) {
                        call.respond(HttpStatusCode.BadRequest, ApiResponse<ReservaDTO>(success = false, error = "Status inválido: $newStatus"))
                        return@patch
                    }

                    val outcome = dbQuery {
                        val existing = Reservas.selectAll()
                            .where { (Reservas.id eq reservaUuid) and (Reservas.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?: return@dbQuery HttpStatusCode.NotFound to ("Reserva não encontrada." to null)

                        val requestedMesaUuid = req.mesaId?.takeIf { it.isNotBlank() }?.let {
                            runCatching { UUID.fromString(it) }.getOrNull()
                        }
                        val effectiveMesaUuid = requestedMesaUuid ?: existing[Reservas.mesaId]
                        val now = Instant.now()
                        val motivoClean = req.motivo?.trim()?.takeIf { it.isNotBlank() }

                        Reservas.update({ (Reservas.id eq reservaUuid) and (Reservas.lojaId eq lojaUuid) }) {
                            it[status] = newStatus
                            it[mesaId] = effectiveMesaUuid
                            when (newStatus) {
                                "em_andamento" -> it[horaChegada] = now
                                "concluida" -> it[horaSaida] = now
                                "cancelada", "nao_compareceu" -> {
                                    it[canceladoPor] = userUuid
                                    if (motivoClean != null) it[motivoCancelamento] = motivoClean
                                }
                            }
                            it[updatedAt] = now
                        }

                        var tableStatusChangedTo: String? = null
                        if (effectiveMesaUuid != null) {
                            when (newStatus) {
                                "em_andamento" -> {
                                    Mesas.update({ (Mesas.id eq effectiveMesaUuid) and (Mesas.lojaId eq lojaUuid) }) {
                                        it[status] = "ocupada"
                                    }
                                    tableStatusChangedTo = "ocupada"
                                }
                                "concluida", "cancelada", "nao_compareceu" -> {
                                    if (releaseTableIfIdle(lojaUuid, effectiveMesaUuid, excludeReservaId = reservaUuid)) {
                                        tableStatusChangedTo = "livre"
                                    }
                                }
                            }
                        }

                        if (newStatus in setOf("cancelada", "nao_compareceu")) {
                            Auditoria.insert {
                                it[lojaId] = lojaUuid
                                it[tipo] = "update"
                                it[tabelaAfetada] = "reservas"
                                it[registroId] = reservaUuid
                                it[usuarioId] = userUuid
                                it[usuarioNome] = userNome
                                it[perfilUsuario] = perfil.takeIf { p -> p.isNotBlank() }
                                it[descricao] = "Reserva de ${existing[Reservas.nomeCliente]} marcada como $newStatus" +
                                    (motivoClean?.let { m -> " ($m)" } ?: "")
                                it[createdAt] = now
                            }
                        }

                        val mesaNumMap = effectiveMesaUuid?.let { id ->
                            Mesas.selectAll().where { Mesas.id eq id }.singleOrNull()?.let { mapOf(id to it[Mesas.numero]) }
                        }.orEmpty()
                        val updatedRow = Reservas.selectAll().where { Reservas.id eq reservaUuid }.single()
                        HttpStatusCode.OK to ((tableStatusChangedTo ?: "") to rowToReservaDTO(updatedRow, mesaNumMap, loadStoreZone(lojaUuid)))
                    }

                    val (httpStatus, pair) = outcome
                    val (tableChange, dto) = pair
                    if (httpStatus != HttpStatusCode.OK || dto == null) {
                        call.respond(httpStatus, ApiResponse<ReservaDTO>(success = false, error = tableChange))
                        return@patch
                    }

                    RealtimeHub.broadcast(
                        lojaId = lojaUuid.toString(),
                        event = RealtimeEvent(
                            type = "reservation_updated",
                            lojaId = lojaUuid.toString(),
                            payload = mapOf("reservaId" to dto.id, "status" to dto.status)
                        ),
                        targetRoles = setOf("garcom", "caixa", "gerente", "admin")
                    )
                    if (tableChange.isNotBlank() && dto.mesaId != null) {
                        RealtimeHub.broadcast(
                            lojaId = lojaUuid.toString(),
                            event = RealtimeEvent(
                                type = "table_status_updated",
                                lojaId = lojaUuid.toString(),
                                payload = mapOf("mesaId" to dto.mesaId, "status" to tableChange)
                            )
                        )
                    }

                    call.respond(ApiResponse(success = true, data = dto, message = "Status da reserva atualizado!"))
                } catch (e: Exception) {
                    call.application.log.error("Error updating reservation status", e)
                    call.respond(HttpStatusCode.InternalServerError, ApiResponse<ReservaDTO>(success = false, error = "Erro ao atualizar status"))
                }
            }
        }
    }
}

