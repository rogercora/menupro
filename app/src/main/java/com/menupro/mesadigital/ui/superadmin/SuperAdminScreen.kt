package com.menupro.mesadigital.ui.superadmin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import com.menupro.mesadigital.network.CreateLojaBody
import com.menupro.mesadigital.network.OrganizacaoApi
import com.menupro.mesadigital.network.StorePresetApi
import com.menupro.mesadigital.network.SuperAdminLojaApi
import com.menupro.mesadigital.network.UpdateLojaBody
import com.menupro.mesadigital.ui.i18n.ALL_STORE_MODULES
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.DEFAULT_STORE_MODULES
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.t
import androidx.compose.material.icons.automirrored.filled.Logout

private val AccentOrange = Color(0xFFFF6B35)
private val AccentGreen = Color(0xFF4CAF50)
private val AccentBlue = Color(0xFF2196F3)
private val AccentCyan = Color(0xFF00ACC1)
private val AccentAmber = Color(0xFFFFB300)
private val AccentRed = Color(0xFFF44336)
private val SurfaceDark = Color(0xFF1F1F1F)
private val SurfaceCard = Color(0xFF262626)

@Composable
private fun moduleLabel(key: String): String = when (key) {
    "mesas" -> t("Mesas & Garçom", "Tables & Waiter")
    "cozinha" -> t("Cozinha (KDS)", "Kitchen (KDS)")
    "delivery" -> t("Delivery & Entregador", "Delivery & Courier")
    "reservas" -> t("Reservas", "Reservations")
    "fidelidade" -> t("Fidelidade", "Loyalty")
    "gorjetas" -> t("Gorjetas", "Tips")
    "kiosk" -> t("Segurança Kiosk", "Kiosk Security")
    "relatorios" -> t("Relatórios", "Reports")
    "avaliacoes" -> t("Avaliações", "Reviews")
    "impressora" -> t("Impressora Térmica", "Thermal Printer")
    "estoque" -> t("Estoque (Contagem & Entregas)", "Stock (Counts & Receiving)")
    "compras" -> t("Compras (Pedidos PO)", "Purchasing (POs)")
    "hospitality" -> t("Hospitality & Catering B2B", "Hospitality & Catering B2B")
    else -> key
}

@Composable
private fun presetLabel(code: String): String = when (code) {
    "restaurante_completo" -> t("Restaurante Completo", "Full Restaurant")
    "cafeteria_totem" -> t("Cafeteria / Totem", "Café / Kiosk")
    "delivery_express" -> t("Delivery Express", "Delivery Express")
    else -> code
}

private fun validatePasswordClient(pwd: String): Boolean =
    pwd.length >= 8 && pwd.any { it.isLetter() } && pwd.any { it.isDigit() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuperAdminScreen(
    onLogout: () -> Unit,
    viewModel: SuperAdminViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateStoreDialog by remember { mutableStateOf(false) }
    var editingStore by remember { mutableStateOf<SuperAdminLojaApi?>(null) }
    var resettingPasswordStore by remember { mutableStateOf<SuperAdminLojaApi?>(null) }
    var togglingStore by remember { mutableStateOf<SuperAdminLojaApi?>(null) }
    var showCreateOrgDialog by remember { mutableStateOf(false) }
    var editingOrg by remember { mutableStateOf<OrganizacaoApi?>(null) }
    var ownerEditingOrg by remember { mutableStateOf<OrganizacaoApi?>(null) }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearSuccessMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            t("Super-Admin SaaS", "SaaS Super-Admin"),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            t("Lojas, Redes & Módulos", "Stores, Networks & Modules"),
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.65f)
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { AppLocaleManager.setLanguageQuick(!appLocale.isEnglish) }) {
                        Text(
                            if (appLocale.isEnglish) "EN ▸ PT" else "PT ▸ EN",
                            color = AccentCyan,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = { viewModel.loadOverview() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"), tint = Color.White)
                    }
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = t("Sair", "Sign Out"), tint = AccentRed)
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
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF1A1A1A), Color(0xFF121212))
                    )
                )
                .padding(padding)
        ) {
            val overview = uiState.overview
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SaKpiCard(
                    label = t("Lojas Totais", "Total Stores"),
                    value = (overview?.totalLojas ?: 0).toString(),
                    icon = Icons.Default.Store,
                    color = AccentOrange,
                    modifier = Modifier.weight(1f)
                )
                SaKpiCard(
                    label = t("Ativas", "Active"),
                    value = (overview?.lojasAtivas ?: 0).toString(),
                    icon = Icons.Default.CheckCircle,
                    color = AccentGreen,
                    modifier = Modifier.weight(1f)
                )
                SaKpiCard(
                    label = t("Suspensas", "Suspended"),
                    value = (overview?.lojasSuspensas ?: 0).toString(),
                    icon = Icons.Default.PauseCircle,
                    color = AccentRed,
                    modifier = Modifier.weight(1f)
                )
                SaKpiCard(
                    label = t("Redes", "Networks"),
                    value = (overview?.totalOrganizacoes ?: 0).toString(),
                    icon = Icons.Default.AccountTree,
                    color = AccentCyan,
                    modifier = Modifier.weight(1f)
                )
            }

            TabRow(
                selectedTabIndex = uiState.selectedTab,
                containerColor = Color(0xFF1E1E1E),
                contentColor = AccentOrange
            ) {
                Tab(
                    selected = uiState.selectedTab == 0,
                    onClick = { viewModel.selectTab(0) },
                    text = {
                        Text(
                            t("Lojas (${overview?.totalLojas ?: 0})", "Stores (${overview?.totalLojas ?: 0})"),
                            fontWeight = FontWeight.SemiBold,
                            color = if (uiState.selectedTab == 0) AccentOrange else Color.White.copy(alpha = 0.7f)
                        )
                    }
                )
                Tab(
                    selected = uiState.selectedTab == 1,
                    onClick = { viewModel.selectTab(1) },
                    text = {
                        Text(
                            t("Redes / Organizações (${overview?.totalOrganizacoes ?: 0})", "Networks (${overview?.totalOrganizacoes ?: 0})"),
                            fontWeight = FontWeight.SemiBold,
                            color = if (uiState.selectedTab == 1) AccentOrange else Color.White.copy(alpha = 0.7f)
                        )
                    }
                )
            }

            if (uiState.isLoading && overview == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentOrange)
                }
            } else if (uiState.selectedTab == 0) {
                StoresTab(
                    uiState = uiState,
                    onSearchChange = viewModel::updateSearch,
                    onOrgFilterChange = viewModel::selectOrgFilter,
                    onNewStore = { showCreateStoreDialog = true },
                    onEditStore = { editingStore = it },
                    onResetPassword = { resettingPasswordStore = it },
                    onToggleActive = { togglingStore = it }
                )
            } else {
                OrganizationsTab(
                    organizations = overview?.organizacoes.orEmpty(),
                    onNewOrg = { showCreateOrgDialog = true },
                    onEditOrg = { editingOrg = it },
                    onManageOwner = { ownerEditingOrg = it }
                )
            }
        }
    }

    if (showCreateStoreDialog) {
        CreateStoreDialog(
            organizations = uiState.overview?.organizacoes.orEmpty(),
            presets = uiState.overview?.presets.orEmpty(),
            isSaving = uiState.isSaving,
            onDismiss = { showCreateStoreDialog = false },
            onSubmit = { body ->
                viewModel.createStore(body) { showCreateStoreDialog = false }
            }
        )
    }

    editingStore?.let { store ->
        EditStoreModulesDialog(
            store = store,
            organizations = uiState.overview?.organizacoes.orEmpty(),
            presets = uiState.overview?.presets.orEmpty(),
            isSaving = uiState.isSaving,
            onDismiss = { editingStore = null },
            onSubmit = { body ->
                viewModel.updateStore(store.id, body) { editingStore = null }
            }
        )
    }

    resettingPasswordStore?.let { store ->
        ResetAdminPasswordDialog(
            store = store,
            isSaving = uiState.isSaving,
            onDismiss = { resettingPasswordStore = null },
            onSubmit = { newPwd ->
                viewModel.resetAdminPassword(store, newPwd) { resettingPasswordStore = null }
            }
        )
    }

    togglingStore?.let { store ->
        val suspending = store.ativa
        AlertDialog(
            onDismissRequest = { togglingStore = null },
            containerColor = SurfaceDark,
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = {
                Text(
                    if (suspending) t("Suspender Loja?", "Suspend Store?")
                    else t("Reativar Loja?", "Reactivate Store?"),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (suspending) {
                        t(
                            "A loja '${store.nome}' terá todos os logins e sessões ativas bloqueados imediatamente. Nenhum dado é perdido.",
                            "Store '${store.nome}' will have all logins and active sessions blocked immediately. No data is lost."
                        )
                    } else {
                        t(
                            "A loja '${store.nome}' voltará a aceitar logins e operações imediatamente.",
                            "Store '${store.nome}' will immediately be able to sign in and operate again."
                        )
                    },
                    color = Color.White.copy(alpha = 0.85f)
                )
            },
            dismissButton = {
                TextButton(onClick = { togglingStore = null }) {
                    Text(t("Cancelar", "Cancel"), color = Color.LightGray)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.toggleStoreActive(store)
                        togglingStore = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (suspending) AccentRed else AccentGreen,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        if (suspending) t("Suspender Agora", "Suspend Now")
                        else t("Reativar Agora", "Reactivate Now"),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }

    if (showCreateOrgDialog) {
        OrganizationDialog(
            existing = null,
            isSaving = uiState.isSaving,
            onDismiss = { showCreateOrgDialog = false },
            onSave = { nome, doc, email, tel, pais, _, _, _, _, _ ->
                viewModel.createOrganization(nome, doc, email, tel, pais) {
                    showCreateOrgDialog = false
                }
            }
        )
    }

    editingOrg?.let { org ->
        OrganizationDialog(
            existing = org,
            isSaving = uiState.isSaving,
            onDismiss = { editingOrg = null },
            onSave = { nome, doc, email, tel, pais, ativa, donoNome, donoEmail, donoNovaSenha, donoAtivo ->
                viewModel.updateOrganization(
                    org = org,
                    nome = nome,
                    documento = doc,
                    email = email,
                    telefone = tel,
                    pais = if (pais != org.pais) pais else null,
                    ativa = ativa,
                    donoNome = donoNome,
                    donoEmail = donoEmail,
                    donoNovaSenha = donoNovaSenha,
                    donoAtivo = donoAtivo
                ) {
                    editingOrg = null
                }
            }
        )
    }

    ownerEditingOrg?.let { org ->
        OrganizationOwnerDialog(
            org = org,
            isSaving = uiState.isSaving,
            onDismiss = { ownerEditingOrg = null },
            onSave = { nome, email, senha, ativo ->
                viewModel.upsertOrganizationOwner(org.id, nome, email, senha, ativo) {
                    ownerEditingOrg = null
                }
            }
        )
    }
}

@Composable
private fun SaKpiCard(
    label: String,
    value: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(color.copy(alpha = 0.2f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            }
            Column {
                Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun StoresTab(
    uiState: SuperAdminUiState,
    onSearchChange: (String) -> Unit,
    onOrgFilterChange: (String?) -> Unit,
    onNewStore: () -> Unit,
    onEditStore: (SuperAdminLojaApi) -> Unit,
    onResetPassword: (SuperAdminLojaApi) -> Unit,
    onToggleActive: (SuperAdminLojaApi) -> Unit
) {
    val orgs = uiState.overview?.organizacoes.orEmpty()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(t("Buscar loja, rede ou e-mail...", "Search store, network or email...")) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AccentOrange) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = AccentOrange,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                    cursorColor = AccentOrange
                )
            )
            Button(
                onClick = onNewStore,
                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color(0xFF1A1A1A)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(52.dp)
            ) {
                Icon(Icons.Default.AddBusiness, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(t("Nova Loja", "New Store"), fontWeight = FontWeight.Bold)
            }
        }

        if (orgs.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = uiState.selectedOrgFilterId == null,
                    onClick = { onOrgFilterChange(null) },
                    label = { Text(t("Todas", "All")) }
                )
                FilterChip(
                    selected = uiState.selectedOrgFilterId == "__none__",
                    onClick = { onOrgFilterChange("__none__") },
                    label = { Text(t("Avulsas", "Standalone")) }
                )
                orgs.forEach { org ->
                    FilterChip(
                        selected = uiState.selectedOrgFilterId == org.id,
                        onClick = { onOrgFilterChange(org.id) },
                        label = { Text("${org.nome} (${org.totalLojas})") }
                    )
                }
            }
        }

        val stores = uiState.filteredStores
        if (stores.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    t("Nenhuma loja encontrada.", "No stores found."),
                    color = Color.Gray
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(stores, key = { it.id }) { store ->
                    StoreCard(
                        store = store,
                        onEdit = { onEditStore(store) },
                        onResetPassword = { onResetPassword(store) },
                        onToggleActive = { onToggleActive(store) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StoreCard(
    store: SuperAdminLojaApi,
    onEdit: () -> Unit,
    onResetPassword: () -> Unit,
    onToggleActive: () -> Unit
) {
    val activeModules = ALL_STORE_MODULES.filter { store.modulosAtivos[it] != false }
    val disabledModules = ALL_STORE_MODULES.filter { store.modulosAtivos[it] == false }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        border = BorderStroke(
            1.dp,
            if (store.ativa) AccentGreen.copy(alpha = 0.3f) else AccentRed.copy(alpha = 0.6f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(store.nome, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        SmallBadge(
                            text = if (store.ativa) t("ATIVA", "ACTIVE") else t("SUSPENSA", "SUSPENDED"),
                            color = if (store.ativa) AccentGreen else AccentRed
                        )
                        SmallBadge(
                            text = "${store.pais} • ${store.simboloMoeda}",
                            color = AccentBlue
                        )
                        SmallBadge(
                            text = if (store.modoOperacao == "totem_pre_pago") t("Totem", "Kiosk") else t("Mesa", "Table"),
                            color = AccentCyan
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            store.organizacaoNome?.let { t("Rede: $it", "Network: $it") }
                                ?: t("Loja independente", "Standalone store"),
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp
                        )
                        Text(
                            t("${store.totalUsuarios} usuários • ${store.totalPedidos} pedidos", "${store.totalUsuarios} users • ${store.totalPedidos} orders"),
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp
                        )
                    }
                    if (!store.adminPrincipalEmail.isNullOrBlank()) {
                        Text(
                            "Admin: ${store.adminPrincipalEmail}",
                            color = AccentAmber,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Modules summary row
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    t(
                        "Módulos ativos (${activeModules.size}/${ALL_STORE_MODULES.size})",
                        "Active modules (${activeModules.size}/${ALL_STORE_MODULES.size})"
                    ),
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activeModules.forEach { key ->
                        ModuleChip(label = moduleLabel(key), enabled = true)
                    }
                    disabledModules.forEach { key ->
                        ModuleChip(label = moduleLabel(key), enabled = false)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onResetPassword) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(t("Resetar Senha", "Reset Password"), color = AccentAmber)
                }
                TextButton(onClick = onToggleActive) {
                    Icon(
                        if (store.ativa) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                        contentDescription = null,
                        tint = if (store.ativa) AccentRed else AccentGreen,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (store.ativa) t("Suspender", "Suspend") else t("Reativar", "Reactivate"),
                        color = if (store.ativa) AccentRed else AccentGreen
                    )
                }
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = onEdit,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color(0xFF1A1A1A)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(t("Editar & Módulos", "Edit & Modules"), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SmallBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.2f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.5f))
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ModuleChip(label: String, enabled: Boolean) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (enabled) AccentGreen.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f)
    ) {
        Text(
            text = if (enabled) "✓ $label" else "✕ $label",
            color = if (enabled) Color(0xFFA5D6A7) else Color.Gray,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun OrganizationsTab(
    organizations: List<OrganizacaoApi>,
    onNewOrg: () -> Unit,
    onEditOrg: (OrganizacaoApi) -> Unit,
    onManageOwner: (OrganizacaoApi) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                t(
                    "Agrupe múltiplas filiais sob o mesmo cliente/franquia.",
                    "Group multiple branches under the same client/franchise."
                ),
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onNewOrg,
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color(0xFF121212)),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(t("Nova Rede", "New Network"), fontWeight = FontWeight.Bold)
            }
        }

        if (organizations.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    t(
                        "Nenhuma rede cadastrada ainda. Crie uma para agrupar filiais (ex.: Rede Burger).",
                        "No networks created yet. Add one to group branches (e.g. Burger Group)."
                    ),
                    color = Color.Gray
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(organizations, key = { it.id }) { org ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = SurfaceCard)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(org.nome, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    val isUkOrg = org.pais.equals("UK", ignoreCase = true)
                                    SmallBadge(
                                        text = if (isUkOrg) "🇬🇧 UK • £" else "🇧🇷 BR • R$",
                                        color = if (isUkOrg) AccentCyan else AccentAmber
                                    )
                                    SmallBadge(
                                        text = if (org.ativa) t("ATIVA", "ACTIVE") else t("INATIVA", "INACTIVE"),
                                        color = if (org.ativa) AccentGreen else AccentRed
                                    )
                                }
                                Text(
                                    t("${org.totalLojas} filial(is) vinculada(s)", "${org.totalLojas} linked store(s)"),
                                    color = AccentCyan,
                                    fontSize = 12.sp
                                )
                                Text(
                                    if (!org.donoEmail.isNullOrBlank()) {
                                        val statusLabel = if (org.donoAtivo) "" else t(" (inativo)", " (inactive)")
                                        t(
                                            "Dono: ${org.donoNome.orEmpty()} • ${org.donoEmail}$statusLabel",
                                            "Owner: ${org.donoNome.orEmpty()} • ${org.donoEmail}$statusLabel"
                                        )
                                    } else {
                                        t("Sem dono de rede vinculado", "No network owner assigned")
                                    },
                                    color = if (!org.donoEmail.isNullOrBlank()) {
                                        if (org.donoAtivo) Color(0xFFA5D6A7) else AccentAmber
                                    } else Color.Gray,
                                    fontSize = 12.sp
                                )
                                if (!org.email.isNullOrBlank() || !org.documento.isNullOrBlank()) {
                                    Text(
                                        listOfNotNull(org.documento, org.email, org.telefone).joinToString(" • "),
                                        color = Color.White.copy(alpha = 0.6f),
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { onManageOwner(org) }) {
                                    Icon(Icons.Default.ManageAccounts, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(t("Dono", "Owner"), color = AccentCyan)
                                }
                                TextButton(onClick = { onEditOrg(org) }) {
                                    Icon(Icons.Default.Edit, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(t("Editar", "Edit"), color = AccentOrange)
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
private fun OrganizationDialog(
    existing: OrganizacaoApi?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        nome: String,
        doc: String?,
        email: String?,
        tel: String?,
        pais: String,
        ativa: Boolean,
        donoNome: String?,
        donoEmail: String?,
        donoNovaSenha: String?,
        donoAtivo: Boolean?
    ) -> Unit
) {
    val hasExistingOwner = !existing?.donoId.isNullOrBlank()
    val hasLinkedStores = (existing?.totalLojas ?: 0) > 0
    var nome by remember { mutableStateOf(existing?.nome.orEmpty()) }
    var doc by remember { mutableStateOf(existing?.documento.orEmpty()) }
    var email by remember { mutableStateOf(existing?.email.orEmpty()) }
    var tel by remember { mutableStateOf(existing?.telefone.orEmpty()) }
    var pais by remember { mutableStateOf(existing?.pais?.uppercase() ?: "BR") }
    var ativa by remember { mutableStateOf(existing?.ativa ?: true) }
    var donoNome by remember { mutableStateOf(existing?.donoNome.orEmpty()) }
    var donoEmail by remember { mutableStateOf(existing?.donoEmail.orEmpty()) }
    var donoNovaSenha by remember { mutableStateOf("") }
    var showOwnerPwd by remember { mutableStateOf(false) }
    var donoAtivo by remember { mutableStateOf(if (hasExistingOwner) existing!!.donoAtivo else true) }

    val ownerTouched = existing != null && (donoNome.isNotBlank() || donoEmail.isNotBlank() || donoNovaSenha.isNotBlank())
    val ownerPwdOk = when {
        existing == null -> true
        hasExistingOwner -> donoNovaSenha.isBlank() || validatePasswordClient(donoNovaSenha)
        ownerTouched -> validatePasswordClient(donoNovaSenha)
        else -> true
    }
    val ownerEmailOk = when {
        existing == null -> true
        ownerTouched -> donoEmail.isNotBlank() && donoEmail.contains("@") && donoNome.isNotBlank()
        else -> true
    }
    val canSave = nome.isNotBlank() && ownerPwdOk && ownerEmailOk && !isSaving

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(
                if (existing == null) t("Nova Rede / Organização", "New Network / Organisation")
                else t("Editar Rede", "Edit Network"),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SaTextField(value = nome, onValueChange = { nome = it }, label = t("Nome da Rede *", "Network Name *"))
                SaTextField(value = doc, onValueChange = { doc = it }, label = t("CNPJ / Company No.", "Company No. / Tax ID"))
                SaTextField(value = email, onValueChange = { email = it }, label = t("E-mail de Contato da Rede", "Network Contact Email"), keyboardType = KeyboardType.Email)
                SaTextField(value = tel, onValueChange = { tel = it }, label = t("Telefone", "Phone"), keyboardType = KeyboardType.Phone)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        t("País / Moeda / Idioma da Rede *", "Network Country / Currency / Language *"),
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = pais == "BR",
                            onClick = { if (!hasLinkedStores) pais = "BR" },
                            enabled = !hasLinkedStores,
                            label = { Text("🇧🇷 Brasil (PT • R$)") }
                        )
                        FilterChip(
                            selected = pais == "UK",
                            onClick = { if (!hasLinkedStores) pais = "UK" },
                            enabled = !hasLinkedStores,
                            label = { Text("🇬🇧 UK (EN • £)") }
                        )
                    }
                    if (hasLinkedStores) {
                        Text(
                            t(
                                "País travado enquanto houver filiais vinculadas.",
                                "Country locked while branches are linked."
                            ),
                            color = AccentAmber,
                            fontSize = 11.sp
                        )
                    }
                }
                if (existing != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(t("Rede Ativa", "Active Network"), color = Color.White)
                        Switch(checked = ativa, onCheckedChange = { ativa = it })
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                    Text(
                        t("Dono da Rede (Login)", "Network Owner (Login)"),
                        color = AccentCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        if (hasExistingOwner) {
                            t(
                                "A senha atual é protegida (criptografada). Deixe em branco para manter.",
                                "Current password is encrypted. Leave blank to keep it."
                            )
                        } else {
                            t(
                                "Opcional agora: preencha nome, e-mail e senha para criar o login do dono.",
                                "Optional now: fill name, email and password to create the owner login."
                            )
                        },
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp
                    )
                    SaTextField(value = donoNome, onValueChange = { donoNome = it }, label = t("Nome do Dono", "Owner Name"))
                    SaTextField(value = donoEmail, onValueChange = { donoEmail = it }, label = t("E-mail de login do Dono", "Owner Login Email"), keyboardType = KeyboardType.Email)
                    OutlinedTextField(
                        value = donoNovaSenha,
                        onValueChange = { donoNovaSenha = it },
                        label = {
                            Text(
                                if (hasExistingOwner) t("Nova senha (opcional)", "New password (optional)")
                                else t("Senha do Dono (mín. 8, letra+número)", "Owner password (min 8, letter+digit)")
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (showOwnerPwd) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showOwnerPwd = !showOwnerPwd }) {
                                Icon(
                                    if (showOwnerPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = Color.LightGray
                                )
                            }
                        },
                        supportingText = {
                            Text(
                                t(
                                    "Deixe em branco para manter a senha atual (mín. 8 chars, letra + número).",
                                    "Leave blank to keep current password (min 8 chars, letter + digit)."
                                ),
                                color = if (ownerPwdOk) Color.Gray else AccentRed,
                                fontSize = 11.sp
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = AccentCyan,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                            focusedLabelColor = AccentCyan,
                            unfocusedLabelColor = Color.White.copy(alpha = 0.6f),
                            cursorColor = AccentCyan
                        )
                    )
                    if (hasExistingOwner) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(t("Conta do Dono Ativa", "Owner Account Active"), color = Color.White)
                            Switch(checked = donoAtivo, onCheckedChange = { donoAtivo = it })
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.LightGray)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        nome,
                        doc,
                        email,
                        tel,
                        pais,
                        ativa,
                        donoNome.takeIf { existing != null && it.isNotBlank() },
                        donoEmail.takeIf { existing != null && it.isNotBlank() },
                        donoNovaSenha.takeIf { existing != null && it.isNotBlank() },
                        if (hasExistingOwner) donoAtivo else null
                    )
                },
                enabled = canSave,
                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color(0xFF1A1A1A))
            ) {
                Text(t("Salvar", "Save"), fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun OrganizationOwnerDialog(
    org: OrganizacaoApi,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (nome: String, email: String, senha: String?, ativo: Boolean) -> Unit
) {
    val hasExisting = !org.donoId.isNullOrBlank()
    var nome by remember { mutableStateOf(org.donoNome.orEmpty()) }
    var email by remember { mutableStateOf(org.donoEmail.orEmpty()) }
    var senha by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    var ativo by remember { mutableStateOf(if (hasExisting) org.donoAtivo else true) }

    val pwdOk = if (hasExisting) {
        senha.isBlank() || validatePasswordClient(senha)
    } else {
        validatePasswordClient(senha)
    }
    val canSave = nome.isNotBlank() && email.contains("@") && pwdOk && !isSaving

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Column {
                Text(
                    if (hasExisting) t("Dono da Rede", "Network Owner")
                    else t("Criar Dono da Rede", "Create Network Owner"),
                    fontWeight = FontWeight.Bold
                )
                Text(org.nome, fontSize = 12.sp, color = AccentCyan)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    t(
                        "Este login vê todas as filiais desta rede e entra em qualquer unidade sem fazer logout.",
                        "This login sees all branches in this network and switches into any branch without signing out."
                    ),
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp
                )
                SaTextField(
                    value = nome,
                    onValueChange = { nome = it },
                    label = t("Nome completo *", "Full name *")
                )
                SaTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = t("E-mail de login *", "Sign-in email *"),
                    keyboardType = KeyboardType.Email
                )
                OutlinedTextField(
                    value = senha,
                    onValueChange = { senha = it },
                    label = {
                        Text(
                            if (hasExisting) t("Nova senha (opcional)", "New password (optional)")
                            else t("Senha (mín. 8, letra+número) *", "Password (min 8, letter+digit) *")
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPwd = !showPwd }) {
                            Icon(
                                if (showPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null,
                                tint = Color.LightGray
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = AccentCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        focusedLabelColor = AccentCyan,
                        unfocusedLabelColor = Color.White.copy(alpha = 0.6f),
                        cursorColor = AccentCyan
                    )
                )
                if (!pwdOk && senha.isNotBlank()) {
                    Text(
                        t(
                            "A senha precisa de 8+ caracteres, com ao menos 1 letra e 1 número.",
                            "Password must be 8+ characters with at least 1 letter and 1 digit."
                        ),
                        color = AccentAmber,
                        fontSize = 11.sp
                    )
                }
                if (hasExisting) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(t("Conta Ativa", "Account Active"), color = Color.White)
                        Switch(checked = ativo, onCheckedChange = { ativo = it })
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.LightGray)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(nome, email, senha.takeIf { it.isNotBlank() }, ativo) },
                enabled = canSave,
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color(0xFF121212))
            ) {
                Text(t("Salvar", "Save"), fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun CreateStoreDialog(
    organizations: List<OrganizacaoApi>,
    presets: List<StorePresetApi>,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (CreateLojaBody) -> Unit
) {
    var nome by remember { mutableStateOf("") }
    var selectedOrgId by remember { mutableStateOf<String?>(null) }
    var pais by remember { mutableStateOf("BR") }
    var selectedPreset by remember { mutableStateOf("restaurante_completo") }
    var modoOperacao by remember { mutableStateOf("mesa_pos_pago") }
    var qtdMesas by remember { mutableStateOf("8") }
    var modulos by remember { mutableStateOf(DEFAULT_STORE_MODULES) }
    var adminNome by remember { mutableStateOf("") }
    var adminEmail by remember { mutableStateOf("") }
    var adminSenha by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }

    val pwdValid = validatePasswordClient(adminSenha)
    val canSubmit = nome.isNotBlank() && adminNome.isNotBlank() && adminEmail.contains("@") && pwdValid && !isSaving

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 760.dp)
                .fillMaxHeight(0.92f)
                .imePadding(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceDark)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF282828))
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(t("Nova Loja Multi-Tenant", "New Multi-Tenant Store"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = Color.White)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SaTextField(value = nome, onValueChange = { nome = it }, label = t("Nome da Loja *", "Store Name *"))

                    val selectedOrg = organizations.firstOrNull { it.id == selectedOrgId }
                    if (organizations.isNotEmpty()) {
                        OrgSelectorRow(
                            organizations = organizations,
                            selectedOrgId = selectedOrgId,
                            onSelect = { orgId ->
                                selectedOrgId = orgId
                                organizations.firstOrNull { it.id == orgId }?.let { org ->
                                    pais = org.pais.uppercase()
                                }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(t("Região / Moeda", "Region / Currency"), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = pais == "BR",
                                    onClick = { if (selectedOrg == null) pais = "BR" },
                                    enabled = selectedOrg == null,
                                    label = { Text("BR • R$") }
                                )
                                FilterChip(
                                    selected = pais == "UK",
                                    onClick = { if (selectedOrg == null) pais = "UK" },
                                    enabled = selectedOrg == null,
                                    label = { Text("UK • £") }
                                )
                            }
                            if (selectedOrg != null) {
                                Text(
                                    t("Herdado da rede selecionada", "Inherited from selected network"),
                                    color = AccentCyan,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(t("Modo de Operação", "Operation Mode"), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = modoOperacao == "mesa_pos_pago",
                                    onClick = { modoOperacao = "mesa_pos_pago" },
                                    label = { Text(t("Mesa", "Table")) }
                                )
                                FilterChip(
                                    selected = modoOperacao == "totem_pre_pago",
                                    onClick = { modoOperacao = "totem_pre_pago" },
                                    label = { Text(t("Totem", "Kiosk")) }
                                )
                            }
                        }
                    }

                    // Presets
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(t("Modelo Pronto (Preset)", "Quick Preset"), color = AccentOrange, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            presets.forEach { preset ->
                                FilterChip(
                                    selected = selectedPreset == preset.code,
                                    onClick = {
                                        selectedPreset = preset.code
                                        modoOperacao = preset.modoOperacao
                                        qtdMesas = preset.quantidadeMesasSugerida.toString()
                                        modulos = DEFAULT_STORE_MODULES + preset.modulosAtivos
                                    },
                                    label = { Text(presetLabel(preset.code)) }
                                )
                            }
                        }
                    }

                    SaTextField(
                        value = qtdMesas,
                        onValueChange = { if (it.all(Char::isDigit)) qtdMesas = it },
                        label = t("Qtd. inicial de mesas (0 para só balcão)", "Initial table count (0 for counter only)"),
                        keyboardType = KeyboardType.Number
                    )

                    ModulesSwitchGrid(
                        modulos = modulos,
                        onToggle = { key, enabled -> modulos = modulos.toMutableMap().apply { put(key, enabled) } }
                    )

                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                    Text(t("Administrador Inicial da Loja", "Initial Store Admin"), color = AccentAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    SaTextField(value = adminNome, onValueChange = { adminNome = it }, label = t("Nome do Admin *", "Admin Name *"))
                    SaTextField(value = adminEmail, onValueChange = { adminEmail = it }, label = t("E-mail do Admin *", "Admin Email *"), keyboardType = KeyboardType.Email)
                    OutlinedTextField(
                        value = adminSenha,
                        onValueChange = { adminSenha = it },
                        label = { Text(t("Senha inicial *", "Initial Password *")) },
                        supportingText = {
                            Text(
                                t("Mínimo 8 caracteres, com letra e número.", "At least 8 chars, including a letter and a number."),
                                color = if (adminSenha.isEmpty() || pwdValid) Color.Gray else AccentRed
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPwd = !showPwd }) {
                                Icon(
                                    if (showPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = Color.LightGray
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = AccentOrange,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.3f)
                        )
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF282828))
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(t("Cancelar", "Cancel"), color = Color.LightGray)
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = {
                            onSubmit(
                                CreateLojaBody(
                                    nome = nome.trim(),
                                    organizacaoId = selectedOrgId,
                                    pais = pais,
                                    modoOperacao = modoOperacao,
                                    preset = selectedPreset,
                                    modulosAtivos = modulos,
                                    quantidadeMesas = qtdMesas.toIntOrNull() ?: 0,
                                    adminNome = adminNome.trim(),
                                    adminEmail = adminEmail.trim().lowercase(),
                                    adminSenha = adminSenha
                                )
                            )
                        },
                        enabled = canSubmit,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color(0xFF1A1A1A))
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF1A1A1A))
                        } else {
                            Text(t("Criar Loja", "Create Store"), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditStoreModulesDialog(
    store: SuperAdminLojaApi,
    organizations: List<OrganizacaoApi>,
    presets: List<StorePresetApi>,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (UpdateLojaBody) -> Unit
) {
    var nome by remember { mutableStateOf(store.nome) }
    var selectedOrgId by remember { mutableStateOf(store.organizacaoId) }
    var pais by remember { mutableStateOf(store.pais) }
    var modoOperacao by remember { mutableStateOf(store.modoOperacao) }
    var modulos by remember { mutableStateOf(DEFAULT_STORE_MODULES + store.modulosAtivos) }
    var adminNome by remember { mutableStateOf(store.adminPrincipalNome.orEmpty()) }
    var adminEmail by remember { mutableStateOf(store.adminPrincipalEmail.orEmpty()) }
    var adminNovaSenha by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }

    val pwdValid = adminNovaSenha.isBlank() || validatePasswordClient(adminNovaSenha)
    val emailValid = adminEmail.isBlank() || adminEmail.contains("@")
    val canSave = nome.isNotBlank() && pwdValid && emailValid && !isSaving

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 760.dp)
                .fillMaxHeight(0.9f)
                .imePadding(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceDark)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF282828))
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(t("Editar Loja & Módulos", "Edit Store & Modules"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = Color.White)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SaTextField(value = nome, onValueChange = { nome = it }, label = t("Nome da Loja", "Store Name"))

                    val selectedEditOrg = organizations.firstOrNull { it.id == selectedOrgId }
                    if (organizations.isNotEmpty()) {
                        OrgSelectorRow(
                            organizations = organizations,
                            selectedOrgId = selectedOrgId,
                            onSelect = { orgId ->
                                selectedOrgId = orgId
                                organizations.firstOrNull { it.id == orgId }?.let { org ->
                                    pais = org.pais.uppercase()
                                }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(t("Região / Moeda", "Region / Currency"), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = pais == "BR",
                                    onClick = { if (selectedEditOrg == null) pais = "BR" },
                                    enabled = selectedEditOrg == null,
                                    label = { Text("BR • R$") }
                                )
                                FilterChip(
                                    selected = pais == "UK",
                                    onClick = { if (selectedEditOrg == null) pais = "UK" },
                                    enabled = selectedEditOrg == null,
                                    label = { Text("UK • £") }
                                )
                            }
                            if (selectedEditOrg != null) {
                                Text(
                                    t("Herdado da rede selecionada", "Inherited from selected network"),
                                    color = AccentCyan,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(t("Modo", "Mode"), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = modoOperacao == "mesa_pos_pago", onClick = { modoOperacao = "mesa_pos_pago" }, label = { Text(t("Mesa", "Table")) })
                                FilterChip(selected = modoOperacao == "totem_pre_pago", onClick = { modoOperacao = "totem_pre_pago" }, label = { Text(t("Totem", "Kiosk")) })
                            }
                        }
                    }

                    if (presets.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(t("Aplicar Preset Rápido", "Apply Quick Preset"), color = AccentCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                presets.forEach { preset ->
                                    AssistChip(
                                        onClick = {
                                            modoOperacao = preset.modoOperacao
                                            modulos = DEFAULT_STORE_MODULES + preset.modulosAtivos
                                        },
                                        label = { Text(presetLabel(preset.code)) }
                                    )
                                }
                            }
                        }
                    }

                    ModulesSwitchGrid(
                        modulos = modulos,
                        onToggle = { key, enabled -> modulos = modulos.toMutableMap().apply { put(key, enabled) } }
                    )

                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                    Text(
                        t("Administrador da Loja", "Store Admin"),
                        color = AccentAmber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        t(
                            "A senha atual é protegida (criptografada). Deixe em branco para manter.",
                            "Current password is encrypted. Leave blank to keep it."
                        ),
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp
                    )
                    SaTextField(
                        value = adminNome,
                        onValueChange = { adminNome = it },
                        label = t("Nome do Admin", "Admin Name")
                    )
                    SaTextField(
                        value = adminEmail,
                        onValueChange = { adminEmail = it },
                        label = t("E-mail do Admin", "Admin Email"),
                        keyboardType = KeyboardType.Email
                    )
                    OutlinedTextField(
                        value = adminNovaSenha,
                        onValueChange = { adminNovaSenha = it },
                        label = { Text(t("Nova senha (opcional)", "New password (optional)")) },
                        supportingText = {
                            Text(
                                t(
                                    "Deixe em branco para manter a senha atual (mín. 8 chars, letra + número).",
                                    "Leave blank to keep current password (min 8 chars, letter + digit)."
                                ),
                                color = if (pwdValid) Color.Gray else AccentRed
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPwd = !showPwd }) {
                                Icon(
                                    if (showPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = Color.LightGray
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = AccentOrange,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.3f)
                        )
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF282828))
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(t("Cancelar", "Cancel"), color = Color.LightGray)
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = {
                            onSubmit(
                                UpdateLojaBody(
                                    nome = nome.trim(),
                                    organizacaoId = selectedOrgId,
                                    limparOrganizacao = selectedOrgId == null && store.organizacaoId != null,
                                    pais = if (pais != store.pais) pais else null,
                                    modoOperacao = modoOperacao,
                                    modulosAtivos = modulos,
                                    adminNome = adminNome.trim().takeIf { it.isNotBlank() },
                                    adminEmail = adminEmail.trim().lowercase().takeIf { it.isNotBlank() },
                                    adminNovaSenha = adminNovaSenha.takeIf { it.isNotBlank() }
                                )
                            )
                        },
                        enabled = canSave,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color(0xFF1A1A1A))
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF1A1A1A))
                        } else {
                            Text(t("Salvar Alterações", "Save Changes"), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OrgSelectorRow(
    organizations: List<OrganizacaoApi>,
    selectedOrgId: String?,
    onSelect: (String?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t("Rede / Organização (opcional)", "Network / Organisation (optional)"), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedOrgId == null,
                onClick = { onSelect(null) },
                label = { Text(t("Nenhuma (avulsa)", "None (standalone)")) }
            )
            organizations.forEach { org ->
                val flag = if (org.pais.equals("UK", ignoreCase = true)) "🇬🇧" else "🇧🇷"
                FilterChip(
                    selected = selectedOrgId == org.id,
                    onClick = { onSelect(org.id) },
                    label = { Text("$flag ${org.nome}") }
                )
            }
        }
    }
}

@Composable
private fun ModulesSwitchGrid(
    modulos: Map<String, Boolean>,
    onToggle: (String, Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            t("Módulos Liberados para esta Loja", "Enabled Modules for this Store"),
            color = AccentOrange,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp
        )
        Text(
            t(
                "Base sempre ativa: Cardápio, Till (Caixa), Usuários e Configurações.",
                "Always enabled: Menu, Till, Users and Settings."
            ),
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 11.sp
        )
        ALL_STORE_MODULES.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { key ->
                    val enabled = modulos[key] != false
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onToggle(key, !enabled) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (enabled) AccentGreen.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f),
                        border = BorderStroke(
                            1.dp,
                            if (enabled) AccentGreen.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.12f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                moduleLabel(key),
                                color = if (enabled) Color.White else Color.Gray,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = enabled,
                                onCheckedChange = { onToggle(key, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = AccentGreen
                                )
                            )
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ResetAdminPasswordDialog(
    store: SuperAdminLojaApi,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var novaSenha by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    val valid = validatePasswordClient(novaSenha)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(t("Resetar Senha do Admin", "Reset Admin Password"), fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    t(
                        "Loja: ${store.nome}\nAdmin: ${store.adminPrincipalEmail ?: "—"}",
                        "Store: ${store.nome}\nAdmin: ${store.adminPrincipalEmail ?: "—"}"
                    ),
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 13.sp
                )
                OutlinedTextField(
                    value = novaSenha,
                    onValueChange = { novaSenha = it },
                    label = { Text(t("Nova Senha", "New Password")) },
                    supportingText = {
                        Text(
                            t("Mín. 8 caracteres, letra e número.", "Min. 8 chars, letter and number."),
                            color = if (novaSenha.isEmpty() || valid) Color.Gray else AccentRed
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPwd = !showPwd }) {
                            Icon(
                                if (showPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null,
                                tint = Color.LightGray
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = AccentOrange,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.3f)
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.LightGray)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(novaSenha) },
                enabled = valid && !isSaving,
                colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color(0xFF1A1A1A))
            ) {
                Text(t("Redefinir Senha", "Reset Password"), fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun SaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedBorderColor = AccentOrange,
            unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
            focusedLabelColor = AccentOrange,
            unfocusedLabelColor = Color.White.copy(alpha = 0.55f),
            cursorColor = AccentOrange
        )
    )
}

