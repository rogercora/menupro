package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.UpdateStoreSettingsBody
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.StoreLocaleState
import com.menupro.mesadigital.ui.i18n.t
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val fusoHorario: String = "America/Sao_Paulo",
    val nomeEstabelecimento: String = "",
    val mensagemRodapeTicket: String = "",
    val metodosPagamento: Set<String> = setOf("pix", "dinheiro", "credito", "debito", "voucher"),
    val gorjetaPadraoSugerida: String = "10",
    val permiteDescontoMaximo: String = "20",
    val error: String? = null,
    val successMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val authDataStore: AuthDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.getStoreSettings()
            if (resp.success && resp.data != null) {
                val d = resp.data
                val state = StoreLocaleState(
                    pais = d.pais,
                    idioma = d.idioma,
                    moeda = d.moeda,
                    simboloMoeda = d.simboloMoeda,
                    fusoHorario = d.fusoHorario,
                    nomeEstabelecimento = d.nomeEstabelecimento,
                    mensagemRodapeTicket = d.mensagemRodapeTicket,
                    metodosPagamento = d.metodosPagamento,
                    gorjetaPadraoSugerida = d.gorjetaPadraoSugerida,
                    permiteDescontoMaximoPercentual = d.permiteDescontoMaximoPercentual
                )
                AppLocaleManager.update(state)
                authDataStore.saveStoreLocale(state)
                _uiState.value = SettingsUiState(
                    isLoading = false,
                    pais = d.pais,
                    idioma = d.idioma,
                    moeda = d.moeda,
                    simboloMoeda = d.simboloMoeda,
                    fusoHorario = d.fusoHorario,
                    nomeEstabelecimento = d.nomeEstabelecimento,
                    mensagemRodapeTicket = d.mensagemRodapeTicket,
                    metodosPagamento = d.metodosPagamento.toSet(),
                    gorjetaPadraoSugerida = d.gorjetaPadraoSugerida.toString(),
                    permiteDescontoMaximo = d.permiteDescontoMaximoPercentual.let {
                        if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()
                    }
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao carregar configurações", "Failed to load settings")
                )
            }
        }
    }

    fun selectRegionPreset(pais: String) {
        val cur = _uiState.value
        _uiState.value = if (pais == "UK") {
            cur.copy(
                pais = "UK",
                idioma = "en-GB",
                moeda = "GBP",
                simboloMoeda = "£",
                fusoHorario = "Europe/London",
                metodosPagamento = setOf("credito", "debito", "dinheiro", "voucher"),
                mensagemRodapeTicket = if (cur.mensagemRodapeTicket.isBlank() ||
                    cur.mensagemRodapeTicket.contains("Obrigado", ignoreCase = true)
                ) "Thank you for visiting!" else cur.mensagemRodapeTicket
            )
        } else {
            cur.copy(
                pais = "BR",
                idioma = "pt-BR",
                moeda = "BRL",
                simboloMoeda = "R$",
                fusoHorario = "America/Sao_Paulo",
                metodosPagamento = setOf("pix", "dinheiro", "credito", "debito", "voucher"),
                mensagemRodapeTicket = if (cur.mensagemRodapeTicket.isBlank() ||
                    cur.mensagemRodapeTicket.contains("Thank you", ignoreCase = true)
                ) "Obrigado pela preferencia!" else cur.mensagemRodapeTicket
            )
        }
    }

    fun updateNome(v: String) {
        _uiState.value = _uiState.value.copy(nomeEstabelecimento = v)
    }

    fun updateRodape(v: String) {
        _uiState.value = _uiState.value.copy(mensagemRodapeTicket = v)
    }

    fun updateGorjeta(v: String) {
        _uiState.value = _uiState.value.copy(gorjetaPadraoSugerida = v.filter { it.isDigit() })
    }

    fun updateDescontoMax(v: String) {
        _uiState.value = _uiState.value.copy(permiteDescontoMaximo = v.filter { it.isDigit() || it == '.' })
    }

    fun togglePaymentMethod(code: String) {
        val current = _uiState.value.metodosPagamento.toMutableSet()
        if (code in current) {
            if (current.size > 1) current.remove(code)
        } else {
            current.add(code)
        }
        _uiState.value = _uiState.value.copy(metodosPagamento = current)
    }

    fun save() {
        val s = _uiState.value
        val tipInt = s.gorjetaPadraoSugerida.toIntOrNull()?.coerceIn(0, 30) ?: 10
        val discDouble = s.permiteDescontoMaximo.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 20.0
        if (s.metodosPagamento.isEmpty()) {
            _uiState.value = s.copy(
                error = AppLocaleManager.t("Selecione ao menos uma forma de pagamento", "Select at least one payment method")
            )
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null, successMessage = null)
            val resp = apiClient.updateStoreSettings(
                UpdateStoreSettingsBody(
                    nomeEstabelecimento = s.nomeEstabelecimento.trim().ifBlank { null },
                    mensagemRodapeTicket = s.mensagemRodapeTicket.trim().ifBlank { null },
                    pais = s.pais,
                    idioma = s.idioma,
                    moeda = s.moeda,
                    simboloMoeda = s.simboloMoeda,
                    fusoHorario = s.fusoHorario,
                    metodosPagamento = s.metodosPagamento.toList(),
                    gorjetaPadraoSugerida = tipInt,
                    permiteDescontoMaximoPercentual = discDouble
                )
            )
            if (resp.success && resp.data != null) {
                val d = resp.data
                val newLocale = StoreLocaleState(
                    pais = d.pais,
                    idioma = d.idioma,
                    moeda = d.moeda,
                    simboloMoeda = d.simboloMoeda,
                    fusoHorario = d.fusoHorario,
                    nomeEstabelecimento = d.nomeEstabelecimento,
                    mensagemRodapeTicket = d.mensagemRodapeTicket,
                    metodosPagamento = d.metodosPagamento,
                    gorjetaPadraoSugerida = d.gorjetaPadraoSugerida,
                    permiteDescontoMaximoPercentual = d.permiteDescontoMaximoPercentual
                )
                AppLocaleManager.update(newLocale)
                authDataStore.saveStoreLocale(newLocale)
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    pais = d.pais,
                    idioma = d.idioma,
                    moeda = d.moeda,
                    simboloMoeda = d.simboloMoeda,
                    fusoHorario = d.fusoHorario,
                    nomeEstabelecimento = d.nomeEstabelecimento,
                    mensagemRodapeTicket = d.mensagemRodapeTicket,
                    metodosPagamento = d.metodosPagamento.toSet(),
                    gorjetaPadraoSugerida = d.gorjetaPadraoSugerida.toString(),
                    permiteDescontoMaximo = d.permiteDescontoMaximoPercentual.let {
                        if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()
                    },
                    successMessage = if (d.idioma.startsWith("en")) {
                        "Settings saved! Language & currency updated."
                    } else {
                        "Configurações salvas! Idioma e moeda atualizados."
                    }
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao salvar configurações", "Failed to save settings")
                )
            }
        }
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(error = null, successMessage = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val isEnglish = state.idioma.startsWith("en", ignoreCase = true)
    val accent = Color(0xFFFF6B35)

    Scaffold(
        containerColor = Color(0xFF121212),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            t("Configurações", "Settings"),
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            t("Idioma, moeda, fuso e preferências da loja", "Language, currency, timezone & store preferences"),
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = t("Voltar", "Back"),
                            tint = Color.White
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.load() }, enabled = !state.isLoading && !state.isSaving) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"), tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF1E1E1E))
            )
        }
    ) { padding ->
        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = accent)
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            state.error?.let { err ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF4A1818)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFFF6B6B))
                        Spacer(Modifier.width(10.dp))
                        Text(err, color = Color.White, modifier = Modifier.weight(1f), fontSize = 13.sp)
                        TextButton(onClick = { viewModel.clearMessages() }) {
                            Text("OK", color = Color(0xFFFFB4B4))
                        }
                    }
                }
            }

            state.successMessage?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B3A24)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF66BB6A))
                        Spacer(Modifier.width(10.dp))
                        Text(msg, color = Color.White, modifier = Modifier.weight(1f), fontSize = 13.sp)
                        TextButton(onClick = { viewModel.clearMessages() }) {
                            Text("OK", color = Color(0xFFA5D6A7))
                        }
                    }
                }
            }

            // Region & Language Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Language, contentDescription = null, tint = accent)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            t("Região, Idioma e Moeda", "Region, Language & Currency"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = Color.White
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RegionPresetCard(
                            modifier = Modifier.weight(1f),
                            flag = "🇧🇷",
                            title = "Brasil",
                            subtitle = "Português • R$ • São Paulo",
                            selected = state.pais == "BR",
                            onClick = { viewModel.selectRegionPreset("BR") }
                        )
                        RegionPresetCard(
                            modifier = Modifier.weight(1f),
                            flag = "🇬🇧",
                            title = "United Kingdom",
                            subtitle = "English (UK) • £ • London",
                            selected = state.pais == "UK",
                            onClick = { viewModel.selectRegionPreset("UK") }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        InfoPill(
                            label = if (isEnglish) "Language" else "Idioma",
                            value = state.idioma,
                            modifier = Modifier.weight(1f)
                        )
                        InfoPill(
                            label = if (isEnglish) "Currency" else "Moeda",
                            value = "${state.moeda} (${state.simboloMoeda})",
                            modifier = Modifier.weight(1f)
                        )
                        InfoPill(
                            label = if (isEnglish) "Timezone" else "Fuso",
                            value = state.fusoHorario,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Store Details Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Store, contentDescription = null, tint = accent)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            t("Dados do Estabelecimento", "Store Details"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = Color.White
                        )
                    }

                    OutlinedTextField(
                        value = state.nomeEstabelecimento,
                        onValueChange = { viewModel.updateNome(it) },
                        label = { Text(t("Nome do Estabelecimento", "Store Name")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = settingsTextFieldColors()
                    )

                    OutlinedTextField(
                        value = state.mensagemRodapeTicket,
                        onValueChange = { viewModel.updateRodape(it) },
                        label = { Text(t("Rodapé do Recibo", "Receipt Footer Message")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = settingsTextFieldColors()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = state.gorjetaPadraoSugerida,
                            onValueChange = { viewModel.updateGorjeta(it) },
                            label = { Text(t("Gorjeta Sugerida (%)", "Suggested Tip (%)")) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            colors = settingsTextFieldColors()
                        )
                        OutlinedTextField(
                            value = state.permiteDescontoMaximo,
                            onValueChange = { viewModel.updateDescontoMax(it) },
                            label = { Text(t("Desconto Máx. Caixa (%)", "Max Till Discount (%)")) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            colors = settingsTextFieldColors()
                        )
                    }
                }
            }

            // Payment Methods Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Payment, contentDescription = null, tint = accent)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            t("Formas de Pagamento Ativas", "Active Payment Methods"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = Color.White
                        )
                    }

                    val allMethods = listOf("pix", "credito", "debito", "dinheiro", "voucher")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        allMethods.forEach { code ->
                            val selected = code in state.metodosPagamento
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.togglePaymentMethod(code) },
                                label = {
                                    Text(
                                        AppLocaleManager.paymentMethodLabel(code, isEnglish),
                                        fontSize = 12.sp
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = accent.copy(alpha = 0.25f),
                                    selectedLabelColor = Color.White,
                                    containerColor = Color(0xFF2A2A2A),
                                    labelColor = Color.White.copy(alpha = 0.7f)
                                )
                            )
                        }
                    }
                    Text(
                        t(
                            "No modo Reino Unido (UK), o PIX é desativado por padrão.",
                            "In United Kingdom (UK) mode, PIX is disabled by default."
                        ),
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.55f)
                    )
                }
            }

            Button(
                onClick = { viewModel.save() },
                enabled = !state.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (state.isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Save, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        t("Salvar Configurações", "Save Settings"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun RegionPresetCard(
    modifier: Modifier = Modifier,
    flag: String,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val accent = Color(0xFFFF6B35)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else Color(0xFF262626))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) accent else Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(flag, fontSize = 28.sp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 15.sp)
                Text(subtitle, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            }
            if (selected) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = accent)
            }
        }
    }
}

@Composable
private fun InfoPill(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF262626))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(label, fontSize = 11.sp, color = Color.White.copy(alpha = 0.55f))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@Composable
private fun settingsTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = Color(0xFFFF6B35),
    unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
    focusedLabelColor = Color(0xFFFF6B35),
    unfocusedLabelColor = Color.White.copy(alpha = 0.6f),
    cursorColor = Color(0xFFFF6B35)
)

