package com.menupro.mesadigital.ui.admin

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import com.menupro.mesadigital.printer.BluetoothDeviceInfo
import com.menupro.mesadigital.printer.EscPosBuilder
import com.menupro.mesadigital.printer.EscPosDocument
import com.menupro.mesadigital.printer.PrintResult
import com.menupro.mesadigital.printer.PrinterConfig
import com.menupro.mesadigital.printer.ThermalPrinterManager
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.printer.PrintPreviewDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.compose.material.icons.automirrored.filled.BluetoothSearching

data class PrinterSettingsUiState(
    val config: PrinterConfig = PrinterConfig(),
    val pairedDevices: List<BluetoothDeviceInfo> = emptyList(),
    val previewDocument: EscPosDocument? = null,
    val isPrinting: Boolean = false,
    val printStatusMessage: String? = null,
    val feedbackMessage: String? = null,
    val error: String? = null
)

@HiltViewModel
class PrinterSettingsViewModel @Inject constructor(
    private val printerManager: ThermalPrinterManager
) : ViewModel() {
    private val _uiState = MutableStateFlow(PrinterSettingsUiState())
    val uiState: StateFlow<PrinterSettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            printerManager.preferences.configFlow.collect { cfg ->
                _uiState.value = _uiState.value.copy(config = cfg)
            }
        }
    }

    fun saveConfig(config: PrinterConfig) {
        viewModelScope.launch {
            printerManager.preferences.saveConfig(config)
            _uiState.value = _uiState.value.copy(
                config = config,
                feedbackMessage = AppLocaleManager.t("Configurações de impressora salvas!", "Printer settings saved!")
            )
        }
    }

    fun loadBluetoothDevices() {
        printerManager.listPairedBluetoothDevices()
            .onSuccess { devices ->
                _uiState.value = _uiState.value.copy(
                    pairedDevices = devices,
                    feedbackMessage = if (devices.isEmpty()) {
                        AppLocaleManager.t("Nenhum dispositivo Bluetooth pareado encontrado.", "No paired Bluetooth devices found.")
                    } else {
                        AppLocaleManager.t("${devices.size} dispositivo(s) encontrado(s).", "${devices.size} device(s) found.")
                    }
                )
            }
            .onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    error = err.message ?: AppLocaleManager.t("Erro ao listar Bluetooth", "Failed to list Bluetooth devices")
                )
            }
    }

    fun openTestPreview(draftConfig: PrinterConfig) {
        val doc = EscPosBuilder.buildTestTicket(draftConfig)
        _uiState.value = _uiState.value.copy(
            config = draftConfig,
            previewDocument = doc,
            printStatusMessage = null
        )
    }

    fun executeTestPrint() {
        val doc = _uiState.value.previewDocument ?: return
        viewModelScope.launch {
            printerManager.preferences.saveConfig(_uiState.value.config)
            _uiState.value = _uiState.value.copy(isPrinting = true, printStatusMessage = null)
            val msg = when (val result = printerManager.printDocument(doc)) {
                is PrintResult.Success -> result.message
                is PrintResult.PreviewOnly -> result.message
                is PrintResult.Failure -> result.error
            }
            _uiState.value = _uiState.value.copy(isPrinting = false, printStatusMessage = msg)
        }
    }

    fun dismissPreview() {
        _uiState.value = _uiState.value.copy(previewDocument = null, printStatusMessage = null)
    }

    fun clearFeedback() {
        _uiState.value = _uiState.value.copy(feedbackMessage = null, error = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterSettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: PrinterSettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var mode by remember(uiState.config.connectionType) { mutableStateOf(uiState.config.connectionType) }
    var tcpHost by remember(uiState.config.tcpHost) { mutableStateOf(uiState.config.tcpHost) }
    var tcpPort by remember(uiState.config.tcpPort) { mutableStateOf(uiState.config.tcpPort.toString()) }
    var btAddress by remember(uiState.config.bluetoothAddress) { mutableStateOf(uiState.config.bluetoothAddress) }
    var btName by remember(uiState.config.bluetoothName) { mutableStateOf(uiState.config.bluetoothName) }
    var cols by remember(uiState.config.paperWidthCols) { mutableIntStateOf(uiState.config.paperWidthCols) }
    var header by remember(uiState.config.storeHeader) { mutableStateOf(uiState.config.storeHeader) }
    var footer by remember(uiState.config.footerMessage) { mutableStateOf(uiState.config.footerMessage) }
    var autoCut by remember(uiState.config.autoCut) { mutableStateOf(uiState.config.autoCut) }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.loadBluetoothDevices()
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.feedbackMessage, uiState.error) {
        uiState.feedbackMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearFeedback()
        }
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearFeedback()
        }
    }

    val buildDraft = {
        PrinterConfig(
            connectionType = mode,
            tcpHost = tcpHost.trim(),
            tcpPort = tcpPort.toIntOrNull()?.coerceIn(1, 65535) ?: 9100,
            bluetoothAddress = btAddress,
            bluetoothName = btName,
            paperWidthCols = cols,
            storeHeader = header.ifBlank { "MESADIGITAL PRO" },
            footerMessage = footer,
            autoCut = autoCut
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Impressora Térmica ESC/POS", "ESC/POS Thermal Printer"), fontWeight = FontWeight.Bold)
                        Text(
                            t("Rede TCP/IP (9100), Bluetooth e Pré-visualização", "TCP/IP Network (9100), Bluetooth and Preview"),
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1A1A), Color(0xFF121212))))
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(t("Modo de Conexão", "Connection Mode"), color = Color.White, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mode == PrinterConfig.MODE_PREVIEW,
                            onClick = { mode = PrinterConfig.MODE_PREVIEW },
                            label = { Text(t("Pré-visualização", "Preview")) }
                        )
                        FilterChip(
                            selected = mode == PrinterConfig.MODE_TCP,
                            onClick = { mode = PrinterConfig.MODE_TCP },
                            label = { Text(t("Rede TCP/IP", "TCP/IP Network")) }
                        )
                        FilterChip(
                            selected = mode == PrinterConfig.MODE_BLUETOOTH,
                            onClick = { mode = PrinterConfig.MODE_BLUETOOTH },
                            label = { Text("Bluetooth") }
                        )
                    }

                    if (mode == PrinterConfig.MODE_TCP) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = tcpHost,
                                onValueChange = { tcpHost = it },
                                label = { Text(t("IP da Impressora (ex.: 192.168.1.50)", "Printer IP (e.g. 192.168.1.50)")) },
                                singleLine = true,
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                                value = tcpPort,
                                onValueChange = { if (it.all { c -> c.isDigit() }) tcpPort = it },
                                label = { Text(t("Porta", "Port")) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (mode == PrinterConfig.MODE_BLUETOOTH) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (btAddress.isBlank()) t("Nenhuma impressora selecionada", "No printer selected")
                                else t(
                                    "Selecionada: ${btName.ifBlank { btAddress }} ($btAddress)",
                                    "Selected: ${btName.ifBlank { btAddress }} ($btAddress)"
                                ),
                                color = Color.LightGray,
                                fontSize = 12.sp
                            )
                            OutlinedButton(onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                } else {
                                    viewModel.loadBluetoothDevices()
                                }
                            }) {
                                Icon(Icons.AutoMirrored.Filled.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(t("Buscar Pareadas", "Scan Paired"))
                            }
                        }
                        uiState.pairedDevices.forEach { dev ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        btAddress = dev.address
                                        btName = dev.name
                                    },
                                shape = RoundedCornerShape(8.dp),
                                color = if (btAddress == dev.address) Color(0xFFFF6B35).copy(alpha = 0.2f)
                                else Color.White.copy(alpha = 0.05f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(dev.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        Text(dev.address, color = Color.Gray, fontSize = 11.sp)
                                    }
                                    if (btAddress == dev.address) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFFFF6B35))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(t("Papel e Cupom", "Paper & Receipt"), color = Color.White, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = cols <= 32,
                            onClick = { cols = 32 },
                            label = { Text("58mm (32 cols)") }
                        )
                        FilterChip(
                            selected = cols > 32,
                            onClick = { cols = 48 },
                            label = { Text("80mm (48 cols)") }
                        )
                    }
                    OutlinedTextField(
                        value = header,
                        onValueChange = { header = it },
                        label = { Text(t("Cabeçalho do Cupom", "Receipt Header")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = footer,
                        onValueChange = { footer = it },
                        label = { Text(t("Rodapé do Cupom", "Receipt Footer")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(t("Corte automático de papel (guilhotina)", "Auto paper cut (cutter)"), color = Color.White)
                        Switch(checked = autoCut, onCheckedChange = { autoCut = it })
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.openTestPreview(buildDraft()) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(t("Testar / Pré-visualizar", "Test / Preview"))
                }
                Button(
                    onClick = { viewModel.saveConfig(buildDraft()) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(t("Salvar", "Save"), color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    uiState.previewDocument?.let { doc ->
        PrintPreviewDialog(
            document = doc,
            config = uiState.config,
            isPrinting = uiState.isPrinting,
            statusMessage = uiState.printStatusMessage,
            onPrint = { viewModel.executeTestPrint() },
            onDismiss = { viewModel.dismissPreview() }
        )
    }
}

