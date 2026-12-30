package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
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

data class UserDto(
    val id: String = "",
    val nome: String = "",
    val email: String = "",
    val perfil: String = "",
    val ativo: Boolean = true,
    val recebeGorjeta: Boolean = false,
    val acessoEstoque: Boolean = false
)

data class UsersUiState(
    val users: List<UserDto> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val showAddDialog: Boolean = false,
    val showEditDialog: Boolean = false,
    val selectedUser: UserDto? = null
)

@HiltViewModel
class UsersViewModel @Inject constructor(
    private val apiClient: ApiClient
) : ViewModel() {
    
    private val _uiState = MutableStateFlow(UsersUiState())
    val uiState: StateFlow<UsersUiState> = _uiState.asStateFlow()
    
    init {
        loadUsers()
    }
    
    fun loadUsers() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.getUsers()
                if (response.success) {
                    val users = response.data?.map { u ->
                        UserDto(
                            id = u.id,
                            nome = u.nome,
                            email = u.email,
                            perfil = u.perfil,
                            ativo = u.ativo,
                            recebeGorjeta = u.recebeGorjeta,
                            acessoEstoque = u.acessoEstoque
                        )
                    } ?: emptyList()
                    _uiState.value = _uiState.value.copy(
                        users = users,
                        isLoading = false
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        error = response.error ?: response.message,
                        isLoading = false
                    )
                }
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
        _uiState.value = _uiState.value.copy(showAddDialog = false)
    }
    
    fun showEditDialog(user: UserDto) {
        _uiState.value = _uiState.value.copy(showEditDialog = true, selectedUser = user)
    }
    
    fun hideEditDialog() {
        _uiState.value = _uiState.value.copy(showEditDialog = false, selectedUser = null)
    }
    
    fun createUser(nome: String, email: String, senha: String, perfil: String, recebeGorjeta: Boolean, acessoEstoque: Boolean) {
        timber.log.Timber.d("createUser called: nome=$nome, email=$email, perfil=$perfil, recebeGorjeta=$recebeGorjeta, acessoEstoque=$acessoEstoque")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                timber.log.Timber.d("Calling apiClient.createUser...")
                val response = apiClient.createUser(nome, email, senha, perfil, recebeGorjeta, acessoEstoque)
                timber.log.Timber.d("createUser response: success=${response.success}, message=${response.message}, error=${response.error}")
                if (response.success) {
                    timber.log.Timber.d("User created successfully, hiding dialog and reloading")
                    hideAddDialog()
                    loadUsers()
                } else {
                    timber.log.Timber.e("Failed to create user: ${response.message ?: response.error}")
                    _uiState.value = _uiState.value.copy(error = response.message ?: response.error, isLoading = false)
                }
            } catch (e: Exception) {
                timber.log.Timber.e(e, "Exception creating user")
                _uiState.value = _uiState.value.copy(error = e.message, isLoading = false)
            }
        }
    }
    
    fun updateUser(id: String, nome: String, email: String, perfil: String, ativo: Boolean, recebeGorjeta: Boolean, acessoEstoque: Boolean) {
        timber.log.Timber.d("updateUser called: id=$id, nome=$nome, email=$email, perfil=$perfil, ativo=$ativo, recebeGorjeta=$recebeGorjeta, acessoEstoque=$acessoEstoque")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                timber.log.Timber.d("Calling apiClient.updateUser...")
                val response = apiClient.updateUser(id, nome, email, perfil, ativo, recebeGorjeta, acessoEstoque)
                timber.log.Timber.d("updateUser response: success=${response.success}, message=${response.message}, error=${response.error}")
                if (response.success) {
                    timber.log.Timber.d("User updated successfully, hiding dialog and reloading")
                    hideEditDialog()
                    loadUsers()
                } else {
                    timber.log.Timber.e("Failed to update user: ${response.message ?: response.error}")
                    _uiState.value = _uiState.value.copy(error = response.message ?: response.error, isLoading = false)
                }
            } catch (e: Exception) {
                timber.log.Timber.e(e, "Exception updating user")
                _uiState.value = _uiState.value.copy(error = e.message, isLoading = false)
            }
        }
    }
    
    fun deleteUser(id: String) {
        viewModelScope.launch {
            try {
                val response = apiClient.deleteUser(id)
                if (response.success) {
                    loadUsers()
                } else {
                    _uiState.value = _uiState.value.copy(error = response.message)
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
fun UsersManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: UsersViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    
    LaunchedEffect(uiState.error) {
        // Auto-clear error after showing
    }
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("Gerenciar Usuários", "Manage Users")) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadUsers() }) {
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
            } else if (uiState.users.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Default.People,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = Color.White.copy(alpha = 0.5f)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(t("Nenhum usuário cadastrado", "No users registered"), color = Color.White.copy(alpha = 0.7f))
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(uiState.users) { user ->
                        UserCard(
                            user = user,
                            onEdit = { viewModel.showEditDialog(user) },
                            onDelete = { viewModel.deleteUser(user.id) }
                        )
                    }
                }
            }
            
            // Error snackbar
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
    
    // Add User Dialog
    if (uiState.showAddDialog) {
        AddUserDialog(
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.hideAddDialog() },
            onConfirm = { nome, email, senha, perfil, recebeGorjeta, acessoEstoque ->
                viewModel.createUser(nome, email, senha, perfil, recebeGorjeta, acessoEstoque)
            }
        )
    }
    
    // Edit User Dialog
    if (uiState.showEditDialog && uiState.selectedUser != null) {
        EditUserDialog(
            user = uiState.selectedUser!!,
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.hideEditDialog() },
            onConfirm = { nome, email, perfil, ativo, recebeGorjeta, acessoEstoque ->
                viewModel.updateUser(uiState.selectedUser!!.id, nome, email, perfil, ativo, recebeGorjeta, acessoEstoque)
            }
        )
    }
}

@Composable
private fun UserCard(
    user: UserDto,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.White.copy(alpha = 0.1f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Avatar
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        getPerfilColor(user.perfil).copy(alpha = 0.2f),
                        RoundedCornerShape(24.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = getPerfilIcon(user.perfil),
                    contentDescription = null,
                    tint = getPerfilColor(user.perfil)
                )
            }
            
            Spacer(modifier = Modifier.width(16.dp))
            
            // Info
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = user.nome,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    if (user.recebeGorjeta) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = t("GORJETA", "TIPS"),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF81C784),
                            modifier = Modifier
                                .background(Color(0xFF4CAF50).copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (user.acessoEstoque || user.perfil == "admin" || user.perfil == "gerente") {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = t("ESTOQUE", "STOCK"),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF38BDF8),
                            modifier = Modifier
                                .background(Color(0xFF0284C7).copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (!user.ativo) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = t("INATIVO", "INACTIVE"),
                            fontSize = 10.sp,
                            color = Color.Red,
                            modifier = Modifier
                                .background(Color.Red.copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = user.email,
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.7f)
                )
                Text(
                    text = getPerfilLabel(user.perfil),
                    fontSize = 12.sp,
                    color = getPerfilColor(user.perfil)
                )
            }
            
            // Actions
            IconButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, contentDescription = t("Editar", "Edit"), tint = Color(0xFFFF6B35))
            }
            IconButton(onClick = { showDeleteConfirm = true }) {
                Icon(Icons.Default.Delete, contentDescription = t("Excluir", "Delete"), tint = Color.Red)
            }
        }
    }
    
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(t("Confirmar exclusão", "Confirm deletion")) },
            text = { Text(t("Deseja realmente excluir o usuário ${user.nome}?", "Are you sure you want to delete user ${user.nome}?")) },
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
private fun AddUserDialog(
    isLoading: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (nome: String, email: String, senha: String, perfil: String, recebeGorjeta: Boolean, acessoEstoque: Boolean) -> Unit
) {
    var nome by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var senha by remember { mutableStateOf("") }
    var perfil by remember { mutableStateOf("garcom") }
    var recebeGorjeta by remember { mutableStateOf(true) }
    var acessoEstoque by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val isStockAlwaysOn = perfil == "admin" || perfil == "gerente"
    
    val perfis = listOf("admin", "gerente", "cheff", "garcom", "caixa", "entregador")
    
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
        onDismissRequest = { if (!isLoading) onDismiss() },
        title = { Text(t("Novo Usuário", "New User"), color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = nome,
                    onValueChange = { nome = it },
                    label = { Text(t("Nome", "Name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(t("Email", "Email")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
                OutlinedTextField(
                    value = senha,
                    onValueChange = { senha = it },
                    label = { Text(t("Senha", "Password")) },
                    supportingText = {
                        Text(
                            t("Mín. 8 caracteres com letra e número", "Min. 8 chars with letter and number"),
                            color = Color.Gray
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
                ExposedDropdownMenuBox(
                    expanded = expanded && !isLoading,
                    onExpandedChange = { if (!isLoading) expanded = !expanded }
                ) {
                    OutlinedTextField(
                        value = getPerfilLabel(perfil),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(t("Perfil", "Role")) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        colors = textFieldColors,
                        enabled = !isLoading
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        perfis.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(getPerfilLabel(p), color = Color.White) },
                                onClick = {
                                    perfil = p
                                    recebeGorjeta = (p == "garcom")
                                    if (p == "admin" || p == "gerente") acessoEstoque = true
                                    expanded = false
                                }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(t("Recebe gorjeta", "Receives tips"), color = Color.White)
                    Switch(
                        checked = recebeGorjeta,
                        onCheckedChange = { if (!isLoading) recebeGorjeta = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color(0xFF4CAF50)
                        ),
                        enabled = !isLoading
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(t("Acesso ao Estoque", "Stock access"), color = Color.White)
                    Switch(
                        checked = isStockAlwaysOn || acessoEstoque,
                        onCheckedChange = { if (!isLoading && !isStockAlwaysOn) acessoEstoque = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color(0xFF0284C7)
                        ),
                        enabled = !isLoading && !isStockAlwaysOn
                    )
                }
            }
        },
        confirmButton = {
            val isStrongPassword = senha.length >= 8 && senha.any { it.isLetter() } && senha.any { it.isDigit() }
            Button(
                onClick = { onConfirm(nome, email, senha, perfil, recebeGorjeta, isStockAlwaysOn || acessoEstoque) },
                enabled = nome.isNotBlank() && email.isNotBlank() && isStrongPassword && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(t("Criar", "Create"), color = Color.White)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isLoading) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditUserDialog(
    user: UserDto,
    isLoading: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (nome: String, email: String, perfil: String, ativo: Boolean, recebeGorjeta: Boolean, acessoEstoque: Boolean) -> Unit
) {
    var nome by remember { mutableStateOf(user.nome) }
    var email by remember { mutableStateOf(user.email) }
    var perfil by remember { mutableStateOf(user.perfil) }
    var ativo by remember { mutableStateOf(user.ativo) }
    var recebeGorjeta by remember { mutableStateOf(user.recebeGorjeta) }
    var acessoEstoque by remember { mutableStateOf(user.acessoEstoque) }
    var expanded by remember { mutableStateOf(false) }
    val isStockAlwaysOn = perfil == "admin" || perfil == "gerente"
    
    val perfis = listOf("admin", "gerente", "cheff", "garcom", "caixa", "entregador")
    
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
        onDismissRequest = { if (!isLoading) onDismiss() },
        title = { Text(t("Editar Usuário", "Edit User"), color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = nome,
                    onValueChange = { nome = it },
                    label = { Text(t("Nome", "Name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(t("Email", "Email")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
                ExposedDropdownMenuBox(
                    expanded = expanded && !isLoading,
                    onExpandedChange = { if (!isLoading) expanded = !expanded }
                ) {
                    OutlinedTextField(
                        value = getPerfilLabel(perfil),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(t("Perfil", "Role")) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        colors = textFieldColors,
                        enabled = !isLoading
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        perfis.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(getPerfilLabel(p), color = Color.White) },
                                onClick = { perfil = p; expanded = false }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Ativo", "Active"), color = Color.White)
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = ativo,
                            onCheckedChange = { if (!isLoading) ativo = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFFFF6B35)
                            ),
                            enabled = !isLoading
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Gorjeta", "Tips"), color = Color.White)
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = recebeGorjeta,
                            onCheckedChange = { if (!isLoading) recebeGorjeta = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF4CAF50)
                            ),
                            enabled = !isLoading
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        if (isStockAlwaysOn) t("Estoque (sempre ativo)", "Stock (always on)")
                        else t("Acesso ao Estoque", "Stock access"),
                        color = Color.White
                    )
                    Switch(
                        checked = isStockAlwaysOn || acessoEstoque,
                        onCheckedChange = { if (!isLoading && !isStockAlwaysOn) acessoEstoque = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color(0xFF0284C7)
                        ),
                        enabled = !isLoading && !isStockAlwaysOn
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(nome, email, perfil, ativo, recebeGorjeta, isStockAlwaysOn || acessoEstoque) },
                enabled = nome.isNotBlank() && email.isNotBlank() && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(t("Salvar", "Save"), color = Color.White)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isLoading) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

@Composable
internal fun getPerfilLabel(perfil: String): String = when (perfil) {
    "admin" -> t("Administrador", "Admin")
    "gerente" -> t("Gerente", "Manager")
    "cheff" -> t("Cozinha", "Kitchen")
    "garcom" -> t("Garçom", "Waiter")
    "caixa" -> t("Caixa", "Till")
    "entregador" -> t("Entregador", "Courier")
    "cliente_mesa" -> t("Mesa", "Table")
    else -> perfil
}

private fun getPerfilColor(perfil: String): Color = when (perfil) {
    "admin" -> Color(0xFFE91E63)
    "gerente" -> Color(0xFF9C27B0)
    "cheff" -> Color(0xFFFF9800)
    "garcom" -> Color(0xFF4CAF50)
    "caixa" -> Color(0xFF2196F3)
    "entregador" -> Color(0xFFFF5722)
    else -> Color.Gray
}

private fun getPerfilIcon(perfil: String): ImageVector = when (perfil) {
    "admin" -> Icons.Default.AdminPanelSettings
    "gerente" -> Icons.Default.SupervisorAccount
    "cheff" -> Icons.Default.Restaurant
    "garcom" -> Icons.Default.RoomService
    "caixa" -> Icons.Default.PointOfSale
    "entregador" -> Icons.Default.DeliveryDining
    else -> Icons.Default.Person
}
