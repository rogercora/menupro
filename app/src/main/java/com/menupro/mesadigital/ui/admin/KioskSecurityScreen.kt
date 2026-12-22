package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.AlertaSegurancaApi
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.KioskConfigApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.ui.MainActivity
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.t
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class KioskSecurityUiState(
    val isLoading: Boolean = false,
    val config: KioskConfigApi? = null,
    val naoVistosCount: Int = 0,
    val alertas: List<AlertaSegurancaApi> = emptyList(),
    val showOnlyUnread: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

@HiltViewModel
class KioskSecurityViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient
) : ViewModel() {
    private val _uiState = MutableStateFlow(KioskSecurityUiState())
    val uiState: StateFlow<KioskSecurityUiState> = _uiState.asStateFlow()

    init {
        loadAll()
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                if (event.type in setOf("security_alert", "security_alert_resolved", "kiosk_unlocked")) {
                    loadAlerts()
                }
            }
        }
    }

    fun loadAll() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val cfgResp = apiClient.getKioskConfig()
            val alertsResp = apiClient.getSecurityAlerts(_uiState.value.showOnlyUnread)
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                config = cfgResp.data ?: _uiState.value.config,
                naoVistosCount = alertsResp.data?.naoVistosCount ?: 0,
                alertas = alertsResp.data?.alertas.orEmpty(),
                error = if (!cfgResp.success) cfgResp.error else if (!alertsResp.success) alertsResp.error else null
            )
        }
    }

    fun loadAlerts(onlyUnread: Boolean = _uiState.value.showOnlyUnread) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(showOnlyUnread = onlyUnread)
            val resp = apiClient.getSecurityAlerts(onlyUnread)
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    naoVistosCount = resp.data.naoVistosCount,
                    alertas = resp.data.alertas
                )
            }
        }
    }

    fun updatePin(newPin: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, message = null)
            val resp = apiClient.updateKioskPin(newPin)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    message = resp.message ?: AppLocaleManager.t("PIN atualizado!", "PIN updated!")
                )
                loadAll()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao atualizar PIN", "Failed to update PIN")
                )
            }
        }
    }

    fun markSeen(alertId: String) {
        viewModelScope.launch {
            val resp = apiClient.acknowledgeSecurityAlert(
                alertId,
                AppLocaleManager.t("Verificado pela equipe", "Verified by staff")
            )
            if (resp.success) {
                loadAlerts()
            } else {
                _uiState.value = _uiState.value.copy(error = resp.error ?: AppLocaleManager.t("Erro ao marcar alerta", "Failed to acknowledge alert"))
            }
        }
    }

    fun clearFeedback() {
        _uiState.value = _uiState.value.copy(message = null, error = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KioskSecurityScreen(
    onNavigateBack: () -> Unit,
    viewModel: KioskSecurityViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val isOwner = remember { (context as? MainActivity)?.isKioskDeviceOwner() == true }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.message, uiState.error) {
        uiState.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearFeedback()
        }
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearFeedback()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Segurança Kiosk", "Kiosk Security"), fontWeight = FontWeight.Bold)
                        Text(
                            t("PIN de saída híbrido e alertas", "Hybrid exit PIN and alerts"),
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadAll() }) {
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
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1A1A), Color(0xFF121212))))
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isOwner) Color(0xFF4CAF50).copy(alpha = 0.16f)
                        else Color.White.copy(alpha = 0.08f)
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (isOwner) Icons.Default.VerifiedUser else Icons.Default.TabletAndroid,
                                contentDescription = null,
                                tint = if (isOwner) Color(0xFF4CAF50) else Color(0xFFFFB74D)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (isOwner) t("Device Owner ATIVO neste tablet", "Device Owner ACTIVE on this tablet")
                                else t("Modo Kiosk básico (Device Owner não ativado)", "Basic Kiosk mode (Device Owner not enabled)"),
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            t(
                                "Na tela do Cardápio da Mesa, dê 5 toques rápidos no título \"Cardápio • Mesa X\" para abrir a saída protegida.",
                                "On the Table Menu screen, tap the title \"Menu • Table X\" 5 times quickly to open protected exit."
                            ),
                            fontSize = 12.sp,
                            color = Color.LightGray
                        )
                        if (!isOwner) {
                            Text(
                                t(
                                    "Para travamento total no tablet real (após reset de fábrica):\nadb shell dpm set-device-owner com.menupro.mesadigital/.kiosk.DeviceAdminReceiver",
                                    "For full lockdown on a physical tablet (after factory reset):\nadb shell dpm set-device-owner com.menupro.mesadigital/.kiosk.DeviceAdminReceiver"
                                ),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = Color(0xFFFFCC80)
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(t("PIN da Equipe (Saída Kiosk)", "Staff PIN (Kiosk Exit)"), color = Color.White, fontWeight = FontWeight.Bold)
                            if (uiState.config?.usandoPinPadrao == true) {
                                Surface(color = Color(0xFFFF9800).copy(alpha = 0.25f), shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        t("Usando padrão (1234)", "Using default (1234)"),
                                        color = Color(0xFFFFB74D),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            } else {
                                Surface(color = Color(0xFF4CAF50).copy(alpha = 0.25f), shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        t("PIN personalizado", "Custom PIN"),
                                        color = Color(0xFF81C784),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            t(
                                "3 erros de PIN bloqueiam por 60s e enviam alerta crítico. Gerente/Admin sempre podem destravar com email e senha.",
                                "3 wrong PIN attempts lock for 60s and send a critical alert. Managers/Admins can always unlock with email and password."
                            ),
                            fontSize = 12.sp,
                            color = Color.LightGray
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = newPin,
                                onValueChange = { if (it.length <= 6 && it.all { c -> c.isDigit() }) newPin = it },
                                label = { Text(t("Novo PIN (4-6 dígitos)", "New PIN (4-6 digits)")) },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = confirmPin,
                                onValueChange = { if (it.length <= 6 && it.all { c -> c.isDigit() }) confirmPin = it },
                                label = { Text(t("Confirmar PIN", "Confirm PIN")) },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Button(
                            onClick = {
                                viewModel.updatePin(newPin)
                                newPin = ""
                                confirmPin = ""
                            },
                            enabled = newPin.length in 4..6 && newPin == confirmPin && !uiState.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                        ) {
                            Icon(Icons.Default.LockReset, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t("Salvar Novo PIN", "Save New PIN"), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        t(
                            "Alertas de Segurança (${uiState.naoVistosCount} não visto(s))",
                            "Security Alerts (${uiState.naoVistosCount} unread)"
                        ),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !uiState.showOnlyUnread,
                            onClick = { viewModel.loadAlerts(false) },
                            label = { Text(t("Todos", "All")) }
                        )
                        FilterChip(
                            selected = uiState.showOnlyUnread,
                            onClick = { viewModel.loadAlerts(true) },
                            label = { Text(t("Não vistos", "Unread")) }
                        )
                    }
                }
            }

            if (uiState.alertas.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.06f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(t("Nenhum alerta registrado.", "No alerts recorded."), color = Color.Gray)
                        }
                    }
                }
            } else {
                items(uiState.alertas, key = { it.id }) { alert ->
                    val levelColor = when (alert.nivel) {
                        "emergencia", "critico" -> Color(0xFFF44336)
                        "atencao" -> Color(0xFFFF9800)
                        else -> Color(0xFF2196F3)
                    }
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (alert.visto) Color.White.copy(alpha = 0.06f)
                            else levelColor.copy(alpha = 0.14f)
                        ),
                        border = if (!alert.visto) androidx.compose.foundation.BorderStroke(1.dp, levelColor) else null,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val tableWord = t("Mesa", "Table")
                                val levelLabel = when (alert.nivel) {
                                    "emergencia" -> t("EMERGÊNCIA", "EMERGENCY")
                                    "critico" -> t("CRÍTICO", "CRITICAL")
                                    "atencao" -> t("ATENÇÃO", "WARNING")
                                    else -> alert.nivel.uppercase()
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(color = levelColor, shape = RoundedCornerShape(4.dp)) {
                                        Text(
                                            levelLabel,
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        buildString {
                                            alert.mesaNumero?.let { append("$tableWord $it • ") }
                                            append(alert.tipo.replace('_', ' '))
                                        },
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                                if (!alert.descricao.isNullOrBlank()) {
                                    Text(alert.descricao, color = Color.LightGray, fontSize = 12.sp)
                                }
                                Text(
                                    t(
                                        "${alert.createdAt} • Tentativas: ${alert.tentativasAcumuladas}",
                                        "${alert.createdAt} • Attempts: ${alert.tentativasAcumuladas}"
                                    ),
                                    color = Color.Gray,
                                    fontSize = 11.sp
                                )
                            }
                            if (!alert.visto) {
                                TextButton(onClick = { viewModel.markSeen(alert.id) }) {
                                    Text(t("Marcar visto", "Mark read"), color = Color(0xFF4CAF50), fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                Icon(Icons.Default.DoneAll, contentDescription = t("Visto", "Read"), tint = Color.Gray)
                            }
                        }
                    }
                }
            }
        }
    }
}

