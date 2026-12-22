package com.menupro.mesadigital.ui.mesa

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.kiosk.KioskExitDialog
import com.menupro.mesadigital.ui.MainActivity
import com.menupro.mesadigital.ui.cart.CartViewModel
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.orders.FeedbackDialog
import com.menupro.mesadigital.ui.orders.SplitBillDialog
import com.menupro.mesadigital.ui.waiter.CallWaiterDialog
import androidx.compose.ui.platform.LocalContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuScreen(
    onNavigateToCart: () -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateToOrders: (() -> Unit)? = null,
    onKioskExitAuthorized: (() -> Unit)? = null,
    showBackButton: Boolean = false,
    cartViewModel: CartViewModel = hiltViewModel(),
    menuViewModel: MenuViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val cartState by cartViewModel.state.collectAsState()
    val products by menuViewModel.products.collectAsState()
    val isLoading by menuViewModel.isLoading.collectAsState()
    val menuError by menuViewModel.error.collectAsState()

    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var showCallWaiterDialog by remember { mutableStateOf(false) }
    var showPayBillDialog by remember { mutableStateOf(false) }
    var showSplitBillDialog by remember { mutableStateOf(false) }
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

    LaunchedEffect(cartState.tableNumber) {
        (context as? MainActivity)?.setTableInfo("mesa-${cartState.tableNumber}", cartState.tableNumber)
        cartViewModel.loadTableOrders()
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

    // Product Customization Dialog
    customizingProduct?.let { product ->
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
                        val tableLabel = t("Mesa ${cartState.tableNumber}", "Table ${cartState.tableNumber}")
                        val infoText = buildString {
                            append(tableLabel)
                            if (cartState.customerName.isNotBlank()) {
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
                            Icon(Icons.Default.ArrowBack, contentDescription = t("Voltar", "Back"))
                        }
                    }
                },
                actions = {
                    if (cartState.openOrderCount > 0) {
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
