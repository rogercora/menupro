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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

val UK_14_ALLERGENS: List<String> = listOf(
    "celery", "gluten", "crustaceans", "eggs", "fish", "lupin", "milk",
    "molluscs", "mustard", "nuts", "peanuts", "sesame", "soya", "sulphites"
)
private val UK_14_ALLERGENS_SET = UK_14_ALLERGENS.toSet()

val DIETARY_TAGS: List<String> = listOf("vegetarian", "vegan", "gluten_free", "halal")
private val DIETARY_TAGS_SET = DIETARY_TAGS.toSet()

private val listJson = Json { ignoreUnknownKeys = true }

fun normalizeAllergens(raw: List<String>?): List<String> {
    if (raw.isNullOrEmpty()) return emptyList()
    return raw.map { it.trim().lowercase() }
        .filter { it in UK_14_ALLERGENS_SET }
        .distinct()
}

fun normalizeDietaryTags(raw: List<String>?): List<String> {
    if (raw.isNullOrEmpty()) return emptyList()
    return raw.map { it.trim().lowercase() }
        .filter { it in DIETARY_TAGS_SET }
        .distinct()
}

fun normalizeRemovableIngredients(raw: List<String>?): List<String> {
    if (raw.isNullOrEmpty()) return emptyList()
    val seen = mutableSetOf<String>()
    val result = mutableListOf<String>()
    for (entry in raw) {
        val clean = entry.trim().take(40)
        if (clean.isNotEmpty() && seen.add(clean.lowercase())) {
            result.add(clean)
            if (result.size >= 20) break
        }
    }
    return result
}

fun normalizePromoPrice(basePrice: Double, promoPrice: Double?): Double? {
    if (promoPrice == null || promoPrice <= 0.0 || promoPrice >= basePrice) return null
    return BigDecimal.valueOf(promoPrice).setScale(2, RoundingMode.HALF_UP).toDouble()
}

fun normalizeCalories(raw: Int?): Int? = raw?.takeIf { it > 0 }?.coerceAtMost(9999)

private fun encodeStringListJson(list: List<String>): String = listJson.encodeToString(list)

private fun decodeStringListJson(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { listJson.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
}

internal val ALLOWED_TILL_TILE_COLORS: Set<String> = setOf(
    "#C62828", "#D84315", "#EF6C00", "#F9A825",
    "#2E7D32", "#00838F", "#0277BD", "#546E7A"
)

internal fun normalizeBarcode(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    if (trimmed.length > 64) {
        throw IllegalArgumentException("Código de barras deve ter no máximo 64 caracteres")
    }
    if (trimmed.any { it.code < 32 }) {
        throw IllegalArgumentException("Código de barras contém caracteres inválidos")
    }
    return trimmed
}

internal fun normalizeTillColor(raw: String?): String? {
    val trimmed = raw?.trim()?.uppercase().orEmpty()
    if (trimmed.isEmpty()) return null
    if (trimmed !in ALLOWED_TILL_TILE_COLORS) {
        throw IllegalArgumentException("Cor de botão inválida")
    }
    return trimmed
}

@Serializable
data class CreateProdutoRequest(
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val precoPromocional: Double? = null,
    val categoriaId: String? = null,
    val imagemUrl: String? = null,
    val tempoPreparoEstimado: Int? = null,
    val destaque: Boolean = false,
    val codigoBarras: String? = null,
    val atalhoCaixa: Boolean = false,
    val corBotaoCaixa: String? = null,
    val ordemCaixa: Int = 0,
    val enviarCozinha: Boolean = true,
    val ingredientes: String? = null,
    val ingredientesRemoviveis: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val calorias: Int? = null
)

@Serializable
data class UpdateProdutoRequest(
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val precoPromocional: Double? = null,
    val categoriaId: String? = null,
    val imagemUrl: String? = null,
    val tempoPreparoEstimado: Int? = null,
    val disponivel: Boolean = true,
    val ativo: Boolean = true,
    val destaque: Boolean = false,
    val codigoBarras: String? = null,
    val atalhoCaixa: Boolean = false,
    val corBotaoCaixa: String? = null,
    val ordemCaixa: Int = 0,
    val enviarCozinha: Boolean = true,
    val ingredientes: String? = null,
    val ingredientesRemoviveis: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val calorias: Int? = null
)

@Serializable
data class PatchProdutoCaixaAtalhoRequest(
    val atalhoCaixa: Boolean? = null,
    val corBotaoCaixa: String? = null,
    val ordemCaixa: Int? = null,
    val enviarCozinha: Boolean? = null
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
                                codigoBarras = row[Produtos.codigoBarras],
                                atalhoCaixa = row[Produtos.atalhoCaixa],
                                corBotaoCaixa = row[Produtos.corBotaoCaixa],
                                ordemCaixa = row[Produtos.ordemCaixa],
                                enviarCozinha = row[Produtos.enviarCozinha],
                                ingredientes = row[Produtos.ingredientes],
                                ingredientesRemoviveis = decodeStringListJson(row[Produtos.ingredientesRemoviveis]),
                                alergenos = decodeStringListJson(row[Produtos.alergenos]),
                                tagsDieta = decodeStringListJson(row[Produtos.tagsDieta]),
                                calorias = row[Produtos.calorias],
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

            // GET product by exact barcode (any authenticated role, scoped to loja)
            get("/codigo-barras/{codigo}") {
                val principal = call.requireRoles() ?: return@get
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val barcode = try {
                    normalizeBarcode(call.parameters["codigo"])
                } catch (e: IllegalArgumentException) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<ProdutoDTO>(success = false, error = e.message ?: "Código de barras inválido")
                    )
                    return@get
                } ?: return@get call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<ProdutoDTO>(success = false, error = "Código de barras obrigatório")
                )

                try {
                    val produto = dbQuery {
                        val row = Produtos.join(Categorias, JoinType.LEFT, Produtos.categoriaId, Categorias.id)
                            .selectAll()
                            .where {
                                (Produtos.lojaId eq lojaUuid) and
                                    (Produtos.codigoBarras eq barcode) and
                                    (Produtos.ativo eq true)
                            }
                            .singleOrNull() ?: return@dbQuery null
                        val prodId = row[Produtos.id].value
                        val variacoesMap = loadVariacoesByProduto(listOf(prodId))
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
                            codigoBarras = row[Produtos.codigoBarras],
                            atalhoCaixa = row[Produtos.atalhoCaixa],
                            corBotaoCaixa = row[Produtos.corBotaoCaixa],
                            ordemCaixa = row[Produtos.ordemCaixa],
                            enviarCozinha = row[Produtos.enviarCozinha],
                            ingredientes = row[Produtos.ingredientes],
                            ingredientesRemoviveis = decodeStringListJson(row[Produtos.ingredientesRemoviveis]),
                            alergenos = decodeStringListJson(row[Produtos.alergenos]),
                            tagsDieta = decodeStringListJson(row[Produtos.tagsDieta]),
                            calorias = row[Produtos.calorias],
                            variacoes = variacoesMap[prodId].orEmpty()
                        )
                    }
                    if (produto != null) {
                        call.respond(ApiResponse(success = true, data = produto))
                    } else {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ApiResponse<ProdutoDTO>(success = false, error = "Produto não encontrado para este código de barras")
                        )
                    }
                } catch (e: Exception) {
                    call.application.log.error("Error finding product by barcode", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<ProdutoDTO>(success = false, error = "Erro ao buscar produto por código de barras")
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
                                codigoBarras = row[Produtos.codigoBarras],
                                atalhoCaixa = row[Produtos.atalhoCaixa],
                                corBotaoCaixa = row[Produtos.corBotaoCaixa],
                                ordemCaixa = row[Produtos.ordemCaixa],
                                enviarCozinha = row[Produtos.enviarCozinha],
                                ingredientes = row[Produtos.ingredientes],
                                ingredientesRemoviveis = decodeStringListJson(row[Produtos.ingredientesRemoviveis]),
                                alergenos = decodeStringListJson(row[Produtos.alergenos]),
                                tagsDieta = decodeStringListJson(row[Produtos.tagsDieta]),
                                calorias = row[Produtos.calorias],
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
                    val normalizedBarcode = try {
                        normalizeBarcode(request.codigoBarras)
                    } catch (e: IllegalArgumentException) {
                        return@post call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = e.message ?: "Código de barras inválido")
                        )
                    }
                    val normalizedColor = try {
                        normalizeTillColor(request.corBotaoCaixa)
                    } catch (e: IllegalArgumentException) {
                        return@post call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = e.message ?: "Cor de botão inválida")
                        )
                    }

                    if (normalizedBarcode != null) {
                        val duplicateExists = dbQuery {
                            Produtos.selectAll()
                                .where {
                                    (Produtos.lojaId eq lojaUuid) and
                                        (Produtos.codigoBarras eq normalizedBarcode) and
                                        (Produtos.ativo eq true)
                                }
                                .limit(1)
                                .any()
                        }
                        if (duplicateExists) {
                            return@post call.respond(
                                HttpStatusCode.Conflict,
                                ApiResponse<Map<String, String>>(
                                    success = false,
                                    error = "Já existe um produto ativo com este código de barras"
                                )
                            )
                        }
                    }

                    val produtoId = UUID.randomUUID()
                    val cleanPromo = normalizePromoPrice(request.preco, request.precoPromocional)
                    val cleanIngredientes = request.ingredientes?.trim()?.takeIf { it.isNotBlank() }?.take(1000)
                    val cleanRemoviveis = normalizeRemovableIngredients(request.ingredientesRemoviveis)
                    val cleanAlergenos = normalizeAllergens(request.alergenos)
                    val cleanTagsDieta = normalizeDietaryTags(request.tagsDieta)
                    val cleanCalorias = normalizeCalories(request.calorias)

                    dbQuery {
                        Produtos.insert {
                            it[id] = produtoId
                            it[lojaId] = lojaUuid
                            it[categoriaId] = categoriaUuid
                            it[nome] = request.nome.trim()
                            it[descricao] = request.descricao
                            it[precoBase] = request.preco.toBigDecimal()
                            it[precoPromocional] = cleanPromo?.let { p -> BigDecimal.valueOf(p) }
                            it[imagemUrl] = request.imagemUrl
                            it[tempoPreparoEstimado] = request.tempoPreparoEstimado
                            it[disponivel] = true
                            it[ativo] = true
                            it[destaque] = request.destaque
                            it[codigoBarras] = normalizedBarcode
                            it[atalhoCaixa] = request.atalhoCaixa
                            it[corBotaoCaixa] = normalizedColor
                            it[ordemCaixa] = request.ordemCaixa
                            it[enviarCozinha] = request.enviarCozinha
                            it[ingredientes] = cleanIngredientes
                            it[ingredientesRemoviveis] = encodeStringListJson(cleanRemoviveis)
                            it[alergenos] = encodeStringListJson(cleanAlergenos)
                            it[tagsDieta] = encodeStringListJson(cleanTagsDieta)
                            it[calorias] = cleanCalorias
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
                    val normalizedBarcode = try {
                        normalizeBarcode(request.codigoBarras)
                    } catch (e: IllegalArgumentException) {
                        return@put call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = e.message ?: "Código de barras inválido")
                        )
                    }
                    val normalizedColor = try {
                        normalizeTillColor(request.corBotaoCaixa)
                    } catch (e: IllegalArgumentException) {
                        return@put call.respond(
                            HttpStatusCode.BadRequest,
                            ApiResponse<Map<String, String>>(success = false, error = e.message ?: "Cor de botão inválida")
                        )
                    }

                    if (normalizedBarcode != null && request.ativo) {
                        val duplicateExists = dbQuery {
                            Produtos.selectAll()
                                .where {
                                    (Produtos.lojaId eq lojaUuid) and
                                        (Produtos.codigoBarras eq normalizedBarcode) and
                                        (Produtos.ativo eq true) and
                                        (Produtos.id neq produtoUuid)
                                }
                                .limit(1)
                                .any()
                        }
                        if (duplicateExists) {
                            return@put call.respond(
                                HttpStatusCode.Conflict,
                                ApiResponse<Map<String, String>>(
                                    success = false,
                                    error = "Já existe um produto ativo com este código de barras"
                                )
                            )
                        }
                    }

                    val previousImageUrl = dbQuery {
                        Produtos.selectAll()
                            .where { (Produtos.id eq produtoUuid) and (Produtos.lojaId eq lojaUuid) }
                            .singleOrNull()
                            ?.get(Produtos.imagemUrl)
                    }

                    val cleanPromo = normalizePromoPrice(request.preco, request.precoPromocional)
                    val cleanIngredientes = request.ingredientes?.trim()?.takeIf { it.isNotBlank() }?.take(1000)
                    val cleanRemoviveis = normalizeRemovableIngredients(request.ingredientesRemoviveis)
                    val cleanAlergenos = normalizeAllergens(request.alergenos)
                    val cleanTagsDieta = normalizeDietaryTags(request.tagsDieta)
                    val cleanCalorias = normalizeCalories(request.calorias)

                    val updated = dbQuery {
                        Produtos.update({ (Produtos.id eq produtoUuid) and (Produtos.lojaId eq lojaUuid) }) {
                            it[categoriaId] = categoriaUuid
                            it[nome] = request.nome.trim()
                            it[descricao] = request.descricao
                            it[precoBase] = request.preco.toBigDecimal()
                            it[precoPromocional] = cleanPromo?.let { p -> BigDecimal.valueOf(p) }
                            it[imagemUrl] = request.imagemUrl
                            it[tempoPreparoEstimado] = request.tempoPreparoEstimado
                            it[disponivel] = request.disponivel
                            it[ativo] = request.ativo
                            it[destaque] = request.destaque
                            it[codigoBarras] = normalizedBarcode
                            it[atalhoCaixa] = request.atalhoCaixa
                            it[corBotaoCaixa] = normalizedColor
                            it[ordemCaixa] = request.ordemCaixa
                            it[enviarCozinha] = request.enviarCozinha
                            it[ingredientes] = cleanIngredientes
                            it[ingredientesRemoviveis] = encodeStringListJson(cleanRemoviveis)
                            it[alergenos] = encodeStringListJson(cleanAlergenos)
                            it[tagsDieta] = encodeStringListJson(cleanTagsDieta)
                            it[calorias] = cleanCalorias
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

            // PATCH quick till shortcut settings (admin/gerente only)
            patch("/{id}/caixa-atalho") {
                val principal = call.requireRoles("admin", "gerente") ?: return@patch
                val lojaUuid = UUID.fromString(principal.getLojaId())
                val produtoUuid = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@patch call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<Map<String, String>>(success = false, error = "ID inválido")
                    )

                try {
                    val request = call.receive<PatchProdutoCaixaAtalhoRequest>()
                    val normalizedColor = if (request.corBotaoCaixa != null) {
                        try {
                            normalizeTillColor(request.corBotaoCaixa)
                        } catch (e: IllegalArgumentException) {
                            return@patch call.respond(
                                HttpStatusCode.BadRequest,
                                ApiResponse<Map<String, String>>(success = false, error = e.message ?: "Cor de botão inválida")
                            )
                        }
                    } else null

                    val updated = dbQuery {
                        Produtos.update({ (Produtos.id eq produtoUuid) and (Produtos.lojaId eq lojaUuid) }) { stmt ->
                            request.atalhoCaixa?.let { stmt[atalhoCaixa] = it }
                            if (request.corBotaoCaixa != null) {
                                stmt[corBotaoCaixa] = normalizedColor
                            }
                            request.ordemCaixa?.let { stmt[ordemCaixa] = it }
                            request.enviarCozinha?.let { stmt[enviarCozinha] = it }
                        }
                    }

                    if (updated > 0) {
                        call.respond(
                            ApiResponse<Map<String, String>>(
                                success = true,
                                message = "Atalho do caixa atualizado"
                            )
                        )
                    } else {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ApiResponse<Map<String, String>>(success = false, error = "Produto não encontrado")
                        )
                    }
                } catch (e: Exception) {
                    call.application.log.error("Error updating quick till shortcut", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ApiResponse<Map<String, String>>(success = false, error = "Erro ao atualizar atalho do caixa")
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
