package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.ui.i18n.t
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.compose.material.icons.automirrored.filled.ArrowBack

data class CategoryAdminDto(
    val id: String = "",
    val nome: String = "",
    val descricao: String = "",
    val ordemExibicao: Int = 0,
    val imagemUrl: String = "",
    val ativa: Boolean = true
)

data class CategoriesUiState(
    val categories: List<CategoryAdminDto> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val showAddDialog: Boolean = false,
    val showEditDialog: Boolean = false,
    val selectedCategory: CategoryAdminDto? = null
)

@HiltViewModel
class CategoriesViewModel @Inject constructor(
    private val apiClient: ApiClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(CategoriesUiState())
    val uiState: StateFlow<CategoriesUiState> = _uiState.asStateFlow()

    init {
        loadCategories()
    }

    fun loadCategories() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.getCategories()
                if (response.success) {
                    val categories = response.data?.map { c ->
                        CategoryAdminDto(
                            id = c.id,
                            nome = c.nome,
                            descricao = c.descricao ?: "",
                            ordemExibicao = c.ordemExibicao,
                            imagemUrl = c.imagemUrl ?: "",
                            ativa = c.ativa
                        )
                    } ?: emptyList()
                    _uiState.value = _uiState.value.copy(
                        categories = categories,
                        isLoading = false,
                        error = null
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.message ?: response.error
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message
                )
            }
        }
    }

    fun showAddDialog() {
        _uiState.value = _uiState.value.copy(showAddDialog = true)
    }

    fun hideAddDialog() {
        _uiState.value = _uiState.value.copy(showAddDialog = false)
    }

    fun showEditDialog(category: CategoryAdminDto) {
        _uiState.value = _uiState.value.copy(showEditDialog = true, selectedCategory = category)
    }

    fun hideEditDialog() {
        _uiState.value = _uiState.value.copy(showEditDialog = false, selectedCategory = null)
    }

    fun createCategory(nome: String, descricao: String, ordemExibicao: Int, imagemUrl: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.createCategory(
                    nome = nome,
                    descricao = if (descricao.isBlank()) null else descricao,
                    ordemExibicao = ordemExibicao,
                    imagemUrl = if (imagemUrl.isBlank()) null else imagemUrl
                )
                if (response.success) {
                    hideAddDialog()
                    loadCategories()
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.message ?: response.error
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.message)
            }
        }
    }

    fun updateCategory(
        id: String,
        nome: String,
        descricao: String,
        ordemExibicao: Int,
        imagemUrl: String,
        ativa: Boolean
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.updateCategory(
                    id = id,
                    nome = nome,
                    descricao = if (descricao.isBlank()) null else descricao,
                    ordemExibicao = ordemExibicao,
                    imagemUrl = if (imagemUrl.isBlank()) null else imagemUrl,
                    ativa = ativa
                )
                if (response.success) {
                    hideEditDialog()
                    loadCategories()
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = response.message ?: response.error
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.message)
            }
        }
    }

    fun deleteCategory(id: String) {
        viewModelScope.launch {
            try {
                val response = apiClient.deleteCategory(id)
                if (response.success) {
                    loadCategories()
                } else {
                    _uiState.value = _uiState.value.copy(error = response.message ?: response.error)
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e.message)
            }
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: CategoriesViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("Gerenciar Categorias", "Manage Categories")) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadCategories() }) {
                        Icon(Icons.Default.Category, contentDescription = t("Recarregar", "Refresh"))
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
            when {
                uiState.isLoading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = Color(0xFFFF6B35)
                    )
                }

                uiState.categories.isEmpty() -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.Category,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = Color.White.copy(alpha = 0.5f)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            t("Nenhuma categoria cadastrada", "No categories yet"),
                            color = Color.White.copy(alpha = 0.7f)
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(uiState.categories) { category ->
                            CategoryCard(
                                category = category,
                                onEdit = { viewModel.showEditDialog(category) },
                                onDelete = { viewModel.deleteCategory(category.id) }
                            )
                        }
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
        AddCategoryDialog(
            onDismiss = { viewModel.hideAddDialog() },
            onConfirm = { nome, descricao, ordemExibicao, imagemUrl ->
                viewModel.createCategory(nome, descricao, ordemExibicao, imagemUrl)
            }
        )
    }

    if (uiState.showEditDialog && uiState.selectedCategory != null) {
        EditCategoryDialog(
            category = uiState.selectedCategory!!,
            onDismiss = { viewModel.hideEditDialog() },
            onConfirm = { nome, descricao, ordemExibicao, imagemUrl, ativa ->
                viewModel.updateCategory(
                    id = uiState.selectedCategory!!.id,
                    nome = nome,
                    descricao = descricao,
                    ordemExibicao = ordemExibicao,
                    imagemUrl = imagemUrl,
                    ativa = ativa
                )
            }
        )
    }
}

@Composable
private fun CategoryCard(
    category: CategoryAdminDto,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val containerColor =
        if (category.ativa) Color.White.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.05f)

    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = containerColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(Color(0xFFFF6B35).copy(alpha = 0.2f), RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Category,
                    contentDescription = null,
                    tint = Color(0xFFFF6B35)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = category.nome,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    if (!category.ativa) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = t("INATIVA", "INACTIVE"),
                            fontSize = 10.sp,
                            color = Color.Red,
                            modifier = Modifier
                                .background(
                                    Color.Red.copy(alpha = 0.2f),
                                    RoundedCornerShape(4.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (category.descricao.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = category.descricao,
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = t("Ordem de exibição: ${category.ordemExibicao}", "Display order: ${category.ordemExibicao}"),
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.6f)
                )
            }

            IconButton(onClick = onEdit) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = t("Editar", "Edit"),
                    tint = Color(0xFFFF6B35)
                )
            }
            IconButton(onClick = { showDeleteConfirm = true }) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = t("Excluir", "Delete"),
                    tint = Color.Red
                )
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(t("Confirmar exclusão", "Confirm delete")) },
            text = { Text(t("Deseja realmente excluir a categoria ${category.nome}?", "Delete category ${category.nome}?")) },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddCategoryDialog(
    onDismiss: () -> Unit,
    onConfirm: (nome: String, descricao: String, ordemExibicao: Int, imagemUrl: String) -> Unit
) {
    var nome by remember { mutableStateOf("") }
    var descricao by remember { mutableStateOf("") }
    var ordemExibicao by remember { mutableStateOf("0") }
    var imagemUrl by remember { mutableStateOf("") }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = Color(0xFFFF6B35),
        unfocusedBorderColor = Color.Gray,
        focusedLabelColor = Color(0xFFFF6B35),
        unfocusedLabelColor = Color.Gray,
        cursorColor = Color(0xFFFF6B35)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Nova Categoria", "New Category"), color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                OutlinedTextField(
                    value = ordemExibicao,
                    onValueChange = { ordemExibicao = it.filter { c -> c.isDigit() || c == '-' } },
                    label = { Text(t("Ordem de exibição", "Display order")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                OutlinedTextField(
                    value = imagemUrl,
                    onValueChange = { imagemUrl = it },
                    label = { Text(t("URL da imagem (opcional)", "Image URL (optional)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        nome,
                        descricao,
                        ordemExibicao.toIntOrNull() ?: 0,
                        imagemUrl
                    )
                },
                enabled = nome.isNotBlank(),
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
private fun EditCategoryDialog(
    category: CategoryAdminDto,
    onDismiss: () -> Unit,
    onConfirm: (nome: String, descricao: String, ordemExibicao: Int, imagemUrl: String, ativa: Boolean) -> Unit
) {
    var nome by remember { mutableStateOf(category.nome) }
    var descricao by remember { mutableStateOf(category.descricao) }
    var ordemExibicao by remember { mutableStateOf(category.ordemExibicao.toString()) }
    var imagemUrl by remember { mutableStateOf(category.imagemUrl) }
    var ativa by remember { mutableStateOf(category.ativa) }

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
        title = { Text(t("Editar Categoria", "Edit Category"), color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                OutlinedTextField(
                    value = ordemExibicao,
                    onValueChange = { ordemExibicao = it.filter { c -> c.isDigit() || c == '-' } },
                    label = { Text(t("Ordem de exibição", "Display order")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                OutlinedTextField(
                    value = imagemUrl,
                    onValueChange = { imagemUrl = it },
                    label = { Text(t("URL da imagem (opcional)", "Image URL (optional)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Ativa", "Active"), color = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = ativa,
                        onCheckedChange = { ativa = it },
                        colors = switchColors
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        nome,
                        descricao,
                        ordemExibicao.toIntOrNull() ?: category.ordemExibicao,
                        imagemUrl,
                        ativa
                    )
                },
                enabled = nome.isNotBlank(),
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

