package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.AjustarPontosBody
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.ClienteFidelidadeApi
import com.menupro.mesadigital.network.ConfigFidelidadeApi
import com.menupro.mesadigital.network.CriarClienteFidelidadeBody
import com.menupro.mesadigital.network.FidelidadeResumoAdminApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.network.RecompensaFidelidadeApi
import com.menupro.mesadigital.network.ResgateFidelidadeApi
import com.menupro.mesadigital.network.UpdateConfigFidelidadeBody
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.currencySymbol
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

private val LoyaltyTeal = Color(0xFF00ACC1)
private val LoyaltyOrange = Color(0xFFFF6B35)
private val LoyaltyGreen = Color(0xFF4CAF50)
private val LoyaltyAmber = Color(0xFFFFB300)
private val LoyaltyCardBg = Color(0xFF222222)

data class LoyaltyUiState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val selectedTab: Int = 0,
    val summary: FidelidadeResumoAdminApi? = null,
    val draftConfig: ConfigFidelidadeApi = ConfigFidelidadeApi(),
    val customerSearch: String = "",
    val error: String? = null,
    val dialogError: String? = null,
    val successMessage: String? = null
)

@HiltViewModel
class LoyaltyManagementViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoyaltyUiState())
    val uiState: StateFlow<LoyaltyUiState> = _uiState.asStateFlow()

    init {
        loadSummary()
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                if (event.type == "loyalty_updated") {
                    loadSummary(keepDraft = _uiState.value.selectedTab == 0)
                }
            }
        }
    }

    fun selectTab(tab: Int) {
        _uiState.value = _uiState.value.copy(selectedTab = tab)
    }

    fun updateCustomerSearch(query: String) {
        _uiState.value = _uiState.value.copy(customerSearch = query)
    }

    fun loadSummary(keepDraft: Boolean = false) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.getLoyaltySummary()
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    summary = resp.data,
                    draftConfig = if (keepDraft) _uiState.value.draftConfig else resp.data.config
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao carregar fidelidade", "Failed to load loyalty data")
                )
            }
        }
    }

    fun updateDraft(transform: (ConfigFidelidadeApi) -> ConfigFidelidadeApi) {
        _uiState.value = _uiState.value.copy(draftConfig = transform(_uiState.value.draftConfig))
    }

    fun toggleActiveAndSave(active: Boolean) {
        val previous = _uiState.value.draftConfig
        _uiState.value = _uiState.value.copy(draftConfig = previous.copy(ativo = active))
        saveConfig(revertOnError = previous)
    }

    fun saveConfig(revertOnError: ConfigFidelidadeApi? = null) {
        val draft = _uiState.value.draftConfig
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null)
            val resp = apiClient.updateLoyaltyConfig(
                UpdateConfigFidelidadeBody(
                    ativo = draft.ativo,
                    tipoRegra = draft.tipoRegra,
                    taxaConversao = draft.taxaConversao.coerceAtLeast(0.01),
                    pontosExpiramEmDias = draft.pontosExpiramEmDias.coerceAtLeast(0),
                    pontosMaximosPorTransacao = draft.pontosMaximosPorTransacao?.takeIf { it > 0 },
                    recompensas = draft.recompensas
                )
            )
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    draftConfig = resp.data,
                    successMessage = AppLocaleManager.t("Configurações de fidelidade salvas!", "Loyalty settings saved!")
                )
                loadSummary(keepDraft = false)
            } else {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    draftConfig = revertOnError ?: _uiState.value.draftConfig,
                    error = resp.error ?: AppLocaleManager.t("Erro ao salvar configurações", "Failed to save settings")
                )
            }
        }
    }

    fun createCustomer(nome: String?, telefone: String?, email: String?, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, dialogError = null)
            val resp = apiClient.createLoyaltyCustomer(
                CriarClienteFidelidadeBody(
                    nome = nome?.trim()?.takeIf { it.isNotBlank() },
                    telefone = telefone?.trim()?.takeIf { it.isNotBlank() },
                    email = email?.trim()?.takeIf { it.isNotBlank() }
                )
            )
            if (resp.success && resp.data != null) {
                val code = resp.data.codigoCartao
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    dialogError = null,
                    successMessage = AppLocaleManager.t("Cartão $code criado!", "Card $code created!")
                )
                loadSummary(keepDraft = true)
                onSuccess()
            } else {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    dialogError = resp.error ?: AppLocaleManager.t("Erro ao criar cartão", "Failed to create card")
                )
            }
        }
    }

    fun adjustPoints(clientId: String, delta: Int, motivo: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, dialogError = null)
            val resp = apiClient.adjustLoyaltyPoints(
                clientId = clientId,
                body = AjustarPontosBody(pontosDelta = delta, motivo = motivo.trim())
            )
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    dialogError = null,
                    successMessage = AppLocaleManager.t("Saldo atualizado com sucesso!", "Balance updated successfully!")
                )
                loadSummary(keepDraft = true)
                onSuccess()
            } else {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    dialogError = resp.error ?: AppLocaleManager.t("Erro ao ajustar pontos", "Failed to adjust points")
                )
            }
        }
    }

    fun clearDialogError() {
        _uiState.value = _uiState.value.copy(dialogError = null)
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun clearSuccess() {
        _uiState.value = _uiState.value.copy(successMessage = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoyaltyManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: LoyaltyManagementViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var showRewardDialog by remember { mutableStateOf(false) }
    var editingReward by remember { mutableStateOf<RecompensaFidelidadeApi?>(null) }
    var showNewCustomerDialog by remember { mutableStateOf(false) }
    var adjustingCustomer by remember { mutableStateOf<ClienteFidelidadeApi?>(null) }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }
    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearSuccess()
        }
    }

    val tabs = listOf(
        t("Regras & Prêmios", "Rules & Rewards"),
        t("Clientes", "Customers"),
        t("Resgates", "Redemptions")
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Fidelidade", "Loyalty"), fontWeight = FontWeight.Bold)
                        Text(
                            t(
                                "Pontos, selos e cartões anônimos (FID-XXXX)",
                                "Points, stamp cards & anonymous cards (FID-XXXX)"
                            ),
                            fontSize = 12.sp,
                            color = Color.Gray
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
                    if (uiState.selectedTab == 0) {
                        Button(
                            onClick = { viewModel.saveConfig() },
                            enabled = !uiState.isSaving,
                            colors = ButtonDefaults.buttonColors(containerColor = LoyaltyOrange),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 6.dp)
                        ) {
                            if (uiState.isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                                Spacer(Modifier.width(6.dp))
                                Text(t("Salvar", "Save"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                    IconButton(onClick = { viewModel.loadSummary(keepDraft = false) }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"), tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1A1A), Color(0xFF121212))))
                .padding(padding)
        ) {
            // Quick summary strip
            val sum = uiState.summary
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LoyaltyKpiTile(
                    label = t("Status", "Status"),
                    value = if (uiState.draftConfig.ativo) t("Ativo", "Active") else t("Inativo", "Off"),
                    color = if (uiState.draftConfig.ativo) LoyaltyGreen else Color.Gray,
                    modifier = Modifier.weight(1f)
                )
                LoyaltyKpiTile(
                    label = t("Cartões / Clientes", "Cards / Members"),
                    value = (sum?.totalClientes ?: 0).toString(),
                    color = LoyaltyTeal,
                    modifier = Modifier.weight(1f)
                )
                LoyaltyKpiTile(
                    label = t("Saldo em Circulação", "Active Balance"),
                    value = "${sum?.totalPontosEmCirculacao ?: 0} pts",
                    color = LoyaltyAmber,
                    modifier = Modifier.weight(1f)
                )
                LoyaltyKpiTile(
                    label = t("Resgates", "Redemptions"),
                    value = (sum?.totalResgates ?: 0).toString(),
                    color = LoyaltyOrange,
                    modifier = Modifier.weight(1f)
                )
            }

            TabRow(
                selectedTabIndex = uiState.selectedTab,
                containerColor = Color(0xFF1A1A1A),
                contentColor = LoyaltyTeal
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = uiState.selectedTab == index,
                        onClick = { viewModel.selectTab(index) },
                        text = {
                            Text(
                                title,
                                color = if (uiState.selectedTab == index) LoyaltyTeal else Color.LightGray,
                                fontWeight = if (uiState.selectedTab == index) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    )
                }
            }

            when {
                uiState.isLoading && uiState.summary == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = LoyaltyTeal)
                    }
                }
                uiState.selectedTab == 0 -> RulesAndRewardsTab(
                    config = uiState.draftConfig,
                    isSaving = uiState.isSaving,
                    onUpdate = { viewModel.updateDraft(it) },
                    onToggleActive = { active -> viewModel.toggleActiveAndSave(active) },
                    onAddReward = {
                        editingReward = null
                        showRewardDialog = true
                    },
                    onEditReward = { r ->
                        editingReward = r
                        showRewardDialog = true
                    },
                    onDeleteReward = { rewardId ->
                        viewModel.updateDraft { cfg ->
                            cfg.copy(recompensas = cfg.recompensas.filterNot { it.id == rewardId })
                        }
                    },
                    onSave = { viewModel.saveConfig() }
                )
                uiState.selectedTab == 1 -> CustomersTab(
                    customers = uiState.summary?.clientes.orEmpty(),
                    search = uiState.customerSearch,
                    isStampMode = uiState.draftConfig.tipoRegra == "quantidade_pedidos",
                    onSearchChange = { viewModel.updateCustomerSearch(it) },
                    onNewCustomer = { viewModel.clearDialogError(); showNewCustomerDialog = true },
                    onQuickAnonymousCard = { viewModel.createCustomer(null, null, null) },
                    onAdjustCustomer = { viewModel.clearDialogError(); adjustingCustomer = it }
                )
                else -> RedemptionsTab(uiState.summary?.resgatesRecentes.orEmpty())
            }
        }
    }

    if (showRewardDialog) {
        RewardEditorDialog(
            initial = editingReward,
            isStampMode = uiState.draftConfig.tipoRegra == "quantidade_pedidos",
            onDismiss = { showRewardDialog = false },
            onSave = { reward ->
                viewModel.updateDraft { cfg ->
                    val existingIdx = cfg.recompensas.indexOfFirst { it.id == reward.id }
                    val nextList = if (existingIdx >= 0) {
                        cfg.recompensas.toMutableList().apply { set(existingIdx, reward) }
                    } else {
                        cfg.recompensas + reward
                    }
                    cfg.copy(recompensas = nextList)
                }
                showRewardDialog = false
            }
        )
    }

    if (showNewCustomerDialog) {
        NewLoyaltyCustomerDialog(
            isSaving = uiState.isSaving,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onDismiss = { showNewCustomerDialog = false; viewModel.clearDialogError() },
            onCreate = { nome, tel, email ->
                viewModel.createCustomer(nome, tel, email) {
                    showNewCustomerDialog = false
                }
            }
        )
    }

    adjustingCustomer?.let { customer ->
        AdjustPointsDialog(
            customer = customer,
            isSaving = uiState.isSaving,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onDismiss = { adjustingCustomer = null; viewModel.clearDialogError() },
            onConfirm = { delta, motivo ->
                viewModel.adjustPoints(customer.id, delta, motivo) {
                    adjustingCustomer = null
                }
            }
        )
    }
}

@Composable
private fun RulesAndRewardsTab(
    config: ConfigFidelidadeApi,
    isSaving: Boolean,
    onUpdate: ((ConfigFidelidadeApi) -> ConfigFidelidadeApi) -> Unit,
    onToggleActive: (Boolean) -> Unit,
    onAddReward: () -> Unit,
    onEditReward: (RecompensaFidelidadeApi) -> Unit,
    onDeleteReward: (String) -> Unit,
    onSave: () -> Unit
) {
    val isStamp = config.tipoRegra == "quantidade_pedidos"
    var rateText by remember(config.taxaConversao, config.tipoRegra) {
        mutableStateOf(
            if (isStamp) config.taxaConversao.toInt().coerceAtLeast(1).toString()
            else config.taxaConversao.toString()
        )
    }
    var expiryText by remember(config.pontosExpiramEmDias) {
        mutableStateOf(config.pontosExpiramEmDias.toString())
    }
    var maxTxText by remember(config.pontosMaximosPorTransacao) {
        mutableStateOf(config.pontosMaximosPorTransacao?.toString().orEmpty())
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = LoyaltyCardBg)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            t("Ativar Programa de Fidelidade", "Enable Loyalty Programme"),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            t(
                                "Permite acumular pontos/selos no Caixa e Delivery (cartão anônimo opcional).",
                                "Accumulate points/stamps at the Till and on Delivery (anonymous card optional)."
                            ),
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = config.ativo,
                        enabled = !isSaving,
                        onCheckedChange = { checked -> onToggleActive(checked) },
                        colors = SwitchDefaults.colors(checkedTrackColor = LoyaltyGreen)
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = LoyaltyCardBg)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        t("Como o cliente acumula?", "How do customers earn?"),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RuleOptionCard(
                            title = t("Por Valor Gasto", "Points per Spend"),
                            subtitle = t(
                                "Ex.: 1 ponto a cada ${currencySymbol()} 1 gasto",
                                "E.g. 1 point per ${currencySymbol()}1 spent"
                            ),
                            icon = Icons.Default.AttachMoney,
                            selected = !isStamp,
                            onClick = { onUpdate { it.copy(tipoRegra = "valor_gasto") } },
                            modifier = Modifier.weight(1f)
                        )
                        RuleOptionCard(
                            title = t("Cartão-Selo", "Stamp Card"),
                            subtitle = t(
                                "Ex.: 1 selo por pedido pago",
                                "E.g. 1 stamp per paid order"
                            ),
                            icon = Icons.Default.Loyalty,
                            selected = isStamp,
                            onClick = {
                                onUpdate {
                                    it.copy(
                                        tipoRegra = "quantidade_pedidos",
                                        taxaConversao = if (it.taxaConversao < 1.0) 1.0 else it.taxaConversao
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = rateText,
                            onValueChange = { raw ->
                                val cleaned = raw.filter { it.isDigit() || it == '.' || it == ',' }
                                rateText = cleaned
                                cleaned.replace(',', '.').toDoubleOrNull()?.let { v ->
                                    if (v > 0.0) onUpdate { it.copy(taxaConversao = v) }
                                }
                            },
                            label = {
                                Text(
                                    if (isStamp) t("Selos por pedido", "Stamps per order")
                                    else t("Pontos por ${currencySymbol()} 1", "Points per ${currencySymbol()}1")
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = expiryText,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }
                                expiryText = digits
                                digits.toIntOrNull()?.let { d ->
                                    onUpdate { it.copy(pontosExpiramEmDias = d) }
                                }
                            },
                            label = { Text(t("Validade (dias)", "Expiry (days)")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = maxTxText,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }
                                maxTxText = digits
                                onUpdate { it.copy(pontosMaximosPorTransacao = digits.toIntOrNull()) }
                            },
                            label = { Text(t("Limite/pedido (opc.)", "Max/order (opt.)")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text(
                        text = t(
                            "Privacidade GDPR/LGPD: o cliente nunca é obrigado a informar telefone ou e-mail. Ele pode usar um cartão anônimo (FID-XXXX) impresso no recibo.",
                            "GDPR/LGPD Privacy: customers are never required to share phone or email. They can use an anonymous card (FID-XXXX) printed on their receipt."
                        ),
                        fontSize = 12.sp,
                        color = LoyaltyTeal
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = LoyaltyCardBg)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            t("Recompensas de Resgate", "Redeemable Rewards"),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Button(
                            onClick = onAddReward,
                            colors = ButtonDefaults.buttonColors(containerColor = LoyaltyTeal),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(t("Nova Recompensa", "Add Reward"), color = Color.White, fontSize = 12.sp)
                        }
                    }

                    if (config.recompensas.isEmpty()) {
                        Text(
                            t(
                                "Nenhuma recompensa cadastrada ainda. Crie prêmios livres para o seu negócio.",
                                "No rewards yet. Create custom rewards that suit your business."
                            ),
                            color = Color.Gray,
                            fontSize = 13.sp
                        )
                    } else {
                        config.recompensas.forEach { reward ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF2B2B2B),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            reward.titulo,
                                            color = if (reward.ativa) Color.White else Color.Gray,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        )
                                        Text(
                                            t(
                                                "${reward.pontosNecessarios} ${if (isStamp) "selos" else "pts"} → Desconto ${formatMoney(reward.valorDesconto)}",
                                                "${reward.pontosNecessarios} ${if (isStamp) "stamps" else "pts"} → ${formatMoney(reward.valorDesconto)} off"
                                            ),
                                            color = LoyaltyGreen,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = { onEditReward(reward) }) {
                                            Icon(Icons.Default.Edit, contentDescription = t("Editar", "Edit"), tint = Color.LightGray)
                                        }
                                        IconButton(onClick = { onDeleteReward(reward.id) }) {
                                            Icon(Icons.Default.Delete, contentDescription = t("Remover", "Remove"), tint = Color(0xFFEF5350))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Button(
                onClick = onSave,
                enabled = !isSaving,
                colors = ButtonDefaults.buttonColors(containerColor = LoyaltyOrange),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Save, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        t("Salvar Regras de Fidelidade", "Save Loyalty Rules"),
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun RuleOptionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) LoyaltyTeal.copy(alpha = 0.2f) else Color(0xFF2B2B2B),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) LoyaltyTeal else Color(0xFF3E3E3E))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = if (selected) LoyaltyTeal else Color.LightGray, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(subtitle, color = Color.LightGray, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun CustomersTab(
    customers: List<ClienteFidelidadeApi>,
    search: String,
    isStampMode: Boolean,
    onSearchChange: (String) -> Unit,
    onNewCustomer: () -> Unit,
    onQuickAnonymousCard: () -> Unit,
    onAdjustCustomer: (ClienteFidelidadeApi) -> Unit
) {
    val q = search.trim().lowercase()
    val filtered = remember(customers, q) {
        if (q.isBlank()) customers
        else customers.filter { c ->
            c.codigoCartao.lowercase().contains(q) ||
                c.nome?.lowercase()?.contains(q) == true ||
                c.telefone?.lowercase()?.contains(q) == true ||
                c.email?.lowercase()?.contains(q) == true
        }
    }
    val unit = if (isStampMode) t("selos", "stamps") else "pts"

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = onSearchChange,
                placeholder = {
                    Text(t("Buscar FID-XXXX, telefone, e-mail ou nome...", "Search FID-XXXX, phone, email or name..."))
                },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onQuickAnonymousCard,
                border = BorderStroke(1.dp, LoyaltyTeal)
            ) {
                Icon(Icons.Default.Badge, contentDescription = null, tint = LoyaltyTeal, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(t("Cartão Anônimo", "Anonymous Card"), color = LoyaltyTeal, fontSize = 12.sp)
            }
            Button(
                onClick = onNewCustomer,
                colors = ButtonDefaults.buttonColors(containerColor = LoyaltyOrange)
            ) {
                Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(t("Novo Cliente", "New Member"), color = Color.White, fontSize = 12.sp)
            }
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    t(
                        "Nenhum cartão/cliente encontrado.",
                        "No loyalty cards or members found."
                    ),
                    color = Color.Gray
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { c ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = LoyaltyCardBg)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = LoyaltyTeal.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            c.codigoCartao,
                                            color = LoyaltyTeal,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        c.nome?.takeIf { it.isNotBlank() } ?: t("Cartão Anônimo", "Anonymous Card"),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                val contactLine = listOfNotNull(
                                    c.telefone?.takeIf { it.isNotBlank() },
                                    c.email?.takeIf { it.isNotBlank() }
                                ).joinToString(" · ").ifBlank {
                                    t("Sem dados pessoais (anônimo)", "No personal data (anonymous)")
                                }
                                Text(contactLine, color = Color.Gray, fontSize = 12.sp)
                                c.ultimaAtividade?.let { last ->
                                    Text(
                                        t("Última atividade: $last", "Last activity: $last"),
                                        color = Color.DarkGray,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    "${c.saldoPontos} $unit",
                                    color = LoyaltyGreen,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp
                                )
                                TextButton(onClick = { onAdjustCustomer(c) }) {
                                    Text(t("Ajustar", "Adjust"), color = LoyaltyAmber, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RedemptionsTab(items: List<ResgateFidelidadeApi>) {
    if (items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(t("Nenhum resgate registrado ainda.", "No redemptions recorded yet."), color = Color.Gray)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(items, key = { it.id }) { r ->
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = LoyaltyCardBg)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(r.recompensaDescricao, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            "${r.clienteCodigo} · ${r.clienteNome ?: t("Anônimo", "Anonymous")}" +
                                (r.pedidoNumero?.let { t(" · Pedido #$it", " · Order #$it") }.orEmpty()),
                            color = Color.LightGray,
                            fontSize = 12.sp
                        )
                        Text(
                            "${r.criadoEm}" + (r.atendenteNome?.let { " · $it" }.orEmpty()),
                            color = Color.Gray,
                            fontSize = 11.sp
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("-${r.pontosUtilizados} pts", color = LoyaltyOrange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(formatMoney(r.valorRecompensa), color = LoyaltyGreen, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun LoyaltyKpiTile(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = LoyaltyCardBg)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, color = Color.Gray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RewardEditorDialog(
    initial: RecompensaFidelidadeApi?,
    isStampMode: Boolean,
    onDismiss: () -> Unit,
    onSave: (RecompensaFidelidadeApi) -> Unit
) {
    var title by remember { mutableStateOf(initial?.titulo.orEmpty()) }
    var ptsText by remember { mutableStateOf((initial?.pontosNecessarios ?: if (isStampMode) 10 else 50).toString()) }
    var discountText by remember { mutableStateOf((initial?.valorDesconto ?: 10.0).toString()) }
    var active by remember { mutableStateOf(initial?.ativa ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initial == null) t("Nova Recompensa", "New Reward")
                else t("Editar Recompensa", "Edit Reward")
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(t("Título do prêmio", "Reward title")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = ptsText,
                    onValueChange = { ptsText = it.filter { c -> c.isDigit() } },
                    label = {
                        Text(if (isStampMode) t("Selos necessários", "Stamps required") else t("Pontos necessários", "Points required"))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = discountText,
                    onValueChange = { discountText = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                    label = { Text(t("Desconto (${currencySymbol()})", "Discount (${currencySymbol()})")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(t("Recompensa ativa", "Active reward"))
                    Switch(checked = active, onCheckedChange = { active = it })
                }
            }
        },
        confirmButton = {
            val pts = ptsText.toIntOrNull() ?: 0
            val disc = discountText.replace(',', '.').toDoubleOrNull() ?: 0.0
            Button(
                onClick = {
                    onSave(
                        RecompensaFidelidadeApi(
                            id = initial?.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                            titulo = title.trim(),
                            pontosNecessarios = pts,
                            valorDesconto = disc,
                            tipo = "desconto",
                            ativa = active
                        )
                    )
                },
                enabled = title.isNotBlank() && pts > 0 && disc >= 0.0,
                colors = ButtonDefaults.buttonColors(containerColor = LoyaltyTeal)
            ) {
                Text(t("Salvar", "Save"), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"))
            }
        }
    )
}

@Composable
private fun NewLoyaltyCustomerDialog(
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onDismiss: () -> Unit,
    onCreate: (nome: String?, telefone: String?, email: String?) -> Unit
) {
    var nome by remember { mutableStateOf("") }
    var telefone by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text(t("Novo Cartão / Cliente", "New Card / Member")) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!serverError.isNullOrBlank()) {
                    Text("⚠️ $serverError", color = Color(0xFFEF4444), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    t(
                        "Todos os campos são opcionais! Deixe em branco para gerar um cartão anônimo FID-XXXX.",
                        "All fields are optional! Leave blank to generate an anonymous FID-XXXX card."
                    ),
                    fontSize = 12.sp,
                    color = LoyaltyTeal
                )
                OutlinedTextField(
                    value = nome,
                    onValueChange = { nome = it; onClearError() },
                    label = { Text(t("Nome ou apelido (opcional)", "Name or nickname (optional)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = telefone,
                    onValueChange = { telefone = it; onClearError() },
                    label = { Text(t("Telefone (opcional)", "Phone (optional)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it; onClearError() },
                    label = { Text(t("E-mail (opcional)", "Email (optional)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !isSaving,
                onClick = { onClearError(); onCreate(nome, telefone, email) },
                colors = ButtonDefaults.buttonColors(containerColor = LoyaltyOrange)
            ) {
                Text(if (isSaving) t("Salvando...", "Saving...") else t("Criar Cartão", "Create Card"), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(enabled = !isSaving, onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"))
            }
        }
    )
}

@Composable
private fun AdjustPointsDialog(
    customer: ClienteFidelidadeApi,
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onDismiss: () -> Unit,
    onConfirm: (delta: Int, motivo: String) -> Unit
) {
    var deltaText by remember { mutableStateOf("10") }
    var isAdd by remember { mutableStateOf(true) }
    var motivo by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = {
            Text(t("Ajustar Saldo (${customer.codigoCartao})", "Adjust Balance (${customer.codigoCartao})"))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!serverError.isNullOrBlank()) {
                    Text("⚠️ $serverError", color = Color(0xFFEF4444), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    t("Saldo atual: ${customer.saldoPontos} pts", "Current balance: ${customer.saldoPontos} pts"),
                    color = LoyaltyGreen,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isAdd,
                        onClick = { isAdd = true },
                        label = { Text(t("+ Adicionar", "+ Add")) }
                    )
                    FilterChip(
                        selected = !isAdd,
                        onClick = { isAdd = false },
                        label = { Text(t("- Remover", "- Subtract")) }
                    )
                }
                OutlinedTextField(
                    value = deltaText,
                    onValueChange = { deltaText = it.filter { c -> c.isDigit() }; onClearError() },
                    label = { Text(t("Quantidade de pontos/selos", "Amount of points/stamps")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = motivo,
                    onValueChange = { motivo = it; onClearError() },
                    label = { Text(t("Motivo obrigatório", "Reason required")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val amount = deltaText.toIntOrNull() ?: 0
            Button(
                onClick = { onClearError(); onConfirm(if (isAdd) amount else -amount, motivo) },
                enabled = !isSaving && amount > 0 && motivo.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = LoyaltyAmber)
            ) {
                Text(if (isSaving) t("Salvando...", "Saving...") else t("Confirmar Ajuste", "Confirm Adjustment"), color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(enabled = !isSaving, onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"))
            }
        }
    )
}

