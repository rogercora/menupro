package com.menupro.mesadigital.ui.hospitality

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.menupro.mesadigital.network.*
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.UK_14_ALLERGENS
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import java.time.LocalDate

private val AccentOrange = Color(0xFFFF6B35)
private val AccentGreen = Color(0xFF10B981)
private val AccentSky = Color(0xFF0284C7)
private val AccentAmber = Color(0xFFF59E0B)
private val AccentRed = Color(0xFFEF4444)
private val CardBg = Color(0xFF1E1E1E)
private val SurfaceBg = Color(0xFF121212)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HospitalityScreen(
    onNavigateBack: (() -> Unit)? = null,
    onLogout: (() -> Unit)? = null,
    viewModel: HospitalityViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val dash = uiState.dashboard
    val isManager = dash?.isManager == true

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Board, 1=Quotes/Events, 2=Packages & Config, 3=B2B Clients
    var boardFilter by remember { mutableStateOf("active") }
    var noteDialogEvent by remember { mutableStateOf<HospitalityEventApi?>(null) }
    var quoteDialogEvent by remember { mutableStateOf<HospitalityEventApi?>(null) }
    var billingDialogEvent by remember { mutableStateOf<HospitalityEventApi?>(null) }
    var showCreateEventDialog by remember { mutableStateOf(false) }
    var prefillClient by remember { mutableStateOf<HospitalityClientApi?>(null) }
    var editingPkg by remember { mutableStateOf<HospitalityPackageApi?>(null) }
    var showCreatePkgDialog by remember { mutableStateOf(false) }
    var showCreateClientDialog by remember { mutableStateOf(false) }
    var showShareLinksDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.error, uiState.message) {
        val msg = uiState.error ?: uiState.message
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = SurfaceBg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(t("Hospitality & Catering", "Hospitality & Catering"), fontWeight = FontWeight.Bold, color = Color.White)
                        Text(
                            dash?.storeName?.takeIf { it.isNotBlank() } ?: t("Eventos corporativos B2B", "Corporate B2B events"),
                            fontSize = 12.sp,
                            color = Color.LightGray
                        )
                    }
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"), tint = Color.White)
                        }
                    }
                },
                actions = {
                    val slug = dash?.config?.slug.orEmpty()
                    if (slug.isNotBlank()) {
                        TextButton(onClick = { showShareLinksDialog = true }) {
                            Icon(Icons.Default.Share, contentDescription = null, tint = AccentSky, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(t("Link PWA", "Portal Link"), color = AccentSky, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    IconButton(onClick = { viewModel.loadDashboard() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"), tint = Color.White)
                    }
                    if (onLogout != null) {
                        IconButton(onClick = onLogout) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = t("Sair", "Sign Out"), tint = AccentRed)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF1A1A1A))
            )
        },
        floatingActionButton = {
            if (isManager && (selectedTab == 0 || selectedTab == 1)) {
                ExtendedFloatingActionButton(
                    onClick = { viewModel.clearDialogError(); prefillClient = null; showCreateEventDialog = true },
                    containerColor = AccentOrange,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text(t("Novo Evento", "New Event"), fontWeight = FontWeight.Bold) }
                )
            } else if (isManager && selectedTab == 2) {
                ExtendedFloatingActionButton(
                    onClick = { viewModel.clearDialogError(); editingPkg = null; showCreatePkgDialog = true },
                    containerColor = AccentOrange,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text(t("Novo Pacote / Extra", "New Package / Extra"), fontWeight = FontWeight.Bold) }
                )
            } else if (isManager && selectedTab == 3) {
                ExtendedFloatingActionButton(
                    onClick = { viewModel.clearDialogError(); showCreateClientDialog = true },
                    containerColor = AccentSky,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text(t("Novo Cliente B2B", "New B2B Client"), fontWeight = FontWeight.Bold) }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            // KPI Row
            val sum = dash?.summary
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isManager) {
                    KpiPill(t("Orçamentos", "Pending Quotes"), "${sum?.pendingQuotes ?: 0}", AccentOrange)
                }
                KpiPill(t("Hoje", "Today"), "${sum?.todayEvents ?: 0}", AccentGreen)
                KpiPill(t("Confirmados", "Upcoming"), "${sum?.upcomingEvents ?: 0}", AccentSky)
                KpiPill(t("Recolher Material", "To Collect"), "${sum?.awaitingCollection ?: 0}", AccentAmber)
                if (isManager) {
                    KpiPill(t("A Faturar / Receber", "Unbilled"), formatMoney(sum?.unbilledTotal ?: 0.0), AccentGreen)
                }
            }

            if (isManager) {
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color(0xFF1A1A1A),
                    contentColor = AccentOrange
                ) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text(t("Execução", "Board")) })
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            val badge = (sum?.pendingQuotes ?: 0) + (sum?.quotesSent ?: 0)
                            Text(if (badge > 0) "${t("Orçamentos", "Quotes")} ($badge)" else t("Orçamentos", "Quotes"))
                        }
                    )
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text(t("Pacotes & Regras", "Packages")) })
                    Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text(t("Clientes B2B", "B2B Clients")) })
                }
            }

            Spacer(Modifier.height(10.dp))

            if (uiState.isLoading && dash == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentOrange)
                }
                return@Column
            }

            when {
                selectedTab == 0 || !isManager -> ExecutionBoardTab(
                    events = dash?.events.orEmpty(),
                    filter = boardFilter,
                    onFilterChange = { boardFilter = it },
                    onNextStatus = { ev, next -> viewModel.updateEventStatus(ev.id, status = next, assumeOwnership = true) },
                    onToggleEquip = { ev -> viewModel.updateEventStatus(ev.id, equipamentosRecolhidos = !ev.equipamentosRecolhidos) },
                    onOpenNotes = { noteDialogEvent = it }
                )
                selectedTab == 1 -> QuotesEventsTab(
                    events = dash?.events.orEmpty(),
                    onEditQuote = { viewModel.clearDialogError(); quoteDialogEvent = it },
                    onBilling = { viewModel.clearDialogError(); billingDialogEvent = it },
                    onCopyTrack = { ev ->
                        clipboard.setText(AnnotatedString(viewModel.trackUrl(ev.tokenAcompanhamento)))
                        viewModel.showToast(AppLocaleManager.t("Link de acompanhamento copiado!", "Tracking link copied!"))
                    },
                    onCancel = { ev -> viewModel.updateEventStatus(ev.id, status = "cancelled") }
                )
                selectedTab == 2 -> PackagesAndConfigTab(
                    config = dash?.config,
                    packages = dash?.packages.orEmpty(),
                    onSaveConfig = { slug, hours, title, desc, ret ->
                        viewModel.saveConfig(slug, hours, title, desc, ret)
                    },
                    onEditPkg = { viewModel.clearDialogError(); editingPkg = it; showCreatePkgDialog = true },
                    onDeletePkg = { viewModel.deletePackage(it.id) }
                )
                selectedTab == 3 -> ClientsTab(
                    clients = dash?.clients.orEmpty(),
                    onBookForClient = { c -> viewModel.clearDialogError(); prefillClient = c; showCreateEventDialog = true },
                    onDeleteClient = { viewModel.deleteClient(it.id) }
                )
            }
        }
    }

    noteDialogEvent?.let { ev ->
        EventNotesDialog(
            event = ev,
            isManager = isManager,
            onSend = { msg, canal -> viewModel.postMessage(ev.id, msg, canal) },
            onDismiss = { noteDialogEvent = null }
        )
    }

    quoteDialogEvent?.let { ev ->
        QuoteEditorDialog(
            event = ev,
            packages = dash?.packages.orEmpty(),
            isSaving = uiState.isSaving,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onSave = { status, items, adj, fee, kitchen, reply, chefNotes, po, collectTime ->
                viewModel.saveQuote(ev.id, status, items, adj, fee, kitchen, reply, chefNotes, po, collectTime) {
                    quoteDialogEvent = null
                }
            },
            onDismiss = { quoteDialogEvent = null; viewModel.clearDialogError() }
        )
    }

    billingDialogEvent?.let { ev ->
        BillingDialog(
            event = ev,
            isSaving = uiState.isSaving,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onSave = { payStatus, method, ref, po ->
                viewModel.updateBilling(ev.id, payStatus, method, ref, po) {
                    billingDialogEvent = null
                }
            },
            onDismiss = { billingDialogEvent = null; viewModel.clearDialogError() }
        )
    }

    if (showCreateEventDialog) {
        CreateEventDialog(
            packages = dash?.packages.orEmpty(),
            prefill = prefillClient,
            isSaving = uiState.isSaving,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onCreate = { org, cName, cEmail, po, title, date, start, collect, room, guests, pkgId, extras, notes, chefNotes, kitchen ->
                viewModel.createInternalEvent(org, cName, cEmail, po, title, date, start, collect, room, guests, pkgId, extras, notes, chefNotes, kitchen) {
                    showCreateEventDialog = false
                }
            },
            onDismiss = { showCreateEventDialog = false; viewModel.clearDialogError() }
        )
    }

    if (showCreatePkgDialog) {
        PackageEditorDialog(
            initial = editingPkg,
            isSaving = uiState.isSaving,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onSave = { body ->
                viewModel.upsertPackage(editingPkg?.id, body) {
                    showCreatePkgDialog = false
                }
            },
            onDismiss = { showCreatePkgDialog = false; viewModel.clearDialogError() }
        )
    }

    if (showCreateClientDialog) {
        CreateClientDialog(
            isSaving = uiState.isSaving,
            serverError = uiState.dialogError,
            onClearError = { viewModel.clearDialogError() },
            onCreate = { org, name, email, phone, po ->
                viewModel.createClient(org, name, email, phone, po) {
                    showCreateClientDialog = false
                }
            },
            onDismiss = { showCreateClientDialog = false; viewModel.clearDialogError() }
        )
    }

    if (showShareLinksDialog && dash != null) {
        val slug = dash.config.slug
        val onlineUrl = viewModel.renderPortalUrl(slug)
        val localUrl = viewModel.localPortalUrl(slug)
        AlertDialog(
            onDismissRequest = { showShareLinksDialog = false },
            title = { Text("${dash.storeName} — ${t("Links do Portal Cliente", "Customer Portal Links")}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        t(
                            "Cada loja tem seu próprio link exclusivo para não misturar pacotes entre empresas:",
                            "Each store has its own dedicated link so customers only see this venue's packages:"
                        ),
                        fontSize = 13.sp,
                        color = Color.LightGray
                    )
                    Surface(color = Color(0xFF1E293B), shape = RoundedCornerShape(10.dp)) {
                        Column(Modifier.padding(12.dp).fillMaxWidth()) {
                            Text(t("🌐 Link 4G / Online (Render)", "🌐 4G / Live Link (Render)"), fontWeight = FontWeight.Bold, color = AccentGreen, fontSize = 12.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(onlineUrl, color = Color.White, fontSize = 12.sp)
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(onlineUrl))
                                viewModel.showToast(AppLocaleManager.t("Link 4G (Render) copiado!", "Render 4G link copied!"))
                            }) { Text(t("Copiar Link 4G", "Copy 4G Link"), color = AccentSky) }
                        }
                    }
                    Surface(color = Color(0xFF1E293B), shape = RoundedCornerShape(10.dp)) {
                        Column(Modifier.padding(12.dp).fillMaxWidth()) {
                            Text(t("💻 Teste Local no PC", "💻 Local PC Test Link"), fontWeight = FontWeight.Bold, color = AccentAmber, fontSize = 12.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(localUrl, color = Color.White, fontSize = 12.sp)
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(localUrl))
                                viewModel.showToast(AppLocaleManager.t("Link local copiado!", "Local link copied!"))
                            }) { Text(t("Copiar Link Local", "Copy Local Link"), color = AccentSky) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showShareLinksDialog = false }) { Text(t("Fechar", "Close")) }
            }
        )
    }
}

@Composable
private fun KpiPill(label: String, value: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.14f)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = color)
            Text(label, fontSize = 11.sp, color = Color.LightGray, maxLines = 1)
        }
    }
}

@Composable
private fun ExecutionBoardTab(
    events: List<HospitalityEventApi>,
    filter: String,
    onFilterChange: (String) -> Unit,
    onNextStatus: (HospitalityEventApi, String) -> Unit,
    onToggleEquip: (HospitalityEventApi) -> Unit,
    onOpenNotes: (HospitalityEventApi) -> Unit
) {
    val todayStr = remember { LocalDate.now().toString() }
    val filtered = remember(events, filter) {
        when (filter) {
            "active" -> events.filter { it.status in setOf("confirmed", "preparing", "serving") }
            "today" -> events.filter { it.dataEvento == todayStr && it.status != "cancelled" }
            "collect" -> events.filter { it.status == "completed" && !it.equipamentosRecolhidos && it.equipamentosRetorno.isNotEmpty() }
            else -> events
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = filter == "active", onClick = { onFilterChange("active") }, label = { Text(t("Agenda Ativa", "Active Board")) })
            FilterChip(selected = filter == "today", onClick = { onFilterChange("today") }, label = { Text(t("Hoje", "Today")) })
            FilterChip(selected = filter == "collect", onClick = { onFilterChange("collect") }, label = { Text(t("Recolher", "Collect Return")) })
            FilterChip(selected = filter == "all", onClick = { onFilterChange("all") }, label = { Text(t("Todos", "All")) })
        }

        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(t("Nenhum evento nesta fila.", "No hospitality events here."), color = Color.Gray)
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 88.dp)
            ) {
                items(filtered, key = { it.id }) { ev ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBg),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${ev.codigo} · ${ev.tituloEvento}", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
                                StatusBadge(ev.status)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "📅 ${ev.dataEvento}  ⏰ ${ev.horaInicio}${ev.horaRecolhimento?.let { " → Rec. $it" } ?: ""}  •  👥 ${ev.quantidadePessoas} pax",
                                color = AccentSky,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "📍 ${ev.localSala} · ${ev.organizacaoNome}${ev.costCentrePo?.let { " ($it)" } ?: ""}",
                                color = Color.LightGray,
                                fontSize = 13.sp
                            )

                            if (ev.envolveCozinha) {
                                Spacer(Modifier.height(6.dp))
                                Surface(color = AccentAmber.copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
                                    Text(
                                        t("👨‍🍳 Envolve Cozinha (Chef)", "👨‍🍳 Chef / Kitchen Prep"),
                                        color = AccentAmber,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            if (ev.itens.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                ev.itens.forEach { it ->
                                    Text("• ${it.quantidade}× ${it.nome}", color = Color(0xFFE2E8F0), fontSize = 13.sp)
                                }
                            }

                            if (ev.alergenosEvento.isNotEmpty() || ev.restricoesDieteticas.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "⚠️ ${(ev.restricoesDieteticas + ev.alergenosEvento).joinToString(", ")}",
                                    color = AccentRed,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                )
                            }

                            if (!ev.notasCozinhaChef.isNullOrBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text("📝 Chef: ${ev.notasCozinhaChef}", color = AccentAmber, fontSize = 12.sp)
                            }

                            if (ev.equipamentosRetorno.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "🧺 ${ev.equipamentosRetorno.joinToString(", ")}",
                                        color = Color.LightGray,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    TextButton(onClick = { onToggleEquip(ev) }) {
                                        Text(
                                            if (ev.equipamentosRecolhidos) t("✓ Recolhido", "✓ Returned") else t("Marcar Recolhido", "Mark Returned"),
                                            color = if (ev.equipamentosRecolhidos) AccentGreen else AccentAmber,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onOpenNotes(ev) }) {
                                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(t("Notas (${ev.mensagens.size})", "Notes (${ev.mensagens.size})"))
                                }
                                val nextAction = when (ev.status) {
                                    "confirmed" -> "preparing" to t("Iniciar Preparo", "Start Preparing")
                                    "preparing" -> "serving" to t("Montado / Servindo", "Mark Serving")
                                    "serving" -> "completed" to t("Finalizar", "Complete")
                                    else -> null
                                }
                                if (nextAction != null) {
                                    Button(
                                        onClick = { onNextStatus(ev, nextAction.first) },
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentGreen),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(nextAction.second, fontWeight = FontWeight.Bold, color = Color.White)
                                    }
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
private fun QuotesEventsTab(
    events: List<HospitalityEventApi>,
    onEditQuote: (HospitalityEventApi) -> Unit,
    onBilling: (HospitalityEventApi) -> Unit,
    onCopyTrack: (HospitalityEventApi) -> Unit,
    onCancel: (HospitalityEventApi) -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 88.dp)
    ) {
        items(events, key = { it.id }) { ev ->
            Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("${ev.codigo} · ${ev.tituloEvento}", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 15.sp)
                            Text("${ev.organizacaoNome} · ${ev.contatoNome} (${ev.contatoEmail})", color = Color.LightGray, fontSize = 12.sp)
                            Text("${ev.dataEvento} ${ev.horaInicio} · ${ev.quantidadePessoas} pax · ${ev.localSala}", color = AccentSky, fontSize = 12.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            StatusBadge(ev.status)
                            Spacer(Modifier.height(4.dp))
                            Text(formatMoney(ev.totalFinal), fontWeight = FontWeight.ExtraBold, color = AccentGreen, fontSize = 15.sp)
                            Text(ev.pagamentoStatus.uppercase(), fontSize = 11.sp, color = Color.Gray)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onEditQuote(ev) },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentOrange)
                        ) {
                            Text(t("Orçamento / Confirmar", "Quote / Confirm"), color = Color.White)
                        }
                        OutlinedButton(onClick = { onBilling(ev) }) {
                            Text(t("Fatura / Pagamento", "B2B Billing"))
                        }
                        OutlinedButton(onClick = { onCopyTrack(ev) }) {
                            Text(t("Link Cliente", "Track Link"))
                        }
                        if (ev.status != "cancelled" && ev.status != "completed") {
                            TextButton(onClick = { onCancel(ev) }) {
                                Text(t("Cancelar", "Cancel"), color = AccentRed)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PackagesAndConfigTab(
    config: HospitalityConfigApi?,
    packages: List<HospitalityPackageApi>,
    onSaveConfig: (String, Int, String?, String?, List<String>) -> Unit,
    onEditPkg: (HospitalityPackageApi) -> Unit,
    onDeletePkg: (HospitalityPackageApi) -> Unit
) {
    var slug by remember(config?.slug) { mutableStateOf(config?.slug.orEmpty()) }
    var leadHours by remember(config?.antecedenciaMinimaHoras) { mutableStateOf((config?.antecedenciaMinimaHoras ?: 24).toString()) }
    var title by remember(config?.tituloPortal) { mutableStateOf(config?.tituloPortal.orEmpty()) }
    var desc by remember(config?.descricaoPortal) { mutableStateOf(config?.descricaoPortal.orEmpty()) }
    var retItems by remember(config?.itensDevolucaoPadrao) { mutableStateOf(config?.itensDevolucaoPadrao?.joinToString(", ").orEmpty()) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 88.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t("Configurações do Portal & Antecedência Mínima", "Portal Settings & Min Lead Time"), fontWeight = FontWeight.Bold, color = AccentOrange)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = slug,
                            onValueChange = { slug = it },
                            label = { Text("Slug URL (/hospitality/...)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = leadHours,
                            onValueChange = { leadHours = it.filter(Char::isDigit) },
                            label = { Text(t("Antecedência (h)", "Min Notice (h)")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(130.dp),
                            singleLine = true
                        )
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(t("Título Portal", "Portal Title")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text(t("Descrição", "Description")) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = retItems, onValueChange = { retItems = it }, label = { Text(t("Materiais padrão p/ recolher", "Default return equipment")) }, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            onSaveConfig(
                                slug,
                                leadHours.toIntOrNull() ?: 24,
                                title.ifBlank { null },
                                desc.ifBlank { null },
                                retItems.split(",").map { it.trim() }.filter { it.isNotBlank() }
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGreen)
                    ) {
                        Text(t("Salvar Regras", "Save Portal Rules"), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        items(packages, key = { it.id }) { pkg ->
            Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier.padding(14.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${if (pkg.tipo == "extra") "[EXTRA] " else ""}${pkg.nome}",
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            "${formatMoney(pkg.preco)} ${if (pkg.tipo == "extra") "/un" else t("/pessoa", "/pp")} · Mín ${pkg.minimoPessoas} · ${if (pkg.envolveCozinha) t("Cozinha", "Kitchen Prep") else t("Copa/Hospitality", "Hospitality")}",
                            color = AccentSky,
                            fontSize = 12.sp
                        )
                        if (pkg.alergenos.isNotEmpty()) {
                            Text("⚠️ ${pkg.alergenos.joinToString(", ")}", color = AccentRed, fontSize = 11.sp)
                        }
                    }
                    Row {
                        IconButton(onClick = { onEditPkg(pkg) }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit", tint = Color.LightGray)
                        }
                        IconButton(onClick = { onDeletePkg(pkg) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = AccentRed)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClientsTab(
    clients: List<HospitalityClientApi>,
    onBookForClient: (HospitalityClientApi) -> Unit,
    onDeleteClient: (HospitalityClientApi) -> Unit
) {
    if (clients.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(t("Nenhum cliente B2B cadastrado ainda.", "No B2B clients yet."), color = Color.Gray)
        }
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 88.dp)) {
        items(clients, key = { it.id }) { c ->
            Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier.padding(14.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(c.organizacaoNome, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("${c.contatoNome} · ${c.contatoEmail}", color = Color.LightGray, fontSize = 12.sp)
                        Text(
                            "PO/Cost Centre: ${c.costCentrePadrao ?: "—"} · ${c.eventosCount} ${t("eventos", "events")}",
                            color = AccentSky,
                            fontSize = 12.sp
                        )
                    }
                    Row {
                        TextButton(onClick = { onBookForClient(c) }) {
                            Text(t("+ Evento", "+ Event"), color = AccentGreen, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = { onDeleteClient(c) }) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = AccentRed)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(status: String) {
    val (bg, fg) = when (status) {
        "quote_requested" -> AccentOrange.copy(alpha = 0.18f) to AccentOrange
        "quote_sent" -> AccentAmber.copy(alpha = 0.18f) to AccentAmber
        "confirmed" -> AccentSky.copy(alpha = 0.18f) to AccentSky
        "preparing" -> AccentAmber.copy(alpha = 0.22f) to AccentAmber
        "serving" -> AccentGreen.copy(alpha = 0.20f) to AccentGreen
        "completed" -> Color(0xFF334155) to Color(0xFFCBD5E1)
        else -> AccentRed.copy(alpha = 0.18f) to AccentRed
    }
    Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
        Text(
            status.replace("_", " ").uppercase(),
            color = fg,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun EventNotesDialog(
    event: HospitalityEventApi,
    isManager: Boolean,
    onSend: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var msg by remember { mutableStateOf("") }
    var canal by remember { mutableStateOf("internal_prep") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${event.codigo} — ${t("Notas & Chat", "Notes & Chat")}") },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                event.mensagens.forEach { m ->
                    Surface(
                        color = if (m.canal == "internal_prep") AccentAmber.copy(alpha = 0.12f) else AccentSky.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(Modifier.padding(8.dp).fillMaxWidth()) {
                            Text("${m.autorNome} (${m.canal})", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentSky)
                            Text(m.mensagem, fontSize = 13.sp)
                        }
                    }
                }
                if (isManager) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = canal == "internal_prep", onClick = { canal = "internal_prep" }, label = { Text(t("Interno (Chef/Equipe)", "Internal (Chef/Staff)")) })
                        FilterChip(selected = canal == "client_quote", onClick = { canal = "client_quote" }, label = { Text(t("Cliente", "Client")) })
                    }
                }
                OutlinedTextField(
                    value = msg,
                    onValueChange = { msg = it },
                    label = { Text(t("Mensagem", "Message")) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { if (msg.isNotBlank()) { onSend(msg, canal); msg = "" } }) {
                Text(t("Enviar", "Send"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Fechar", "Close")) } }
    )
}

@Composable
private fun HospDialogErrorBanner(error: String?) {
    if (error.isNullOrBlank()) return
    Surface(
        color = AccentRed.copy(alpha = 0.16f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            "⚠️ $error",
            color = Color(0xFFFCA5A5),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(10.dp)
        )
    }
}

@Composable
private fun QuoteEditorDialog(
    event: HospitalityEventApi,
    packages: List<HospitalityPackageApi>,
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onSave: (String?, List<HospitalityEventItemApi>, Double, Double, Boolean, String?, String?, String?, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var items by remember { mutableStateOf(event.itens) }
    var adjustment by remember { mutableStateOf(event.ajusteValor.toString()) }
    var fee by remember { mutableStateOf(event.taxaEntregaMontagem.toString()) }
    var involvesKitchen by remember { mutableStateOf(event.envolveCozinha) }
    var reply by remember { mutableStateOf(event.respostaGerente.orEmpty()) }
    var chefNotes by remember { mutableStateOf(event.notasCozinhaChef.orEmpty()) }
    var po by remember { mutableStateOf(event.costCentrePo.orEmpty()) }
    var collectTime by remember { mutableStateOf(event.horaRecolhimento.orEmpty()) }
    var newLineName by remember { mutableStateOf("") }
    var newLineQty by remember { mutableStateOf("1") }
    var newLinePrice by remember { mutableStateOf("0") }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("${event.codigo} · ${t("Editar Orçamento", "Edit Quote")}") },
        text = {
            Column(modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HospDialogErrorBanner(serverError)
                items.forEachIndexed { idx, it ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${it.quantidade}× ${it.nome} (${formatMoney(it.precoUnitario)})", modifier = Modifier.weight(1f), fontSize = 12.sp)
                        IconButton(onClick = { items = items.toMutableList().apply { removeAt(idx) } }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = AccentRed, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = newLineName, onValueChange = { newLineName = it }, label = { Text(t("Item/Extra", "Add Line")) }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = newLineQty, onValueChange = { newLineQty = it.filter(Char::isDigit) }, label = { Text("Qtd") }, modifier = Modifier.width(64.dp), singleLine = true)
                    OutlinedTextField(value = newLinePrice, onValueChange = { newLinePrice = it }, label = { Text("£/R$") }, modifier = Modifier.width(76.dp), singleLine = true)
                }
                TextButton(onClick = {
                    val q = newLineQty.toIntOrNull()?.coerceAtLeast(1) ?: 1
                    val p = newLinePrice.replace(",", ".").toDoubleOrNull() ?: 0.0
                    if (newLineName.isNotBlank()) {
                        items = items + HospitalityEventItemApi(tipo = "custom", nome = newLineName.trim(), quantidade = q, precoUnitario = p, subtotal = q * p)
                        newLineName = ""
                    }
                }) { Text(t("+ Adicionar Linha", "+ Add Item")) }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = adjustment, onValueChange = { adjustment = it }, label = { Text(t("Ajuste (+/-)", "Adjustment")) }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = fee, onValueChange = { fee = it }, label = { Text(t("Taxa Entrega", "Setup Fee")) }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = po, onValueChange = { po = it }, label = { Text("Cost Centre / PO") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = collectTime, onValueChange = { collectTime = it }, label = { Text(t("Recolhimento", "Collect HH:mm")) }, modifier = Modifier.width(120.dp), singleLine = true)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = involvesKitchen, onCheckedChange = { involvesKitchen = it })
                    Text(t("Envolve preparo da Cozinha (Chef)", "Involves Kitchen / Chef Prep"), fontSize = 13.sp)
                }
                OutlinedTextField(value = reply, onValueChange = { reply = it }, label = { Text(t("Resposta para o Cliente", "Reply to Client")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = chefNotes, onValueChange = { chefNotes = it }, label = { Text(t("Notas para Chef / Hospitality", "Chef / Staff Prep Notes")) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !isSaving,
                    onClick = {
                        onClearError()
                        onSave(
                            "quote_sent",
                            items,
                            adjustment.replace(",", ".").toDoubleOrNull() ?: 0.0,
                            fee.replace(",", ".").toDoubleOrNull() ?: 0.0,
                            involvesKitchen,
                            reply.ifBlank { null },
                            chefNotes.ifBlank { null },
                            po.ifBlank { null },
                            collectTime.ifBlank { null }
                        )
                    }
                ) { Text(t("Enviar Orçamento", "Send Quote")) }
                Button(
                    enabled = !isSaving,
                    onClick = {
                        onClearError()
                        onSave(
                            "confirmed",
                            items,
                            adjustment.replace(",", ".").toDoubleOrNull() ?: 0.0,
                            fee.replace(",", ".").toDoubleOrNull() ?: 0.0,
                            involvesKitchen,
                            reply.ifBlank { null },
                            chefNotes.ifBlank { null },
                            po.ifBlank { null },
                            collectTime.ifBlank { null }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen)
                ) { Text(if (isSaving) t("Salvando...", "Saving...") else t("Confirmar Evento", "Confirm Event"), color = Color.White) }
            }
        },
        dismissButton = { TextButton(enabled = !isSaving, onClick = onDismiss) { Text(t("Fechar", "Close")) } }
    )
}

@Composable
private fun BillingDialog(
    event: HospitalityEventApi,
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onSave: (String, String, String?, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var payStatus by remember { mutableStateOf(event.pagamentoStatus) }
    var method by remember { mutableStateOf(event.pagamentoMetodo) }
    var ref by remember { mutableStateOf(event.faturaReferencia.orEmpty()) }
    var po by remember { mutableStateOf(event.costCentrePo.orEmpty()) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("${event.codigo} · ${t("Faturamento B2B", "B2B Billing")}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HospDialogErrorBanner(serverError)
                Text("${t("Total", "Total")}: ${formatMoney(event.totalFinal)}", fontWeight = FontWeight.Bold, color = AccentGreen)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("unbilled", "invoiced", "paid").forEach { st ->
                        FilterChip(selected = payStatus == st, onClick = { payStatus = st }, label = { Text(st.uppercase()) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("b2b_invoice", "bank_transfer", "card", "cash").forEach { m ->
                        FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m.replace("_", " ").uppercase()) })
                    }
                }
                OutlinedTextField(value = ref, onValueChange = { ref = it; onClearError() }, label = { Text(t("Nº Fatura / Recibo", "Invoice Reference")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = po, onValueChange = { po = it; onClearError() }, label = { Text("Cost Centre / PO") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(enabled = !isSaving, onClick = { onClearError(); onSave(payStatus, method, ref.ifBlank { null }, po.ifBlank { null }) }) {
                Text(if (isSaving) t("Salvando...", "Saving...") else t("Salvar", "Save"))
            }
        },
        dismissButton = { TextButton(enabled = !isSaving, onClick = onDismiss) { Text(t("Cancelar", "Cancel")) } }
    )
}

@Composable
private fun CreateEventDialog(
    packages: List<HospitalityPackageApi>,
    prefill: HospitalityClientApi?,
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onCreate: (String, String, String, String?, String, String, String, String?, String, Int, String?, List<PublicRequestExtraItemBody>, String?, String?, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var org by remember { mutableStateOf(prefill?.organizacaoNome.orEmpty()) }
    var cName by remember { mutableStateOf(prefill?.contatoNome.orEmpty()) }
    var cEmail by remember { mutableStateOf(prefill?.contatoEmail.orEmpty()) }
    var po by remember { mutableStateOf(prefill?.costCentrePadrao.orEmpty()) }
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now().plusDays(1).toString()) }
    var start by remember { mutableStateOf("10:00") }
    var collect by remember { mutableStateOf("12:30") }
    var room by remember { mutableStateOf("") }
    var guests by remember { mutableStateOf("15") }
    var selectedPkgId by remember { mutableStateOf(packages.firstOrNull { it.tipo == "package" }?.id) }
    var notes by remember { mutableStateOf("") }
    var chefNotes by remember { mutableStateOf("") }
    var kitchen by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text(t("Novo Evento Hospitality", "New Hospitality Event")) },
        text = {
            Column(modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HospDialogErrorBanner(serverError)
                OutlinedTextField(value = title, onValueChange = { title = it; onClearError() }, label = { Text(t("Título do Evento *", "Event Title *")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = org, onValueChange = { org = it }, label = { Text(t("Departamento / Empresa *", "Org / Dept *")) }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = cName, onValueChange = { cName = it }, label = { Text(t("Contato *", "Contact *")) }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = po, onValueChange = { po = it }, label = { Text("Cost Centre/PO") }, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = cEmail, onValueChange = { cEmail = it }, label = { Text(t("E-mail *", "Email *")) }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("YYYY-MM-DD") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text(t("Início", "Start")) }, modifier = Modifier.width(92.dp))
                    OutlinedTextField(value = collect, onValueChange = { collect = it }, label = { Text(t("Recolh.", "Collect")) }, modifier = Modifier.width(92.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text(t("Sala / Local *", "Room *")) }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = guests, onValueChange = { guests = it.filter(Char::isDigit) }, label = { Text(t("Pessoas", "Guests")) }, modifier = Modifier.width(96.dp))
                }
                Text(t("Pacote", "Package"), fontSize = 12.sp, color = AccentOrange, fontWeight = FontWeight.Bold)
                packages.filter { it.tipo == "package" }.forEach { pkg ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { selectedPkgId = pkg.id; if (pkg.envolveCozinha) kitchen = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selectedPkgId == pkg.id, onClick = { selectedPkgId = pkg.id; if (pkg.envolveCozinha) kitchen = true })
                        Text("${pkg.nome} (${formatMoney(pkg.preco)}/pp)", fontSize = 13.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = kitchen, onCheckedChange = { kitchen = it })
                    Text(t("Envolve preparo da Cozinha (Chef)", "Involves Kitchen / Chef Prep"), fontSize = 13.sp)
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text(t("Observações", "Client Notes")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = chefNotes, onValueChange = { chefNotes = it }, label = { Text(t("Notas para Chef", "Chef Notes")) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = !isSaving && title.isNotBlank() && org.isNotBlank() && room.isNotBlank() && cName.isNotBlank(),
                onClick = {
                    onClearError()
                    onCreate(
                        org, cName, cEmail.ifBlank { "events@company.local" }, po.ifBlank { null },
                        title, date, start, collect.ifBlank { null }, room,
                        guests.toIntOrNull() ?: 10, selectedPkgId, emptyList(),
                        notes.ifBlank { null }, chefNotes.ifBlank { null }, kitchen
                    )
                }
            ) { Text(if (isSaving) t("Salvando...", "Saving...") else t("Criar & Confirmar", "Create Event")) }
        },
        dismissButton = { TextButton(enabled = !isSaving, onClick = onDismiss) { Text(t("Cancelar", "Cancel")) } }
    )
}

@Composable
private fun PackageEditorDialog(
    initial: HospitalityPackageApi?,
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onSave: (UpsertHospitalityPackageBody) -> Unit,
    onDismiss: () -> Unit
) {
    var tipo by remember { mutableStateOf(initial?.tipo ?: "package") }
    var nome by remember { mutableStateOf(initial?.nome.orEmpty()) }
    var desc by remember { mutableStateOf(initial?.descricao.orEmpty()) }
    var cat by remember { mutableStateOf(initial?.categoria ?: "Catering") }
    var preco by remember { mutableStateOf((initial?.preco ?: 12.0).toString()) }
    var minPessoas by remember { mutableStateOf((initial?.minimoPessoas ?: 10).toString()) }
    var itens by remember { mutableStateOf(initial?.itensInclusos?.joinToString(", ").orEmpty()) }
    var equip by remember { mutableStateOf(initial?.equipamentosRetorno?.joinToString(", ").orEmpty()) }
    var kitchen by remember { mutableStateOf(initial?.envolveCozinha ?: false) }
    var selectedAllergens by remember { mutableStateOf(initial?.alergenos.orEmpty()) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text(if (initial == null) t("Novo Pacote / Extra", "New Package / Extra") else t("Editar Pacote / Extra", "Edit Package / Extra")) },
        text = {
            Column(modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HospDialogErrorBanner(serverError)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = tipo == "package", onClick = { tipo = "package" }, label = { Text(t("Pacote (/pessoa)", "Package (/pp)")) })
                    FilterChip(selected = tipo == "extra", onClick = { tipo = "extra" }, label = { Text(t("Extra (/un)", "Extra (/unit)")) })
                }
                OutlinedTextField(value = nome, onValueChange = { nome = it; onClearError() }, label = { Text(t("Nome *", "Name *")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text(t("Descrição", "Description")) }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = preco, onValueChange = { preco = it }, label = { Text(t("Preço", "Price")) }, modifier = Modifier.weight(1f))
                    if (tipo == "package") {
                        OutlinedTextField(value = minPessoas, onValueChange = { minPessoas = it.filter(Char::isDigit) }, label = { Text(t("Mín. Pessoas", "Min Guests")) }, modifier = Modifier.weight(1f))
                    }
                }
                OutlinedTextField(value = cat, onValueChange = { cat = it }, label = { Text(t("Categoria", "Category")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = itens, onValueChange = { itens = it }, label = { Text(t("Itens inclusos (vírgula)", "Included items (comma)")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = equip, onValueChange = { equip = it }, label = { Text(t("Materiais p/ recolher (vírgula)", "Return equipment (comma)")) }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = kitchen, onCheckedChange = { kitchen = it })
                    Text(t("Envolve preparo da Cozinha (Chef)", "Requires Kitchen / Chef Prep"), fontSize = 13.sp)
                }
                Text(t("Alérgenos (UK FSA 14)", "Allergens (UK FSA 14)"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AccentRed)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    UK_14_ALLERGENS.forEach { opt ->
                        val active = opt.code in selectedAllergens
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedAllergens = if (active) selectedAllergens - opt.code else selectedAllergens + opt.code
                            },
                            label = { Text(t(opt.labelPt, opt.labelEn)) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isSaving && nome.isNotBlank(),
                onClick = {
                    onClearError()
                    onSave(
                        UpsertHospitalityPackageBody(
                            tipo = tipo,
                            nome = nome.trim(),
                            descricao = desc.ifBlank { null },
                            categoria = cat.ifBlank { "Catering" },
                            preco = preco.replace(",", ".").toDoubleOrNull() ?: 0.0,
                            minimoPessoas = minPessoas.toIntOrNull() ?: 5,
                            itensInclusos = itens.split(",").map { it.trim() }.filter { it.isNotBlank() },
                            equipamentosRetorno = equip.split(",").map { it.trim() }.filter { it.isNotBlank() },
                            alergenos = selectedAllergens,
                            envolveCozinha = kitchen
                        )
                    )
                }
            ) { Text(if (isSaving) t("Salvando...", "Saving...") else t("Salvar", "Save")) }
        },
        dismissButton = { TextButton(enabled = !isSaving, onClick = onDismiss) { Text(t("Cancelar", "Cancel")) } }
    )
}

@Composable
private fun CreateClientDialog(
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onCreate: (String, String, String, String?, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var org by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var po by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text(t("Novo Cliente B2B / Departamento", "New B2B Client / Department")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HospDialogErrorBanner(serverError)
                OutlinedTextField(value = org, onValueChange = { org = it; onClearError() }, label = { Text(t("Empresa / Departamento *", "Org / Dept *")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = name, onValueChange = { name = it; onClearError() }, label = { Text(t("Contato *", "Contact Name *")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = email, onValueChange = { email = it; onClearError() }, label = { Text(t("E-mail *", "Email *")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text(t("Telefone", "Phone")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = po, onValueChange = { po = it }, label = { Text("Cost Centre / PO") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = !isSaving && org.isNotBlank() && name.isNotBlank() && email.isNotBlank(),
                onClick = { onClearError(); onCreate(org, name, email, phone.ifBlank { null }, po.ifBlank { null }) }
            ) { Text(if (isSaving) t("Salvando...", "Saving...") else t("Salvar", "Save")) }
        },
        dismissButton = { TextButton(enabled = !isSaving, onClick = onDismiss) { Text(t("Cancelar", "Cancel")) } }
    )
}

