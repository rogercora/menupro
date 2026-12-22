package com.menupro.mesadigital.ui.reservations

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CriarReservaBody
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.ReservaApi
import com.menupro.mesadigital.network.TableApi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class ReservationsUiState(
    val isLoading: Boolean = false,
    val selectedFiltro: String = "hoje",
    val selectedStatus: String? = null,
    val searchQuery: String = "",
    val reservas: List<ReservaApi> = emptyList(),
    val tables: List<TableApi> = emptyList(),
    val showFormDialog: Boolean = false,
    val editingReserva: ReservaApi? = null,
    val successMessage: String? = null,
    val error: String? = null
)

@HiltViewModel
class ReservationsViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReservationsUiState())
    val uiState: StateFlow<ReservationsUiState> = _uiState.asStateFlow()

    init {
        loadAll()
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                if (event.type in setOf("reservation_updated", "table_status_updated")) {
                    loadAll()
                }
            }
        }
    }

    fun loadAll(
        filtro: String = _uiState.value.selectedFiltro,
        status: String? = _uiState.value.selectedStatus,
        busca: String = _uiState.value.searchQuery
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                selectedFiltro = filtro,
                selectedStatus = status,
                searchQuery = busca,
                error = null
            )
            val (resResp, tablesResp) = coroutineScope {
                val r = async {
                    apiClient.getReservations(
                        filtro = filtro,
                        status = status,
                        busca = busca.trim().takeIf { it.isNotBlank() }
                    )
                }
                val t = async { apiClient.getTables() }
                r.await() to t.await()
            }
            if (resResp.success) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    reservas = resResp.data.orEmpty(),
                    tables = tablesResp.data.orEmpty().filter { it.ativa }.sortedBy { it.numero }
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    tables = tablesResp.data.orEmpty().filter { it.ativa }.sortedBy { it.numero },
                    error = resResp.error ?: "Erro ao carregar reservas"
                )
            }
        }
    }

    fun openCreateDialog() {
        _uiState.value = _uiState.value.copy(showFormDialog = true, editingReserva = null)
    }

    fun openEditDialog(reserva: ReservaApi) {
        _uiState.value = _uiState.value.copy(showFormDialog = true, editingReserva = reserva)
    }

    fun closeFormDialog() {
        _uiState.value = _uiState.value.copy(showFormDialog = false, editingReserva = null)
    }

    fun saveReserva(body: CriarReservaBody, editingId: String?) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = if (editingId == null) {
                apiClient.createReservation(body)
            } else {
                apiClient.updateReservation(editingId, body)
            }
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    showFormDialog = false,
                    editingReserva = null,
                    successMessage = resp.message ?: "Reserva salva!"
                )
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: "Erro ao salvar reserva"
                )
            }
        }
    }

    fun changeStatus(id: String, newStatus: String, mesaId: String? = null, motivo: String? = null) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.updateReservationStatus(id, newStatus, mesaId, motivo)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    successMessage = resp.message ?: "Status atualizado!"
                )
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: "Erro ao atualizar status"
                )
            }
        }
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(successMessage = null, error = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReservationsScreen(
    onNavigateBack: () -> Unit,
    viewModel: ReservationsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var searchInput by remember { mutableStateOf(uiState.searchQuery) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.error, uiState.successMessage) {
        uiState.successMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    val filtros = listOf("hoje" to "Hoje", "proximas" to "Próximas", "todas" to "Todas")
    val statuses = listOf(
        null to "Todas",
        "confirmada" to "Confirmadas",
        "em_andamento" to "Em Andamento",
        "concluida" to "Concluídas",
        "cancelada" to "Canceladas",
        "nao_compareceu" to "Não Compareceu"
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Reservas", fontWeight = FontWeight.Bold)
                        Text("Agenda de mesas e check-in", fontSize = 12.sp, color = Color.Gray)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadAll(busca = searchInput) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Atualizar")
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
            ExtendedFloatingActionButton(
                onClick = { viewModel.openCreateDialog() },
                containerColor = Color(0xFFFF6B35),
                contentColor = Color.White,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Nova Reserva", fontWeight = FontWeight.Bold) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1A1A), Color(0xFF121212))))
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1.2f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    filtros.forEach { (key, label) ->
                        FilterChip(
                            selected = uiState.selectedFiltro == key,
                            onClick = { viewModel.loadAll(filtro = key, busca = searchInput) },
                            label = { Text(label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = searchInput,
                    onValueChange = {
                        searchInput = it
                        viewModel.loadAll(busca = it)
                    },
                    placeholder = { Text("Buscar nome, telefone ou mesa", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                statuses.forEach { (key, label) ->
                    FilterChip(
                        selected = uiState.selectedStatus == key,
                        onClick = { viewModel.loadAll(status = key, busca = searchInput) },
                        label = { Text(label, fontSize = 12.sp) }
                    )
                }
            }

            if (uiState.isLoading && uiState.reservas.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color(0xFFFF6B35))
                }
            } else if (uiState.reservas.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.EventSeat, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(56.dp))
                        Text("Nenhuma reserva encontrada.", color = Color.Gray)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 84.dp)
                ) {
                    items(uiState.reservas, key = { it.id }) { reserva ->
                        ReservationCard(
                            reserva = reserva,
                            onEdit = { viewModel.openEditDialog(reserva) },
                            onCheckIn = { viewModel.changeStatus(reserva.id, "em_andamento", reserva.mesaId) },
                            onComplete = { viewModel.changeStatus(reserva.id, "concluida", reserva.mesaId) },
                            onNoShow = { viewModel.changeStatus(reserva.id, "nao_compareceu", reserva.mesaId, "Cliente não compareceu") },
                            onCancel = { viewModel.changeStatus(reserva.id, "cancelada", reserva.mesaId, "Cancelada pela equipe") }
                        )
                    }
                }
            }
        }
    }

    if (uiState.showFormDialog) {
        ReservationFormDialog(
            editing = uiState.editingReserva,
            tables = uiState.tables,
            isLoading = uiState.isLoading,
            onDismiss = { if (!uiState.isLoading) viewModel.closeFormDialog() },
            onSave = { body ->
                viewModel.saveReserva(body, uiState.editingReserva?.id)
            }
        )
    }
}

@Composable
private fun ReservationCard(
    reserva: ReservaApi,
    onEdit: () -> Unit,
    onCheckIn: () -> Unit,
    onComplete: () -> Unit,
    onNoShow: () -> Unit,
    onCancel: () -> Unit
) {
    val (statusLabel, statusColor) = when (reserva.status) {
        "confirmada" -> "CONFIRMADA" to Color(0xFF2196F3)
        "em_andamento" -> "EM ANDAMENTO" to Color(0xFF4CAF50)
        "concluida" -> "CONCLUÍDA" to Color(0xFF9E9E9E)
        "cancelada" -> "CANCELADA" to Color(0xFFF44336)
        "nao_compareceu" -> "NÃO COMPARECEU" to Color(0xFFFF9800)
        else -> reserva.status.uppercase() to Color.Gray
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(reserva.nomeCliente, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Surface(color = statusColor.copy(alpha = 0.22f), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            statusLabel,
                            color = statusColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    reserva.mesaNumero?.let { num ->
                        Surface(color = Color(0xFFFF6B35).copy(alpha = 0.2f), shape = RoundedCornerShape(6.dp)) {
                            Text(
                                "Mesa $num",
                                color = Color(0xFFFF6B35),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(reserva.dataHora, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }

            Text(
                buildString {
                    append("${reserva.quantidadePessoas} pessoa(s) • Tel: ${reserva.telefone}")
                    if (!reserva.ocasiao.isNullOrBlank()) append(" • ${reserva.ocasiao}")
                },
                color = Color.LightGray,
                fontSize = 13.sp
            )

            if (!reserva.observacoes.isNullOrBlank()) {
                Text("Obs: ${reserva.observacoes}", color = Color(0xFFFFCC80), fontSize = 12.sp)
            }
            if (!reserva.horaChegada.isNullOrBlank()) {
                Text("Check-in: ${reserva.horaChegada}", color = Color(0xFF81C784), fontSize = 11.sp)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (reserva.status == "confirmada") {
                    TextButton(onClick = onEdit) {
                        Text("Editar", color = Color.LightGray)
                    }
                    TextButton(onClick = onNoShow) {
                        Text("Não compareceu", color = Color(0xFFFFB74D))
                    }
                    TextButton(onClick = onCancel) {
                        Text("Cancelar", color = Color(0xFFFF5252))
                    }
                    Button(
                        onClick = onCheckIn,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Check-in", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                } else if (reserva.status == "em_andamento") {
                    Button(
                        onClick = onComplete,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3))
                    ) {
                        Text("Concluir Reserva", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReservationFormDialog(
    editing: ReservaApi?,
    tables: List<TableApi>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onSave: (CriarReservaBody) -> Unit
) {
    val today = remember { LocalDate.now() }
    val initialDate = remember(editing) { editing?.dataHoraIso?.substringBefore('T') ?: today.toString() }
    val initialTime = remember(editing) { editing?.dataHoraIso?.substringAfter('T', "19:00")?.take(5) ?: "19:00" }

    var nome by remember(editing) { mutableStateOf(editing?.nomeCliente.orEmpty()) }
    var telefone by remember(editing) { mutableStateOf(editing?.telefone.orEmpty()) }
    var dateText by remember(editing) { mutableStateOf(initialDate) }
    var timeText by remember(editing) { mutableStateOf(initialTime) }
    var pessoas by remember(editing) { mutableIntStateOf(editing?.quantidadePessoas ?: 2) }
    var ocasiao by remember(editing) { mutableStateOf(editing?.ocasiao.orEmpty()) }
    var observacoes by remember(editing) { mutableStateOf(editing?.observacoes.orEmpty()) }
    var selectedMesaId by remember(editing) { mutableStateOf(editing?.mesaId) }
    var tableDropdownExpanded by remember { mutableStateOf(false) }

    val selectedTableLabel = selectedMesaId?.let { id ->
        tables.firstOrNull { it.id == id }?.let { "Mesa ${it.numero} (${it.capacidade} lug.)" }
    } ?: "Definir na chegada"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (editing == null) "Nova Reserva" else "Editar Reserva",
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nome,
                    onValueChange = { nome = it },
                    label = { Text("Nome do Cliente *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = telefone,
                    onValueChange = { telefone = it },
                    label = { Text("Telefone / WhatsApp *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = dateText == today.toString(),
                        onClick = { dateText = today.toString() },
                        label = { Text("Hoje") }
                    )
                    FilterChip(
                        selected = dateText == today.plusDays(1).toString(),
                        onClick = { dateText = today.plusDays(1).toString() },
                        label = { Text("Amanhã") }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dateText,
                        onValueChange = { dateText = it },
                        label = { Text("Data (AAAA-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = timeText,
                        onValueChange = { timeText = it },
                        label = { Text("Hora (HH:mm)") },
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("12:00", "19:00", "20:00", "21:00").forEach { hr ->
                        FilterChip(
                            selected = timeText == hr,
                            onClick = { timeText = hr },
                            label = { Text(hr, fontSize = 11.sp) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pessoas:", color = Color.White, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalIconButton(onClick = { pessoas = (pessoas - 1).coerceAtLeast(1) }) {
                            Icon(Icons.Default.Remove, contentDescription = "Menos")
                        }
                        Text("$pessoas", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        FilledTonalIconButton(onClick = { pessoas = (pessoas + 1).coerceAtMost(30) }) {
                            Icon(Icons.Default.Add, contentDescription = "Mais")
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = tableDropdownExpanded,
                    onExpandedChange = { tableDropdownExpanded = !tableDropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedTableLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Mesa (opcional)") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = tableDropdownExpanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true).fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = tableDropdownExpanded,
                        onDismissRequest = { tableDropdownExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Definir na chegada") },
                            onClick = { selectedMesaId = null; tableDropdownExpanded = false }
                        )
                        tables.forEach { t ->
                            DropdownMenuItem(
                                text = { Text("Mesa ${t.numero} • ${t.capacidade} lug. (${t.status})") },
                                onClick = { selectedMesaId = t.id; tableDropdownExpanded = false }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = ocasiao,
                    onValueChange = { ocasiao = it },
                    label = { Text("Ocasião (ex.: Aniversário)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = observacoes,
                    onValueChange = { observacoes = it },
                    label = { Text("Observações") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        CriarReservaBody(
                            mesaId = selectedMesaId,
                            nomeCliente = nome.trim(),
                            telefone = telefone.trim(),
                            dataHoraIso = "${dateText.trim()}T${timeText.trim()}",
                            quantidadePessoas = pessoas,
                            ocasiao = ocasiao.trim().takeIf { it.isNotBlank() },
                            observacoes = observacoes.trim().takeIf { it.isNotBlank() }
                        )
                    )
                },
                enabled = nome.isNotBlank() && telefone.isNotBlank() && dateText.length == 10 && timeText.length == 5 && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                Text("Salvar Reserva", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isLoading) {
                Text("Cancelar", color = Color.Gray)
            }
        }
    )
}

