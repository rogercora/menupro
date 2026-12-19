package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.OpcoesVariacao
import com.menupro.server.database.tables.Produtos
import com.menupro.server.database.tables.Variacoes
import com.menupro.server.models.ApiResponse
import com.menupro.server.models.OpcaoVariacaoDTO
import com.menupro.server.models.VariacaoDTO
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.requireRoles
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

private val VALID_VARIATION_TYPES = setOf("radio", "check", "select")

@Serializable
data class CreateVariacaoRequest(
    val nomeVariacao: String,
    val tipo: String = "radio",
    val obrigatorio: Boolean = false,
    val ordemExibicao: Int = 0
)

@Serializable
data class UpdateVariacaoRequest(
    val nomeVariacao: String,
    val tipo: String = "radio",
    val obrigatorio: Boolean = false,
    val ordemExibicao: Int = 0,
    val ativa: Boolean = true
)

@Serializable
data class CreateOpcaoVariacaoRequest(
    val nomeOpcao: String,
    val descricao: String? = null,
    val precoAdicional: Double = 0.0,
    val ordemExibicao: Int = 0,
    val disponivel: Boolean = true
)

@Serializable
data class UpdateOpcaoVariacaoRequest(
    val nomeOpcao: String,
    val descricao: String? = null,
    val precoAdicional: Double = 0.0,
    val ordemExibicao: Int = 0,
    val disponivel: Boolean = true
)

internal fun loadVariacoesByProduto(produtoIds: List<UUID>): Map<UUID, List<VariacaoDTO>> {
    if (produtoIds.isEmpty()) return emptyMap()

    val variacaoRows = Variacoes.selectAll()
        .where { (Variacoes.produtoId inList produtoIds) and (Variacoes.ativa eq true) }
        .orderBy(Variacoes.ordemExibicao to SortOrder.ASC, Variacoes.createdAt to SortOrder.ASC)
        .toList()

    if (variacaoRows.isEmpty()) return emptyMap()

    val variacaoIds = variacaoRows.map { it[Variacoes.id].value }
    val opcoesByVariacao = OpcoesVariacao.selectAll()
        .where { OpcoesVariacao.variacaoId inList variacaoIds }
        .orderBy(OpcoesVariacao.ordemExibicao to SortOrder.ASC, OpcoesVariacao.createdAt to SortOrder.ASC)
        .groupBy { it[OpcoesVariacao.variacaoId] }

    return variacaoRows
        .map { vRow ->
            val vId = vRow[Variacoes.id].value
            val pId = vRow[Variacoes.produtoId]
            val opcoes = opcoesByVariacao[vId].orEmpty().map { oRow ->
                OpcaoVariacaoDTO(
                    id = oRow[OpcoesVariacao.id].value.toString(),
                    variacaoId = vId.toString(),
                    nomeOpcao = oRow[OpcoesVariacao.nomeOpcao],
                    descricao = oRow[OpcoesVariacao.descricao],
                    precoAdicional = oRow[OpcoesVariacao.precoAdicional].toDouble(),
                    ordemExibicao = oRow[OpcoesVariacao.ordemExibicao],
                    disponivel = oRow[OpcoesVariacao.disponivel]
                )
            }
            pId to VariacaoDTO(
                id = vId.toString(),
                produtoId = pId.toString(),
                nomeVariacao = vRow[Variacoes.nomeVariacao],
                tipo = vRow[Variacoes.tipo],
                obrigatorio = vRow[Variacoes.obrigatorio],
                ordemExibicao = vRow[Variacoes.ordemExibicao],
                ativa = vRow[Variacoes.ativa],
                opcoes = opcoes
            )
        }
        .groupBy({ it.first }, { it.second })
}

fun Route.variacoesRoutes() {
    authenticate("auth-jwt") {
        // GET /api/produtos/{produtoId}/variacoes
        get("/api/produtos/{produtoId}/variacoes") {
            val principal = call.requireRoles() ?: return@get
            val lojaUuid = UUID.fromString(principal.getLojaId())
            val produtoUuid = call.parameters["produtoId"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@get call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<List<VariacaoDTO>>(success = false, error = "produtoId inválido")
                )

            try {
                val result = dbQuery {
                    val exists = Produtos.selectAll()
                        .where { (Produtos.id eq produtoUuid) and (Produtos.lojaId eq lojaUuid) }
                        .count() > 0
                    if (!exists) return@dbQuery null
                    loadVariacoesByProduto(listOf(produtoUuid))[produtoUuid].orEmpty()
                }

                if (result == null) {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<List<VariacaoDTO>>(success = false, error = "Produto não encontrado")
                    )
                } else {
                    call.respond(ApiResponse(success = true, data = result))
                }
            } catch (e: Exception) {
                call.application.log.error("Error listing variations", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<List<VariacaoDTO>>(success = false, error = "Erro ao listar variações")
                )
            }
        }

        // POST /api/produtos/{produtoId}/variacoes
        post("/api/produtos/{produtoId}/variacoes") {
            val principal = call.requireRoles("admin", "gerente") ?: return@post
            val lojaUuid = UUID.fromString(principal.getLojaId())
            val produtoUuid = call.parameters["produtoId"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "produtoId inválido")
                )

            try {
                val request = call.receive<CreateVariacaoRequest>()
                val nome = request.nomeVariacao.trim()
                val tipo = request.tipo.trim().lowercase()

                if (nome.isBlank()) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "Nome da variação é obrigatório")
                    )
                    return@post
                }
                if (tipo !in VALID_VARIATION_TYPES) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "Tipo inválido: $tipo (use radio, check ou select)")
                    )
                    return@post
                }

                val variacaoId = UUID.randomUUID()
                val created = dbQuery {
                    val exists = Produtos.selectAll()
                        .where { (Produtos.id eq produtoUuid) and (Produtos.lojaId eq lojaUuid) }
                        .count() > 0
                    if (!exists) return@dbQuery false

                    Variacoes.insert {
                        it[id] = variacaoId
                        it[produtoId] = produtoUuid
                        it[nomeVariacao] = nome
                        it[Variacoes.tipo] = tipo
                        it[obrigatorio] = request.obrigatorio
                        it[ordemExibicao] = request.ordemExibicao
                        it[ativa] = true
                    }
                    true
                }

                if (!created) {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Produto não encontrado")
                    )
                } else {
                    call.respond(
                        HttpStatusCode.Created,
                        ApiResponse(
                            success = true,
                            data = mapOf("id" to variacaoId.toString()),
                            message = "Variação criada"
                        )
                    )
                }
            } catch (e: Exception) {
                call.application.log.error("Error creating variation", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = "Erro ao criar variação")
                )
            }
        }

        // PUT /api/variacoes/{id}
        put("/api/variacoes/{id}") {
            val principal = call.requireRoles("admin", "gerente") ?: return@put
            val lojaUuid = UUID.fromString(principal.getLojaId())
            val variacaoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@put call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "ID inválido")
                )

            try {
                val request = call.receive<UpdateVariacaoRequest>()
                val nome = request.nomeVariacao.trim()
                val tipo = request.tipo.trim().lowercase()

                if (nome.isBlank() || tipo !in VALID_VARIATION_TYPES) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "Dados da variação inválidos")
                    )
                    return@put
                }

                val updated = dbQuery {
                    val belongs = Variacoes
                        .innerJoin(Produtos, { Variacoes.produtoId }, { Produtos.id })
                        .selectAll()
                        .where { (Variacoes.id eq variacaoUuid) and (Produtos.lojaId eq lojaUuid) }
                        .count() > 0
                    if (!belongs) return@dbQuery false

                    Variacoes.update({ Variacoes.id eq variacaoUuid }) {
                        it[nomeVariacao] = nome
                        it[Variacoes.tipo] = tipo
                        it[obrigatorio] = request.obrigatorio
                        it[ordemExibicao] = request.ordemExibicao
                        it[ativa] = request.ativa
                    } > 0
                }

                if (updated) {
                    call.respond(ApiResponse<Map<String, String>>(success = true, message = "Variação atualizada"))
                } else {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Variação não encontrada")
                    )
                }
            } catch (e: Exception) {
                call.application.log.error("Error updating variation", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = "Erro ao atualizar variação")
                )
            }
        }

        // DELETE /api/variacoes/{id}
        delete("/api/variacoes/{id}") {
            val principal = call.requireRoles("admin", "gerente") ?: return@delete
            val lojaUuid = UUID.fromString(principal.getLojaId())
            val variacaoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@delete call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "ID inválido")
                )

            try {
                val deleted = dbQuery {
                    val belongs = Variacoes
                        .innerJoin(Produtos, { Variacoes.produtoId }, { Produtos.id })
                        .selectAll()
                        .where { (Variacoes.id eq variacaoUuid) and (Produtos.lojaId eq lojaUuid) }
                        .count() > 0
                    if (!belongs) return@dbQuery false

                    Variacoes.deleteWhere { Variacoes.id eq variacaoUuid } > 0
                }

                if (deleted) {
                    call.respond(ApiResponse<Map<String, String>>(success = true, message = "Variação excluída"))
                } else {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Variação não encontrada")
                    )
                }
            } catch (e: Exception) {
                call.application.log.error("Error deleting variation", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = "Erro ao excluir variação")
                )
            }
        }

        // POST /api/variacoes/{id}/opcoes
        post("/api/variacoes/{id}/opcoes") {
            val principal = call.requireRoles("admin", "gerente") ?: return@post
            val lojaUuid = UUID.fromString(principal.getLojaId())
            val variacaoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "variacaoId inválido")
                )

            try {
                val request = call.receive<CreateOpcaoVariacaoRequest>()
                val nome = request.nomeOpcao.trim()
                if (nome.isBlank()) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "Nome da opção é obrigatório")
                    )
                    return@post
                }
                if (request.precoAdicional < 0.0) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "Preço adicional não pode ser negativo")
                    )
                    return@post
                }

                val opcaoId = UUID.randomUUID()
                val created = dbQuery {
                    val belongs = Variacoes
                        .innerJoin(Produtos, { Variacoes.produtoId }, { Produtos.id })
                        .selectAll()
                        .where { (Variacoes.id eq variacaoUuid) and (Produtos.lojaId eq lojaUuid) }
                        .count() > 0
                    if (!belongs) return@dbQuery false

                    OpcoesVariacao.insert {
                        it[id] = opcaoId
                        it[variacaoId] = variacaoUuid
                        it[nomeOpcao] = nome
                        it[descricao] = request.descricao?.trim()?.takeIf { d -> d.isNotBlank() }
                        it[precoAdicional] = BigDecimal.valueOf(request.precoAdicional).setScale(2, RoundingMode.HALF_UP)
                        it[ordemExibicao] = request.ordemExibicao
                        it[disponivel] = request.disponivel
                    }
                    true
                }

                if (!created) {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Variação não encontrada")
                    )
                } else {
                    call.respond(
                        HttpStatusCode.Created,
                        ApiResponse(
                            success = true,
                            data = mapOf("id" to opcaoId.toString()),
                            message = "Opção criada"
                        )
                    )
                }
            } catch (e: Exception) {
                call.application.log.error("Error creating variation option", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = "Erro ao criar opção")
                )
            }
        }

        // PUT /api/opcoes/{id}
        put("/api/opcoes/{id}") {
            val principal = call.requireRoles("admin", "gerente") ?: return@put
            val lojaUuid = UUID.fromString(principal.getLojaId())
            val opcaoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@put call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "ID inválido")
                )

            try {
                val request = call.receive<UpdateOpcaoVariacaoRequest>()
                val nome = request.nomeOpcao.trim()
                if (nome.isBlank() || request.precoAdicional < 0.0) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "Dados da opção inválidos")
                    )
                    return@put
                }

                val updated = dbQuery {
                    val belongs = OpcoesVariacao
                        .innerJoin(Variacoes, { OpcoesVariacao.variacaoId }, { Variacoes.id })
                        .innerJoin(Produtos, { Variacoes.produtoId }, { Produtos.id })
                        .selectAll()
                        .where { (OpcoesVariacao.id eq opcaoUuid) and (Produtos.lojaId eq lojaUuid) }
                        .count() > 0
                    if (!belongs) return@dbQuery false

                    OpcoesVariacao.update({ OpcoesVariacao.id eq opcaoUuid }) {
                        it[nomeOpcao] = nome
                        it[descricao] = request.descricao?.trim()?.takeIf { d -> d.isNotBlank() }
                        it[precoAdicional] = BigDecimal.valueOf(request.precoAdicional).setScale(2, RoundingMode.HALF_UP)
                        it[ordemExibicao] = request.ordemExibicao
                        it[disponivel] = request.disponivel
                    } > 0
                }

                if (updated) {
                    call.respond(ApiResponse<Map<String, String>>(success = true, message = "Opção atualizada"))
                } else {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Opção não encontrada")
                    )
                }
            } catch (e: Exception) {
                call.application.log.error("Error updating variation option", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = "Erro ao atualizar opção")
                )
            }
        }

        // DELETE /api/opcoes/{id}
        delete("/api/opcoes/{id}") {
            val principal = call.requireRoles("admin", "gerente") ?: return@delete
            val lojaUuid = UUID.fromString(principal.getLojaId())
            val opcaoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@delete call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "ID inválido")
                )

            try {
                val deleted = dbQuery {
                    val belongs = OpcoesVariacao
                        .innerJoin(Variacoes, { OpcoesVariacao.variacaoId }, { Variacoes.id })
                        .innerJoin(Produtos, { Variacoes.produtoId }, { Produtos.id })
                        .selectAll()
                        .where { (OpcoesVariacao.id eq opcaoUuid) and (Produtos.lojaId eq lojaUuid) }
                        .count() > 0
                    if (!belongs) return@dbQuery false

                    OpcoesVariacao.deleteWhere { OpcoesVariacao.id eq opcaoUuid } > 0
                }

                if (deleted) {
                    call.respond(ApiResponse<Map<String, String>>(success = true, message = "Opção excluída"))
                } else {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Opção não encontrada")
                    )
                }
            } catch (e: Exception) {
                call.application.log.error("Error deleting variation option", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = "Erro ao excluir opção")
                )
            }
        }
    }
}

