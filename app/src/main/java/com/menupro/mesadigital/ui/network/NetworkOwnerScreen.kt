package com.menupro.mesadigital.ui.network

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.menupro.mesadigital.network.NetworkBranchSummaryApi
import com.menupro.mesadigital.network.NetworkCurrencyTotalApi
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.t
import java.text.NumberFormat
import java.util.Locale
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ArrowForward

private val NetOrange = Color(0xFFFF6B35)
private val NetGreen = Color(0xFF4CAF50)
private val NetCyan = Color(0xFF00ACC1)
private val NetAmber = Color(0xFFFFB300)
private val NetRed = Color(0xFFF44336)
private val NetBlue = Color(0xFF2196F3)
private val NetCard = Color(0xFF262626)

private fun formatCurrencyForCode(amount: Double, moeda: String): String {
    val locale = when (moeda.uppercase()) {
        "GBP" -> Locale.UK
        "BRL" -> Locale("pt", "BR")
        else -> Locale.UK
    }
    return NumberFormat.getCurrencyInstance(locale).format(amount)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkOwnerScreen(
    onBranchOpened: () -> Unit,
    onLogout: () -> Unit,
    viewModel: NetworkOwnerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    val overview = uiState.overview

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            overview?.organizacaoNome?.takeIf { it.isNotBlank() }
                                ?: t("Minha Rede", "My Network"),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            t("Painel da Rede Multi-Filial", "Multi-Branch Network Dashboard"),
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.65f)
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { AppLocaleManager.setLanguageQuick(!appLocale.isEnglish) }) {
                        Text(
                            if (appLocale.isEnglish) "EN ▸ PT" else "PT ▸ EN",
                            color = NetCyan,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = { viewModel.loadOverview() }) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = t("Atualizar", "Refresh"),
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onLogout) {
                        Icon(
                            Icons.AutoMirrored.Filled.Logout,
                            contentDescription = t("Sair", "Sign Out"),
                            tint = NetRed
                        )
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
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            // Period filter chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PeriodChip(
                    label = t("Hoje", "Today"),
                    selected = uiState.selectedPeriod == "hoje",
                    onClick = { viewModel.selectPeriod("hoje") }
                )
                PeriodChip(
                    label = t("7 Dias", "7 Days"),
                    selected = uiState.selectedPeriod == "7d",
                    onClick = { viewModel.selectPeriod("7d") }
                )
                PeriodChip(
                    label = t("30 Dias", "30 Days"),
                    selected = uiState.selectedPeriod == "30d",
                    onClick = { viewModel.selectPeriod("30d") }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (uiState.isLoading && overview == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = NetOrange)
                }
            } else {
                // Consolidated KPIs row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RevenueKpiCard(
                        totals = overview?.faturamentoPorMoeda.orEmpty(),
                        modifier = Modifier.weight(1.4f)
                    )
                    NetKpiCard(
                        label = t("Filiais Ativas", "Active Branches"),
                        value = "${overview?.lojasAtivas ?: 0}/${overview?.totalLojas ?: 0}",
                        sub = if ((overview?.lojasSuspensas ?: 0) > 0) {
                            t("${overview?.lojasSuspensas} suspensa(s)", "${overview?.lojasSuspensas} suspended")
                        } else {
                            t("Todas ativas", "All active")
                        },
                        icon = Icons.Default.Store,
                        color = NetCyan,
                        modifier = Modifier.weight(1f)
                    )
                    NetKpiCard(
                        label = t("Pedidos", "Orders"),
                        value = "${overview?.totalPedidos ?: 0}",
                        sub = t(
                            "${overview?.pedidosAbertos ?: 0} abertos • ${overview?.pedidosCancelados ?: 0} canc.",
                            "${overview?.pedidosAbertos ?: 0} open • ${overview?.pedidosCancelados ?: 0} canc."
                        ),
                        icon = Icons.Default.Receipt,
                        color = NetOrange,
                        modifier = Modifier.weight(1f)
                    )
                    NetKpiCard(
                        label = t("Mesas Ocup.", "Tables Busy"),
                        value = "${overview?.mesasOcupadas ?: 0}/${overview?.totalMesas ?: 0}",
                        sub = t("Em todas as lojas", "Across branches"),
                        icon = Icons.Default.TableBar,
                        color = NetAmber,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = viewModel::updateSearch,
                    placeholder = {
                        Text(
                            t("Buscar filial por nome, endereço ou país...", "Search branch by name, address or country..."),
                            color = Color.White.copy(alpha = 0.45f)
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = NetOrange)
                    },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotBlank()) {
                            IconButton(onClick = { viewModel.updateSearch("") }) {
                                Icon(Icons.Default.Close, contentDescription = null, tint = Color.Gray)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = NetOrange,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                        cursorColor = NetOrange
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (uiState.isLoading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = NetOrange,
                        trackColor = Color.White.copy(alpha = 0.1f)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                val branches = uiState.filteredBranches
                if (branches.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            if (overview?.lojas.isNullOrEmpty()) {
                                t(
                                    "Nenhuma filial vinculada a esta rede ainda.",
                                    "No branches are linked to this network yet."
                                )
                            } else {
                                t("Nenhuma filial encontrada.", "No matching branches found.")
                            },
                            color = Color.Gray
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(branches, key = { it.id }) { branch ->
                            BranchSummaryCard(
                                branch = branch,
                                isSwitching = uiState.switchingLojaId == branch.id,
                                anySwitching = uiState.switchingLojaId != null,
                                onManage = {
                                    viewModel.openBranch(branch.id, onBranchOpened)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                label,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) Color(0xFF121212) else Color.White
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = NetOrange,
            containerColor = NetCard
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Color.White.copy(alpha = 0.2f),
            selectedBorderColor = NetOrange
        )
    )
}

@Composable
private fun RevenueKpiCard(
    totals: List<NetworkCurrencyTotalApi>,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = NetCard),
        border = BorderStroke(1.dp, NetGreen.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.Payments, contentDescription = null, tint = NetGreen, modifier = Modifier.size(16.dp))
                Text(
                    t("Faturamento", "Revenue"),
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 11.sp
                )
            }
            if (totals.isEmpty()) {
                Text(
                    t("Sem vendas", "No sales"),
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            } else {
                totals.forEach { entry ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (totals.size > 1) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = NetGreen.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    entry.pais,
                                    color = NetGreen,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(
                            formatCurrencyForCode(entry.faturamento, entry.moeda),
                            color = NetGreen,
                            fontSize = if (totals.size > 1) 15.sp else 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (totals.size == 1) {
                    val only = totals.first()
                    Text(
                        t(
                            "Ticket ${formatCurrencyForCode(only.ticketMedio, only.moeda)}",
                            "Avg ${formatCurrencyForCode(only.ticketMedio, only.moeda)}"
                        ),
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun NetKpiCard(
    label: String,
    value: String,
    sub: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = NetCard)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
                Text(label, color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 1)
            }
            Text(value, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(sub, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BranchSummaryCard(
    branch: NetworkBranchSummaryApi,
    isSwitching: Boolean,
    anySwitching: Boolean,
    onManage: () -> Unit
) {
    val isTotem = branch.modoOperacao == "totem_pre_pago"
    val revenueText = formatCurrencyForCode(branch.faturamento, branch.moeda)
    val ticketText = formatCurrencyForCode(branch.ticketMedio, branch.moeda)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = NetCard),
        border = BorderStroke(
            width = 1.dp,
            color = if (branch.ativa) Color.White.copy(alpha = 0.08f) else NetRed.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        Text(
                            branch.nome,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                        NetBadge(
                            text = if (branch.ativa) t("ATIVA", "ACTIVE") else t("SUSPENSA", "SUSPENDED"),
                            color = if (branch.ativa) NetGreen else NetRed
                        )
                        NetBadge(
                            text = "${branch.pais} • ${branch.simboloMoeda}",
                            color = NetBlue
                        )
                        NetBadge(
                            text = if (isTotem) t("TOTEM", "KIOSK") else t("MESA", "TABLE"),
                            color = if (isTotem) NetCyan else NetOrange
                        )
                    }
                    if (!branch.endereco.isNullOrBlank()) {
                        Text(
                            branch.endereco,
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Button(
                    onClick = onManage,
                    enabled = branch.ativa && !anySwitching,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NetOrange,
                        contentColor = Color(0xFF1A1A1A),
                        disabledContainerColor = Color.White.copy(alpha = 0.1f),
                        disabledContentColor = Color.Gray
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (isSwitching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color(0xFF1A1A1A),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        t("Gerenciar Filial", "Manage Branch"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    if (!isSwitching) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                BranchMetric(
                    label = t("Faturamento", "Revenue"),
                    value = revenueText,
                    color = NetGreen,
                    modifier = Modifier.weight(1.2f)
                )
                BranchMetric(
                    label = t("Ticket Médio", "Avg Ticket"),
                    value = ticketText,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                BranchMetric(
                    label = t("Pedidos", "Orders"),
                    value = "${branch.totalPedidos} (${branch.pedidosAbertos} ${t("ab.", "op.")})",
                    color = NetOrange,
                    modifier = Modifier.weight(1f)
                )
                BranchMetric(
                    label = t("Cancelados", "Cancelled"),
                    value = "${branch.pedidosCancelados}",
                    color = if (branch.pedidosCancelados > 0) NetRed else Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.weight(0.8f)
                )
                BranchMetric(
                    label = t("Mesas", "Tables"),
                    value = "${branch.mesasOcupadas}/${branch.totalMesas}",
                    color = NetAmber,
                    modifier = Modifier.weight(0.8f)
                )
            }
        }
    }
}

@Composable
private fun BranchMetric(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1)
        Text(
            value,
            color = color,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NetBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.16f)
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

