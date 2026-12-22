package com.menupro.mesadigital.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.menupro.mesadigital.data.model.UserProfile
import com.menupro.mesadigital.ui.admin.AdminScreen
import com.menupro.mesadigital.ui.admin.KioskSecurityScreen
import com.menupro.mesadigital.ui.admin.PrinterSettingsScreen
import com.menupro.mesadigital.ui.admin.TipsManagementScreen
import com.menupro.mesadigital.ui.admin.UsersManagementScreen
import com.menupro.mesadigital.ui.admin.TablesManagementScreen
import com.menupro.mesadigital.ui.admin.ProductsManagementScreen
import com.menupro.mesadigital.ui.admin.CategoriesManagementScreen
import com.menupro.mesadigital.ui.admin.FeedbackManagementScreen
import com.menupro.mesadigital.ui.admin.OrdersManagementScreen
import com.menupro.mesadigital.ui.admin.SettingsScreen
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.auth.LoginScreen
import com.menupro.mesadigital.ui.auth.LoginViewModel
import com.menupro.mesadigital.ui.cart.CartScreen
import com.menupro.mesadigital.ui.cart.CartViewModel
import com.menupro.mesadigital.ui.cashier.CashierScreen
import com.menupro.mesadigital.ui.cashier.TransactionsScreen
import com.menupro.mesadigital.ui.delivery.CourierMobileScreen
import com.menupro.mesadigital.ui.delivery.DeliveryScreen
import com.menupro.mesadigital.ui.kitchen.KitchenScreen
import com.menupro.mesadigital.ui.manager.ManagerScreen
import com.menupro.mesadigital.ui.mesa.MenuScreen
import com.menupro.mesadigital.ui.mesa.MenuViewModel
import com.menupro.mesadigital.ui.mesa.WelcomeScreen
import com.menupro.mesadigital.ui.reservations.ReservationsScreen
import com.menupro.mesadigital.ui.waiter.WaiterScreen
import kotlinx.coroutines.launch

/**
 * Navigation routes for MesaDigital Pro
 */
object Routes {
    // Authentication
    const val LOGIN = "login"
    
    // Mesa (Customer) routes
    const val WELCOME = "welcome"
    const val MENU = "menu"
    const val CART = "cart"
    const val ORDER_SENT = "order_sent"
    const val ORDERS = "orders"
    const val PAYMENT = "payment"
    
    // Staff routes
    const val KITCHEN = "kitchen"
    const val WAITER = "waiter"
    const val WAITER_ORDER = "waiter_order/{mesaNumero}"
    const val WAITER_ORDER_MENU = "waiter_order_menu"
    const val WAITER_ORDER_CART = "waiter_order_cart"
    const val CASHIER = "cashier"
    const val TRANSACTIONS = "transactions"
    const val RESERVATIONS = "reservations"
    const val DELIVERY = "delivery"
    const val COURIER = "courier"
    const val MANAGER = "manager"
    const val ADMIN = "admin"
    
    // Admin sub-routes
    const val ADMIN_USERS = "admin/users"
    const val ADMIN_TABLES = "admin/tables"
    const val ADMIN_PRODUCTS = "admin/products"
    const val ADMIN_CATEGORIES = "admin/categories"
    const val ADMIN_ORDERS = "admin/orders"
    const val ADMIN_FEEDBACK = "admin/feedback"
    const val ADMIN_TIPS = "admin/tips"
    const val ADMIN_REPORTS = "admin/reports"
    const val ADMIN_SETTINGS = "admin/settings"
    const val ADMIN_KIOSK = "admin/kiosk"
    const val ADMIN_PRINTER = "admin/printer"
    const val ADMIN_MESA_PREVIEW = "admin/mesa_preview"
    const val ADMIN_COURIER_PREVIEW = "admin/courier_preview"
}

@Composable
fun MesaDigitalNavHost(
    navController: NavHostController = rememberNavController(),
    startWithLogin: Boolean = false,
    startRoute: String? = null
) {
    val startDestination = when {
        startWithLogin -> Routes.LOGIN
        startRoute != null -> startRoute
        else -> Routes.WELCOME
    }
    
    // Shared LoginViewModel for logout functionality across screens
    val loginViewModel: LoginViewModel = hiltViewModel()
    val coroutineScope = rememberCoroutineScope()
    
    // Helper function to perform logout without login/logout race condition
    val performLogout: () -> Unit = {
        loginViewModel.logout {
            navController.navigate(Routes.LOGIN) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    // Automatically redirect to Login when JWT expires (401 Unauthorized)
    LaunchedEffect(Unit) {
        loginViewModel.sessionExpiredEvents.collect {
            if (navController.currentDestination?.route != Routes.LOGIN) {
                loginViewModel.handleSessionExpired {
                    navController.navigate(Routes.LOGIN) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        // Login screen
        composable(Routes.LOGIN) {
            LoginScreen(
                onLoginSuccess = {
                    // Navigate based on user profile
                    val destination = when (loginViewModel.uiState.value.userProfile) {
                        UserProfile.COZINHA -> Routes.KITCHEN
                        UserProfile.GARCOM -> Routes.WAITER
                        UserProfile.CAIXA -> Routes.CASHIER
                        UserProfile.ENTREGADOR -> Routes.COURIER
                        UserProfile.GERENTE -> Routes.MANAGER
                        UserProfile.ADMIN -> Routes.ADMIN
                        else -> Routes.WELCOME // Default for MESA profile
                    }
                    navController.navigate(destination) {
                        popUpTo(Routes.LOGIN) { inclusive = true }
                    }
                },
                viewModel = loginViewModel
            )
        }
        
        // Customer (Mesa) flow
        composable(Routes.WELCOME) {
            WelcomeScreen(
                onStartOrder = { customerName, tableNumber ->
                    val encoded = java.net.URLEncoder.encode(customerName, "UTF-8")
                    navController.navigate("${Routes.MENU}?mesa=$tableNumber&cliente=$encoded")
                }
            )
        }

        composable(
            route = "${Routes.MENU}?mesa={mesa}&cliente={cliente}",
            arguments = listOf(
                navArgument("mesa") {
                    type = NavType.IntType
                    defaultValue = 1
                },
                navArgument("cliente") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { backStackEntry ->
            val mesa = backStackEntry.arguments?.getInt("mesa") ?: 1
            val rawCliente = backStackEntry.arguments?.getString("cliente").orEmpty()
            val cartViewModel: CartViewModel = hiltViewModel(backStackEntry)

            LaunchedEffect(mesa, rawCliente) {
                cartViewModel.setTableNumber(mesa)
                if (rawCliente.isNotBlank()) {
                    cartViewModel.setCustomerName(java.net.URLDecoder.decode(rawCliente, "UTF-8"))
                }
            }

            val context = androidx.compose.ui.platform.LocalContext.current
            MenuScreen(
                onNavigateToCart = {
                    navController.navigate(Routes.CART)
                },
                onNavigateBack = {
                    navController.popBackStack()
                },
                onNavigateToOrders = {
                    navController.navigate(Routes.ORDERS)
                },
                onKioskExitAuthorized = {
                    (context as? com.menupro.mesadigital.ui.MainActivity)?.exitKioskMode()
                    performLogout()
                },
                cartViewModel = cartViewModel
            )
        }

        composable(Routes.CART) { backStackEntry ->
            val parentEntry = remember(backStackEntry) {
                navController.previousBackStackEntry ?: backStackEntry
            }
            val cartViewModel: CartViewModel = hiltViewModel(parentEntry)

            CartScreen(
                onNavigateBack = {
                    navController.popBackStack()
                },
                onOrderSent = {
                    navController.navigate(Routes.ORDER_SENT) {
                        popUpTo(parentEntry.destination.route ?: Routes.MENU) { inclusive = false }
                    }
                },
                viewModel = cartViewModel
            )
        }

        composable(Routes.ORDER_SENT) {
            OrderSentScreen(
                onBackToMenu = {
                    navController.popBackStack(
                        route = "${Routes.MENU}?mesa={mesa}&cliente={cliente}",
                        inclusive = false
                    )
                }
            )
        }

        composable(Routes.ORDERS) { backStackEntry ->
            val parentEntry = remember(backStackEntry) {
                navController.previousBackStackEntry ?: backStackEntry
            }
            val cartViewModel: CartViewModel = hiltViewModel(parentEntry)

            com.menupro.mesadigital.ui.orders.MyOrdersScreen(
                onNavigateBack = {
                    navController.popBackStack()
                },
                cartViewModel = cartViewModel
            )
        }
        
        // Staff routes
        composable(Routes.KITCHEN) {
            KitchenScreen(
                onNavigateBack = {
                    navController.popBackStack()
                },
                onLogout = performLogout
            )
        }
        
        composable(Routes.WAITER) {
            WaiterScreen(
                onNavigateBack = {
                    navController.popBackStack()
                },
                onNavigateToReservations = {
                    navController.navigate(Routes.RESERVATIONS)
                },
                onLogout = performLogout,
                onFazerPedido = { mesaNumero, clienteNome ->
                    val encoded = clienteNome?.let { java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
                    navController.navigate("waiter_order/$mesaNumero?cliente=$encoded")
                }
            )
        }
        
        composable(
            route = "waiter_order/{mesaNumero}?cliente={cliente}",
            arguments = listOf(
                navArgument("mesaNumero") {
                    type = NavType.IntType
                    defaultValue = 1
                },
                navArgument("cliente") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { backStackEntry ->
            val mesaNumero = backStackEntry.arguments?.getInt("mesaNumero") ?: 1
            val cliente = backStackEntry.arguments?.getString("cliente").orEmpty()
            val waiterOrderNavController = rememberNavController()
            val cartViewModel: CartViewModel = hiltViewModel(backStackEntry)
            
            LaunchedEffect(mesaNumero, cliente) {
                cartViewModel.setTableNumber(mesaNumero)
                cartViewModel.setCustomerName(
                    if (cliente.isNotBlank()) java.net.URLDecoder.decode(cliente, "UTF-8")
                    else "Mesa $mesaNumero"
                )
            }
            
            NavHost(
                navController = waiterOrderNavController,
                startDestination = Routes.WAITER_ORDER_MENU
            ) {
                composable(Routes.WAITER_ORDER_MENU) {
                    val menuViewModel: MenuViewModel = hiltViewModel()
                    MenuScreen(
                        onNavigateToCart = {
                            waiterOrderNavController.navigate(Routes.WAITER_ORDER_CART)
                        },
                        onNavigateBack = {
                            navController.popBackStack()
                        },
                        onNavigateToOrders = null,
                        showBackButton = true,
                        cartViewModel = cartViewModel,
                        menuViewModel = menuViewModel
                    )
                }
                composable(Routes.WAITER_ORDER_CART) {
                    CartScreen(
                        onNavigateBack = { waiterOrderNavController.popBackStack() },
                        onOrderSent = {
                            navController.popBackStack(Routes.WAITER, false)
                        },
                        viewModel = cartViewModel
                    )
                }
            }
        }
        
        composable(Routes.CASHIER) {
            CashierScreen(
                onNavigateBack = {
                    navController.popBackStack()
                },
                onNavigateToTransactions = {
                    navController.navigate(Routes.TRANSACTIONS)
                },
                onNavigateToReservations = {
                    navController.navigate(Routes.RESERVATIONS)
                },
                onNavigateToDelivery = {
                    navController.navigate(Routes.DELIVERY)
                },
                onLogout = performLogout
            )
        }

        composable(Routes.TRANSACTIONS) {
            TransactionsScreen(
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        composable(Routes.RESERVATIONS) {
            ReservationsScreen(
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        composable(Routes.DELIVERY) {
            DeliveryScreen(
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        composable(Routes.COURIER) {
            CourierMobileScreen(
                isPreviewMode = false,
                onLogout = performLogout
            )
        }
        
        // Admin Panel
        composable(Routes.ADMIN) {
            AdminScreen(
                onNavigateToUsers = { navController.navigate(Routes.ADMIN_USERS) },
                onNavigateToTables = { navController.navigate(Routes.ADMIN_TABLES) },
                onNavigateToProducts = { navController.navigate(Routes.ADMIN_PRODUCTS) },
                onNavigateToCategories = { navController.navigate(Routes.ADMIN_CATEGORIES) },
                onNavigateToOrders = { navController.navigate(Routes.ADMIN_ORDERS) },
                onNavigateToFeedback = { navController.navigate(Routes.ADMIN_FEEDBACK) },
                onNavigateToTips = { navController.navigate(Routes.ADMIN_TIPS) },
                onNavigateToReports = { navController.navigate(Routes.ADMIN_REPORTS) },
                onNavigateToSettings = { navController.navigate(Routes.ADMIN_SETTINGS) },
                onNavigateToKiosk = { navController.navigate(Routes.ADMIN_KIOSK) },
                onNavigateToPrinter = { navController.navigate(Routes.ADMIN_PRINTER) },
                onNavigateToKitchen = { navController.navigate(Routes.KITCHEN) },
                onNavigateToWaiter = { navController.navigate(Routes.WAITER) },
                onNavigateToCashier = { navController.navigate(Routes.CASHIER) },
                onNavigateToTransactions = { navController.navigate(Routes.TRANSACTIONS) },
                onNavigateToReservations = { navController.navigate(Routes.RESERVATIONS) },
                onNavigateToDelivery = { navController.navigate(Routes.DELIVERY) },
                onNavigateToCourierPreview = { navController.navigate(Routes.ADMIN_COURIER_PREVIEW) },
                onNavigateToMesaPreview = { navController.navigate(Routes.ADMIN_MESA_PREVIEW) },
                onNavigateToManager = { navController.navigate(Routes.MANAGER) },
                onLogout = performLogout
            )
        }

        composable(Routes.ADMIN_COURIER_PREVIEW) {
            CourierMobileScreen(
                isPreviewMode = true,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Routes.ADMIN_MESA_PREVIEW) {
            val previewNavController = rememberNavController()
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = Color(0xFF2196F3),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Visibility,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = t("Modo Pré-visualização (Mesa Cliente)", "Preview Mode (Customer Table)"),
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                        TextButton(
                            onClick = { navController.popBackStack() },
                            colors = ButtonDefaults.textButtonColors(contentColor = Color.White)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowBack,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(t("Voltar ao Admin", "Back to Admin"), fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = previewNavController,
                        startDestination = Routes.WELCOME
                    ) {
                        composable(Routes.WELCOME) {
                            WelcomeScreen(
                                onStartOrder = { customerName, tableNumber ->
                                    val encoded = java.net.URLEncoder.encode(customerName, "UTF-8")
                                    previewNavController.navigate("${Routes.MENU}?mesa=$tableNumber&cliente=$encoded")
                                }
                            )
                        }
                        composable(
                            route = "${Routes.MENU}?mesa={mesa}&cliente={cliente}",
                            arguments = listOf(
                                navArgument("mesa") {
                                    type = NavType.IntType
                                    defaultValue = 1
                                },
                                navArgument("cliente") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                }
                            )
                        ) { backStackEntry ->
                            val mesa = backStackEntry.arguments?.getInt("mesa") ?: 1
                            val rawCliente = backStackEntry.arguments?.getString("cliente").orEmpty()
                            val cartViewModel: CartViewModel = hiltViewModel(backStackEntry)
                            LaunchedEffect(mesa, rawCliente) {
                                cartViewModel.setTableNumber(mesa)
                                if (rawCliente.isNotBlank()) {
                                    cartViewModel.setCustomerName(java.net.URLDecoder.decode(rawCliente, "UTF-8"))
                                }
                            }
                            MenuScreen(
                                onNavigateToCart = { previewNavController.navigate(Routes.CART) },
                                onNavigateBack = { previewNavController.popBackStack() },
                                onNavigateToOrders = { previewNavController.navigate(Routes.ORDERS) },
                                cartViewModel = cartViewModel
                            )
                        }
                        composable(Routes.CART) { backStackEntry ->
                            val parentEntry = remember(backStackEntry) {
                                previewNavController.previousBackStackEntry ?: backStackEntry
                            }
                            val cartViewModel: CartViewModel = hiltViewModel(parentEntry)
                            CartScreen(
                                onNavigateBack = { previewNavController.popBackStack() },
                                onOrderSent = {
                                    previewNavController.navigate(Routes.ORDER_SENT) {
                                        popUpTo(parentEntry.destination.route ?: Routes.MENU) { inclusive = false }
                                    }
                                },
                                viewModel = cartViewModel
                            )
                        }
                        composable(Routes.ORDER_SENT) {
                            OrderSentScreen(
                                onBackToMenu = {
                                    previewNavController.popBackStack(
                                        route = "${Routes.MENU}?mesa={mesa}&cliente={cliente}",
                                        inclusive = false
                                    )
                                }
                            )
                        }
                        composable(Routes.ORDERS) { backStackEntry ->
                            val parentEntry = remember(backStackEntry) {
                                previewNavController.previousBackStackEntry ?: backStackEntry
                            }
                            val cartViewModel: CartViewModel = hiltViewModel(parentEntry)
                            com.menupro.mesadigital.ui.orders.MyOrdersScreen(
                                onNavigateBack = { previewNavController.popBackStack() },
                                cartViewModel = cartViewModel
                            )
                        }
                    }
                }
            }
        }
        
        composable(Routes.ADMIN_USERS) {
            UsersManagementScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
        
        composable(Routes.ADMIN_TABLES) {
            TablesManagementScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
        
        composable(Routes.ADMIN_PRODUCTS) {
            ProductsManagementScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
        
        composable(Routes.ADMIN_CATEGORIES) {
            CategoriesManagementScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
        
        composable(Routes.ADMIN_ORDERS) {
            OrdersManagementScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Routes.ADMIN_FEEDBACK) {
            FeedbackManagementScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Routes.ADMIN_TIPS) {
            TipsManagementScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Routes.ADMIN_KIOSK) {
            KioskSecurityScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Routes.ADMIN_PRINTER) {
            PrinterSettingsScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
        
        // Remaining placeholder route: Reports
        composable(Routes.ADMIN_REPORTS) {
            PlaceholderScreen(title = t("Relatórios", "Reports"), onBack = { navController.popBackStack() })
        }
        composable(Routes.ADMIN_SETTINGS) {
            SettingsScreen(onNavigateBack = { navController.popBackStack() })
        }
        
        // Manager - operational view (different from Admin)
        composable(Routes.MANAGER) {
            val fromAdmin = navController.previousBackStackEntry?.destination?.route == Routes.ADMIN
            ManagerScreen(
                onNavigateToKitchen = { navController.navigate(Routes.KITCHEN) },
                onNavigateToWaiter = { navController.navigate(Routes.WAITER) },
                onNavigateToCashier = { navController.navigate(Routes.CASHIER) },
                onNavigateToTransactions = { navController.navigate(Routes.TRANSACTIONS) },
                onNavigateToReservations = { navController.navigate(Routes.RESERVATIONS) },
                onNavigateToDelivery = { navController.navigate(Routes.DELIVERY) },
                onNavigateToTables = { navController.navigate(Routes.ADMIN_TABLES) },
                onNavigateToProducts = { navController.navigate(Routes.ADMIN_PRODUCTS) },
                onNavigateToOrders = { navController.navigate(Routes.ADMIN_ORDERS) },
                onNavigateToFeedback = { navController.navigate(Routes.ADMIN_FEEDBACK) },
                onNavigateToTips = { navController.navigate(Routes.ADMIN_TIPS) },
                onNavigateToKiosk = { navController.navigate(Routes.ADMIN_KIOSK) },
                onNavigateToPrinter = { navController.navigate(Routes.ADMIN_PRINTER) },
                onNavigateToReports = { navController.navigate(Routes.ADMIN_REPORTS) },
                onNavigateToSettings = { navController.navigate(Routes.ADMIN_SETTINGS) },
                onNavigateBack = if (fromAdmin) { { navController.popBackStack() } } else null,
                onLogout = performLogout
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaceholderScreen(title: String, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center
        ) {
            Text(t("$title - Em desenvolvimento", "$title - Coming soon"))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopAppBar(
    title: @Composable () -> Unit,
    navigationIcon: @Composable () -> Unit
) {
    androidx.compose.material3.TopAppBar(
        title = title,
        navigationIcon = navigationIcon
    )
}

@Composable
private fun OrderSentScreen(
    onBackToMenu: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(120.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            
            Text(
                text = t("Pedido Enviado!", "Order Sent!"),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            
            Text(
                text = t("Acompanhe o status em Meus Pedidos", "Track your order status in My Orders"),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            Spacer(modifier = Modifier.height(16.dp))
            
            Button(
                onClick = onBackToMenu,
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                Text(t("Continuar Pedindo", "Keep Ordering"))
            }
        }
    }
}
