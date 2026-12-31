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
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.t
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
                    error = resResp.error ?: AppLocaleManager.t("Erro ao carregar reservas", "Failed to load bookings")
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
                    successMessage = resp.message ?: AppLocaleManager.t("Reserva salva!", "Booking saved!")
                )
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao salvar reserva", "Failed to save booking")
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
                    successMessage = resp.message ?: AppLocaleManager.t("Status atualizado!", "Status updated!")
                )
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao atualizar status", "Failed to update status")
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
    onNavigateToCashier: (() -> Unit)? = null,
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

    val filtros = listOf(
        "hoje" to t("Hoje", "Today"),
        "proximas" to t("Próximas", "Upcoming"),
        "todas" to t("Todas", "All")
    )
    val statuses = listOf(
        null to t("Todas", "All"),
        "confirmada" to t("Confirmadas", "Confirmed"),
        "em_andamento" to t("Em Andamento", "In Progress"),
        "concluida" to t("Concluídas", "Completed"),
        "cancelada" to t("Canceladas", "Cancelled"),
        "nao_compareceu" to t("Não Compareceu", "No-Show")
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Reservas", "Bookings"), fontWeight = FontWeight.Bold)
                        Text(t("Agenda de mesas e check-in", "Table bookings and check-in"), fontSize = 12.sp, color = Color.Gray)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    if (onNavigateToCashier != null) {
                        TextButton(onClick = onNavigateToCashier) {
                            Icon(Icons.Default.PointOfSale, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(t("Caixa", "Till"), color = Color(0xFF10B981), fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(onClick = { viewModel.loadAll(busca = searchInput) }) {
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
            ExtendedFloatingActionButton(
                onClick = { viewModel.openCreateDialog() },
                containerColor = Color(0xFFFF6B35),
                contentColor = Color.White,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(t("Nova Reserva", "New Booking"), fontWeight = FontWeight.Bold) }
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
                    placeholder = { Text(t("Buscar nome, telefone ou mesa", "Search name, phone or table"), fontSize = 12.sp) },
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
                        Text(t("Nenhuma reserva encontrada.", "No bookings found."), color = Color.Gray)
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
                            onNoShow = {
                                viewModel.changeStatus(
                                    reserva.id,
                                    "nao_compareceu",
                                    reserva.mesaId,
                                    AppLocaleManager.t("Cliente não compareceu", "Customer did not show up")
                                )
                            },
                            onCancel = {
                                viewModel.changeStatus(
                                    reserva.id,
                                    "cancelada",
                                    reserva.mesaId,
                                    AppLocaleManager.t("Cancelada pela equipe", "Cancelled by staff")
                                )
                            }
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
        "confirmada" -> t("CONFIRMADA", "CONFIRMED") to Color(0xFF2196F3)
        "em_andamento" -> t("EM ANDAMENTO", "IN PROGRESS") to Color(0xFF4CAF50)
        "concluida" -> t("CONCLUÍDA", "COMPLETED") to Color(0xFF9E9E9E)
        "cancelada" -> t("CANCELADA", "CANCELLED") to Color(0xFFF44336)
        "nao_compareceu" -> t("NÃO COMPARECEU", "NO-SHOW") to Color(0xFFFF9800)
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
                                t("Mesa $num", "Table $num"),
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
                    append(
                        t(
                            "${reserva.quantidadePessoas} pessoa(s) • Tel: ${reserva.telefone}",
                            "${reserva.quantidadePessoas} guest(s) • Tel: ${reserva.telefone}"
                        )
                    )
                    if (!reserva.ocasiao.isNullOrBlank()) append(" • ${reserva.ocasiao}")
                },
                color = Color.LightGray,
                fontSize = 13.sp
            )

            if (!reserva.observacoes.isNullOrBlank()) {
                Text(t("Obs: ${reserva.observacoes}", "Notes: ${reserva.observacoes}"), color = Color(0xFFFFCC80), fontSize = 12.sp)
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
                        Text(t("Editar", "Edit"), color = Color.LightGray)
                    }
                    TextButton(onClick = onNoShow) {
                        Text(t("Não compareceu", "No-show"), color = Color(0xFFFFB74D))
                    }
                    TextButton(onClick = onCancel) {
                        Text(t("Cancelar", "Cancel"), color = Color(0xFFFF5252))
                    }
                    Button(
                        onClick = onCheckIn,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(t("Check-in", "Check in"), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                } else if (reserva.status == "em_andamento") {
                    Button(
                        onClick = onComplete,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3))
                    ) {
                        Text(t("Concluir Reserva", "Complete Booking"), color = Color.White, fontWeight = FontWeight.Bold)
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
        tables.firstOrNull { it.id == id }?.let {
            t("Mesa ${it.numero} (${it.capacidade} lug.)", "Table ${it.numero} (${it.capacidade} seats)")
        }
    } ?: t("Definir na chegada", "Assign on arrival")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (editing == null) t("Nova Reserva", "New Booking") else t("Editar Reserva", "Edit Booking"),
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
                    label = { Text(t("Nome do Cliente *", "Guest Name *")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = telefone,
                    onValueChange = { telefone = it },
                    label = { Text(t("Telefone / WhatsApp *", "Phone / WhatsApp *")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = dateText == today.toString(),
                        onClick = { dateText = today.toString() },
                        label = { Text(t("Hoje", "Today")) }
                    )
                    FilterChip(
                        selected = dateText == today.plusDays(1).toString(),
                        onClick = { dateText = today.plusDays(1).toString() },
                        label = { Text(t("Amanhã", "Tomorrow")) }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dateText,
                        onValueChange = { dateText = it },
                        label = { Text(t("Data (AAAA-MM-DD)", "Date (YYYY-MM-DD)")) },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = timeText,
                        onValueChange = { timeText = it },
                        label = { Text(t("Hora (HH:mm)", "Time (HH:mm)")) },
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
                    Text(t("Pessoas:", "Guests:"), color = Color.White, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalIconButton(onClick = { pessoas = (pessoas - 1).coerceAtLeast(1) }) {
                            Icon(Icons.Default.Remove, contentDescription = t("Menos", "Less"))
                        }
                        Text("$pessoas", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        FilledTonalIconButton(onClick = { pessoas = (pessoas + 1).coerceAtMost(30) }) {
                            Icon(Icons.Default.Add, contentDescription = t("Mais", "More"))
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
                        label = { Text(t("Mesa (opcional)", "Table (optional)")) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = tableDropdownExpanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true).fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = tableDropdownExpanded,
                        onDismissRequest = { tableDropdownExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(t("Definir na chegada", "Assign on arrival")) },
                            onClick = { selectedMesaId = null; tableDropdownExpanded = false }
                        )
                        tables.forEach { table ->
                            val statusText = when (table.status) {
                                "livre" -> t("livre", "available")
                                "ocupada" -> t("ocupada", "occupied")
                                "aguardando" -> t("aguardando", "waiting")
                                "conta_pedida" -> t("conta pedida", "bill requested")
                                "reservada" -> t("reservada", "reserved")
                                else -> table.status
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        t(
                                            "Mesa ${table.numero} • ${table.capacidade} lug. ($statusText)",
                                            "Table ${table.numero} • ${table.capacidade} seats ($statusText)"
                                        )
                                    )
                                },
                                onClick = { selectedMesaId = table.id; tableDropdownExpanded = false }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = ocasiao,
                    onValueChange = { ocasiao = it },
                    label = { Text(t("Ocasião (ex.: Aniversário)", "Occasion (e.g. Birthday)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = observacoes,
                    onValueChange = { observacoes = it },
                    label = { Text(t("Observações", "Notes")) },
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
                Text(t("Salvar Reserva", "Save Booking"), color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isLoading) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

