package com.menupro.mesadigital.ui.cart

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.menupro.mesadigital.data.model.CartItem
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.kioskColor
import com.menupro.mesadigital.ui.i18n.kioskOnColor
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.mesa.KioskInactivityGuard
import kotlinx.coroutines.delay
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CartScreen(
    onNavigateBack: () -> Unit,
    onOrderSent: () -> Unit,
    onInactivityReset: (() -> Unit)? = null,
    viewModel: CartViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val appLocale = LocalAppLocale.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showTotemCheckout by remember { mutableStateOf(false) }

    val isKioskLight = state.isTotemMode
    val brandAccent = kioskColor(appLocale.totemCorDestaque, "#EA580C")
    val ctaColor = kioskColor(appLocale.totemCorBotaoPrincipal, "#15803D")
    val onCtaColor = kioskOnColor(appLocale.totemCorBotaoPrincipal, "#15803D")

    LaunchedEffect(state.orderSent) {
        if (state.orderSent) {
            viewModel.dismissOrderSentMessage()
            onOrderSent()
        }
    }

    LaunchedEffect(state.error) {
        state.error?.let { err ->
            snackbarHostState.showSnackbar(message = err, duration = SnackbarDuration.Long)
            viewModel.dismissError()
        }
    }

    val cartScaffold: @Composable () -> Unit = {
        Scaffold(
            containerColor = if (isKioskLight) Color(0xFFF8F9FA) else MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            t("Meu Carrinho", "My Basket"),
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                        }
                    },
                    actions = {
                        if (!state.isEmpty) {
                            TextButton(onClick = { viewModel.clearCart() }) {
                                Text(
                                    t("Limpar", "Clear"),
                                    color = if (isKioskLight) Color(0xFFDC2626) else Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (isKioskLight) Color.White else MaterialTheme.colorScheme.primary,
                        titleContentColor = if (isKioskLight) Color(0xFF18181B) else MaterialTheme.colorScheme.onPrimary,
                        navigationIconContentColor = if (isKioskLight) Color(0xFF18181B) else MaterialTheme.colorScheme.onPrimary
                    )
                )
            }
        ) { paddingValues ->
            if (state.isEmpty) {
                EmptyCartContent(
                    modifier = Modifier.fillMaxSize().padding(paddingValues),
                    onBackToMenu = onNavigateBack
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(paddingValues)
                ) {
                    // Cart items list
                    LazyColumn(
                        modifier = Modifier.weight(1f).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.items, key = { it.cartKey }) { item ->
                            CartItemCard(
                                item = item,
                                isKioskLight = isKioskLight,
                                accent = brandAccent,
                                onQuantityChange = { newQty ->
                                    viewModel.updateQuantity(item.cartKey, newQty)
                                },
                                onRemove = { viewModel.removeFromCart(item.cartKey) }
                            )
                        }
                    }

                    // Order summary
                    OrderSummaryCard(
                        subtotal = state.subtotal,
                        serviceFee = state.serviceFee,
                        total = state.total,
                        isTotemMode = state.isTotemMode,
                        isLoading = state.isLoading,
                        ctaColor = ctaColor,
                        onCtaColor = onCtaColor,
                        onConfirmOrder = {
                            if (state.isTotemMode) {
                                showTotemCheckout = true
                            } else {
                                viewModel.sendOrder()
                            }
                        }
                    )
                }
            }
        }
    }

    if (isKioskLight && onInactivityReset != null) {
        KioskInactivityGuard(
            enabled = true,
            timeoutSeconds = appLocale.totemTempoInatividadeSegundos,
            ctaColor = ctaColor,
            onTimeoutReset = {
                viewModel.clearCart()
                AppLocaleManager.setCustomerEnglishOverride(false)
                onInactivityReset()
            },
            content = cartScaffold
        )
    } else {
        cartScaffold()
    }

    if (showTotemCheckout && state.isTotemMode) {
        TotemCheckoutDialog(
            total = state.total,
            availableTables = state.availableTableNumbers,
            useTablesOnEatIn = appLocale.totemUsarMesasEatIn,
            allowPayAtTill = appLocale.totemPermitirPagarNoCaixa,
            terminalProvider = appLocale.totemTerminalProvedor,
            isLoading = state.isLoading,
            onDismiss = { if (!state.isLoading) showTotemCheckout = false },
            onPayNow = { orderType, tableNum, name, fidCode ->
                showTotemCheckout = false
                viewModel.sendTotemOrder(
                    orderType = orderType,
                    tableNumber = tableNum,
                    customerName = name,
                    payNow = true,
                    paymentMethod = "cartao_debito",
                    loyaltyCode = fidCode
                )
            },
            onPayAtTill = { orderType, tableNum, name, fidCode ->
                showTotemCheckout = false
                viewModel.sendTotemOrder(
                    orderType = orderType,
                    tableNumber = tableNum,
                    customerName = name,
                    payNow = false,
                    loyaltyCode = fidCode
                )
            }
        )
    }
}

@Composable
private fun EmptyCartContent(
    modifier: Modifier = Modifier,
    onBackToMenu: () -> Unit
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.ShoppingCart,
            contentDescription = null,
            modifier = Modifier.size(120.dp),
            tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = t("Seu carrinho está vazio", "Your basket is empty"),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = t("Adicione itens do cardápio", "Add items from the menu"),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline
        )
        Spacer(Modifier.height(32.dp))
        FilledTonalButton(onClick = onBackToMenu) {
            Icon(Icons.Default.Restaurant, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(t("Ver Cardápio", "View Menu"))
        }
    }
}

@Composable
private fun CartItemCard(
    item: CartItem,
    isKioskLight: Boolean = false,
    accent: Color = Color(0xFFEA580C),
    onQuantityChange: (Int) -> Unit,
    onRemove: () -> Unit
) {
    val appLocale = LocalAppLocale.current
    val inkColor = if (isKioskLight) Color(0xFF18181B) else MaterialTheme.colorScheme.onSurface
    val mutedColor = if (isKioskLight) Color(0xFF64748B) else MaterialTheme.colorScheme.onSurfaceVariant
    val primaryTint = if (isKioskLight) accent else MaterialTheme.colorScheme.primary
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = if (isKioskLight) CardDefaults.cardColors(containerColor = Color.White) else CardDefaults.cardColors(),
        border = if (isKioskLight) BorderStroke(1.dp, Color(0xFFE5E7EB)) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Product info
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.product.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = inkColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val unitFinal = item.product.price + item.variations.sumOf { it.additionalPrice }
                Text(
                    text = t("${formatMoney(unitFinal)} cada", "${formatMoney(unitFinal)} each"),
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor
                )
                if (item.variations.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.variations.joinToString(" • ") { v ->
                            if (v.additionalPrice > 0) {
                                "${v.optionName} (+${AppLocaleManager.formatCurrency(v.additionalPrice, appLocale)})"
                            } else {
                                v.optionName
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedColor
                    )
                }
                if (item.notes != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = t("Obs: ${item.notes}", "Notes: ${item.notes}"),
                        style = MaterialTheme.typography.bodySmall,
                        color = primaryTint
                    )
                }
            }
            
            // Quantity controls
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { onQuantityChange(item.quantity - 1) },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = if (isKioskLight) Color(0xFFF1F5F9) else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = inkColor
                    )
                ) {
                    Icon(Icons.Default.Remove, contentDescription = t("Diminuir", "Decrease"))
                }
                
                Text(
                    text = "${item.quantity}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = inkColor
                )
                
                IconButton(
                    onClick = { onQuantityChange(item.quantity + 1) },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = primaryTint,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Default.Add, contentDescription = t("Aumentar", "Increase"))
                }
            }
            
            Spacer(Modifier.width(16.dp))
            
            // Total price
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatMoney(item.totalPrice),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isKioskLight) inkColor else MaterialTheme.colorScheme.primary
                )
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = t("Remover", "Remove"),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OrderSummaryCard(
    subtotal: Double,
    serviceFee: Double,
    total: Double,
    isTotemMode: Boolean = false,
    isLoading: Boolean,
    ctaColor: Color = Color(0xFF15803D),
    onCtaColor: Color = Color.White,
    onConfirmOrder: () -> Unit
) {
    val inkColor = if (isTotemMode) Color(0xFF18181B) else MaterialTheme.colorScheme.onSurface
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shadowElevation = 16.dp,
        color = if (isTotemMode) Color.White else MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(24.dp)
        ) {
            // Summary rows
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(t("Subtotal", "Subtotal"), style = MaterialTheme.typography.bodyLarge, color = inkColor)
                Text(formatMoney(subtotal), style = MaterialTheme.typography.bodyLarge, color = inkColor)
            }

            if (!isTotemMode && serviceFee > 0.0) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        t("Taxa de serviço (10%)", "Service charge (10%)"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        formatMoney(serviceFee),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = if (isTotemMode) Color(0xFFE5E7EB) else DividerDefaults.color)
            Spacer(Modifier.height(16.dp))
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    t("Total", "Total"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = inkColor
                )
                Text(
                    formatMoney(total),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isTotemMode) ctaColor else MaterialTheme.colorScheme.primary
                )
            }
            
            Spacer(Modifier.height(24.dp))
            
            Button(
                onClick = onConfirmOrder,
                modifier = Modifier.fillMaxWidth().height(58.dp),
                enabled = !isLoading,
                shape = RoundedCornerShape(16.dp),
                colors = if (isTotemMode) ButtonDefaults.buttonColors(containerColor = ctaColor) else ButtonDefaults.buttonColors()
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = if (isTotemMode) onCtaColor else Color.White
                    )
                } else {
                    Icon(
                        if (isTotemMode) Icons.Default.Contactless else Icons.AutoMirrored.Filled.Send,
                        null,
                        Modifier.size(24.dp),
                        tint = if (isTotemMode) onCtaColor else Color.White
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isTotemMode) t("IR PARA PAGAMENTO", "PROCEED TO PAYMENT")
                        else t("ENVIAR PEDIDO", "SEND ORDER"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isTotemMode) onCtaColor else Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun TotemCheckoutDialog(
    total: Double,
    availableTables: List<Int>,
    useTablesOnEatIn: Boolean,
    allowPayAtTill: Boolean,
    terminalProvider: String,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onPayNow: (orderType: String, tableNumber: Int?, customerName: String, loyaltyCode: String?) -> Unit,
    onPayAtTill: (orderType: String, tableNumber: Int?, customerName: String, loyaltyCode: String?) -> Unit
) {
    var selectedType by remember { mutableStateOf<String?>(null) } // "mesa" or "para_levar"
    var selectedTable by remember { mutableStateOf<Int?>(null) }
    var customerName by remember { mutableStateOf("") }
    var fidCode by remember { mutableStateOf("") }
    var isProcessingTap by remember { mutableStateOf(false) }

    val tableChoices = remember(availableTables) {
        availableTables.ifEmpty { (1..8).toList() }
    }
    val canPay = when (selectedType) {
        "para_levar" -> true
        "mesa" -> !useTablesOnEatIn || selectedTable != null
        else -> false
    }

    val providerLabel = when (terminalProvider.lowercase()) {
        "sumup" -> "SumUp"
        "stripe_terminal" -> "Stripe Terminal"
        "dojo" -> "Dojo"
        else -> t("Demo Contactless", "Demo Contactless")
    }

    LaunchedEffect(isProcessingTap) {
        if (isProcessingTap) {
            delay(1800)
            val type = selectedType ?: "para_levar"
            onPayNow(
                type,
                if (type == "mesa" && useTablesOnEatIn) selectedTable else null,
                customerName.trim(),
                fidCode.trim().takeIf { it.isNotBlank() }
            )
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isProcessingTap && !isLoading) onDismiss() },
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Contactless, contentDescription = null, tint = Color(0xFF00ACC1))
                    Spacer(Modifier.width(8.dp))
                    Text(t("Finalizar Pedido", "Complete Your Order"), fontWeight = FontWeight.Bold)
                }
                Text(
                    formatMoney(total),
                    color = Color(0xFF4CAF50),
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
            }
        },
        text = {
            if (isProcessingTap) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(color = Color(0xFF00ACC1))
                    Text(
                        t("Aproxime seu cartão ou Apple Pay...", "Tap your card or Apple Pay..."),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        "${formatMoney(total)}  •  $providerLabel",
                        color = Color(0xFF80DEEA),
                        fontSize = 14.sp
                    )
                }
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        t("Onde você vai aproveitar seu pedido?", "Where are you enjoying your order?"),
                        color = Color.LightGray,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val eatInSelected = selectedType == "mesa"
                        Surface(
                            modifier = Modifier.weight(1f).clickable { selectedType = "mesa" },
                            shape = RoundedCornerShape(12.dp),
                            color = if (eatInSelected) Color(0xFFFF6B35).copy(alpha = 0.22f) else Color(0xFF2B2B2B),
                            border = BorderStroke(
                                if (eatInSelected) 2.dp else 1.dp,
                                if (eatInSelected) Color(0xFFFF6B35) else Color(0xFF424242)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Default.Restaurant, contentDescription = null, tint = if (eatInSelected) Color(0xFFFF6B35) else Color.White)
                                Spacer(Modifier.height(4.dp))
                                Text(t("Comer Aqui", "Eat In"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }

                        val takeAwaySelected = selectedType == "para_levar"
                        Surface(
                            modifier = Modifier.weight(1f).clickable {
                                selectedType = "para_levar"
                                selectedTable = null
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (takeAwaySelected) Color(0xFF00ACC1).copy(alpha = 0.22f) else Color(0xFF2B2B2B),
                            border = BorderStroke(
                                if (takeAwaySelected) 2.dp else 1.dp,
                                if (takeAwaySelected) Color(0xFF00ACC1) else Color(0xFF424242)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Default.ShoppingBag, contentDescription = null, tint = if (takeAwaySelected) Color(0xFF00ACC1) else Color.White)
                                Spacer(Modifier.height(4.dp))
                                Text(t("Para Levar", "Takeaway"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }

                    // Table tent picker shown only when Eat In AND store configured to use tables
                    if (selectedType == "mesa" && useTablesOnEatIn) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                t("Selecione o número da sua mesa / placa *", "Select your table / tent number *"),
                                color = if (selectedTable == null) Color(0xFFFFB74D) else Color(0xFF81C784),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            tableChoices.chunked(6).forEach { rowNums ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    rowNums.forEach { num ->
                                        val isSel = selectedTable == num
                                        Surface(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(40.dp)
                                                .clickable { selectedTable = num },
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isSel) Color(0xFFFF6B35) else Color(0xFF2E2E2E),
                                            border = BorderStroke(1.dp, if (isSel) Color(0xFFFF6B35) else Color(0xFF454545))
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(num.toString(), color = Color.White, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                    repeat((6 - rowNums.size).coerceAtLeast(0)) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customerName,
                            onValueChange = { customerName = it },
                            label = { Text(t("Seu nome (opc.)", "Your name (opt.)"), fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = fidCode,
                            onValueChange = { fidCode = it },
                            label = { Text(t("Fidelidade (opc.)", "Loyalty (opt.)"), fontSize = 11.sp) },
                            placeholder = { Text("FID-XXXX", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Button(
                        onClick = { isProcessingTap = true },
                        enabled = canPay && !isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50)),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Icon(Icons.Default.Contactless, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            t("Pagar Agora ($providerLabel)", "Pay Now ($providerLabel)"),
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }

                    if (allowPayAtTill) {
                        OutlinedButton(
                            onClick = {
                                val type = selectedType ?: return@OutlinedButton
                                onPayAtTill(
                                    type,
                                    if (type == "mesa" && useTablesOnEatIn) selectedTable else null,
                                    customerName.trim(),
                                    fidCode.trim().takeIf { it.isNotBlank() }
                                )
                            },
                            enabled = canPay && !isLoading,
                            border = BorderStroke(1.dp, Color(0xFF00ACC1)),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.Default.PointOfSale, contentDescription = null, tint = Color(0xFF00ACC1))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                t("Pagar no Caixa / Balcão (Dinheiro)", "Pay at Till (Cash)"),
                                color = Color(0xFF00ACC1),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            if (!isProcessingTap) {
                TextButton(onClick = onDismiss) {
                    Text(t("Voltar", "Back"))
                }
            }
        }
    )
}
