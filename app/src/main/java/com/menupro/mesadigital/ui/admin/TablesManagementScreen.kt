package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.t
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.compose.material.icons.automirrored.filled.ArrowBack

data class TableDto(
    val id: String = "",
    val numero: Int = 0,
    val capacidade: Int = 4,
    val localizacao: String = "",
    val status: String = "livre",
    val qrCode: String = "",
    val ativa: Boolean = true
)

data class TablesUiState(
    val tables: List<TableDto> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val showAddDialog: Boolean = false,
    val showEditDialog: Boolean = false,
    val selectedTable: TableDto? = null,
    val pendingFreeTable: TableDto? = null,
    val pendingFreeMessage: String? = null
)

@HiltViewModel
class TablesViewModel @Inject constructor(
    private val apiClient: ApiClient
) : ViewModel() {
    
    private val _uiState = MutableStateFlow(TablesUiState())
    val uiState: StateFlow<TablesUiState> = _uiState.asStateFlow()
    
    init {
        loadTables()
    }
    
    fun loadTables() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val response = apiClient.getTables()
                if (response.success) {
                    val tables = response.data?.map { t ->
                        TableDto(
                            id = t.id,
                            numero = t.numero,
                            capacidade = t.capacidade,
                            localizacao = t.localizacao,
                            status = t.status,
                            qrCode = t.qrCode,
                            ativa = t.ativa
                        )
                    } ?: emptyList()
                    _uiState.value = _uiState.value.copy(
                        tables = tables,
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
    
    fun showEditDialog(table: TableDto) {
        _uiState.value = _uiState.value.copy(showEditDialog = true, selectedTable = table)
    }
    
    fun hideEditDialog() {
        _uiState.value = _uiState.value.copy(showEditDialog = false, selectedTable = null)
    }
    
    fun createTable(numero: Int, capacidade: Int, localizacao: String) {
        timber.log.Timber.d("createTable called: numero=$numero, capacidade=$capacidade, localizacao=$localizacao")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                timber.log.Timber.d("Calling apiClient.createTable...")
                val response = apiClient.createTable(numero, capacidade, localizacao)
                timber.log.Timber.d("createTable response: success=${response.success}, message=${response.message}, error=${response.error}")
                if (response.success) {
                    timber.log.Timber.d("Table created successfully, hiding dialog and reloading")
                    hideAddDialog()
                    loadTables()
                } else {
                    timber.log.Timber.e("Failed to create table: ${response.message ?: response.error}")
                    _uiState.value = _uiState.value.copy(error = response.message ?: response.error, isLoading = false)
                }
            } catch (e: Exception) {
                timber.log.Timber.e(e, "Exception creating table")
                _uiState.value = _uiState.value.copy(error = e.message, isLoading = false)
            }
        }
    }
    
    fun updateTable(id: String, numero: Int, capacidade: Int, localizacao: String, ativa: Boolean) {
        timber.log.Timber.d("updateTable called: id=$id, numero=$numero, capacidade=$capacidade, localizacao=$localizacao, ativa=$ativa")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                timber.log.Timber.d("Calling apiClient.updateTable...")
                val response = apiClient.updateTable(id, numero, capacidade, localizacao, ativa)
                timber.log.Timber.d("updateTable response: success=${response.success}, message=${response.message}, error=${response.error}")
                if (response.success) {
                    timber.log.Timber.d("Table updated successfully, hiding dialog and reloading")
                    hideEditDialog()
                    loadTables()
                } else {
                    timber.log.Timber.e("Failed to update table: ${response.message ?: response.error}")
                    _uiState.value = _uiState.value.copy(error = response.message ?: response.error, isLoading = false)
                }
            } catch (e: Exception) {
                timber.log.Timber.e(e, "Exception updating table")
                _uiState.value = _uiState.value.copy(error = e.message, isLoading = false)
            }
        }
    }
    
    fun deleteTable(id: String) {
        viewModelScope.launch {
            try {
                val response = apiClient.deleteTable(id)
                if (response.success) {
                    loadTables()
                } else {
                    _uiState.value = _uiState.value.copy(error = response.message)
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e.message)
            }
        }
    }
    
    fun freeTable(table: TableDto) {
        viewModelScope.launch {
            try {
                val response = apiClient.updateTableStatus(table.id, "livre")
                if (response.success) {
                    loadTables()
                } else {
                    val errMsg = response.error ?: response.message ?: AppLocaleManager.t("Erro ao liberar mesa", "Failed to free table")
                    if (errMsg.contains("pedido(s) em aberto", ignoreCase = true) ||
                        errMsg.contains("Liberar com Pendência", ignoreCase = true)
                    ) {
                        _uiState.value = _uiState.value.copy(
                            pendingFreeTable = table,
                            pendingFreeMessage = errMsg
                        )
                    } else {
                        _uiState.value = _uiState.value.copy(error = errMsg)
                    }
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e.message)
            }
        }
    }

    fun freeTableWithPending(tableId: String, motivo: String) {
        viewModelScope.launch {
            try {
                val response = apiClient.freeTableWithPending(tableId, motivo)
                _uiState.value = _uiState.value.copy(pendingFreeTable = null, pendingFreeMessage = null)
                if (response.success) {
                    loadTables()
                } else {
                    _uiState.value = _uiState.value.copy(
                        error = response.error ?: response.message ?: AppLocaleManager.t("Erro ao liberar mesa com pendência", "Failed to free table with pending bill")
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    pendingFreeTable = null,
                    pendingFreeMessage = null,
                    error = e.message
                )
            }
        }
    }

    fun dismissPendingFreeDialog() {
        _uiState.value = _uiState.value.copy(pendingFreeTable = null, pendingFreeMessage = null)
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TablesManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: TablesViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("Gerenciar Mesas", "Manage Tables")) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadTables() }) {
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
            } else if (uiState.tables.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Default.TableBar,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = Color.White.copy(alpha = 0.5f)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(t("Nenhuma mesa cadastrada", "No tables registered"), color = Color.White.copy(alpha = 0.7f))
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 150.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(uiState.tables) { table ->
                        TableCard(
                            table = table,
                            onEdit = { viewModel.showEditDialog(table) },
                            onFree = { viewModel.freeTable(table) },
                            onDelete = { viewModel.deleteTable(table.id) }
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
        AddTableDialog(
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.hideAddDialog() },
            onConfirm = { numero, capacidade, localizacao ->
                viewModel.createTable(numero, capacidade, localizacao)
            }
        )
    }
    
    if (uiState.showEditDialog && uiState.selectedTable != null) {
        EditTableDialog(
            table = uiState.selectedTable!!,
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.hideEditDialog() },
            onConfirm = { numero, capacidade, localizacao, ativa ->
                viewModel.updateTable(uiState.selectedTable!!.id, numero, capacidade, localizacao, ativa)
            }
        )
    }

    uiState.pendingFreeTable?.let { table ->
        val defaultMotivo = t("Cliente saiu sem pagar", "Customer left without paying")
        var motivo by remember(table.id) { mutableStateOf(defaultMotivo) }
        AlertDialog(
            onDismissRequest = { viewModel.dismissPendingFreeDialog() },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFFF9800))
                    Spacer(Modifier.width(8.dp))
                    Text(t("Mesa ${table.numero} com Pendência", "Table ${table.numero} Pending Bill"), color = Color.White)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        uiState.pendingFreeMessage ?: t("Esta mesa possui pedidos aguardando pagamento.", "This table has orders awaiting payment."),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 13.sp
                    )
                    Text(
                        t(
                            "Ao liberar com pendência, a mesa fica livre para o próximo cliente e a conta segue em destaque vermelho no Caixa e no Gerente.",
                            "Freeing with a pending bill makes the table available for the next customer whilst keeping the bill highlighted in red on the Till and Manager screens."
                        ),
                        color = Color(0xFFFFCC80),
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = motivo,
                        onValueChange = { motivo = it },
                        label = { Text(t("Motivo", "Reason")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.freeTableWithPending(
                            table.id,
                            motivo.ifBlank { AppLocaleManager.t("Cliente saiu sem pagar", "Customer left without paying") }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF44336))
                ) {
                    Text(t("Liberar c/ Pendência", "Free w/ Pending"), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissPendingFreeDialog() }) {
                    Text(t("Cancelar", "Cancel"), color = Color.Gray)
                }
            }
        )
    }
}

@Composable
private fun TableCard(
    table: TableDto,
    onEdit: () -> Unit,
    onFree: () -> Unit,
    onDelete: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    
    val statusColor = when (table.status) {
        "livre" -> Color(0xFF4CAF50)
        "ocupada" -> Color(0xFFFF9800)
        "reservada" -> Color(0xFF2196F3)
        "conta_pedida" -> Color(0xFFE91E63)
        else -> Color.Gray
    }
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (table.ativa) Color.White.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.05f)
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Table number
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(statusColor.copy(alpha = 0.2f), RoundedCornerShape(32.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${table.numero}",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
            }
            
            Spacer(modifier = Modifier.height(12.dp))
            
            // Status badge
            val statusLabel = when (table.status) {
                "livre" -> t("LIVRE", "FREE")
                "ocupada" -> t("OCUPADA", "OCCUPIED")
                "reservada" -> t("RESERVADA", "RESERVED")
                "conta_pedida" -> t("CONTA PEDIDA", "BILL REQUESTED")
                else -> table.status.uppercase()
            }
            Text(
                text = statusLabel,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = statusColor,
                modifier = Modifier
                    .background(statusColor.copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            
            Spacer(modifier = Modifier.height(8.dp))
            
            // Info
            Text(
                text = t("${table.capacidade} lugares", "${table.capacidade} seats"),
                fontSize = 14.sp,
                color = Color.White.copy(alpha = 0.8f)
            )
            Text(
                text = table.localizacao,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.5f)
            )
            
            if (!table.ativa) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = t("INATIVA", "INACTIVE"),
                    fontSize = 10.sp,
                    color = Color.Red
                )
            }
            
            Spacer(modifier = Modifier.height(12.dp))
            
            // Actions
            if (table.status != "livre") {
                TextButton(
                    onClick = onFree,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF4CAF50), modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(t("Liberar", "Free"), color = Color(0xFF4CAF50), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Row {
                IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = t("Editar", "Edit"), tint = Color(0xFFFF6B35), modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { showDeleteConfirm = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = t("Excluir", "Delete"), tint = Color.Red, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
    
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(t("Confirmar exclusão", "Confirm deletion")) },
            text = { Text(t("Deseja realmente excluir a Mesa ${table.numero}?", "Are you sure you want to delete Table ${table.numero}?")) },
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
private fun AddTableDialog(
    isLoading: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (numero: Int, capacidade: Int, localizacao: String) -> Unit
) {
    var numero by remember { mutableStateOf("") }
    var capacidade by remember { mutableStateOf("4") }
    val defaultLocation = t("Salão Principal", "Main Room")
    var localizacao by remember { mutableStateOf(defaultLocation) }
    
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
        title = { Text(t("Nova Mesa", "New Table"), color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = numero,
                    onValueChange = { numero = it.filter { c -> c.isDigit() } },
                    label = { Text(t("Número da Mesa", "Table Number")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
                OutlinedTextField(
                    value = capacidade,
                    onValueChange = { capacidade = it.filter { c -> c.isDigit() } },
                    label = { Text(t("Capacidade (lugares)", "Capacity (seats)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
                OutlinedTextField(
                    value = localizacao,
                    onValueChange = { localizacao = it },
                    label = { Text(t("Localização", "Location")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { 
                    onConfirm(
                        numero.toIntOrNull() ?: 0, 
                        capacidade.toIntOrNull() ?: 4, 
                        localizacao
                    ) 
                },
                enabled = numero.isNotBlank() && !isLoading,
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

@Composable
private fun EditTableDialog(
    table: TableDto,
    isLoading: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (numero: Int, capacidade: Int, localizacao: String, ativa: Boolean) -> Unit
) {
    var numero by remember { mutableStateOf(table.numero.toString()) }
    var capacidade by remember { mutableStateOf(table.capacidade.toString()) }
    var localizacao by remember { mutableStateOf(table.localizacao) }
    var ativa by remember { mutableStateOf(table.ativa) }
    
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
        title = { Text(t("Editar Mesa ${table.numero}", "Edit Table ${table.numero}"), color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = numero,
                    onValueChange = { numero = it.filter { c -> c.isDigit() } },
                    label = { Text(t("Número da Mesa", "Table Number")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
                OutlinedTextField(
                    value = capacidade,
                    onValueChange = { capacidade = it.filter { c -> c.isDigit() } },
                    label = { Text(t("Capacidade (lugares)", "Capacity (seats)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
                OutlinedTextField(
                    value = localizacao,
                    onValueChange = { localizacao = it },
                    label = { Text(t("Localização", "Location")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = textFieldColors,
                    enabled = !isLoading
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Ativa", "Active"), color = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = ativa, 
                        onCheckedChange = { if (!isLoading) ativa = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color(0xFFFF6B35)
                        ),
                        enabled = !isLoading
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { 
                    onConfirm(
                        numero.toIntOrNull() ?: table.numero,
                        capacidade.toIntOrNull() ?: table.capacidade,
                        localizacao,
                        ativa
                    )
                },
                enabled = numero.isNotBlank() && !isLoading,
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
