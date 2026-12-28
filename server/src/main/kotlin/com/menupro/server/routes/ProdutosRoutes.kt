package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Categorias
import com.menupro.server.database.tables.Produtos
import com.menupro.server.models.ApiResponse
import com.menupro.server.models.CategoriaDTO
import com.menupro.server.models.ProdutoDTO
import com.menupro.server.plugins.SupabaseStorageService
import com.menupro.server.plugins.getLojaId
import com.menupro.server.plugins.requireRoles
import java.util.Base64
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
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

@Serializable
data class UploadProductImageRequest(
    val imageBase64: String,
    val contentType: String = "image/webp",
    val previousImageUrl: String? = null
)

fun Route.produtosRoutes() {
    authenticate("auth-jwt") {
        route("/api/produtos") {

            // GET all products (any authenticated role, scoped to loja)
            get {
                val principal = call.requireRoles() ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val produtos = dbQuery {
                        val rows = Produtos.join(Categorias, JoinType.LEFT, Produtos.categoriaId, Categorias.id)
                            .selectAll()
                            .where { (Produtos.lojaId eq lojaUuid) and (Produtos.ativo eq true) }
                            .orderBy(
                                Categorias.ordemExibicao to SortOrder.ASC,
                                Produtos.destaque to SortOrder.DESC,
                                Produtos.nome to SortOrder.ASC
                            )
                            .toList()
                        val variacoesMap = loadVariacoesByProduto(rows.map { it[Produtos.id].value })
                        rows.map { row ->
                            val prodId = row[Produtos.id].value
                            ProdutoDTO(
                                id = prodId.toString(),
                                categoriaId = row[Produtos.categoriaId]?.toString(),
                                categoriaNome = row.getOrNull(Categorias.nome),
                                nome = row[Produtos.nome],
                                descricao = row[Produtos.descricao],
                                preco = row[Produtos.precoBase].toDouble(),
                                precoPromocional = row[Produtos.precoPromocional]?.toDouble(),
                                imagemUrl = row[Produtos.imagemUrl],
                                tempoPreparoEstimado = row[Produtos.tempoPreparoEstimado],
                                disponivel = row[Produtos.disponivel],
                                destaque = row[Produtos.destaque],
                                variacoes = variacoesMap[prodId].orEmpty()
                            )
                        }
                    }
                    call.respond(ApiResponse(success = true, data = produtos))
                } catch (e: Exception) {
                    call.application.log.error("Error listing products", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<List<ProdutoDTO>>(success = false, error = "Erro ao listar produtos")
                    )
                }
            }

            // GET products by category
            get("/categoria/{categoriaId}") {
                val principal = call.requireRoles() ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val categoriaUuid = call.parameters["categoriaId"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@get call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<List<ProdutoDTO>>(success = false, error = "categoriaId inválido")
                    )

                try {
                    val produtos = dbQuery {
                        val rows = Produtos.join(Categorias, JoinType.LEFT, Produtos.categoriaId, Categorias.id)
                            .selectAll()
                            .where {
                                (Produtos.lojaId eq lojaUuid) and
                                    (Produtos.categoriaId eq categoriaUuid) and
                                    (Produtos.ativo eq true)
                            }
                            .orderBy(
                                Categorias.ordemExibicao to SortOrder.ASC,
                                Produtos.destaque to SortOrder.DESC,
                                Produtos.nome to SortOrder.ASC
                            )
                            .toList()
                        val variacoesMap = loadVariacoesByProduto(rows.map { it[Produtos.id].value })
                        rows.map { row ->
                            val prodId = row[Produtos.id].value
                            ProdutoDTO(
                                id = prodId.toString(),
                                categoriaId = row[Produtos.categoriaId]?.toString(),
                                categoriaNome = row.getOrNull(Categorias.nome),
                                nome = row[Produtos.nome],
                                descricao = row[Produtos.descricao],
                                preco = row[Produtos.precoBase].toDouble(),
                                precoPromocional = row[Produtos.precoPromocional]?.toDouble(),
                                imagemUrl = row[Produtos.imagemUrl],
                                tempoPreparoEstimado = row[Produtos.tempoPreparoEstimado],
                                disponivel = row[Produtos.disponivel],
                                destaque = row[Produtos.destaque],
                                variacoes = variacoesMap[prodId].orEmpty()
                            )
                        }
                    }
                    call.respond(ApiResponse(success = true, data = produtos))
                } catch (e: Exception) {
                    call.application.log.error("Error listing products by category", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<List<ProdutoDTO>>(success = false, error = "Erro ao listar produtos")
                    )
                }
            }

            // POST /api/produtos/upload-imagem (admin/gerente only — Supabase Storage)
            post("/upload-imagem") {
                val principal = call.requireRoles("admin", "gerente") ?: return@post
                val lojaId = principal.getLojaId()

                try {
                    val request = call.receive<UploadProductImageRequest>()
                    val rawBase64 = request.imageBase64
                        .substringAfter("base64,", request.imageBase64)
                        .trim()

                    val bytes = try {
                        Base64.getDecoder().decode(rawBase64)
                    } catch (_: Exception) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = "Imagem Base64 inválida")
                        )
                        return@post
                    }

                    val uploadResult = SupabaseStorageService.uploadProductImage(
                        lojaId = lojaId,
                        bytes = bytes,
                        contentType = request.contentType
                    )

                    val publicUrl = uploadResult.getOrElse { err ->
                        val status = if (err is IllegalArgumentException) {
                            HttpStatusCode.BadRequest
                        } else {
                            HttpStatusCode.BadGateway
                        }
                        call.respond(
                            status,
                            ApiResponse<Map<String, String>>(success = false, error = err.message ?: "Erro ao enviar imagem")
                        )
                        return@post
                    }

                    if (!request.previousImageUrl.isNullOrBlank() && request.previousImageUrl != publicUrl) {
                        SupabaseStorageService.deleteManagedImage(lojaId, request.previousImageUrl)
                    }

                    call.respond(
                        HttpStatusCode.OK,
                        ApiResponse(
                            success = true,
                            data = mapOf(
                                "url" to publicUrl,
                                "sizeBytes" to bytes.size.toString()
                            ),
                            message = "Imagem enviada com sucesso"
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error uploading product image", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao enviar imagem do produto")
                    )
                }
            }

            // POST create product (admin/gerente only)
            post {
                val principal = call.requireRoles("admin", "gerente") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val request = call.receive<CreateProdutoRequest>()
                    val categoriaUuid = request.categoriaId?.takeIf { it.isNotBlank() }?.let {
                        runCatching { UUID.fromString(it) }.getOrNull()
                            ?: return@post call.respond(
                                HttpStatusCode.BadRequest,
                                ApiResponse<Map<String, String>>(success = false, error = "categoriaId inválido")
                            )
                    }

                    val produtoId = UUID.randomUUID()

                    dbQuery {
                        Produtos.insert {
                            it[id] = produtoId
                            it[lojaId] = lojaUuid
                            it[categoriaId] = categoriaUuid
                            it[nome] = request.nome.trim()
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
                        ApiResponse(
                            success = true,
                            message = "Produto criado",
                            data = mapOf("id" to produtoId.toString())
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error creating product", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao criar produto")
                    )
                }
            }

            // PUT update product (admin/gerente only)
            put("/{id}") {
                val principal = call.requireRoles("admin", "gerente") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val produtoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "ID inválido")
                    )

                try {
                    val request = call.receive<UpdateProdutoRequest>()
                    val categoriaUuid = request.categoriaId?.takeIf { it.isNotBlank() }?.let {
                        runCatching { UUID.fromString(it) }.getOrNull()
                            ?: return@put call.respond(
                                HttpStatusCode.BadRequest,
                                ApiResponse<Map<String, String>>(success = false, error = "categoriaId inválido")
                            )
                    }

                    val previousImageUrl = dbQuery {
                        Produtos.selectAll()
                            .where { (Produtos.id eq produtoUuid) and (Produtos.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?.get(Produtos.imagemUrl)
                    }

                    val updated = dbQuery {
                        Produtos.update({ (Produtos.id eq produtoUuid) and (Produtos.lojaId eq lojaUuid) }) {
                            it[categoriaId] = categoriaUuid
                            it[nome] = request.nome.trim()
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
                        if (!previousImageUrl.isNullOrBlank() && previousImageUrl != request.imagemUrl) {
                            SupabaseStorageService.deleteManagedImage(lojaUuid.toString(), previousImageUrl)
                        }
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
                    call.application.log.error("Error updating product", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao atualizar produto")
                    )
                }
            }

            // DELETE product (soft-delete to preserve historical itens_pedido references)
            delete("/{id}") {
                val principal = call.requireRoles("admin", "gerente") ?: return@delete
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val produtoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@delete call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "ID inválido")
                    )

                try {
                    val updated = dbQuery {
                        Produtos.update({ (Produtos.id eq produtoUuid) and (Produtos.lojaId eq lojaUuid) }) {
                            it[ativo] = false
                            it[disponivel] = false
                        }
                    }

                    if (updated > 0) {
                        call.respond(
                            ApiResponse<Map<String, String>>(
                                success = true,
                                message = "Produto desativado"
                            )
                        )
                    } else {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ApiResponse<Map<String, String>>(success = false, error = "Produto não encontrado")
                        )
                    }
                } catch (e: Exception) {
                    call.application.log.error("Error deleting product", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao excluir produto")
                    )
                }
            }
        }

        route("/api/categorias") {

            // GET all categories (any authenticated role, scoped to loja)
            get {
                val principal = call.requireRoles() ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val categorias = dbQuery {
                        Categorias.selectAll()
                            .where { (Categorias.lojaId eq lojaUuid) and (Categorias.ativa eq true) }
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
                    call.respond(ApiResponse(success = true, data = categorias))
                } catch (e: Exception) {
                    call.application.log.error("Error listing categories", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<List<CategoriaDTO>>(success = false, error = "Erro ao listar categorias")
                    )
                }
            }

            // POST create category (admin/gerente only)
            post {
                val principal = call.requireRoles("admin", "gerente") ?: return@post
                val lojaUuid = UUID.fromString(principal.getLojaId())

                try {
                    val request = call.receive<CreateCategoriaRequest>()
                    val categoriaId = UUID.randomUUID()

                    dbQuery {
                        Categorias.insert {
                            it[id] = categoriaId
                            it[lojaId] = lojaUuid
                            it[nome] = request.nome.trim()
                            it[descricao] = request.descricao
                            it[ordemExibicao] = request.ordemExibicao
                            it[imagemUrl] = request.imagemUrl
                            it[ativa] = true
                        }
                    }

                    call.respond(
                        HttpStatusCode.Created,
                        ApiResponse(
                            success = true,
                            message = "Categoria criada",
                            data = mapOf("id" to categoriaId.toString())
                        )
                    )
                } catch (e: Exception) {
                    call.application.log.error("Error creating category", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao criar categoria")
                    )
                }
            }

            // PUT update category (admin/gerente only)
            put("/{id}") {
                val principal = call.requireRoles("admin", "gerente") ?: return@put
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val categoriaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@put call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "ID inválido")
                    )

                try {
                    val request = call.receive<UpdateCategoriaRequest>()

                    val updated = dbQuery {
                        Categorias.update({ (Categorias.id eq categoriaUuid) and (Categorias.lojaId eq lojaUuid) }) {
                            it[nome] = request.nome.trim()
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
                    call.application.log.error("Error updating category", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao atualizar categoria")
                    )
                }
            }

            // DELETE category (admin/gerente only)
            delete("/{id}") {
                val principal = call.requireRoles("admin", "gerente") ?: return@delete
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val categoriaUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@delete call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "ID inválido")
                    )

                try {
                    val deleted = dbQuery {
                        Categorias.deleteWhere { (Categorias.id eq categoriaUuid) and (Categorias.lojaId eq lojaUuid) }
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
                    call.application.log.error("Error deleting category", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao excluir categoria")
                    )
                }
            }
        }
    }
}
