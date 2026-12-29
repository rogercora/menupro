package com.menupro.mesadigital.ui.mesa

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.kiosk.KioskExitDialog
import com.menupro.mesadigital.network.ConfigFidelidadeApi
import com.menupro.mesadigital.network.ConsultaFidelidadeClienteApi
import com.menupro.mesadigital.ui.MainActivity
import com.menupro.mesadigital.ui.cart.CartViewModel
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.CustomerBrLanguageToggle
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.currencySymbol
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.kioskColor
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.orders.FeedbackDialog
import com.menupro.mesadigital.ui.orders.SplitBillDialog
import com.menupro.mesadigital.ui.waiter.CallWaiterDialog
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.automirrored.filled.ArrowBack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuScreen(
    onNavigateToCart: () -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateToOrders: (() -> Unit)? = null,
    onKioskExitAuthorized: (() -> Unit)? = null,
    onReturnToAttract: (() -> Unit)? = null,
    showBackButton: Boolean = false,
    cartViewModel: CartViewModel = hiltViewModel(),
    menuViewModel: MenuViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val cartState by cartViewModel.state.collectAsState()
    val products by menuViewModel.products.collectAsState()
    val isLoading by menuViewModel.isLoading.collectAsState()
    val menuError by menuViewModel.error.collectAsState()
    val loyaltyConfig by menuViewModel.loyaltyConfig.collectAsState()
    val loyaltyLookupResult by menuViewModel.loyaltyLookupResult.collectAsState()
    val isLookingUpLoyalty by menuViewModel.isLookingUpLoyalty.collectAsState()
    val loyaltyLookupError by menuViewModel.loyaltyLookupError.collectAsState()

    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var showCallWaiterDialog by remember { mutableStateOf(false) }
    var showPayBillDialog by remember { mutableStateOf(false) }
    var showSplitBillDialog by remember { mutableStateOf(false) }
    var showLoyaltyDialog by remember { mutableStateOf(false) }
    var showKioskExitDialog by remember { mutableStateOf(false) }
    var headerTapCount by remember { mutableIntStateOf(0) }
    var lastHeaderTapTime by remember { mutableLongStateOf(0L) }
    var customizingProduct by remember { mutableStateOf<Product?>(null) }

    val categories = products.map { it.category }.distinct()
    val filteredProducts = if (selectedCategory != null) {
        products.filter { it.category == selectedCategory }
    } else {
        products
    }

    val snackbarHostState = remember { SnackbarHostState() }
    var showAddedMessage by remember { mutableStateOf(false) }

    LaunchedEffect(cartState.tableNumber, cartState.isTotemMode) {
        if (!cartState.isTotemMode && cartState.tableNumber > 0) {
            (context as? MainActivity)?.setTableInfo("mesa-${cartState.tableNumber}", cartState.tableNumber)
            cartViewModel.loadTableOrders()
        }
    }

    LaunchedEffect(showAddedMessage) {
        if (showAddedMessage) {
            snackbarHostState.showSnackbar(
                message = AppLocaleManager.t("Item adicionado ao carrinho!", "Item added to basket!"),
                duration = SnackbarDuration.Short
            )
            showAddedMessage = false
        }
    }

    LaunchedEffect(cartState.actionMessage) {
        cartState.actionMessage?.let { msg ->
            snackbarHostState.showSnackbar(message = msg, duration = SnackbarDuration.Short)
            cartViewModel.dismissActionMessage()
        }
    }

    LaunchedEffect(cartState.error) {
        cartState.error?.let { err ->
            snackbarHostState.showSnackbar(message = err, duration = SnackbarDuration.Long)
            cartViewModel.dismissError()
        }
    }

    // Call Waiter Dialog
    if (showCallWaiterDialog) {
        CallWaiterDialog(
            tableNumber = cartState.tableNumber,
            onDismiss = { showCallWaiterDialog = false },
            onConfirm = { reason ->
                cartViewModel.callWaiter(reason)
            }
        )
    }

    // Product Customization Dialog (light-mode detailed modal for Kiosk; classic dialog for Table Service)
    customizingProduct?.let { product ->
        if (cartState.isTotemMode) {
            KioskProductDetailDialog(
                product = product,
                onDismiss = { customizingProduct = null },
                onConfirm = { qty, notes, selectedVariations ->
                    cartViewModel.addToCart(product, qty, notes, selectedVariations)
                    customizingProduct = null
                    showAddedMessage = true
                }
            )
        } else {
            ProductCustomizationDialog(
                product = product,
                onDismiss = { customizingProduct = null },
                onConfirm = { qty, notes, selectedVariations ->
                    cartViewModel.addToCart(product, qty, notes, selectedVariations)
                    customizingProduct = null
                    showAddedMessage = true
                }
            )
        }
    }

    // Pay / Request Bill Dialog (shown from TopAppBar button when open orders exist)
    if (showPayBillDialog && cartState.tableOrders.isNotEmpty()) {
        val totalOpen = cartState.tableOrders.sumOf { it.total }
        AlertDialog(
            onDismissRequest = { showPayBillDialog = false },
            title = { Text(t("Pagar Conta • Mesa ${cartState.tableNumber}", "Pay Bill • Table ${cartState.tableNumber}")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        t(
                            "Você possui ${cartState.tableOrders.size} pedido(s) em aberto.",
                            "You have ${cartState.tableOrders.size} open order(s)."
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        t(
                            "Total em aberto: ${formatMoney(totalOpen)}",
                            "Outstanding total: ${formatMoney(totalOpen)}"
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        t(
                            "Deseja pedir o fechamento da conta agora ou dividir entre as pessoas da mesa?",
                            "Would you like to request the bill now or split it between the table?"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showPayBillDialog = false
                    cartViewModel.requestBill()
                }) {
                    Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(t("Pedir Conta", "Request Bill"))
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        showPayBillDialog = false
                        showSplitBillDialog = true
                    }) {
                        Text(t("Dividir Conta", "Split Bill"))
                    }
                    TextButton(onClick = { showPayBillDialog = false }) {
                        Text(t("Cancelar", "Cancel"))
                    }
                }
            }
        )
    }

    if (showSplitBillDialog && cartState.tableOrders.isNotEmpty()) {
        SplitBillDialog(
            tableNumber = cartState.tableNumber,
            orders = cartState.tableOrders,
            onDismiss = { showSplitBillDialog = false },
            onRequestBill = { showPayBillDialog = true }
        )
    }

    // Customer Loyalty Rules & Privacy-Safe Balance Lookup Dialog
    if (showLoyaltyDialog && loyaltyConfig != null) {
        LoyaltyCustomerDialog(
            config = loyaltyConfig!!,
            lookupResult = loyaltyLookupResult,
            isLookingUp = isLookingUpLoyalty,
            lookupError = loyaltyLookupError,
            onConsult = { query -> menuViewModel.consultLoyaltyBalance(query) },
            onDismiss = {
                showLoyaltyDialog = false
                menuViewModel.clearLoyaltyLookup()
            }
        )
    }

    // Automatic Post-Payment Feedback Dialog
    if (cartState.feedbackPromptOrderId != null) {
        FeedbackDialog(
            orderNumber = cartState.feedbackPromptOrderNumber,
            isSubmitting = cartState.isSubmittingFeedback,
            onDismiss = { cartViewModel.dismissFeedbackPrompt() },
            onSubmit = { rating, comment ->
                cartViewModel.submitFeedback(rating, comment)
            }
        )
    }

    // Hybrid Kiosk Exit Dialog (discreet 5-tap gesture on header)
    if (showKioskExitDialog && onKioskExitAuthorized != null) {
        val mainActivity = context as? MainActivity
        KioskExitDialog(
            tableNumber = cartState.tableNumber,
            onValidatePin = { enteredPin ->
                val resp = mainActivity?.apiClient?.validateKioskExit(
                    pin = enteredPin,
                    mesaNumero = cartState.tableNumber,
                    tabletId = "mesa-${cartState.tableNumber}"
                )
                (resp?.success == true) to (resp?.error ?: resp?.message)
            },
            onValidateCredentials = { email, senha ->
                val resp = mainActivity?.apiClient?.validateKioskExit(
                    email = email,
                    senha = senha,
                    mesaNumero = cartState.tableNumber,
                    tabletId = "mesa-${cartState.tableNumber}"
                )
                (resp?.success == true) to (resp?.error ?: resp?.message)
            },
            onLockoutAlert = { attempts ->
                mainActivity?.apiClient?.createSecurityAlert(
                    mesaNumero = cartState.tableNumber,
                    tabletId = "mesa-${cartState.tableNumber}",
                    tipo = "tentativa_sair_app",
                    nivel = "critico",
                    descricao = AppLocaleManager.t(
                        "3 tentativas incorretas de PIN de saída do Kiosk na Mesa ${cartState.tableNumber}.",
                        "3 incorrect Kiosk exit PIN attempts at Table ${cartState.tableNumber}."
                    ),
                    tentativasAcumuladas = attempts
                )
            },
            onDismiss = { showKioskExitDialog = false },
            onAuthorized = {
                showKioskExitDialog = false
                onKioskExitAuthorized()
            }
        )
    }

    if (cartState.isTotemMode) {
        val appLocale = LocalAppLocale.current
        val ctaColor = kioskColor(appLocale.totemCorBotaoPrincipal, "#15803D")
        val productQuantities = remember(cartState.items) {
            cartState.items.groupBy { it.product.id }
                .mapValues { (_, list) -> list.sumOf { it.quantity } }
        }
        val resetToAttract: () -> Unit = {
            cartViewModel.clearCart()
            AppLocaleManager.setCustomerEnglishOverride(false)
            if (onReturnToAttract != null) {
                onReturnToAttract()
            } else {
                onNavigateBack()
            }
        }
        KioskInactivityGuard(
            enabled = true,
            timeoutSeconds = appLocale.totemTempoInatividadeSegundos,
            ctaColor = ctaColor,
            onTimeoutReset = resetToAttract
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                KioskMenuExperience(
                    products = products,
                    categories = categories,
                    selectedCategory = selectedCategory,
                    onSelectCategory = { selectedCategory = it },
                    isLoading = isLoading,
                    menuError = menuError,
                    onRetryLoad = { menuViewModel.loadProducts() },
                    cartItemCount = cartState.itemCount,
                    cartTotal = cartState.total,
                    orderType = cartState.orderType,
                    productQuantities = productQuantities,
                    onToggleOrderType = { newType ->
                        cartViewModel.configureTotemSession(
                            newType,
                            if (newType == "mesa" && cartState.tableNumber > 0) cartState.tableNumber else null,
                            cartState.customerName
                        )
                    },
                    showLoyaltyButton = loyaltyConfig?.ativo == true,
                    onOpenLoyalty = { showLoyaltyDialog = true },
                    onProductClick = { product ->
                        customizingProduct = product
                    },
                    onViewCart = onNavigateToCart,
                    onCancelAndReset = resetToAttract,
                    onHeaderSecretTap = {
                        if (onKioskExitAuthorized != null) {
                            val now = System.currentTimeMillis()
                            if (now - lastHeaderTapTime > 3000L) headerTapCount = 0
                            headerTapCount += 1
                            lastHeaderTapTime = now
                            if (headerTapCount >= 5) {
                                headerTapCount = 0
                                showKioskExitDialog = true
                            }
                        }
                    }
                )
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 86.dp)
                )
            }
        }
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column(
                        modifier = Modifier.clickable(enabled = onKioskExitAuthorized != null) {
                            val now = System.currentTimeMillis()
                            if (now - lastHeaderTapTime > 3000L) {
                                headerTapCount = 0
                            }
                            headerTapCount += 1
                            lastHeaderTapTime = now
                            if (headerTapCount >= 5) {
                                headerTapCount = 0
                                showKioskExitDialog = true
                            }
                        }
                    ) {
                        Text(
                            text = t("Cardápio", "Menu"),
                            fontWeight = FontWeight.Bold
                        )
                        val tableLabel = if (cartState.isTotemMode) {
                            com.menupro.mesadigital.ui.i18n.LocalAppLocale.current.nomeEstabelecimento
                        } else {
                            t("Mesa ${cartState.tableNumber}", "Table ${cartState.tableNumber}")
                        }
                        val infoText = buildString {
                            append(tableLabel)
                            if (!cartState.isTotemMode && cartState.customerName.isNotBlank()) {
                                append(" • ${cartState.customerName}")
                            }
                        }
                        Text(
                            text = infoText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f)
                        )
                    }
                },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                        }
                    }
                },
                actions = {
                    CustomerBrLanguageToggle(modifier = Modifier.padding(end = 6.dp))
                    if (loyaltyConfig?.ativo == true) {
                        OutlinedButton(
                            onClick = { showLoyaltyDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onPrimary),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Icon(Icons.Default.CardGiftcard, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t("Fidelidade", "Loyalty"), fontWeight = FontWeight.Bold)
                        }
                    }
                    if (!cartState.isTotemMode && cartState.openOrderCount > 0) {
                        Button(
                            onClick = { showPayBillDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.onPrimary,
                                contentColor = MaterialTheme.colorScheme.primary
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t("Pagar Conta", "Pay Bill"), fontWeight = FontWeight.Bold)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        bottomBar = {
            BottomAppBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    if (cartState.isTotemMode) {
                        Button(
                            onClick = onNavigateToCart,
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Icon(Icons.Default.ShoppingCart, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (cartState.itemCount > 0) {
                                    t(
                                        "Ver Carrinho (${cartState.itemCount} • ${formatMoney(cartState.total)})",
                                        "View Basket (${cartState.itemCount} • ${formatMoney(cartState.total)})"
                                    )
                                } else {
                                    t("Ver Carrinho", "View Basket")
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = { showCallWaiterDialog = true },
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Icon(Icons.Default.Notifications, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(t("Chamar Garçom", "Call Waiter"))
                        }

                        if (onNavigateToOrders != null) {
                            FilledTonalButton(
                                onClick = { onNavigateToOrders.invoke() },
                                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                            ) {
                                Icon(Icons.Default.Receipt, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(t("Meus Pedidos", "My Orders"))
                                if (cartState.openOrderCount > 0) {
                                    Spacer(Modifier.width(4.dp))
                                    Badge { Text("${cartState.openOrderCount}") }
                                }
                            }
                        }

                        Button(
                            onClick = onNavigateToCart,
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        ) {
                            Icon(Icons.Default.ShoppingCart, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (cartState.itemCount > 0) {
                                    t("Ver Carrinho (${cartState.itemCount})", "View Basket (${cartState.itemCount})")
                                } else {
                                    t("Ver Carrinho", "View Basket")
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        if (isLoading) {
            Box(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(t("Carregando cardápio...", "Loading menu..."))
                }
            }
        } else if (products.isEmpty() && menuError != null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WifiOff,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = menuError ?: t("Não foi possível carregar o cardápio", "Could not load the menu"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = { menuViewModel.loadProducts() }) {
                        Text(t("Tentar novamente", "Try again"))
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize().padding(paddingValues)
            ) {
                // Category sidebar
                NavigationRail(
                    modifier = Modifier.width(100.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Spacer(Modifier.height(16.dp))
                    
                    NavigationRailItem(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        icon = { Icon(Icons.Default.Restaurant, null) },
                        label = { Text(t("Todos", "All")) }
                    )
                    
                    categories.forEach { category ->
                        NavigationRailItem(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            icon = {
                                Icon(
                                    imageVector = when {
                                        category.contains("Hamburguer", ignoreCase = true) -> Icons.Default.LunchDining
                                        category.contains("Acompanhamento", ignoreCase = true) -> Icons.Default.SetMeal
                                        category.contains("Bebida", ignoreCase = true) -> Icons.Default.LocalDrink
                                        category.contains("Sobremesa", ignoreCase = true) -> Icons.Default.Cake
                                        else -> Icons.Default.Restaurant
                                    },
                                    contentDescription = null
                                )
                            },
                            label = { 
                                Text(category, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        )
                    }
                }
                
                // Menu items grid
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(280.dp),
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(filteredProducts, key = { it.id }) { product ->
                        ProductCard(
                            product = product,
                            onCardClick = { customizingProduct = product },
                            onAddToCart = {
                                if (product.variations.any { v -> v.options.any { o -> o.available } }) {
                                    customizingProduct = product
                                } else {
                                    cartViewModel.addToCart(product)
                                    showAddedMessage = true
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
private fun ProductCard(
    product: Product,
    onCardClick: () -> Unit,
    onAddToCart: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .clickable(onClick = onCardClick),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Product image with Coil
            Box(
                modifier = Modifier
                    .width(140.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (!product.imageUrl.isNullOrEmpty()) {
                    AsyncImage(
                        model = product.imageUrl,
                        contentDescription = product.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    // Fallback icon when no image
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = when {
                                    product.category.contains("Hamburguer", ignoreCase = true) -> Icons.Default.LunchDining
                                    product.category.contains("Acompanhamento", ignoreCase = true) -> Icons.Default.SetMeal
                                    product.category.contains("Bebida", ignoreCase = true) -> Icons.Default.LocalDrink
                                    product.category.contains("Sobremesa", ignoreCase = true) -> Icons.Default.Cake
                                    else -> Icons.Default.Restaurant
                                },
                                contentDescription = null,
                                modifier = Modifier.size(64.dp),
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                            )
                        }
                    }
                }
            }
            
            // Content
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = product.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = product.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatMoney(product.price),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    
                    FilledIconButton(
                        onClick = onAddToCart,
                        modifier = Modifier.size(48.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = t("Adicionar", "Add"),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoyaltyCustomerDialog(
    config: ConfigFidelidadeApi,
    lookupResult: ConsultaFidelidadeClienteApi?,
    isLookingUp: Boolean,
    lookupError: String?,
    onConsult: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var codeInput by remember { mutableStateOf("") }
    val isStamp = config.tipoRegra == "quantidade_pedidos"
    val unit = if (isStamp) t("selos", "stamps") else "pts"
    val ruleText = if (isStamp) {
        val qty = maxOf(1, config.taxaConversao.toInt())
        t("Ganhe $qty selo(s) por pedido pago.", "Earn $qty stamp(s) per paid order.")
    } else {
        t(
            "Ganhe ${config.taxaConversao} ponto(s) por ${currencySymbol()} 1 gasto.",
            "Earn ${config.taxaConversao} point(s) per ${currencySymbol()}1 spent."
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CardGiftcard, contentDescription = null, tint = Color(0xFF00ACC1))
                Spacer(Modifier.width(8.dp))
                Text(t("Programa de Fidelidade", "Loyalty Programme"), fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF00ACC1).copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(ruleText, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(
                            t(
                                "Não tem cartão? Peça seu cartão anônimo FID-XXXX no Caixa — sem precisar informar telefone!",
                                "No card yet? Ask for an anonymous FID-XXXX card at the Till — no phone number needed!"
                            ),
                            color = Color(0xFF80DEEA),
                            fontSize = 11.sp
                        )
                    }
                }

                // Active rewards list
                val activeRewards = config.recompensas.filter { it.ativa }
                if (activeRewards.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            t("Recompensas disponíveis:", "Available rewards:"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = Color.LightGray
                        )
                        activeRewards.forEach { rew ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF2B2B2B),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(rew.titulo, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    Text(
                                        "${rew.pontosNecessarios} $unit → -${formatMoney(rew.valorDesconto)}",
                                        color = Color(0xFF4CAF50),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF333333))

                // Privacy-safe balance lookup
                Text(
                    t("Consultar meu saldo:", "Check my balance:"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = Color.LightGray
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it },
                        placeholder = {
                            Text(t("FID-XXXX, tel ou e-mail", "FID-XXXX, phone or email"), fontSize = 12.sp)
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onConsult(codeInput) },
                        enabled = !isLookingUp,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00ACC1))
                    ) {
                        if (isLookingUp) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text(t("Ver", "Check"), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (lookupError != null) {
                    Text(lookupError, color = Color(0xFFFF8A80), fontSize = 12.sp)
                }

                lookupResult?.let { res ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF4CAF50).copy(alpha = 0.16f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    res.codigoCartao,
                                    color = Color(0xFF80DEEA),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "${res.saldoPontos} $unit",
                                    color = Color(0xFF4CAF50),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp
                                )
                            }
                            res.nome?.takeIf { it.isNotBlank() }?.let {
                                Text(it, color = Color.White, fontSize = 12.sp)
                            }
                            if (res.recompensasDisponiveis.isNotEmpty()) {
                                Text(
                                    t(
                                        "Prêmio(s) pronto(s) para resgate no Caixa:",
                                        "Reward(s) ready to redeem at the Till:"
                                    ),
                                    color = Color(0xFFFFD54F),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                res.recompensasDisponiveis.forEach { rew ->
                                    Text(
                                        "• ${rew.titulo} (-${formatMoney(rew.valorDesconto)})",
                                        color = Color(0xFF81C784),
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Fechar", "Close"), fontWeight = FontWeight.Bold)
            }
        }
    )
}
