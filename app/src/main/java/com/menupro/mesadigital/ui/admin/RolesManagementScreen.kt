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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import com.menupro.mesadigital.network.CargoApi
import com.menupro.mesadigital.network.StockZoneApi
import com.menupro.mesadigital.network.UpsertCargoRequestBody
import com.menupro.mesadigital.ui.i18n.USER_ASSIGNABLE_MODULES
import com.menupro.mesadigital.ui.i18n.defaultUserModulesForRole
import com.menupro.mesadigital.ui.i18n.t
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RolesUiState(
    val cargos: List<CargoApi> = emptyList(),
    val zones: List<StockZoneApi> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
    val showEditor: Boolean = false,
    val editingCargo: CargoApi? = null
)

@HiltViewModel
class RolesViewModel @Inject constructor(
    private val apiClient: ApiClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(RolesUiState())
    val uiState: StateFlow<RolesUiState> = _uiState.asStateFlow()

    init {
        loadRoles()
    }

    fun loadRoles() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val cargosResp = apiClient.getCargos()
                val zonesList = runCatching { apiClient.getStockZones().data ?: emptyList() }.getOrDefault(emptyList())
                if (cargosResp.success) {
                    _uiState.value = _uiState.value.copy(
                        cargos = cargosResp.data ?: emptyList(),
                        zones = zonesList,
                        isLoading = false
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        zones = zonesList,
                        error = cargosResp.error ?: cargosResp.message,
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

    fun openNewDialog() {
        _uiState.value = _uiState.value.copy(showEditor = true, editingCargo = null)
    }

    fun openEditDialog(cargo: CargoApi) {
        _uiState.value = _uiState.value.copy(showEditor = true, editingCargo = cargo)
    }

    fun closeEditor() {
        _uiState.value = _uiState.value.copy(showEditor = false, editingCargo = null)
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun saveCargo(existingId: String?, body: UpsertCargoRequestBody) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null)
            try {
                val resp = if (existingId == null) {
                    apiClient.createCargo(body)
                } else {
                    apiClient.updateCargo(existingId, body)
                }
                if (resp.success) {
                    _uiState.value = _uiState.value.copy(isSaving = false, showEditor = false, editingCargo = null)
                    loadRoles()
                } else {
                    _uiState.value = _uiState.value.copy(
                        isSaving = false,
                        error = resp.error ?: resp.message
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isSaving = false, error = e.message)
            }
        }
    }

    fun deleteCargo(cargoId: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null)
            try {
                val resp = apiClient.deleteCargo(cargoId)
                if (resp.success) {
                    _uiState.value = _uiState.value.copy(isSaving = false)
                    loadRoles()
                } else {
                    _uiState.value = _uiState.value.copy(
                        isSaving = false,
                        error = resp.error ?: resp.message
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isSaving = false, error = e.message)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RolesManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: RolesViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Cargos & Funções", "Roles & Positions"), fontWeight = FontWeight.Bold)
                        Text(
                            t("Defina módulos e zonas padrão por cargo", "Define default modules and zones per role"),
                            fontSize = 12.sp,
                            color = Color.LightGray
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadRoles() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"), tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.openNewDialog() },
                containerColor = Color(0xFFFF6B35)
            ) {
                Icon(Icons.Default.Add, contentDescription = t("Novo Cargo", "New Role"), tint = Color.White)
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1A1A), Color(0xFF121212))))
                .padding(padding)
        ) {
            if (uiState.isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = Color(0xFFFF6B35))
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(uiState.cargos, key = { it.id }) { cargo ->
                        CargoCard(
                            cargo = cargo,
                            onEdit = { viewModel.openEditDialog(cargo) },
                            onDelete = { viewModel.deleteCargo(cargo.id) }
                        )
                    }
                }
            }

            if (uiState.error != null) {
                Snackbar(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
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

    if (uiState.showEditor) {
        CargoEditorDialog(
            initial = uiState.editingCargo,
            zones = uiState.zones,
            isSaving = uiState.isSaving,
            onDismiss = { viewModel.closeEditor() },
            onSave = { body -> viewModel.saveCargo(uiState.editingCargo?.id, body) }
        )
    }
}

@Composable
private fun CargoCard(
    cargo: CargoApi,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val isProtectedAdmin = cargo.slug == "admin" || cargo.perfilBase == "admin"
    val enabledModules = USER_ASSIGNABLE_MODULES.filter { cargo.modulosPermitidos[it] == true }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(cargo.nome, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(
                            text = if (cargo.sistema) t("SISTEMA", "SYSTEM") else t("PERSONALIZADO", "CUSTOM"),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (cargo.sistema) Color(0xFF38BDF8) else Color(0xFFFF8A65),
                            modifier = Modifier
                                .background(
                                    (if (cargo.sistema) Color(0xFF0284C7) else Color(0xFFFF6B35)).copy(alpha = 0.2f),
                                    RoundedCornerShape(4.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        Text(
                            text = t("${cargo.usuariosCount} usuário(s)", "${cargo.usuariosCount} user(s)"),
                            fontSize = 10.sp,
                            color = Color.LightGray,
                            modifier = Modifier
                                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (!cargo.descricao.isNullOrBlank()) {
                        Text(cargo.descricao, fontSize = 12.sp, color = Color.LightGray)
                    }
                    Text(
                        text = if (cargo.sistema) t("Padrão: ${getPerfilLabel(cargo.perfilBase)}", "System: ${getPerfilLabel(cargo.perfilBase)}")
                        else if (cargo.perfilBase == "gerente") t("Nível: Gerência", "Level: Management")
                        else t("Nível: Colaborador", "Level: Operational Staff"),
                        fontSize = 12.sp,
                        color = Color(0xFF9CA3AF)
                    )
                }

                if (isProtectedAdmin) {
                    IconButton(onClick = {}, enabled = false) {
                        Icon(Icons.Default.Lock, contentDescription = t("Protegido", "Protected"), tint = Color.Gray)
                    }
                } else {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = t("Editar", "Edit"), tint = Color(0xFFFF6B35))
                    }
                    if (!cargo.sistema) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Default.Delete, contentDescription = t("Excluir", "Delete"), tint = Color(0xFFEF4444))
                        }
                    }
                }
            }

            if (enabledModules.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    enabledModules.forEach { modKey ->
                        val label = if (modKey == "estoque") {
                            when {
                                cargo.perfilBase == "admin" || cargo.perfilBase == "gerente" || "*" in cargo.estoqueZonasPermitidas ->
                                    t("Estoque (Todas)", "Stock (All)")
                                cargo.estoqueZonasPermitidas.isEmpty() ->
                                    t("Estoque (0 zonas)", "Stock (0 zones)")
                                else ->
                                    t("Estoque (${cargo.estoqueZonasPermitidas.size}Z)", "Stock (${cargo.estoqueZonasPermitidas.size}Z)")
                            }
                        } else {
                            getModuleLabel(modKey)
                        }
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            color = if (modKey == "estoque") Color(0xFF38BDF8) else Color(0xFFD1D5DB),
                            modifier = Modifier
                                .background(
                                    if (modKey == "estoque") Color(0xFF0284C7).copy(alpha = 0.18f)
                                    else Color.White.copy(alpha = 0.08f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(t("Excluir Cargo", "Delete Role")) },
            text = {
                Text(
                    t(
                        "Deseja remover o cargo \"${cargo.nome}\"? Usuários vinculados manterão suas permissões atuais.",
                        "Delete role \"${cargo.nome}\"? Assigned users will keep their current permissions."
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text(t("Excluir", "Delete"), color = Color(0xFFEF4444))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(t("Cancelar", "Cancel"))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CargoEditorDialog(
    initial: CargoApi?,
    zones: List<StockZoneApi>,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (UpsertCargoRequestBody) -> Unit
) {
    var nome by remember(initial) { mutableStateOf(initial?.nome ?: "") }
    var descricao by remember(initial) { mutableStateOf(initial?.descricao ?: "") }
    val isSystemNonAdmin = initial?.sistema == true
    var perfilBase by remember(initial) { mutableStateOf(initial?.perfilBase ?: "colaborador") }
    var isManagerTier by remember(initial) { mutableStateOf(initial?.perfilBase == "gerente") }
    var recebeGorjeta by remember(initial) { mutableStateOf(initial?.recebeGorjetaPadrao ?: false) }
    var modulosPermitidos by remember(initial) {
        mutableStateOf(
            if (initial != null && initial.modulosPermitidos.isNotEmpty()) initial.modulosPermitidos
            else defaultUserModulesForRole("colaborador", false)
        )
    }
    var selectedZones by remember(initial) { mutableStateOf(initial?.estoqueZonasPermitidas ?: emptyList()) }
    var aplicarNosUsuarios by remember(initial) { mutableStateOf(true) }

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
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = {
            Text(
                if (initial == null) t("Novo Cargo / Função", "New Role / Position") else t("Editar Cargo", "Edit Role"),
                color = Color.White
            )
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nome,
                    onValueChange = { nome = it },
                    label = { Text(t("Nome do cargo (ex.: Barista, Kitchen Porter)", "Role name (e.g. Barista, Kitchen Porter)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isSaving
                )
                OutlinedTextField(
                    value = descricao,
                    onValueChange = { descricao = it },
                    label = { Text(t("Descrição (opcional)", "Description (optional)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isSaving
                )
                if (isSystemNonAdmin) {
                    Text(
                        text = t("Cargo padrão do sistema (${getPerfilLabel(perfilBase)})", "System starter role (${getPerfilLabel(perfilBase)})"),
                        color = Color(0xFF38BDF8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(t("Nível de Gerência", "Management level"), color = Color.White, fontSize = 14.sp)
                            Text(
                                t(
                                    "Desligado = colaborador operacional (só vê os módulos marcados abaixo)",
                                    "Off = operational staff (only sees modules toggled below)"
                                ),
                                color = Color.LightGray,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = isManagerTier,
                            onCheckedChange = { next ->
                                if (!isSaving) {
                                    isManagerTier = next
                                    perfilBase = if (next) "gerente" else "colaborador"
                                    if (next) {
                                        modulosPermitidos = modulosPermitidos.toMutableMap().apply { put("estoque", true) }
                                        selectedZones = listOf("*")
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFFFF6B35)),
                            enabled = !isSaving
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(t("Recebe gorjeta por padrão", "Receives tips by default"), color = Color.White)
                    Switch(
                        checked = recebeGorjeta,
                        onCheckedChange = { if (!isSaving) recebeGorjeta = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF4CAF50)),
                        enabled = !isSaving
                    )
                }

                UserModulesAndZonesEditor(
                    perfil = perfilBase,
                    modulosPermitidos = modulosPermitidos,
                    zones = zones,
                    selectedZones = selectedZones,
                    enabled = !isSaving,
                    onToggleModule = { modKey, nextVal ->
                        modulosPermitidos = modulosPermitidos.toMutableMap().apply { put(modKey, nextVal) }
                    },
                    onZonesChange = { selectedZones = it }
                )

                if (initial != null) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            t("Aplicar nos funcionários deste cargo", "Apply changes to current staff"),
                            color = Color.White,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = aplicarNosUsuarios,
                            onCheckedChange = { if (!isSaving) aplicarNosUsuarios = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFFFF6B35)),
                            enabled = !isSaving
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalZones = if (perfilBase == "gerente") listOf("*") else selectedZones
                    onSave(
                        UpsertCargoRequestBody(
                            nome = nome.trim(),
                            descricao = descricao.trim().takeIf { it.isNotEmpty() },
                            perfilBase = perfilBase,
                            modulosPermitidos = modulosPermitidos,
                            estoqueZonasPermitidas = finalZones,
                            recebeGorjetaPadrao = recebeGorjeta,
                            aplicarNosUsuarios = aplicarNosUsuarios
                        )
                    )
                },
                enabled = nome.isNotBlank() && !isSaving,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text(t("Salvar", "Save"), color = Color.White)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

