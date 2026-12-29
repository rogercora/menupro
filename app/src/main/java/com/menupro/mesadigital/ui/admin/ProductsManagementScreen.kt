package com.menupro.mesadigital.ui.admin

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.VariacaoApi
import com.menupro.mesadigital.ui.i18n.DIETARY_TAG_OPTIONS
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.UK_14_ALLERGENS
import com.menupro.mesadigital.ui.i18n.currencySymbol
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.util.ImageCompressor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import androidx.compose.material.icons.automirrored.filled.ArrowBack

val TILL_TILE_PALETTE = listOf(
    "#C62828", "#D84315", "#EF6C00", "#F9A825",
    "#2E7D32", "#00838F", "#0277BD", "#546E7A"
)

private fun parseTileColor(hex: String?, fallback: Color = Color(0xFFFF6B35)): Color {
    if (hex.isNullOrBlank()) return fallback
    return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
}

data class ProductDto(
    val id: String = "",
    val nome: String = "",
    val descricao: String = "",
    val preco: Double = 0.0,
    val precoPromocional: Double? = null,
    val categoriaId: String = "",
    val categoriaNome: String = "",
    val imagemUrl: String = "",
    val tempoPreparo: Int = 15,
    val disponivel: Boolean = true,
    val ativo: Boolean = true,
    val destaque: Boolean = false,
    val codigoBarras: String = "",
    val atalhoCaixa: Boolean = false,
    val corBotaoCaixa: String? = null,
    val ordemCaixa: Int = 0,
    val enviarCozinha: Boolean = true,
    val ingredientes: String = "",
    val ingredientesRemoviveis: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val calorias: Int? = null,
    val variacoesCount: Int = 0
)

data class CategoryDto(
    val id: String = "",
    val nome: String = ""
)

data class ProductsUiState(
    val products: List<ProductDto> = emptyList(),
    val categories: List<CategoryDto> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val showAddDialog: Boolean = false,
    val showEditDialog: Boolean = false,
    val selectedProduct: ProductDto? = null,
    val showVariationsDialog: Boolean = false,
    val variationsProduct: ProductDto? = null,
    val variations: List<VariacaoApi> = emptyList(),
    val isLoadingVariations: Boolean = false,
    val isUploadingImage: Boolean = false,
    val uploadError: String? = null
)

@HiltViewModel
class ProductsViewModel @Inject constructor(
    private val apiClient: ApiClient
) : ViewModel() {
    
    private val _uiState = MutableStateFlow(ProductsUiState())
    val uiState: StateFlow<ProductsUiState> = _uiState.asStateFlow()
    
    init {
        loadData()
    }
    
    fun loadData() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val productsResponse = apiClient.getProducts()
                val categoriesResponse = apiClient.getCategories()
                
                val products = if (productsResponse.success) {
                    productsResponse.data?.map { p ->
                        ProductDto(
                            id = p.id,
                            nome = p.nome,
                            descricao = p.descricao ?: "",
                            preco = p.preco,
                            precoPromocional = p.precoPromocional,
                            categoriaId = p.categoriaId ?: "",
                            categoriaNome = p.categoriaNome ?: "",
                            imagemUrl = p.imagemUrl ?: "",
                            tempoPreparo = p.tempoPreparoEstimado ?: 15,
                            disponivel = p.disponivel,
                            ativo = true,
                            destaque = p.destaque,
                            codigoBarras = p.codigoBarras ?: "",
                            atalhoCaixa = p.atalhoCaixa,
                            corBotaoCaixa = p.corBotaoCaixa,
                            ordemCaixa = p.ordemCaixa,
                            enviarCozinha = p.enviarCozinha,
                            ingredientes = p.ingredientes.orEmpty(),
                            ingredientesRemoviveis = p.ingredientesRemoviveis,
                            alergenos = p.alergenos,
                            tagsDieta = p.tagsDieta,
                            calorias = p.calorias,
                            variacoesCount = p.variacoes.size
                        )
                    } ?: emptyList()
                } else emptyList()
                
                val categories = if (categoriesResponse.success) {
                    categoriesResponse.data?.map { c ->
                        CategoryDto(id = c.id, nome = c.nome)
                    } ?: emptyList()
                } else emptyList()
                
                _uiState.value = _uiState.value.copy(
                    products = products,
                    categories = categories,
                    isLoading = false,
                    error = if (!productsResponse.success) (productsResponse.error ?: productsResponse.message) else null
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    error = e.message,
                    isLoading = false
                )
            }
        }
    }
    
    fun showAddDialog() {
        _uiState.value = _uiState.value.copy(showAddDialog = true)
    }
    
    fun hideAddDialog() {
        _uiState.value = _uiState.value.copy(showAddDialog = false, uploadError = null)
    }
    
    fun showEditDialog(product: ProductDto) {
        _uiState.value = _uiState.value.copy(showEditDialog = true, selectedProduct = product, uploadError = null)
    }
    
    fun hideEditDialog() {
        _uiState.value = _uiState.value.copy(showEditDialog = false, selectedProduct = null, uploadError = null)
    }
    
    fun createProduct(
        nome: String, descricao: String, preco: Double, categoriaId: String,
        imagemUrl: String, tempoPreparo: Int, destaque: Boolean,
        codigoBarras: String, atalhoCaixa: Boolean, corBotaoCaixa: String?,
        ordemCaixa: Int, enviarCozinha: Boolean,
        precoPromocional: Double? = null,
        ingredientes: String = "",
        ingredientesRemoviveis: List<String> = emptyList(),
        alergenos: List<String> = emptyList(),
        tagsDieta: List<String> = emptyList(),
        calorias: Int? = null
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.createProduct(
                    nome = nome,
                    descricao = descricao,
                    preco = preco,
                    categoriaId = categoriaId,
                    imagemUrl = imagemUrl,
                    tempoPreparo = tempoPreparo,
                    destaque = destaque,
                    codigoBarras = codigoBarras,
                    atalhoCaixa = atalhoCaixa,
                    corBotaoCaixa = corBotaoCaixa,
                    ordemCaixa = ordemCaixa,
                    enviarCozinha = enviarCozinha,
                    precoPromocional = precoPromocional,
                    ingredientes = ingredientes,
                    ingredientesRemoviveis = ingredientesRemoviveis,
                    alergenos = alergenos,
                    tagsDieta = tagsDieta,
                    calorias = calorias
                )
                if (response.success) {
                    hideAddDialog()
                    loadData()
                } else {
                    _uiState.value = _uiState.value.copy(error = response.error ?: response.message, isLoading = false)
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e.message, isLoading = false)
            }
        }
    }
    
    fun updateProduct(
        id: String, nome: String, descricao: String, preco: Double, categoriaId: String,
        imagemUrl: String, tempoPreparo: Int, disponivel: Boolean, ativo: Boolean, destaque: Boolean,
        codigoBarras: String, atalhoCaixa: Boolean, corBotaoCaixa: String?,
        ordemCaixa: Int, enviarCozinha: Boolean,
        precoPromocional: Double? = null,
        ingredientes: String = "",
        ingredientesRemoviveis: List<String> = emptyList(),
        alergenos: List<String> = emptyList(),
        tagsDieta: List<String> = emptyList(),
        calorias: Int? = null
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.updateProduct(
                    id = id,
                    nome = nome,
                    descricao = descricao,
                    preco = preco,
                    categoriaId = categoriaId,
                    imagemUrl = imagemUrl,
                    tempoPreparo = tempoPreparo,
                    disponivel = disponivel,
                    ativo = ativo,
                    destaque = destaque,
                    codigoBarras = codigoBarras,
                    atalhoCaixa = atalhoCaixa,
                    corBotaoCaixa = corBotaoCaixa,
                    ordemCaixa = ordemCaixa,
                    enviarCozinha = enviarCozinha,
                    precoPromocional = precoPromocional,
                    ingredientes = ingredientes,
                    ingredientesRemoviveis = ingredientesRemoviveis,
                    alergenos = alergenos,
                    tagsDieta = tagsDieta,
                    calorias = calorias
                )
                if (response.success) {
                    hideEditDialog()
                    loadData()
                } else {
                    _uiState.value = _uiState.value.copy(error = response.error ?: response.message, isLoading = false)
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e.message, isLoading = false)
            }
        }
    }
    
    fun deleteProduct(id: String) {
        viewModelScope.launch {
            try {
                val response = apiClient.deleteProduct(id)
                if (response.success) {
                    loadData()
                } else {
                    _uiState.value = _uiState.value.copy(error = response.message)
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e.message)
            }
        }
    }
    
    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null, uploadError = null)
    }

    fun uploadProductImageFromUri(
        context: Context,
        uri: Uri,
        previousUrl: String?,
        onSuccess: (url: String, sizeKb: Int) -> Unit
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isUploadingImage = true, uploadError = null)
            val compressed = withContext(Dispatchers.IO) {
                runCatching { ImageCompressor.compressUri(context, uri) }.getOrNull()
            }
            if (compressed == null) {
                _uiState.value = _uiState.value.copy(
                    isUploadingImage = false,
                    uploadError = "Não foi possível ler ou comprimir a imagem selecionada."
                )
                return@launch
            }
            performImageUpload(compressed.bytes, compressed.contentType, previousUrl, onSuccess)
        }
    }

    fun uploadProductImageFromBitmap(
        bitmap: Bitmap,
        previousUrl: String?,
        onSuccess: (url: String, sizeKb: Int) -> Unit
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isUploadingImage = true, uploadError = null)
            val compressed = withContext(Dispatchers.IO) {
                runCatching { ImageCompressor.compressBitmap(bitmap) }.getOrNull()
            }
            if (compressed == null) {
                _uiState.value = _uiState.value.copy(
                    isUploadingImage = false,
                    uploadError = "Não foi possível comprimir a foto capturada."
                )
                return@launch
            }
            performImageUpload(compressed.bytes, compressed.contentType, previousUrl, onSuccess)
        }
    }

    private suspend fun performImageUpload(
        bytes: ByteArray,
        contentType: String,
        previousUrl: String?,
        onSuccess: (url: String, sizeKb: Int) -> Unit
    ) {
        val resp = apiClient.uploadProductImage(bytes, contentType, previousUrl)
        val uploadedUrl = resp.data?.get("url")
        if (resp.success && !uploadedUrl.isNullOrBlank()) {
            val sizeKb = (bytes.size / 1024).coerceAtLeast(1)
            _uiState.value = _uiState.value.copy(isUploadingImage = false, uploadError = null)
            onSuccess(uploadedUrl, sizeKb)
        } else {
            _uiState.value = _uiState.value.copy(
                isUploadingImage = false,
                uploadError = resp.error ?: "Erro ao enviar imagem."
            )
        }
    }

    fun openVariationsDialog(product: ProductDto) {
        _uiState.value = _uiState.value.copy(
            showVariationsDialog = true,
            variationsProduct = product,
            variations = emptyList()
        )
        loadVariations(product.id)
    }

    fun closeVariationsDialog() {
        _uiState.value = _uiState.value.copy(
            showVariationsDialog = false,
            variationsProduct = null,
            variations = emptyList()
        )
    }

    private fun loadVariations(productId: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingVariations = true)
            val resp = apiClient.getProductVariations(productId)
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    variations = resp.data,
                    isLoadingVariations = false,
                    products = _uiState.value.products.map { p ->
                        if (p.id == productId) p.copy(variacoesCount = resp.data.size) else p
                    }
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoadingVariations = false,
                    error = resp.error ?: "Erro ao carregar variações"
                )
            }
        }
    }

    fun createVariation(nome: String, tipo: String, obrigatorio: Boolean) {
        val productId = _uiState.value.variationsProduct?.id ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingVariations = true)
            val resp = apiClient.createVariation(productId, nome, tipo, obrigatorio)
            if (resp.success) {
                loadVariations(productId)
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoadingVariations = false,
                    error = resp.error ?: "Erro ao criar variação"
                )
            }
        }
    }

    fun deleteVariation(variationId: String) {
        val productId = _uiState.value.variationsProduct?.id ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingVariations = true)
            val resp = apiClient.deleteVariation(variationId)
            if (resp.success) {
                loadVariations(productId)
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoadingVariations = false,
                    error = resp.error ?: "Erro ao excluir variação"
                )
            }
        }
    }

    fun createVariationOption(variationId: String, nome: String, precoAdicional: Double) {
        val productId = _uiState.value.variationsProduct?.id ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingVariations = true)
            val resp = apiClient.createVariationOption(variationId, nome, precoAdicional)
            if (resp.success) {
                loadVariations(productId)
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoadingVariations = false,
                    error = resp.error ?: "Erro ao criar opção"
                )
            }
        }
    }

    fun deleteVariationOption(optionId: String) {
        val productId = _uiState.value.variationsProduct?.id ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingVariations = true)
            val resp = apiClient.deleteVariationOption(optionId)
            if (resp.success) {
                loadVariations(productId)
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoadingVariations = false,
                    error = resp.error ?: "Erro ao excluir opção"
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductsManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: ProductsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("Gerenciar Produtos", "Manage Products")) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadData() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.showAddDialog() },
                containerColor = Color(0xFFFF6B35)
            ) {
                Icon(Icons.Default.Add, contentDescription = t("Adicionar", "Add"), tint = Color.White)
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF1A1A1A), Color(0xFF121212))
                    )
                )
                .padding(padding)
        ) {
            if (uiState.isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color(0xFFFF6B35)
                )
            } else if (uiState.products.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Default.Restaurant,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = Color.White.copy(alpha = 0.5f)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(t("Nenhum produto cadastrado", "No products yet"), color = Color.White.copy(alpha = 0.7f))
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(uiState.products) { product ->
                        ProductCard(
                            product = product,
                            onEdit = { viewModel.showEditDialog(product) },
                            onManageVariations = { viewModel.openVariationsDialog(product) },
                            onDelete = { viewModel.deleteProduct(product.id) }
                        )
                    }
                }
            }
            
            if (uiState.error != null) {
                Snackbar(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp),
                    action = {
                        TextButton(onClick = { viewModel.clearError() }) {
                            Text("OK", color = Color.White)
                        }
                    }
                ) {
                    Text(uiState.error ?: "")
                }
            }
        }
    }
    
    if (uiState.showAddDialog) {
        AddProductDialog(
            categories = uiState.categories,
            isUploadingImage = uiState.isUploadingImage,
            uploadError = uiState.uploadError,
            onUploadUri = { ctx, uri, prev, onOk -> viewModel.uploadProductImageFromUri(ctx, uri, prev, onOk) },
            onUploadBitmap = { bmp, prev, onOk -> viewModel.uploadProductImageFromBitmap(bmp, prev, onOk) },
            onDismiss = { viewModel.hideAddDialog() },
            onConfirm = { nome, descricao, preco, categoriaId, imagemUrl, tempoPreparo, destaque, codigoBarras, atalhoCaixa, corBotaoCaixa, ordemCaixa, enviarCozinha, precoPromocional, ingredientes, ingredientesRemoviveis, alergenos, tagsDieta, calorias ->
                viewModel.createProduct(
                    nome, descricao, preco, categoriaId, imagemUrl, tempoPreparo, destaque,
                    codigoBarras, atalhoCaixa, corBotaoCaixa, ordemCaixa, enviarCozinha,
                    precoPromocional, ingredientes, ingredientesRemoviveis, alergenos, tagsDieta, calorias
                )
            }
        )
    }
    
    if (uiState.showEditDialog && uiState.selectedProduct != null) {
        EditProductDialog(
            product = uiState.selectedProduct!!,
            categories = uiState.categories,
            isUploadingImage = uiState.isUploadingImage,
            uploadError = uiState.uploadError,
            onUploadUri = { ctx, uri, prev, onOk -> viewModel.uploadProductImageFromUri(ctx, uri, prev, onOk) },
            onUploadBitmap = { bmp, prev, onOk -> viewModel.uploadProductImageFromBitmap(bmp, prev, onOk) },
            onDismiss = { viewModel.hideEditDialog() },
            onConfirm = { nome, descricao, preco, categoriaId, imagemUrl, tempoPreparo, disponivel, ativo, destaque, codigoBarras, atalhoCaixa, corBotaoCaixa, ordemCaixa, enviarCozinha, precoPromocional, ingredientes, ingredientesRemoviveis, alergenos, tagsDieta, calorias ->
                viewModel.updateProduct(
                    uiState.selectedProduct!!.id, nome, descricao, preco, categoriaId,
                    imagemUrl, tempoPreparo, disponivel, ativo, destaque,
                    codigoBarras, atalhoCaixa, corBotaoCaixa, ordemCaixa, enviarCozinha,
                    precoPromocional, ingredientes, ingredientesRemoviveis, alergenos, tagsDieta, calorias
                )
            }
        )
    }

    if (uiState.showVariationsDialog && uiState.variationsProduct != null) {
        ProductVariationsDialog(
            productName = uiState.variationsProduct!!.nome,
            variations = uiState.variations,
            isLoading = uiState.isLoadingVariations,
            onDismiss = { viewModel.closeVariationsDialog() },
            onCreateVariation = { nome, tipo, obrigatorio ->
                viewModel.createVariation(nome, tipo, obrigatorio)
            },
            onDeleteVariation = { id -> viewModel.deleteVariation(id) },
            onCreateOption = { vId, nome, preco -> viewModel.createVariationOption(vId, nome, preco) },
            onDeleteOption = { oId -> viewModel.deleteVariationOption(oId) }
        )
    }
}

@Composable
private fun ProductCard(
    product: ProductDto,
    onEdit: () -> Unit,
    onManageVariations: () -> Unit,
    onDelete: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (product.ativo) Color.White.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.05f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Image (with clean fallback when empty)
            if (product.imagemUrl.isNotBlank()) {
                AsyncImage(
                    model = product.imagemUrl,
                    contentDescription = product.nome,
                    modifier = Modifier
                        .size(80.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Restaurant,
                        contentDescription = product.nome,
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            
            Spacer(modifier = Modifier.width(12.dp))
            
            // Info
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = product.nome,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    if (product.destaque) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            Icons.Default.Star,
                            contentDescription = t("Destaque", "Featured"),
                            tint = Color(0xFFFFD700),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Text(
                    text = product.descricao,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 2
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatMoney(product.preco),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF4CAF50)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = product.categoriaNome,
                        fontSize = 11.sp,
                        color = Color(0xFFFF6B35),
                        modifier = Modifier
                            .background(Color(0xFFFF6B35).copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    if (product.variacoesCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${product.variacoesCount} var.",
                            fontSize = 11.sp,
                            color = Color(0xFF2196F3),
                            modifier = Modifier
                                .background(Color(0xFF2196F3).copy(alpha = 0.18f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (product.codigoBarras.isNotBlank() || product.atalhoCaixa || !product.enviarCozinha || product.destaque || product.alergenos.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (product.destaque) {
                            Text(
                                text = t("★ Destaque", "★ Featured"),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF18181B),
                                modifier = Modifier
                                    .background(Color(0xFFF59E0B), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (product.alergenos.isNotEmpty()) {
                            Text(
                                text = t("${product.alergenos.size} alérg.", "${product.alergenos.size} allergens"),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFFBBF24),
                                modifier = Modifier
                                    .background(Color(0xFF78350F).copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (product.atalhoCaixa) {
                            val tileColor = parseTileColor(product.corBotaoCaixa)
                            Text(
                                text = t("Caixa Rápido", "Quick Till"),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier
                                    .background(tileColor.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (!product.enviarCozinha) {
                            Text(
                                text = t("Só Balcão", "Counter Only"),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF4DD0E1),
                                modifier = Modifier
                                    .background(Color(0xFF00838F).copy(alpha = 0.28f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (product.codigoBarras.isNotBlank()) {
                            Text(
                                text = product.codigoBarras,
                                fontSize = 10.sp,
                                color = Color.White.copy(alpha = 0.78f),
                                modifier = Modifier
                                    .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (!product.disponivel || !product.ativo) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row {
                        if (!product.disponivel) {
                            Text(
                                text = t("INDISPONÍVEL", "UNAVAILABLE"),
                                fontSize = 10.sp,
                                color = Color.Red,
                                modifier = Modifier
                                    .background(Color.Red.copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (!product.ativo) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = t("INATIVO", "INACTIVE"),
                                fontSize = 10.sp,
                                color = Color.Gray
                            )
                        }
                    }
                }
            }
            
            // Actions
            Column {
                IconButton(onClick = onManageVariations, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Tune, contentDescription = t("Variações", "Variations"), tint = Color(0xFF2196F3), modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = t("Editar", "Edit"), tint = Color(0xFFFF6B35), modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { showDeleteConfirm = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = t("Excluir", "Delete"), tint = Color.Red, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
    
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(t("Confirmar exclusão", "Confirm delete")) },
            text = { Text(t("Deseja realmente excluir ${product.nome}?", "Delete ${product.nome}?")) },
            confirmButton = {
                TextButton(onClick = { showDeleteConfirm = false; onDelete() }) {
                    Text(t("Excluir", "Delete"), color = Color.Red)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(t("Cancelar", "Cancel"))
                }
            }
        )
    }
}

@Composable
private fun ProductImagePickerSection(
    imageUrl: String,
    isUploading: Boolean,
    uploadError: String?,
    lastSizeKb: Int?,
    textFieldColors: TextFieldColors,
    onUploadUri: (Context, Uri, String?, (String, Int) -> Unit) -> Unit,
    onUploadBitmap: (Bitmap, String?, (String, Int) -> Unit) -> Unit,
    onImageUrlChange: (String, Int?) -> Unit
) {
    val context = LocalContext.current
    var showManualUrl by remember { mutableStateOf(false) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUploadUri(context, uri, imageUrl.takeIf { it.isNotBlank() }) { url, sizeKb ->
                onImageUrlChange(url, sizeKb)
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            onUploadBitmap(bitmap, imageUrl.takeIf { it.isNotBlank() }) { url, sizeKb ->
                onImageUrlChange(url, sizeKb)
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = t("Foto do Produto (WebP leve máx. 600px)", "Product Photo (Light WebP max 600px)"),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White.copy(alpha = 0.85f)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = t("Prévia da foto", "Photo preview"),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(30.dp)
                    )
                }
                if (isUploading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = Color(0xFFFF6B35),
                            strokeWidth = 3.dp
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isUploading,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(t("Galeria", "Gallery"), fontSize = 12.sp, color = Color.White)
                    }
                    OutlinedButton(
                        onClick = { cameraLauncher.launch(null) },
                        enabled = !isUploading,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(t("Câmera", "Camera"), fontSize = 12.sp, color = Color.White)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (imageUrl.isNotBlank()) {
                        TextButton(
                            onClick = { onImageUrlChange("", null) },
                            enabled = !isUploading,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFEF5350), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(t("Remover", "Remove"), fontSize = 12.sp, color = Color(0xFFEF5350))
                        }
                    }
                    TextButton(
                        onClick = { showManualUrl = !showManualUrl },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            if (showManualUrl) t("Ocultar link", "Hide link") else t("Colar link", "Paste URL"),
                            fontSize = 12.sp,
                            color = Color(0xFFFFB74D)
                        )
                    }
                }
                if (lastSizeKb != null) {
                    Text(
                        text = t("Foto otimizada: ${lastSizeKb} KB (WebP)", "Optimised photo: ${lastSizeKb} KB (WebP)"),
                        fontSize = 11.sp,
                        color = Color(0xFF81C784)
                    )
                }
                if (!uploadError.isNullOrBlank()) {
                    Text(
                        text = uploadError,
                        fontSize = 11.sp,
                        color = Color(0xFFEF5350)
                    )
                }
            }
        }

        if (showManualUrl) {
            OutlinedTextField(
                value = imageUrl,
                onValueChange = { onImageUrlChange(it, null) },
                label = { Text(t("URL da Imagem (opcional)", "Image URL (optional)")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = textFieldColors
            )
        }
    }
}

@Composable
private fun ProductQuickTillFields(
    codigoBarras: String,
    onCodigoBarrasChange: (String) -> Unit,
    enviarCozinha: Boolean,
    onEnviarCozinhaChange: (Boolean) -> Unit,
    atalhoCaixa: Boolean,
    onAtalhoCaixaChange: (Boolean) -> Unit,
    corBotaoCaixa: String?,
    onCorBotaoCaixaChange: (String?) -> Unit,
    ordemCaixa: String,
    onOrdemCaixaChange: (String) -> Unit,
    textFieldColors: TextFieldColors,
    switchColors: SwitchColors
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
        Text(
            text = t("Caixa Rápido & Cozinha", "Quick Till & Kitchen"),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFFFFB74D)
        )
        OutlinedTextField(
            value = codigoBarras,
            onValueChange = { onCodigoBarrasChange(it.filter { ch -> ch.code >= 32 }.take(64)) },
            label = { Text(t("Código de Barras (opcional)", "Barcode (optional)")) },
            singleLine = true,
            leadingIcon = {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = Color.White.copy(alpha = 0.7f))
            },
            modifier = Modifier.fillMaxWidth(),
            colors = textFieldColors
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(t("Enviar para Cozinha (KDS)", "Send to Kitchen (KDS)"), color = Color.White, fontSize = 14.sp)
                Text(
                    t("Desligue para bebidas prontas e itens de balcão", "Turn off for retail drinks & counter items"),
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 11.sp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(checked = enviarCozinha, onCheckedChange = onEnviarCozinhaChange, colors = switchColors)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(t("Mostrar na Tela Rápida do Caixa", "Show on Quick Till"), color = Color.White, fontSize = 14.sp)
                Text(
                    t("Cria um botão de toque rápido no balcão", "Adds a quick-tap button on the Till"),
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 11.sp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(checked = atalhoCaixa, onCheckedChange = onAtalhoCaixaChange, colors = switchColors)
        }
        if (atalhoCaixa) {
            Text(
                t("Cor do Botão no Caixa", "Till Button Colour"),
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.75f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TILL_TILE_PALETTE.forEach { hex ->
                    val swatch = parseTileColor(hex)
                    val selected = corBotaoCaixa.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) Color.White else Color.White.copy(alpha = 0.25f),
                                shape = CircleShape
                            )
                            .clickable { onCorBotaoCaixaChange(hex) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
            OutlinedTextField(
                value = ordemCaixa,
                onValueChange = { onOrdemCaixaChange(it.filter { c -> c.isDigit() }) },
                label = { Text(t("Ordem no Caixa Rápido", "Quick Till Order")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = textFieldColors
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProductKioskAllergenFields(
    precoPromocional: String,
    onPrecoPromocionalChange: (String) -> Unit,
    calorias: String,
    onCaloriasChange: (String) -> Unit,
    ingredientes: String,
    onIngredientesChange: (String) -> Unit,
    ingredientesRemoviveisRaw: String,
    onIngredientesRemoviveisRawChange: (String) -> Unit,
    selectedDietaryTags: Set<String>,
    onToggleDietaryTag: (String) -> Unit,
    selectedAllergens: Set<String>,
    onToggleAllergen: (String) -> Unit,
    textFieldColors: TextFieldColors
) {
    val isEnglish = LocalAppLocale.current.isEnglish
    val sym = currencySymbol()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF262626), RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = t("Quiosque, Ingredientes e Alérgenos (UK FSA)", "Kiosk, Ingredients & Allergens (UK FSA)"),
            color = Color(0xFFFFB74D),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = precoPromocional,
                onValueChange = { onPrecoPromocionalChange(it.filter { c -> c.isDigit() || c == '.' }) },
                label = { Text(t("Promo ($sym)", "Sale ($sym)"), fontSize = 11.sp) },
                placeholder = { Text(t("Opcional", "Optional")) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = textFieldColors
            )
            OutlinedTextField(
                value = calorias,
                onValueChange = { onCaloriasChange(it.filter { c -> c.isDigit() }.take(4)) },
                label = { Text("kcal", fontSize = 11.sp) },
                placeholder = { Text(t("Ex.: 540", "e.g. 540")) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = textFieldColors
            )
        }
        OutlinedTextField(
            value = ingredientes,
            onValueChange = onIngredientesChange,
            label = { Text(t("Ingredientes (visível ao cliente)", "Ingredients (shown to customer)"), fontSize = 11.sp) },
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
            colors = textFieldColors
        )
        OutlinedTextField(
            value = ingredientesRemoviveisRaw,
            onValueChange = onIngredientesRemoviveisRawChange,
            label = { Text(t("Removíveis (vírgula)", "Removable (comma-separated)"), fontSize = 11.sp) },
            placeholder = { Text(t("Alface, Tomate, Cebola, Picles", "Lettuce, Tomato, Onion, Pickles")) },
            supportingText = {
                Text(
                    t("Viram botões de retirar no Quiosque", "Become 1-tap remove chips in Kiosk"),
                    color = Color.LightGray,
                    fontSize = 10.sp
                )
            },
            maxLines = 2,
            modifier = Modifier.fillMaxWidth(),
            colors = textFieldColors
        )

        Text(
            t("Selos de Dieta (Opcional):", "Dietary Tags (Optional):"),
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DIETARY_TAG_OPTIONS.forEach { tag ->
                val selected = tag.code in selectedDietaryTags
                FilterChip(
                    selected = selected,
                    onClick = { onToggleDietaryTag(tag.code) },
                    label = {
                        Text(
                            if (isEnglish) "${tag.labelEn} (${tag.shortCode})" else "${tag.labelPt} (${tag.shortCode})",
                            fontSize = 11.sp
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF15803D).copy(alpha = 0.35f),
                        selectedLabelColor = Color.White,
                        containerColor = Color(0xFF333333),
                        labelColor = Color.White.copy(alpha = 0.78f)
                    )
                )
            }
        }

        Text(
            t(
                "14 Alérgenos Oficiais (UK FSA) — ${selectedAllergens.size}/14:",
                "14 Official UK FSA Allergens — ${selectedAllergens.size}/14:"
            ),
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            UK_14_ALLERGENS.forEach { allergen ->
                val selected = allergen.code in selectedAllergens
                FilterChip(
                    selected = selected,
                    onClick = { onToggleAllergen(allergen.code) },
                    label = { Text(if (isEnglish) allergen.labelEn else allergen.labelPt, fontSize = 10.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFFD97706).copy(alpha = 0.42f),
                        selectedLabelColor = Color.White,
                        containerColor = Color(0xFF333333),
                        labelColor = Color.White.copy(alpha = 0.75f)
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddProductDialog(
    categories: List<CategoryDto>,
    isUploadingImage: Boolean,
    uploadError: String?,
    onUploadUri: (Context, Uri, String?, (String, Int) -> Unit) -> Unit,
    onUploadBitmap: (Bitmap, String?, (String, Int) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (
        nome: String, descricao: String, preco: Double, categoriaId: String,
        imagemUrl: String, tempoPreparo: Int, destaque: Boolean,
        codigoBarras: String, atalhoCaixa: Boolean, corBotaoCaixa: String?,
        ordemCaixa: Int, enviarCozinha: Boolean,
        precoPromocional: Double?, ingredientes: String,
        ingredientesRemoviveis: List<String>, alergenos: List<String>,
        tagsDieta: List<String>, calorias: Int?
    ) -> Unit
) {
    var nome by remember { mutableStateOf("") }
    var descricao by remember { mutableStateOf("") }
    var preco by remember { mutableStateOf("") }
    var precoPromocional by remember { mutableStateOf("") }
    var calorias by remember { mutableStateOf("") }
    var ingredientes by remember { mutableStateOf("") }
    var ingredientesRemoviveisRaw by remember { mutableStateOf("") }
    var selectedDietaryTags by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedAllergens by remember { mutableStateOf<Set<String>>(emptySet()) }
    var categoriaId by remember { mutableStateOf(categories.firstOrNull()?.id ?: "") }
    var imagemUrl by remember { mutableStateOf("") }
    var lastSizeKb by remember { mutableStateOf<Int?>(null) }
    var tempoPreparo by remember { mutableStateOf("15") }
    var destaque by remember { mutableStateOf(false) }
    var codigoBarras by remember { mutableStateOf("") }
    var atalhoCaixa by remember { mutableStateOf(false) }
    var corBotaoCaixa by remember { mutableStateOf<String?>(TILL_TILE_PALETTE.first()) }
    var ordemCaixa by remember { mutableStateOf("0") }
    var enviarCozinha by remember { mutableStateOf(true) }
    var expanded by remember { mutableStateOf(false) }
    
    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = Color(0xFFFF6B35),
        unfocusedBorderColor = Color.Gray,
        focusedLabelColor = Color(0xFFFF6B35),
        unfocusedLabelColor = Color.Gray,
        cursorColor = Color(0xFFFF6B35)
    )
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = Color(0xFFFF6B35)
    )
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Novo Produto", "New Product"), color = Color.White) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = nome,
                    onValueChange = { nome = it },
                    label = { Text(t("Nome", "Name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                OutlinedTextField(
                    value = descricao,
                    onValueChange = { descricao = it },
                    label = { Text(t("Descrição", "Description")) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                val sym = currencySymbol()
                OutlinedTextField(
                    value = preco,
                    onValueChange = { preco = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text(t("Preço ($sym)", "Price ($sym)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = !expanded }
                ) {
                    OutlinedTextField(
                        value = categories.find { it.id == categoriaId }?.nome ?: t("Selecione", "Select"),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(t("Categoria", "Category")) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        colors = textFieldColors
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        categories.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.nome, color = Color.White) },
                                onClick = { categoriaId = cat.id; expanded = false }
                            )
                        }
                    }
                }
                ProductImagePickerSection(
                    imageUrl = imagemUrl,
                    isUploading = isUploadingImage,
                    uploadError = uploadError,
                    lastSizeKb = lastSizeKb,
                    textFieldColors = textFieldColors,
                    onUploadUri = onUploadUri,
                    onUploadBitmap = onUploadBitmap,
                    onImageUrlChange = { url, sizeKb ->
                        imagemUrl = url
                        lastSizeKb = sizeKb
                    }
                )
                OutlinedTextField(
                    value = tempoPreparo,
                    onValueChange = { tempoPreparo = it.filter { c -> c.isDigit() } },
                    label = { Text(t("Tempo de Preparo (min)", "Prep Time (min)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Destaque no Quiosque (1ª aba)", "Featured in Kiosk (1st tab)"), color = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = destaque, 
                        onCheckedChange = { destaque = it },
                        colors = switchColors
                    )
                }
                ProductKioskAllergenFields(
                    precoPromocional = precoPromocional,
                    onPrecoPromocionalChange = { precoPromocional = it },
                    calorias = calorias,
                    onCaloriasChange = { calorias = it },
                    ingredientes = ingredientes,
                    onIngredientesChange = { ingredientes = it },
                    ingredientesRemoviveisRaw = ingredientesRemoviveisRaw,
                    onIngredientesRemoviveisRawChange = { ingredientesRemoviveisRaw = it },
                    selectedDietaryTags = selectedDietaryTags,
                    onToggleDietaryTag = { code ->
                        selectedDietaryTags = if (code in selectedDietaryTags) selectedDietaryTags - code else selectedDietaryTags + code
                    },
                    selectedAllergens = selectedAllergens,
                    onToggleAllergen = { code ->
                        selectedAllergens = if (code in selectedAllergens) selectedAllergens - code else selectedAllergens + code
                    },
                    textFieldColors = textFieldColors
                )
                ProductQuickTillFields(
                    codigoBarras = codigoBarras,
                    onCodigoBarrasChange = { codigoBarras = it },
                    enviarCozinha = enviarCozinha,
                    onEnviarCozinhaChange = { enviarCozinha = it },
                    atalhoCaixa = atalhoCaixa,
                    onAtalhoCaixaChange = { atalhoCaixa = it },
                    corBotaoCaixa = corBotaoCaixa,
                    onCorBotaoCaixaChange = { corBotaoCaixa = it },
                    ordemCaixa = ordemCaixa,
                    onOrdemCaixaChange = { ordemCaixa = it },
                    textFieldColors = textFieldColors,
                    switchColors = switchColors
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val removableList = ingredientesRemoviveisRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }
                    onConfirm(
                        nome, descricao,
                        preco.toDoubleOrNull() ?: 0.0,
                        categoriaId, imagemUrl,
                        tempoPreparo.toIntOrNull() ?: 15,
                        destaque,
                        codigoBarras,
                        atalhoCaixa,
                        if (atalhoCaixa) corBotaoCaixa else null,
                        ordemCaixa.toIntOrNull() ?: 0,
                        enviarCozinha,
                        precoPromocional.toDoubleOrNull(),
                        ingredientes,
                        removableList,
                        selectedAllergens.toList(),
                        selectedDietaryTags.toList(),
                        calorias.toIntOrNull()
                    )
                },
                enabled = nome.isNotBlank() && preco.isNotBlank() && categoriaId.isNotBlank() && !isUploadingImage,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                Text(t("Criar", "Create"), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditProductDialog(
    product: ProductDto,
    categories: List<CategoryDto>,
    isUploadingImage: Boolean,
    uploadError: String?,
    onUploadUri: (Context, Uri, String?, (String, Int) -> Unit) -> Unit,
    onUploadBitmap: (Bitmap, String?, (String, Int) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (
        nome: String, descricao: String, preco: Double, categoriaId: String,
        imagemUrl: String, tempoPreparo: Int, disponivel: Boolean, ativo: Boolean, destaque: Boolean,
        codigoBarras: String, atalhoCaixa: Boolean, corBotaoCaixa: String?,
        ordemCaixa: Int, enviarCozinha: Boolean,
        precoPromocional: Double?, ingredientes: String,
        ingredientesRemoviveis: List<String>, alergenos: List<String>,
        tagsDieta: List<String>, calorias: Int?
    ) -> Unit
) {
    var nome by remember { mutableStateOf(product.nome) }
    var descricao by remember { mutableStateOf(product.descricao) }
    var preco by remember { mutableStateOf(product.preco.toString()) }
    var precoPromocional by remember { mutableStateOf(product.precoPromocional?.toString().orEmpty()) }
    var calorias by remember { mutableStateOf(product.calorias?.toString().orEmpty()) }
    var ingredientes by remember { mutableStateOf(product.ingredientes) }
    var ingredientesRemoviveisRaw by remember { mutableStateOf(product.ingredientesRemoviveis.joinToString(", ")) }
    var selectedDietaryTags by remember { mutableStateOf(product.tagsDieta.toSet()) }
    var selectedAllergens by remember { mutableStateOf(product.alergenos.toSet()) }
    var categoriaId by remember { mutableStateOf(product.categoriaId) }
    var imagemUrl by remember { mutableStateOf(product.imagemUrl) }
    var lastSizeKb by remember { mutableStateOf<Int?>(null) }
    var tempoPreparo by remember { mutableStateOf(product.tempoPreparo.toString()) }
    var disponivel by remember { mutableStateOf(product.disponivel) }
    var ativo by remember { mutableStateOf(product.ativo) }
    var destaque by remember { mutableStateOf(product.destaque) }
    var codigoBarras by remember { mutableStateOf(product.codigoBarras) }
    var atalhoCaixa by remember { mutableStateOf(product.atalhoCaixa) }
    var corBotaoCaixa by remember { mutableStateOf<String?>(product.corBotaoCaixa ?: TILL_TILE_PALETTE.first()) }
    var ordemCaixa by remember { mutableStateOf(product.ordemCaixa.toString()) }
    var enviarCozinha by remember { mutableStateOf(product.enviarCozinha) }
    var expanded by remember { mutableStateOf(false) }
    
    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = Color(0xFFFF6B35),
        unfocusedBorderColor = Color.Gray,
        focusedLabelColor = Color(0xFFFF6B35),
        unfocusedLabelColor = Color.Gray,
        cursorColor = Color(0xFFFF6B35)
    )
    
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = Color(0xFFFF6B35)
    )
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Editar Produto", "Edit Product"), color = Color.White) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = nome,
                    onValueChange = { nome = it },
                    label = { Text(t("Nome", "Name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                OutlinedTextField(
                    value = descricao,
                    onValueChange = { descricao = it },
                    label = { Text(t("Descrição", "Description")) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                val sym = currencySymbol()
                OutlinedTextField(
                    value = preco,
                    onValueChange = { preco = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text(t("Preço ($sym)", "Price ($sym)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = !expanded }
                ) {
                    OutlinedTextField(
                        value = categories.find { it.id == categoriaId }?.nome ?: t("Selecione", "Select"),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(t("Categoria", "Category")) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        colors = textFieldColors
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        categories.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.nome, color = Color.White) },
                                onClick = { categoriaId = cat.id; expanded = false }
                            )
                        }
                    }
                }
                ProductImagePickerSection(
                    imageUrl = imagemUrl,
                    isUploading = isUploadingImage,
                    uploadError = uploadError,
                    lastSizeKb = lastSizeKb,
                    textFieldColors = textFieldColors,
                    onUploadUri = onUploadUri,
                    onUploadBitmap = onUploadBitmap,
                    onImageUrlChange = { url, sizeKb ->
                        imagemUrl = url
                        lastSizeKb = sizeKb
                    }
                )
                OutlinedTextField(
                    value = tempoPreparo,
                    onValueChange = { tempoPreparo = it.filter { c -> c.isDigit() } },
                    label = { Text(t("Tempo de Preparo (min)", "Prep Time (min)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Disponível", "Available"), color = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(checked = disponivel, onCheckedChange = { disponivel = it }, colors = switchColors)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Ativo", "Active"), color = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(checked = ativo, onCheckedChange = { ativo = it }, colors = switchColors)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Destaque no Quiosque (1ª aba)", "Featured in Kiosk (1st tab)"), color = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(checked = destaque, onCheckedChange = { destaque = it }, colors = switchColors)
                }
                ProductKioskAllergenFields(
                    precoPromocional = precoPromocional,
                    onPrecoPromocionalChange = { precoPromocional = it },
                    calorias = calorias,
                    onCaloriasChange = { calorias = it },
                    ingredientes = ingredientes,
                    onIngredientesChange = { ingredientes = it },
                    ingredientesRemoviveisRaw = ingredientesRemoviveisRaw,
                    onIngredientesRemoviveisRawChange = { ingredientesRemoviveisRaw = it },
                    selectedDietaryTags = selectedDietaryTags,
                    onToggleDietaryTag = { code ->
                        selectedDietaryTags = if (code in selectedDietaryTags) selectedDietaryTags - code else selectedDietaryTags + code
                    },
                    selectedAllergens = selectedAllergens,
                    onToggleAllergen = { code ->
                        selectedAllergens = if (code in selectedAllergens) selectedAllergens - code else selectedAllergens + code
                    },
                    textFieldColors = textFieldColors
                )
                ProductQuickTillFields(
                    codigoBarras = codigoBarras,
                    onCodigoBarrasChange = { codigoBarras = it },
                    enviarCozinha = enviarCozinha,
                    onEnviarCozinhaChange = { enviarCozinha = it },
                    atalhoCaixa = atalhoCaixa,
                    onAtalhoCaixaChange = { atalhoCaixa = it },
                    corBotaoCaixa = corBotaoCaixa,
                    onCorBotaoCaixaChange = { corBotaoCaixa = it },
                    ordemCaixa = ordemCaixa,
                    onOrdemCaixaChange = { ordemCaixa = it },
                    textFieldColors = textFieldColors,
                    switchColors = switchColors
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val removableList = ingredientesRemoviveisRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }
                    onConfirm(
                        nome, descricao,
                        preco.toDoubleOrNull() ?: product.preco,
                        categoriaId, imagemUrl,
                        tempoPreparo.toIntOrNull() ?: product.tempoPreparo,
                        disponivel, ativo, destaque,
                        codigoBarras,
                        atalhoCaixa,
                        if (atalhoCaixa) corBotaoCaixa else null,
                        ordemCaixa.toIntOrNull() ?: 0,
                        enviarCozinha,
                        precoPromocional.toDoubleOrNull(),
                        ingredientes,
                        removableList,
                        selectedAllergens.toList(),
                        selectedDietaryTags.toList(),
                        calorias.toIntOrNull()
                    )
                },
                enabled = nome.isNotBlank() && preco.isNotBlank() && !isUploadingImage,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                Text(t("Salvar", "Save"), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

