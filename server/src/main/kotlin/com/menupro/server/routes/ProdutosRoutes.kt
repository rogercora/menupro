package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Categorias
import com.menupro.server.database.tables.Produtos
import com.menupro.server.models.ApiResponse
import com.menupro.server.models.CategoriaDTO
import com.menupro.server.models.ProdutoDTO
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.sql.JoinType
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.selectAll
import java.util.UUID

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
    }
}
