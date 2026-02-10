package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Categorias
import com.menupro.server.database.tables.Produtos
import com.menupro.server.models.ApiResponse
import com.menupro.server.models.CategoriaDTO
import com.menupro.server.models.ProdutoDTO
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import java.util.UUID

@Serializable
data class CreateProdutoRequest(
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val categoriaId: String? = null,
    val imagemUrl: String? = null,
    val tempoPreparoEstimado: Int? = null,
    val destaque: Boolean = false
)

@Serializable
data class UpdateProdutoRequest(
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val categoriaId: String? = null,
    val imagemUrl: String? = null,
    val tempoPreparoEstimado: Int? = null,
    val disponivel: Boolean = true,
    val ativo: Boolean = true,
    val destaque: Boolean = false
)

@Serializable
data class CreateCategoriaRequest(
    val nome: String,
    val descricao: String? = null,
    val ordemExibicao: Int = 0,
    val imagemUrl: String? = null
)

@Serializable
data class UpdateCategoriaRequest(
    val nome: String,
    val descricao: String? = null,
    val ordemExibicao: Int = 0,
    val imagemUrl: String? = null,
    val ativa: Boolean = true
)

fun Route.produtosRoutes() {
    route("/api/produtos") {
        
        // GET all products
        get {
            try {
                val produtos = dbQuery {
                    Produtos.join(Categorias, JoinType.LEFT, Produtos.categoriaId, Categorias.id)
                        .selectAll()
                        .where { Produtos.ativo eq true }
                        .map { row ->
                            ProdutoDTO(
                                id = row[Produtos.id].toString(),
                                categoriaId = row[Produtos.categoriaId]?.toString(),
                                categoriaNome = row.getOrNull(Categorias.nome),
                                nome = row[Produtos.nome],
                                descricao = row[Produtos.descricao],
                                preco = row[Produtos.precoBase].toDouble(),
                                precoPromocional = row[Produtos.precoPromocional]?.toDouble(),
                                imagemUrl = row[Produtos.imagemUrl],
                                tempoPreparoEstimado = row[Produtos.tempoPreparoEstimado],
                                disponivel = row[Produtos.disponivel],
                                destaque = row[Produtos.destaque]
                            )
                        }
                }
                call.respond(ApiResponse<List<ProdutoDTO>>(success = true, data = produtos))
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<List<ProdutoDTO>>(success = false, error = e.message)
                )
            }
        }
        
        // GET products by category
        get("/categoria/{categoriaId}") {
            val categoriaId = call.parameters["categoriaId"]
            if (categoriaId == null) {
                call.respond(HttpStatusCode.BadRequest, ApiResponse<List<ProdutoDTO>>(success = false, error = "categoriaId required"))
                return@get
            }
            
            try {
                val produtos = dbQuery {
                    Produtos.selectAll()
                        .where { (Produtos.categoriaId eq UUID.fromString(categoriaId)) and (Produtos.ativo eq true) }
                        .map { row ->
                        ProdutoDTO(
                            id = row[Produtos.id].toString(),
                            categoriaId = row[Produtos.categoriaId]?.toString(),
                            nome = row[Produtos.nome],
                            descricao = row[Produtos.descricao],
                            preco = row[Produtos.precoBase].toDouble(),
                            precoPromocional = row[Produtos.precoPromocional]?.toDouble(),
                            imagemUrl = row[Produtos.imagemUrl],
                            tempoPreparoEstimado = row[Produtos.tempoPreparoEstimado],
                            disponivel = row[Produtos.disponivel],
                            destaque = row[Produtos.destaque]
                        )
                    }
                }
                call.respond(ApiResponse<List<ProdutoDTO>>(success = true, data = produtos))
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<List<ProdutoDTO>>(success = false, error = e.message)
                )
            }
        }
        
        // POST create product
        post {
            try {
                val request = call.receive<CreateProdutoRequest>()
                val produtoId = UUID.randomUUID()
                
                dbQuery {
                    Produtos.insert {
                        it[id] = produtoId
                        it[lojaId] = UUID.fromString("00000000-0000-0000-0000-000000000001")
                        it[categoriaId] = request.categoriaId?.let { UUID.fromString(it) }
                        it[nome] = request.nome
                        it[descricao] = request.descricao
                        it[precoBase] = request.preco.toBigDecimal()
                        it[imagemUrl] = request.imagemUrl
                        it[tempoPreparoEstimado] = request.tempoPreparoEstimado
                        it[disponivel] = true
                        it[ativo] = true
                        it[destaque] = request.destaque
                    }
                }
                
                call.respond(
                    HttpStatusCode.Created,
                    ApiResponse<Map<String, String>>(
                        success = true,
                        message = "Produto criado",
                        data = mapOf("id" to produtoId.toString())
                    )
                )
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = e.message)
                )
            }
        }
        
        // PUT update product
        put("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@put call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "ID required")
                )
                val request = call.receive<UpdateProdutoRequest>()
                
                val updated = dbQuery {
                    Produtos.update({ Produtos.id eq UUID.fromString(id) }) {
                        it[categoriaId] = request.categoriaId?.let { UUID.fromString(it) }
                        it[nome] = request.nome
                        it[descricao] = request.descricao
                        it[precoBase] = request.preco.toBigDecimal()
                        it[imagemUrl] = request.imagemUrl
                        it[tempoPreparoEstimado] = request.tempoPreparoEstimado
                        it[disponivel] = request.disponivel
                        it[ativo] = request.ativo
                        it[destaque] = request.destaque
                    }
                }
                
                if (updated > 0) {
                    call.respond(
                        ApiResponse<Map<String, String>>(
                            success = true,
                            message = "Produto atualizado"
                        )
                    )
                } else {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Produto não encontrado")
                    )
                }
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = e.message)
                )
            }
        }
        
        // DELETE product
        delete("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@delete call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "ID required")
                )
                
                val deleted = dbQuery {
                    Produtos.deleteWhere { Produtos.id eq UUID.fromString(id) }
                }
                
                if (deleted > 0) {
                    call.respond(
                        ApiResponse<Map<String, String>>(
                            success = true,
                            message = "Produto excluído"
                        )
                    )
                } else {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Produto não encontrado")
                    )
                }
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = e.message)
                )
            }
        }
    }
    
    route("/api/categorias") {
        // GET all categories
        get {
            try {
                val categorias = dbQuery {
                    Categorias.selectAll()
                        .where { Categorias.ativa eq true }
                        .orderBy(Categorias.ordemExibicao)
                        .map { row ->
                            CategoriaDTO(
                                id = row[Categorias.id].toString(),
                                nome = row[Categorias.nome],
                                descricao = row[Categorias.descricao],
                                ordemExibicao = row[Categorias.ordemExibicao],
                                imagemUrl = row[Categorias.imagemUrl],
                                ativa = row[Categorias.ativa]
                            )
                        }
                }
                call.respond(ApiResponse<List<CategoriaDTO>>(success = true, data = categorias))
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<List<CategoriaDTO>>(success = false, error = e.message)
                )
            }
        }
        
        // POST create category
        post {
            try {
                val request = call.receive<CreateCategoriaRequest>()
                val categoriaId = UUID.randomUUID()
                
                dbQuery {
                    Categorias.insert {
                        it[id] = categoriaId
                        it[lojaId] = UUID.fromString("00000000-0000-0000-0000-000000000001")
                        it[nome] = request.nome
                        it[descricao] = request.descricao
                        it[ordemExibicao] = request.ordemExibicao
                        it[imagemUrl] = request.imagemUrl
                        it[ativa] = true
                    }
                }
                
                call.respond(
                    HttpStatusCode.Created,
                    ApiResponse<Map<String, String>>(
                        success = true,
                        message = "Categoria criada",
                        data = mapOf("id" to categoriaId.toString())
                    )
                )
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = e.message)
                )
            }
        }
        
        // PUT update category
        put("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@put call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "ID required")
                )
                val request = call.receive<UpdateCategoriaRequest>()
                
                val updated = dbQuery {
                    Categorias.update({ Categorias.id eq UUID.fromString(id) }) {
                        it[nome] = request.nome
                        it[descricao] = request.descricao
                        it[ordemExibicao] = request.ordemExibicao
                        it[imagemUrl] = request.imagemUrl
                        it[ativa] = request.ativa
                    }
                }
                
                if (updated > 0) {
                    call.respond(
                        ApiResponse<Map<String, String>>(
                            success = true,
                            message = "Categoria atualizada"
                        )
                    )
                } else {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Categoria não encontrada")
                    )
                }
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = e.message)
                )
            }
        }
        
        // DELETE category
        delete("/{id}") {
            try {
                val id = call.parameters["id"] ?: return@delete call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "ID required")
                )
                
                val deleted = dbQuery {
                    Categorias.deleteWhere { Categorias.id eq UUID.fromString(id) }
                }
                
                if (deleted > 0) {
                    call.respond(
                        ApiResponse<Map<String, String>>(
                            success = true,
                            message = "Categoria excluída"
                        )
                    )
                } else {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<Map<String, String>>(success = false, error = "Categoria não encontrada")
                    )
                }
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = e.message)
                )
            }
        }
    }
}
