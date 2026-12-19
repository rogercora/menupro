package com.menupro.mesadigital.ui.manager

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import java.text.NumberFormat
import java.util.Locale

data class ManagerMenuItem(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: String,
    val color: Color,
    val badge: Int? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerScreen(
    onNavigateToKitchen: () -> Unit,
    onNavigateToWaiter: () -> Unit,
    onNavigateToCashier: () -> Unit,
    onNavigateToTables: () -> Unit,
    onNavigateToProducts: () -> Unit,
    onNavigateToOrders: () -> Unit,
    onNavigateToReports: () -> Unit,
    onNavigateBack: (() -> Unit)? = null,
    onLogout: () -> Unit,
    viewModel: ManagerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale("pt", "BR")) }
    // Menu items focused on operations (different from Admin)
    val menuItems = listOf(
        ManagerMenuItem(
            "Cozinha", 
            "Acompanhar fila de pedidos", 
            Icons.Default.Restaurant, 
            "kitchen", 
            Color(0xFFFF9800)
        ),
        ManagerMenuItem(
            "Garçom", 
            "Visão das mesas", 
            Icons.Default.Person, 
            "waiter", 
            Color(0xFF4CAF50)
        ),
        ManagerMenuItem(
            "Caixa", 
            "Pagamentos e fechamentos", 
            Icons.Default.PointOfSale, 
            "cashier", 
            Color(0xFFE91E63)
        ),
        ManagerMenuItem(
            "Mesas", 
            "Gerenciar mesas", 
            Icons.Default.TableBar, 
            "tables", 
            Color(0xFF2196F3)
        ),
        ManagerMenuItem(
            "Produtos", 
            "Cardápio e disponibilidade", 
            Icons.Default.MenuBook, 
            "products", 
            Color(0xFF9C27B0)
        ),
        ManagerMenuItem(
            "Pedidos", 
            "Histórico do dia", 
            Icons.Default.Receipt, 
            "orders", 
            Color(0xFF00BCD4)
        ),
        ManagerMenuItem(
            "Relatórios", 
            "Vendas e estatísticas", 
            Icons.Default.BarChart, 
            "reports", 
            Color(0xFF607D8B)
        ),
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("MesaDigital Pro", fontWeight = FontWeight.Bold)
                        Text("Painel do Gerente", fontSize = 12.sp, color = Color.Gray)
                    }
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadStats() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Atualizar", tint = Color.White)
                    }
                    IconButton(onClick = onLogout) {
                        Icon(Icons.Default.Logout, contentDescription = "Sair", tint = Color.Red)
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
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF1A1A1A), Color(0xFF121212))
                    )
                )
                .padding(padding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Quick stats row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    QuickStatCard(
                        label = "Pedidos Hoje",
                        value = uiState.pedidosHoje.toString(),
                        icon = Icons.Default.ShoppingCart,
                        color = Color(0xFFFF6B35),
                        modifier = Modifier.weight(1f)
                    )
                    QuickStatCard(
                        label = "Mesas Ocupadas",
                        value = uiState.mesasOcupadas,
                        icon = Icons.Default.TableBar,
                        color = Color(0xFF4CAF50),
                        modifier = Modifier.weight(1f)
                    )
                    QuickStatCard(
                        label = "Faturamento",
                        value = currencyFormat.format(uiState.faturamentoHoje),
                        icon = Icons.Default.AttachMoney,
                        color = Color(0xFF2196F3),
                        modifier = Modifier.weight(1f)
                    )
                }
                
                // Menu grid
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(menuItems) { item ->
                        ManagerMenuCard(
                            item = item,
                            onClick = {
                                when (item.route) {
                                    "kitchen" -> onNavigateToKitchen()
                                    "waiter" -> onNavigateToWaiter()
                                    "cashier" -> onNavigateToCashier()
                                    "tables" -> onNavigateToTables()
                                    "products" -> onNavigateToProducts()
                                    "orders" -> onNavigateToOrders()
                                    "reports" -> onNavigateToReports()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickStatCard(
    label: String,
    value: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = color.copy(alpha = 0.15f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = label,
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun ManagerMenuCard(
    item: ManagerMenuItem,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.White.copy(alpha = 0.1f)
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Badge if present
            item.badge?.let { badge ->
                Badge(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    containerColor = Color.Red
                ) {
                    Text(badge.toString())
                }
            }
            
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(item.color.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.title,
                        tint = item.color,
                        modifier = Modifier.size(26.dp)
                    )
                }
                
                Column {
                    Text(
                        text = item.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        text = item.subtitle,
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.6f),
                        maxLines = 1
                    )
                }
            }
        }
    }
}
