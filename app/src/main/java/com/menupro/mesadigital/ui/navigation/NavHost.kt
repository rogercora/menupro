package com.menupro.mesadigital.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.menupro.mesadigital.data.model.UserProfile
import com.menupro.mesadigital.ui.auth.LoginScreen
import com.menupro.mesadigital.ui.auth.LoginViewModel
import com.menupro.mesadigital.ui.cart.CartScreen
import com.menupro.mesadigital.ui.cart.CartViewModel
import com.menupro.mesadigital.ui.kitchen.KitchenScreen
import com.menupro.mesadigital.ui.mesa.MenuScreen
import com.menupro.mesadigital.ui.mesa.WelcomeScreen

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
    const val CASHIER = "cashier"
    const val MANAGER = "manager"
    const val ADMIN = "admin"
}

@Composable
fun MesaDigitalNavHost(
    navController: NavHostController = rememberNavController(),
    startWithLogin: Boolean = false
) {
    NavHost(
        navController = navController,
        startDestination = if (startWithLogin) Routes.LOGIN else Routes.WELCOME
    ) {
        // Login screen
        composable(Routes.LOGIN) {
            val loginViewModel: LoginViewModel = hiltViewModel()
            
            LoginScreen(
                onLoginSuccess = {
                    // Navigate based on user profile
                    val destination = when (loginViewModel.uiState.value.userProfile) {
                        UserProfile.COZINHA -> Routes.KITCHEN
                        UserProfile.GARCOM -> Routes.WAITER
                        UserProfile.CAIXA -> Routes.CASHIER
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
                onStartOrder = { customerName ->
                    navController.navigate(Routes.MENU)
                }
            )
        }
        
        composable(Routes.MENU) { backStackEntry ->
            val parentEntry = remember(backStackEntry) {
                navController.getBackStackEntry(Routes.MENU)
            }
            val cartViewModel: CartViewModel = hiltViewModel(parentEntry)
            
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
                cartViewModel = cartViewModel
            )
        }
        
        composable(Routes.CART) { backStackEntry ->
            val parentEntry = remember(backStackEntry) {
                navController.getBackStackEntry(Routes.MENU)
            }
            val cartViewModel: CartViewModel = hiltViewModel(parentEntry)
            
            CartScreen(
                onNavigateBack = {
                    navController.popBackStack()
                },
                onOrderSent = {
                    navController.navigate(Routes.ORDER_SENT) {
                        popUpTo(Routes.MENU) { inclusive = false }
                    }
                },
                viewModel = cartViewModel
            )
        }
        
        composable(Routes.ORDER_SENT) {
            OrderSentScreen(
                onBackToMenu = {
                    navController.popBackStack(Routes.MENU, inclusive = false)
                }
            )
        }
        
        composable(Routes.ORDERS) { backStackEntry ->
            val parentEntry = remember(backStackEntry) {
                navController.getBackStackEntry(Routes.MENU)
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
                }
            )
        }
    }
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
                text = "Pedido Enviado!",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            
            Text(
                text = "Acompanhe o status em Meus Pedidos",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            Spacer(modifier = Modifier.height(16.dp))
            
            Button(
                onClick = onBackToMenu,
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                Text("Continuar Pedindo")
            }
        }
    }
}
