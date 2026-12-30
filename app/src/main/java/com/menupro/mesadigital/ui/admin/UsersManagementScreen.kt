package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CargoApi
import com.menupro.mesadigital.network.StockZoneApi
import com.menupro.mesadigital.ui.i18n.USER_ASSIGNABLE_MODULES
import com.menupro.mesadigital.ui.i18n.defaultUserModulesForRole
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
    val cargoId: String? = null,
    val cargoNome: String? = null,
    val recebeGorjeta: Boolean = false,
    val acessoEstoque: Boolean = false,
    val modulosPermitidos: Map<String, Boolean> = emptyMap(),
    val estoqueZonasPermitidas: List<String> = emptyList()
)

data class UsersUiState(
    val users: List<UserDto> = emptyList(),
    val cargos: List<CargoApi> = emptyList(),
    val zones: List<StockZoneApi> = emptyList(),
    val currentUserPerfil: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val showAddDialog: Boolean = false,
    val showEditDialog: Boolean = false,
    val selectedUser: UserDto? = null
)

@HiltViewModel
class UsersViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val authDataStore: AuthDataStore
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
                val myPerfil = authDataStore.getUserProfile().orEmpty()
                val response = apiClient.getUsers()
                val cargosList = runCatching { apiClient.getCargos().data ?: emptyList() }.getOrDefault(emptyList())
                val zonesList = runCatching { apiClient.getStockZones().data ?: emptyList() }.getOrDefault(emptyList())
                if (response.success) {
                    val users = response.data?.map { u ->
                        UserDto(
                            id = u.id,
                            nome = u.nome,
                            email = u.email,
                            perfil = u.perfil,
                            ativo = u.ativo,
                            cargoId = u.cargoId,
                            cargoNome = u.cargoNome,
                            recebeGorjeta = u.recebeGorjeta,
                            acessoEstoque = u.acessoEstoque,
                            modulosPermitidos = u.modulosPermitidos,
                            estoqueZonasPermitidas = u.estoqueZonasPermitidas
                        )
                    } ?: emptyList()
                    _uiState.value = _uiState.value.copy(
                        users = users,
                        cargos = cargosList,
                        zones = zonesList,
                        currentUserPerfil = myPerfil,
                        isLoading = false
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        cargos = cargosList,
                        zones = zonesList,
                        currentUserPerfil = myPerfil,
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
    
    fun createUser(
        nome: String,
        email: String,
        senha: String,
        perfil: String,
        cargoId: String?,
        recebeGorjeta: Boolean,
        acessoEstoque: Boolean,
        modulosPermitidos: Map<String, Boolean>,
        estoqueZonasPermitidas: List<String>
    ) {
        timber.log.Timber.d("createUser called: nome=$nome, email=$email, perfil=$perfil, cargoId=$cargoId")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.createUser(
                    nome = nome,
                    email = email,
                    senha = senha,
                    perfil = perfil,
                    cargoId = cargoId,
                    recebeGorjeta = recebeGorjeta,
                    acessoEstoque = acessoEstoque,
                    modulosPermitidos = modulosPermitidos,
                    estoqueZonasPermitidas = estoqueZonasPermitidas
                )
                if (response.success) {
                    hideAddDialog()
                    loadUsers()
                } else {
                    _uiState.value = _uiState.value.copy(error = response.message ?: response.error, isLoading = false)
                }
            } catch (e: Exception) {
                timber.log.Timber.e(e, "Exception creating user")
                _uiState.value = _uiState.value.copy(error = e.message, isLoading = false)
            }
        }
    }
    
    fun updateUser(
        id: String,
        nome: String,
        email: String,
        perfil: String,
        ativo: Boolean,
        cargoId: String?,
        recebeGorjeta: Boolean,
        acessoEstoque: Boolean,
        modulosPermitidos: Map<String, Boolean>,
        estoqueZonasPermitidas: List<String>
    ) {
        timber.log.Timber.d("updateUser called: id=$id, nome=$nome, perfil=$perfil, cargoId=$cargoId, ativo=$ativo")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.updateUser(
                    id = id,
                    nome = nome,
                    email = email,
                    perfil = perfil,
                    ativo = ativo,
                    cargoId = cargoId,
                    recebeGorjeta = recebeGorjeta,
                    acessoEstoque = acessoEstoque,
                    modulosPermitidos = modulosPermitidos,
                    estoqueZonasPermitidas = estoqueZonasPermitidas
                )
                if (response.success) {
                    hideEditDialog()
                    loadUsers()
                } else {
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
                        val canManageTarget = !(uiState.currentUserPerfil == "gerente" && user.perfil == "admin")
                        UserCard(
                            user = user,
                            canManageTarget = canManageTarget,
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
            cargos = uiState.cargos,
            zones = uiState.zones,
            currentUserPerfil = uiState.currentUserPerfil,
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.hideAddDialog() },
            onConfirm = { nome, email, senha, perfil, cargoId, recebeGorjeta, acessoEstoque, mods, zonas ->
                viewModel.createUser(nome, email, senha, perfil, cargoId, recebeGorjeta, acessoEstoque, mods, zonas)
            }
        )
    }
    
    // Edit User Dialog
    if (uiState.showEditDialog && uiState.selectedUser != null) {
        EditUserDialog(
            user = uiState.selectedUser!!,
            cargos = uiState.cargos,
            zones = uiState.zones,
            currentUserPerfil = uiState.currentUserPerfil,
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.hideEditDialog() },
            onConfirm = { nome, email, perfil, ativo, cargoId, recebeGorjeta, acessoEstoque, mods, zonas ->
                viewModel.updateUser(uiState.selectedUser!!.id, nome, email, perfil, ativo, cargoId, recebeGorjeta, acessoEstoque, mods, zonas)
            }
        )
    }
}

@Composable
private fun UserCard(
    user: UserDto,
    canManageTarget: Boolean = true,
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
                    val hasStock = user.acessoEstoque || user.modulosPermitidos["estoque"] == true || user.perfil == "admin" || user.perfil == "gerente"
                    if (hasStock) {
                        val zoneLabel = when {
                            user.perfil == "admin" || user.perfil == "gerente" || "*" in user.estoqueZonasPermitidas ->
                                t("ESTOQUE · TODAS", "STOCK · ALL")
                            user.estoqueZonasPermitidas.isEmpty() ->
                                t("ESTOQUE · 0 ZONAS", "STOCK · 0 ZONES")
                            else ->
                                t("ESTOQUE · ${user.estoqueZonasPermitidas.size}Z", "STOCK · ${user.estoqueZonasPermitidas.size}Z")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = zoneLabel,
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
                    text = user.cargoNome?.takeIf { it.isNotBlank() } ?: getPerfilLabel(user.perfil),
                    fontSize = 12.sp,
                    color = getPerfilColor(user.perfil)
                )
            }
            
            // Actions
            if (canManageTarget) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = t("Editar", "Edit"), tint = Color(0xFFFF6B35))
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(Icons.Default.Delete, contentDescription = t("Excluir", "Delete"), tint = Color.Red)
                }
            } else {
                IconButton(onClick = {}, enabled = false) {
                    Icon(Icons.Default.Lock, contentDescription = t("Protegido", "Protected"), tint = Color.Gray)
                }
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
    cargos: List<CargoApi>,
    zones: List<StockZoneApi>,
    currentUserPerfil: String,
    isLoading: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (
        nome: String,
        email: String,
        senha: String,
        perfil: String,
        cargoId: String?,
        recebeGorjeta: Boolean,
        acessoEstoque: Boolean,
        modulosPermitidos: Map<String, Boolean>,
        estoqueZonasPermitidas: List<String>
    ) -> Unit
) {
    val visibleCargos = remember(cargos, currentUserPerfil) {
        if (currentUserPerfil == "gerente") {
            cargos.filter { it.slug != "admin" && it.perfilBase != "admin" }
        } else {
            cargos
        }
    }
    val initialCargo = remember(visibleCargos) {
        visibleCargos.firstOrNull { it.slug == "garcom" } ?: visibleCargos.firstOrNull()
    }
    var nome by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var senha by remember { mutableStateOf("") }
    var selectedCargoId by remember { mutableStateOf(initialCargo?.id) }
    var selectedCargoName by remember { mutableStateOf(initialCargo?.nome ?: "") }
    var perfil by remember { mutableStateOf(initialCargo?.perfilBase ?: "garcom") }
    var recebeGorjeta by remember { mutableStateOf(initialCargo?.recebeGorjetaPadrao ?: true) }
    var modulosPermitidos by remember {
        mutableStateOf(
            initialCargo?.modulosPermitidos?.takeIf { it.isNotEmpty() }
                ?: defaultUserModulesForRole(perfil, false)
        )
    }
    var selectedZones by remember { mutableStateOf(initialCargo?.estoqueZonasPermitidas ?: emptyList()) }
    var expanded by remember { mutableStateOf(false) }
    val isStockAlwaysOn = perfil == "admin" || perfil == "gerente"
    val acessoEstoque = isStockAlwaysOn || (modulosPermitidos["estoque"] == true)

    val allPerfis = listOf("admin", "gerente", "cheff", "garcom", "caixa", "entregador")
    val perfis = if (currentUserPerfil == "gerente") allPerfis.filter { it != "admin" } else allPerfis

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
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                        value = selectedCargoName.ifBlank { getPerfilLabel(perfil) },
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(t("Cargo / Função", "Role / Position")) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        colors = textFieldColors,
                        enabled = !isLoading
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        if (visibleCargos.isNotEmpty()) {
                            visibleCargos.forEach { c ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (c.sistema) c.nome else "${c.nome} (${getPerfilLabel(c.perfilBase)})",
                                            color = Color.White
                                        )
                                    },
                                    onClick = {
                                        selectedCargoId = c.id
                                        selectedCargoName = c.nome
                                        perfil = c.perfilBase
                                        recebeGorjeta = c.recebeGorjetaPadrao
                                        val always = c.perfilBase == "admin" || c.perfilBase == "gerente"
                                        modulosPermitidos = c.modulosPermitidos.ifEmpty { defaultUserModulesForRole(c.perfilBase, always) }
                                        selectedZones = if (always) listOf("*") else c.estoqueZonasPermitidas
                                        expanded = false
                                    }
                                )
                            }
                        } else {
                            perfis.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(getPerfilLabel(p), color = Color.White) },
                                    onClick = {
                                        selectedCargoId = null
                                        selectedCargoName = ""
                                        perfil = p
                                        recebeGorjeta = (p == "garcom")
                                        val always = p == "admin" || p == "gerente"
                                        modulosPermitidos = defaultUserModulesForRole(p, always)
                                        selectedZones = if (always) listOf("*") else emptyList()
                                        expanded = false
                                    }
                                )
                            }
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
                UserModulesAndZonesEditor(
                    perfil = perfil,
                    modulosPermitidos = modulosPermitidos,
                    zones = zones,
                    selectedZones = selectedZones,
                    enabled = !isLoading,
                    onToggleModule = { modKey, nextVal ->
                        modulosPermitidos = modulosPermitidos.toMutableMap().apply { put(modKey, nextVal) }
                    },
                    onZonesChange = { selectedZones = it }
                )
            }
        },
        confirmButton = {
            val isStrongPassword = senha.length >= 8 && senha.any { it.isLetter() } && senha.any { it.isDigit() }
            Button(
                onClick = {
                    val finalMods = modulosPermitidos.toMutableMap().apply { put("estoque", acessoEstoque) }
                    val finalZones = if (isStockAlwaysOn) listOf("*") else selectedZones
                    onConfirm(nome, email, senha, perfil, selectedCargoId, recebeGorjeta, acessoEstoque, finalMods, finalZones)
                },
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
    cargos: List<CargoApi>,
    zones: List<StockZoneApi>,
    currentUserPerfil: String,
    isLoading: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (
        nome: String,
        email: String,
        perfil: String,
        ativo: Boolean,
        cargoId: String?,
        recebeGorjeta: Boolean,
        acessoEstoque: Boolean,
        modulosPermitidos: Map<String, Boolean>,
        estoqueZonasPermitidas: List<String>
    ) -> Unit
) {
    val visibleCargos = remember(cargos, currentUserPerfil) {
        if (currentUserPerfil == "gerente") {
            cargos.filter { it.slug != "admin" && it.perfilBase != "admin" }
        } else {
            cargos
        }
    }
    var nome by remember { mutableStateOf(user.nome) }
    var email by remember { mutableStateOf(user.email) }
    var selectedCargoId by remember {
        mutableStateOf(
            user.cargoId ?: visibleCargos.firstOrNull { it.slug == user.perfil }?.id
        )
    }
    var selectedCargoName by remember {
        mutableStateOf(
            user.cargoNome?.takeIf { it.isNotBlank() }
                ?: visibleCargos.firstOrNull { it.id == user.cargoId || it.slug == user.perfil }?.nome
                ?: ""
        )
    }
    var perfil by remember { mutableStateOf(user.perfil) }
    var ativo by remember { mutableStateOf(user.ativo) }
    var recebeGorjeta by remember { mutableStateOf(user.recebeGorjeta) }
    var modulosPermitidos by remember {
        mutableStateOf(
            if (user.modulosPermitidos.isNotEmpty()) user.modulosPermitidos
            else defaultUserModulesForRole(user.perfil, user.acessoEstoque)
        )
    }
    var selectedZones by remember {
        mutableStateOf(
            if (user.perfil == "admin" || user.perfil == "gerente") listOf("*")
            else user.estoqueZonasPermitidas
        )
    }
    var expanded by remember { mutableStateOf(false) }
    val isStockAlwaysOn = perfil == "admin" || perfil == "gerente"
    val acessoEstoque = isStockAlwaysOn || (modulosPermitidos["estoque"] == true)

    val allPerfis = listOf("admin", "gerente", "cheff", "garcom", "caixa", "entregador")
    val perfis = if (currentUserPerfil == "gerente") allPerfis.filter { it != "admin" } else allPerfis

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
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                        value = selectedCargoName.ifBlank { getPerfilLabel(perfil) },
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(t("Cargo / Função", "Role / Position")) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        colors = textFieldColors,
                        enabled = !isLoading
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        if (visibleCargos.isNotEmpty()) {
                            visibleCargos.forEach { c ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (c.sistema) c.nome else "${c.nome} (${getPerfilLabel(c.perfilBase)})",
                                            color = Color.White
                                        )
                                    },
                                    onClick = {
                                        selectedCargoId = c.id
                                        selectedCargoName = c.nome
                                        perfil = c.perfilBase
                                        recebeGorjeta = c.recebeGorjetaPadrao
                                        val always = c.perfilBase == "admin" || c.perfilBase == "gerente"
                                        modulosPermitidos = c.modulosPermitidos.ifEmpty { defaultUserModulesForRole(c.perfilBase, always) }
                                        selectedZones = if (always) listOf("*") else c.estoqueZonasPermitidas
                                        expanded = false
                                    }
                                )
                            }
                        } else {
                            perfis.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(getPerfilLabel(p), color = Color.White) },
                                    onClick = {
                                        selectedCargoId = null
                                        selectedCargoName = ""
                                        perfil = p
                                        if (p == "admin" || p == "gerente") {
                                            modulosPermitidos = modulosPermitidos.toMutableMap().apply { put("estoque", true) }
                                            selectedZones = listOf("*")
                                        }
                                        expanded = false
                                    }
                                )
                            }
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
                UserModulesAndZonesEditor(
                    perfil = perfil,
                    modulosPermitidos = modulosPermitidos,
                    zones = zones,
                    selectedZones = selectedZones,
                    enabled = !isLoading,
                    onToggleModule = { modKey, nextVal ->
                        modulosPermitidos = modulosPermitidos.toMutableMap().apply { put(modKey, nextVal) }
                    },
                    onZonesChange = { selectedZones = it }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalMods = modulosPermitidos.toMutableMap().apply { put("estoque", acessoEstoque) }
                    val finalZones = if (isStockAlwaysOn) listOf("*") else selectedZones
                    onConfirm(nome, email, perfil, ativo, selectedCargoId, recebeGorjeta, acessoEstoque, finalMods, finalZones)
                },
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
internal fun UserModulesAndZonesEditor(
    perfil: String,
    modulosPermitidos: Map<String, Boolean>,
    zones: List<StockZoneApi>,
    selectedZones: List<String>,
    enabled: Boolean,
    onToggleModule: (String, Boolean) -> Unit,
    onZonesChange: (List<String>) -> Unit
) {
    val isStockAlwaysOn = perfil == "admin" || perfil == "gerente"
    val stockEnabled = isStockAlwaysOn || (modulosPermitidos["estoque"] == true)

    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
    Text(
        text = t("Módulos permitidos", "Allowed modules"),
        color = Color(0xFFFF6B35),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold
    )
    USER_ASSIGNABLE_MODULES.forEach { modKey ->
        val lockedOn = modKey == "estoque" && isStockAlwaysOn
        val checked = if (lockedOn) true else (modulosPermitidos[modKey] == true)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (lockedOn) "${getModuleLabel(modKey)} (${t("sempre", "always")})" else getModuleLabel(modKey),
                color = Color.White,
                fontSize = 14.sp
            )
            Switch(
                checked = checked,
                onCheckedChange = { if (enabled && !lockedOn) onToggleModule(modKey, it) },
                enabled = enabled && !lockedOn,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = if (modKey == "estoque") Color(0xFF0284C7) else Color(0xFFFF6B35)
                )
            )
        }
    }

    if (stockEnabled) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
        Text(
            text = t("Zonas de estoque permitidas", "Allowed stock zones"),
            color = Color(0xFF38BDF8),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (isStockAlwaysOn) {
            Text(
                text = t("Admin e Gerente acessam todas as zonas.", "Admin and Manager access all zones."),
                color = Color.LightGray,
                fontSize = 12.sp
            )
        } else {
            val hasAll = "*" in selectedZones
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = hasAll,
                    onClick = {
                        if (enabled) onZonesChange(if (hasAll) emptyList() else listOf("*"))
                    },
                    label = { Text(t("Todas as Zonas", "All Zones")) }
                )
                zones.forEach { z ->
                    val zSelected = !hasAll && z.id in selectedZones
                    FilterChip(
                        selected = zSelected,
                        onClick = {
                            if (enabled) {
                                val explicit = selectedZones.filter { it != "*" }
                                onZonesChange(if (z.id in explicit) explicit - z.id else explicit + z.id)
                            }
                        },
                        label = { Text(z.nome) }
                    )
                }
            }
            if (zones.isEmpty()) {
                Text(
                    text = t("Cadastre zonas em Estoque → Config.", "Create zones in Stock → Setup."),
                    color = Color.Gray,
                    fontSize = 11.sp
                )
            } else if (!hasAll && selectedZones.isEmpty()) {
                Text(
                    text = t("Nenhuma zona selecionada (0 zonas visíveis).", "No zones selected (0 zones visible)."),
                    color = Color(0xFFF59E0B),
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
internal fun getModuleLabel(key: String): String = when (key) {
    "cozinha" -> t("Cozinha (KDS)", "Kitchen (KDS)")
    "mesas" -> t("Mesas / Garçom", "Tables / Waiter")
    "caixa" -> t("Caixa / Pagamentos", "Till / Payments")
    "delivery" -> t("Delivery", "Delivery")
    "reservas" -> t("Reservas", "Bookings")
    "relatorios" -> t("Relatórios", "Reports")
    "estoque" -> t("Estoque (Contagem & Entregas)", "Stock (Counts & Receiving)")
    "compras" -> t("Compras (Pedidos PO & Custos)", "Purchasing (POs & Costs)")
    "hospitality" -> t("Hospitality & Eventos B2B", "Hospitality & B2B Catering")
    else -> key
}

@Composable
internal fun getPerfilLabel(perfil: String): String = when (perfil) {
    "admin" -> t("Administrador", "Admin")
    "gerente" -> t("Gerente", "Manager")
    "cheff" -> t("Cozinha", "Kitchen")
    "garcom" -> t("Garçom", "Waiter")
    "caixa" -> t("Caixa", "Till")
    "entregador" -> t("Entregador", "Courier")
    "colaborador" -> t("Colaborador", "Staff")
    "cliente_mesa" -> t("Mesa", "Table")
    else -> perfil
}

private fun getPerfilColor(perfil: String): Color = when (perfil) {
    "admin" -> Color(0xFFE91E63)
    "gerente" -> Color(0xFFFF6B35)
    "cheff" -> Color(0xFFFF9800)
    "garcom" -> Color(0xFF4CAF50)
    "caixa" -> Color(0xFF2196F3)
    "entregador" -> Color(0xFFFF5722)
    "colaborador" -> Color(0xFF0284C7)
    else -> Color.Gray
}

private fun getPerfilIcon(perfil: String): ImageVector = when (perfil) {
    "admin" -> Icons.Default.AdminPanelSettings
    "gerente" -> Icons.Default.SupervisorAccount
    "cheff" -> Icons.Default.Restaurant
    "garcom" -> Icons.Default.RoomService
    "caixa" -> Icons.Default.PointOfSale
    "entregador" -> Icons.Default.DeliveryDining
    "colaborador" -> Icons.Default.Badge
    else -> Icons.Default.Person
}
