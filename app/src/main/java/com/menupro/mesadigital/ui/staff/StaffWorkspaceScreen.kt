package com.menupro.mesadigital.ui.staff

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.ui.admin.getPerfilLabel
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.t

private data class StaffModuleTile(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val routeKey: String,
    val accent: Color
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaffWorkspaceScreen(
    onNavigateToKitchen: () -> Unit,
    onNavigateToWaiter: () -> Unit,
    onNavigateToCashier: () -> Unit,
    onNavigateToTransactions: () -> Unit,
    onNavigateToReservations: () -> Unit,
    onNavigateToDelivery: () -> Unit,
    onNavigateToCourier: () -> Unit,
    onNavigateToStock: () -> Unit,
    onNavigateToPurchasing: () -> Unit = {},
    onNavigateToHospitality: () -> Unit = {},
    onNavigateToReports: () -> Unit,
    onLogout: () -> Unit
) {
    val appLocale = LocalAppLocale.current
    val roleLabel = appLocale.userCargoNome.ifBlank { getPerfilLabel(appLocale.userPerfil) }

    val tiles = buildList {
        if (appLocale.isUserModuleEnabled("caixa")) {
            add(StaffModuleTile(t("Caixa", "Till"), t("Pagamentos e venda rápida", "Payments & quick sale"), Icons.Default.PointOfSale, "cashier", Color(0xFF10B981)))
            add(StaffModuleTile(t("Transações", "Transactions"), t("Histórico e 2ª via", "History & reprints"), Icons.AutoMirrored.Filled.ReceiptLong, "transactions", Color(0xFF0284C7)))
        }
        if (appLocale.isUserModuleEnabled("cozinha")) {
            add(StaffModuleTile(t("Cozinha (KDS)", "Kitchen (KDS)"), t("Fila de preparo", "Order queue"), Icons.Default.Restaurant, "kitchen", Color(0xFFFF6B35)))
        }
        if (appLocale.isUserModuleEnabled("mesas")) {
            add(StaffModuleTile(t("Mesas / Garçom", "Floor / Waiter"), t("Salão e pedidos", "Tables & service"), Icons.Default.TableBar, "waiter", Color(0xFF4CAF50)))
        }
        if (appLocale.isUserModuleEnabled("reservas")) {
            add(StaffModuleTile(t("Reservas", "Bookings"), t("Agenda de mesas", "Table reservations"), Icons.Default.EventSeat, "reservations", Color(0xFF38BDF8)))
        }
        if (appLocale.isUserModuleEnabled("delivery")) {
            if (appLocale.userPerfil == "entregador") {
                add(StaffModuleTile(t("Minhas Entregas", "My Deliveries"), t("Rotas e entregas", "Routes & drop-off"), Icons.Default.TwoWheeler, "courier", Color(0xFFF59E0B)))
            } else {
                add(StaffModuleTile(t("Delivery", "Delivery"), t("Despacho e entregadores", "Dispatch & couriers"), Icons.Default.DeliveryDining, "delivery", Color(0xFFF59E0B)))
            }
        }
        if (appLocale.isUserModuleEnabled("estoque")) {
            add(StaffModuleTile(t("Estoque", "Stock"), t("Contagem, validades e entregas", "Counts, expiry & receiving"), Icons.Default.Inventory2, "stock", Color(0xFF0284C7)))
        }
        if (appLocale.isUserModuleEnabled("compras")) {
            add(StaffModuleTile(t("Compras (POs)", "Purchasing (POs)"), t("Pedidos a fornecedores", "Supplier purchase orders"), Icons.Default.ShoppingCart, "purchasing", Color(0xFFFF6B35)))
        }
        if (appLocale.isUserModuleEnabled("hospitality")) {
            add(StaffModuleTile(t("Hospitality", "Hospitality"), t("Eventos & catering B2B", "B2B events & catering"), Icons.Default.Celebration, "hospitality", Color(0xFF10B981)))
        }
        if (appLocale.isUserModuleEnabled("relatorios")) {
            add(StaffModuleTile(t("Relatórios", "Reports"), t("Vendas e estatísticas", "Sales & stats"), Icons.Default.BarChart, "reports", Color(0xFF64748B)))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(appLocale.nomeEstabelecimento, fontWeight = FontWeight.Bold)
                        Text(
                            t("Área de Trabalho · $roleLabel", "Workspace · $roleLabel"),
                            fontSize = 12.sp,
                            color = Color.LightGray
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = t("Sair", "Sign Out"), tint = Color(0xFFEF4444))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1A1A), Color(0xFF121212))))
                .padding(padding)
        ) {
            if (tiles.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(56.dp))
                    Text(
                        t("Nenhum módulo liberado para o seu usuário", "No modules enabled for your account"),
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        t("Solicite ao Administrador a liberação do seu cargo.", "Ask your Administrator to enable modules for your role."),
                        color = Color.LightGray,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = onLogout,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                    ) {
                        Text(t("Trocar usuário", "Switch user"), color = Color.White)
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 200.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            t("Módulos liberados ($roleLabel)", "Enabled modules ($roleLabel)"),
                            color = Color(0xFFFF6B35),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    items(tiles) { tile ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(132.dp)
                                .clickable {
                                    when (tile.routeKey) {
                                        "cashier" -> onNavigateToCashier()
                                        "transactions" -> onNavigateToTransactions()
                                        "kitchen" -> onNavigateToKitchen()
                                        "waiter" -> onNavigateToWaiter()
                                        "reservations" -> onNavigateToReservations()
                                        "delivery" -> onNavigateToDelivery()
                                        "courier" -> onNavigateToCourier()
                                        "stock" -> onNavigateToStock()
                                        "purchasing" -> onNavigateToPurchasing()
                                        "hospitality" -> onNavigateToHospitality()
                                        "reports" -> onNavigateToReports()
                                    }
                                },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(16.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .background(tile.accent.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(tile.icon, contentDescription = null, tint = tile.accent)
                                }
                                Column {
                                    Text(tile.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(tile.subtitle, color = Color.LightGray, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

