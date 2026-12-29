package com.menupro.mesadigital.ui.admin

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.UpdateStoreSettingsBody
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.DEFAULT_STORE_MODULES
import com.menupro.mesadigital.ui.i18n.KIOSK_COLOR_PALETTE
import com.menupro.mesadigital.ui.i18n.StoreLocaleState
import com.menupro.mesadigital.ui.i18n.kioskColor
import com.menupro.mesadigital.ui.i18n.kioskOnColor
import com.menupro.mesadigital.ui.i18n.normalizeKioskHexInput
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.util.ImageCompressor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import androidx.compose.material.icons.automirrored.filled.ArrowBack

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
    val modoOperacao: String = "mesa_pos_pago",
    val totemPermitirPagarNoCaixa: Boolean = true,
    val totemUsarMesasEatIn: Boolean = true,
    val totemTerminalProvedor: String = "demo_contactless",
    val totemTerminalId: String = "",
    val totemOrientacao: String = "horizontal",
    val totemLogoUrl: String = "",
    val totemCorDestaque: String = "#EA580C",
    val totemCorBotaoPrincipal: String = "#15803D",
    val totemTituloEspera: String = "",
    val totemSubtituloEspera: String = "",
    val totemImagensEspera: List<String> = emptyList(),
    val totemMostrarBannerTopo: Boolean = false,
    val totemTextoBannerTopo: String = "",
    val totemMostrarTelaTipoPedido: Boolean = true,
    val totemTempoInatividadeSegundos: Int = 60,
    val totemMostrarAbaDestaque: Boolean = true,
    val totemNomeAbaDestaque: String = "",
    val modulosAtivos: Map<String, Boolean> = DEFAULT_STORE_MODULES,
    val isUploadingKioskMedia: Boolean = false,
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
                    permiteDescontoMaximoPercentual = d.permiteDescontoMaximoPercentual,
                    modoOperacao = d.modoOperacao,
                    totemPermitirPagarNoCaixa = d.totemPermitirPagarNoCaixa,
                    totemUsarMesasEatIn = d.totemUsarMesasEatIn,
                    totemTerminalProvedor = d.totemTerminalProvedor,
                    totemTerminalId = d.totemTerminalId,
                    totemOrientacao = d.totemOrientacao,
                    totemLogoUrl = d.totemLogoUrl,
                    totemCorDestaque = d.totemCorDestaque,
                    totemCorBotaoPrincipal = d.totemCorBotaoPrincipal,
                    totemTituloEspera = d.totemTituloEspera,
                    totemSubtituloEspera = d.totemSubtituloEspera,
                    totemImagensEspera = d.totemImagensEspera,
                    totemMostrarBannerTopo = d.totemMostrarBannerTopo,
                    totemTextoBannerTopo = d.totemTextoBannerTopo,
                    totemMostrarTelaTipoPedido = d.totemMostrarTelaTipoPedido,
                    totemTempoInatividadeSegundos = d.totemTempoInatividadeSegundos,
                    totemMostrarAbaDestaque = d.totemMostrarAbaDestaque,
                    totemNomeAbaDestaque = d.totemNomeAbaDestaque,
                    modulosAtivos = DEFAULT_STORE_MODULES + d.modulosAtivos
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
                    },
                    modoOperacao = d.modoOperacao,
                    totemPermitirPagarNoCaixa = d.totemPermitirPagarNoCaixa,
                    totemUsarMesasEatIn = d.totemUsarMesasEatIn,
                    totemTerminalProvedor = d.totemTerminalProvedor,
                    totemTerminalId = d.totemTerminalId,
                    totemOrientacao = d.totemOrientacao,
                    totemLogoUrl = d.totemLogoUrl,
                    totemCorDestaque = d.totemCorDestaque,
                    totemCorBotaoPrincipal = d.totemCorBotaoPrincipal,
                    totemTituloEspera = d.totemTituloEspera,
                    totemSubtituloEspera = d.totemSubtituloEspera,
                    totemImagensEspera = d.totemImagensEspera,
                    totemMostrarBannerTopo = d.totemMostrarBannerTopo,
                    totemTextoBannerTopo = d.totemTextoBannerTopo,
                    totemMostrarTelaTipoPedido = d.totemMostrarTelaTipoPedido,
                    totemTempoInatividadeSegundos = d.totemTempoInatividadeSegundos,
                    totemMostrarAbaDestaque = d.totemMostrarAbaDestaque,
                    totemNomeAbaDestaque = d.totemNomeAbaDestaque,
                    modulosAtivos = DEFAULT_STORE_MODULES + d.modulosAtivos
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao carregar configurações", "Failed to load settings")
                )
            }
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

    fun setModoOperacao(mode: String) {
        _uiState.value = _uiState.value.copy(modoOperacao = mode)
    }

    fun setTotemPermitirPagarNoCaixa(allow: Boolean) {
        _uiState.value = _uiState.value.copy(totemPermitirPagarNoCaixa = allow)
    }

    fun setTotemUsarMesasEatIn(useTables: Boolean) {
        _uiState.value = _uiState.value.copy(totemUsarMesasEatIn = useTables)
    }

    fun setTotemTerminalProvedor(provider: String) {
        _uiState.value = _uiState.value.copy(totemTerminalProvedor = provider)
    }

    fun setTotemTerminalId(id: String) {
        _uiState.value = _uiState.value.copy(totemTerminalId = id)
    }

    fun setTotemOrientacao(orientation: String) {
        _uiState.value = _uiState.value.copy(totemOrientacao = orientation)
    }

    fun setTotemCorDestaque(hex: String) {
        _uiState.value = _uiState.value.copy(totemCorDestaque = hex)
    }

    fun setTotemCorBotaoPrincipal(hex: String) {
        _uiState.value = _uiState.value.copy(totemCorBotaoPrincipal = hex)
    }

    fun setTotemTituloEspera(value: String) {
        _uiState.value = _uiState.value.copy(totemTituloEspera = value.take(80))
    }

    fun setTotemSubtituloEspera(value: String) {
        _uiState.value = _uiState.value.copy(totemSubtituloEspera = value.take(120))
    }

    fun setTotemMostrarBannerTopo(show: Boolean) {
        _uiState.value = _uiState.value.copy(totemMostrarBannerTopo = show)
    }

    fun setTotemTextoBannerTopo(value: String) {
        _uiState.value = _uiState.value.copy(totemTextoBannerTopo = value.take(100))
    }

    fun setTotemMostrarTelaTipoPedido(show: Boolean) {
        _uiState.value = _uiState.value.copy(totemMostrarTelaTipoPedido = show)
    }

    fun setTotemTempoInatividadeSegundos(seconds: Int) {
        _uiState.value = _uiState.value.copy(totemTempoInatividadeSegundos = seconds.coerceIn(30, 180))
    }

    fun setTotemMostrarAbaDestaque(show: Boolean) {
        _uiState.value = _uiState.value.copy(totemMostrarAbaDestaque = show)
    }

    fun setTotemNomeAbaDestaque(name: String) {
        _uiState.value = _uiState.value.copy(totemNomeAbaDestaque = name.take(32))
    }

    fun removeTotemLogo() {
        _uiState.value = _uiState.value.copy(totemLogoUrl = "")
    }

    fun removeTotemAttractSlide(index: Int) {
        val current = _uiState.value.totemImagensEspera
        if (index in current.indices) {
            _uiState.value = _uiState.value.copy(
                totemImagensEspera = current.filterIndexed { i, _ -> i != index }
            )
        }
    }

    fun uploadKioskLogo(context: Context, uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isUploadingKioskMedia = true, error = null)
            val compressed = withContext(Dispatchers.IO) {
                runCatching { ImageCompressor.compressUri(context, uri, maxDimension = 512) }.getOrNull()
            }
            if (compressed == null) {
                _uiState.value = _uiState.value.copy(
                    isUploadingKioskMedia = false,
                    error = AppLocaleManager.t("Não foi possível ler a logo.", "Could not read logo image.")
                )
                return@launch
            }
            val resp = apiClient.uploadKioskMedia(
                imageBytes = compressed.bytes,
                contentType = compressed.contentType,
                previousImageUrl = _uiState.value.totemLogoUrl.takeIf { it.isNotBlank() }
            )
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isUploadingKioskMedia = false,
                    totemLogoUrl = resp.data.imageUrl,
                    successMessage = AppLocaleManager.t(
                        "Logo enviada (${compressed.bytes.size / 1024} KB). Toque em Salvar.",
                        "Logo uploaded (${compressed.bytes.size / 1024} KB). Tap Save."
                    )
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isUploadingKioskMedia = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao enviar logo.", "Failed to upload logo.")
                )
            }
        }
    }

    fun addKioskAttractSlide(context: Context, uri: Uri) {
        if (_uiState.value.totemImagensEspera.size >= 5) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isUploadingKioskMedia = true, error = null)
            val compressed = withContext(Dispatchers.IO) {
                runCatching { ImageCompressor.compressUri(context, uri, maxDimension = 1080) }.getOrNull()
            }
            if (compressed == null) {
                _uiState.value = _uiState.value.copy(
                    isUploadingKioskMedia = false,
                    error = AppLocaleManager.t("Não foi possível ler a imagem.", "Could not read image.")
                )
                return@launch
            }
            val resp = apiClient.uploadKioskMedia(
                imageBytes = compressed.bytes,
                contentType = compressed.contentType
            )
            if (resp.success && resp.data != null) {
                val updated = (_uiState.value.totemImagensEspera + resp.data.imageUrl).distinct().take(5)
                _uiState.value = _uiState.value.copy(
                    isUploadingKioskMedia = false,
                    totemImagensEspera = updated,
                    successMessage = AppLocaleManager.t(
                        "Banner adicionado (${compressed.bytes.size / 1024} KB). Toque em Salvar.",
                        "Banner added (${compressed.bytes.size / 1024} KB). Tap Save."
                    )
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isUploadingKioskMedia = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao enviar banner.", "Failed to upload banner.")
                )
            }
        }
    }

    fun save() {
        val s = _uiState.value
        val tipInt = s.gorjetaPadraoSugerida.toIntOrNull()?.coerceIn(0, 30) ?: 10
        val discDouble = s.permiteDescontoMaximo.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 20.0
        val normalizedAccent = normalizeKioskHexInput(s.totemCorDestaque)
        val normalizedCta = normalizeKioskHexInput(s.totemCorBotaoPrincipal)
        if (normalizedAccent == null || normalizedCta == null) {
            _uiState.value = s.copy(
                error = AppLocaleManager.t(
                    "Cor hexadecimal inválida. Use o formato #RRGGBB (ex.: #EA580C).",
                    "Invalid hex colour. Use #RRGGBB format (e.g. #EA580C)."
                )
            )
            return
        }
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
                    // Region, language, currency and timezone are locked by Super-Admin
                    pais = null,
                    idioma = null,
                    moeda = null,
                    simboloMoeda = null,
                    fusoHorario = null,
                    metodosPagamento = s.metodosPagamento
                        .filter { !(s.pais.equals("UK", ignoreCase = true) && it == "pix") }
                        .toList(),
                    gorjetaPadraoSugerida = tipInt,
                    permiteDescontoMaximoPercentual = discDouble,
                    modoOperacao = s.modoOperacao,
                    totemPermitirPagarNoCaixa = s.totemPermitirPagarNoCaixa,
                    totemUsarMesasEatIn = s.totemUsarMesasEatIn,
                    totemTerminalProvedor = s.totemTerminalProvedor,
                    totemTerminalId = s.totemTerminalId.trim(),
                    totemOrientacao = s.totemOrientacao,
                    totemLogoUrl = s.totemLogoUrl.trim(),
                    totemCorDestaque = normalizedAccent,
                    totemCorBotaoPrincipal = normalizedCta,
                    totemTituloEspera = s.totemTituloEspera.trim(),
                    totemSubtituloEspera = s.totemSubtituloEspera.trim(),
                    totemImagensEspera = s.totemImagensEspera.take(5),
                    totemMostrarBannerTopo = s.totemMostrarBannerTopo,
                    totemTextoBannerTopo = s.totemTextoBannerTopo.trim(),
                    totemMostrarTelaTipoPedido = s.totemMostrarTelaTipoPedido,
                    totemTempoInatividadeSegundos = s.totemTempoInatividadeSegundos.coerceIn(30, 180),
                    totemMostrarAbaDestaque = s.totemMostrarAbaDestaque,
                    totemNomeAbaDestaque = s.totemNomeAbaDestaque.trim()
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
                    permiteDescontoMaximoPercentual = d.permiteDescontoMaximoPercentual,
                    modoOperacao = d.modoOperacao,
                    totemPermitirPagarNoCaixa = d.totemPermitirPagarNoCaixa,
                    totemUsarMesasEatIn = d.totemUsarMesasEatIn,
                    totemTerminalProvedor = d.totemTerminalProvedor,
                    totemTerminalId = d.totemTerminalId,
                    totemOrientacao = d.totemOrientacao,
                    totemLogoUrl = d.totemLogoUrl,
                    totemCorDestaque = d.totemCorDestaque,
                    totemCorBotaoPrincipal = d.totemCorBotaoPrincipal,
                    totemTituloEspera = d.totemTituloEspera,
                    totemSubtituloEspera = d.totemSubtituloEspera,
                    totemImagensEspera = d.totemImagensEspera,
                    totemMostrarBannerTopo = d.totemMostrarBannerTopo,
                    totemTextoBannerTopo = d.totemTextoBannerTopo,
                    totemMostrarTelaTipoPedido = d.totemMostrarTelaTipoPedido,
                    totemTempoInatividadeSegundos = d.totemTempoInatividadeSegundos,
                    totemMostrarAbaDestaque = d.totemMostrarAbaDestaque,
                    totemNomeAbaDestaque = d.totemNomeAbaDestaque,
                    modulosAtivos = DEFAULT_STORE_MODULES + d.modulosAtivos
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
                    totemOrientacao = d.totemOrientacao,
                    totemLogoUrl = d.totemLogoUrl,
                    totemCorDestaque = d.totemCorDestaque,
                    totemCorBotaoPrincipal = d.totemCorBotaoPrincipal,
                    totemTituloEspera = d.totemTituloEspera,
                    totemSubtituloEspera = d.totemSubtituloEspera,
                    totemImagensEspera = d.totemImagensEspera,
                    totemMostrarBannerTopo = d.totemMostrarBannerTopo,
                    totemTextoBannerTopo = d.totemTextoBannerTopo,
                    totemMostrarTelaTipoPedido = d.totemMostrarTelaTipoPedido,
                    totemTempoInatividadeSegundos = d.totemTempoInatividadeSegundos,
                    totemMostrarAbaDestaque = d.totemMostrarAbaDestaque,
                    totemNomeAbaDestaque = d.totemNomeAbaDestaque,
                    modulosAtivos = DEFAULT_STORE_MODULES + d.modulosAtivos,
                    successMessage = if (d.idioma.startsWith("en")) {
                        "Settings saved successfully!"
                    } else {
                        "Configurações salvas com sucesso!"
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
                            Icons.AutoMirrored.Filled.ArrowBack,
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

                    // Locked read-only region banner (controlled exclusively by Super-Admin)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF262626))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (state.pais.equals("UK", ignoreCase = true)) "🇬🇧" else "🇧🇷", fontSize = 28.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (state.pais.equals("UK", ignoreCase = true)) "United Kingdom" else "Brasil",
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                fontSize = 15.sp
                            )
                            Text(
                                if (isEnglish) "Managed by Super-Admin" else "Definido pelo Super-Admin",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp
                            )
                        }
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.size(18.dp)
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
                        Icon(Icons.Default.TouchApp, contentDescription = null, tint = accent)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            t("Modo de Operação da Loja", "Store Operation Mode"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = Color.White
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val isTable = state.modoOperacao != "totem_pre_pago"
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { viewModel.setModoOperacao("mesa_pos_pago") },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isTable) accent.copy(alpha = 0.22f) else Color(0xFF2A2A2A),
                            border = androidx.compose.foundation.BorderStroke(
                                if (isTable) 2.dp else 1.dp,
                                if (isTable) accent else Color(0xFF3E3E3E)
                            )
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    t("Mesa Pós-Pago", "Table Service (Pay Later)"),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    t(
                                        "Tablet na mesa acumula pedidos e paga ao final.",
                                        "Table tablet runs a tab and pays at the end."
                                    ),
                                    color = Color.LightGray,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { viewModel.setModoOperacao("totem_pre_pago") },
                            shape = RoundedCornerShape(12.dp),
                            color = if (!isTable) Color(0xFF00ACC1).copy(alpha = 0.22f) else Color(0xFF2A2A2A),
                            border = androidx.compose.foundation.BorderStroke(
                                if (!isTable) 2.dp else 1.dp,
                                if (!isTable) Color(0xFF00ACC1) else Color(0xFF3E3E3E)
                            )
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    t("Totem Pré-Pago", "Self-Order Kiosk (Pay First)"),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    t(
                                        "Eat In / Takeaway: só vai para a Cozinha após pagar.",
                                        "Eat In / Takeaway: sent to Kitchen only after payment."
                                    ),
                                    color = Color.LightGray,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    if (state.modoOperacao == "totem_pre_pago") {
                        HorizontalDivider(color = Color(0xFF333333))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    t("Permitir \"Pagar no Caixa\" (Dinheiro)", "Allow \"Pay at Till\" (Cash)"),
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    t(
                                        "Gera senha e só libera na Cozinha quando o operador quitar no Caixa.",
                                        "Issues an order number and sends to Kitchen once paid at the Till."
                                    ),
                                    color = Color.Gray,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = state.totemPermitirPagarNoCaixa,
                                onCheckedChange = { viewModel.setTotemPermitirPagarNoCaixa(it) },
                                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50))
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    t("Pedir nº da mesa/placa no Eat In", "Ask for table / tent number on Eat In"),
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    t(
                                        "Usa automaticamente as mesas ativas cadastradas em Mesas.",
                                        "Automatically uses active tables configured in Tables."
                                    ),
                                    color = Color.Gray,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = state.totemUsarMesasEatIn,
                                onCheckedChange = { viewModel.setTotemUsarMesasEatIn(it) },
                                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50))
                            )
                        }

                        Text(
                            t("Terminal Contactless do Totem:", "Kiosk Contactless Terminal:"),
                            color = Color.LightGray,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        val providers = listOf(
                            "demo_contactless" to t("Demo Contactless", "Demo Contactless"),
                            "sumup" to "SumUp",
                            "stripe_terminal" to "Stripe Terminal",
                            "dojo" to "Dojo"
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            providers.forEach { (code, label) ->
                                val selected = state.totemTerminalProvedor == code
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.setTotemTerminalProvedor(code) },
                                    label = { Text(label, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF00ACC1).copy(alpha = 0.25f),
                                        selectedLabelColor = Color.White,
                                        containerColor = Color(0xFF2A2A2A),
                                        labelColor = Color.White.copy(alpha = 0.7f)
                                    )
                                )
                            }
                        }

                        if (state.totemTerminalProvedor != "demo_contactless") {
                            OutlinedTextField(
                                value = state.totemTerminalId,
                                onValueChange = { viewModel.setTotemTerminalId(it) },
                                label = { Text(t("Terminal ID / Merchant Key", "Terminal ID / Merchant Key")) },
                                placeholder = { Text("e.g. SUMUP-LON-01") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = settingsTextFieldColors()
                            )
                        }
                    }
                }
            }

            if (state.modoOperacao == "totem_pre_pago") {
                KioskBrandingSettingsCard(
                    state = state,
                    viewModel = viewModel
                )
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

                    val isUkStore = state.pais.equals("UK", ignoreCase = true)
                    val allMethods = if (isUkStore) {
                        listOf("credito", "debito", "dinheiro", "voucher")
                    } else {
                        listOf("pix", "credito", "debito", "dinheiro", "voucher")
                    }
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
                        if (isUkStore) {
                            "Accepted payment methods for this UK store."
                        } else {
                            t(
                                "Escolha as formas de pagamento aceitas nesta loja.",
                                "Choose the payment methods accepted at this store."
                            )
                        },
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
private fun KioskBrandingSettingsCard(
    state: SettingsUiState,
    viewModel: SettingsViewModel
) {
    val context = LocalContext.current
    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.uploadKioskLogo(context, uri)
    }
    val slidePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.addKioskAttractSlide(context, uri)
    }
    val brandAccent = kioskColor(state.totemCorDestaque, "#EA580C")

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Palette, contentDescription = null, tint = brandAccent)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        t("Visual e Experiência do Quiosque", "Kiosk Branding & Experience"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = Color.White
                    )
                    Text(
                        t(
                            "Personalize logo, cores, tela animada e fluxo do cliente",
                            "Customise logo, brand colours, attract screen & order flow"
                        ),
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.6f)
                    )
                }
                if (state.isUploadingKioskMedia) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = brandAccent,
                        strokeWidth = 2.dp
                    )
                }
            }

            // Orientation selector
            Text(
                t("Orientação do Quiosque:", "Kiosk Orientation:"),
                color = Color.LightGray,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf(
                    "horizontal" to t("Horizontal (Padrão / Tablet)", "Landscape (Default / Tablet)"),
                    "vertical" to t("Vertical (Totem em pé)", "Portrait (Standing Kiosk)")
                ).forEach { (code, label) ->
                    val selected = state.totemOrientacao == code
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.setTotemOrientacao(code) },
                        label = { Text(label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = brandAccent.copy(alpha = 0.28f),
                            selectedLabelColor = Color.White,
                            containerColor = Color(0xFF2A2A2A),
                            labelColor = Color.White.copy(alpha = 0.7f)
                        )
                    )
                }
            }

            HorizontalDivider(color = Color(0xFF333333))

            // Logo uploader
            Text(
                t("Logo da Loja (WebP otimizada):", "Store Logo (Optimised WebP):"),
                color = Color.LightGray,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    modifier = Modifier.size(64.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFF424242))
                ) {
                    if (state.totemLogoUrl.isNotBlank()) {
                        AsyncImage(
                            model = state.totemLogoUrl,
                            contentDescription = "Store Logo",
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Storefront,
                                contentDescription = null,
                                tint = Color(0xFF64748B),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
                Button(
                    onClick = {
                        logoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !state.isUploadingKioskMedia,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E2E2E))
                ) {
                    Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(t("Enviar Logo", "Upload Logo"), fontSize = 12.sp)
                }
                if (state.totemLogoUrl.isNotBlank()) {
                    TextButton(
                        onClick = { viewModel.removeTotemLogo() },
                        colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF5350))
                    ) {
                        Text(t("Remover", "Remove"), fontSize = 12.sp)
                    }
                }
            }

            // Brand color swatches (strictly non-purple palette)
            KioskColorSwatchRow(
                title = t("Cor de Destaque (Abas / Banner):", "Brand Accent (Tabs / Banner):"),
                selectedHex = state.totemCorDestaque,
                onSelect = { viewModel.setTotemCorDestaque(it) }
            )
            KioskColorSwatchRow(
                title = t("Cor do Botão Principal (Iniciar / Pagar):", "Primary CTA Button (Start / Pay):"),
                selectedHex = state.totemCorBotaoPrincipal,
                onSelect = { viewModel.setTotemCorBotaoPrincipal(it) }
            )

            HorizontalDivider(color = Color(0xFF333333))

            // Attract screen texts
            Text(
                t("Tela de Espera Animada (Attract Screen)", "Animated Attract Screen"),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
            OutlinedTextField(
                value = state.totemTituloEspera,
                onValueChange = { viewModel.setTotemTituloEspera(it) },
                label = { Text(t("Título da chamada", "Headline")) },
                placeholder = { Text(t("PEÇA E PAGUE AQUI", "ORDER & PAY HERE")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = settingsTextFieldColors()
            )
            OutlinedTextField(
                value = state.totemSubtituloEspera,
                onValueChange = { viewModel.setTotemSubtituloEspera(it) },
                label = { Text(t("Subtítulo da chamada", "Subtitle")) },
                placeholder = { Text(t("Rápido, fácil e sem fila", "Fast, Fresh & Easy")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = settingsTextFieldColors()
            )

            // Promotional carousel images (up to 5)
            Text(
                t(
                    "Slides promocionais (${state.totemImagensEspera.size}/5) — vazio usa fotos do cardápio",
                    "Promo slides (${state.totemImagensEspera.size}/5) — empty uses menu photos"
                ),
                color = Color.LightGray,
                fontSize = 12.sp
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.totemImagensEspera.forEachIndexed { idx, imageUrl ->
                    Box(modifier = Modifier.size(width = 86.dp, height = 112.dp)) {
                        AsyncImage(
                            model = imageUrl,
                            contentDescription = "Slide ${idx + 1}",
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, Color(0xFF424242), RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(22.dp)
                                .clickable { viewModel.removeTotemAttractSlide(idx) },
                            shape = CircleShape,
                            color = Color(0xCC000000)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = t("Remover slide", "Remove slide"),
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
                if (state.totemImagensEspera.size < 5) {
                    Surface(
                        modifier = Modifier
                            .size(width = 86.dp, height = 112.dp)
                            .clickable(enabled = !state.isUploadingKioskMedia) {
                                slidePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF2A2A2A),
                        border = BorderStroke(1.dp, brandAccent.copy(alpha = 0.6f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, tint = brandAccent)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                t("Adicionar", "Add Slide"),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Inactivity timeout chips
            Text(
                t("Voltar para animação após inatividade:", "Return to attract screen after idle:"),
                color = Color.LightGray,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(30, 45, 60, 90, 120).forEach { seconds ->
                    val selected = state.totemTempoInatividadeSegundos == seconds
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.setTotemTempoInatividadeSegundos(seconds) },
                        label = { Text("${seconds}s", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = brandAccent.copy(alpha = 0.28f),
                            selectedLabelColor = Color.White,
                            containerColor = Color(0xFF2A2A2A),
                            labelColor = Color.White.copy(alpha = 0.7f)
                        )
                    )
                }
            }

            HorizontalDivider(color = Color(0xFF333333))

            // Top promo banner toggle + text
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        t("Exibir banner promocional no topo", "Show top promo banner"),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Text(
                        t("Faixa fina acima do cardápio com oferta do dia", "Slim strip above the menu for daily deals"),
                        color = Color.Gray,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = state.totemMostrarBannerTopo,
                    onCheckedChange = { viewModel.setTotemMostrarBannerTopo(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50))
                )
            }
            if (state.totemMostrarBannerTopo) {
                OutlinedTextField(
                    value = state.totemTextoBannerTopo,
                    onValueChange = { viewModel.setTotemTextoBannerTopo(it) },
                    label = { Text(t("Texto da promoção", "Promo banner text")) },
                    placeholder = { Text(t("COMBO ALMOÇO • ECONOMIZE R$ 8", "LUNCH COMBO • SAVE £2.00")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = settingsTextFieldColors()
                )
            }

            // Order type screen toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        t("Tela \"Comer Aqui / Para Viagem\"", "\"Eat In / Takeaway\" start screen"),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Text(
                        t(
                            "Ligado: pergunta logo após Tocar para Começar. Desligado: vai direto ao cardápio.",
                            "On: asks right after Touch to Start. Off: opens the menu directly."
                        ),
                        color = Color.Gray,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = state.totemMostrarTelaTipoPedido,
                    onCheckedChange = { viewModel.setTotemMostrarTelaTipoPedido(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50))
                )
            }

            HorizontalDivider(color = Color(0xFF333333))

            // Featured first sidebar tab (replaces hardcoded "All")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        t("1ª aba de Destaques / Promoções", "1st Featured / Specials Tab"),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Text(
                        t(
                            "Substitui o \"All\" fixo pelos produtos marcados como Destaque em Produtos.",
                            "Replaces the fixed \"All\" tab with products marked Featured in Products."
                        ),
                        color = Color.Gray,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = state.totemMostrarAbaDestaque,
                    onCheckedChange = { viewModel.setTotemMostrarAbaDestaque(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50))
                )
            }
            if (state.totemMostrarAbaDestaque) {
                OutlinedTextField(
                    value = state.totemNomeAbaDestaque,
                    onValueChange = { viewModel.setTotemNomeAbaDestaque(it) },
                    label = { Text(t("Nome da 1ª aba", "1st tab label")) },
                    placeholder = { Text(t("Destaques", "Specials")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = settingsTextFieldColors()
                )
            }
        }
    }
}

@Composable
private fun KioskColorSwatchRow(
    title: String,
    selectedHex: String,
    onSelect: (String) -> Unit
) {
    var hexInput by remember(selectedHex) { mutableStateOf(selectedHex.uppercase()) }
    val parsedInput = normalizeKioskHexInput(hexInput)
    val isInputInvalid = hexInput.isNotBlank() && parsedInput == null
    val previewColor = kioskColor(parsedInput ?: selectedHex)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Color.LightGray, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            KIOSK_COLOR_PALETTE.forEach { option ->
                val isSelected = selectedHex.equals(option.hex, ignoreCase = true)
                val swatchColor = kioskColor(option.hex)
                val checkTint = kioskOnColor(option.hex)
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(swatchColor)
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.25f),
                            shape = CircleShape
                        )
                        .clickable {
                            hexInput = option.hex.uppercase()
                            onSelect(option.hex)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = t(option.labelPt, option.labelEn),
                            tint = checkTint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(previewColor)
                    .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape)
            )
            OutlinedTextField(
                value = hexInput,
                onValueChange = { raw ->
                    val filtered = raw.uppercase()
                        .filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }
                        .take(7)
                    hexInput = filtered
                    normalizeKioskHexInput(filtered)?.let { validHex ->
                        onSelect(validHex)
                    }
                },
                label = { Text(t("Cor personalizada (Hex)", "Custom Hex Colour"), fontSize = 11.sp) },
                placeholder = { Text("#EA580C") },
                isError = isInputInvalid,
                supportingText = if (isInputInvalid) {
                    { Text(t("Use 6 dígitos hex (ex.: #EA580C)", "Use 6 hex digits (e.g. #EA580C)")) }
                } else null,
                singleLine = true,
                modifier = Modifier.width(220.dp),
                colors = settingsTextFieldColors()
            )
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

