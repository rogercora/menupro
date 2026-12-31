package com.menupro.mesadigital.ui.navigation

import android.app.Activity
import android.content.pm.ActivityInfo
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.menupro.mesadigital.data.model.UserProfile
import com.menupro.mesadigital.ui.admin.AdminScreen
import com.menupro.mesadigital.ui.admin.KioskSecurityScreen
import com.menupro.mesadigital.ui.admin.LoyaltyManagementScreen
import com.menupro.mesadigital.ui.admin.PrinterSettingsScreen
import com.menupro.mesadigital.ui.admin.ReportsScreen
import com.menupro.mesadigital.ui.admin.RolesManagementScreen
import com.menupro.mesadigital.ui.admin.TipsManagementScreen
import com.menupro.mesadigital.ui.admin.UsersManagementScreen
import com.menupro.mesadigital.ui.admin.TablesManagementScreen
import com.menupro.mesadigital.ui.admin.ProductsManagementScreen
import com.menupro.mesadigital.ui.admin.CategoriesManagementScreen
import com.menupro.mesadigital.ui.admin.FeedbackManagementScreen
import com.menupro.mesadigital.ui.admin.OrdersManagementScreen
import com.menupro.mesadigital.ui.admin.SettingsScreen
import com.menupro.mesadigital.ui.admin.StockManagementScreen
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.StoreLocaleState
import com.menupro.mesadigital.ui.i18n.kioskColor
import com.menupro.mesadigital.ui.i18n.kioskOnColor
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.staff.StaffWorkspaceScreen
import com.menupro.mesadigital.ui.auth.LoginScreen
import com.menupro.mesadigital.ui.auth.LoginViewModel
import com.menupro.mesadigital.ui.cart.CartScreen
import com.menupro.mesadigital.ui.cart.CartViewModel
import com.menupro.mesadigital.ui.cashier.CashierScreen
import com.menupro.mesadigital.ui.cashier.TransactionsScreen
import com.menupro.mesadigital.ui.delivery.CourierMobileScreen
import com.menupro.mesadigital.ui.hospitality.HospitalityScreen
import com.menupro.mesadigital.ui.delivery.DeliveryScreen
import com.menupro.mesadigital.ui.kitchen.KitchenScreen
import com.menupro.mesadigital.ui.manager.ManagerScreen
import com.menupro.mesadigital.ui.mesa.KioskAttractScreen
import com.menupro.mesadigital.ui.mesa.MenuScreen
import com.menupro.mesadigital.ui.mesa.MenuViewModel
import com.menupro.mesadigital.ui.mesa.TotemWelcomeContent
import com.menupro.mesadigital.ui.mesa.WelcomeScreen
import com.menupro.mesadigital.ui.network.NetworkOwnerScreen
import com.menupro.mesadigital.ui.reservations.ReservationsScreen
import com.menupro.mesadigital.ui.superadmin.SuperAdminScreen
import com.menupro.mesadigital.ui.waiter.WaiterScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material.icons.automirrored.filled.ArrowBack

/**
 * Resolves the desired Android Activity orientation for the active route and store mode.
 * Only customer-facing Self-Order Kiosk routes switch to portrait when configured as vertical.
 */
fun resolveDesiredOrientation(
    route: String?,
    isTotemMode: Boolean,
    totemOrientacao: String
): Int {
    val cleanRoute = route?.substringBefore("?").orEmpty()
    val isCustomerKioskRoute = cleanRoute in setOf(
        Routes.KIOSK_ATTRACT,
        Routes.KIOSK_ORDER_TYPE,
        Routes.WELCOME,
        Routes.MENU,
        Routes.CART,
        Routes.ORDER_SENT,
        Routes.ADMIN_MESA_PREVIEW
    )
    return if (isTotemMode && totemOrientacao.equals("vertical", ignoreCase = true) && isCustomerKioskRoute) {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    } else {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
}

/**
 * Navigation routes for MesaDigital Pro
 */
object Routes {
    // Authentication
    const val LOGIN = "login"
    
    // Mesa (Customer) / Self-Order Kiosk routes
    const val KIOSK_ATTRACT = "kiosk_attract"
    const val KIOSK_ORDER_TYPE = "kiosk_order_type"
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
    const val HOSPITALITY = "hospitality"
    const val DELIVERY = "delivery"
    const val COURIER = "courier"
    const val MANAGER = "manager"
    const val ADMIN = "admin"
    const val NETWORK_OWNER = "network_owner"
    const val SUPER_ADMIN = "super_admin"
    const val STAFF_HOME = "staff/home"
    
    // Admin sub-routes
    const val ADMIN_USERS = "admin/users"
    const val ADMIN_ROLES = "admin/roles"
    const val ADMIN_TABLES = "admin/tables"
    const val ADMIN_PRODUCTS = "admin/products"
    const val ADMIN_CATEGORIES = "admin/categories"
    const val ADMIN_ORDERS = "admin/orders"
    const val ADMIN_FEEDBACK = "admin/feedback"
    const val ADMIN_TIPS = "admin/tips"
    const val ADMIN_LOYALTY = "admin/loyalty"
    const val ADMIN_REPORTS = "admin/reports"
    const val ADMIN_SETTINGS = "admin/settings"
    const val ADMIN_STOCK = "admin/stock"
    const val ADMIN_PURCHASING = "admin/purchasing"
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
    val context = LocalContext.current
    val appLocale = LocalAppLocale.current
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    LaunchedEffect(currentRoute, appLocale.modoOperacao, appLocale.totemOrientacao) {
        val activity = context as? Activity ?: return@LaunchedEffect
        val desired = resolveDesiredOrientation(
            route = currentRoute,
            isTotemMode = appLocale.isTotemMode,
            totemOrientacao = appLocale.totemOrientacao
        )
        if (activity.requestedOrientation != desired) {
            activity.requestedOrientation = desired
        }
    }
    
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
                    val destination = resolveStaffStartRoute(
                        locale = AppLocaleManager.current,
                        profile = loginViewModel.uiState.value.userProfile
                    )
                    navController.navigate(destination) {
                        popUpTo(Routes.LOGIN) { inclusive = true }
                    }
                },
                viewModel = loginViewModel
            )
        }
        
        // Customer (Mesa / Self-Order Kiosk) flow
        composable(Routes.KIOSK_ATTRACT) {
            val menuViewModel: MenuViewModel = hiltViewModel()
            val products by menuViewModel.products.collectAsState()
            val locale = LocalAppLocale.current
            KioskAttractScreen(
                productImageUrls = products.mapNotNull { it.imageUrl },
                onStart = {
                    val nextRoute = if (locale.totemMostrarTelaTipoPedido) {
                        Routes.KIOSK_ORDER_TYPE
                    } else {
                        "${Routes.MENU}?mesa=0&cliente=&tipo=para_levar&totem=true"
                    }
                    navController.navigate(nextRoute)
                },
                onKioskExitAuthorized = {
                    (context as? com.menupro.mesadigital.ui.MainActivity)?.exitKioskMode()
                    performLogout()
                }
            )
        }

        composable(Routes.KIOSK_ORDER_TYPE) {
            val locale = LocalAppLocale.current
            TotemWelcomeContent(
                storeName = locale.nomeEstabelecimento,
                onStartTotemOrder = { customerName, tableNumber, orderType ->
                    val encoded = java.net.URLEncoder.encode(customerName, "UTF-8")
                    val mesaArg = tableNumber ?: 0
                    navController.navigate("${Routes.MENU}?mesa=$mesaArg&cliente=$encoded&tipo=$orderType&totem=true")
                },
                onBackToAttract = {
                    AppLocaleManager.setCustomerEnglishOverride(false)
                    navController.navigate(Routes.KIOSK_ATTRACT) {
                        popUpTo(navController.graph.id) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.WELCOME) {
            val isTotem = LocalAppLocale.current.isTotemMode
            if (isTotem) {
                LaunchedEffect(Unit) {
                    navController.navigate(Routes.KIOSK_ATTRACT) {
                        popUpTo(Routes.WELCOME) { inclusive = true }
                    }
                }
            } else {
                WelcomeScreen(
                    onStartOrder = { customerName, tableNumber ->
                        val encoded = java.net.URLEncoder.encode(customerName, "UTF-8")
                        navController.navigate("${Routes.MENU}?mesa=$tableNumber&cliente=$encoded&tipo=mesa&totem=false")
                    },
                    onStartTotemOrder = { customerName, tableNumber, orderType ->
                        val encoded = java.net.URLEncoder.encode(customerName, "UTF-8")
                        val mesaArg = tableNumber ?: 0
                        navController.navigate("${Routes.MENU}?mesa=$mesaArg&cliente=$encoded&tipo=$orderType&totem=true")
                    }
                )
            }
        }

        composable(
            route = "${Routes.MENU}?mesa={mesa}&cliente={cliente}&tipo={tipo}&totem={totem}",
            arguments = listOf(
                navArgument("mesa") {
                    type = NavType.IntType
                    defaultValue = 1
                },
                navArgument("cliente") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("tipo") {
                    type = NavType.StringType
                    defaultValue = "mesa"
                },
                navArgument("totem") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { backStackEntry ->
            val mesa = backStackEntry.arguments?.getInt("mesa") ?: 1
            val rawCliente = backStackEntry.arguments?.getString("cliente").orEmpty()
            val tipo = backStackEntry.arguments?.getString("tipo") ?: "mesa"
            val isTotem = backStackEntry.arguments?.getBoolean("totem") ?: false
            val cartViewModel: CartViewModel = hiltViewModel(backStackEntry)

            LaunchedEffect(mesa, rawCliente, tipo, isTotem) {
                val decodedName = if (rawCliente.isNotBlank()) java.net.URLDecoder.decode(rawCliente, "UTF-8") else ""
                if (isTotem) {
                    cartViewModel.configureTotemSession(tipo, if (mesa > 0) mesa else null, decodedName)
                } else {
                    cartViewModel.setTableNumber(mesa.coerceAtLeast(1))
                    if (decodedName.isNotBlank()) cartViewModel.setCustomerName(decodedName)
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
                onReturnToAttract = {
                    AppLocaleManager.setCustomerEnglishOverride(false)
                    navController.navigate(Routes.KIOSK_ATTRACT) {
                        popUpTo(navController.graph.id) { inclusive = true }
                    }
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
                onInactivityReset = {
                    navController.navigate(Routes.KIOSK_ATTRACT) {
                        popUpTo(navController.graph.id) { inclusive = true }
                    }
                },
                viewModel = cartViewModel
            )
        }

        composable(Routes.ORDER_SENT) { backStackEntry ->
            val menuEntry = remember(backStackEntry) {
                navController.previousBackStackEntry ?: backStackEntry
            }
            val cartViewModel: CartViewModel = hiltViewModel(menuEntry)
            val cartState = cartViewModel.state.collectAsState().value
            OrderSentScreen(
                isTotemMode = cartState.isTotemMode,
                orderNumber = cartState.lastOrderNumber,
                orderType = cartState.orderType,
                tableNumber = cartState.tableNumber,
                awaitingTill = cartState.lastOrderAwaitingTill,
                loyaltySummary = cartState.lastLoyaltySummary,
                onBackToMenu = {
                    if (cartState.isTotemMode) {
                        cartViewModel.clearCart()
                        AppLocaleManager.setCustomerEnglishOverride(false)
                        navController.navigate(Routes.KIOSK_ATTRACT) {
                            popUpTo(navController.graph.id) { inclusive = true }
                        }
                    } else {
                        navController.popBackStack(
                            route = "${Routes.MENU}?mesa={mesa}&cliente={cliente}&tipo={tipo}&totem={totem}",
                            inclusive = false
                        )
                    }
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
            val canGoBack = navController.previousBackStackEntry != null
            CashierScreen(
                onNavigateBack = if (canGoBack) { { navController.popBackStack() } } else null,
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
            val safeBack: () -> Unit = {
                if (!navController.popBackStack()) {
                    val fallback = resolveStaffStartRoute(AppLocaleManager.current, loginViewModel.uiState.value.userProfile)
                    navController.navigate(fallback) { popUpTo(0) { inclusive = true } }
                }
            }
            val goToTill: (() -> Unit)? = if (appLocale.isUserModuleEnabled("caixa")) {
                {
                    if (!navController.popBackStack(Routes.CASHIER, inclusive = false)) {
                        navController.navigate(Routes.CASHIER) { launchSingleTop = true }
                    }
                }
            } else null
            TransactionsScreen(
                onNavigateBack = safeBack,
                onNavigateToCashier = goToTill
            )
        }

        composable(Routes.RESERVATIONS) {
            val safeBack: () -> Unit = {
                if (!navController.popBackStack()) {
                    val fallback = resolveStaffStartRoute(AppLocaleManager.current, loginViewModel.uiState.value.userProfile)
                    navController.navigate(fallback) { popUpTo(0) { inclusive = true } }
                }
            }
            val goToTill: (() -> Unit)? = if (appLocale.isUserModuleEnabled("caixa")) {
                {
                    if (!navController.popBackStack(Routes.CASHIER, inclusive = false)) {
                        navController.navigate(Routes.CASHIER) { launchSingleTop = true }
                    }
                }
            } else null
            ReservationsScreen(
                onNavigateBack = safeBack,
                onNavigateToCashier = goToTill
            )
        }

        composable(Routes.HOSPITALITY) {
            val canGoBack = navController.previousBackStackEntry != null
            HospitalityScreen(
                onNavigateBack = if (canGoBack) { { navController.popBackStack() } } else null,
                onLogout = if (!canGoBack) performLogout else null
            )
        }

        composable(Routes.DELIVERY) {
            val safeBack: () -> Unit = {
                if (!navController.popBackStack()) {
                    val fallback = resolveStaffStartRoute(AppLocaleManager.current, loginViewModel.uiState.value.userProfile)
                    navController.navigate(fallback) { popUpTo(0) { inclusive = true } }
                }
            }
            val goToTill: (() -> Unit)? = if (appLocale.isUserModuleEnabled("caixa")) {
                {
                    if (!navController.popBackStack(Routes.CASHIER, inclusive = false)) {
                        navController.navigate(Routes.CASHIER) { launchSingleTop = true }
                    }
                }
            } else null
            DeliveryScreen(
                onNavigateBack = safeBack,
                onNavigateToCashier = goToTill
            )
        }

        composable(Routes.COURIER) {
            val fromStaffHub = navController.previousBackStackEntry?.destination?.route == Routes.STAFF_HOME
            CourierMobileScreen(
                isPreviewMode = false,
                onNavigateBack = if (fromStaffHub) { { navController.popBackStack() } } else null,
                onLogout = performLogout
            )
        }

        composable(Routes.STAFF_HOME) {
            StaffWorkspaceScreen(
                onNavigateToKitchen = { navController.navigate(Routes.KITCHEN) },
                onNavigateToWaiter = { navController.navigate(Routes.WAITER) },
                onNavigateToCashier = { navController.navigate(Routes.CASHIER) },
                onNavigateToTransactions = { navController.navigate(Routes.TRANSACTIONS) },
                onNavigateToReservations = { navController.navigate(Routes.RESERVATIONS) },
                onNavigateToDelivery = { navController.navigate(Routes.DELIVERY) },
                onNavigateToCourier = { navController.navigate(Routes.COURIER) },
                onNavigateToStock = { navController.navigate(Routes.ADMIN_STOCK) },
                onNavigateToPurchasing = { navController.navigate(Routes.ADMIN_PURCHASING) },
                onNavigateToHospitality = { navController.navigate(Routes.HOSPITALITY) },
                onNavigateToReports = { navController.navigate(Routes.ADMIN_REPORTS) },
                onLogout = performLogout
            )
        }

        composable(Routes.SUPER_ADMIN) {
            SuperAdminScreen(
                onLogout = performLogout
            )
        }

        composable(Routes.NETWORK_OWNER) {
            NetworkOwnerScreen(
                onBranchOpened = {
                    navController.navigate(Routes.ADMIN) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onLogout = performLogout
            )
        }
        
        // Admin Panel
        composable(Routes.ADMIN) {
            AdminScreen(
                onNavigateToUsers = { navController.navigate(Routes.ADMIN_USERS) },
                onNavigateToRoles = { navController.navigate(Routes.ADMIN_ROLES) },
                onNavigateToTables = { navController.navigate(Routes.ADMIN_TABLES) },
                onNavigateToProducts = { navController.navigate(Routes.ADMIN_PRODUCTS) },
                onNavigateToCategories = { navController.navigate(Routes.ADMIN_CATEGORIES) },
                onNavigateToOrders = { navController.navigate(Routes.ADMIN_ORDERS) },
                onNavigateToFeedback = { navController.navigate(Routes.ADMIN_FEEDBACK) },
                onNavigateToTips = { navController.navigate(Routes.ADMIN_TIPS) },
                onNavigateToLoyalty = { navController.navigate(Routes.ADMIN_LOYALTY) },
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
                onNavigateToStock = { navController.navigate(Routes.ADMIN_STOCK) },
                onNavigateToPurchasing = { navController.navigate(Routes.ADMIN_PURCHASING) },
                onNavigateToHospitality = { navController.navigate(Routes.HOSPITALITY) },
                onNavigateToManager = { navController.navigate(Routes.MANAGER) },
                onReturnToNetwork = {
                    navController.navigate(Routes.NETWORK_OWNER) {
                        popUpTo(0) { inclusive = true }
                    }
                },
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
            val locale = LocalAppLocale.current
            val isTotemPreview = locale.isTotemMode
            val previewStart = if (isTotemPreview) Routes.KIOSK_ATTRACT else Routes.WELCOME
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
                                text = if (isTotemPreview) {
                                    t("Modo Pré-visualização (Totem)", "Preview Mode (Self-Order Kiosk)")
                                } else {
                                    t("Modo Pré-visualização (Mesa Cliente)", "Preview Mode (Customer Table)")
                                },
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                        TextButton(
                            onClick = {
                                com.menupro.mesadigital.ui.i18n.AppLocaleManager.setCustomerEnglishOverride(false)
                                navController.popBackStack()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = Color.White)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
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
                        startDestination = previewStart
                    ) {
                        composable(Routes.KIOSK_ATTRACT) {
                            val menuViewModel: MenuViewModel = hiltViewModel()
                            val products by menuViewModel.products.collectAsState()
                            KioskAttractScreen(
                                productImageUrls = products.mapNotNull { it.imageUrl },
                                onStart = {
                                    val nextRoute = if (locale.totemMostrarTelaTipoPedido) {
                                        Routes.KIOSK_ORDER_TYPE
                                    } else {
                                        "${Routes.MENU}?mesa=0&cliente=&tipo=para_levar&totem=true"
                                    }
                                    previewNavController.navigate(nextRoute)
                                }
                            )
                        }
                        composable(Routes.KIOSK_ORDER_TYPE) {
                            TotemWelcomeContent(
                                storeName = locale.nomeEstabelecimento,
                                onStartTotemOrder = { customerName, tableNumber, orderType ->
                                    val encoded = java.net.URLEncoder.encode(customerName, "UTF-8")
                                    val mesaArg = tableNumber ?: 0
                                    previewNavController.navigate("${Routes.MENU}?mesa=$mesaArg&cliente=$encoded&tipo=$orderType&totem=true")
                                },
                                onBackToAttract = {
                                    AppLocaleManager.setCustomerEnglishOverride(false)
                                    previewNavController.navigate(Routes.KIOSK_ATTRACT) {
                                        popUpTo(previewNavController.graph.id) { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable(Routes.WELCOME) {
                            WelcomeScreen(
                                onStartOrder = { customerName, tableNumber ->
                                    val encoded = java.net.URLEncoder.encode(customerName, "UTF-8")
                                    previewNavController.navigate("${Routes.MENU}?mesa=$tableNumber&cliente=$encoded&tipo=mesa&totem=false")
                                },
                                onStartTotemOrder = { customerName, tableNumber, orderType ->
                                    val encoded = java.net.URLEncoder.encode(customerName, "UTF-8")
                                    val mesaArg = tableNumber ?: 0
                                    previewNavController.navigate("${Routes.MENU}?mesa=$mesaArg&cliente=$encoded&tipo=$orderType&totem=true")
                                }
                            )
                        }
                        composable(
                            route = "${Routes.MENU}?mesa={mesa}&cliente={cliente}&tipo={tipo}&totem={totem}",
                            arguments = listOf(
                                navArgument("mesa") {
                                    type = NavType.IntType
                                    defaultValue = 1
                                },
                                navArgument("cliente") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                },
                                navArgument("tipo") {
                                    type = NavType.StringType
                                    defaultValue = "mesa"
                                },
                                navArgument("totem") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                }
                            )
                        ) { backStackEntry ->
                            val mesa = backStackEntry.arguments?.getInt("mesa") ?: 1
                            val rawCliente = backStackEntry.arguments?.getString("cliente").orEmpty()
                            val tipo = backStackEntry.arguments?.getString("tipo") ?: "mesa"
                            val isTotem = backStackEntry.arguments?.getBoolean("totem") ?: false
                            val cartViewModel: CartViewModel = hiltViewModel(backStackEntry)
                            LaunchedEffect(mesa, rawCliente, tipo, isTotem) {
                                val decodedName = if (rawCliente.isNotBlank()) java.net.URLDecoder.decode(rawCliente, "UTF-8") else ""
                                if (isTotem) {
                                    cartViewModel.configureTotemSession(tipo, if (mesa > 0) mesa else null, decodedName)
                                } else {
                                    cartViewModel.setTableNumber(mesa.coerceAtLeast(1))
                                    if (decodedName.isNotBlank()) cartViewModel.setCustomerName(decodedName)
                                }
                            }
                            MenuScreen(
                                onNavigateToCart = { previewNavController.navigate(Routes.CART) },
                                onNavigateBack = { previewNavController.popBackStack() },
                                onNavigateToOrders = { previewNavController.navigate(Routes.ORDERS) },
                                onReturnToAttract = {
                                    AppLocaleManager.setCustomerEnglishOverride(false)
                                    previewNavController.navigate(Routes.KIOSK_ATTRACT) {
                                        popUpTo(previewNavController.graph.id) { inclusive = true }
                                    }
                                },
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
                                onInactivityReset = {
                                    previewNavController.navigate(Routes.KIOSK_ATTRACT) {
                                        popUpTo(previewNavController.graph.id) { inclusive = true }
                                    }
                                },
                                viewModel = cartViewModel
                            )
                        }
                        composable(Routes.ORDER_SENT) { backStackEntry ->
                            val menuEntry = remember(backStackEntry) {
                                previewNavController.previousBackStackEntry ?: backStackEntry
                            }
                            val cartViewModel: CartViewModel = hiltViewModel(menuEntry)
                            val cartState = cartViewModel.state.collectAsState().value
                            OrderSentScreen(
                                isTotemMode = cartState.isTotemMode,
                                orderNumber = cartState.lastOrderNumber,
                                orderType = cartState.orderType,
                                tableNumber = cartState.tableNumber,
                                awaitingTill = cartState.lastOrderAwaitingTill,
                                loyaltySummary = cartState.lastLoyaltySummary,
                                onBackToMenu = {
                                    if (cartState.isTotemMode) {
                                        cartViewModel.clearCart()
                                        AppLocaleManager.setCustomerEnglishOverride(false)
                                        previewNavController.navigate(Routes.KIOSK_ATTRACT) {
                                            popUpTo(previewNavController.graph.id) { inclusive = true }
                                        }
                                    } else {
                                        previewNavController.popBackStack(
                                            route = "${Routes.MENU}?mesa={mesa}&cliente={cliente}&tipo={tipo}&totem={totem}",
                                            inclusive = false
                                        )
                                    }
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

        composable(Routes.ADMIN_ROLES) {
            RolesManagementScreen(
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

        composable(Routes.ADMIN_LOYALTY) {
            LoyaltyManagementScreen(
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
        
        composable(Routes.ADMIN_REPORTS) {
            ReportsScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable(Routes.ADMIN_SETTINGS) {
            SettingsScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable(Routes.ADMIN_STOCK) {
            val canGoBack = navController.previousBackStackEntry != null
            StockManagementScreen(
                onNavigateBack = if (canGoBack) { { navController.popBackStack() } } else null,
                onLogout = if (!canGoBack) performLogout else null
            )
        }
        composable(Routes.ADMIN_PURCHASING) {
            val canGoBack = navController.previousBackStackEntry != null
            StockManagementScreen(
                onNavigateBack = if (canGoBack) { { navController.popBackStack() } } else null,
                onLogout = if (!canGoBack) performLogout else null,
                initialTabKey = "orders"
            )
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
                onNavigateToLoyalty = { navController.navigate(Routes.ADMIN_LOYALTY) },
                onNavigateToKiosk = { navController.navigate(Routes.ADMIN_KIOSK) },
                onNavigateToPrinter = { navController.navigate(Routes.ADMIN_PRINTER) },
                onNavigateToReports = { navController.navigate(Routes.ADMIN_REPORTS) },
                onNavigateToSettings = { navController.navigate(Routes.ADMIN_SETTINGS) },
                onNavigateToStock = { navController.navigate(Routes.ADMIN_STOCK) },
                onNavigateToPurchasing = { navController.navigate(Routes.ADMIN_PURCHASING) },
                onNavigateToHospitality = { navController.navigate(Routes.HOSPITALITY) },
                onNavigateBack = if (fromAdmin) { { navController.popBackStack() } } else null,
                onLogout = performLogout
            )
        }
    }
}

@Composable
private fun OrderSentScreen(
    isTotemMode: Boolean = false,
    orderNumber: Int? = null,
    orderType: String = "mesa",
    tableNumber: Int = 0,
    awaitingTill: Boolean = false,
    loyaltySummary: String? = null,
    onBackToMenu: () -> Unit
) {
    val appLocale = LocalAppLocale.current
    val brandAccent = kioskColor(appLocale.totemCorDestaque, "#EA580C")
    val ctaColor = kioskColor(appLocale.totemCorBotaoPrincipal, "#15803D")
    val onCtaColor = kioskOnColor(appLocale.totemCorBotaoPrincipal, "#15803D")
    var autoReturnSeconds by remember(isTotemMode) { mutableIntStateOf(12) }

    LaunchedEffect(isTotemMode) {
        if (!isTotemMode) return@LaunchedEffect
        while (autoReturnSeconds > 0) {
            delay(1000L)
            autoReturnSeconds -= 1
        }
        onBackToMenu()
    }

    val containerColor = if (isTotemMode) Color(0xFFF8F9FA) else MaterialTheme.colorScheme.background
    val titleColor = if (isTotemMode) Color(0xFF18181B) else MaterialTheme.colorScheme.onBackground
    val subtitleColor = if (isTotemMode) Color(0xFF64748B) else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = if (isTotemMode) Color.White else Color.Transparent,
            shadowElevation = if (isTotemMode) 8.dp else 0.dp,
            modifier = Modifier.padding(24.dp)
        ) {
            Column(
                modifier = Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Icon(
                    imageVector = if (awaitingTill) Icons.Default.Visibility else Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(100.dp),
                    tint = if (awaitingTill) Color(0xFFD97706) else if (isTotemMode) ctaColor else Color(0xFF4CAF50)
                )

                if (isTotemMode && orderNumber != null && orderNumber > 0) {
                    Text(
                        text = t("SENHA #$orderNumber", "ORDER #$orderNumber"),
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Black,
                        color = titleColor
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = (if (orderType == "para_levar") ctaColor else brandAccent).copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = when {
                                orderType == "para_levar" -> t("PARA VIAGEM", "TAKEAWAY")
                                tableNumber > 0 -> t("COMER AQUI • MESA $tableNumber", "EAT IN • TABLE $tableNumber")
                                else -> t("COMER AQUI", "EAT IN")
                            },
                            color = if (orderType == "para_levar") ctaColor else brandAccent,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                        )
                    }
                }

                Text(
                    text = when {
                        isTotemMode && awaitingTill -> t("Dirija-se ao Caixa para Pagar", "Please Pay at the Till")
                        isTotemMode -> t("Pagamento confirmado! Seu pedido está em preparo!", "Payment Confirmed! Your order is being prepared!")
                        else -> t("Pedido Enviado!", "Order Sent!")
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = when {
                        isTotemMode && awaitingTill -> t(
                            "Seu pedido só entra em preparo após a confirmação do pagamento no Caixa.",
                            "Your order will be sent to the kitchen once paid at the Till."
                        )
                        isTotemMode && (orderType == "para_levar" || tableNumber <= 0) -> t(
                            "Aguarde sua senha ser chamada no balcão.",
                            "Please wait for your order number at the counter."
                        )
                        isTotemMode -> t(
                            "Sente-se na mesa $tableNumber — levaremos seu pedido até você!",
                            "Please take a seat at table $tableNumber — we'll bring it right over!"
                        )
                        else -> t("Acompanhe o status em Meus Pedidos", "Track your order status in My Orders")
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = subtitleColor,
                    textAlign = TextAlign.Center
                )

                if (!loyaltySummary.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isTotemMode) brandAccent.copy(alpha = 0.12f) else Color(0xFF00ACC1).copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = loyaltySummary,
                            color = if (isTotemMode) brandAccent else Color(0xFF80DEEA),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = onBackToMenu,
                    modifier = Modifier.padding(horizontal = 24.dp).height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = if (isTotemMode) ButtonDefaults.buttonColors(containerColor = ctaColor) else ButtonDefaults.buttonColors()
                ) {
                    Text(
                        if (isTotemMode) t("Novo Pedido (${autoReturnSeconds}s)", "Start New Order (${autoReturnSeconds}s)")
                        else t("Continuar Pedindo", "Keep Ordering"),
                        fontWeight = FontWeight.Bold,
                        color = if (isTotemMode) onCtaColor else Color.White
                    )
                }
            }
        }
    }
}

internal fun resolveStaffStartRoute(locale: StoreLocaleState, profile: UserProfile?): String {
    when (profile) {
        UserProfile.ADMIN -> return Routes.ADMIN
        UserProfile.GERENTE -> return Routes.MANAGER
        UserProfile.ADMIN_REDE -> return Routes.NETWORK_OWNER
        UserProfile.SUPER_ADMIN -> return Routes.SUPER_ADMIN
        UserProfile.MESA, null -> return Routes.WELCOME
        else -> Unit
    }

    // Legacy single-hub operational tiers preserve their native screens when not expanded with extra modules
    if (profile == UserProfile.CAIXA &&
        locale.isUserModuleEnabled("caixa") &&
        !locale.isUserModuleEnabled("cozinha") &&
        !locale.isUserModuleEnabled("relatorios") &&
        !locale.isUserModuleEnabled("estoque") &&
        !locale.isUserModuleEnabled("compras") &&
        !locale.isUserModuleEnabled("hospitality")
    ) {
        return Routes.CASHIER
    }
    if (profile == UserProfile.GARCOM &&
        locale.isUserModuleEnabled("mesas") &&
        !locale.isUserModuleEnabled("caixa") &&
        !locale.isUserModuleEnabled("delivery") &&
        !locale.isUserModuleEnabled("relatorios") &&
        !locale.isUserModuleEnabled("estoque") &&
        !locale.isUserModuleEnabled("compras") &&
        !locale.isUserModuleEnabled("hospitality")
    ) {
        return Routes.WAITER
    }

    val destinations = linkedSetOf<String>()
    if (locale.isUserModuleEnabled("caixa")) destinations += Routes.CASHIER
    if (locale.isUserModuleEnabled("cozinha")) destinations += Routes.KITCHEN
    if (locale.isUserModuleEnabled("mesas")) destinations += Routes.WAITER
    if (locale.isUserModuleEnabled("delivery")) {
        destinations += if (profile == UserProfile.ENTREGADOR) Routes.COURIER else Routes.DELIVERY
    }
    if (locale.isUserModuleEnabled("reservas")) destinations += Routes.RESERVATIONS
    if (locale.isUserModuleEnabled("hospitality")) destinations += Routes.HOSPITALITY
    if (locale.isUserModuleEnabled("relatorios")) destinations += Routes.ADMIN_REPORTS
    if (locale.isUserModuleEnabled("estoque")) destinations += Routes.ADMIN_STOCK
    if (locale.isUserModuleEnabled("compras") && Routes.ADMIN_STOCK !in destinations) {
        destinations += Routes.ADMIN_PURCHASING
    }

    return if (destinations.size == 1) destinations.first() else Routes.STAFF_HOME
}
