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
import com.menupro.server.models.JWTClaims
import com.menupro.server.models.LoginResponse
import com.menupro.server.models.UsuarioDTO
import com.menupro.server.plugins.DEFAULT_STORE_MODULES
import com.menupro.server.plugins.JWTConfig
import com.menupro.server.plugins.StorePresets
import com.menupro.server.plugins.USER_ASSIGNABLE_MODULES
import com.menupro.server.plugins.generateSecureTokenHex
import com.menupro.server.plugins.getNome
import com.menupro.server.plugins.getPerfil
import com.menupro.server.plugins.getUserId
import com.menupro.server.plugins.isNetworkOwner
import com.menupro.server.plugins.sha256Hex
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.sql.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

private val netJson = Json { ignoreUnknownKeys = true }
private val VALID_NET_COUNTRIES = setOf("BR", "UK")
private val VALID_NET_MODES = setOf("mesa_pos_pago", "totem_pre_pago")
private val VALID_NET_PERIODS = setOf("hoje", "7d", "30d", "mes_atual", "mes_anterior")

@Serializable
data class NetworkCurrencyTotalDTO(
    val pais: String,
    val moeda: String,
    val simboloMoeda: String,
    val faturamento: Double = 0.0,
    val ticketMedio: Double = 0.0,
    val pedidosPagos: Int = 0,
    val lojasCount: Int = 0
)

@Serializable
data class NetworkBranchSummaryDTO(
    val id: String,
    val nome: String,
    val endereco: String? = null,
    val ativa: Boolean = true,
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val fusoHorario: String = "America/Sao_Paulo",
    val modoOperacao: String = "mesa_pos_pago",
    val modulosAtivos: Map<String, Boolean> = DEFAULT_STORE_MODULES,
    val faturamento: Double = 0.0,
    val totalPedidos: Int = 0,
    val pedidosPagos: Int = 0,
    val pedidosAbertos: Int = 0,
    val pedidosCancelados: Int = 0,
    val ticketMedio: Double = 0.0,
    val mesasOcupadas: Int = 0,
    val totalMesas: Int = 0
)

@Serializable
data class NetworkOverviewDTO(
    val organizacaoId: String,
    val organizacaoNome: String,
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val periodo: String = "hoje",
    val dataInicioLabel: String = "",
    val dataFimLabel: String = "",
    val totalLojas: Int = 0,
    val lojasAtivas: Int = 0,
    val lojasSuspensas: Int = 0,
    val totalPedidos: Int = 0,
    val pedidosAbertos: Int = 0,
    val pedidosCancelados: Int = 0,
    val mesasOcupadas: Int = 0,
    val totalMesas: Int = 0,
    val faturamentoPorMoeda: List<NetworkCurrencyTotalDTO> = emptyList(),
    val lojas: List<NetworkBranchSummaryDTO> = emptyList()
)

private fun roundMoney(value: Double): Double =
    BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

/**
 * Groups branch revenue strictly by currency code (e.g., GBP for UK, BRL for BR).
 * Never sums different currencies together.
 */
fun aggregateRevenueByCurrency(branches: List<NetworkBranchSummaryDTO>): List<NetworkCurrencyTotalDTO> {
    if (branches.isEmpty()) return emptyList()
    return branches
        .groupBy { it.moeda.uppercase() }
        .entries
        .sortedBy { (moeda, _) ->
            when (moeda) {
                "GBP" -> 0
                "BRL" -> 1
                else -> 2
            }
        }
        .map { (moeda, group) ->
            val first = group.first()
            val totalRevenue = group.sumOf { it.faturamento }
            val totalPaid = group.sumOf { it.pedidosPagos }
            val avgTicket = if (totalPaid > 0) totalRevenue / totalPaid else 0.0
            NetworkCurrencyTotalDTO(
                pais = first.pais,
                moeda = moeda,
                simboloMoeda = first.simboloMoeda,
                faturamento = roundMoney(totalRevenue),
                ticketMedio = roundMoney(avgTicket),
                pedidosPagos = totalPaid,
                lojasCount = group.size
            )
        }
}

private suspend fun ApplicationCall.requireNetworkOwner(): JWTPrincipal? {
    val principal = principal<JWTPrincipal>()
    if (principal == null) {
        respond(
            HttpStatusCode.Unauthorized,
            ApiResponse<Map<String, String>>(success = false, error = "Autenticação necessária")
        )
        return null
    }
    if (principal.getPerfil() != "admin_rede" && !principal.isNetworkOwner()) {
        respond(
            HttpStatusCode.Forbidden,
            ApiResponse<Map<String, String>>(
                success = false,
                error = "Acesso restrito ao Dono da Rede"
            )
        )
        return null
    }
    return principal
}

private data class BranchRegionMeta(
    val pais: String,
    val idioma: String,
    val moeda: String,
    val simboloMoeda: String,
    val fusoHorario: String,
    val modoOperacao: String,
    val modulosAtivos: Map<String, Boolean>
)

private fun parseBranchMeta(rawJson: String?): BranchRegionMeta {
    val root = if (rawJson.isNullOrBlank()) null else {
        runCatching { netJson.parseToJsonElement(rawJson).jsonObject }.getOrNull()
    }
    val regObj = root?.get("regiao")?.let { runCatching { it.jsonObject }.getOrNull() }
    val opObj = root?.get("operacao")?.let { runCatching { it.jsonObject }.getOrNull() }

    val pais = regObj?.get("pais")?.jsonPrimitive?.contentOrNull?.uppercase()
        ?.takeIf { it in VALID_NET_COUNTRIES } ?: "BR"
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
        ?.takeIf { it in VALID_NET_MODES } ?: "mesa_pos_pago"
    val modulos = StorePresets.parseModulesFromIntegracoes(rawJson)

    return BranchRegionMeta(
        pais = pais,
        idioma = idioma,
        moeda = moeda,
        simboloMoeda = simbolo,
        fusoHorario = fuso,
        modoOperacao = modoOp,
        modulosAtivos = modulos
    )
}

private fun periodStartInstant(zoneId: ZoneId, periodo: String): Instant {
    val today = LocalDate.now(zoneId)
    val startDate = when (periodo) {
        "7d" -> today.minusDays(6)
        "30d" -> today.minusDays(29)
        else -> today
    }
    return startDate.atStartOfDay(zoneId).toInstant()
}

fun Route.networkOwnerRoutes() {
    authenticate("auth-jwt") {
        route("/api/rede") {

            // GET /api/rede/overview?periodo=hoje|7d|30d - Consolidated dashboard scoped strictly to user's organization
            get("/overview") {
                val principal = call.requireNetworkOwner() ?: return@get
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                    ?: return@get call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<NetworkOverviewDTO>(success = false, error = "Usuário inválido")
                    )

                val periodoRaw = call.request.queryParameters["periodo"]?.trim()?.lowercase()
                    ?.takeIf { it in VALID_NET_PERIODS } ?: "hoje"
                val dataInicioRaw = call.request.queryParameters["dataInicio"]?.trim()?.takeIf { it.isNotBlank() }
                val dataFimRaw = call.request.queryParameters["dataFim"]?.trim()?.takeIf { it.isNotBlank() }

                try {
                    val outcome = dbQuery {
                        val userRow = Usuarios.selectAll()
                            .where {
                                (Usuarios.id eq userUuid) and
                                    (Usuarios.perfil eq "admin_rede") and
                                    (Usuarios.ativo eq true)
                            }
                            .singleOrNull() ?: return@dbQuery HttpStatusCode.Forbidden to ApiResponse<NetworkOverviewDTO>(
                            success = false,
                            error = "Conta de Dono da Rede inválida ou inativa"
                        )

                        val orgUuid = userRow[Usuarios.organizacaoId]
                            ?: return@dbQuery HttpStatusCode.Forbidden to ApiResponse<NetworkOverviewDTO>(
                                success = false,
                                error = "Usuário não está vinculado a nenhuma rede"
                            )

                        val orgRow = Organizacoes.selectAll()
                            .where { (Organizacoes.id eq orgUuid) and (Organizacoes.ativa eq true) }
                            .singleOrNull() ?: return@dbQuery HttpStatusCode.Forbidden to ApiResponse<NetworkOverviewDTO>(
                            success = false,
                            error = "Organização/Rede inativa"
                        )
                        val orgPais = orgRow[Organizacoes.pais].trim().uppercase()
                            .takeIf { it in VALID_NET_COUNTRIES } ?: "BR"
                        val orgIsUk = orgPais == "UK"
                        val orgIdioma = if (orgIsUk) "en-GB" else "pt-BR"
                        val orgMoeda = if (orgIsUk) "GBP" else "BRL"
                        val orgSimbolo = if (orgIsUk) "£" else "R$"
                        val orgZoneId = if (orgIsUk) ZoneId.of("Europe/London") else ZoneId.of("America/Sao_Paulo")
                        val orgWindow = resolveReportDateWindow(
                            periodoRaw = periodoRaw,
                            dataInicioRaw = dataInicioRaw,
                            dataFimRaw = dataFimRaw,
                            storeZone = orgZoneId
                        )
                        val lblFmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(orgZoneId)
                        val dataInicioLabel = orgWindow.startInstant?.let { lblFmt.format(it) } ?: ""
                        val dataFimLabel = orgWindow.endInstant?.let { lblFmt.format(it.minusSeconds(1)) }
                            ?: lblFmt.format(Instant.now())

                        val lojaRows = Lojas.selectAll()
                            .where { Lojas.organizacaoId eq orgUuid }
                            .orderBy(Lojas.nome to SortOrder.ASC)
                            .toList()

                        if (lojaRows.isEmpty()) {
                            return@dbQuery HttpStatusCode.OK to ApiResponse(
                                success = true,
                                data = NetworkOverviewDTO(
                                    organizacaoId = orgUuid.toString(),
                                    organizacaoNome = orgRow[Organizacoes.nome],
                                    pais = orgPais,
                                    idioma = orgIdioma,
                                    moeda = orgMoeda,
                                    simboloMoeda = orgSimbolo,
                                    periodo = orgWindow.periodo,
                                    dataInicioLabel = dataInicioLabel,
                                    dataFimLabel = dataFimLabel
                                )
                            )
                        }

                        val lojaIds = lojaRows.map { it[Lojas.id].value }
                        val cfgByLoja = ConfiguracoesSistema.selectAll()
                            .where { ConfiguracoesSistema.lojaId inList lojaIds }
                            .associateBy { it[ConfiguracoesSistema.lojaId] }

                        val metaByLoja = lojaIds.associateWith { lid ->
                            parseBranchMeta(cfgByLoja[lid]?.get(ConfiguracoesSistema.integracoesJson))
                        }

                        val windowByLoja = lojaIds.associateWith { lid ->
                            val tzStr = metaByLoja[lid]?.fusoHorario ?: "America/Sao_Paulo"
                            val zoneId = runCatching { ZoneId.of(tzStr) }.getOrElse { ZoneId.of("UTC") }
                            resolveReportDateWindow(
                                periodoRaw = periodoRaw,
                                dataInicioRaw = dataInicioRaw,
                                dataFimRaw = dataFimRaw,
                                storeZone = zoneId
                            )
                        }
                        val minStartInstant = windowByLoja.values.mapNotNull { it.startInstant }.minOrNull() ?: Instant.EPOCH

                        val pedidosByLoja = Pedidos.selectAll()
                            .where {
                                (Pedidos.lojaId inList lojaIds) and
                                    (Pedidos.horaPedido greaterEq minStartInstant)
                            }
                            .toList()
                            .groupBy { it[Pedidos.lojaId] }

                        val mesasByLoja = Mesas.selectAll()
                            .where { (Mesas.lojaId inList lojaIds) and (Mesas.ativa eq true) }
                            .toList()
                            .groupBy { it[Mesas.lojaId] }

                        val branchDtos = lojaRows.map { row ->
                            val lid = row[Lojas.id].value
                            val meta = metaByLoja[lid] ?: parseBranchMeta(null)
                            val branchWin = windowByLoja[lid]
                            val branchStart = branchWin?.startInstant ?: minStartInstant
                            val branchEnd = branchWin?.endInstant
                            val branchOrders = pedidosByLoja[lid].orEmpty().filter { order ->
                                val ts = order[Pedidos.horaPedido]
                                !ts.isBefore(branchStart) && (branchEnd == null || ts.isBefore(branchEnd))
                            }

                            val validOrders = branchOrders.filter { it[Pedidos.status] != "cancelado" }
                            val paidOrders = validOrders.filter { it[Pedidos.statusPagamento] == "pago" }
                            val openOrders = validOrders.filter { it[Pedidos.statusPagamento] != "pago" }
                            val cancelledOrders = branchOrders.filter { it[Pedidos.status] == "cancelado" }

                            val revenue = paidOrders.sumOf { it[Pedidos.valorTotal].toDouble() }
                            val avgTicket = if (paidOrders.isNotEmpty()) revenue / paidOrders.size else 0.0

                            val branchTables = mesasByLoja[lid].orEmpty()
                            val occupiedTables = branchTables.count {
                                it[Mesas.status] == "ocupada" || it[Mesas.status] == "conta_pedida"
                            }

                            NetworkBranchSummaryDTO(
                                id = lid.toString(),
                                nome = row[Lojas.nome],
                                endereco = row[Lojas.endereco],
                                ativa = row[Lojas.ativa],
                                pais = meta.pais,
                                idioma = meta.idioma,
                                moeda = meta.moeda,
                                simboloMoeda = meta.simboloMoeda,
                                fusoHorario = meta.fusoHorario,
                                modoOperacao = meta.modoOperacao,
                                modulosAtivos = meta.modulosAtivos,
                                faturamento = roundMoney(revenue),
                                totalPedidos = validOrders.size,
                                pedidosPagos = paidOrders.size,
                                pedidosAbertos = openOrders.size,
                                pedidosCancelados = cancelledOrders.size,
                                ticketMedio = roundMoney(avgTicket),
                                mesasOcupadas = occupiedTables,
                                totalMesas = branchTables.size
                            )
                        }

                        HttpStatusCode.OK to ApiResponse(
                            success = true,
                            data = NetworkOverviewDTO(
                                organizacaoId = orgUuid.toString(),
                                organizacaoNome = orgRow[Organizacoes.nome],
                                pais = orgPais,
                                idioma = orgIdioma,
                                moeda = orgMoeda,
                                simboloMoeda = orgSimbolo,
                                periodo = orgWindow.periodo,
                                dataInicioLabel = dataInicioLabel,
                                dataFimLabel = dataFimLabel,
                                totalLojas = branchDtos.size,
                                lojasAtivas = branchDtos.count { it.ativa },
                                lojasSuspensas = branchDtos.count { !it.ativa },
                                totalPedidos = branchDtos.sumOf { it.totalPedidos },
                                pedidosAbertos = branchDtos.sumOf { it.pedidosAbertos },
                                pedidosCancelados = branchDtos.sumOf { it.pedidosCancelados },
                                mesasOcupadas = branchDtos.sumOf { it.mesasOcupadas },
                                totalMesas = branchDtos.sumOf { it.totalMesas },
                                faturamentoPorMoeda = aggregateRevenueByCurrency(branchDtos),
                                lojas = branchDtos
                            )
                        )
                    }

                    call.respond(outcome.first, outcome.second)
                } catch (e: IllegalArgumentException) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<NetworkOverviewDTO>(success = false, error = e.message ?: "Período inválido")
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error loading network overview", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<NetworkOverviewDTO>(success = false, error = "Erro ao carregar painel da rede")
                    )
                }
            }

            // POST /api/rede/selecionar-loja/{lojaId} - Issue branch-scoped admin JWT without logout
            post("/selecionar-loja/{lojaId}") {
                val principal = call.requireNetworkOwner() ?: return@post
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        LoginResponse(success = false, message = "Usuário inválido")
                    )
                val targetLojaUuid = call.parameters["lojaId"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        LoginResponse(success = false, message = "ID da filial inválido")
                    )

                try {
                    val outcome = dbQuery {
                        val userRow = Usuarios.selectAll()
                            .where {
                                (Usuarios.id eq userUuid) and
                                    (Usuarios.perfil eq "admin_rede") and
                                    (Usuarios.ativo eq true)
                            }
                            .singleOrNull() ?: return@dbQuery HttpStatusCode.Forbidden to LoginResponse(
                            success = false,
                            message = "Conta de Dono da Rede inválida ou inativa"
                        )

                        val orgUuid = userRow[Usuarios.organizacaoId]
                            ?: return@dbQuery HttpStatusCode.Forbidden to LoginResponse(
                                success = false,
                                message = "Usuário sem rede vinculada"
                            )

                        val orgActive = Organizacoes.selectAll()
                            .where { (Organizacoes.id eq orgUuid) and (Organizacoes.ativa eq true) }
                            .count() > 0
                        if (!orgActive) {
                            return@dbQuery HttpStatusCode.Forbidden to LoginResponse(
                                success = false,
                                message = "Organização/Rede inativa"
                            )
                        }

                        val targetLoja = Lojas.selectAll()
                            .where { Lojas.id eq targetLojaUuid }
                            .singleOrNull() ?: return@dbQuery HttpStatusCode.NotFound to LoginResponse(
                            success = false,
                            message = "Filial não encontrada"
                        )

                        if (targetLoja[Lojas.organizacaoId] != orgUuid) {
                            return@dbQuery HttpStatusCode.Forbidden to LoginResponse(
                                success = false,
                                message = "Acesso negado: esta filial não pertence à sua rede"
                            )
                        }

                        if (!targetLoja[Lojas.ativa]) {
                            return@dbQuery HttpStatusCode.Forbidden to LoginResponse(
                                success = false,
                                message = "Esta filial está suspensa no momento"
                            )
                        }

                        val now = Instant.now()
                        val refreshToken = generateSecureTokenHex(32)
                        val refreshHash = sha256Hex(refreshToken)
                        val refreshExpiresAt = now.plus(Duration.ofDays(JWTConfig.refreshExpirationDays))

                        SessoesRefresh.insert {
                            it[id] = UUID.randomUUID()
                            it[usuarioId] = userUuid
                            it[lojaId] = targetLojaUuid
                            it[perfilSessao] = "admin"
                            it[tokenHash] = refreshHash
                            it[revogado] = false
                            it[expiraEm] = refreshExpiresAt
                            it[createdAt] = now
                        }

                        Auditoria.insert {
                            it[id] = UUID.randomUUID()
                            it[lojaId] = targetLojaUuid
                            it[tipo] = "update"
                            it[tabelaAfetada] = "lojas"
                            it[registroId] = targetLojaUuid
                            it[usuarioId] = userUuid
                            it[usuarioNome] = userRow[Usuarios.nome]
                            it[perfilUsuario] = "admin_rede"
                            it[descricao] = "Dono da rede acessou filial: ${targetLoja[Lojas.nome]}"
                            it[createdAt] = now
                        }

                        val jwt = JWTConfig.generateToken(
                            JWTClaims(
                                userId = userUuid.toString(),
                                lojaId = targetLojaUuid.toString(),
                                perfil = "admin",
                                nome = userRow[Usuarios.nome],
                                orgId = orgUuid.toString(),
                                isNetworkOwner = true
                            )
                        )

                        HttpStatusCode.OK to LoginResponse(
                            success = true,
                            token = jwt,
                            refreshToken = refreshToken,
                            usuario = UsuarioDTO(
                                id = userUuid.toString(),
                                nome = userRow[Usuarios.nome],
                                email = userRow[Usuarios.email],
                                perfil = "admin",
                                lojaId = targetLojaUuid.toString(),
                                organizacaoId = orgUuid.toString(),
                                isNetworkOwner = true,
                                acessoEstoque = true,
                                modulosPermitidos = USER_ASSIGNABLE_MODULES.associateWith { true },
                                estoqueZonasPermitidas = listOf("*")
                            ),
                            message = "Filial selecionada com sucesso"
                        )
                    }

                    call.respond(outcome.first, outcome.second)
                } catch (e: IllegalArgumentException) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<NetworkOverviewDTO>(success = false, error = e.message ?: "Período inválido")
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error switching network branch", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        LoginResponse(success = false, message = "Erro ao alternar filial")
                    )
                }
            }

            // POST /api/rede/voltar-rede - Return from branch management back to admin_rede context
            post("/voltar-rede") {
                val principal = call.requireNetworkOwner() ?: return@post
                val userUuid = runCatching { UUID.fromString(principal.getUserId()) }.getOrNull()
                    ?: return@post call.respond(
                        HttpStatusCode.BadRequest,
                        LoginResponse(success = false, message = "Usuário inválido")
                    )

                try {
                    val outcome = dbQuery {
                        val userRow = Usuarios.selectAll()
                            .where {
                                (Usuarios.id eq userUuid) and
                                    (Usuarios.perfil eq "admin_rede") and
                                    (Usuarios.ativo eq true)
                            }
                            .singleOrNull() ?: return@dbQuery HttpStatusCode.Forbidden to LoginResponse(
                            success = false,
                            message = "Conta de Dono da Rede inválida ou inativa"
                        )

                        val orgUuid = userRow[Usuarios.organizacaoId]
                            ?: return@dbQuery HttpStatusCode.Forbidden to LoginResponse(
                                success = false,
                                message = "Usuário sem rede vinculada"
                            )

                        val orgActive = Organizacoes.selectAll()
                            .where { (Organizacoes.id eq orgUuid) and (Organizacoes.ativa eq true) }
                            .count() > 0
                        if (!orgActive) {
                            return@dbQuery HttpStatusCode.Forbidden to LoginResponse(
                                success = false,
                                message = "Organização/Rede inativa"
                            )
                        }

                        val anchorLojaUuid = userRow[Usuarios.lojaId]
                        val now = Instant.now()
                        val refreshToken = generateSecureTokenHex(32)
                        val refreshHash = sha256Hex(refreshToken)
                        val refreshExpiresAt = now.plus(Duration.ofDays(JWTConfig.refreshExpirationDays))

                        SessoesRefresh.insert {
                            it[id] = UUID.randomUUID()
                            it[usuarioId] = userUuid
                            it[lojaId] = anchorLojaUuid
                            it[perfilSessao] = "admin_rede"
                            it[tokenHash] = refreshHash
                            it[revogado] = false
                            it[expiraEm] = refreshExpiresAt
                            it[createdAt] = now
                        }

                        val jwt = JWTConfig.generateToken(
                            JWTClaims(
                                userId = userUuid.toString(),
                                lojaId = anchorLojaUuid.toString(),
                                perfil = "admin_rede",
                                nome = userRow[Usuarios.nome],
                                orgId = orgUuid.toString(),
                                isNetworkOwner = true
                            )
                        )

                        HttpStatusCode.OK to LoginResponse(
                            success = true,
                            token = jwt,
                            refreshToken = refreshToken,
                            usuario = UsuarioDTO(
                                id = userUuid.toString(),
                                nome = userRow[Usuarios.nome],
                                email = userRow[Usuarios.email],
                                perfil = "admin_rede",
                                lojaId = anchorLojaUuid.toString(),
                                organizacaoId = orgUuid.toString(),
                                isNetworkOwner = true
                            ),
                            message = "Retornado ao painel da rede"
                        )
                    }

                    call.respond(outcome.first, outcome.second)
                } catch (e: IllegalArgumentException) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<NetworkOverviewDTO>(success = false, error = e.message ?: "Período inválido")
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error returning to network dashboard", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        LoginResponse(success = false, message = "Erro ao voltar ao painel da rede")
                    )
                }
            }
        }
    }
}

