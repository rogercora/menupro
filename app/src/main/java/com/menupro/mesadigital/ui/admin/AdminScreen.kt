package com.menupro.mesadigital.ui.admin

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

data class AdminMenuItem(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: String,
    val color: Color
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(
    onNavigateToUsers: () -> Unit,
    onNavigateToTables: () -> Unit,
    onNavigateToProducts: () -> Unit,
    onNavigateToCategories: () -> Unit,
    onNavigateToOrders: () -> Unit,
    onNavigateToFeedback: () -> Unit = {},
    onNavigateToReports: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToKitchen: () -> Unit = {},
    onNavigateToWaiter: () -> Unit = {},
    onNavigateToCashier: () -> Unit = {},
    onNavigateToMesaPreview: () -> Unit = {},
    onNavigateToManager: () -> Unit = {},
    onLogout: () -> Unit
) {
    // Operational items (quick access)
    val operationalItems = listOf(
        AdminMenuItem("Mesa (Cliente)", "Pré-visualizar cardápio", Icons.Default.TabletAndroid, "mesa_preview", Color(0xFF2196F3)),
        AdminMenuItem("Cozinha", "Ver fila de pedidos", Icons.Default.Restaurant, "kitchen", Color(0xFFFF9800)),
        AdminMenuItem("Garçom", "Visão das mesas", Icons.Default.Person, "waiter", Color(0xFF4CAF50)),
        AdminMenuItem("Caixa", "Pagamentos", Icons.Default.PointOfSale, "cashier", Color(0xFFE91E63)),
        AdminMenuItem("Gerente", "Painel operacional", Icons.Default.SupervisorAccount, "manager", Color(0xFF9C27B0)),
    )
    
    // Admin items (configuration)
    val adminItems = listOf(
        AdminMenuItem("Usuários", "Gerenciar funcionários", Icons.Default.People, "users", Color(0xFF4CAF50)),
        AdminMenuItem("Mesas", "Configurar mesas", Icons.Default.TableBar, "tables", Color(0xFF2196F3)),
        AdminMenuItem("Produtos", "Cardápio e preços", Icons.Default.MenuBook, "products", Color(0xFFFF9800)),
        AdminMenuItem("Categorias", "Organizar cardápio", Icons.Default.Category, "categories", Color(0xFF9C27B0)),
        AdminMenuItem("Pedidos", "Histórico de pedidos", Icons.Default.Receipt, "orders", Color(0xFF00BCD4)),
        AdminMenuItem("Avaliações", "Notas e comentários", Icons.Default.Star, "feedback", Color(0xFFFFB300)),
        AdminMenuItem("Relatórios", "Vendas e estatísticas", Icons.Default.BarChart, "reports", Color(0xFF607D8B)),
        AdminMenuItem("Configurações", "Sistema e loja", Icons.Default.Settings, "settings", Color(0xFF795548)),
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("MesaDigital Pro", fontWeight = FontWeight.Bold)
                        Text("Painel Administrativo", fontSize = 12.sp, color = Color.Gray)
                    }
                },
                actions = {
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
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Section: Operacional
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Operacional",
                        color = Color(0xFFFF6B35),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                
                items(operationalItems) { item ->
                    AdminMenuCard(
                        item = item,
                        onClick = {
                            when (item.route) {
                                "mesa_preview" -> onNavigateToMesaPreview()
                                "kitchen" -> onNavigateToKitchen()
                                "waiter" -> onNavigateToWaiter()
                                "cashier" -> onNavigateToCashier()
                                "manager" -> onNavigateToManager()
                            }
                        }
                    )
                }
                
                // Section: Administração
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Administração",
                        color = Color(0xFFFF6B35),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                    )
                }
                
                items(adminItems) { item ->
                    AdminMenuCard(
                        item = item,
                        onClick = {
                            when (item.route) {
                                "users" -> onNavigateToUsers()
                                "tables" -> onNavigateToTables()
                                "products" -> onNavigateToProducts()
                                "categories" -> onNavigateToCategories()
                                "orders" -> onNavigateToOrders()
                                "feedback" -> onNavigateToFeedback()
                                "reports" -> onNavigateToReports()
                                "settings" -> onNavigateToSettings()
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AdminMenuCard(
    item: AdminMenuItem,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.White.copy(alpha = 0.1f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(item.color.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.title,
                    tint = item.color,
                    modifier = Modifier.size(28.dp)
                )
            }
            
            Column {
                Text(
                    text = item.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Text(
                    text = item.subtitle,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.6f)
                )
            }
        }
    }
}
